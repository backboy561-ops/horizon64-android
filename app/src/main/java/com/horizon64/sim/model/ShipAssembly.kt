package com.horizon64.sim.model

import com.horizon64.sim.physics.Vec2d
import kotlin.math.abs

/**
 * Single placed module inside the spacecraft's local 2D snap-grid (cell spacing = 1.2 m).
 * Each module tracks its own local heat and structural integrity.
 */
data class PlacedModule(
    val gx: Int,
    val gy: Int,
    val def: ModuleDef,
    var integrity: Double = def.maxIntegrity,
    var temperatureK: Double = 290.0
) {
    fun isAlive(): Boolean = integrity > 0.0
}

/**
 * Derived physical properties calculated strictly in IEEE 754 float64.
 */
data class ShipProperties(
    val totalMassKg: Double,
    val comLocal: Vec2d,
    val momentOfInertia: Double,
    val netPowerWatts: Double,
    val powerGenWatts: Double,
    val powerUseWatts: Double,
    val totalThrustN: Double,
    val thrustTorquePerUnit: Double,
    val totalRcsForceN: Double,
    val totalHeatDissipationW: Double,
    val fuelCapacityKg: Double,
    val iceCapacityKg: Double,
    val avgHeatResistance: Double,
    val hasScanner: Boolean,
    val hasMiner: Boolean,
    val hasWelder: Boolean,
    val hasDockCollar: Boolean
)

/**
 * Modular spacecraft assembly using a [-3..3] x [-3..3] engineering grid.
 * Grid +X points forward (nose); +Y points starboard.
 */
class ShipAssembly {
    val gridRadius = 3
    val cellSizeM = 1.2
    val modules: MutableList<PlacedModule> = mutableListOf()

    var fuelKg: Double = 2200.0
    var iceKg: Double = 400.0
    var mineralKg: Double = 120.0
    var oxygenPct: Double = 100.0

    var props: ShipProperties = recalculate()
        private set

    fun placeModule(gx: Int, gy: Int, moduleId: String): Boolean {
        if (abs(gx) > gridRadius || abs(gy) > gridRadius) return false
        val def = ModuleCatalog.BY_ID[moduleId] ?: return false
        // Prevent removing/overwriting the cockpit core at (0, 0)
        if (gx == 0 && gy == 0) return false
        modules.removeAll { it.gx == gx && it.gy == gy }
        modules.add(PlacedModule(gx, gy, def))
        props = recalculate()
        fuelKg = fuelKg.coerceAtMost(props.fuelCapacityKg.coerceAtLeast(200.0))
        iceKg = iceKg.coerceAtMost(props.iceCapacityKg.coerceAtLeast(100.0))
        return true
    }

    fun removeModule(gx: Int, gy: Int): ModuleDef? {
        if (gx == 0 && gy == 0) return null
        val idx = modules.indexOfFirst { it.gx == gx && it.gy == gy }
        if (idx < 0) return null
        val removed = modules.removeAt(idx).def
        props = recalculate()
        fuelKg = fuelKg.coerceAtMost(props.fuelCapacityKg)
        iceKg = iceKg.coerceAtMost(props.iceCapacityKg)
        return removed
    }

    fun moduleAt(gx: Int, gy: Int): PlacedModule? = modules.firstOrNull { it.gx == gx && it.gy == gy }

    fun loadStarterShip() {
        modules.clear()
        // Core spine
        modules.add(PlacedModule(0, 0, ModuleCatalog.get("pod_eva_core")))
        modules.add(PlacedModule(1, 0, ModuleCatalog.get("hab_dock_collar")))
        modules.add(PlacedModule(-1, 0, ModuleCatalog.get("tank_lox_lh2")))
        modules.add(PlacedModule(-2, 0, ModuleCatalog.get("engine_chem_mod1")))
        // Side pods (balanced CoM)
        modules.add(PlacedModule(0, -1, ModuleCatalog.get("reactor_rtg_mk1")))
        modules.add(PlacedModule(0, 1, ModuleCatalog.get("tank_ice_h2o")))
        modules.add(PlacedModule(1, -1, ModuleCatalog.get("sensor_grav_opt")))
        modules.add(PlacedModule(1, 1, ModuleCatalog.get("tool_mining_drill")))
        modules.add(PlacedModule(-1, -1, ModuleCatalog.get("radiator_fin_sm")))
        modules.add(PlacedModule(-1, 1, ModuleCatalog.get("tool_laser_weld")))
        modules.add(PlacedModule(-2, -1, ModuleCatalog.get("rcs_quad_block")))
        modules.add(PlacedModule(-2, 1, ModuleCatalog.get("rcs_quad_block")))
        modules.add(PlacedModule(0, -2, ModuleCatalog.get("solar_wing_small")))
        modules.add(PlacedModule(0, 2, ModuleCatalog.get("solar_wing_small")))
        props = recalculate()
        fuelKg = props.fuelCapacityKg
        iceKg = 300.0
        mineralKg = 80.0
        oxygenPct = 100.0
    }

    fun loadDeadEngineShip() {
        modules.clear()
        modules.add(PlacedModule(0, 0, ModuleCatalog.get("pod_eva_core")))
        modules.add(PlacedModule(1, 0, ModuleCatalog.get("frame_hull_plated")))
        modules.add(PlacedModule(1, -1, ModuleCatalog.get("frame_hull_plated")))
        modules.add(PlacedModule(1, 1, ModuleCatalog.get("frame_hull_plated")))
        modules.add(PlacedModule(0, -1, ModuleCatalog.get("rcs_quad_block")))
        modules.add(PlacedModule(0, 1, ModuleCatalog.get("rcs_quad_block")))
        modules.add(PlacedModule(-1, 0, ModuleCatalog.get("tank_lox_lh2")))
        modules.add(PlacedModule(-1, -1, ModuleCatalog.get("reactor_rtg_mk1")))
        modules.add(PlacedModule(-1, 1, ModuleCatalog.get("radiator_fin_sm")))
        modules.add(PlacedModule(0, -2, ModuleCatalog.get("sensor_grav_opt")))
        modules.add(PlacedModule(0, 2, ModuleCatalog.get("tool_laser_weld")))
        props = recalculate()
        fuelKg = 600.0
        iceKg = 0.0
        mineralKg = 0.0
        oxygenPct = 88.0
    }

    fun refreshProperties() {
        props = recalculate()
    }

    fun repairAll() {
        for (m in modules) {
            m.integrity = m.def.maxIntegrity
            m.temperatureK = 290.0
        }
        oxygenPct = 100.0
        props = recalculate()
    }

    fun recalculate(): ShipProperties {
        val alive = modules.filter { it.isAlive() }
        if (alive.isEmpty()) {
            return ShipProperties(
                totalMassKg = 1000.0,
                comLocal = Vec2d.ZERO,
                momentOfInertia = 1000.0,
                netPowerWatts = 0.0,
                powerGenWatts = 0.0,
                powerUseWatts = 0.0,
                totalThrustN = 0.0,
                thrustTorquePerUnit = 0.0,
                totalRcsForceN = 0.0,
                totalHeatDissipationW = 100.0,
                fuelCapacityKg = 0.0,
                iceCapacityKg = 0.0,
                avgHeatResistance = 1.0,
                hasScanner = false,
                hasMiner = false,
                hasWelder = false,
                hasDockCollar = false
            )
        }

        val fuelCap = alive.sumOf { it.def.fuelCapacityKg }
        val iceCap = alive.sumOf { it.def.iceCapacityKg }
        val clampedFuel = fuelKg.coerceIn(0.0, fuelCap)
        val clampedIce = iceKg.coerceIn(0.0, iceCap)

        fun moduleMass(m: PlacedModule): Double {
            var mass = m.def.dryMassKg
            if (fuelCap > 0.0 && m.def.fuelCapacityKg > 0.0) {
                mass += clampedFuel * (m.def.fuelCapacityKg / fuelCap)
            }
            if (iceCap > 0.0 && m.def.iceCapacityKg > 0.0) {
                mass += clampedIce * (m.def.iceCapacityKg / iceCap)
            }
            return mass
        }

        var totalMass = 0.0
        var sumMX = 0.0
        var sumMY = 0.0
        var powerGen = 0.0
        var powerUse = 0.0
        var totalThrust = 0.0
        var totalRcs = 0.0
        var totalRad = 0.0
        var heatResSum = 0.0

        for (m in alive) {
            val mass = moduleMass(m)
            val lx = m.gx * cellSizeM
            val ly = m.gy * cellSizeM
            totalMass += mass
            sumMX += mass * lx
            sumMY += mass * ly
            if (m.def.powerWatts > 0.0) powerGen += m.def.powerWatts else powerUse += -m.def.powerWatts
            totalThrust += m.def.thrustN
            totalRcs += m.def.rcsForceN
            totalRad += m.def.heatDissipationW
            heatResSum += m.def.heatResistance
        }

        val com = if (totalMass > 0.0) Vec2d(sumMX / totalMass, sumMY / totalMass) else Vec2d.ZERO

        var moi = 0.0
        var thrustTorque = 0.0
        for (m in alive) {
            val mass = moduleMass(m)
            val dx = m.gx * cellSizeM - com.x
            val dy = m.gy * cellSizeM - com.y
            // Point mass + small cell box inertia
            moi += mass * (dx * dx + dy * dy + (cellSizeM * cellSizeM) / 6.0)
            if (m.def.thrustN > 0.0) {
                // Force acts in +X direction: torque_z = r_x * F_y - r_y * F_x = -dy * thrust
                thrustTorque += -dy * m.def.thrustN
            }
        }

        return ShipProperties(
            totalMassKg = totalMass.coerceAtLeast(100.0),
            comLocal = com,
            momentOfInertia = moi.coerceAtLeast(250.0),
            netPowerWatts = powerGen - powerUse,
            powerGenWatts = powerGen,
            powerUseWatts = powerUse,
            totalThrustN = totalThrust,
            thrustTorquePerUnit = thrustTorque,
            totalRcsForceN = totalRcs,
            totalHeatDissipationW = totalRad.coerceAtLeast(80.0),
            fuelCapacityKg = fuelCap,
            iceCapacityKg = iceCap,
            avgHeatResistance = heatResSum / alive.size,
            hasScanner = alive.any { it.def.id == "sensor_grav_opt" },
            hasMiner = alive.any { it.def.id == "tool_mining_drill" },
            hasWelder = alive.any { it.def.id == "tool_laser_weld" },
            hasDockCollar = alive.any { it.def.id == "hab_dock_collar" }
        )
    }

    /** Average ship hull temperature [K]. */
    fun averageTemperatureK(): Double {
        val alive = modules.filter { it.isAlive() }
        return if (alive.isNotEmpty()) alive.sumOf { it.temperatureK } / alive.size else 290.0
    }

    /** Structural health percentage [0..100]. */
    fun hullIntegrityPct(): Double {
        if (modules.isEmpty()) return 0.0
        val maxSum = modules.sumOf { it.def.maxIntegrity }
        val curSum = modules.sumOf { it.integrity.coerceAtLeast(0.0) }
        return if (maxSum > 0.0) (curSum / maxSum) * 100.0 else 0.0
    }

    /** Apply local aerobraking or impact heat/damage to the most exposed module facing angle. */
    fun applyLocalThermalLoad(powerWatts: Double, dt: Double, frontBias: Boolean) {
        val alive = modules.filter { it.isAlive() }
        if (alive.isEmpty()) return
        val coolingPerModule = props.totalHeatDissipationW / alive.size
        for (m in alive) {
            val exposure = if (frontBias) {
                if (m.gx >= 1) 1.55 else if (m.gx == 0) 0.85 else 0.45
            } else {
                1.0
            }
            val effectiveHeat = (powerWatts / alive.size) * exposure / m.def.heatResistance
            val netW = effectiveHeat - coolingPerModule - (m.temperatureK - 260.0) * 6.5
            // Specific heat capacity approximation proportional to dry mass
            val cTotal = (m.def.dryMassKg * 480.0).coerceAtLeast(25_000.0)
            m.temperatureK = (m.temperatureK + (netW * dt) / cTotal).coerceIn(140.0, 2400.0)
            if (m.temperatureK > 950.0) {
                val dmg = (m.temperatureK - 950.0) * 0.018 * dt
                m.integrity = (m.integrity - dmg).coerceAtLeast(0.0)
            }
        }
        props = recalculate()
    }

    fun coolAndRefresh(dt: Double) {
        applyLocalThermalLoad(powerWatts = 0.0, dt = dt, frontBias = false)
    }
}

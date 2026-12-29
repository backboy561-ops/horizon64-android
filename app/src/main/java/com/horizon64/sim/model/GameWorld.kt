package com.horizon64.sim.model

import com.horizon64.sim.physics.PhysicsConstants
import com.horizon64.sim.physics.PhysicsEngine
import com.horizon64.sim.physics.Vec2d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class GameMode {
    SURVIVAL,
    CREATIVE
}

enum class ChallengeScenario(val title: String, val subtitle: String) {
    SANDBOX("Eksplorasi Bebas", "Stasiun awal, sabuk asteroid, raksasa gas, bintang neutron & anomali"),
    CRITICAL_SPIN("Ambang Spin-Shedding", "Asteroid logam a_cent/g = 0.94 — pindai sebelum puing lepas"),
    BLIND_FLY_ANOMALY("Ketapel Lensa", "Deteksi anomali tersembunyi via cek balik g = theta*c^2/r"),
    DEAD_ENGINE_CAPTURE("Dead-Engine Capture", "Tanpa mesin utama — aerobrake raksasa gas dengan RCS")
}

enum class SasMode {
    OFF, PROGRADE, RETROGRADE, HOLD
}

/**
 * Full floating-origin IEEE 754 float64 simulation world.
 * Runs symplectic Velocity Verlet integration with adaptive sub-stepping.
 */
class GameWorld {
    val ship = ShipAssembly()
    val bodies: MutableList<CelestialBody> = mutableListOf()
    val particles: MutableList<DebrisParticle> = mutableListOf()
    val scanRecords: MutableList<ScanRecord> = mutableListOf()
    val orbitPrediction: MutableList<Vec2d> = mutableListOf()

    var mode: GameMode = GameMode.SURVIVAL
    var scenario: ChallengeScenario = ChallengeScenario.SANDBOX

    // Sector cosmology parameter H [1/s] for rho_c = H^2 / (2X)
    var sectorHubbleH: Double = PhysicsConstants.DEFAULT_H0_SI

    // Ship dynamic state (IEEE 754 float64)
    var shipPos: Vec2d = Vec2d.ZERO
    var shipVel: Vec2d = Vec2d.ZERO
    var shipAltZ: Double = 0.0
    var shipVelZ: Double = 0.0
    var shipAngleRad: Double = 0.0
    var shipPitchRad: Double = 0.0
    var shipAngVelRad: Double = 0.0

    val shipPos3d: com.horizon64.sim.physics.Vec3d
        get() = com.horizon64.sim.physics.Vec3d(shipPos.x, shipAltZ, shipPos.y)

    fun bodyPos3d(b: CelestialBody): com.horizon64.sim.physics.Vec3d =
        com.horizon64.sim.physics.Vec3d(b.pos.x, b.zElevationM, b.pos.y)

    // Player controls
    var inputThrust: Double = 0.0     // [0..1]
    var inputTurn: Double = 0.0       // [-1..1] yaw
    var inputPitch: Double = 0.0      // [-1..1] pitch (3D vertical climb/dive)
    var inputRcsX: Double = 0.0       // [-1..1] local forward/back
    var inputRcsY: Double = 0.0       // [-1..1] local left/right
    var miningActive: Boolean = false
    var scanningActive: Boolean = false
    var sasMode: SasMode = SasMode.OFF

    // Economy & progression
    var credits: Int = 350
    var timeWarp: Double = 1.0
    var paused: Boolean = false
    var collapsedInHorizon: Boolean = false
    var scenarioCompleted: Boolean = false
    var statusBanner: String = "SIAP LEPAS LANDAS — STASIUN KPS-01"
    var statusTimer: Double = 5.0
    var simTimeS: Double = 0.0

    // Active telemetry & references
    var selectedBodyId: String? = null
    var nearestBodyId: String? = null
    var lastTelemetry: PhysicsEngine.BodyTelemetry? = null
    var criticalDensityRhoC: Double = PhysicsEngine.criticalDensity(sectorHubbleH)
    var aerobrakingHeatWatts: Double = 0.0
    var dockedStation: Boolean = false
    var lastImpactStrength: Double = 0.0

    // Audio telemetry hooks
    val isThrustingAudio: Boolean get() = inputThrust > 0.05 && ship.fuelKg > 0.0 && ship.props.totalThrustN > 0.0
    val isRcsAudio: Boolean get() = abs(inputTurn) > 0.1 || abs(inputRcsX) > 0.1 || abs(inputRcsY) > 0.1
    val isMiningAudio: Boolean get() = miningActive && miningBeamTarget != null
    var miningBeamTarget: Vec2d? = null

    private var predAccum = 0.0
    private val rng = Random(6401)
    private var spawnCounter = 1

    init {
        resetWorld(ChallengeScenario.SANDBOX, GameMode.SURVIVAL)
    }

    fun resetWorld(targetScenario: ChallengeScenario, targetMode: GameMode) {
        scenario = targetScenario
        mode = targetMode
        bodies.clear()
        particles.clear()
        scanRecords.clear()
        orbitPrediction.clear()
        collapsedInHorizon = false
        scenarioCompleted = false
        paused = false
        timeWarp = 1.0
        simTimeS = 0.0
        sectorHubbleH = PhysicsConstants.DEFAULT_H0_SI
        criticalDensityRhoC = PhysicsEngine.criticalDensity(sectorHubbleH)
        credits = if (mode == GameMode.CREATIVE) 999_999 else 350
        inputThrust = 0.0
        inputTurn = 0.0
        inputPitch = 0.0
        inputRcsX = 0.0
        inputRcsY = 0.0
        shipAltZ = 0.0
        shipVelZ = 0.0
        shipPitchRad = 0.0
        miningActive = false
        scanningActive = false
        sasMode = SasMode.OFF
        aerobrakingHeatWatts = 0.0
        lastImpactStrength = 0.0
        spawnCounter = 1

        buildProceduralSystem()

        when (targetScenario) {
            ChallengeScenario.SANDBOX -> {
                ship.loadStarterShip()
                val station = bodies.first { it.id == "station_kps" }
                shipPos = station.pos + Vec2d(180.0, 0.0)
                shipVel = station.vel
                shipAngleRad = PI * 0.5
                shipAngVelRad = 0.0
                selectedBodyId = "gas_giant"
                banner("STASIUN KPS-01: Eksplorasi bebas aktif (float64)")
            }
            ChallengeScenario.CRITICAL_SPIN -> {
                ship.loadStarterShip()
                val spinner = bodies.first { it.id == "ast_spin_crit" }
                shipPos = spinner.pos + Vec2d(0.0, -(spinner.fixedRadiusR + 1200.0))
                shipVel = spinner.vel + Vec2d(12.0, 0.0)
                shipAngleRad = PI * 0.5
                shipAngVelRad = 0.0
                selectedBodyId = spinner.id
                banner("TANTANGAN 1: Pindai asteroid kritis (a_cent/g ≈ 0.94)")
            }
            ChallengeScenario.BLIND_FLY_ANOMALY -> {
                ship.loadStarterShip()
                val neutron = bodies.first { it.id == "neutron_vela" }
                shipPos = neutron.pos + Vec2d(-18_000.0, -9_000.0)
                val gAtR = PhysicsEngine.orbitalGravityX(neutron.rhoSurface, neutron.fixedRadiusR, 20_124.0)
                val vCirc = PhysicsEngine.circularOrbitSpeed(gAtR, 20_124.0)
                val dir = Vec2d(-18_000.0, -9_000.0).normalized()
                shipVel = neutron.vel + Vec2d(-dir.y, dir.x) * (vCirc * 1.05)
                shipAngleRad = atan2(shipVel.y, shipVel.x)
                shipAngVelRad = 0.0
                selectedBodyId = neutron.id
                banner("TANTANGAN 2: Cek balik g vs theta*c^2/r untuk anomali")
            }
            ChallengeScenario.DEAD_ENGINE_CAPTURE -> {
                ship.loadDeadEngineShip()
                val giant = bodies.first { it.id == "gas_giant" }
                val rStart = giant.fixedRadiusR + giant.atmosphereHeightM * 1.45
                shipPos = giant.pos + Vec2d(rStart, 0.0)
                val gAtR = PhysicsEngine.orbitalGravityX(giant.rhoSurface, giant.fixedRadiusR, rStart)
                val vCirc = PhysicsEngine.circularOrbitSpeed(gAtR, rStart)
                // Hyperbolic / eccentric entry grazing upper atmosphere
                shipVel = giant.vel + Vec2d(-220.0, vCirc * 1.18)
                shipAngleRad = atan2(-shipVel.y, -shipVel.x) // heat shield into velocity
                shipAngVelRad = 0.0
                selectedBodyId = giant.id
                banner("TANTANGAN 3: Aerobrake raksasa gas tanpa mesin utama!")
            }
        }

        updateTelemetry(0.0)
        rebuildOrbitPrediction()
    }

    private fun buildProceduralSystem() {
        // Primary central star anchored at origin (R = 8,500 m compact high-density model for real-time navigation)
        val star = CelestialBody(
            id = "star_solx",
            name = "SOL-X Primary",
            type = BodyType.STAR,
            pos = Vec2d.ZERO,
            vel = Vec2d.ZERO,
            fixedRadiusR = 8_500.0,
            rhoSurface = 4.2e12,
            siderealPeriodS = 42_000.0,
            colorCore = 0xFFFFF3C4.toInt(),
            colorGlow = 0xFFFF9800.toInt(),
            radiationIntensity = 1.0
        )
        bodies.add(star)

        fun addOrbitingBody(
            orbitRadius: Double,
            angleRad: Double,
            bodyFactory: (pos: Vec2d, vel: Vec2d) -> CelestialBody
        ): CelestialBody {
            val pos = Vec2d.fromAngle(angleRad, orbitRadius)
            val gAtR = PhysicsEngine.orbitalGravityX(star.rhoSurface, star.fixedRadiusR, orbitRadius)
            val vCirc = PhysicsEngine.circularOrbitSpeed(gAtR, orbitRadius)
            val tangent = Vec2d(-sin(angleRad), cos(angleRad)) * vCirc
            val body = bodyFactory(pos, tangent)
            bodies.add(body)
            return body
        }

        // Starting small orbital station
        addOrbitingBody(48_000.0, -0.35) { p, v ->
            CelestialBody(
                id = "station_kps",
                name = "Stasiun KPS-01",
                type = BodyType.STATION,
                pos = p, vel = v,
                fixedRadiusR = 65.0,
                rhoSurface = 1200.0,
                siderealPeriodS = 240.0,
                colorCore = 0xFF8BE9FF.toInt(),
                colorGlow = 0xFF00BCD4.toInt(),
                parentId = star.id
            )
        }

        // Ringed Gas Giant with thick upper atmosphere for aerobraking
        addOrbitingBody(78_000.0, 0.55) { p, v ->
            CelestialBody(
                id = "gas_giant",
                name = "Aether-IV (Raksasa Gas)",
                type = BodyType.GAS_GIANT,
                pos = p, vel = v,
                fixedRadiusR = 5_200.0,
                rhoSurface = 2.6e12,
                siderealPeriodS = 1800.0,
                colorCore = 0xFFD99A6C.toInt(),
                colorGlow = 0xFF5CE1E6.toInt(),
                atmosphereHeightM = 2_400.0,
                ringInnerR = 7_600.0,
                ringOuterR = 13_400.0,
                parentId = star.id,
                axialTiltDeg = 23f
            )
        }

        // Ice & mineral asteroid belt
        val beltRadii = listOf(42_000.0, 46_500.0, 52_000.0, 56_000.0, 61_000.0, 63_500.0)
        beltRadii.forEachIndexed { i, rOrbit ->
            val angle = -0.18 + i * 0.48
            val isIce = i % 2 == 0
            addOrbitingBody(rOrbit, angle) { p, v ->
                CelestialBody(
                    id = "ast_$i",
                    name = if (isIce) "Es-B$i (H2O)" else "FeNi-B$i (Mineral)",
                    type = if (isIce) BodyType.ASTEROID_ICE else BodyType.ASTEROID_MINERAL,
                    pos = p, vel = v,
                    fixedRadiusR = 260.0 + (i % 3) * 110.0,
                    rhoSurface = if (isIce) 980.0 else 6400.0,
                    siderealPeriodS = 900.0 + i * 240.0,
                    colorCore = if (isIce) 0xFF8BE2FF.toInt() else 0xFFA49B92.toInt(),
                    colorGlow = if (isIce) 0xFF39C6FF.toInt() else 0xFF6B6258.toInt(),
                    parentId = star.id,
                    resourceUnits = 1800.0 + i * 400.0,
                    zElevationM = ((i % 3) - 1) * 900.0
                )
            }
        }

        // Fast-spinning critical asteroid with exact a_cent / g_model = 0.94
        val rhoCrit = 3200.0
        val omegaTarget = sqrt(0.94 * PhysicsConstants.X * rhoCrit)
        val tCrit94 = (2.0 * PI) / omegaTarget
        addOrbitingBody(54_500.0, -0.82) { p, v ->
            CelestialBody(
                id = "ast_spin_crit",
                name = "Kritis-94 (Spin Tinggi)",
                type = BodyType.ASTEROID_MINERAL,
                pos = p, vel = v,
                fixedRadiusR = 520.0,
                rhoSurface = rhoCrit,
                siderealPeriodS = tCrit94,
                colorCore = 0xFFFFB74D.toInt(),
                colorGlow = 0xFFFF6D00.toInt(),
                parentId = star.id,
                resourceUnits = 3200.0
            )
        }

        // Neutron star with extreme gravity, measurable theta/alpha lensing & hidden anomaly offset
        addOrbitingBody(112_000.0, 2.15) { p, v ->
            CelestialBody(
                id = "neutron_vela",
                name = "PSR-Vela (Bintang Neutron)",
                type = BodyType.NEUTRON_STAR,
                pos = p, vel = v,
                fixedRadiusR = 1_100.0,
                rhoSurface = 4.2e16, // produces strong real lensing alpha = 4*theta in f64
                siderealPeriodS = 2.4,
                colorCore = 0xFFE3F7FF.toInt(),
                colorGlow = 0xFF29D9FF.toInt(),
                hiddenAnomalyGravityOffset = 42.0, // detectable via check-back g != theta*c^2/r
                parentId = star.id,
                radiationIntensity = 2.4,
                axialTiltDeg = 32f
            )
        }

        // Gravitational Anomaly / Black Hole (exact 3X Schwarzschild radius r_s!)
        val bhMass = 2.6e30 // ~1.3 solar masses -> r_s ≈ 3,858 m!
        val bhRadius = 2_400.0
        val bhRho = PhysicsEngine.densityFromMassAndRadius(bhMass, bhRadius)
        addOrbitingBody(138_000.0, -2.1) { p, v ->
            CelestialBody(
                id = "bh_singularity",
                name = "Anomali Sag-X (3X BH)",
                type = BodyType.BLACK_HOLE,
                pos = p, vel = v,
                fixedRadiusR = bhRadius,
                rhoSurface = bhRho,
                siderealPeriodS = 18.0,
                colorCore = 0xFF000000.toInt(),
                colorGlow = 0xFF9C6BFF.toInt(),
                hiddenAnomalyGravityOffset = 0.0,
                parentId = star.id,
                radiationIntensity = 1.6,
                axialTiltDeg = 18f
            )
        }

        // Ancient Civilization Ruins
        addOrbitingBody(92_000.0, -1.25) { p, v ->
            CelestialBody(
                id = "ruins_obelisk",
                name = "Reruntuhan Obelisk-Kuno",
                type = BodyType.RUINS,
                pos = p, vel = v,
                fixedRadiusR = 320.0,
                rhoSurface = 8800.0,
                siderealPeriodS = 420.0,
                colorCore = 0xFF52FFC8.toInt(),
                colorGlow = 0xFF00BFA5.toInt(),
                parentId = star.id,
                resourceUnits = 950.0
            )
        }
    }

    /** Total gravitational acceleration at point [p] using strict float64 X formulation. */
    fun totalGravityAccelAt(p: Vec2d, ignoreBodyId: String? = null): Vec2d {
        var ax = 0.0
        var ay = 0.0
        for (b in bodies) {
            if (b.type == BodyType.STATION || b.id == ignoreBodyId) continue
            val dx = b.pos.x - p.x
            val dy = b.pos.y - p.y
            val distSq = dx * dx + dy * dy
            if (distSq < 1.0) continue
            val dist = sqrt(distSq)
            val g = PhysicsEngine.orbitalGravityX(b.rhoSurface, b.fixedRadiusR, dist) + b.hiddenAnomalyGravityOffset
            val scale = g / dist
            ax += dx * scale
            ay += dy * scale
        }
        return Vec2d(ax, ay)
    }

    /** Advance simulation by real frame delta [realDtSeconds] scaled by [timeWarp]. */
    fun step(realDtSeconds: Double) {
        if (paused || collapsedInHorizon) return
        val dtClamped = realDtSeconds.coerceIn(0.0, 0.05)

        if (statusTimer > 0.0) {
            statusTimer -= dtClamped
        }
        lastImpactStrength = (lastImpactStrength - dtClamped * 3.0).coerceAtLeast(0.0)

        val simDtTotal = dtClamped * timeWarp
        // Adaptive sub-stepping to keep Velocity Verlet stable near steep gravity wells
        val maxSubStep = when {
            timeWarp <= 1.0 -> 1.0 / 60.0
            timeWarp <= 10.0 -> 0.08
            timeWarp <= 100.0 -> 0.45
            else -> 2.0
        }
        val steps = (simDtTotal / maxSubStep).toInt().coerceIn(1, 24)
        val dt = simDtTotal / steps

        val star = bodies.firstOrNull { it.type == BodyType.STAR }

        for (s in 0 until steps) {
            simTimeS += dt

            // 1. Advance celestial bodies orbiting the star (symplectic Verlet)
            if (star != null) {
                for (b in bodies) {
                    b.rotationRad = (b.rotationRad + b.omega * dt) % (2.0 * PI)
                    if (b.id == star.id) continue
                    val a0 = bodyAccelFromStar(b.pos, star)
                    b.pos += b.vel * dt + a0 * (0.5 * dt * dt)
                    val a1 = bodyAccelFromStar(b.pos, star)
                    b.vel += (a0 + a1) * (0.5 * dt)
                }
            }

            // 2. Ship thrust, RCS, SAS & off-axis CoM torque
            val props = ship.props
            var shipForce = Vec2d.ZERO
            var angAccel = 0.0

            val canThrust = props.totalThrustN > 0.0 && (mode == GameMode.CREATIVE || ship.fuelKg > 0.0)
            if (canThrust && inputThrust > 0.01) {
                val throttle = inputThrust.coerceIn(0.0, 1.0)
                val thrustDir = Vec2d.fromAngle(shipAngleRad)
                shipForce += thrustDir * (props.totalThrustN * throttle)
                angAccel += (props.thrustTorquePerUnit * throttle) / props.momentOfInertia
                if (mode == GameMode.SURVIVAL) {
                    val burnKg = throttle * (props.totalThrustN / 3200.0) * dt
                    ship.fuelKg = (ship.fuelKg - burnKg).coerceAtLeast(0.0)
                }
            }

            val rcsForce = props.totalRcsForceN.coerceAtLeast(450.0)
            if (abs(inputRcsX) > 0.01 || abs(inputRcsY) > 0.01) {
                val fwd = Vec2d.fromAngle(shipAngleRad)
                val right = Vec2d(-fwd.y, fwd.x)
                shipForce += (fwd * inputRcsX + right * inputRcsY) * rcsForce
            }

            var turnCmd = inputTurn
            if (abs(turnCmd) < 0.05 && sasMode != SasMode.OFF) {
                turnCmd = computeSasTurnCommand()
            }
            angAccel += (turnCmd * rcsForce * 2.4) / props.momentOfInertia

            // Aerobraking drag & local heat shield load inside atmospheres
            aerobrakingHeatWatts = 0.0
            for (b in bodies) {
                if (b.atmosphereHeightM <= 0.0) continue
                val rel = shipPos - b.pos
                val dist = rel.length()
                val alt = dist - b.fixedRadiusR
                if (alt in 0.0..b.atmosphereHeightM) {
                    val vRel = shipVel - b.vel
                    val speed = vRel.length()
                    val densityFactor = exp(-alt / (b.atmosphereHeightM * 0.28))
                    val dragMag = 0.00055 * densityFactor * speed * speed * props.totalMassKg
                    if (speed > 1.0) {
                        shipForce += vRel * (-dragMag / speed)
                    }
                    aerobrakingHeatWatts += dragMag * speed * 0.025
                }
            }

            // 3. Symplectic Velocity Verlet for spacecraft
            val grav0 = totalGravityAccelAt(shipPos)
            val a0 = grav0 + shipForce / props.totalMassKg
            shipPos += shipVel * dt + a0 * (0.5 * dt * dt)
            val grav1 = totalGravityAccelAt(shipPos)
            val a1 = grav1 + shipForce / props.totalMassKg
            shipVel += (a0 + a1) * (0.5 * dt)

            shipAngVelRad += angAccel * dt
            if (sasMode == SasMode.HOLD && abs(inputTurn) < 0.05) {
                shipAngVelRad *= (1.0 - (dt * 2.2).coerceAtMost(0.9))
            } else {
                shipAngVelRad *= (1.0 - (dt * 0.12).coerceAtMost(0.5))
            }
            shipAngleRad += shipAngVelRad * dt

            // 3D pitch & vertical elevation control
            if (abs(inputPitch) > 0.05) {
                shipPitchRad = (shipPitchRad + inputPitch * 1.15 * dt).coerceIn(-1.15, 1.15)
            }
            if (canThrust && inputThrust > 0.01 && abs(shipPitchRad) > 0.02) {
                val vzAccel = sin(shipPitchRad) * (props.totalThrustN * inputThrust / props.totalMassKg) * 0.65
                shipVelZ += vzAccel * dt
            }
            shipVelZ *= (1.0 - (dt * 0.15).coerceAtMost(0.4))
            shipAltZ = (shipAltZ + shipVelZ * dt).coerceIn(-18_000.0, 18_000.0)

            // 4. Collisions, horizon collapse (r < r_s), docking
            handleBodyInteractions(dt)
        }

        // Update thermal load, survival O2, tools & telemetry
        if (aerobrakingHeatWatts > 50.0) {
            ship.applyLocalThermalLoad(aerobrakingHeatWatts, dtClamped, frontBias = true)
            if (scenario == ChallengeScenario.DEAD_ENGINE_CAPTURE && !scenarioCompleted) {
                val giant = bodies.firstOrNull { it.id == "gas_giant" }
                if (giant != null && (shipVel - giant.vel).length() < 900.0 && (shipPos - giant.pos).length() < giant.fixedRadiusR + giant.atmosphereHeightM * 2.5) {
                    scenarioCompleted = true
                    credits += 1200
                    banner("TANTANGAN 3 SELESAI! Orbit tertangkap via aerobraking (+1200 cr)")
                }
            }
        } else {
            ship.coolAndRefresh(dtClamped)
        }

        if (mode == GameMode.SURVIVAL) {
            val o2Rate = if (dockedStation) -12.0 else 0.035
            ship.oxygenPct = (ship.oxygenPct - o2Rate * dtClamped).coerceIn(0.0, 100.0)
            // Passive ice-to-fuel electrolysis when power is positive
            if (ship.props.netPowerWatts > 0.0 && ship.iceKg > 0.5 && ship.fuelKg < ship.props.fuelCapacityKg) {
                val conv = (dtClamped * 3.5).coerceAtMost(ship.iceKg).coerceAtMost(ship.props.fuelCapacityKg - ship.fuelKg)
                ship.iceKg -= conv
                ship.fuelKg += conv * 0.92
            }
        }

        updateToolsAndParticles(dtClamped)
        updateTelemetry(dtClamped)

        predAccum += dtClamped
        if (predAccum >= 0.18) {
            predAccum = 0.0
            rebuildOrbitPrediction()
        }
    }

    private fun bodyAccelFromStar(pos: Vec2d, star: CelestialBody): Vec2d {
        val d = star.pos - pos
        val dist = d.length()
        if (dist < 1.0) return Vec2d.ZERO
        val g = PhysicsEngine.orbitalGravityX(star.rhoSurface, star.fixedRadiusR, dist)
        return d * (g / dist)
    }

    private fun computeSasTurnCommand(): Double {
        val ref = bodies.firstOrNull { it.id == (selectedBodyId ?: nearestBodyId) }
        val vRel = if (ref != null) shipVel - ref.vel else shipVel
        val targetAngle = when (sasMode) {
            SasMode.PROGRADE -> if (vRel.length() > 1.0) atan2(vRel.y, vRel.x) else shipAngleRad
            SasMode.RETROGRADE -> if (vRel.length() > 1.0) atan2(-vRel.y, -vRel.x) else shipAngleRad
            SasMode.HOLD, SasMode.OFF -> shipAngleRad
        }
        var err = targetAngle - shipAngleRad
        while (err > PI) err -= 2.0 * PI
        while (err < -PI) err += 2.0 * PI
        return (err * 2.8 - shipAngVelRad * 1.9).coerceIn(-1.0, 1.0)
    }

    private fun handleBodyInteractions(dt: Double) {
        dockedStation = false
        for (b in bodies) {
            val rel = shipPos - b.pos
            val dist = rel.length()
            if (b.type == BodyType.STATION) {
                if (dist < b.fixedRadiusR + 260.0) {
                    dockedStation = true
                    if (mode == GameMode.SURVIVAL && ship.fuelKg < ship.props.fuelCapacityKg) {
                        ship.fuelKg = (ship.fuelKg + 80.0 * dt).coerceAtMost(ship.props.fuelCapacityKg)
                    }
                }
                continue
            }

            // Black hole / compact object horizon collapse check: r < r_s
            val rS = b.schwarzschildRs
            if (b.type == BodyType.BLACK_HOLE && PhysicsEngine.isInsideEventHorizon(dist, rS)) {
                collapsedInHorizon = true
                banner("KOLAPS HORIZON! r (${"%.1f".format(dist)} m) < r_s (${"%.1f".format(rS)} m)")
                return
            }

            // Solid surface collision & bounce with local structural damage
            val minDist = b.fixedRadiusR + 6.0
            if (dist < minDist && dist > 0.001) {
                val normal = rel / dist
                shipPos = b.pos + normal * minDist
                val vRel = shipVel - b.vel
                val vn = vRel.dot(normal)
                if (vn < 0.0) {
                    val impact = abs(vn)
                    shipVel = b.vel + (vRel - normal * (1.35 * vn))
                    if (impact > 18.0 && mode == GameMode.SURVIVAL) {
                        lastImpactStrength = (impact / 80.0).coerceIn(0.2, 1.0)
                        ship.applyLocalThermalLoad(impact * 8000.0, 0.25, frontBias = false)
                        val victim = ship.modules.filter { it.isAlive() && (it.gx != 0 || it.gy != 0) }.randomOrNull(rng)
                        if (victim != null) {
                            victim.integrity = (victim.integrity - impact * 0.45).coerceAtLeast(0.0)
                            ship.refreshProperties()
                            banner("KERUSAKAN LOKAL: ${victim.def.shortCode} terkena benturan!")
                        }
                    }
                }
            }
        }
    }

    private fun updateToolsAndParticles(dt: Double) {
        miningBeamTarget = null

        // Spin-shedding particles emitted from rapidly spinning asteroids (a_cent / g >= 0.88)
        for (b in bodies) {
            if (b.isShedding && particles.size < 160 && rng.nextDouble() < 0.45) {
                val angle = rng.nextDouble() * 2.0 * PI
                val dir = Vec2d.fromAngle(angle)
                val tangential = Vec2d(-dir.y, dir.x) * (b.omega * b.fixedRadiusR * 1.15)
                particles.add(
                    DebrisParticle(
                        pos = b.pos + dir * (b.fixedRadiusR + 5.0),
                        vel = b.vel + dir * 24.0 + tangential,
                        life = 0.0,
                        maxLife = 2.6 + rng.nextDouble() * 1.5,
                        color = 0xFFFFB74D.toInt(),
                        sizePx = 3.0f
                    )
                )
            }
        }

        // Mining laser
        if (miningActive && ship.props.hasMiner) {
            val target = bodies.firstOrNull {
                (it.type == BodyType.ASTEROID_ICE || it.type == BodyType.ASTEROID_MINERAL || it.type == BodyType.RUINS) &&
                    it.remainingResource > 0.0 &&
                    (it.pos - shipPos).length() < it.fixedRadiusR + 2_200.0
            }
            if (target != null) {
                miningBeamTarget = target.pos
                val rate = 65.0 * dt
                val mined = rate.coerceAtMost(target.remainingResource)
                target.remainingResource -= mined
                if (target.type == BodyType.ASTEROID_ICE) {
                    ship.iceKg = (ship.iceKg + mined).coerceAtMost(ship.props.iceCapacityKg.coerceAtLeast(100.0))
                } else {
                    ship.mineralKg += mined
                }
                if (rng.nextDouble() < 0.5 && particles.size < 180) {
                    particles.add(
                        DebrisParticle(
                            pos = target.pos + Vec2d(rng.nextDouble(-target.fixedRadiusR, target.fixedRadiusR) * 0.5, rng.nextDouble(-target.fixedRadiusR, target.fixedRadiusR) * 0.5),
                            vel = target.vel + (shipPos - target.pos).normalized() * 140.0,
                            life = 0.0,
                            maxLife = 0.9,
                            color = if (target.type == BodyType.ASTEROID_ICE) 0xFF64E6FF.toInt() else 0xFFFFC107.toInt(),
                            sizePx = 2.5f
                        )
                    )
                }
            }
        }

        // Scientific deep scanner
        if (scanningActive && ship.props.hasScanner) {
            val target = bodies.filter { it.type != BodyType.STATION && !it.scanned }
                .minByOrNull { (it.pos - shipPos).length() - it.fixedRadiusR }
            if (target != null) {
                val dist = (target.pos - shipPos).length()
                val range = target.fixedRadiusR + 18_000.0
                if (dist <= range) {
                    target.scanProgress = (target.scanProgress + dt * 0.45).coerceAtMost(1.0)
                    if (target.scanProgress >= 1.0) {
                        target.scanned = true
                        createScanRecord(target)
                    }
                }
            }
        }

        // Advance particles
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            p.pos += p.vel * dt
            if (p.life >= p.maxLife) it.remove()
        }
    }

    private fun createScanRecord(b: CelestialBody) {
        val (faction, value, summary) = when (b.type) {
            BodyType.BLACK_HOLE -> Triple(
                FactionId.ARSIPARIS, 1400,
                "r_s(3X)=${"%.0f".format(b.schwarzschildRs)}m"
            )
            BodyType.NEUTRON_STAR -> Triple(
                FactionId.ARSIPARIS, 1100,
                "Anomali cek balik g terdeteksi!"
            )
            BodyType.RUINS -> Triple(
                FactionId.KARANTINA, 950,
                "Sinyal artefak & kappa lokal"
            )
            BodyType.GAS_GIANT -> Triple(
                FactionId.JPB, 520,
                "Profil atmosfer aerobraking"
            )
            BodyType.ASTEROID_MINERAL -> Triple(
                FactionId.KPS, if (b.isShedding) 850 else 320,
                "a_cent/g=${"%.2f".format(b.centrifugalRatioSurf)}"
            )
            else -> Triple(FactionId.KPS, 280, "Densitas rho=${"%.0f".format(b.rhoSurface)} kg/m³")
        }
        scanRecords.add(ScanRecord(b.id, b.name, faction, value, summary))
        banner("PINDAI SELESAI: ${b.name} (+$value cr siap dijual)")

        if (scenario == ChallengeScenario.CRITICAL_SPIN && b.id == "ast_spin_crit") {
            scenarioCompleted = true
            credits += 900
            banner("TANTANGAN 1 SELESAI! Data asteroid kritis diamankan (+900 cr)")
        } else if (scenario == ChallengeScenario.BLIND_FLY_ANOMALY && b.id == "neutron_vela") {
            scenarioCompleted = true
            credits += 1500
            banner("TANTANGAN 2 SELESAI! Anomali gravitasi dipetakan (+1500 cr)")
        }
    }

    fun updateTelemetry(dt: Double) {
        criticalDensityRhoC = PhysicsEngine.criticalDensity(sectorHubbleH)
        if (bodies.isEmpty()) return
        val nearest = bodies.filter { it.type != BodyType.STATION }
            .minByOrNull { (it.pos - shipPos).length() - it.fixedRadiusR }
            ?: bodies.first()
        nearestBodyId = nearest.id

        val focusBody = bodies.firstOrNull { it.id == selectedBodyId } ?: nearest
        val dist = (shipPos - focusBody.pos).length()
        lastTelemetry = PhysicsEngine.computeTelemetry(
            bodyId = focusBody.id,
            fixedRadiusR = focusBody.fixedRadiusR,
            rhoSurface = focusBody.rhoSurface,
            siderealPeriodS = focusBody.siderealPeriodS,
            orbitalR = dist,
            hiddenAnomalyGravityOffset = focusBody.hiddenAnomalyGravityOffset
        )
    }

    fun rebuildOrbitPrediction() {
        orbitPrediction.clear()
        var p = shipPos
        var v = shipVel
        val ref = bodies.firstOrNull { it.type == BodyType.STAR } ?: return
        val dist0 = (p - ref.pos).length().coerceAtLeast(100.0)
        val dtPred = (dist0 / 9000.0).coerceIn(0.6, 8.0)

        var a = totalGravityAccelAt(p)
        for (i in 0 until 72) {
            p += v * dtPred + a * (0.5 * dtPred * dtPred)
            val aNext = totalGravityAccelAt(p)
            v += (a + aNext) * (0.5 * dtPred)
            a = aNext
            orbitPrediction.add(p)
        }
    }

    fun sellAllDataAndResources(): Int {
        var earned = 0
        for (rec in scanRecords) {
            if (!rec.sold) {
                rec.sold = true
                earned += rec.valueCredits
            }
        }
        if (ship.mineralKg > 1.0) {
            earned += (ship.mineralKg * 1.8).toInt()
            ship.mineralKg = 0.0
        }
        credits += earned
        if (earned > 0) {
            banner("TERJUAL: +$earned cr ke faksi independen")
        } else {
            banner("Belum ada data pindaian / mineral untuk dijual")
        }
        return earned
    }

    fun repairAndRefuelAtStation() {
        ship.repairAll()
        ship.fuelKg = ship.props.fuelCapacityKg
        ship.oxygenPct = 100.0
        banner("Stasiun KPS-01: Lambung diperbaiki & tangki penuh")
    }

    // Creative Sandbox Tools
    fun spawnBodyNearShip(type: BodyType) {
        if (mode != GameMode.CREATIVE) return
        val spawnPos = shipPos + Vec2d.fromAngle(shipAngleRad, 4_500.0)
        val star = bodies.firstOrNull { it.type == BodyType.STAR }
        val vel = if (star != null) {
            val dist = (spawnPos - star.pos).length().coerceAtLeast(1000.0)
            val g = PhysicsEngine.orbitalGravityX(star.rhoSurface, star.fixedRadiusR, dist)
            val vCirc = PhysicsEngine.circularOrbitSpeed(g, dist)
            val ang = atan2(spawnPos.y - star.pos.y, spawnPos.x - star.pos.x)
            Vec2d(-sin(ang), cos(ang)) * vCirc
        } else Vec2d.ZERO

        val idx = spawnCounter++
        val body = when (type) {
            BodyType.BLACK_HOLE -> CelestialBody(
                "bh_spawn_$idx", "Anomali-$idx", type, spawnPos, vel,
                fixedRadiusR = 1200.0, rhoSurface = 3.2e17, siderealPeriodS = 10.0,
                colorCore = 0xFF000000.toInt(), colorGlow = 0xFFB388FF.toInt()
            )
            BodyType.NEUTRON_STAR -> CelestialBody(
                "ns_spawn_$idx", "Pulsar-$idx", type, spawnPos, vel,
                fixedRadiusR = 700.0, rhoSurface = 5.5e16, siderealPeriodS = 1.5,
                colorCore = 0xFFFFFFFF.toInt(), colorGlow = 0xFF00E5FF.toInt(),
                hiddenAnomalyGravityOffset = 25.0
            )
            BodyType.GAS_GIANT -> CelestialBody(
                "gg_spawn_$idx", "Gas-$idx", type, spawnPos, vel,
                fixedRadiusR = 2600.0, rhoSurface = 1.8e12, siderealPeriodS = 600.0,
                colorCore = 0xFFE6A57E.toInt(), colorGlow = 0xFF64FFDA.toInt(),
                atmosphereHeightM = 1200.0, ringInnerR = 3800.0, ringOuterR = 6400.0
            )
            else -> CelestialBody(
                "ast_spawn_$idx", "Asteroid-$idx", BodyType.ASTEROID_ICE, spawnPos, vel,
                fixedRadiusR = 320.0, rhoSurface = 1100.0, siderealPeriodS = 140.0,
                colorCore = 0xFF8BE2FF.toInt(), colorGlow = 0xFF40C4FF.toInt(),
                resourceUnits = 2000.0
            )
        }
        bodies.add(body)
        selectedBodyId = body.id
        banner("SPAWN: ${body.name} (Mode Kreatif)")
    }

    fun banner(msg: String) {
        statusBanner = msg
        statusTimer = 4.5
    }
}

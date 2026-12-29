package com.horizon64.sim.model

enum class ModuleCategory {
    FRAME, HABITAT, POWER, TANK, PROPULSION, RCS, UTILITY, THERMAL
}

data class ModuleDef(
    val id: String,
    val name: String,
    val shortCode: String,
    val category: ModuleCategory,
    val dryMassKg: Double,
    val powerWatts: Double, // positive = generates, negative = consumes
    val fuelCapacityKg: Double = 0.0,
    val iceCapacityKg: Double = 0.0,
    val thrustN: Double = 0.0,
    val rcsForceN: Double = 0.0,
    val heatDissipationW: Double = 150.0,
    val heatResistance: Double = 1.0, // higher = better aerobraking heat shield
    val maxIntegrity: Double = 100.0,
    val costCredits: Int = 50,
    val colorHex: Int
)

object ModuleCatalog {
    val ALL: List<ModuleDef> = listOf(
        ModuleDef(
            id = "pod_eva_core",
            name = "EVA Cockpit Core",
            shortCode = "POD",
            category = ModuleCategory.HABITAT,
            dryMassKg = 1450.0,
            powerWatts = -180.0,
            rcsForceN = 900.0,
            heatDissipationW = 300.0,
            heatResistance = 1.6,
            maxIntegrity = 160.0,
            costCredits = 0,
            colorHex = 0xFF56C2FF.toInt()
        ),
        ModuleDef(
            id = "frame_truss_1m",
            name = "Truss Frame 1m",
            shortCode = "TRS",
            category = ModuleCategory.FRAME,
            dryMassKg = 120.0,
            powerWatts = 0.0,
            heatDissipationW = 120.0,
            heatResistance = 1.1,
            maxIntegrity = 90.0,
            costCredits = 20,
            colorHex = 0xFF7B8FA1.toInt()
        ),
        ModuleDef(
            id = "frame_hull_plated",
            name = "Plated Heat Hull",
            shortCode = "HUL",
            category = ModuleCategory.FRAME,
            dryMassKg = 380.0,
            powerWatts = 0.0,
            heatDissipationW = 240.0,
            heatResistance = 3.2,
            maxIntegrity = 220.0,
            costCredits = 65,
            colorHex = 0xFFB0BEC5.toInt()
        ),
        ModuleDef(
            id = "reactor_rtg_mk1",
            name = "RTG Reactor Mk1",
            shortCode = "RTG",
            category = ModuleCategory.POWER,
            dryMassKg = 620.0,
            powerWatts = 1200.0,
            heatDissipationW = 100.0,
            heatResistance = 1.3,
            maxIntegrity = 110.0,
            costCredits = 240,
            colorHex = 0xFFFFB74D.toInt()
        ),
        ModuleDef(
            id = "solar_wing_small",
            name = "Solar Wing",
            shortCode = "SOL",
            category = ModuleCategory.POWER,
            dryMassKg = 95.0,
            powerWatts = 650.0,
            heatDissipationW = 180.0,
            heatResistance = 0.45,
            maxIntegrity = 40.0,
            costCredits = 110,
            colorHex = 0xFF3A7DFF.toInt()
        ),
        ModuleDef(
            id = "tank_ice_h2o",
            name = "H2O Ice Tank",
            shortCode = "ICE",
            category = ModuleCategory.TANK,
            dryMassKg = 210.0,
            powerWatts = 0.0,
            iceCapacityKg = 1600.0,
            heatDissipationW = 140.0,
            heatResistance = 1.0,
            maxIntegrity = 95.0,
            costCredits = 80,
            colorHex = 0xFF64E6FF.toInt()
        ),
        ModuleDef(
            id = "tank_lox_lh2",
            name = "LOX/LH2 Tank",
            shortCode = "FUE",
            category = ModuleCategory.TANK,
            dryMassKg = 260.0,
            powerWatts = 0.0,
            fuelCapacityKg = 2000.0,
            heatDissipationW = 110.0,
            heatResistance = 0.85,
            maxIntegrity = 85.0,
            costCredits = 120,
            colorHex = 0xFFFF8A65.toInt()
        ),
        ModuleDef(
            id = "engine_chem_mod1",
            name = "Chemical Thruster",
            shortCode = "ENG",
            category = ModuleCategory.PROPULSION,
            dryMassKg = 480.0,
            powerWatts = -60.0,
            thrustN = 95_000.0,
            heatDissipationW = 280.0,
            heatResistance = 2.0,
            maxIntegrity = 140.0,
            costCredits = 180,
            colorHex = 0xFFFF5252.toInt()
        ),
        ModuleDef(
            id = "rcs_quad_block",
            name = "RCS Quad Block",
            shortCode = "RCS",
            category = ModuleCategory.RCS,
            dryMassKg = 45.0,
            powerWatts = -25.0,
            rcsForceN = 4500.0,
            heatDissipationW = 90.0,
            heatResistance = 1.1,
            maxIntegrity = 70.0,
            costCredits = 55,
            colorHex = 0xFFE0E0E0.toInt()
        ),
        ModuleDef(
            id = "tool_laser_weld",
            name = "Laser Welder",
            shortCode = "WLD",
            category = ModuleCategory.UTILITY,
            dryMassKg = 110.0,
            powerWatts = -400.0,
            heatDissipationW = 140.0,
            heatResistance = 1.0,
            maxIntegrity = 80.0,
            costCredits = 130,
            colorHex = 0xFFFFEA00.toInt()
        ),
        ModuleDef(
            id = "tool_mining_drill",
            name = "Mining Laser",
            shortCode = "MIN",
            category = ModuleCategory.UTILITY,
            dryMassKg = 290.0,
            powerWatts = -750.0,
            heatDissipationW = 160.0,
            heatResistance = 1.2,
            maxIntegrity = 100.0,
            costCredits = 160,
            colorHex = 0xFFFF9100.toInt()
        ),
        ModuleDef(
            id = "sensor_grav_opt",
            name = "Grav-Opt Scanner",
            shortCode = "SCN",
            category = ModuleCategory.UTILITY,
            dryMassKg = 85.0,
            powerWatts = -150.0,
            heatDissipationW = 120.0,
            heatResistance = 0.9,
            maxIntegrity = 75.0,
            costCredits = 150,
            colorHex = 0xFF00E5B0.toInt()
        ),
        ModuleDef(
            id = "radiator_fin_sm",
            name = "Radiator Fin",
            shortCode = "RAD",
            category = ModuleCategory.THERMAL,
            dryMassKg = 75.0,
            powerWatts = -10.0,
            heatDissipationW = 1900.0,
            heatResistance = 0.95,
            maxIntegrity = 60.0,
            costCredits = 70,
            colorHex = 0xFF8C9EFF.toInt()
        ),
        ModuleDef(
            id = "hab_dock_collar",
            name = "Docking Collar",
            shortCode = "DCK",
            category = ModuleCategory.HABITAT,
            dryMassKg = 220.0,
            powerWatts = -40.0,
            heatDissipationW = 150.0,
            heatResistance = 1.5,
            maxIntegrity = 130.0,
            costCredits = 90,
            colorHex = 0xFF80CBC4.toInt()
        )
    )

    val BY_ID: Map<String, ModuleDef> = ALL.associateBy { it.id }

    fun get(id: String): ModuleDef = BY_ID[id] ?: error("Unknown module id: $id")
}

package com.horizon64.sim.model

import com.horizon64.sim.physics.PhysicsEngine
import com.horizon64.sim.physics.Vec2d

enum class BodyType {
    STAR,
    STATION,
    ASTEROID_ICE,
    ASTEROID_MINERAL,
    GAS_GIANT,
    NEUTRON_STAR,
    BLACK_HOLE,
    RUINS
}

enum class FactionId(val displayName: String, val focus: String) {
    KPS("KPS (Pelombong Sabuk)", "Beli bijih es & mineral"),
    ARSIPARIS("Arsiparis Lensa", "Beli data theta/alpha/kappa"),
    JPB("Jaringan Perintis", "Pasokan bahan bakar & suku cadang"),
    KARANTINA("Otoritas Relik", "Data reruntuhan & anomali")
}

/**
 * Celestial entity separating fixed physical radius (fixedRadiusR = R)
 * from dynamic orbital position (pos = Vec2d(x, y) in float64 meters).
 */
class CelestialBody(
    val id: String,
    val name: String,
    val type: BodyType,
    var pos: Vec2d,
    var vel: Vec2d,
    val fixedRadiusR: Double,
    var rhoSurface: Double,
    var siderealPeriodS: Double,
    val colorCore: Int,
    val colorGlow: Int,
    val atmosphereHeightM: Double = 0.0,
    val ringInnerR: Double = 0.0,
    val ringOuterR: Double = 0.0,
    val hiddenAnomalyGravityOffset: Double = 0.0,
    val parentId: String? = null,
    val resourceUnits: Double = 0.0,
    var scanned: Boolean = false,
    var scanProgress: Double = 0.0,
    var rotationRad: Double = 0.0,
    val radiationIntensity: Double = 0.0,
    val zElevationM: Double = 0.0,
    val axialTiltDeg: Float = 0f
) {
    val massKg: Double
        get() = PhysicsEngine.massFromDensityAndRadius(rhoSurface, fixedRadiusR)

    val schwarzschildRs: Double
        get() = PhysicsEngine.schwarzschildRadiusFromMass3X(massKg)

    val omega: Double
        get() = PhysicsEngine.angularVelocity(siderealPeriodS)

    val centrifugalRatioSurf: Double
        get() = PhysicsEngine.centrifugalRatioSurface(omega, rhoSurface)

    val isShedding: Boolean
        get() = (type == BodyType.ASTEROID_ICE || type == BodyType.ASTEROID_MINERAL) &&
            centrifugalRatioSurf >= 0.88

    var remainingResource: Double = resourceUnits
}

data class DebrisParticle(
    var pos: Vec2d,
    var vel: Vec2d,
    var life: Double,
    val maxLife: Double,
    val color: Int,
    val sizePx: Float
)

data class ScanRecord(
    val bodyId: String,
    val bodyName: String,
    val faction: FactionId,
    val valueCredits: Int,
    val summary: String,
    var sold: Boolean = false
)

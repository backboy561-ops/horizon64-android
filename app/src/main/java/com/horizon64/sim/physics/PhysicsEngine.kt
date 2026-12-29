package com.horizon64.sim.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Verified float64 physics engine enforcing X = (4/3)*pi*G equivalence
 * and strictly separating fixed physical radius (R) from radial/orbital distance (r).
 */
object PhysicsEngine {

    // -------------------------------------------------------------------------
    // 1. Mass, Density, Surface Gravity (R) & Orbital Gravity (r)
    // -------------------------------------------------------------------------

    /** Compute sphere mass from mean density and fixed physical radius R [kg]. */
    fun massFromDensityAndRadius(rho: Double, radiusR: Double): Double =
        (4.0 / 3.0) * PI * rho * radiusR * radiusR * radiusR

    /** Compute mean density from mass and fixed physical radius R [kg/m^3]. */
    fun densityFromMassAndRadius(mass: Double, radiusR: Double): Double =
        mass / ((4.0 / 3.0) * PI * radiusR * radiusR * radiusR)

    /** Effective enclosed mean density at orbital distance r >= R [kg/m^3]. */
    fun effectiveDensityAtRadius(rhoSurface: Double, radiusR: Double, orbitalR: Double): Double {
        if (orbitalR <= 0.0) return 0.0
        val ratio = radiusR / orbitalR
        return rhoSurface * ratio * ratio * ratio
    }

    /** Surface gravity via X identity: g = X * rho * R [m/s^2]. */
    fun surfaceGravityX(rho: Double, radiusR: Double): Double =
        PhysicsConstants.X * rho * radiusR

    /** Surface gravity via G reference: g = G * M / R^2 [m/s^2]. */
    fun surfaceGravityG(mass: Double, radiusR: Double): Double =
        PhysicsConstants.G * mass / (radiusR * radiusR)

    /** Surface gravity via escape velocity: g = v_escape^2 / (2 * R) [m/s^2]. */
    fun surfaceGravityFromVescape(vEscape: Double, radiusR: Double): Double =
        (vEscape * vEscape) / (2.0 * radiusR)

    /**
     * Gravity magnitude at arbitrary radial/orbital distance r [m/s^2].
     * Strictly separates physical radius R from orbital radius r.
     */
    fun orbitalGravityX(rhoSurface: Double, radiusR: Double, orbitalR: Double): Double {
        if (orbitalR <= 0.0) return 0.0
        return if (orbitalR >= radiusR) {
            PhysicsConstants.X * rhoSurface * (radiusR * radiusR * radiusR) / (orbitalR * orbitalR)
        } else {
            // Inside uniform sphere approximation: g_in(r) = X * rho * r
            PhysicsConstants.X * rhoSurface * orbitalR
        }
    }

    /** Reference orbital gravity via G: g(r) = G * M / r^2 [m/s^2]. */
    fun orbitalGravityG(mass: Double, orbitalR: Double): Double =
        if (orbitalR > 0.0) PhysicsConstants.G * mass / (orbitalR * orbitalR) else 0.0

    /** v_escape^2 = 2 * g * R [m^2/s^2]. */
    fun escapeVelocitySqFromGR(g: Double, radiusR: Double): Double = 2.0 * g * radiusR

    /** v_escape^2 = 2 * X * rho * R^2 [m^2/s^2]. */
    fun escapeVelocitySqFromXRhoR(rho: Double, radiusR: Double): Double =
        2.0 * PhysicsConstants.X * rho * radiusR * radiusR

    /** v_escape^2 = 2 * theta * c^2 [m^2/s^2]. */
    fun escapeVelocitySqFromTheta(theta: Double): Double =
        2.0 * theta * PhysicsConstants.C2

    /** Escape velocity magnitude [m/s]. */
    fun escapeVelocityFromXRhoR(rho: Double, radiusR: Double): Double =
        sqrt(escapeVelocitySqFromXRhoR(rho, radiusR).coerceAtLeast(0.0))

    /** Escape velocity at orbital distance r [m/s]. */
    fun orbitalEscapeVelocity(gAtR: Double, orbitalR: Double): Double =
        sqrt((2.0 * gAtR * orbitalR).coerceAtLeast(0.0))

    /** Inverse scanner density: rho = v_escape^2 / (2 * X * R^2) [kg/m^3]. */
    fun densityFromEscapeVelocity(vEscape: Double, radiusR: Double): Double =
        (vEscape * vEscape) / (2.0 * PhysicsConstants.X * radiusR * radiusR)

    /** Circular orbital velocity at radial distance r: v_circ = sqrt(g(r) * r) [m/s]. */
    fun circularOrbitSpeed(gAtR: Double, orbitalR: Double): Double =
        sqrt((gAtR * orbitalR).coerceAtLeast(0.0))

    // -------------------------------------------------------------------------
    // 2. Black Hole Bound (3X) & Event Horizon Collapse
    // -------------------------------------------------------------------------

    /** r_s = 2 * g(r) * r^2 / c^2 [m]. Invariant with r outside the body. */
    fun schwarzschildRadiusFromGR(gAtR: Double, orbitalR: Double): Double =
        2.0 * gAtR * orbitalR * orbitalR / PhysicsConstants.C2

    /** r_s = 2 * theta(r) * r [m]. */
    fun schwarzschildRadiusFromTheta(theta: Double, orbitalR: Double): Double =
        2.0 * theta * orbitalR

    /** r_s = 3 * X * M / (2 * pi * c^2) [m]. Exact 3X equivalence of 2GM/c^2. */
    fun schwarzschildRadiusFromMass3X(mass: Double): Double =
        3.0 * PhysicsConstants.X * mass / (2.0 * PI * PhysicsConstants.C2)

    /** M = 2 * pi * c^2 * r_s / (3 * X) [kg]. */
    fun massFromSchwarzschildRadius3X(rS: Double): Double =
        2.0 * PI * PhysicsConstants.C2 * rS / (3.0 * PhysicsConstants.X)

    /** Event horizon collapse check: r < r_s. */
    fun isInsideEventHorizon(orbitalR: Double, rS: Double): Boolean = orbitalR < rS

    // -------------------------------------------------------------------------
    // 3. Light Bending, Gravitational Potential Parameter (theta) & Lensing
    // -------------------------------------------------------------------------

    /** theta = g(r) * r / c^2 [dimensionless]. */
    fun thetaFromGR(gAtR: Double, orbitalR: Double): Double =
        gAtR * orbitalR / PhysicsConstants.C2

    /** theta = X * rho_eff * r^2 / c^2 [dimensionless]. */
    fun thetaFromXRhoEffR(rhoEff: Double, orbitalR: Double): Double =
        PhysicsConstants.X * rhoEff * orbitalR * orbitalR / PhysicsConstants.C2

    /** theta = r_s / (2 * r) [dimensionless]. */
    fun thetaFromRs(rS: Double, orbitalR: Double): Double =
        if (orbitalR > 0.0) rS / (2.0 * orbitalR) else Double.POSITIVE_INFINITY

    /** Weak/effective deflection angle alpha = 4 * theta [rad]. */
    fun deflectionAlpha(theta: Double): Double = 4.0 * theta

    /** Check-back gravity for anomaly detection & telemetry verification: g = theta * c^2 / r. */
    fun gravityCheckBackFromTheta(theta: Double, orbitalR: Double): Double =
        if (orbitalR > 0.0) theta * PhysicsConstants.C2 / orbitalR else 0.0

    /** Relative discrepancy between expected gravity and theta check-back. */
    fun gravityCheckBackRelativeError(gActual: Double, theta: Double, orbitalR: Double): Double {
        val gCheck = gravityCheckBackFromTheta(theta, orbitalR)
        val denom = abs(gActual).coerceAtLeast(1e-30)
        return abs(gActual - gCheck) / denom
    }

    // -------------------------------------------------------------------------
    // 4. Rotation, Centrifugal Ratio & Exact Pythagorean Horizon Radar
    // -------------------------------------------------------------------------

    /** Angular velocity omega = 2 * pi / T_sideris [rad/s]. */
    fun angularVelocity(siderealPeriodS: Double): Double =
        if (siderealPeriodS != 0.0) 2.0 * PI / siderealPeriodS else 0.0

    /** Centrifugal acceleration a_cent = omega^2 * r [m/s^2]. */
    fun centrifugalAcceleration(omega: Double, radius: Double): Double =
        omega * omega * radius

    /** Surface centrifugal-to-gravity ratio: omega^2 / (X * rho). Shedding begins at >= 1.0. */
    fun centrifugalRatioSurface(omega: Double, rho: Double): Double =
        if (rho > 0.0) (omega * omega) / (PhysicsConstants.X * rho) else 0.0

    /** General centrifugal-to-gravity ratio: a_cent / g_model. */
    fun centrifugalRatio(aCent: Double, gModel: Double): Double =
        if (gModel > 0.0) aCent / gModel else 0.0

    /**
     * Exact Pythagorean horizon curvature radius for surface radar:
     * r_eksak = (s^2 - h^2) / (2 * h) [m].
     * Given sensor altitude h and slant range s to the geometric horizon.
     */
    fun exactHorizonRadiusPythagoras(slantRangeS: Double, altitudeH: Double): Double =
        if (altitudeH > 0.0) (slantRangeS * slantRangeS - altitudeH * altitudeH) / (2.0 * altitudeH) else 0.0

    /** Forward geometric slant range to horizon for radar simulation: s = sqrt((R + h)^2 - R^2) = sqrt(2*R*h + h^2). */
    fun horizonSlantRange(radiusR: Double, altitudeH: Double): Double =
        if (altitudeH > 0.0 && radiusR > 0.0) sqrt(2.0 * radiusR * altitudeH + altitudeH * altitudeH) else 0.0

    // -------------------------------------------------------------------------
    // 5. Sector Cosmology (6X)
    // -------------------------------------------------------------------------

    /** Flat sector critical density: rho_c = H^2 / (2 * X) [kg/m^3]. Equivalent to 3H^2 / (8*pi*G). */
    fun criticalDensity(hubbleH: Double): Double =
        (hubbleH * hubbleH) / (2.0 * PhysicsConstants.X)

    // -------------------------------------------------------------------------
    // 6. Symplectic Telemetry Snapshot
    // -------------------------------------------------------------------------

    data class BodyTelemetry(
        val bodyId: String,
        val distanceR: Double,
        val fixedRadiusR: Double,
        val gAtR: Double,
        val gCheckBack: Double,
        val gCheckErrorRel: Double,
        val vEscapeSurface: Double,
        val vEscapeOrbital: Double,
        val rhoInverted: Double,
        val theta: Double,
        val alphaRad: Double,
        val schwarzschildRs: Double,
        val massFromRs3X: Double,
        val insideHorizon: Boolean,
        val omega: Double,
        val aCentSurface: Double,
        val centrifugalRatioSurface: Double,
        val radarSlantS: Double,
        val radarRExact: Double,
        val anomalyDetected: Boolean
    )

    fun computeTelemetry(
        bodyId: String,
        fixedRadiusR: Double,
        rhoSurface: Double,
        siderealPeriodS: Double,
        orbitalR: Double,
        hiddenAnomalyGravityOffset: Double = 0.0
    ): BodyTelemetry {
        val safeR = orbitalR.coerceAtLeast(1.0)
        val mass = massFromDensityAndRadius(rhoSurface, fixedRadiusR)
        val gModel = orbitalGravityX(rhoSurface, fixedRadiusR, safeR)
        val gMeasured = gModel + hiddenAnomalyGravityOffset
        val thetaModel = thetaFromGR(gModel, safeR)
        val thetaObserved = thetaFromGR(gMeasured, safeR)
        val alpha = deflectionAlpha(thetaObserved)
        val gCheck = gravityCheckBackFromTheta(thetaObserved, safeR)
        val gErr = gravityCheckBackRelativeError(gModel, thetaObserved, safeR)

        val gSurf = surfaceGravityX(rhoSurface, fixedRadiusR)
        val vEscSurf = sqrt((2.0 * gSurf * fixedRadiusR).coerceAtLeast(0.0))
        val vEscOrb = orbitalEscapeVelocity(gModel, safeR)
        val rhoInv = densityFromEscapeVelocity(vEscSurf, fixedRadiusR)

        val rS = schwarzschildRadiusFromMass3X(mass)
        val mBack = massFromSchwarzschildRadius3X(rS)
        val omega = angularVelocity(siderealPeriodS)
        val aCentSurf = centrifugalAcceleration(omega, fixedRadiusR)
        val centRatio = centrifugalRatioSurface(omega, rhoSurface)

        val altH = (safeR - fixedRadiusR).coerceAtLeast(0.0)
        val slantS = if (altH > 0.0) horizonSlantRange(fixedRadiusR, altH) else 0.0
        val rExact = if (altH > 0.0) exactHorizonRadiusPythagoras(slantS, altH) else fixedRadiusR

        return BodyTelemetry(
            bodyId = bodyId,
            distanceR = safeR,
            fixedRadiusR = fixedRadiusR,
            gAtR = gMeasured,
            gCheckBack = gCheck,
            gCheckErrorRel = gErr,
            vEscapeSurface = vEscSurf,
            vEscapeOrbital = vEscOrb,
            rhoInverted = rhoInv,
            theta = thetaObserved,
            alphaRad = alpha,
            schwarzschildRs = rS,
            massFromRs3X = mBack,
            insideHorizon = isInsideEventHorizon(safeR, rS),
            omega = omega,
            aCentSurface = aCentSurf,
            centrifugalRatioSurface = centRatio,
            radarSlantS = slantS,
            radarRExact = rExact,
            anomalyDetected = abs(hiddenAnomalyGravityOffset) > 1e-9 || (gCheck - gModel).let { abs(it) / gModel.coerceAtLeast(1e-30) } > 1e-10
        )
    }

    /** Specific orbital energy epsilon = v^2/2 - g(r)*r (exact for circular/Kepler validation). */
    fun specificOrbitalEnergy(speed: Double, mass: Double, orbitalR: Double): Double =
        0.5 * speed * speed - PhysicsConstants.G * mass / orbitalR
}

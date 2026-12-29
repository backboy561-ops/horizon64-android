package com.horizon64.sim

import com.horizon64.sim.physics.PhysicsConstants
import com.horizon64.sim.physics.PhysicsEngine
import com.horizon64.sim.physics.Vec2d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

class PhysicsEngineTest {

    private fun assertRelClose(expected: Double, actual: Double, relTol: Double = 1e-14, label: String = "") {
        val denom = abs(expected).coerceAtLeast(1e-300)
        val relErr = abs(expected - actual) / denom
        assertTrue(
            "$label expected=$expected actual=$actual relErr=$relErr > tol=$relTol",
            relErr <= relTol
        )
    }

    @Test
    fun verifyFundamentalConstantsAndIdentities() {
        assertEquals(6.67430e-11, PhysicsConstants.G, 0.0)
        assertEquals(299792458.0, PhysicsConstants.C, 0.0)
        assertRelClose(2.7957242463805802e-10, PhysicsConstants.X, 1e-15, "X")
        assertRelClose(1.6774345478283480e-09, PhysicsConstants.SIX_X, 1e-15, "6X")
        assertRelClose(PhysicsConstants.EIGHT_PI_G, PhysicsConstants.SIX_X, 1e-15, "8piG == 6X")
        assertRelClose(2.0766474428449713e-43, PhysicsConstants.KAPPA, 1e-15, "kappa")
    }

    @Test
    fun verifyGravityEscapeVelocityAndDensityInversion() {
        val rho = 5513.2587385891 // Earth mean density kg/m^3
        val R = 6.371e6           // Fixed physical radius m
        val M = PhysicsEngine.massFromDensityAndRadius(rho, R)

        val gX = PhysicsEngine.surfaceGravityX(rho, R)
        val gG = PhysicsEngine.surfaceGravityG(M, R)
        assertRelClose(gG, gX, 1e-14, "gX == gG")

        val vEsc = PhysicsEngine.escapeVelocityFromXRhoR(rho, R)
        val gVesc = PhysicsEngine.surfaceGravityFromVescape(vEsc, R)
        assertRelClose(gX, gVesc, 1e-14, "gX == v_esc^2/(2R)")

        val vEscSqG = PhysicsEngine.escapeVelocitySqFromGR(gX, R)
        val vEscSqX = PhysicsEngine.escapeVelocitySqFromXRhoR(rho, R)
        val thetaSurf = PhysicsEngine.thetaFromGR(gX, R)
        val vEscSqTheta = PhysicsEngine.escapeVelocitySqFromTheta(thetaSurf)
        assertRelClose(vEscSqG, vEscSqX, 1e-14, "v_esc^2 G vs X")
        assertRelClose(vEscSqG, vEscSqTheta, 1e-14, "v_esc^2 G vs theta")

        val rhoInv = PhysicsEngine.densityFromEscapeVelocity(vEsc, R)
        assertRelClose(rho, rhoInv, 1e-14, "rho inversion")

        // Separation of fixed R and orbital r > R
        val rOrbit = R * 4.5
        val gOrbitX = PhysicsEngine.orbitalGravityX(rho, R, rOrbit)
        val gOrbitG = PhysicsEngine.orbitalGravityG(M, rOrbit)
        assertRelClose(gOrbitG, gOrbitX, 1e-14, "orbital gravity R vs r")
        assertTrue(gOrbitX < gX / 20.0)
    }

    @Test
    fun verifyBlackHole3XBoundAndHorizonCollapse() {
        val massSolar10 = 10.0 * 1.98847e30
        val rS3X = PhysicsEngine.schwarzschildRadiusFromMass3X(massSolar10)
        val rSG = 2.0 * PhysicsConstants.G * massSolar10 / PhysicsConstants.C2
        assertRelClose(rSG, rS3X, 1e-14, "r_s(3X) == 2GM/c^2")

        // Invariance of r_s across different orbital distances r
        for (mult in listOf(1.5, 5.0, 20.0, 100.0)) {
            val r = rS3X * mult
            val gAtR = PhysicsEngine.orbitalGravityG(massSolar10, r)
            val theta = PhysicsEngine.thetaFromGR(gAtR, r)
            assertRelClose(rS3X, PhysicsEngine.schwarzschildRadiusFromGR(gAtR, r), 1e-14, "r_s(g,r)")
            assertRelClose(rS3X, PhysicsEngine.schwarzschildRadiusFromTheta(theta, r), 1e-14, "r_s(theta,r)")
            assertRelClose(theta, PhysicsEngine.thetaFromRs(rS3X, r), 1e-14, "theta == r_s/(2r)")
        }

        val mBack = PhysicsEngine.massFromSchwarzschildRadius3X(rS3X)
        assertRelClose(massSolar10, mBack, 1e-14, "M back from r_s")

        assertTrue(PhysicsEngine.isInsideEventHorizon(rS3X * 0.99, rS3X))
        assertFalse(PhysicsEngine.isInsideEventHorizon(rS3X * 1.01, rS3X))
    }

    @Test
    fun verifyLightBendingCheckBackAndPythagoreanRadar() {
        val rho = 5513.2587385891
        val R = 6.371e6
        val r = R + 420_000.0 // 420 km orbital altitude
        val gAtR = PhysicsEngine.orbitalGravityX(rho, R, r)
        val rhoEff = PhysicsEngine.effectiveDensityAtRadius(rho, R, r)

        val theta1 = PhysicsEngine.thetaFromGR(gAtR, r)
        val theta2 = PhysicsEngine.thetaFromXRhoEffR(rhoEff, r)
        val rS = PhysicsEngine.schwarzschildRadiusFromGR(gAtR, r)
        val theta3 = PhysicsEngine.thetaFromRs(rS, r)

        assertRelClose(theta1, theta2, 1e-14, "theta(g,r) == theta(X,rho_eff,r)")
        assertRelClose(theta1, theta3, 1e-14, "theta(g,r) == r_s/(2r)")
        assertRelClose(4.0 * theta1, PhysicsEngine.deflectionAlpha(theta1), 1e-15, "alpha == 4*theta")

        val gCheck = PhysicsEngine.gravityCheckBackFromTheta(theta1, r)
        assertRelClose(gAtR, gCheck, 1e-14, "check-back g")

        val altH = 1200.0
        val slantS = PhysicsEngine.horizonSlantRange(R, altH)
        val rExact = PhysicsEngine.exactHorizonRadiusPythagoras(slantS, altH)
        assertRelClose(R, rExact, 1e-11, "r_eksak Pythagoras")
    }

    @Test
    fun verifyRotationCentrifugalRatioAndCriticalDensity() {
        val rho = 5513.2587385891
        val R = 6.371e6
        val T = 86164.0905
        val omega = PhysicsEngine.angularVelocity(T)
        val aCent = PhysicsEngine.centrifugalAcceleration(omega, R)
        val gModel = PhysicsEngine.surfaceGravityX(rho, R)

        val r1 = PhysicsEngine.centrifugalRatio(aCent, gModel)
        val r2 = PhysicsEngine.centrifugalRatioSurface(omega, rho)
        assertRelClose(r1, r2, 1e-14, "a_cent/g == omega^2/(X*rho)")

        // Fast-spinning rubble-pile asteroid shedding limit
        val rhoAst = 2100.0
        val tCrit = sqrt(4.0 * PI * PI / (PhysicsConstants.X * rhoAst))
        val omegaCrit = PhysicsEngine.angularVelocity(tCrit)
        assertRelClose(1.0, PhysicsEngine.centrifugalRatioSurface(omegaCrit, rhoAst), 1e-14, "spin shedding = 1.0")

        // Critical density rho_c = H^2 / (2X) == 3H^2 / (8*pi*G)
        val H = PhysicsConstants.DEFAULT_H0_SI
        val rhoCX = PhysicsEngine.criticalDensity(H)
        val rhoCG = 3.0 * H * H / (8.0 * PI * PhysicsConstants.G)
        assertRelClose(rhoCG, rhoCX, 1e-14, "rho_c(6X) == 3H^2/(8piG)")
    }

    @Test
    fun verifySymplecticVerletOrbitalStability() {
        val rho = 5513.0
        val R = 6.371e6
        val M = PhysicsEngine.massFromDensityAndRadius(rho, R)
        val r0 = R + 500_000.0
        val g0 = PhysicsEngine.orbitalGravityX(rho, R, r0)
        val vCirc = PhysicsEngine.circularOrbitSpeed(g0, r0)

        var pos = Vec2d(r0, 0.0)
        var vel = Vec2d(0.0, vCirc)
        val e0 = PhysicsEngine.specificOrbitalEnergy(vel.length(), M, pos.length())

        val dt = 1.0
        fun accel(p: Vec2d): Vec2d {
            val dist = p.length()
            val g = PhysicsEngine.orbitalGravityX(rho, R, dist)
            return p * (-g / dist)
        }

        // Simulate 10,000 steps (~2.7 hours, >1.5 full orbits)
        var a = accel(pos)
        for (i in 0 until 10_000) {
            pos += vel * dt + a * (0.5 * dt * dt)
            val aNext = accel(pos)
            vel += (a + aNext) * (0.5 * dt)
            a = aNext
        }

        val eFinal = PhysicsEngine.specificOrbitalEnergy(vel.length(), M, pos.length())
        assertRelClose(e0, eFinal, 1e-8, "Verlet energy conservation over 10k steps")
    }

    @Test
    fun verifyVec3dFloatingOriginPrecision() {
        val farOrigin = com.horizon64.sim.physics.Vec3d(1.5e11, 2.5e9, -8.2e10) // ~1 AU scale
        val ship = farOrigin + com.horizon64.sim.physics.Vec3d(12.5, -3.25, 4.75)
        val rel = ship - farOrigin
        assertRelClose(12.5, rel.x, 1e-12, "Vec3d floating-origin x")
        assertRelClose(-3.25, rel.y, 1e-12, "Vec3d floating-origin y")
        assertRelClose(4.75, rel.z, 1e-12, "Vec3d floating-origin z")
    }
}

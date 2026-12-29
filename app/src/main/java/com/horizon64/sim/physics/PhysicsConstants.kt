package com.horizon64.sim.physics

/**
 * Mandatory IEEE 754 float64 (Double) physical constants and exact algebraic identities.
 * No intermediate rounding is applied anywhere in the physics layer.
 */
object PhysicsConstants {
    /** Universal gravitational constant [m^3 / (kg * s^2)] */
    const val G: Double = 6.67430e-11

    /** Speed of light in vacuum [m / s] */
    const val C: Double = 299792458.0

    /** Speed of light squared [m^2 / s^2] */
    const val C2: Double = C * C

    /** Speed of light to the fourth power [m^4 / s^4] */
    const val C4: Double = C2 * C2

    /** Primary unified constant X = (4/3) * pi * G [m^3 / (kg * s^2)] */
    const val X: Double = (4.0 / 3.0) * Math.PI * G

    /** Reference value 8 * pi * G [m^3 / (kg * s^2)] */
    const val EIGHT_PI_G: Double = 8.0 * Math.PI * G

    /** Sector/cosmology coupling identity 6 * X = 8 * pi * G [m^3 / (kg * s^2)] */
    const val SIX_X: Double = 6.0 * X

    /** Einstein coupling constant kappa = 6 * X / c^4 [s^2 / (kg * m)] */
    const val KAPPA: Double = SIX_X / C4

    /** Stefan-Boltzmann constant for thermal radiation [W / (m^2 * K^4)] */
    const val STEFAN_BOLTZMANN: Double = 5.670374419e-8

    /** Standard Hubble parameter H0 ~ 70 km/s/Mpc converted to SI [1/s] */
    const val DEFAULT_H0_SI: Double = 70_000.0 / 3.085677581491367e22
}

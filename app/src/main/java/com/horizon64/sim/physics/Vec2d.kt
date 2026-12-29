package com.horizon64.sim.physics

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Immutable 2D vector using strict IEEE 754 float64 (Double) precision.
 * Used for orbital plane simulation and floating-origin subtraction before casting to float32.
 */
data class Vec2d(val x: Double, val y: Double) {
    operator fun plus(other: Vec2d): Vec2d = Vec2d(x + other.x, y + other.y)
    operator fun minus(other: Vec2d): Vec2d = Vec2d(x - other.x, y - other.y)
    operator fun times(scalar: Double): Vec2d = Vec2d(x * scalar, y * scalar)
    operator fun div(scalar: Double): Vec2d = Vec2d(x / scalar, y / scalar)
    operator fun unaryMinus(): Vec2d = Vec2d(-x, -y)

    fun dot(other: Vec2d): Double = x * other.x + y * other.y
    fun cross(other: Vec2d): Double = x * other.y - y * other.x
    fun lengthSq(): Double = x * x + y * y
    fun length(): Double = hypot(x, y)

    fun normalized(): Vec2d {
        val len = length()
        return if (len > 0.0) Vec2d(x / len, y / len) else ZERO
    }

    fun rotated(angleRad: Double): Vec2d {
        val c = cos(angleRad)
        val s = sin(angleRad)
        return Vec2d(x * c - y * s, x * s + y * c)
    }

    companion object {
        val ZERO = Vec2d(0.0, 0.0)
        fun fromAngle(angleRad: Double, magnitude: Double = 1.0): Vec2d =
            Vec2d(cos(angleRad) * magnitude, sin(angleRad) * magnitude)
    }
}

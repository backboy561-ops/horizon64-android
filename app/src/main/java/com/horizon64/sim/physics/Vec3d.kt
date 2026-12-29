package com.horizon64.sim.physics

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Immutable 3D vector using strict IEEE 754 float64 (Double) precision.
 * Used for 3D orbital framing, inclination, and floating-origin subtraction
 * before safe downcast to float32 for OpenGL ES rendering.
 */
data class Vec3d(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3d): Vec3d = Vec3d(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3d): Vec3d = Vec3d(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double): Vec3d = Vec3d(x * s, y * s, z * s)
    operator fun div(s: Double): Vec3d = Vec3d(x / s, y / s, z / s)
    operator fun unaryMinus(): Vec3d = Vec3d(-x, -y, -z)

    fun dot(o: Vec3d): Double = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3d): Vec3d = Vec3d(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSq(): Double = x * x + y * y + z * z
    fun length(): Double = sqrt(lengthSq())

    fun normalized(): Vec3d {
        val l = length()
        return if (l > 0.0) Vec3d(x / l, y / l, z / l) else ZERO
    }

    fun rotateY(angleRad: Double): Vec3d {
        val c = cos(angleRad)
        val s = sin(angleRad)
        return Vec3d(x * c + z * s, y, -x * s + z * c)
    }

    fun rotateX(angleRad: Double): Vec3d {
        val c = cos(angleRad)
        val s = sin(angleRad)
        return Vec3d(x, y * c - z * s, y * s + z * c)
    }

    fun toFloatArray(): FloatArray = floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat())

    companion object {
        val ZERO = Vec3d(0.0, 0.0, 0.0)
        fun from2D(v: Vec2d, z: Double = 0.0): Vec3d = Vec3d(v.x, z, v.y)
    }
}

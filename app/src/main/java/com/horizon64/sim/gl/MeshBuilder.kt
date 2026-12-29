package com.horizon64.sim.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight procedural 3D geometry buffers (OpenGL ES 2.0 compatible).
 * Vertex format: position (3 floats) + normal (3 floats), interleaved stride = 24 bytes.
 */
class MeshData(vertices: FloatArray, val vertexCount: Int, val mode: Int) {
    val buffer: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(vertices)
            position(0)
        }
}

object MeshBuilder {

    /** Procedural UV sphere (triangles) with exact unit normals. */
    fun sphere(latSegments: Int = 20, lonSegments: Int = 28, glTriangles: Int): MeshData {
        val out = ArrayList<Float>(latSegments * lonSegments * 6 * 6)

        fun pushVertex(lat: Int, lon: Int) {
            val theta = (lat.toDouble() / latSegments) * PI
            val phi = (lon.toDouble() / lonSegments) * 2.0 * PI
            val x = (sin(theta) * cos(phi)).toFloat()
            val y = cos(theta).toFloat()
            val z = (sin(theta) * sin(phi)).toFloat()
            out.add(x); out.add(y); out.add(z)
            out.add(x); out.add(y); out.add(z)
        }

        for (lat in 0 until latSegments) {
            for (lon in 0 until lonSegments) {
                pushVertex(lat, lon)
                pushVertex(lat + 1, lon)
                pushVertex(lat + 1, lon + 1)

                pushVertex(lat, lon)
                pushVertex(lat + 1, lon + 1)
                pushVertex(lat, lon + 1)
            }
        }
        return MeshData(out.toFloatArray(), out.size / 6, glTriangles)
    }

    /** Procedural unit cube (triangles) with flat face normals for modular ship parts. */
    fun cube(glTriangles: Int): MeshData {
        val h = 0.5f
        val faces = arrayOf(
            // +Z front
            floatArrayOf(-h, -h, h, 0f, 0f, 1f, h, -h, h, 0f, 0f, 1f, h, h, h, 0f, 0f, 1f,
                -h, -h, h, 0f, 0f, 1f, h, h, h, 0f, 0f, 1f, -h, h, h, 0f, 0f, 1f),
            // -Z back
            floatArrayOf(h, -h, -h, 0f, 0f, -1f, -h, -h, -h, 0f, 0f, -1f, -h, h, -h, 0f, 0f, -1f,
                h, -h, -h, 0f, 0f, -1f, -h, h, -h, 0f, 0f, -1f, h, h, -h, 0f, 0f, -1f),
            // +X right
            floatArrayOf(h, -h, h, 1f, 0f, 0f, h, -h, -h, 1f, 0f, 0f, h, h, -h, 1f, 0f, 0f,
                h, -h, h, 1f, 0f, 0f, h, h, -h, 1f, 0f, 0f, h, h, h, 1f, 0f, 0f),
            // -X left
            floatArrayOf(-h, -h, -h, -1f, 0f, 0f, -h, -h, h, -1f, 0f, 0f, -h, h, h, -1f, 0f, 0f,
                -h, -h, -h, -1f, 0f, 0f, -h, h, h, -1f, 0f, 0f, -h, h, -h, -1f, 0f, 0f),
            // +Y top
            floatArrayOf(-h, h, h, 0f, 1f, 0f, h, h, h, 0f, 1f, 0f, h, h, -h, 0f, 1f, 0f,
                -h, h, h, 0f, 1f, 0f, h, h, -h, 0f, 1f, 0f, -h, h, -h, 0f, 1f, 0f),
            // -Y bottom
            floatArrayOf(-h, -h, -h, 0f, -1f, 0f, h, -h, -h, 0f, -1f, 0f, h, -h, h, 0f, -1f, 0f,
                -h, -h, -h, 0f, -1f, 0f, h, -h, h, 0f, -1f, 0f, -h, -h, h, 0f, -1f, 0f)
        )
        val out = FloatArray(faces.sumOf { it.size })
        var idx = 0
        for (f in faces) {
            System.arraycopy(f, 0, out, idx, f.size)
            idx += f.size
        }
        return MeshData(out, out.size / 6, glTriangles)
    }

    /** Procedural flat annular ring disc in the XZ plane (for Gas Giant rings & Accretion Disk). */
    fun ring(innerRatio: Float, outerRatio: Float, segments: Int = 72, glTriangles: Int): MeshData {
        val out = ArrayList<Float>(segments * 6 * 6)
        for (i in 0 until segments) {
            val a0 = (i.toDouble() / segments) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / segments) * 2.0 * PI
            val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()

            // Top face (+Y normal)
            out.add(c0 * innerRatio); out.add(0f); out.add(s0 * innerRatio); out.add(0f); out.add(1f); out.add(0f)
            out.add(c0 * outerRatio); out.add(0f); out.add(s0 * outerRatio); out.add(0f); out.add(1f); out.add(0f)
            out.add(c1 * outerRatio); out.add(0f); out.add(s1 * outerRatio); out.add(0f); out.add(1f); out.add(0f)

            out.add(c0 * innerRatio); out.add(0f); out.add(s0 * innerRatio); out.add(0f); out.add(1f); out.add(0f)
            out.add(c1 * outerRatio); out.add(0f); out.add(s1 * outerRatio); out.add(0f); out.add(1f); out.add(0f)
            out.add(c1 * innerRatio); out.add(0f); out.add(s1 * innerRatio); out.add(0f); out.add(1f); out.add(0f)
        }
        return MeshData(out.toFloatArray(), out.size / 6, glTriangles)
    }

    /** Procedural cone along -X (exhaust plumes & thruster bells). */
    fun coneMinusX(segments: Int = 14, glTriangles: Int): MeshData {
        val out = ArrayList<Float>(segments * 3 * 6)
        for (i in 0 until segments) {
            val a0 = (i.toDouble() / segments) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / segments) * 2.0 * PI
            val y0 = (cos(a0) * 0.45).toFloat(); val z0 = (sin(a0) * 0.45).toFloat()
            val y1 = (cos(a1) * 0.45).toFloat(); val z1 = (sin(a1) * 0.45).toFloat()
            out.add(-1f); out.add(0f); out.add(0f); out.add(-1f); out.add(0f); out.add(0f)
            out.add(0f); out.add(y0); out.add(z0); out.add(0f); out.add(y0); out.add(z0)
            out.add(0f); out.add(y1); out.add(z1); out.add(0f); out.add(y1); out.add(z1)
        }
        return MeshData(out.toFloatArray(), out.size / 6, glTriangles)
    }

    /** Procedural octahedron (for Ancient Ruins monoliths). */
    fun octahedron(glTriangles: Int): MeshData {
        val top = floatArrayOf(0f, 1.3f, 0f)
        val bot = floatArrayOf(0f, -1.3f, 0f)
        val ring = arrayOf(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 0f, 1f),
            floatArrayOf(-1f, 0f, 0f),
            floatArrayOf(0f, 0f, -1f)
        )
        val out = ArrayList<Float>(8 * 3 * 6)
        fun tri(a: FloatArray, b: FloatArray, c: FloatArray) {
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            nx /= len; ny /= len; nz /= len
            for (p in arrayOf(a, b, c)) {
                out.add(p[0]); out.add(p[1]); out.add(p[2])
                out.add(nx); out.add(ny); out.add(nz)
            }
        }
        for (i in 0 until 4) {
            val n = (i + 1) % 4
            tri(top, ring[n], ring[i])
            tri(bot, ring[i], ring[n])
        }
        return MeshData(out.toFloatArray(), out.size / 6, glTriangles)
    }

    /** Unit circle line loop in XZ plane (orbital paths & r_s Schwarzschild ring). */
    fun circleLoop(segments: Int = 96, glLineLoop: Int): MeshData {
        val out = FloatArray(segments * 6)
        for (i in 0 until segments) {
            val a = (i.toDouble() / segments) * 2.0 * PI
            val x = cos(a).toFloat()
            val z = sin(a).toFloat()
            out[i * 6] = x
            out[i * 6 + 1] = 0f
            out[i * 6 + 2] = z
            out[i * 6 + 3] = 0f
            out[i * 6 + 4] = 1f
            out[i * 6 + 5] = 0f
        }
        return MeshData(out, segments, glLineLoop)
    }
}

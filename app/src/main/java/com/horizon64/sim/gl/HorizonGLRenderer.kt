package com.horizon64.sim.gl

import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.horizon64.sim.audio.VacuumAudioEngine
import com.horizon64.sim.model.BodyType
import com.horizon64.sim.model.GameWorld
import com.horizon64.sim.physics.PhysicsEngine
import com.horizon64.sim.physics.Vec3d
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class CameraMode3D(val label: String) {
    CHASE_3D("3D CHASE"),
    COCKPIT_3D("KOKPIT 3D"),
    MAP_3D("PETA 3D")
}

data class ProjectedBodyLabel(
    val bodyId: String,
    val name: String,
    val sx: Float,
    val sy: Float,
    val color: Int,
    val isSelected: Boolean,
    val isShedding: Boolean,
    val spinRatio: Double,
    val scanned: Boolean,
    val scanPct: Int
)

/**
 * Hardware-accelerated OpenGL ES 2.0 3D renderer using floating-origin float64 subtraction.
 * Includes custom GLSL hard sci-fi lighting, Fresnel atmospheric scattering,
 * and GPU gravitational lensing (alpha = 4 * theta) on a 1,800-star 3D sky dome.
 */
class HorizonGLRenderer(
    private val world: GameWorld,
    private val audio: VacuumAudioEngine,
    private val onFrameSnapshot: (labels: List<ProjectedBodyLabel>) -> Unit
) : GLSurfaceView.Renderer {

    // 1 GL unit = 10 meters so ship (~8m) and star (8,500m) sit cleanly in perspective depth buffer
    private val renderScale = 0.1

    @Volatile var cameraMode: CameraMode3D = CameraMode3D.CHASE_3D
    @Volatile var camYawOffsetDeg: Float = 0f
    @Volatile var camPitchDeg: Float = 22f
    @Volatile var camDistanceM: Double = 65.0
    @Volatile var mapDistanceM: Double = 220_000.0

    private var viewW = 1280
    private var viewH = 720

    private var litProgram = 0
    private var starProgram = 0

    // Lit shader handles
    private var uMvp = 0
    private var uModel = 0
    private var uLightDir = 0
    private var uBaseColor = 0
    private var uEmissive = 0
    private var uRimColor = 0
    private var uRimStrength = 0
    private var aPos = 0
    private var aNorm = 0

    // Star lensing shader handles
    private var sMvp = 0
    private var sLens1Dir = 0
    private var sLens1Strength = 0
    private var sLens2Dir = 0
    private var sLens2Strength = 0
    private var sPos = 0
    private var sSize = 0
    private var sColor = 0

    private lateinit var meshSphere: MeshData
    private lateinit var meshSphereLow: MeshData
    private lateinit var meshCube: MeshData
    private lateinit var meshRingGas: MeshData
    private lateinit var meshRingAccretion: MeshData
    private lateinit var meshPlume: MeshData
    private lateinit var meshOcta: MeshData
    private lateinit var meshLoop: MeshData
    private lateinit var starBuffer: FloatBuffer
    private val starCount = 1600

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val tmpVec = FloatArray(4)
    private val tmpOut = FloatArray(4)
    private val dynLineArray = FloatArray(74 * 6)
    private val dynLineBuf: FloatBuffer = ByteBuffer.allocateDirect(dynLineArray.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private var lastNs = System.nanoTime()
    private var labelAccum = 0.0

    private val litVertSrc = """
        uniform mat4 uMVP;
        uniform mat4 uModel;
        attribute vec3 aPos;
        attribute vec3 aNorm;
        varying vec3 vWorldNorm;
        varying vec3 vWorldPos;
        void main() {
            vec4 wp = uModel * vec4(aPos, 1.0);
            vWorldPos = wp.xyz;
            vWorldNorm = normalize(mat3(uModel) * aNorm);
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """.trimIndent()

    private val litFragSrc = """
        precision mediump float;
        uniform vec3 uLightDir;
        uniform vec4 uBaseColor;
        uniform float uEmissive;
        uniform vec3 uRimColor;
        uniform float uRimStrength;
        varying vec3 vWorldNorm;
        varying vec3 vWorldPos;
        void main() {
            vec3 N = normalize(vWorldNorm);
            vec3 L = normalize(uLightDir);
            vec3 V = normalize(-vWorldPos);
            float ndl = max(dot(N, L), 0.0);
            // High-contrast hard sci-fi lighting with subtle terminator ambient
            float diff = 0.08 + 0.92 * ndl;
            float fresnel = pow(1.0 - max(dot(N, V), 0.0), 3.0);
            vec3 col = uBaseColor.rgb * mix(diff, 1.0, uEmissive) + uRimColor * fresnel * uRimStrength;
            gl_FragColor = vec4(col, uBaseColor.a);
        }
    """.trimIndent()

    private val starVertSrc = """
        uniform mat4 uMVP;
        uniform vec3 uLens1Dir;
        uniform float uLens1Strength;
        uniform vec3 uLens2Dir;
        uniform float uLens2Strength;
        attribute vec3 aPos;
        attribute float aSize;
        attribute vec3 aColor;
        varying vec3 vColor;

        vec3 bendRay(vec3 d, vec3 lensDir, float strength) {
            if (strength <= 0.0001) return d;
            float cosAng = clamp(dot(d, lensDir), -1.0, 1.0);
            float ang = acos(cosAng);
            if (ang < 0.005) return d;
            vec3 tangent = normalize(d - lensDir * cosAng);
            // Gravitational deflection proportional to alpha = 4 * theta / angular separation
            float push = min(strength / (ang + 0.04), 0.28);
            return normalize(d + tangent * push);
        }

        void main() {
            vec3 dir = normalize(aPos);
            dir = bendRay(dir, uLens1Dir, uLens1Strength);
            dir = bendRay(dir, uLens2Dir, uLens2Strength);
            gl_Position = uMVP * vec4(dir * 5000.0, 1.0);
            gl_PointSize = aSize;
            vColor = aColor;
        }
    """.trimIndent()

    private val starFragSrc = """
        precision mediump float;
        varying vec3 vColor;
        void main() {
            vec2 p = gl_PointCoord - vec2(0.5);
            float d = length(p);
            if (d > 0.5) discard;
            float glow = smoothstep(0.5, 0.0, d);
            gl_FragColor = vec4(vColor, glow);
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.01f, 0.02f, 0.05f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        litProgram = buildProgram(litVertSrc, litFragSrc)
        uMvp = GLES20.glGetUniformLocation(litProgram, "uMVP")
        uModel = GLES20.glGetUniformLocation(litProgram, "uModel")
        uLightDir = GLES20.glGetUniformLocation(litProgram, "uLightDir")
        uBaseColor = GLES20.glGetUniformLocation(litProgram, "uBaseColor")
        uEmissive = GLES20.glGetUniformLocation(litProgram, "uEmissive")
        uRimColor = GLES20.glGetUniformLocation(litProgram, "uRimColor")
        uRimStrength = GLES20.glGetUniformLocation(litProgram, "uRimStrength")
        aPos = GLES20.glGetAttribLocation(litProgram, "aPos")
        aNorm = GLES20.glGetAttribLocation(litProgram, "aNorm")

        starProgram = buildProgram(starVertSrc, starFragSrc)
        sMvp = GLES20.glGetUniformLocation(starProgram, "uMVP")
        sLens1Dir = GLES20.glGetUniformLocation(starProgram, "uLens1Dir")
        sLens1Strength = GLES20.glGetUniformLocation(starProgram, "uLens1Strength")
        sLens2Dir = GLES20.glGetUniformLocation(starProgram, "uLens2Dir")
        sLens2Strength = GLES20.glGetUniformLocation(starProgram, "uLens2Strength")
        sPos = GLES20.glGetAttribLocation(starProgram, "aPos")
        sSize = GLES20.glGetAttribLocation(starProgram, "aSize")
        sColor = GLES20.glGetAttribLocation(starProgram, "aColor")

        meshSphere = MeshBuilder.sphere(22, 32, GLES20.GL_TRIANGLES)
        meshSphereLow = MeshBuilder.sphere(10, 14, GLES20.GL_TRIANGLES)
        meshCube = MeshBuilder.cube(GLES20.GL_TRIANGLES)
        meshRingGas = MeshBuilder.ring(1.46f, 2.58f, 72, GLES20.GL_TRIANGLES)
        meshRingAccretion = MeshBuilder.ring(1.65f, 3.85f, 72, GLES20.GL_TRIANGLES)
        meshPlume = MeshBuilder.coneMinusX(14, GLES20.GL_TRIANGLES)
        meshOcta = MeshBuilder.octahedron(GLES20.GL_TRIANGLES)
        meshLoop = MeshBuilder.circleLoop(96, GLES20.GL_LINE_LOOP)

        initStarfield()
    }

    private fun initStarfield() {
        val rng = Random(2026)
        val arr = FloatArray(starCount * 7)
        for (i in 0 until starCount) {
            val z = rng.nextDouble() * 2.0 - 1.0
            val phi = rng.nextDouble() * 2.0 * PI
            val r = sqrt((1.0 - z * z).coerceAtLeast(0.0))
            val x = r * cos(phi)
            val y = z
            val zz = r * sin(phi)
            val base = i * 7
            arr[base] = x.toFloat()
            arr[base + 1] = y.toFloat()
            arr[base + 2] = zz.toFloat()
            arr[base + 3] = 1.6f + rng.nextFloat() * 3.0f
            val temp = rng.nextFloat()
            if (temp < 0.2f) { // hot blue-white
                arr[base + 4] = 0.72f; arr[base + 5] = 0.86f; arr[base + 6] = 1.0f
            } else if (temp > 0.85f) { // warm amber
                arr[base + 4] = 1.0f; arr[base + 5] = 0.82f; arr[base + 6] = 0.65f
            } else {
                val b = 0.75f + rng.nextFloat() * 0.25f
                arr[base + 4] = b; arr[base + 5] = b; arr[base + 6] = b
            }
        }
        starBuffer = ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        starBuffer.put(arr).position(0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width.coerceAtLeast(1)
        viewH = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewW, viewH)
        val aspect = viewW.toFloat() / viewH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 56f, aspect, 0.2f, 45_000f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastNs) / 1e9).coerceIn(0.001, 0.05)
        lastNs = nowNs

        world.step(dt)
        updateAudio()

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Compute floating-origin camera in strict IEEE 754 float64
        val ship3 = world.shipPos3d
        val yawRad = world.shipAngleRad + Math.toRadians(camYawOffsetDeg.toDouble())
        val pitchRad = Math.toRadians(camPitchDeg.toDouble()).coerceIn(-1.35, 1.35)

        val camPos64: Vec3d
        val lookAtRel: Vec3d
        when (cameraMode) {
            CameraMode3D.CHASE_3D -> {
                val d = camDistanceM
                val offX = -cos(yawRad) * cos(pitchRad) * d
                val offZ = -sin(yawRad) * cos(pitchRad) * d
                val offY = sin(pitchRad) * d
                camPos64 = Vec3d(ship3.x + offX, ship3.y + offY, ship3.z + offZ)
                lookAtRel = ship3 - camPos64
            }
            CameraMode3D.COCKPIT_3D -> {
                val fwd = Vec3d(
                    cos(world.shipAngleRad) * cos(world.shipPitchRad),
                    sin(world.shipPitchRad),
                    sin(world.shipAngleRad) * cos(world.shipPitchRad)
                )
                camPos64 = ship3 + fwd * 2.4 + Vec3d(0.0, 1.4, 0.0)
                lookAtRel = fwd * 100.0
            }
            CameraMode3D.MAP_3D -> {
                val d = mapDistanceM
                val mYaw = Math.toRadians(camYawOffsetDeg.toDouble())
                val mPitch = Math.toRadians(camPitchDeg.toDouble()).coerceIn(0.15, 1.48)
                camPos64 = Vec3d(
                    cos(mYaw) * cos(mPitch) * d,
                    sin(mPitch) * d,
                    sin(mYaw) * cos(mPitch) * d
                )
                lookAtRel = -camPos64
            }
        }

        Matrix.setLookAtM(
            viewMatrix, 0,
            0f, 0f, 0f,
            (lookAtRel.x * renderScale).toFloat(),
            (lookAtRel.y * renderScale).toFloat(),
            (lookAtRel.z * renderScale).toFloat(),
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // 1. Lensed 3D starfield sky dome (alpha = 4 * theta on GPU)
        drawStarfield(camPos64)

        // Enable lit shader for 3D scene
        GLES20.glUseProgram(litProgram)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aNorm)

        // Primary light direction pointing toward SOL-X from camera origin
        val star = world.bodies.firstOrNull { it.type == BodyType.STAR }
        val lightDir = if (star != null) (world.bodyPos3d(star) - camPos64).normalized() else Vec3d(0.5, 0.7, 0.5).normalized()
        GLES20.glUniform3f(uLightDir, lightDir.x.toFloat(), lightDir.y.toFloat(), lightDir.z.toFloat())

        // 2. Orbital rings around primary star
        if (star != null) {
            val starRel = (world.bodyPos3d(star) - camPos64) * renderScale
            for (b in world.bodies) {
                if (b.id == star.id || b.type == BodyType.ASTEROID_ICE || b.type == BodyType.ASTEROID_MINERAL) continue
                val rOrb = (b.pos - star.pos).length() * renderScale
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, starRel.x.toFloat(), starRel.y.toFloat(), starRel.z.toFloat())
                Matrix.scaleM(modelMatrix, 0, rOrb.toFloat(), 1f, rOrb.toFloat())
                drawMesh(meshLoop, 0.22f, 0.65f, 0.90f, 0.28f, 1.0f, 0f, 0f, 0f, 0f)
            }
        }

        // 3. Symplectic orbit prediction curve (3D floating-origin line strip)
        drawOrbitPrediction3D(camPos64)

        // 4. Celestial Bodies (high-contrast lit 3D meshes, rings, atmosphere, accretion disk, r_s horizon)
        for (b in world.bodies) {
            val rel = (world.bodyPos3d(b) - camPos64) * renderScale
            val rVis = (b.fixedRadiusR * renderScale).toFloat().coerceAtLeast(1.2f)
            val rotDeg = Math.toDegrees(b.rotationRad).toFloat()
            val c = b.colorCore
            val g = b.colorGlow
            val cr = Color.red(c) / 255f; val cg = Color.green(c) / 255f; val cb = Color.blue(c) / 255f
            val gr = Color.red(g) / 255f; val gg = Color.green(g) / 255f; val gb = Color.blue(g) / 255f

            when (b.type) {
                BodyType.STAR -> {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.scaleM(modelMatrix, 0, rVis, rVis, rVis)
                    drawMesh(meshSphere, 1.0f, 0.93f, 0.72f, 1.0f, 1.0f, 1.0f, 0.55f, 0.1f, 0.9f)
                }
                BodyType.BLACK_HOLE -> {
                    val rsVis = (b.schwarzschildRs * renderScale).toFloat().coerceAtLeast(2.5f)
                    // Pitch black event horizon core
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.scaleM(modelMatrix, 0, rsVis, rsVis, rsVis)
                    drawMesh(meshSphere, 0f, 0f, 0f, 1f, 0f, 0.65f, 0.45f, 1.0f, 1.4f)

                    // Tilted glowing accretion disk
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, b.axialTiltDeg, 0f, 0f, 1f)
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0f, 1f, 0f)
                    Matrix.scaleM(modelMatrix, 0, rsVis, rsVis, rsVis)
                    drawMesh(meshRingAccretion, 0.78f, 0.52f, 1.0f, 0.62f, 1.0f, 1.0f, 0.7f, 1.0f, 0.4f)

                    // Vertical Einstein lensing ring perpendicular to camera-ish view
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
                    Matrix.scaleM(modelMatrix, 0, rsVis * 1.45f, 1f, rsVis * 1.45f)
                    drawMesh(meshLoop, 0.85f, 0.72f, 1.0f, 0.9f, 1.0f, 0f, 0f, 0f, 0f)
                }
                BodyType.NEUTRON_STAR -> {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.scaleM(modelMatrix, 0, rVis, rVis, rVis)
                    drawMesh(meshSphere, 0.88f, 0.97f, 1.0f, 1.0f, 1.0f, 0.1f, 0.9f, 1.0f, 1.5f)
                    // Relativistic polar jets
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, b.axialTiltDeg, 1f, 0f, 0f)
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0f, 1f, 0f)
                    Matrix.scaleM(modelMatrix, 0, rVis * 0.22f, rVis * 7.2f, rVis * 0.22f)
                    drawMesh(meshCube, 0.35f, 0.95f, 1.0f, 0.55f, 1.0f, 0.2f, 1f, 1f, 0.6f)
                }
                BodyType.GAS_GIANT -> {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, b.axialTiltDeg, 0f, 0f, 1f)
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0f, 1f, 0f)
                    Matrix.scaleM(modelMatrix, 0, rVis, rVis, rVis)
                    drawMesh(meshSphere, cr, cg, cb, 1f, 0.04f, gr, gg, gb, 0.65f)
                    // Ring system
                    drawMesh(meshRingGas, 0.86f, 0.78f, 0.66f, 0.58f, 0.25f, 0.5f, 0.8f, 0.9f, 0.2f)
                    // Translucent aerobraking atmosphere shell
                    val rAtm = ((b.fixedRadiusR + b.atmosphereHeightM) * renderScale).toFloat()
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.scaleM(modelMatrix, 0, rAtm, rAtm, rAtm)
                    drawMesh(meshSphereLow, 0.32f, 0.88f, 0.92f, 0.14f, 0.4f, 0.4f, 0.95f, 1.0f, 0.9f)
                }
                BodyType.STATION -> {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0f, 1f, 0f)
                    Matrix.scaleM(modelMatrix, 0, rVis * 1.9f, rVis * 0.45f, rVis * 0.45f)
                    drawMesh(meshCube, 0.55f, 0.88f, 1.0f, 1f, 0.35f, 0f, 0.9f, 1f, 0.4f)
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0f, 1f, 0f)
                    Matrix.scaleM(modelMatrix, 0, rVis * 0.45f, rVis * 1.7f, rVis * 0.45f)
                    drawMesh(meshCube, 0.82f, 0.92f, 0.98f, 1f, 0.2f, 0f, 0.8f, 1f, 0.3f)
                }
                BodyType.RUINS -> {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0.4f, 1f, 0.2f)
                    Matrix.scaleM(modelMatrix, 0, rVis, rVis, rVis)
                    drawMesh(meshOcta, 0.32f, 1.0f, 0.78f, 1f, 0.35f, 0.1f, 1f, 0.85f, 0.9f)
                }
                else -> {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
                    Matrix.rotateM(modelMatrix, 0, rotDeg, 0.2f, 1f, 0.35f)
                    Matrix.scaleM(modelMatrix, 0, rVis, rVis * 0.86f, rVis * 0.92f)
                    val rimStr = if (b.isShedding) 1.0f else 0.2f
                    drawMesh(meshSphereLow, cr, cg, cb, 1f, if (b.isShedding) 0.15f else 0.0f, gr, gg, gb, rimStr)
                }
            }
        }

        // 5. Spin-shedding & mining debris particles
        for (p in world.particles) {
            val rel = (Vec3d(p.pos.x, 0.0, p.pos.y) - camPos64) * renderScale
            val s = (p.sizePx * 0.35f).coerceAtLeast(0.4f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, rel.x.toFloat(), rel.y.toFloat(), rel.z.toFloat())
            Matrix.scaleM(modelMatrix, 0, s, s, s)
            val c = p.color
            val alpha = (1.0 - p.life / p.maxLife).toFloat().coerceIn(0f, 1f)
            drawMesh(meshCube, Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, alpha, 1f, 0f, 0f, 0f, 0f)
        }

        // 6. 3D Modular Spacecraft (skip cockpit core obstruction in first-person)
        if (cameraMode != CameraMode3D.COCKPIT_3D) {
            drawShip3D(camPos64)
        }

        // 7. 3D Mining Laser Beam
        world.miningBeamTarget?.let { tgt ->
            val p0 = (ship3 - camPos64) * renderScale
            val p1 = (Vec3d(tgt.x, 0.0, tgt.y) - camPos64) * renderScale
            drawSegment(p0, p1, 1.0f, 0.78f, 0.15f, 0.95f)
        }

        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNorm)

        // Update crisp 2D projected HUD labels ~12 Hz
        labelAccum += dt
        if (labelAccum >= 0.08) {
            labelAccum = 0.0
            emitProjectedLabels(camPos64)
        }
    }

    private fun drawStarfield(camPos64: Vec3d) {
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(starProgram)
        GLES20.glUniformMatrix4fv(sMvp, 1, false, vpMatrix, 0)

        // Feed top 2 gravitational lenses (black hole & neutron star) with real alpha = 4 * theta
        val lenses = world.bodies
            .filter { it.type == BodyType.BLACK_HOLE || it.type == BodyType.NEUTRON_STAR }
            .sortedBy { (world.bodyPos3d(it) - camPos64).length() }

        fun uploadLens(dirLoc: Int, strLoc: Int, body: com.horizon64.sim.model.CelestialBody?) {
            if (body == null) {
                GLES20.glUniform3f(dirLoc, 0f, 1f, 0f)
                GLES20.glUniform1f(strLoc, 0f)
                return
            }
            val rel = world.bodyPos3d(body) - camPos64
            val dist = rel.length().coerceAtLeast(body.fixedRadiusR * 1.1)
            val dir = rel / dist
            val gAtR = PhysicsEngine.orbitalGravityX(body.rhoSurface, body.fixedRadiusR, dist)
            val theta = PhysicsEngine.thetaFromGR(gAtR, dist)
            val alpha = PhysicsEngine.deflectionAlpha(theta)
            GLES20.glUniform3f(dirLoc, dir.x.toFloat(), dir.y.toFloat(), dir.z.toFloat())
            GLES20.glUniform1f(strLoc, (alpha * 0.45).toFloat().coerceIn(0f, 0.25f))
        }

        uploadLens(sLens1Dir, sLens1Strength, lenses.getOrNull(0))
        uploadLens(sLens2Dir, sLens2Strength, lenses.getOrNull(1))

        starBuffer.position(0)
        GLES20.glEnableVertexAttribArray(sPos)
        GLES20.glVertexAttribPointer(sPos, 3, GLES20.GL_FLOAT, false, 28, starBuffer)

        starBuffer.position(3)
        GLES20.glEnableVertexAttribArray(sSize)
        GLES20.glVertexAttribPointer(sSize, 1, GLES20.GL_FLOAT, false, 28, starBuffer)

        starBuffer.position(4)
        GLES20.glEnableVertexAttribArray(sColor)
        GLES20.glVertexAttribPointer(sColor, 3, GLES20.GL_FLOAT, false, 28, starBuffer)

        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, starCount)

        GLES20.glDisableVertexAttribArray(sPos)
        GLES20.glDisableVertexAttribArray(sSize)
        GLES20.glDisableVertexAttribArray(sColor)
        GLES20.glDepthMask(true)
    }

    private fun drawShip3D(camPos64: Vec3d) {
        val shipRel = (world.shipPos3d - camPos64) * renderScale
        // Scale ship slightly up when far away in MAP_3D so it remains visibly trackable
        val visualScale = if (cameraMode == CameraMode3D.MAP_3D) 45.0 else 1.0
        val cell = (world.ship.cellSizeM * renderScale * visualScale).toFloat()
        val yawDeg = -Math.toDegrees(world.shipAngleRad).toFloat()
        val pitchDeg = Math.toDegrees(world.shipPitchRad).toFloat()

        for (m in world.ship.modules) {
            if (!m.isAlive()) continue
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, shipRel.x.toFloat(), shipRel.y.toFloat(), shipRel.z.toFloat())
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
            Matrix.translateM(modelMatrix, 0, m.gx * cell, 0f, m.gy * cell)
            val heightFactor = if (m.def.id == "pod_eva_core") 1.15f else 0.72f
            Matrix.scaleM(modelMatrix, 0, cell * 0.94f, cell * heightFactor, cell * 0.94f)

            val base = m.def.colorHex
            val heat = ((m.temperatureK - 400.0) / 700.0).coerceIn(0.0, 1.0).toFloat()
            val r = (Color.red(base) / 255f) * (1f - heat) + heat
            val g = (Color.green(base) / 255f) * (1f - heat) + 0.3f * heat
            val b = (Color.blue(base) / 255f) * (1f - heat) + 0.08f * heat
            drawMesh(meshCube, r, g, b, 1f, 0.25f + heat * 0.75f, 1f, 0.45f, 0.1f, heat * 1.2f)

            if (m.def.thrustN > 0.0 && world.isThrustingAudio) {
                val len = cell * (2.2f + world.inputThrust.toFloat() * 4.5f)
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, shipRel.x.toFloat(), shipRel.y.toFloat(), shipRel.z.toFloat())
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                Matrix.translateM(modelMatrix, 0, m.gx * cell - cell * 0.5f, 0f, m.gy * cell)
                Matrix.scaleM(modelMatrix, 0, len, cell * 0.85f, cell * 0.85f)
                drawMesh(meshPlume, 1.0f, 0.72f, 0.22f, 0.85f, 1.0f, 1f, 0.85f, 0.35f, 0.8f)
            }
        }
    }

    private fun drawOrbitPrediction3D(camPos64: Vec3d) {
        val pts = world.orbitPrediction
        if (pts.size < 2) return
        val n = (pts.size + 1).coerceAtMost(73)
        val shipRel = (world.shipPos3d - camPos64) * renderScale
        dynLineArray[0] = shipRel.x.toFloat()
        dynLineArray[1] = shipRel.y.toFloat()
        dynLineArray[2] = shipRel.z.toFloat()
        dynLineArray[3] = 0f; dynLineArray[4] = 1f; dynLineArray[5] = 0f
        for (i in 0 until n - 1) {
            val pr = (Vec3d(pts[i].x, world.shipAltZ, pts[i].y) - camPos64) * renderScale
            val idx = (i + 1) * 6
            dynLineArray[idx] = pr.x.toFloat()
            dynLineArray[idx + 1] = pr.y.toFloat()
            dynLineArray[idx + 2] = pr.z.toFloat()
            dynLineArray[idx + 3] = 0f; dynLineArray[idx + 4] = 1f; dynLineArray[idx + 5] = 0f
        }
        dynLineBuf.clear()
        dynLineBuf.put(dynLineArray, 0, n * 6).position(0)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES20.glUniform4f(uBaseColor, 0.22f, 0.91f, 1.0f, 0.72f)
        GLES20.glUniform1f(uEmissive, 1.0f)
        GLES20.glUniform1f(uRimStrength, 0f)
        dynLineBuf.position(0)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, dynLineBuf)
        dynLineBuf.position(3)
        GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 24, dynLineBuf)
        GLES20.glLineWidth(2.5f)
        GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, n)
    }

    private fun drawSegment(p0: Vec3d, p1: Vec3d, r: Float, g: Float, b: Float, a: Float) {
        dynLineArray[0] = p0.x.toFloat(); dynLineArray[1] = p0.y.toFloat(); dynLineArray[2] = p0.z.toFloat()
        dynLineArray[3] = 0f; dynLineArray[4] = 1f; dynLineArray[5] = 0f
        dynLineArray[6] = p1.x.toFloat(); dynLineArray[7] = p1.y.toFloat(); dynLineArray[8] = p1.z.toFloat()
        dynLineArray[9] = 0f; dynLineArray[10] = 1f; dynLineArray[11] = 0f
        dynLineBuf.clear()
        dynLineBuf.put(dynLineArray, 0, 12).position(0)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES20.glUniform4f(uBaseColor, r, g, b, a)
        GLES20.glUniform1f(uEmissive, 1.0f)
        GLES20.glUniform1f(uRimStrength, 0f)
        dynLineBuf.position(0)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, dynLineBuf)
        dynLineBuf.position(3)
        GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 24, dynLineBuf)
        GLES20.glLineWidth(4.0f)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
    }

    private fun drawMesh(
        mesh: MeshData,
        r: Float, g: Float, b: Float, a: Float,
        emissive: Float,
        rimR: Float, rimG: Float, rimB: Float, rimStr: Float
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES20.glUniform4f(uBaseColor, r, g, b, a)
        GLES20.glUniform1f(uEmissive, emissive)
        GLES20.glUniform3f(uRimColor, rimR, rimG, rimB)
        GLES20.glUniform1f(uRimStrength, rimStr)

        mesh.buffer.position(0)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, mesh.buffer)
        mesh.buffer.position(3)
        GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 24, mesh.buffer)
        GLES20.glDrawArrays(mesh.mode, 0, mesh.vertexCount)
    }

    private fun emitProjectedLabels(camPos64: Vec3d) {
        val list = ArrayList<ProjectedBodyLabel>(world.bodies.size)
        for (b in world.bodies) {
            val rel = (world.bodyPos3d(b) - camPos64) * renderScale
            tmpVec[0] = rel.x.toFloat()
            tmpVec[1] = rel.y.toFloat()
            tmpVec[2] = rel.z.toFloat()
            tmpVec[3] = 1f
            Matrix.multiplyMV(tmpOut, 0, vpMatrix, 0, tmpVec, 0)
            val w = tmpOut[3]
            if (w <= 0.1f) continue
            val ndcX = tmpOut[0] / w
            val ndcY = tmpOut[1] / w
            if (ndcX < -1.15f || ndcX > 1.15f || ndcY < -1.15f || ndcY > 1.15f) continue
            val sx = (ndcX * 0.5f + 0.5f) * viewW
            val sy = (-ndcY * 0.5f + 0.5f) * viewH
            val isSel = b.id == world.selectedBodyId
            val color = when {
                isSel -> Color.rgb(0, 255, 200)
                b.type == BodyType.BLACK_HOLE -> Color.rgb(200, 165, 255)
                b.isShedding -> Color.rgb(255, 167, 38)
                else -> Color.argb(220, 200, 228, 250)
            }
            list.add(
                ProjectedBodyLabel(
                    bodyId = b.id,
                    name = b.name,
                    sx = sx,
                    sy = sy,
                    color = color,
                    isSelected = isSel,
                    isShedding = b.isShedding,
                    spinRatio = b.centrifugalRatioSurf,
                    scanned = b.scanned,
                    scanPct = (b.scanProgress * 100).toInt()
                )
            )
        }
        onFrameSnapshot(list)
    }

    private fun updateAudio() {
        audio.thrustLevel = if (world.isThrustingAudio) world.inputThrust.toFloat() else 0f
        audio.rcsActive = world.isRcsAudio
        audio.miningActive = world.isMiningAudio
        audio.impactStrength = world.lastImpactStrength.toFloat()

        var haz = 0f
        val bh = world.bodies.firstOrNull { it.type == BodyType.BLACK_HOLE }
        if (bh != null) {
            val d = (world.shipPos3d - world.bodyPos3d(bh)).length()
            val rS = bh.schwarzschildRs
            if (d < rS * 3.5) {
                haz = ((rS * 3.5 - d) / (rS * 2.5)).toFloat().coerceIn(0f, 1f)
            }
        }
        audio.horizonProximity = haz
    }

    private fun buildProgram(vSrc: String, fSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}

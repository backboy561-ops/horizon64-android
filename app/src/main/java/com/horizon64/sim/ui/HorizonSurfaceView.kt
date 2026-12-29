package com.horizon64.sim.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.horizon64.sim.audio.VacuumAudioEngine
import com.horizon64.sim.model.BodyType
import com.horizon64.sim.model.CelestialBody
import com.horizon64.sim.model.GameWorld
import com.horizon64.sim.physics.PhysicsEngine
import com.horizon64.sim.physics.Vec2d
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * High-contrast 2.5D top-down orbital sandbox renderer.
 * Uses floating-origin camera-relative subtraction in IEEE 754 float64 before casting to float32.
 * Background stars and spacetime grid visibly deflect using exact alpha = 4 * theta lensing.
 */
class HorizonSurfaceView(
    context: Context,
    val world: GameWorld,
    private val audio: VacuumAudioEngine,
    private val onStateTick: () -> Unit
) : SurfaceView(context), SurfaceHolder.Callback {

    @Volatile private var running = false
    private var renderThread: Thread? = null

    // Camera floating origin (float64 meters)
    var camPos: Vec2d = Vec2d.ZERO
    var followShip: Boolean = true
    /** Pixels per meter (zoom range: system map to close-up modular inspection) */
    var zoomPxPerM: Double = 0.045
        private set

    private val stars = Array(260) { i ->
        val rng = Random(1000 + i * 31)
        FloatArray(3) { idx ->
            when (idx) {
                0 -> rng.nextFloat() // normalized screen X [0..1]
                1 -> rng.nextFloat() // normalized screen Y [0..1]
                else -> 0.8f + rng.nextFloat() * 1.9f // radius
            }
        }
    }

    private val paintFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val paintDash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    private val paintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        textSize = 24f
    }
    private val paintMonoSm = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        textSize = 20f
    }
    private val tmpPath = Path()

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomPxPerM = (zoomPxPerM * detector.scaleFactor.toDouble()).coerceIn(0.0022, 6.0)
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            followShip = true
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            selectBodyAtScreen(e.x, e.y)
            return true
        }
    })

    init {
        holder.addCallback(this)
        isFocusable = true
    }

    fun setMapZoom() {
        followShip = false
        camPos = Vec2d.ZERO
        zoomPxPerM = (minOf(width, height).coerceAtLeast(400) / 310_000.0)
    }

    fun focusOnShip(close: Boolean = false) {
        followShip = true
        camPos = world.shipPos
        zoomPxPerM = if (close) 0.42 else 0.045
    }

    fun adjustZoom(factor: Double) {
        zoomPxPerM = (zoomPxPerM * factor).coerceIn(0.0022, 6.0)
    }

    private fun worldToScreenX(wx: Double, halfW: Float): Float =
        halfW + ((wx - camPos.x) * zoomPxPerM).toFloat()

    private fun worldToScreenY(wy: Double, halfH: Float): Float =
        halfH + ((wy - camPos.y) * zoomPxPerM).toFloat()

    private fun selectBodyAtScreen(sx: Float, sy: Float) {
        val hw = width * 0.5f
        val hh = height * 0.5f
        var best: CelestialBody? = null
        var bestDist = 72f
        for (b in world.bodies) {
            val bx = worldToScreenX(b.pos.x, hw)
            val by = worldToScreenY(b.pos.y, hh)
            val rPx = (b.fixedRadiusR * zoomPxPerM).toFloat().coerceAtLeast(18f)
            val d = hypot(sx - bx, sy - by) - rPx * 0.6f
            if (d < bestDist) {
                bestDist = d
                best = b
            }
        }
        if (best != null) {
            world.selectedBodyId = best.id
            world.banner("TARGET: ${best.name}")
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (hypot(dx, dy) > 2f) {
                        followShip = false
                        camPos = Vec2d(
                            camPos.x - dx / zoomPxPerM,
                            camPos.y - dy / zoomPxPerM
                        )
                        lastTouchX = event.x
                        lastTouchY = event.y
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        startLoop()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopLoop()
    }

    fun startLoop() {
        if (running) return
        running = true
        renderThread = Thread({
            var lastNs = System.nanoTime()
            var uiAccum = 0.0
            while (running) {
                val nowNs = System.nanoTime()
                val dt = ((nowNs - lastNs) / 1e9).coerceIn(0.001, 0.05)
                lastNs = nowNs

                world.step(dt)
                updateAudio()

                if (followShip) {
                    camPos = world.shipPos
                }

                var canvas: Canvas? = null
                try {
                    canvas = holder.lockCanvas()
                    if (canvas != null) {
                        drawScene(canvas)
                    }
                } finally {
                    if (canvas != null) {
                        try {
                            holder.unlockCanvasAndPost(canvas)
                        } catch (_: Throwable) {
                        }
                    }
                }

                uiAccum += dt
                if (uiAccum >= 0.12) {
                    uiAccum = 0.0
                    onStateTick()
                }
            }
        }, "Horizon64-Render").apply {
            isDaemon = true
            start()
        }
    }

    fun stopLoop() {
        running = false
        try {
            renderThread?.join(400)
        } catch (_: InterruptedException) {
        }
        renderThread = null
    }

    private fun updateAudio() {
        audio.thrustLevel = if (world.isThrustingAudio) world.inputThrust.toFloat() else 0f
        audio.rcsActive = world.isRcsAudio
        audio.miningActive = world.isMiningAudio
        audio.impactStrength = world.lastImpactStrength.toFloat()

        var haz = 0f
        val bh = world.bodies.firstOrNull { it.type == BodyType.BLACK_HOLE }
        if (bh != null) {
            val d = (world.shipPos - bh.pos).length()
            val rS = bh.schwarzschildRs
            if (d < rS * 3.5) {
                haz = ((rS * 3.5 - d) / (rS * 2.5)).toFloat().coerceIn(0f, 1f)
            }
        }
        audio.horizonProximity = haz
    }

    private fun drawScene(canvas: Canvas) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val hw = w * 0.5f
        val hh = h * 0.5f

        // Deep space vacuum background
        canvas.drawColor(Color.rgb(3, 6, 13))

        // Gather strong lensing sources (black holes & neutron stars)
        val lenses = world.bodies.filter { it.type == BodyType.BLACK_HOLE || it.type == BodyType.NEUTRON_STAR }

        // 1. Lensed Starfield (alpha = 4 * theta exact deflection in float64)
        drawLensedStars(canvas, w, h, hw, hh, lenses)

        // 2. Subtle floating-origin orbital reference rings around primary star
        val star = world.bodies.firstOrNull { it.type == BodyType.STAR }
        if (star != null) {
            val sx = worldToScreenX(star.pos.x, hw)
            val sy = worldToScreenY(star.pos.y, hh)
            paintStroke.strokeWidth = 1.1f
            paintStroke.color = Color.argb(36, 70, 150, 210)
            for (b in world.bodies) {
                if (b.id == star.id || b.type == BodyType.ASTEROID_ICE || b.type == BodyType.ASTEROID_MINERAL) continue
                val rOrb = (b.pos - star.pos).length()
                val rPx = (rOrb * zoomPxPerM).toFloat()
                if (rPx in 20f..8000f) {
                    canvas.drawCircle(sx, sy, rPx, paintStroke)
                }
            }
        }

        // 3. Symplectic Verlet Orbit Prediction Arc
        drawOrbitPrediction(canvas, hw, hh)

        // 4. Celestial Bodies (rings, atmosphere, hard shadow terminator, lensing halos, r_s boundary)
        for (b in world.bodies) {
            drawBody(canvas, b, star, hw, hh)
        }

        // 5. Particles (spin-shedding asteroid dust & mining streams)
        for (p in world.particles) {
            val px = worldToScreenX(p.pos.x, hw)
            val py = worldToScreenY(p.pos.y, hh)
            if (px < -20f || px > w + 20f || py < -20f || py > h + 20f) continue
            val alpha = ((1.0 - p.life / p.maxLife) * 230.0).toInt().coerceIn(0, 255)
            paintFill.color = Color.argb(alpha, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            canvas.drawCircle(px, py, p.sizePx, paintFill)
        }

        // 6. Mining Laser & Scanner Sweep
        val shipSx = worldToScreenX(world.shipPos.x, hw)
        val shipSy = worldToScreenY(world.shipPos.y, hh)
        world.miningBeamTarget?.let { target ->
            val tx = worldToScreenX(target.x, hw)
            val ty = worldToScreenY(target.y, hh)
            paintStroke.color = Color.argb(210, 255, 193, 7)
            paintStroke.strokeWidth = 4.5f
            canvas.drawLine(shipSx, shipSy, tx, ty, paintStroke)
            paintStroke.color = Color.argb(255, 255, 250, 210)
            paintStroke.strokeWidth = 1.6f
            canvas.drawLine(shipSx, shipSy, tx, ty, paintStroke)
        }
        if (world.scanningActive && world.ship.props.hasScanner) {
            val pulseR = ((world.simTimeS * 120.0) % 180.0).toFloat() + 30f
            paintStroke.color = Color.argb(140, 0, 229, 176)
            paintStroke.strokeWidth = 2f
            canvas.drawCircle(shipSx, shipSy, pulseR, paintStroke)
        }

        // 7. Modular Spacecraft
        drawModularShip(canvas, shipSx, shipSy)

        // 8. Diegetic CRT Cockpit Telemetry Overlay
        drawDiegeticOverlay(canvas, w, h)
    }

    private fun drawLensedStars(
        canvas: Canvas,
        w: Float,
        h: Float,
        hw: Float,
        hh: Float,
        lenses: List<CelestialBody>
    ) {
        for (star in stars) {
            var sx = star[0] * w
            var sy = star[1] * h
            val r = star[2]
            var tintCyan = 0f

            for (lens in lenses) {
                val lx = worldToScreenX(lens.pos.x, hw)
                val ly = worldToScreenY(lens.pos.y, hh)
                val dx = sx - lx
                val dy = sy - ly
                val dPx = hypot(dx, dy).coerceAtLeast(8f)
                val rWorld = (dPx / zoomPxPerM).coerceAtLeast(lens.fixedRadiusR * 0.5)
                val gAtR = PhysicsEngine.orbitalGravityX(lens.rhoSurface, lens.fixedRadiusR, rWorld)
                val theta = PhysicsEngine.thetaFromGR(gAtR, rWorld)
                val alphaDefl = PhysicsEngine.deflectionAlpha(theta) // exact 4 * theta
                // Convert angular deflection into visual screen radial displacement
                val pushPx = (alphaDefl * 1100.0).toFloat().coerceAtMost(dPx * 0.85f)
                if (pushPx > 0.3f) {
                    val nx = dx / dPx
                    val ny = dy / dPx
                    sx += nx * pushPx
                    sy += ny * pushPx
                    tintCyan = (tintCyan + (alphaDefl * 12.0).toFloat()).coerceAtMost(1f)
                }
            }

            val cr = (220 - tintCyan * 90).toInt().coerceIn(110, 255)
            val cg = (232 + tintCyan * 23).toInt().coerceIn(150, 255)
            val cb = 255
            paintFill.color = Color.argb(190, cr, cg, cb)
            canvas.drawCircle(sx, sy, r, paintFill)
        }
    }

    private fun drawOrbitPrediction(canvas: Canvas, hw: Float, hh: Float) {
        val pts = world.orbitPrediction
        if (pts.size < 2) return
        tmpPath.reset()
        tmpPath.moveTo(worldToScreenX(world.shipPos.x, hw), worldToScreenY(world.shipPos.y, hh))
        for (p in pts) {
            tmpPath.lineTo(worldToScreenX(p.x, hw), worldToScreenY(p.y, hh))
        }
        paintDash.color = Color.argb(150, 56, 232, 255)
        paintDash.strokeWidth = 2f
        canvas.drawPath(tmpPath, paintDash)
    }

    private fun drawBody(canvas: Canvas, b: CelestialBody, star: CelestialBody?, hw: Float, hh: Float) {
        val bx = worldToScreenX(b.pos.x, hw)
        val by = worldToScreenY(b.pos.y, hh)
        val rPx = (b.fixedRadiusR * zoomPxPerM).toFloat()
        val drawR = when (b.type) {
            BodyType.STATION -> rPx.coerceAtLeast(10f)
            BodyType.RUINS -> rPx.coerceAtLeast(9f)
            else -> rPx.coerceAtLeast(6f)
        }
        val isSelected = (b.id == world.selectedBodyId)

        // Cull far offscreen objects (but keep rings/glow allowance)
        val margin = (b.ringOuterR * zoomPxPerM).toFloat().coerceAtLeast(drawR * 3f) + 120f
        if (bx < -margin || bx > width + margin || by < -margin || by > height + margin) return

        // Gas giant rings & aerobraking atmosphere shell
        if (b.ringOuterR > 0.0) {
            val rIn = (b.ringInnerR * zoomPxPerM).toFloat()
            val rOut = (b.ringOuterR * zoomPxPerM).toFloat()
            paintStroke.strokeWidth = (rOut - rIn).coerceAtLeast(3f)
            paintStroke.color = Color.argb(72, 224, 198, 168)
            canvas.drawCircle(bx, by, (rIn + rOut) * 0.5f, paintStroke)
            paintStroke.strokeWidth = 1.5f
            paintStroke.color = Color.argb(120, 140, 220, 235)
            canvas.drawCircle(bx, by, rOut, paintStroke)
        }
        if (b.atmosphereHeightM > 0.0) {
            val rAtm = ((b.fixedRadiusR + b.atmosphereHeightM) * zoomPxPerM).toFloat()
            paintStroke.strokeWidth = 2.0f
            paintStroke.color = Color.argb(120, 92, 225, 230)
            canvas.drawCircle(bx, by, rAtm, paintStroke)
            val grad = RadialGradient(
                bx, by, rAtm,
                intArrayOf(Color.argb(0, 92, 225, 230), Color.argb(46, 92, 225, 230), Color.argb(0, 92, 225, 230)),
                floatArrayOf(0.55f, 0.82f, 1f), Shader.TileMode.CLAMP
            )
            paintFill.shader = grad
            canvas.drawCircle(bx, by, rAtm, paintFill)
            paintFill.shader = null
        }

        // Glow halo for Star, Neutron Star & Black Hole
        if (b.type == BodyType.STAR || b.type == BodyType.NEUTRON_STAR || b.type == BodyType.BLACK_HOLE) {
            val haloR = drawR * if (b.type == BodyType.BLACK_HOLE) 3.8f else 3.0f
            val gc = b.colorGlow
            val grad = RadialGradient(
                bx, by, haloR,
                intArrayOf(
                    Color.argb(175, Color.red(gc), Color.green(gc), Color.blue(gc)),
                    Color.argb(45, Color.red(gc), Color.green(gc), Color.blue(gc)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.25f, 0.58f, 1f), Shader.TileMode.CLAMP
            )
            paintFill.shader = grad
            canvas.drawCircle(bx, by, haloR, paintFill)
            paintFill.shader = null
        }

        // Black hole exact 3X Schwarzschild horizon ring & Einstein lensing arc
        if (b.type == BodyType.BLACK_HOLE) {
            val rsPx = (b.schwarzschildRs * zoomPxPerM).toFloat().coerceAtLeast(10f)
            paintFill.color = Color.BLACK
            canvas.drawCircle(bx, by, rsPx, paintFill)
            // Einstein ring photon sphere
            paintStroke.color = Color.argb(235, 198, 165, 255)
            paintStroke.strokeWidth = 3.0f
            canvas.drawCircle(bx, by, rsPx * 1.48f, paintStroke)
            paintDash.color = Color.argb(220, 255, 82, 82)
            paintDash.strokeWidth = 2.0f
            canvas.drawCircle(bx, by, rsPx, paintDash)
        } else if (b.type == BodyType.STATION) {
            canvas.save()
            canvas.translate(bx, by)
            canvas.rotate(Math.toDegrees(b.rotationRad).toFloat())
            paintStroke.color = Color.rgb(120, 235, 255)
            paintStroke.strokeWidth = 2.5f
            canvas.drawRect(-drawR * 0.7f, -drawR * 0.35f, drawR * 0.7f, drawR * 0.35f, paintStroke)
            canvas.drawLine(0f, -drawR, 0f, drawR, paintStroke)
            paintFill.color = Color.rgb(0, 255, 200)
            canvas.drawCircle(0f, 0f, 4f, paintFill)
            canvas.restore()
        } else if (b.type == BodyType.RUINS) {
            canvas.save()
            canvas.translate(bx, by)
            canvas.rotate(Math.toDegrees(b.rotationRad).toFloat())
            paintStroke.color = Color.rgb(82, 255, 200)
            paintStroke.strokeWidth = 2.6f
            canvas.drawRect(-drawR * 0.8f, -drawR * 0.8f, drawR * 0.8f, drawR * 0.8f, paintStroke)
            canvas.rotate(45f)
            canvas.drawRect(-drawR * 0.65f, -drawR * 0.65f, drawR * 0.65f, drawR * 0.65f, paintStroke)
            canvas.restore()
        } else {
            paintFill.color = b.colorCore
            canvas.drawCircle(bx, by, drawR, paintFill)

            // High-contrast hard terminator shadow facing away from SOL-X star
            if (star != null && b.id != star.id && b.type != BodyType.NEUTRON_STAR && drawR > 5f) {
                val angAway = atan2(b.pos.y - star.pos.y, b.pos.x - star.pos.x)
                canvas.save()
                canvas.translate(bx, by)
                canvas.rotate(Math.toDegrees(angAway).toFloat())
                paintFill.color = Color.argb(195, 2, 5, 12)
                canvas.drawArc(-drawR, -drawR, drawR, drawR, -90f, 180f, true, paintFill)
                canvas.restore()
            }

            // Rotation axis notch for visible sidereal period T_sideris
            if (drawR >= 8f && (b.type == BodyType.ASTEROID_ICE || b.type == BodyType.ASTEROID_MINERAL)) {
                val nx = bx + cos(b.rotationRad).toFloat() * drawR * 0.72f
                val ny = by + sin(b.rotationRad).toFloat() * drawR * 0.72f
                paintFill.color = if (b.isShedding) Color.rgb(255, 109, 0) else Color.WHITE
                canvas.drawCircle(nx, ny, 2.8f, paintFill)
            }
        }

        // Neutron star twin magnetic beams + Einstein ring hint
        if (b.type == BodyType.NEUTRON_STAR) {
            val beamLen = drawR * 5.2f
            val bxDir = cos(b.rotationRad).toFloat()
            val byDir = sin(b.rotationRad).toFloat()
            paintStroke.color = Color.argb(180, 120, 245, 255)
            paintStroke.strokeWidth = 3.2f
            canvas.drawLine(bx - bxDir * beamLen, by - byDir * beamLen, bx + bxDir * beamLen, by + byDir * beamLen, paintStroke)
            paintStroke.strokeWidth = 1.6f
            paintStroke.color = Color.argb(165, 0, 229, 255)
            canvas.drawCircle(bx, by, drawR * 2.15f, paintStroke)
        }

        // Target reticle & label
        if (isSelected) {
            paintStroke.color = Color.rgb(0, 229, 176)
            paintStroke.strokeWidth = 2.0f
            val retR = drawR + 12f
            canvas.drawCircle(bx, by, retR, paintStroke)
        }

        paintMonoSm.color = when {
            isSelected -> Color.rgb(0, 255, 200)
            b.type == BodyType.BLACK_HOLE -> Color.rgb(200, 165, 255)
            b.isShedding -> Color.rgb(255, 167, 38)
            else -> Color.argb(205, 200, 225, 245)
        }
        val tag = if (b.scanned) "${b.name} [OK]" else b.name
        canvas.drawText(tag, bx + drawR + 10f, by - 6f, paintMonoSm)
        if (b.isShedding) {
            paintMonoSm.color = Color.rgb(255, 110, 64)
            canvas.drawText("SPIN a_c/g=${"%.2f".format(b.centrifugalRatioSurf)}", bx + drawR + 10f, by + 16f, paintMonoSm)
        } else if (b.scanProgress > 0.0 && !b.scanned) {
            paintMonoSm.color = Color.rgb(0, 229, 176)
            canvas.drawText("SCAN ${(b.scanProgress * 100).toInt()}%", bx + drawR + 10f, by + 16f, paintMonoSm)
        }
    }

    private fun drawModularShip(canvas: Canvas, sx: Float, sy: Float) {
        val scalePx = (world.ship.cellSizeM * zoomPxPerM).toFloat().coerceIn(7f, 34f)

        canvas.save()
        canvas.translate(sx, sy)
        canvas.rotate(Math.toDegrees(world.shipAngleRad).toFloat())

        // Draw each live module with per-module thermal glow
        for (m in world.ship.modules) {
            if (!m.isAlive()) continue
            val mx = m.gx * scalePx
            val my = m.gy * scalePx
            val half = scalePx * 0.48f

            val base = m.def.colorHex
            val heatFactor = ((m.temperatureK - 400.0) / 700.0).coerceIn(0.0, 1.0).toFloat()
            val r = (Color.red(base) * (1f - heatFactor) + 255f * heatFactor).toInt()
            val g = (Color.green(base) * (1f - heatFactor) + 80f * heatFactor).toInt()
            val b = (Color.blue(base) * (1f - heatFactor) + 20f * heatFactor).toInt()

            paintFill.color = Color.rgb(r, g, b)
            canvas.drawRect(mx - half, my - half, mx + half, my + half, paintFill)

            paintStroke.color = Color.rgb(18, 28, 42)
            paintStroke.strokeWidth = 1.6f
            canvas.drawRect(mx - half, my - half, mx + half, my + half, paintStroke)

            // Main engine exhaust plume
            if (m.def.thrustN > 0.0 && world.isThrustingAudio) {
                val len = scalePx * (1.2f + world.inputThrust.toFloat() * 2.2f)
                paintFill.color = Color.argb(220, 255, 190, 80)
                tmpPath.reset()
                tmpPath.moveTo(mx - half, my - half * 0.65f)
                tmpPath.lineTo(mx - half - len, my)
                tmpPath.lineTo(mx - half, my + half * 0.65f)
                tmpPath.close()
                canvas.drawPath(tmpPath, paintFill)
            }
        }

        // Dynamic Center of Mass (CoM) marker
        val com = world.ship.props.comLocal
        val cx = (com.x / world.ship.cellSizeM).toFloat() * scalePx
        val cy = (com.y / world.ship.cellSizeM).toFloat() * scalePx
        paintStroke.color = Color.rgb(255, 234, 0)
        paintStroke.strokeWidth = 1.8f
        canvas.drawCircle(cx, cy, 5f, paintStroke)
        canvas.drawLine(cx - 8f, cy, cx + 8f, cy, paintStroke)
        canvas.drawLine(cx, cy - 8f, cx, cy + 8f, paintStroke)

        canvas.restore()

        // Prograde heading arrow indicator around ship
        val ref = world.bodies.firstOrNull { it.id == world.selectedBodyId }
        val vRel = if (ref != null) world.shipVel - ref.vel else world.shipVel
        if (vRel.length() > 5.0) {
            val ang = atan2(vRel.y, vRel.x)
            val rad = (scalePx * 3.8f).coerceIn(28f, 52f)
            val px = sx + cos(ang).toFloat() * rad
            val py = sy + sin(ang).toFloat() * rad
            paintStroke.color = Color.rgb(100, 255, 218)
            paintStroke.strokeWidth = 2f
            canvas.drawCircle(px, py, 5f, paintStroke)
        }
    }

    private fun drawDiegeticOverlay(canvas: Canvas, w: Float, h: Float) {
        val tel = world.lastTelemetry
        val props = world.ship.props

        // Compact top-left CRT diegetic telemetry card
        val pad = 18f
        paintFill.color = Color.argb(150, 4, 12, 24)
        canvas.drawRect(pad, pad, pad + 390f, pad + 178f, paintFill)
        paintStroke.color = Color.argb(145, 56, 232, 255)
        paintStroke.strokeWidth = 1.5f
        canvas.drawRect(pad, pad, pad + 390f, pad + 178f, paintStroke)

        paintText.textSize = 20f
        paintText.color = Color.rgb(56, 232, 255)
        val bodyName = world.bodies.firstOrNull { it.id == tel?.bodyId }?.name ?: "—"
        canvas.drawText("TGT: $bodyName", pad + 12f, pad + 26f, paintText)

        paintText.color = Color.rgb(215, 240, 255)
        if (tel != null) {
            val altM = (tel.distanceR - tel.fixedRadiusR).coerceAtLeast(0.0)
            canvas.drawText("r=${"%.0f".format(tel.distanceR)}m  alt=${"%.0f".format(altM)}m", pad + 12f, pad + 52f, paintText)
            canvas.drawText("g=${"%.3e".format(tel.gAtR)}  v_esc=${"%.0f".format(tel.vEscapeOrbital)}", pad + 12f, pad + 76f, paintText)
            canvas.drawText("θ=${"%.2e".format(tel.theta)}  α=${"%.2e".format(tel.alphaRad)}", pad + 12f, pad + 100f, paintText)
            canvas.drawText("r_s=${"%.1f".format(tel.schwarzschildRs)}m  a_c/g=${"%.2f".format(tel.centrifugalRatioSurface)}", pad + 12f, pad + 124f, paintText)

            paintText.color = if (tel.anomalyDetected) Color.rgb(255, 193, 7) else Color.rgb(0, 229, 176)
            val anomLabel = if (tel.anomalyDetected) "ANOMALI g≠θc²/r!" else "chk g OK (err=${"%.1e".format(tel.gCheckErrorRel)})"
            canvas.drawText(anomLabel, pad + 12f, pad + 148f, paintText)
        }
        paintText.color = Color.rgb(180, 210, 235)
        canvas.drawText("m=${"%.0f".format(props.totalMassKg)}kg  ${"%.0f".format(world.ship.averageTemperatureK())}K  CR:${world.credits}", pad + 12f, pad + 170f, paintText)

        // Status banner centered near top
        if (world.statusTimer > 0.0) {
            paintText.textSize = 22f
            val tw = paintText.measureText(world.statusBanner)
            val bx = (w - tw) * 0.5f
            paintFill.color = Color.argb(180, 5, 18, 32)
            canvas.drawRect(bx - 16f, pad, bx + tw + 16f, pad + 36f, paintFill)
            paintText.color = if (world.collapsedInHorizon) Color.rgb(255, 82, 82) else Color.rgb(124, 246, 255)
            canvas.drawText(world.statusBanner, bx, pad + 26f, paintText)
        }

        // Collapse / Victory center alert
        if (world.collapsedInHorizon) {
            paintFill.color = Color.argb(190, 35, 0, 0)
            canvas.drawRect(0f, h * 0.36f, w, h * 0.64f, paintFill)
            paintText.textSize = 44f
            paintText.color = Color.rgb(255, 82, 82)
            val t1 = "KOLAPS EVENT HORIZON (r < r_s)"
            canvas.drawText(t1, (w - paintText.measureText(t1)) * 0.5f, h * 0.49f, paintText)
            paintText.textSize = 24f
            paintText.color = Color.WHITE
            val t2 = "Buka MENU untuk mengulang atau pindah skenario"
            canvas.drawText(t2, (w - paintText.measureText(t2)) * 0.5f, h * 0.56f, paintText)
        } else if (world.scenarioCompleted) {
            paintText.textSize = 28f
            paintText.color = Color.rgb(0, 255, 170)
            val msg = "OBJEKTIF SKENARIO TERCAPAI!"
            canvas.drawText(msg, (w - paintText.measureText(msg)) * 0.5f, h * 0.22f, paintText)
        }
    }
}

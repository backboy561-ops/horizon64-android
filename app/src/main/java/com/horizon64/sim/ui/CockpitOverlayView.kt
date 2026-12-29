package com.horizon64.sim.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import com.horizon64.sim.gl.CameraMode3D
import com.horizon64.sim.gl.ProjectedBodyLabel
import com.horizon64.sim.model.GameWorld

/**
 * Transparent diegetic CRT overlay rendered above the 3D OpenGL ES scene.
 * Draws projected 3D target brackets, cockpit crosshair, live float64 physics card,
 * status banners, and event horizon collapse alert.
 */
class CockpitOverlayView(
    context: Context,
    private val world: GameWorld
) : View(context) {

    @Volatile var labels: List<ProjectedBodyLabel> = emptyList()
    @Volatile var cameraMode: CameraMode3D = CameraMode3D.CHASE_3D

    private val paintFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val paintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 20f
    }
    private val paintLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 18f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Projected 3D target labels & reticle brackets
        for (l in labels) {
            if (l.isSelected) {
                paintStroke.color = Color.rgb(0, 255, 200)
                paintStroke.strokeWidth = 2.2f
                val d = 22f
                canvas.drawLine(l.sx - d, l.sy - d, l.sx - d + 8f, l.sy - d, paintStroke)
                canvas.drawLine(l.sx - d, l.sy - d, l.sx - d, l.sy - d + 8f, paintStroke)
                canvas.drawLine(l.sx + d, l.sy - d, l.sx + d - 8f, l.sy - d, paintStroke)
                canvas.drawLine(l.sx + d, l.sy - d, l.sx + d, l.sy - d + 8f, paintStroke)
                canvas.drawLine(l.sx - d, l.sy + d, l.sx - d + 8f, l.sy + d, paintStroke)
                canvas.drawLine(l.sx - d, l.sy + d, l.sx - d, l.sy + d - 8f, paintStroke)
                canvas.drawLine(l.sx + d, l.sy + d, l.sx + d - 8f, l.sy + d, paintStroke)
                canvas.drawLine(l.sx + d, l.sy + d, l.sx + d, l.sy + d - 8f, paintStroke)
            }
            paintLabel.color = l.color
            val tag = if (l.scanned) "${l.name} [OK]" else l.name
            canvas.drawText(tag, l.sx + 20f, l.sy - 6f, paintLabel)
            if (l.isShedding) {
                paintLabel.color = Color.rgb(255, 110, 64)
                canvas.drawText("SPIN a_c/g=${"%.2f".format(l.spinRatio)}", l.sx + 20f, l.sy + 14f, paintLabel)
            } else if (l.scanPct in 1..99) {
                paintLabel.color = Color.rgb(0, 229, 176)
                canvas.drawText("SCAN ${l.scanPct}%", l.sx + 20f, l.sy + 14f, paintLabel)
            }
        }

        // 2. First-person diegetic cockpit frame & bore sight
        if (cameraMode == CameraMode3D.COCKPIT_3D) {
            val cx = w * 0.5f
            val cy = h * 0.5f
            paintStroke.color = Color.argb(140, 56, 232, 255)
            paintStroke.strokeWidth = 2f
            canvas.drawCircle(cx, cy, 26f, paintStroke)
            canvas.drawLine(cx - 42f, cy, cx - 14f, cy, paintStroke)
            canvas.drawLine(cx + 14f, cy, cx + 42f, cy, paintStroke)
            canvas.drawLine(cx, cy - 38f, cx, cy - 14f, paintStroke)
        }

        // 3. Top-left CRT float64 telemetry card
        val tel = world.lastTelemetry
        val props = world.ship.props
        val pad = 16f
        paintFill.color = Color.argb(148, 4, 12, 24)
        canvas.drawRect(pad, pad, pad + 390f, pad + 186f, paintFill)
        paintStroke.color = Color.argb(150, 56, 232, 255)
        paintStroke.strokeWidth = 1.5f
        canvas.drawRect(pad, pad, pad + 390f, pad + 186f, paintStroke)

        paintText.textSize = 19f
        paintText.color = Color.rgb(56, 232, 255)
        val bodyName = world.bodies.firstOrNull { it.id == tel?.bodyId }?.name ?: "—"
        canvas.drawText("3D TGT: $bodyName", pad + 12f, pad + 24f, paintText)

        paintText.color = Color.rgb(218, 242, 255)
        if (tel != null) {
            val altM = (tel.distanceR - tel.fixedRadiusR).coerceAtLeast(0.0)
            canvas.drawText("r=${"%.0f".format(tel.distanceR)}m  alt=${"%.0f".format(altM)}m", pad + 12f, pad + 48f, paintText)
            canvas.drawText("g=${"%.3e".format(tel.gAtR)}  v_esc=${"%.0f".format(tel.vEscapeOrbital)}", pad + 12f, pad + 72f, paintText)
            canvas.drawText("θ=${"%.2e".format(tel.theta)}  α=${"%.2e".format(tel.alphaRad)}", pad + 12f, pad + 96f, paintText)
            canvas.drawText("r_s=${"%.1f".format(tel.schwarzschildRs)}m  a_c/g=${"%.2f".format(tel.centrifugalRatioSurface)}", pad + 12f, pad + 120f, paintText)
            paintText.color = if (tel.anomalyDetected) Color.rgb(255, 193, 7) else Color.rgb(0, 229, 176)
            val anomLabel = if (tel.anomalyDetected) "ANOMALI g≠θc²/r!" else "chk g OK (err=${"%.1e".format(tel.gCheckErrorRel)})"
            canvas.drawText(anomLabel, pad + 12f, pad + 144f, paintText)
        }
        paintText.color = Color.rgb(180, 214, 240)
        canvas.drawText("m=${"%.0f".format(props.totalMassKg)}kg  ${"%.0f".format(world.ship.averageTemperatureK())}K  Z=${"%.0f".format(world.shipAltZ)}m  CR:${world.credits}", pad + 12f, pad + 170f, paintText)

        // 4. Status banner
        if (world.statusTimer > 0.0) {
            paintText.textSize = 21f
            val tw = paintText.measureText(world.statusBanner)
            val bx = (w - tw) * 0.5f
            paintFill.color = Color.argb(180, 5, 18, 32)
            canvas.drawRect(bx - 16f, pad + 42f, bx + tw + 16f, pad + 76f, paintFill)
            paintText.color = if (world.collapsedInHorizon) Color.rgb(255, 82, 82) else Color.rgb(124, 246, 255)
            canvas.drawText(world.statusBanner, bx, pad + 67f, paintText)
        }

        // 5. Event horizon collapse alert
        if (world.collapsedInHorizon) {
            paintFill.color = Color.argb(190, 35, 0, 0)
            canvas.drawRect(0f, h * 0.36f, w, h * 0.64f, paintFill)
            paintText.textSize = 42f
            paintText.color = Color.rgb(255, 82, 82)
            val t1 = "KOLAPS EVENT HORIZON (r < r_s)"
            canvas.drawText(t1, (w - paintText.measureText(t1)) * 0.5f, h * 0.49f, paintText)
            paintText.textSize = 22f
            paintText.color = Color.WHITE
            val t2 = "Buka MENU untuk mengulang atau pindah skenario"
            canvas.drawText(t2, (w - paintText.measureText(t2)) * 0.5f, h * 0.56f, paintText)
        } else if (world.scenarioCompleted) {
            paintText.textSize = 26f
            paintText.color = Color.rgb(0, 255, 170)
            val msg = "OBJEKTIF SKENARIO TERCAPAI!"
            canvas.drawText(msg, (w - paintText.measureText(msg)) * 0.5f, h * 0.24f, paintText)
        }
    }
}

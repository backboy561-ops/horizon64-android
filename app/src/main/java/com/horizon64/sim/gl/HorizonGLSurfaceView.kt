package com.horizon64.sim.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.horizon64.sim.audio.VacuumAudioEngine
import com.horizon64.sim.model.GameWorld
import kotlin.math.hypot

/**
 * Interactive OpenGL ES 2.0 3D viewport supporting drag-to-orbit yaw/pitch,
 * pinch-to-zoom, tap-to-target 3D projected labels, and double-tap camera reset.
 */
class HorizonGLSurfaceView(
    context: Context,
    val world: GameWorld,
    audio: VacuumAudioEngine,
    private val onLabelsUpdated: (List<ProjectedBodyLabel>) -> Unit
) : GLSurfaceView(context) {

    @Volatile var lastLabels: List<ProjectedBodyLabel> = emptyList()

    val renderer3D: HorizonGLRenderer = HorizonGLRenderer(world, audio) { labels ->
        lastLabels = labels
        onLabelsUpdated(labels)
    }

    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val f = detector.scaleFactor.toDouble().coerceIn(0.5, 2.0)
            if (renderer3D.cameraMode == CameraMode3D.MAP_3D) {
                renderer3D.mapDistanceM = (renderer3D.mapDistanceM / f).coerceIn(18_000.0, 420_000.0)
            } else {
                renderer3D.camDistanceM = (renderer3D.camDistanceM / f).coerceIn(18.0, 2600.0)
            }
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            renderer3D.camYawOffsetDeg = 0f
            renderer3D.camPitchDeg = 22f
            renderer3D.camDistanceM = 65.0
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val hit = lastLabels.minByOrNull { hypot(it.sx - e.x, it.sy - e.y) }
            if (hit != null && hypot(hit.sx - e.x, hit.sy - e.y) < 95f) {
                world.selectedBodyId = hit.bodyId
                world.banner("TARGET 3D: ${hit.name}")
                return true
            }
            return false
        }
    })

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer3D)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun cycleCameraMode(): CameraMode3D {
        val next = when (renderer3D.cameraMode) {
            CameraMode3D.CHASE_3D -> CameraMode3D.COCKPIT_3D
            CameraMode3D.COCKPIT_3D -> CameraMode3D.MAP_3D
            CameraMode3D.MAP_3D -> CameraMode3D.CHASE_3D
        }
        renderer3D.cameraMode = next
        if (next == CameraMode3D.MAP_3D) {
            renderer3D.camPitchDeg = 42f
        } else {
            renderer3D.camPitchDeg = 22f
        }
        world.banner("KAMERA: ${next.label}")
        return next
    }

    fun adjustZoom(zoomIn: Boolean) {
        val factor = if (zoomIn) 0.72 else 1.38
        if (renderer3D.cameraMode == CameraMode3D.MAP_3D) {
            renderer3D.mapDistanceM = (renderer3D.mapDistanceM * factor).coerceIn(18_000.0, 420_000.0)
        } else {
            renderer3D.camDistanceM = (renderer3D.camDistanceM * factor).coerceIn(18.0, 2600.0)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                dragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    renderer3D.camYawOffsetDeg += dx * 0.28f
                    renderer3D.camPitchDeg = (renderer3D.camPitchDeg + dy * 0.22f).coerceIn(-75f, 82f)
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}

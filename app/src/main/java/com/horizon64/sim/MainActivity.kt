package com.horizon64.sim

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.horizon64.sim.audio.VacuumAudioEngine
import com.horizon64.sim.gl.CameraMode3D
import com.horizon64.sim.gl.HorizonGLSurfaceView
import com.horizon64.sim.model.BodyType
import com.horizon64.sim.model.ChallengeScenario
import com.horizon64.sim.model.GameMode
import com.horizon64.sim.model.GameWorld
import com.horizon64.sim.model.ModuleCatalog
import com.horizon64.sim.model.SasMode
import com.horizon64.sim.physics.PhysicsConstants
import com.horizon64.sim.ui.CockpitOverlayView

class MainActivity : Activity() {

    private lateinit var world: GameWorld
    private lateinit var audio: VacuumAudioEngine
    private lateinit var glView: HorizonGLSurfaceView
    private lateinit var overlayView: CockpitOverlayView

    private lateinit var statusStrip: TextView
    private lateinit var btnCam: Button
    private lateinit var btnSas: Button
    private lateinit var btnWarp: Button
    private lateinit var btnMine: Button
    private lateinit var btnScan: Button
    private lateinit var btnMute: Button
    private lateinit var btnCreative: Button
    private lateinit var thrustSeek: SeekBar

    private val warpSteps = doubleArrayOf(1.0, 5.0, 25.0, 100.0, 500.0)
    private var warpIdx = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        world = GameWorld()
        audio = VacuumAudioEngine()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        overlayView = CockpitOverlayView(this, world)

        glView = HorizonGLSurfaceView(
            context = this,
            world = world,
            audio = audio,
            onLabelsUpdated = { labels ->
                overlayView.labels = labels
                overlayView.cameraMode = glView.renderer3D.cameraMode
                runOnUiThread {
                    overlayView.invalidate()
                    refreshHud()
                }
            }
        )

        root.addView(
            glView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            overlayView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Top-right toolbar
        val topRightBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        btnCam = hudButton("3D CHASE") {
            val mode = glView.cycleCameraMode()
            btnCam.text = mode.label
            overlayView.cameraMode = mode
        }
        topRightBar.addView(btnCam)
        topRightBar.addView(hudButton("+") { glView.adjustZoom(true) })
        topRightBar.addView(hudButton("-") { glView.adjustZoom(false) })
        btnWarp = hudButton("1x") { cycleWarp() }
        topRightBar.addView(btnWarp)
        topRightBar.addView(hudButton("BUILD") { showShipBuilderDialog() })
        topRightBar.addView(hudButton("PHYS") { showPhysicsTelemetryDialog() })
        btnMute = hudButton("SFX") { toggleMute() }
        topRightBar.addView(btnMute)
        topRightBar.addView(hudButton("MENU") { showMenuDialog() })

        val topRightLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply { setMargins(0, dp(8), dp(8), 0) }
        root.addView(topRightBar, topRightLp)

        // Bottom-center diegetic status strip
        statusStrip = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(Color.rgb(160, 232, 255))
            background = panelBg(Color.argb(170, 5, 14, 28), Color.argb(130, 56, 232, 255))
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        val stripLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { setMargins(0, 0, 0, dp(8)) }
        root.addView(statusStrip, stripLp)

        // Bottom-left 3D flight control pad (Throttle + Yaw + Pitch + RCS)
        val leftPad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg(Color.argb(145, 5, 14, 28), Color.argb(110, 56, 232, 255))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val throttleLabel = TextView(this).apply {
            text = "THRUST 3D (DRAG=ORBIT, PINCH=ZOOM)"
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
            setTextColor(Color.rgb(255, 193, 7))
        }
        thrustSeek = SeekBar(this).apply {
            max = 100
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    world.inputThrust = progress / 100.0
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        val rcsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rcsRow.addView(holdButton("↺") { down -> world.inputTurn = if (down) -1.0 else 0.0 })
        rcsRow.addView(holdButton("↻") { down -> world.inputTurn = if (down) 1.0 else 0.0 })
        rcsRow.addView(holdButton("▲") { down -> world.inputPitch = if (down) 1.0 else 0.0 })
        rcsRow.addView(holdButton("▼") { down -> world.inputPitch = if (down) -1.0 else 0.0 })
        rcsRow.addView(holdButton("RCS+") { down -> world.inputRcsX = if (down) 1.0 else 0.0 })
        rcsRow.addView(holdButton("BRK") { down -> world.inputRcsX = if (down) -1.0 else 0.0 })
        rcsRow.addView(hudButton("CUT") {
            thrustSeek.progress = 0
            world.inputThrust = 0.0
        })
        leftPad.addView(throttleLabel)
        leftPad.addView(thrustSeek, LinearLayout.LayoutParams(dp(265), dp(26)))
        leftPad.addView(rcsRow)

        val leftLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        ).apply { setMargins(dp(10), 0, 0, dp(32)) }
        root.addView(leftPad, leftLp)

        // Bottom-right tactical controls
        val rightPad = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = panelBg(Color.argb(145, 5, 14, 28), Color.argb(110, 56, 232, 255))
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        btnMine = hudButton("MINE") {
            world.miningActive = !world.miningActive
            world.banner(if (world.miningActive) "Laser tambang AKTIF" else "Laser tambang OFF")
            refreshHud()
        }
        btnScan = hudButton("SCAN") {
            world.scanningActive = !world.scanningActive
            world.banner(if (world.scanningActive) "Pemindai grav-optik AKTIF" else "Pemindai OFF")
            refreshHud()
        }
        btnSas = hudButton("SAS:OFF") { cycleSas() }
        val btnSell = hudButton("TRADE") { showTradeDialog() }
        btnCreative = hudButton("GOD") { showCreativeDialog() }

        rightPad.addView(btnMine)
        rightPad.addView(btnScan)
        rightPad.addView(btnSas)
        rightPad.addView(btnSell)
        rightPad.addView(btnCreative)

        val rightLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ).apply { setMargins(0, 0, dp(10), dp(32)) }
        root.addView(rightPad, rightLp)

        setContentView(root)
        hideSystemBars()
        refreshHud()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        audio.start()
        glView.onResume()
    }

    override fun onPause() {
        super.onPause()
        glView.onPause()
        audio.stop()
    }

    private fun hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        }
    }

    private fun cycleWarp() {
        warpIdx = (warpIdx + 1) % warpSteps.size
        world.timeWarp = warpSteps[warpIdx]
        btnWarp.text = "${world.timeWarp.toInt()}x"
        world.banner("TIME-WARP: ${world.timeWarp.toInt()}x (Verlet adaptif)")
    }

    private fun cycleSas() {
        val next = when (world.sasMode) {
            SasMode.OFF -> SasMode.PROGRADE
            SasMode.PROGRADE -> SasMode.RETROGRADE
            SasMode.RETROGRADE -> SasMode.HOLD
            SasMode.HOLD -> SasMode.OFF
        }
        world.sasMode = next
        refreshHud()
    }

    private fun toggleMute() {
        val newMuted = !audio.isMuted()
        audio.setMuted(newMuted)
        btnMute.text = if (newMuted) "MUTE" else "SFX"
    }

    private fun refreshHud() {
        val p = world.ship.props
        val modeTag = if (world.mode == GameMode.CREATIVE) "KREATIF" else "SURVIVAL"
        statusStrip.text = "[$modeTag 3D] FUEL:${"%.0f".format(world.ship.fuelKg)}/${"%.0f".format(p.fuelCapacityKg)}  " +
            "ICE:${"%.0f".format(world.ship.iceKg)}  MIN:${"%.0f".format(world.ship.mineralKg)}  " +
            "O2:${"%.0f".format(world.ship.oxygenPct)}%  PWR:${"%.0f".format(p.netPowerWatts)}W  " +
            "HULL:${"%.0f".format(world.ship.hullIntegrityPct())}%"

        btnSas.text = when (world.sasMode) {
            SasMode.OFF -> "SAS:OFF"
            SasMode.PROGRADE -> "SAS:PRO"
            SasMode.RETROGRADE -> "SAS:RET"
            SasMode.HOLD -> "SAS:HLD"
        }
        btnMine.setTextColor(if (world.miningActive) Color.rgb(255, 193, 7) else Color.WHITE)
        btnScan.setTextColor(if (world.scanningActive) Color.rgb(0, 229, 176) else Color.WHITE)
        btnCreative.visibility = if (world.mode == GameMode.CREATIVE) View.VISIBLE else View.GONE
    }

    private fun resetCameraChase() {
        glView.renderer3D.cameraMode = CameraMode3D.CHASE_3D
        glView.renderer3D.camYawOffsetDeg = 0f
        glView.renderer3D.camPitchDeg = 22f
        glView.renderer3D.camDistanceM = 65.0
        btnCam.text = CameraMode3D.CHASE_3D.label
        overlayView.cameraMode = CameraMode3D.CHASE_3D
    }

    private fun showMenuDialog() {
        val items = arrayOf(
            "Mulai Survival 3D: Eksplorasi Bebas",
            "Mulai Kreatif 3D: Sandbox Bebas (GOD Tools)",
            "Skenario 1: Ambang Spin-Shedding (0.94)",
            "Skenario 2: Ketapel Lensa & Anomali",
            "Skenario 3: Dead-Engine Capture (Aerobrake)",
            "Pause / Lanjutkan Simulasi",
            "Perbaiki & Isi Ulang (Stasiun)"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("HORIZON-64 3D // MENU")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        world.resetWorld(ChallengeScenario.SANDBOX, GameMode.SURVIVAL)
                        resetCameraChase()
                    }
                    1 -> {
                        world.resetWorld(ChallengeScenario.SANDBOX, GameMode.CREATIVE)
                        resetCameraChase()
                    }
                    2 -> {
                        world.resetWorld(ChallengeScenario.CRITICAL_SPIN, GameMode.SURVIVAL)
                        resetCameraChase()
                    }
                    3 -> {
                        world.resetWorld(ChallengeScenario.BLIND_FLY_ANOMALY, GameMode.SURVIVAL)
                        resetCameraChase()
                    }
                    4 -> {
                        world.resetWorld(ChallengeScenario.DEAD_ENGINE_CAPTURE, GameMode.SURVIVAL)
                        resetCameraChase()
                    }
                    5 -> {
                        world.paused = !world.paused
                        world.banner(if (world.paused) "SIMULASI DIJEDA" else "SIMULASI BERJALAN")
                    }
                    6 -> world.repairAndRefuelAtStation()
                }
                warpIdx = 0
                btnWarp.text = "1x"
                thrustSeek.progress = 0
                refreshHud()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showTradeDialog() {
        val pending = world.scanRecords.filter { !it.sold }
        val sb = StringBuilder()
        sb.appendLine("Kredit Saat Ini: ${world.credits} cr")
        sb.appendLine("Mineral Siap Jual: ${"%.0f".format(world.ship.mineralKg)} kg (~${(world.ship.mineralKg * 1.8).toInt()} cr)")
        sb.appendLine()
        sb.appendLine("DATA PEMINDAIAN (${pending.size}):")
        if (pending.isEmpty()) {
            sb.appendLine("• Belum ada data baru. Aktifkan SCAN dekat objek.")
        } else {
            for (rec in pending) {
                sb.appendLine("• ${rec.bodyName} → ${rec.faction.displayName} (+${rec.valueCredits} cr)\n  ${rec.summary}")
            }
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("FAKSI & PERDAGANGAN")
            .setMessage(sb.toString())
            .setPositiveButton("Jual Semua") { _, _ ->
                world.sellAllDataAndResources()
                refreshHud()
            }
            .setNeutralButton("Isi Ulang Stasiun") { _, _ ->
                world.repairAndRefuelAtStation()
                refreshHud()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showPhysicsTelemetryDialog() {
        val t = world.lastTelemetry
        val sb = StringBuilder()
        sb.appendLine("== KONSTANTA IEEE 754 FLOAT64 ==")
        sb.appendLine("G     = ${PhysicsConstants.G}")
        sb.appendLine("c     = ${PhysicsConstants.C} m/s")
        sb.appendLine("X     = ${PhysicsConstants.X}  ((4/3)*pi*G)")
        sb.appendLine("6X    = ${PhysicsConstants.SIX_X}")
        sb.appendLine("8piG  = ${PhysicsConstants.EIGHT_PI_G}")
        sb.appendLine("kappa = ${PhysicsConstants.KAPPA}  (6X/c^4)")
        sb.appendLine()
        sb.appendLine("== KOSMOLOGI SEKTOR (6X) ==")
        sb.appendLine("H     = ${world.sectorHubbleH} 1/s")
        sb.appendLine("rho_c = ${world.criticalDensityRhoC} kg/m^3  (H^2/(2X))")
        sb.appendLine()
        if (t != null) {
            sb.appendLine("== TELEMETRI TARGET (${t.bodyId}) ==")
            sb.appendLine("R tetap     = ${t.fixedRadiusR} m")
            sb.appendLine("r orbit     = ${t.distanceR} m")
            sb.appendLine("g(r)        = ${t.gAtR} m/s^2")
            sb.appendLine("theta       = ${t.theta}")
            sb.appendLine("alpha=4θ    = ${t.alphaRad} rad")
            sb.appendLine("g cek-balik = ${t.gCheckBack} m/s^2 (err=${t.gCheckErrorRel})")
            sb.appendLine("v_esc(R)    = ${t.vEscapeSurface} m/s")
            sb.appendLine("rho invers  = ${t.rhoInverted} kg/m^3")
            sb.appendLine("r_s (3X)    = ${t.schwarzschildRs} m")
            sb.appendLine("M balik     = ${t.massFromRs3X} kg")
            sb.appendLine("omega       = ${t.omega} rad/s")
            sb.appendLine("a_cent(R)   = ${t.aCentSurface} m/s^2")
            sb.appendLine("a_c/g_model = ${t.centrifugalRatioSurface}")
            sb.appendLine("radar s     = ${t.radarSlantS} m")
            sb.appendLine("r_eksak     = ${t.radarRExact} m  ((s^2-h^2)/(2h))")
        }

        val tv = TextView(this).apply {
            text = sb.toString()
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(Color.rgb(190, 240, 255))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("VERIFIKASI MESIN FISIKA (f64)")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showCreativeDialog() {
        val items = arrayOf(
            "Spawn Asteroid Es",
            "Spawn Raksasa Gas Bercincin",
            "Spawn Bintang Neutron",
            "Spawn Anomali / Black Hole (3X)",
            "Naikkan Spin Target (a_cent/g -> 0.98)",
            "Ubah Konstanta H Sektor x2 (uji rho_c)",
            "Isi Penuh Bahan Bakar & Perbaiki"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("MODE KREATIF // GOD TOOLS")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> world.spawnBodyNearShip(BodyType.ASTEROID_ICE)
                    1 -> world.spawnBodyNearShip(BodyType.GAS_GIANT)
                    2 -> world.spawnBodyNearShip(BodyType.NEUTRON_STAR)
                    3 -> world.spawnBodyNearShip(BodyType.BLACK_HOLE)
                    4 -> {
                        val tgt = world.bodies.firstOrNull { it.id == world.selectedBodyId }
                        if (tgt != null) {
                            val w = kotlin.math.sqrt(0.98 * PhysicsConstants.X * tgt.rhoSurface)
                            tgt.siderealPeriodS = (2.0 * Math.PI) / w
                            world.banner("${tgt.name}: spin diubah ke a_c/g = 0.98")
                        }
                    }
                    5 -> {
                        world.sectorHubbleH *= 2.0
                        world.updateTelemetry(0.0)
                        world.banner("H sektor x2 → rho_c = ${"%.2e".format(world.criticalDensityRhoC)}")
                    }
                    6 -> world.repairAndRefuelAtStation()
                }
                refreshHud()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showShipBuilderDialog() {
        var selectedModuleId = "frame_truss_1m"
        var removeMode = false

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        val statsView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(Color.rgb(124, 246, 255))
        }

        fun updateStats() {
            val p = world.ship.props
            statsView.text = "m=${"%.0f".format(p.totalMassKg)}kg  CoM=(${"%.2f".format(p.comLocal.x)},${"%.2f".format(p.comLocal.y)})m  " +
                "PWR=${"%.0f".format(p.netPowerWatts)}W  THR=${"%.0f".format(p.totalThrustN / 1000.0)}kN  " +
                "TRQ=${"%.0f".format(p.thrustTorquePerUnit)}N·m"
        }

        val grid = GridLayout(this).apply {
            rowCount = 7
            columnCount = 7
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }

        val cells = Array(7) { Array<Button?>(7) { null } }

        fun refreshGrid() {
            for (r in 0..6) {
                for (c in 0..6) {
                    val gx = c - 3
                    val gy = r - 3
                    val btn = cells[r][c] ?: continue
                    val mod = world.ship.moduleAt(gx, gy)
                    if (mod != null) {
                        btn.text = mod.def.shortCode
                        btn.setBackgroundColor(mod.def.colorHex)
                        btn.setTextColor(Color.BLACK)
                    } else {
                        btn.text = "·"
                        btn.setBackgroundColor(Color.rgb(20, 32, 48))
                        btn.setTextColor(Color.rgb(90, 120, 150))
                    }
                }
            }
            updateStats()
        }

        for (r in 0..6) {
            for (c in 0..6) {
                val gx = c - 3
                val gy = r - 3
                val btn = Button(this).apply {
                    textSize = 9f
                    setPadding(0, 0, 0, 0)
                    typeface = Typeface.MONOSPACE
                    setOnClickListener {
                        if (gx == 0 && gy == 0) {
                            world.banner("Kokpit inti tidak dapat dilepas")
                        } else if (removeMode) {
                            world.ship.removeModule(gx, gy)
                        } else {
                            world.ship.placeModule(gx, gy, selectedModuleId)
                        }
                        refreshGrid()
                        refreshHud()
                    }
                }
                val lp = GridLayout.LayoutParams().apply {
                    width = dp(44)
                    height = dp(34)
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                }
                cells[r][c] = btn
                grid.addView(btn, lp)
            }
        }

        val paletteScroll = HorizontalScrollView(this)
        val paletteRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val delBtn = hudButton("HAPUS") { removeMode = true }
        paletteRow.addView(delBtn)
        for (def in ModuleCatalog.ALL) {
            if (def.id == "pod_eva_core") continue
            val b = hudButton(def.shortCode) {
                removeMode = false
                selectedModuleId = def.id
            }
            b.setTextColor(def.colorHex)
            paletteRow.addView(b)
        }
        paletteScroll.addView(paletteRow)

        container.addView(statsView)
        container.addView(paletteScroll)
        container.addView(grid)
        refreshGrid()

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("KONSTRUKSI MODULAR 3D (CoM & TORSI)")
            .setView(container)
            .setPositiveButton("Selesai", null)
            .show()
    }

    private fun hudButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 9.5f
        typeface = Typeface.MONOSPACE
        setTextColor(Color.WHITE)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(7), dp(5), dp(7), dp(5))
        background = panelBg(Color.argb(185, 10, 26, 46), Color.argb(160, 56, 232, 255))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), 0, dp(2), 0) }
        setOnClickListener { onClick() }
    }

    private fun holdButton(label: String, onHold: (Boolean) -> Unit): Button = hudButton(label) {}.apply {
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> onHold(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onHold(false)
            }
            true
        }
    }

    private fun panelBg(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(5).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}

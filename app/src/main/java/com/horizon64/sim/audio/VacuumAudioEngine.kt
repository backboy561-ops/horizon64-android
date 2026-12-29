package com.horizon64.sim.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural vacuum-physics audio synthesizer.
 * Exterior vacuum is silent; sound is only generated via hull structural conduction
 * (low-frequency thrust rumble, RCS valve clicks, mining hum, impacts, and horizon alarm).
 */
class VacuumAudioEngine {
    private val sampleRate = 22050
    private var running = false
    private var muted = false
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    @Volatile var thrustLevel: Float = 0f
    @Volatile var rcsActive: Boolean = false
    @Volatile var miningActive: Boolean = false
    @Volatile var impactStrength: Float = 0f
    @Volatile var horizonProximity: Float = 0f // 0 = safe, 1 = event horizon

    fun setMuted(value: Boolean) {
        muted = value
    }

    fun isMuted(): Boolean = muted

    fun start() {
        if (running) return
        running = true
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        track?.play()

        thread = Thread({
            val chunk = ShortArray(512)
            val rng = Random(42)
            var lp = 0f
            var phaseSub = 0.0
            var phaseMine = 0.0
            var phaseAlarm = 0.0

            while (running) {
                val m = muted
                val thr = if (m) 0f else thrustLevel.coerceIn(0f, 1f)
                val rcs = !m && rcsActive
                val mine = !m && miningActive
                val imp = if (m) 0f else impactStrength.coerceIn(0f, 1f)
                val haz = if (m) 0f else horizonProximity.coerceIn(0f, 1f)

                for (i in chunk.indices) {
                    var sample = 0f

                    // 1. Structural hull vibration rumble from main thruster (low-pass noise + 46 Hz sub)
                    if (thr > 0.01f) {
                        val white = rng.nextFloat() * 2f - 1f
                        lp += 0.055f * (white - lp)
                        phaseSub += (2.0 * PI * 46.0) / sampleRate
                        val sub = sin(phaseSub).toFloat()
                        sample += (lp * 0.55f + sub * 0.35f) * thr * 0.42f
                    }

                    // 2. Muffled cabin RCS cold-gas valve hiss
                    if (rcs) {
                        val hiss = (rng.nextFloat() * 2f - 1f) * 0.08f
                        sample += hiss
                    }

                    // 3. Mining laser hull-conducted harmonic hum
                    if (mine) {
                        phaseMine += (2.0 * PI * 112.0) / sampleRate
                        sample += sin(phaseMine).toFloat() * 0.10f + sin(phaseMine * 2.0).toFloat() * 0.05f
                    }

                    // 4. Local impact thud
                    if (imp > 0.02f) {
                        val boom = (rng.nextFloat() * 2f - 1f)
                        lp += 0.12f * (boom - lp)
                        sample += lp * imp * 0.65f
                    }

                    // 5. Event horizon warning pulse (r approaching r_s)
                    if (haz > 0.05f) {
                        phaseAlarm += (2.0 * PI * (68.0 + haz * 40.0)) / sampleRate
                        val pulse = if (sin(phaseAlarm * 0.04) > 0.0) 1f else 0.15f
                        sample += sin(phaseAlarm).toFloat() * haz * pulse * 0.18f
                    }

                    val clamped = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    chunk[i] = clamped
                }

                try {
                    track?.write(chunk, 0, chunk.size)
                } catch (_: Throwable) {
                    break
                }
            }
        }, "Horizon64-VacuumAudio").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            thread?.join(300)
        } catch (_: InterruptedException) {
        }
        thread = null
        try {
            track?.stop()
            track?.release()
        } catch (_: Throwable) {
        }
        track = null
    }
}

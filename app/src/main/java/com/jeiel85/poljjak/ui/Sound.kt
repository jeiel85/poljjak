package com.jeiel85.poljjak.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** What the pond asks to hear. The screen knows only this, so that it can be drawn where nothing can sound (the previews). */
interface Sounds {
    /** A hop onto a pad. */
    fun hop()
    /** A firefly is caught. */
    fun caught()
    /** A pad with a flower. */
    fun flower()
    /** Into the water. */
    fun splash()
    /** The pad went under. */
    fun sink()
}

/** Small sounds made here instead of shipped as files. */
class Sound(context: Context) : Sounds {
    var on = true
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val dir = context.cacheDir
    @Volatile private var pok: Int? = null
    @Volatile private var ting: Int? = null
    @Volatile private var bloom: Int? = null
    @Volatile private var plop: Int? = null
    @Volatile private var blub: Int? = null

    init {
        // Making the waves takes a moment on a slow phone, so the game starts without waiting for them.
        thread(name = "sound", priority = Thread.MIN_PRIORITY) {
            /** A hiss that is the same every time: a number between -1 and 1 for each sample. */
            fun hiss(t: Double) = (sin((t * RATE).toInt() * 12.9898) * 43758.5453).let { it - Math.floor(it) } * 2 - 1
            /** A soft struck note. */
            fun note(t: Double, at: Double, pitch: Double) = if (t < at) 0.0 else (t - at).let { d -> (sin(2 * PI * pitch * d) + .3 * sin(4 * PI * pitch * d)) * exp(-8 * d) * (d / .004).coerceAtMost(1.0) }
            // A hop: a short soft knock sliding up.
            pok = load("pok-v1", .1) { t -> sin(2 * PI * (380 + 2200 * t) * t) * exp(-38 * t) * (t / .003).coerceAtMost(1.0) * .45 }
            // A firefly: two small high notes.
            ting = load("ting-v1", .5) { t -> (note(t, 0.0, 1318.5) + note(t, .07, 1760.0)) * .24 }
            // A flower: three notes going up, left to ring.
            bloom = load("bloom-v1", 1.0) { t -> (note(t, 0.0, 523.3) + note(t, .1, 659.3) + note(t, .2, 784.0)) * .24 }
            // Into the water: a low drop and a rush of spray.
            plop = load("plop-v1", .55) { t -> (sin(2 * PI * (260 - 380 * t) * t) * exp(-14 * t) * .6 + hiss(t) * exp(-9 * t) * (t / .02).coerceAtMost(1.0) * .28) * (t / .003).coerceAtMost(1.0) }
            // Going under: a tone sinking, with bubbles.
            blub = load("blub-v1", .7) { t -> sin(2 * PI * (300 - 260 * t) * t) * (1 + .6 * sin(2 * PI * 14 * t)) * exp(-5 * t) * (t / .01).coerceAtMost(1.0) * .32 }
        }
    }

    override fun hop() = play(pok, .5f)
    override fun caught() = play(ting, .55f)
    override fun flower() = play(bloom, .55f)
    override fun splash() = play(plop, .7f)
    override fun sink() = play(blub, .7f)
    fun release() = pool.release()

    private fun play(id: Int?, volume: Float) { if (on && id != null) pool.play(id, volume, volume, 1, 0, 1f) }

    private fun load(name: String, seconds: Double, wave: (Double) -> Double): Int? = try {
        val file = File(dir, "$name.wav"); val n = (RATE * seconds).toInt()
        // Written once and kept; a half-written file from a killed app never gets the final name.
        if (!file.exists()) {
            val part = File.createTempFile(name, ".part", dir)
            DataOutputStream(part.outputStream().buffered()).use { o ->
                fun le(v: Int, bytes: Int) = repeat(bytes) { o.write(v shr (8 * it)) }
                o.writeBytes("RIFF"); le(36 + n * 2, 4); o.writeBytes("WAVEfmt "); le(16, 4); le(1, 2); le(1, 2); le(RATE, 4); le(RATE * 2, 4); le(2, 2); le(16, 2); o.writeBytes("data"); le(n * 2, 4)
                for (i in 0 until n) le((wave(i / RATE.toDouble()).coerceIn(-1.0, 1.0) * ((n - i) / 1500.0).coerceAtMost(1.0) * 32000).toInt(), 2)
            }
            if (!part.renameTo(file)) throw IOException("cannot rename $part")
        }
        pool.load(file.path, 1)
    } catch (e: IOException) { Log.w("Poljjak", "no sound: $name could not be written", e); null }

    private companion object { const val RATE = 22050 }
}

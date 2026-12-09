package com.playrx.live.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Two overlapping grains read the existing stereo render at the desired pitch.
 * The voice cursor still advances one frame per output frame, so chord changes
 * preserve attacks, gate duration and loop length. Both channels use the same
 * alignment. Work per hop is bounded independently of the imported file length.
 */
internal class LiveSamplePitch(private val pcm: Pcm, private val loop: Boolean) {
    companion object {
        private const val HOP = 768
        private val fade = FloatArray(HOP) { (0.5 - 0.5 * cos(PI * it / HOP)).toFloat() }
        private val rates = DoubleArray(13) { SampleEngine.pitchRate(it - 6) }
    }

    private var phase = HOP
    private var oldHead = 0.0
    private var newHead = 0.0
    private var oldRate = 1.0
    private var newRate = 1.0
    private var initialized = false
    var semitones = 0
    var left = 0f
        private set
    var right = 0f
        private set

    private fun index(i: Int): Int = if (i in pcm.left.indices) i
        else if (loop) i.mod(pcm.size) else i.coerceIn(0, pcm.size - 1)

    private fun read(data: FloatArray, at: Double): Float {
        val i = floor(at).toInt()
        val t = (at - i).toFloat()
        val a = data[index(i - 1)]
        val b = data[index(i)]
        val c = data[index(i + 1)]
        val d = data[index(i + 2)]
        return b + 0.5f * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)))
    }

    private fun alignedHead(position: Int): Double {
        if (newRate == 1.0) return position.toDouble()
        val expected = position + (1.0 - newRate) * HOP
        // Cross-correlate a short part of the overlap. Prefer the nominal
        // position on silence; never let a succession of grains drift.
        var best = expected
        var bestScore = 0.0
        var energyL = 0.0
        var energyR = 0.0
        for (n in 0 until HOP step 32) {
            val i = index((oldHead + n * oldRate).toInt())
            energyL += (pcm.left[i] * pcm.left[i]).toDouble()
            val r = pcm.right?.get(i) ?: 0f
            energyR += (r * r).toDouble()
        }
        val channel = if (energyR > energyL) pcm.right ?: pcm.left else pcm.left
        fun score(offset: Int): Double {
            var dot = 0.0
            var power = 1e-12
            for (n in 0 until HOP step 16) {
                val a = channel[index((oldHead + n * oldRate).toInt())]
                val b = channel[index((expected + offset + n * newRate).toInt())]
                dot += a * b
                power += b * b
            }
            return dot / sqrt(power)
        }
        for (offset in -192..192 step 8) {
            val score = score(offset)
            if (score > bestScore) {
                bestScore = score
                best = expected + offset
            }
        }
        val center = (best - expected).toInt()
        for (offset in center - 4..center + 4) {
            val score = score(offset)
            if (score > bestScore) {
                bestScore = score
                best = expected + offset
            }
        }
        return best
    }

    fun readFrame(position: Int) {
        if (phase == HOP) {
            oldHead = if (initialized) newHead else position.toDouble()
            oldRate = newRate
            newRate = rates[semitones + 6]
            newHead = alignedHead(position)
            initialized = true
            phase = 0
        }
        val mix = fade[phase++]
        fun blend(channel: FloatArray): Float {
            val a = read(channel, oldHead)
            return a + (read(channel, newHead) - a) * mix
        }
        left = blend(pcm.left)
        right = pcm.right?.let(::blend) ?: left
        oldHead += oldRate
        newHead += newRate
    }

    fun isDry() = semitones == 0 && oldRate == 1.0 && newRate == 1.0 && initialized
}

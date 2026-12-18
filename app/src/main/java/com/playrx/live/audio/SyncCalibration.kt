package com.playrx.live.audio

import kotlin.math.*

/**
 * Odd beats carry a known sweep. Even beats are left clear for the keyboard.
 * Compare both in the same recording so input latency drops out of the result.
 * Positive error means PlayRX is late.
 */
internal object SyncCalibration {
    const val RATE = SampleBank.SAMPLE_RATE
    const val LIMIT = 100
    val tempoRange = 70f..150f
    val marker = FloatArray(RATE * 14 / 1000) { i ->
        val t = i.toDouble() / RATE
        val phase = 2 * PI * (1100 * t + 0.5 * (3600 / .014) * t * t)
        (sin(phase) * sin(PI * t / .014) * .24).toFloat()
    }

    data class Reading(val lateMs: Double, val matches: Int, val intervals: Int) {
        val candidate get() = -lateMs.roundToInt()
        fun verifiedBy(check: Reading): Boolean = abs(candidate) <= LIMIT &&
            abs(check.lateMs) <= 4 && abs(check.lateMs - (lateMs + candidate)) <= 4
    }

    fun frames(tempo: Float) = (RATE * 60.0 / tempo * 14.5).roundToInt()

    /** One bounded mono buffer per pass. Never run on the mixer or main thread. */
    fun measure(audio: ShortArray, tempo: Float): Reading? {
        if (tempo !in tempoRange || audio.size < marker.size) return null
        if (audio.count { abs(it.toInt()) >= 32760 } > audio.size / 1000) return null
        val beat = RATE * 60.0 / tempo
        val peaks = markers(audio, beat)
        if (peaks.size < 6) return null
        val delays = ArrayList<Double>()
        for (i in 1 until peaks.size) {
            val a = peaks[i - 1]
            val b = peaks[i]
            if (abs(b - a - 2 * beat) > RATE * .012) continue
            val expected = (a + b) / 2
            val actual = attack(audio, expected) ?: continue
            delays.add((expected - actual) * 1000.0 / RATE)
        }
        if (delays.size < 4) return null
        delays.sort()
        val median = delays[delays.size / 2]
        val consistent = delays.filter { abs(it - median) <= 4.0 }
        if (consistent.size < 4 || consistent.size * 4 < (peaks.size - 1) * 3) return null
        return Reading(consistent.average(), consistent.size, peaks.size - 1)
    }

    // Normalized matched filter at 14.7 kHz. Keep a single peak per burst even
    // with room reflections, different input gains and inverted polarity.
    private fun markers(audio: ShortArray, beat: Double): List<Int> {
        val stride = 3
        val template = FloatArray(marker.size / stride) { marker[it * stride] }
        val energy = template.sumOf { (it * it).toDouble() }
        val peaks = ArrayList<Int>()
        var strongest = 0.0
        val duration = template.size * stride
        var power = 0.0
        for (j in 0 until duration step stride) power += audio[j].toDouble() * audio[j]
        for (start in 0 until audio.size - duration step stride) {
            if (power > template.size * 16.0) {
                var dot = 0.0
                var index = start
                for (v in template) {
                    dot += v * audio[index]
                    index += stride
                }
                val score = dot * dot / (power * energy)
                if (score > .115) {
                    if (peaks.isEmpty() || start - peaks.last() > beat * .5) {
                        peaks.add(start)
                        strongest = score
                    } else if (score > strongest) {
                        peaks[peaks.lastIndex] = start
                        strongest = score
                    }
                }
            }
            val entering = audio[start + duration].toDouble()
            val leaving = audio[start].toDouble()
            power += entering * entering - leaving * leaving
        }
        return peaks
    }

    // Locate a sharp rise in short-window energy. Reject a second comparable
    // attack, a sustained sound or silence rather than guessing a beat.
    private fun attack(audio: ShortArray, center: Int): Int? {
        val hop = RATE / 1000
        val origin = center - 130 * hop
        val energy = DoubleArray(260) { n ->
            var sum = 0.0
            for (j in 0 until hop) {
                val x = audio[origin + n * hop + j].toDouble()
                sum += x * x
            }
            sqrt(sum / hop)
        }
        val rises = DoubleArray(energy.size)
        var top = 0
        for (i in 9..250) {
            val baseline = (energy[i - 7] + energy[i - 5] + energy[i - 3]) / 3
            val rise = (energy[i] + energy[i + 1] + energy[i + 2]) / 3 - baseline
            if (rise < 18 || rise < baseline * 1.8) continue
            rises[i] = rise
            if (rise > rises[top]) top = i
        }
        if (top == 0 || rises.indices.any { abs(it - top) > 24 && rises[it] > rises[top] * .65 }) return null
        var onset = top
        while (onset > top - 8 && energy[onset - 1] > rises[top] * .2) onset--
        while (onset < top + 3 && energy[onset] < rises[top] * .2) onset++
        return origin + onset * hop + hop / 2
    }
}

/** Mix only a generated signal. Captured audio is never sent to the output. */
internal class SyncClick {
    enum class Mode { OFF, LISTEN, MEASURE }
    var mode = Mode.OFF
        set(value) {
            if (value != field) position = SyncCalibration.marker.size
            field = value
        }
    private var position = SyncCalibration.marker.size

    fun mix(output: ShortArray, start: Double, end: Double, volume: Float) {
        if (mode == Mode.OFF || end <= start) return
        val frames = output.size / 2
        val interval = if (mode == Mode.MEASURE) 2 else 1
        val next = if (interval == 2) ceil((start - 1) / 2) * 2 + 1 else ceil(start)
        val trigger = if (next < end)
            ((next - start) * frames / (end - start)).roundToInt().coerceIn(0, frames - 1) else -1
        if (mode == Mode.MEASURE) output.fill(0)
        if (trigger < 0 && position >= SyncCalibration.marker.size) return
        for (frame in 0 until frames) {
            if (frame == trigger) position = 0
            if (position >= SyncCalibration.marker.size) continue
            val sample = (SyncCalibration.marker[position++] * volume * 32767).roundToInt()
            for (index in frame * 2..frame * 2 + 1) {
                output[index] = (output[index] + sample).coerceIn(-32768, 32767).toShort()
            }
        }
    }
}

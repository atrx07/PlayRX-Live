package com.playrx.live.audio

import com.playrx.live.midi.ChordDetector
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal data class LiveVoicing(val bass: Pcm, val chord: Pcm)

internal object LiveHarmony {
    private val notes = java.util.concurrent.ConcurrentHashMap<Int, Pcm>()

    private fun note(midi: Int): Pcm = notes.computeIfAbsent(midi) {
        val frequency = ScaleKeyboard.frequency(midi)
        Pcm(FloatArray((SampleBank.SAMPLE_RATE * 0.8).toInt()) { frame ->
            val t = frame.toDouble() / SampleBank.SAMPLE_RATE
            val envelope = minOf(t / 0.009, 1.0) * exp(-3.7 * t) *
                minOf((0.8 - t) / 0.03, 1.0)
            val phase = 2 * PI * frequency * t
            ((sin(phase) + 0.19 * sin(2 * phase)) * envelope * 0.44).toFloat()
        })
    }

    fun voicing(chord: ChordDetector.Chord): LiveVoicing {
        val bass = note(24 + chord.bassPitchClass)
        val voices = chord.intervals.map { note(48 + chord.rootPitchClass + it).left }
        val pad = FloatArray(voices.first().size) { frame ->
            (voices.sumOf { it[frame].toDouble() } / voices.size).toFloat()
        }
        return LiveVoicing(bass, Pcm(pad))
    }
}

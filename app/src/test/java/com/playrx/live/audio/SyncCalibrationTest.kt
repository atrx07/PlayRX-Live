package com.playrx.live.audio

import com.playrx.live.midi.MidiClockPulse
import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class SyncCalibrationTest {
    private val rate = SampleBank.SAMPLE_RATE

    // The keyboard produces a short, decaying drum hit. Its recording also
    // contains PlayRX's rendered signal, with a separately simulated USB delay.
    private fun capture(tempo: Float, delayMs: Int, correction: Int, mic: Boolean = false,
                        drums: Boolean = true, clicks: Boolean = true, irregular: Boolean = false): ShortArray {
        val engine = PlaybackEngine()
        engine.setMidiClockEnabled(true)
        engine.setPlaying(true)
        engine.configureSync(correction, if (clicks) SyncClick.Mode.MEASURE else SyncClick.Mode.OFF)
        val beat = rate * 60.0 / tempo
        val start = 1_000_000_000L
        val block = ShortArray(256)
        val recording = ShortArray(SyncCalibration.frames(tempo))
        val begin = (beat * 3.4).roundToInt()
        val delay = (delayMs * rate / 1000.0).roundToInt()
        val queued = 1024
        var tick = 0
        for (frame in 0..(recording.size + begin + rate / 4) step 128) {
            val now = start + (frame * 1e9 / rate).toLong()
            while (tick * beat / 24 <= frame) {
                val stamp = start + (tick * 60e9 / (24 * tempo)).toLong()
                engine.acceptMidiClock(MidiClockPulse(tempo, stamp, tick / 24.0))
                tick++
            }
            engine.renderBlock(block, now, now + (queued * 1e9 / rate).toLong())
            for (i in 0 until 128) {
                val index = frame + i - begin + queued + delay
                if (index in recording.indices) recording[index] = block[2 * i]
            }
        }
        val random = Random(2)
        if (drums) for (n in 3..19) {
            val frame = (beat * n).roundToInt() - begin + if (irregular) random.nextInt(-1800, 1800) else 0
            for (k in 0..1500) {
                val index = frame + k
                if (index !in recording.indices) continue
                val hit = exp(-k / 380.0) * (4800 * sin(2 * PI * 155 * k / rate) + random.nextInt(-3500, 3500))
                recording[index] = (recording[index] + hit).toInt().toShort()
            }
        }
        if (mic) for (i in recording.indices.reversed()) {
            val echo = if (i >= 238) recording[i - 238] * .35 else 0.0
            recording[i] = ((recording[i] + echo) * -.14 + random.nextInt(-40, 40)).toInt().toShort()
        }
        return recording
    }

    @Test fun actualClickMixMeasuresAndVerifiesBothOffsetDirections() {
        for ((tempo, lag) in listOf(130f to 18, 90f to -32, 150f to 74, 120f to 0, 70f to -86)) {
            val initial = checkNotNull(SyncCalibration.measure(capture(tempo, lag, 0), tempo)) { "missing $tempo/$lag" }
            assertEquals(lag.toDouble(), initial.lateMs, 1.5)
            val verified = checkNotNull(SyncCalibration.measure(capture(tempo, lag, initial.candidate), tempo))
            assertTrue("lag=$lag, result=$verified", initial.verifiedBy(verified))
        }
    }

    @Test fun microphoneWithEchoAndBackgroundNoise() {
        val result = checkNotNull(SyncCalibration.measure(capture(110f, 24, 0, mic = true), 110f))
        assertEquals(24.0, result.lateMs, 1.5)
    }

    @Test fun missingOrUnreliableReferencesAreRejected() {
        assertNull(SyncCalibration.measure(ShortArray(rate * 8), 120f))
        assertNull(SyncCalibration.measure(capture(120f, 30, 0, clicks = false), 120f))
        assertNull(SyncCalibration.measure(capture(120f, 30, 0, drums = false), 120f))
        assertNull(SyncCalibration.measure(capture(120f, 30, 0, irregular = true), 120f))
        val result = SyncCalibration.Reading(18.0, 6, 6)
        assertFalse(result.verifiedBy(result))
        assertFalse(SyncCalibration.Reading(110.0, 6, 6).verifiedBy(result.copy(lateMs = 0.0)))
    }

    @Test fun changingOffsetLiveAdvancesAndDelaysActualQuantizedLoopLaunches() {
        for (offset in listOf(-100, -18, 0, 25, 100)) {
            val engine = PlaybackEngine()
            val loop = FloatArray(1024) { .4f }
            engine.assignImportedSample(0, loop,
                PadSample(0, "beat", PlayMode.LOOP, snapToTempo = false, quantizeBeats = 4f),
                SampleInfo("beat", "beat", "beat.wav", rate, 1, loop.size, 120f, null, SampleCategory.DRUM))
            engine.setMidiClockEnabled(true)
            engine.setPlaying(true)
            val block = ShortArray(256)
            var first = -1
            for (frame in 0 until (rate * 2.2).toInt() step 128) {
                val time = 1_000_000_000L + (frame * 1e9 / rate).toLong()
                engine.acceptMidiClock(MidiClockPulse(120f, time, frame * 2.0 / rate))
                if (frame == 4096) engine.triggerPad(0)
                if (frame == 8192) engine.configureSync(offset)
                engine.renderBlock(block, time, time)
                val attack = block.indexOfFirst { it.toInt() != 0 }
                if (attack >= 0) {
                    first = frame + attack / 2
                    break
                }
            }
            assertEquals("offset=$offset", rate * (2 + offset / 1000.0), first.toDouble(), 1.0)
            assertEquals(120f, engine.bpm, 0f)
        }
    }

    @Test fun calibrationIsSilentWithoutAClockAndCannotAffectInternalPlayback() {
        val engine = PlaybackEngine()
        engine.setPlaying(true)
        engine.configureSync(-100, SyncClick.Mode.LISTEN)
        val block = ShortArray(1024)
        engine.renderBlock(block)
        assertTrue(block.all { it.toInt() == 0 })
        val meters = PlaybackMeters()
        engine.readMeters(meters)
        assertEquals(512 * 2.0 / rate, meters.transport, 1e-8)
        assertNull(engine.calibrationTempo())
    }
}

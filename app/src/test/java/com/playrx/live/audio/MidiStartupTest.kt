package com.playrx.live.audio

import com.playrx.live.midi.MidiBeatClock
import com.playrx.live.midi.MidiEngine.Transport
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class MidiStartupTest {
    @Test fun transportRespectsFollowSwitchAndStopContinue() {
        val engine = PlaybackEngine()
        val start = 1_000_000_000L
        engine.acceptMidiTransport(Transport.START, 0.0, start)
        assertFalse(engine.isPlaying)
        engine.setMidiClockEnabled(true)
        engine.acceptMidiTransport(Transport.START, 0.0, start)
        assertTrue(engine.isPlaying)
        engine.acceptMidiTransport(Transport.STOP, 0.0, start + 20_000_000L)
        assertFalse(engine.isPlaying)
        engine.acceptMidiTransport(Transport.CONTINUE, 0.0, start + 80_000_000L)
        assertTrue(engine.isPlaying)
    }

    @Test fun coldClockAlignsImportedLoopWithinTheFirstBeat() = checkLoop(1024, armed = false)

    @Test fun armedLoopUsesTheKeyboardDownbeatAsItsLaunchTime() = checkLoop(2048, armed = true)

    private fun checkLoop(queued: Int, armed: Boolean) {
        val engine = PlaybackEngine()
        val clock = MidiBeatClock()
        val rate = SampleBank.SAMPLE_RATE
        val beatFrames = rate / 2
        val loop = FloatArray(4 * beatFrames) { if (it % beatFrames in 256..287) 0.8f else 0f }
        engine.assignImportedSample(0, loop, PadSample(0, "click", PlayMode.LOOP, quantizeBeats = 4f),
            SampleInfo("click", "Click", "click.wav", rate, 1, loop.size, 120f, null, SampleCategory.DRUM))
        engine.setMidiClockEnabled(true)
        if (armed) {
            engine.setPlaying(true)
            engine.renderBlock(ShortArray(256))
        }
        engine.triggerPad(0)
        assertEquals(armed, 0 in engine.armedLoopPads())
        val origin = 1_000_000_000L
        clock.start()
        engine.acceptMidiTransport(Transport.START, clock.beat, origin)
        val pcm = ShortArray(256)
        val attacks = mutableListOf<Int>()
        var loud = false
        var tick = 0
        for (frame in 0 until 4 * beatFrames + 4096 step 128) {
            val now = origin + (frame * 1e9 / rate).toLong()
            while (tick * beatFrames / 24.0 <= frame) {
                val stamp = origin + (tick * 1e9 / 48).toLong()
                clock.tick(stamp)?.let { engine.acceptMidiClock(it) }
                tick++
            }
            engine.renderBlock(pcm, now, now + (queued * 1e9 / rate).toLong())
            for (i in 0 until 128) {
                val hit = pcm[i * 2] > 1000
                if (hit && !loud) attacks.add(frame + i + queued)
                loud = hit
            }
        }
        assertEquals("attacks=$attacks", 5, attacks.size)
        assertEquals("attacks=$attacks", queued + 256, attacks.first())
        for (beat in 1..4) {
            assertTrue("beat=$beat attacks=$attacks", abs(attacks[beat] - 256 - beat * beatFrames) <= 128)
        }
    }
}

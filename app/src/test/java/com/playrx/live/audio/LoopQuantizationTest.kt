package com.playrx.live.audio

import com.playrx.live.midi.MidiEngine.Transport
import com.playrx.live.midi.MidiClockPulse
import org.junit.Assert.*
import org.junit.Test

class LoopQuantizationTest {
    private val engine = PlaybackEngine()
    private val beat = SampleBank.SAMPLE_RATE / 2 // 120 BPM

    private fun assign(pad: Int = 0, grid: Float = 4f, amplitude: Float = .4f) {
        val raw = FloatArray(4096) { amplitude }
        val id = "loop-$pad"
        engine.assignImportedSample(pad, raw,
            PadSample(pad, id, PlayMode.LOOP, snapToTempo = false, quantizeBeats = grid),
            SampleInfo(id, id, "$id.wav", SampleBank.SAMPLE_RATE, 1, raw.size, 120f, null, SampleCategory.DRUM))
    }

    private fun render(frames: Int) = ShortArray(frames * 2).also { engine.renderBlock(it) }

    @Test fun beatStopFallsOnTheExactFrameInsideTheBuffer() {
        assign(grid = 1f)
        engine.triggerPad(0)
        render(beat - 113)
        engine.triggerPad(0)
        assertEquals(setOf(0), engine.activeLoopPads())
        assertEquals(setOf(0), engine.stoppingLoopPads())
        assertTrue(engine.armedLoopPads().isEmpty())
        val audio = render(512)
        assertTrue(audio.take(113 * 2).all { it > 0 })
        assertTrue(audio.drop(113 * 2).all { it == 0.toShort() })
        assertEquals(PlaybackEngine.LoopStatus(), engine.loopStatus())
        assertTrue(engine.isPlaying)
    }

    @Test fun barSwapHasNoEarlyCutGapOrOverlapAndRecordsOnlyThePlayedBar() {
        assign()
        assign(1, amplitude = -.4f)
        engine.setRecordMode(RecordMode.SONG)
        engine.triggerPad(0)
        render(beat / 2)
        engine.triggerPad(0)
        engine.triggerPad(1)
        assertEquals(mapOf(1 to 4.0), engine.armedLoopPadsWithBeat())
        assertEquals(setOf(0), engine.stoppingLoopPads())
        render(4 * beat - beat / 2 - 237)
        assertTrue(engine.songTimeline.list().isEmpty())
        val swap = render(512)
        assertTrue(swap.take(237 * 2).all { it > 0 })
        assertTrue(swap.drop(237 * 2).all { it < 0 })
        assertEquals(setOf(1), engine.activeLoopPads())
        assertEquals(1, engine.songTimeline.list().single().lengthBars)
        engine.stopAll()
        assertEquals(2, engine.songTimeline.list().single { it.pad == 1 }.startBar)
    }

    @Test fun anotherTapCancelsEitherRequestAndPreservesTheRunningLoop() {
        assign()
        engine.triggerPad(0)
        render(512)
        repeat(2) {
            engine.triggerPad(0)
            engine.triggerPad(5)
        }
        assertEquals(PlaybackEngine.LoopStatus(active = setOf(0)), engine.loopStatus())
        assertTrue(render(beat * 4).all { it > 0 })
        assertEquals(setOf(0), engine.activeLoopPads())
    }

    @Test fun offAndExactGridTapsAreImmediate() {
        assign(grid = 0f)
        engine.setPlaying(true)
        render(512)
        engine.triggerPad(0)
        assertTrue(render(512).all { it > 0 })
        engine.triggerPad(0)
        assertTrue(render(512).all { it == 0.toShort() })
        engine.stopAll()
        engine.triggerPad(5)
        render(beat * 4)
        engine.triggerPad(5)
        assertEquals(PlaybackEngine.LoopStatus(), engine.loopStatus())
    }

    @Test fun builtInLoopsFollowTheBarAcrossTempoChanges() {
        engine.triggerPad(5)
        render(beat)
        engine.triggerPad(5)
        engine.setTempo(180f)
        render(SampleBank.SAMPLE_RATE - 1)
        assertEquals(setOf(5), engine.stoppingLoopPads())
        render(1)
        assertEquals(PlaybackEngine.LoopStatus(), engine.loopStatus())
    }

    @Test fun globalStopImmediatelyClearsBothKindsOfRequest() {
        assign()
        engine.triggerPad(0)
        render(512)
        engine.triggerPad(0)
        engine.triggerPad(5)
        engine.stopAll()
        assertFalse(engine.isPlaying)
        assertEquals(PlaybackEngine.LoopStatus(), engine.loopStatus())
        engine.setPlaying(true)
        assertTrue(render(4 * beat + 512).all { it == 0.toShort() })
    }

    @Test fun stopFollowsExternalDownbeatAt130BpmWithBufferedAudio() {
        assign()
        engine.setMidiClockEnabled(true)
        engine.triggerPad(0)
        val start = 1_000_000_000L
        val rate = SampleBank.SAMPLE_RATE
        val beatFrames = rate * 60.0 / 130
        val queued = 1024
        val block = ShortArray(256)
        var tick = 0
        var firstSilent = -1
        for (frame in 0 until (beatFrames * 4).toInt() + 512 step 128) {
            val now = start + (frame * 1e9 / rate).toLong()
            while (tick * beatFrames / 24 <= frame) {
                val stamp = start + (tick * 60e9 / (24 * 130)).toLong()
                engine.acceptMidiClock(MidiClockPulse(130f, stamp, tick / 24.0))
                tick++
            }
            if (frame == 4096) engine.triggerPad(0)
            engine.renderBlock(block, now, now + (queued * 1e9 / rate).toLong())
            for (i in 0 until 128) {
                if (firstSilent == -1 && block[i * 2].toInt() == 0) firstSilent = queued + frame + i
            }
        }
        assertEquals(4 * beatFrames, firstSilent.toDouble(), 2.0)
        assertTrue(engine.activeLoopPads().isEmpty())
    }

    @Test fun midiStopPausesImmediatelyAndContinueResumesOnlyTheRetainedLoop() {
        assign()
        assign(1)
        engine.setMidiClockEnabled(true)
        engine.triggerPad(0)
        engine.triggerPad(1)
        render(512)
        engine.triggerPad(0)
        val now = System.nanoTime()
        engine.acceptMidiTransport(Transport.STOP, 0.0, now)
        assertFalse(engine.isPlaying)
        assertEquals(PlaybackEngine.LoopStatus(active = setOf(1)), engine.loopStatus())
        assertTrue(render(512).all { it == 0.toShort() })
        engine.acceptMidiTransport(Transport.CONTINUE, 0.0, now)
        assertTrue(render(512).all { it > 0 })
        assertEquals(setOf(1), engine.activeLoopPads())
    }

    @Test fun changingModeOrUnloadingCannotLeaveAQueuedStopThatRelaunches() {
        assign()
        assign(1)
        engine.triggerPad(0)
        engine.triggerPad(1)
        render(512)
        engine.triggerPad(0)
        engine.triggerPad(1)
        engine.updateImportedAssignment(0, engine.importedAssignment(0)!!.copy(playMode = PlayMode.GATE))
        engine.clearImportedSample(1)
        assertEquals(PlaybackEngine.LoopStatus(), engine.loopStatus())
        assertTrue(render(4 * beat).all { it == 0.toShort() })
    }

    @Test fun sceneWinsWhenItKeepsOneQueuedLoopAndDropsAnother() {
        val scene = LiveScene("a", "A", engine.selectedSequence()!!.id, listOf(5, 7))
        assertTrue(engine.launchScene(scene))
        render(512)
        engine.triggerPad(5)
        engine.triggerPad(7)
        engine.launchScene(scene.copy(id = "b", loopPads = listOf(5)))
        render(4 * beat)
        assertEquals(PlaybackEngine.LoopStatus(active = setOf(5)), engine.loopStatus())
    }
}

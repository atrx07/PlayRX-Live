package com.playrx.live.audio

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRegressionTest {
    private val engine = PlaybackEngine()
    private val output = ShortArray(1024)

    private fun assign(pad: Int, mode: PlayMode) {
        val raw = FloatArray(4096) { 0.45f }
        val info = SampleInfo("sample", "sample", "sample.wav", 44100, 1, raw.size, 120f, null, SampleCategory.DRUM)
        engine.assignImportedSample(pad, raw, PadSample(pad, info.id, mode, snapToTempo = false), info)
    }

    private fun renderPeak(): Int {
        engine.renderBlock(output)
        return output.maxOf { abs(it.toInt()) }
    }

    @Test
    fun activeImportedLoopRespondsToMuteSoloAndFaders() {
        assign(0, PlayMode.LOOP)
        engine.setColumnMuted(0, true)
        engine.triggerPad(0)
        assertEquals(0, renderPeak())
        engine.setColumnMuted(0, false)
        val normal = renderPeak()
        assertTrue(normal > 0)

        engine.setColumnVolume(0, 0.5f)
        val quieter = renderPeak()
        assertTrue(quieter in 1 until normal)
        engine.setPadVolume(0, 0.5f)
        assertTrue(renderPeak() in 1 until quieter)

        engine.setPadMuted(0, true)
        assertEquals(0, renderPeak())
        engine.setPadMuted(0, false)
        engine.setColumnSolo(1, true)
        assertEquals(0, renderPeak())
        engine.setPadSolo(0, true)
        assertTrue(renderPeak() > 0)
        assertEquals(setOf(0), engine.activeLoopPads())
    }

    @Test
    fun stopClearsQueuedVoicesArmedLoopsAndGateHolds() {
        assign(0, PlayMode.GATE)
        engine.setPlaying(true)
        renderPeak()
        engine.triggerPad(5)
        engine.triggerOneShot(1)
        engine.pressGatePad(0)
        assertEquals(setOf(5), engine.armedLoopPads())
        assertEquals(setOf(0), engine.activeGatePads())

        engine.stopAll()
        assertFalse(engine.isPlaying)
        assertTrue(engine.activeLoopPads().isEmpty())
        assertTrue(engine.armedLoopPads().isEmpty())
        assertTrue(engine.activeGatePads().isEmpty())
        assertEquals(0, renderPeak())
        engine.setPlaying(true)
        assertEquals(0, renderPeak())
        engine.pressGatePad(0)
        assertTrue(renderPeak() > 0)
    }

    @Test
    fun renderAndTransportControlsCanRunConcurrently() {
        assign(0, PlayMode.LOOP)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val render = workers.submit {
                repeat(200) { renderPeak() }
            }
            val controls = workers.submit {
                repeat(200) {
                    engine.triggerPad(0)
                    engine.triggerOneShot(1)
                    engine.setPlaying(false)
                    engine.stopAll()
                }
            }
            render.get(10, TimeUnit.SECONDS)
            controls.get(10, TimeUnit.SECONDS)
            assertEquals(0, renderPeak())
        } finally {
            workers.shutdownNow()
        }
    }
}

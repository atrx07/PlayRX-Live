package com.playrx.live.ui

import com.playrx.live.audio.SampleBank
import org.junit.Assert.assertEquals
import org.junit.Test

class PerformanceConsoleTest {
    @Test
    fun banksCoverEveryPadExactlyOnce() {
        assertEquals(listOf(16, 16, 16), PadBanks.map { it.size })
        assertEquals(SampleBank.PAD_NAMES.indices.toList(), PadBanks.flatten())
    }

    @Test
    fun gateHoldsApplyOnlyToLoopPerformance() {
        val loop = PlayRxState(gatePads = setOf(0))
        assertEquals(PadInput.HOLD, loop.padInput(0))
        assertEquals(PadInput.TRIGGER, loop.padInput(1))
        assertEquals(PadInput.ONE_SHOT, loop.copy(selectedTab = "DRUM").padInput(0))
    }

    @Test
    fun editAndSampleSelectionTakePriorityOverPlayback() {
        val gate = PlayRxState(gatePads = setOf(0))
        assertEquals(PadInput.SELECT, gate.copy(editPattern = true).padInput(0))
        assertEquals(PadInput.SELECT, gate.copy(editPattern = true, selectedTab = "DRUM").padInput(0))
        assertEquals(PadInput.SELECT, gate.copy(selectedPanel = "SAMPLES").padInput(0))
    }
}

package com.playrx.live.ui

import android.media.midi.MidiReceiver
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.playrx.live.MainActivity
import com.playrx.live.audio.*
import com.playrx.live.midi.MidiEngine
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class MidiDemoTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun field(owner: Any, name: String): Any =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)

    private val engine get() = field(ui.activity, "engine") as PlaybackEngine

    @Test fun openBundledDemoPlaysGrooveAndSavesEditableScenes() {
        ui.onNodeWithText("Menu").performClick()
        ui.onNodeWithText("Projects").performClick()
        ui.onNodeWithText("New project").performClick()
        ui.onNode(hasText("Night Drive") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil(30000) { engine.activeLoopPads() == setOf(8, 4, 5) }
        assertEquals(setOf(0, 4, 5, 8, 16), engine.importedPadIds())
        val saved = ProjectStore.list(ui.activity).first { it.name.startsWith("Night Drive") }
        val project = ProjectFile.fromJson(ProjectStore.load(ui.activity, saved.name)!!)!!
        assertEquals(listOf("Intro", "Groove", "Break"), project.liveScenes.map { it.name })
        assertTrue(project.followLiveChords)
        assertEquals(100f, project.bpm, 0f)
        for (pad in engine.importedPadIds()) {
            assertEquals(pad == 4 || pad == 5, engine.importedAssignment(pad)!!.followChordRoot)
        }
        ui.onNodeWithText("Break").performClick()
    }

    @Test fun reopenSavedDemoFromRecentProjectsAfterRestart() {
        val demo = NightDriveDemo.project()
        SampleStore.installNightDrive(ui.activity)
        val name = checkNotNull(ProjectStore.save(ui.activity, demo.name) { demo.copy(name = it) })
        ui.activityRule.scenario.recreate()
        repeat(2) {
            ui.onNodeWithText("Menu").performClick()
            ui.onNodeWithText("Projects").performClick()
            ui.waitUntil(5000) { ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(name).performClick()
            ui.waitUntil(15000) { ui.onAllNodesWithText("Groove").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(setOf(0, 4, 5, 8, 16), engine.importedPadIds())
            ui.onNodeWithText("Groove").performClick()
            ui.waitUntil(5000) { engine.activeLoopPads() == setOf(8, 4, 5) }
        }
    }

    @Test fun calibrationOpensWithoutRecordingAndRequiresAnActiveClock() {
        ui.onNodeWithContentDescription("Tempo and project settings").performClick()
        ui.onNodeWithText("Sync calibration ·", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Sync calibration").assertIsDisplayed()
        ui.onNodeWithText("Auto calibrate").assertIsNotEnabled()
        ui.onNode(hasText("Done") and hasAnyAncestor(isDialog())).performClick()
        ui.onNodeWithText("Project settings").assertExists()
    }

    @Test fun tapAgainCancelsTheStopCueWithoutInterruptingTheLoop() {
        val playback = engine
        ui.runOnIdle { playback.stop() } // advance the mixer manually between taps
        val pad = ui.onNodeWithText("P1")
        pad.performClick()
        playback.renderBlock(ShortArray(1024))
        pad.performClick()
        pad.assert(hasStateDescription("Stop queued"))
        assertEquals(setOf(5), playback.activeLoopPads())
        pad.performClick()
        pad.assert(hasStateDescription("Playing"))
        assertTrue(playback.stoppingLoopPads().isEmpty())
        pad.performClick()
        ui.onNodeWithText("Stop").performClick()
        assertEquals(PlaybackEngine.LoopStatus(), playback.loopStatus())
        pad.assert(hasStateDescription("Loop"))
    }

    @Test fun incomingMidiRetunesSoundingMelodyAssignedToKick() {
        // Drive the same Android receiver used by USB. Pump mixer blocks manually
        // so pitch measurements have identical timing on devices and emulators.
        val midi = field(ui.activity, "midiEngine") as MidiEngine
        val receiver = field(midi, "receiver") as MidiReceiver
        val playback = engine
        ui.runOnIdle { playback.stop() }
        val root = 233.08188
        val source = SampleEngine.sineTone(root, 2.0)
        val info = SampleInfo("melody", "Phrase 130 BPM Bb Min.wav", "phrase.wav",
            44100, 1, source.size, 130f, 10, SampleCategory.DRUM, KeyMode.MINOR)
        playback.assignImportedSample(0, source, PadSample(0, info.id, PlayMode.LOOP,
            snapToTempo = false, followProjectKey = false, fitLoopToBars = false), info)
        playback.triggerPad(0)

        fun checkPitch(expected: Double, other: Double) {
            val block = ShortArray(1024)
            repeat(12) { playback.renderBlock(block) }
            val samples = ShortArray(8192)
            for (offset in samples.indices step 512) {
                playback.renderBlock(block)
                for (i in 0 until 512) samples[offset + i] = block[i * 2]
            }
            fun energy(hz: Double): Double {
                var x = 0.0
                var y = 0.0
                for (i in samples.indices) {
                    val phase = 2 * PI * hz * i / 44100
                    x += samples[i] * cos(phase)
                    y += samples[i] * sin(phase)
                }
                return x * x + y * y
            }
            assertTrue("Expected dominant pitch at $expected Hz", energy(expected) > 12 * energy(other))
        }
        fun chord(rootNote: Int) {
            val notes = byteArrayOf(0xb0.toByte(), 123, 0, 0x90.toByte(), rootNote.toByte(), 96,
                (rootNote + 4).toByte(), 96, (rootNote + 7).toByte(), 96)
            receiver.send(notes, 0, notes.size, System.nanoTime())
            ui.waitForIdle()
        }
        ui.onNodeWithContentDescription("Edit").performClick()
        ui.onNodeWithText("Expand").performClick()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("Playback").performClick()
        ui.onNodeWithText("Quantize").assertIsDisplayed()
        ui.onNodeWithText("Harmony").performClick()
        checkPitch(root, 261.63)
        chord(48)
        checkPitch(261.63, root)
        ui.onNodeWithText("+2 st").assertIsDisplayed()
        chord(50)
        checkPitch(293.66, 261.63)
        ui.onNodeWithText("+4 st").assertIsDisplayed()
        assertEquals(setOf(0), playback.activeLoopPads())
    }
}

package com.playrx.live.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.ScreenOrientation
import com.playrx.live.audio.PadNames
import com.playrx.live.audio.PadTuning
import com.playrx.live.audio.PadSample
import com.playrx.live.audio.PlayMode
import com.playrx.live.audio.SampleCategory
import com.playrx.live.audio.SampleInfo
import com.playrx.live.audio.SampleFolder
import com.playrx.live.audio.SampleClipboard
import org.junit.Rule
import org.junit.Test

/**
 * Visual QA for PlayRX Live, rendered by Paparazzi on the JVM — no
 * emulator, no device, no KVM needed. GitHub Actions runs
 * `gradle recordPaparazziDebug` (manual screenshots job in android.yml)
 * and uploads app/build/paparazzi/ as an artifact for review.
 *
 * The console is covered on phone and tablet in both orientations:
 * - Phone portrait: Pixel 6, portrait (handheld use)
 * - Phone landscape: Pixel 6, landscape (the music-rest use — primary)
 * - Tablet portrait: Pixel C, portrait
 * - Tablet landscape: Pixel C, landscape
 *
 * Record writes PNGs to app/src/test/snapshots/ — that is the path
 * the screenshots job in android.yml uploads as an artifact.
 *
 * States:
 * - loopDefault: fresh LOOP tab, nothing playing
 * - loopPlaying: LOOP tab, two loop pads active, step 3 playing, chord shown
 * - drumSequencer: DRUM tab, Kick pad with a 4-on-the-floor pattern
 * - loopEditMixer: LOOP tab, edit mode on, one pad muted, one column soloed
 *
 * To record locally / in CI: ./gradlew recordPaparazziDebug
 * To verify against goldens: ./gradlew verifyPaparazziDebug
 * (Goldens are binary PNGs and are NOT committed via the agent's
 * text-only push tooling — see docs; record/review mode is the loop
 * until approved goldens are committed via web upload / direct access.)
 */
private fun defaultState(): PlayRxState = PlayRxState(showStartupCue = true)

private fun playingState(): PlayRxState = PlayRxState(
    chordText = "C major",
    midiStatus = "PSR-SX700 connected via USB",
    isPlaying = true,
    bpm = 127f,
    masterVolume = 0.8f,
    currentStep = 3,
    // Loop pads are columns 5 (Pad) and 7 (FX): pad 5 and pad 15.
    activeLoops = setOf(5, 15),
    armedLoops = setOf(13),
    stoppingLoops = setOf(15),
    padSampleNames = mapOf(5 to "Warm pad.wav"),
    selectedPad = 5,
    projectKeyMidi = 5,
    transportBar = 2,
    transportBeat = 3,
    barProgress = 0.5f,
)

private fun drumState(): PlayRxState {
    // DRUM tab: one-shot grid + Scale Keyboard (F minor, octave 4),
    // loops still playing underneath.
    val steps = List(48) { List(16) { false } }.toMutableList()
    steps[0] = listOf(true, false, false, false, true, false, false, false, true, false, false, false, true, false, false, false)
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        isPlaying = true,
        bpm = 127f,
        currentStep = 4,
        selectedPad = 0,
        selectedTab = "DRUM",
        projectKeyMidi = 5,
        scaleName = "Minor",
        scaleOctave = 4,
        activeLoops = setOf(5),
        steps = steps,
    )
}

private fun seqState(): PlayRxState {
    val steps = List(48) { List(16) { false } }.toMutableList()
    // Kick 1 (pad 0): 4-on-the-floor; Snare 1 (pad 1): backbeat.
    steps[0] = listOf(true, false, false, false, true, false, false, false, true, false, false, false, true, false, false, false)
    steps[1] = listOf(false, false, false, false, true, false, false, false, false, false, false, false, true, false, false, false)
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        isPlaying = true,
        bpm = 127f,
        currentStep = 4,
        selectedPad = 0,
        selectedTab = "SEQ",
        sequences = listOf(Triple("seq-1", "Seq 1", 5), Triple("seq-2", "Chorus", 0)),
        selectedSequenceId = "seq-1",
        selectedSequenceLoop = true,
        selectedSequenceGain = 0.8f,
        selectedStep = 4,
        stepVelocity = 0.8f,
        stepOffset = 0f,
        stepDuration = 0.25f,
        stepRoll = 2,
        stepPitch = 0,
        steps = steps,
    )
}

private fun editState(): PlayRxState {
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        selectedPanel = "EDIT",
        editPattern = true,
        selectedPadSampleName = "Sunset Keys 80.wav",
        padNames = PadNames().rename(0, "Sunset Keys"),
        padPlayModes = mapOf(0 to PlayMode.LOOP),
        samplePlayMode = "LOOP",
        editorInfo = SampleInfo("keys", "Sunset Keys 80.wav", "keys.wav", 48000, 2, 360000, 80f, 10, SampleCategory.MELODY),
        renderedBeats = 8f,
        followLiveChords = true,
        sampleFollowsChord = true,
        padTuning = PadTuning("C major", 2, 0),
        sampleTranspose = 0,
        sampleSnapToTempo = true,
        sampleOriginalBpm = 80f,
        sampleOriginalKey = 10,
        sampleQuantizeBeats = 4f,
        sampleGain = 1.25f,
        samplePan = -0.3f,
        sampleFilterHz = 8000f,
        sampleRepeat = 1,
        sampleTrimStart = 0.1f,
        sampleTrimEnd = 0.9f,
        samplePeaks = List(768) { i -> (1f - i % 96 / 112f) * (.4f + .6f * kotlin.math.abs(kotlin.math.sin(i * 1.67).toFloat())) },
    )
}

private fun samplesState(): PlayRxState {
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        selectedPanel = "SAMPLES",
        samples = listOf(
            SampleInfo("drums", "Drum Loop.wav", "drums.wav", 44100, 2, 132300, 80f, null, SampleCategory.DRUM),
            SampleInfo("melody", "Melody Loop.wav", "melody.wav", 44100, 2, 132300, 80f, 10, SampleCategory.MELODY),
            SampleInfo("bass", "Bass Loop.wav", "bass.wav", 44100, 2, 132300, 80f, 10, SampleCategory.BASS),
            SampleInfo("kick", "Kick One-Shot.wav", "kick.wav", 44100, 1, 8000, null, null, SampleCategory.DRUM),
        ).map { it.copy(folderId = "show") },
        sampleFolders = listOf(SampleFolder("show", "Live set"), SampleFolder("fills", "Fills", "show")),
        sampleFolder = "show",
        samplesSearch = "loop",
        samplesCategory = "All",
    )
}

private fun importSetupState(): PlayRxState {
    val state = samplesState()
    return state.copy(sampleSetup = PadSample(5, "melody", PlayMode.LOOP, quantizeBeats = 4f))
}

private fun fxState(): PlayRxState {
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        selectedPanel = "FX",
        delayOn = true,
        delayDivisionBeats = 0.75f,
        delayMix = 0.4f,
        delayFeedback = 0.5f,
        beatRepeat = "1/8",
        beatRepeatMix = 0.7f,
        masterFilterCutoffHz = 2400f,
        columnSends = listOf(0.8f, 0.5f, 0.5f, 0.3f, 0.5f, 0.6f, 0.5f, 0.5f),
    )
}

private fun mixerEqState(): PlayRxState {
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        selectedPanel = "MIXER",
        mixerTab = "Eq Filter",
        columnFilters = listOf(0f, 0f, 800f, 0f, 2400f, 0f, 0f, 12000f),
    )
}

private fun projectsState(): PlayRxState {
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        showProjects = true,
        projects = listOf(
            com.playrx.live.audio.ProjectMeta("Night Drive", 1762620000000L, 100f, 7),
            com.playrx.live.audio.ProjectMeta("Verse idea", 1762533600000L, 127f, 10),
        ),
        activeProjectName = "Night Drive",
        recordMode = "OFF",
        recordings = listOf("master-20261108-203000.wav"),

    )
}

private fun songState(): PlayRxState {
    val clips = listOf(
        com.playrx.live.audio.SongClip("clip-1", 5, 1, 4, 5, "Pad 1"),
        com.playrx.live.audio.SongClip("clip-2", 0, 1, 2, 0, "Kick 1"),
        com.playrx.live.audio.SongClip("clip-3", 0, 5, 4, 0, "Kick 1"),
        com.playrx.live.audio.SongClip("clip-4", 3, 9, 4, 27, "Bass 4"),
    )
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        isPlaying = true,
        bpm = 127f,
        selectedPad = 5,
        selectedTab = "SONG",
        selectedPanel = "MIXER",
        songClips = clips,
        selectedClipId = "clip-1",
        songLengthBars = 16,
        songVisibleBars = 8,
        songBar = 2,
        transportBar = 2,
        transportBeat = 1,
        activeLoops = setOf(5),
    )
}

private fun editMixerState(): PlayRxState {
    val padVolumes = List(48) { 1f }.toMutableList().apply { this[5] = 0.5f }
    val padMuted = List(48) { false }.toMutableList().apply { this[0] = true }
    val columnSolo = List(8) { false }.toMutableList().apply { this[3] = true }
    return PlayRxState(
        chordText = "C major",
        midiStatus = "PSR-SX700 connected via USB",
        editPattern = true,
        selectedPad = 5,
        // Bottom panel on EDIT: proves Edit is its own switchable
        // panel below the grid, not a side column in LOOP.
        selectedPanel = "EDIT",
        selectedPadSampleName = "bass-loop.wav",
        samplePlayMode = "LOOP",
        sampleTranspose = 3,
        sampleSnapToTempo = true,
        sampleCutToGrid = false,
        sampleReverse = false,
        sampleOriginalBpm = 100f,
        sampleOriginalKey = 0,
        sampleQuantizeBeats = 4f,
        padVolumes = padVolumes,
        padMuted = padMuted,
        columnSolo = columnSolo,
    )
}

private fun Paparazzi.captureSync() {
    val state = playingState().copy(
        midiClockEnabled = true, clockHasPosition = true, clockTempo = 127f,
        sync = SyncSettings(output = "USB · PSR-E463", usb = true, offsetMs = -18, verified = true,
            message = "Verified · 0.6 ms remaining · 6/6 hits agree"),
    )
    snapshot {
        Box(Modifier.fillMaxSize().background(DarkBg).padding(8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 680.dp).fillMaxWidth().background(DarkPanel, ControlShape)) {
                SyncPanel(state, PlayRxActions(), false) {}
            }
        }
    }
}

class PhonePortraitScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6,
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    @Test fun syncCalibration() = paparazzi.captureSync()

    @Test fun loopDefault() {
        paparazzi.snapshot { PlayRxScreen(defaultState(), isLandscape = false) }
    }

    @Test fun loopPlaying() {
        paparazzi.snapshot { PlayRxScreen(playingState(), isLandscape = false) }
    }

    @Test fun drumPads() {
        paparazzi.snapshot { PlayRxScreen(drumState(), isLandscape = false) }
    }

    @Test fun drumScale() {
        paparazzi.snapshot { PlayRxScreen(drumState().copy(drumKeys = true), isLandscape = false) }
    }

    @Test fun loopEditMixer() {
        paparazzi.snapshot { PlayRxScreen(editMixerState(), isLandscape = false) }
    }

    @Test fun projectSettings() {
        paparazzi.snapshot { PlayRxScreen(playingState().copy(showProjectSettings = true), isLandscape = false) }
    }

    @Test fun seqEditor() {
        paparazzi.snapshot { PlayRxScreen(seqState(), isLandscape = false) }
    }

    @Test fun songTimeline() {
        paparazzi.snapshot { PlayRxScreen(songState(), isLandscape = false) }
    }

    @Test fun projectsOverlay() {
        paparazzi.snapshot { PlayRxScreen(projectsState(), isLandscape = false) }
    }

    @Test fun fxPanel() {
        paparazzi.snapshot { PlayRxScreen(fxState(), isLandscape = false) }
    }

    @Test fun mixerEq() {
        paparazzi.snapshot { PlayRxScreen(mixerEqState(), isLandscape = false) }
    }

    @Test fun editComplete() {
        paparazzi.snapshot { PlayRxScreen(editState(), isLandscape = false) }
    }

    @Test fun importSetup() {
        paparazzi.snapshot { PlayRxScreen(importSetupState(), isLandscape = false) }
    }

    @Test fun samplesSearch() {
        paparazzi.snapshot { PlayRxScreen(samplesState(), isLandscape = false) }
    }

    @Test fun samplesBrowser() {
        paparazzi.snapshot { PlayRxScreen(samplesState().copy(samplesSearch = "", audioPreviewId = "bass"), isLandscape = false) }
    }

    @Test fun samplesPaste() {
        val state = samplesState().copy(samplesSearch = "", sampleFolder = "fills",
            sampleClipboard = SampleClipboard(setOf("kick", "bass"), cut = true))
        paparazzi.snapshot { PlayRxScreen(state, isLandscape = false) }
    }
}

class PhoneLandscapeScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    @Test fun syncCalibration() = paparazzi.captureSync()

    @Test fun loopDefault() {
        paparazzi.snapshot { PlayRxScreen(defaultState(), isLandscape = true) }
    }

    @Test fun loopPlaying() {
        paparazzi.snapshot { PlayRxScreen(playingState(), isLandscape = true) }
    }

    @Test fun drumPads() {
        paparazzi.snapshot { PlayRxScreen(drumState(), isLandscape = true) }
    }

    @Test fun drumScale() {
        paparazzi.snapshot { PlayRxScreen(drumState().copy(drumKeys = true), isLandscape = true) }
    }

    @Test fun loopEditMixer() {
        paparazzi.snapshot { PlayRxScreen(editMixerState(), isLandscape = true) }
    }

    @Test fun projectSettings() {
        paparazzi.snapshot { PlayRxScreen(playingState().copy(showProjectSettings = true), isLandscape = true) }
    }

    @Test fun seqEditor() {
        paparazzi.snapshot { PlayRxScreen(seqState(), isLandscape = true) }
    }

    @Test fun songTimeline() {
        paparazzi.snapshot { PlayRxScreen(songState(), isLandscape = true) }
    }

    @Test fun projectsOverlay() {
        paparazzi.snapshot { PlayRxScreen(projectsState(), isLandscape = true) }
    }

    @Test fun fxPanel() {
        paparazzi.snapshot { PlayRxScreen(fxState(), isLandscape = true) }
    }

    @Test fun mixerEq() {
        paparazzi.snapshot { PlayRxScreen(mixerEqState(), isLandscape = true) }
    }

    @Test fun editPlayback() {
        paparazzi.snapshot { PlayRxScreen(editState().copy(editorTab = EditorTab.PLAYBACK), isLandscape = true) }
    }

    @Test fun editSound() {
        paparazzi.snapshot { PlayRxScreen(editState().copy(editorTab = EditorTab.SOUND), isLandscape = true) }
    }

    @Test fun editHarmony() {
        paparazzi.snapshot { PlayRxScreen(editState().copy(editorTab = EditorTab.HARMONY), isLandscape = true) }
    }

    @Test fun editComplete() {
        paparazzi.snapshot { PlayRxScreen(editState(), isLandscape = true) }
    }

    @Test fun importSetup() {
        paparazzi.snapshot { PlayRxScreen(importSetupState(), isLandscape = true) }
    }

    @Test fun samplesSearch() {
        paparazzi.snapshot { PlayRxScreen(samplesState(), isLandscape = true) }
    }

    @Test fun samplesBrowser() {
        paparazzi.snapshot { PlayRxScreen(samplesState().copy(samplesSearch = "", audioPreviewId = "bass"), isLandscape = true) }
    }

    @Test fun samplesPaste() {
        val state = samplesState().copy(samplesSearch = "", sampleFolder = "fills",
            sampleClipboard = SampleClipboard(setOf("kick", "bass"), cut = true))
        paparazzi.snapshot { PlayRxScreen(state, isLandscape = true) }
    }
}

class TabletPortraitScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_C.copy(orientation = ScreenOrientation.PORTRAIT),
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    @Test fun loopDefault() {
        paparazzi.snapshot { PlayRxScreen(defaultState(), isLandscape = false) }
    }

    @Test fun loopPlaying() {
        paparazzi.snapshot { PlayRxScreen(playingState(), isLandscape = false) }
    }

    @Test fun drumPads() {
        paparazzi.snapshot { PlayRxScreen(drumState(), isLandscape = false) }
    }

    @Test fun drumScale() {
        paparazzi.snapshot { PlayRxScreen(drumState().copy(drumKeys = true), isLandscape = false) }
    }

    @Test fun loopEditMixer() {
        paparazzi.snapshot { PlayRxScreen(editMixerState(), isLandscape = false) }
    }

    @Test fun projectSettings() {
        paparazzi.snapshot { PlayRxScreen(playingState().copy(showProjectSettings = true), isLandscape = false) }
    }

    @Test fun seqEditor() {
        paparazzi.snapshot { PlayRxScreen(seqState(), isLandscape = false) }
    }

    @Test fun songTimeline() {
        paparazzi.snapshot { PlayRxScreen(songState(), isLandscape = false) }
    }

    @Test fun projectsOverlay() {
        paparazzi.snapshot { PlayRxScreen(projectsState(), isLandscape = false) }
    }

    @Test fun fxPanel() {
        paparazzi.snapshot { PlayRxScreen(fxState(), isLandscape = false) }
    }

    @Test fun mixerEq() {
        paparazzi.snapshot { PlayRxScreen(mixerEqState(), isLandscape = false) }
    }

    @Test fun editComplete() {
        paparazzi.snapshot { PlayRxScreen(editState(), isLandscape = false) }
    }

    @Test fun samplesSearch() {
        paparazzi.snapshot { PlayRxScreen(samplesState(), isLandscape = false) }
    }
}

class TabletLandscapeScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_C,
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    @Test fun loopDefault() {
        paparazzi.snapshot { PlayRxScreen(defaultState(), isLandscape = true) }
    }

    @Test fun loopPlaying() {
        paparazzi.snapshot { PlayRxScreen(playingState(), isLandscape = true) }
    }

    @Test fun drumPads() {
        paparazzi.snapshot { PlayRxScreen(drumState(), isLandscape = true) }
    }

    @Test fun drumScale() {
        paparazzi.snapshot { PlayRxScreen(drumState().copy(drumKeys = true), isLandscape = true) }
    }

    @Test fun loopEditMixer() {
        paparazzi.snapshot { PlayRxScreen(editMixerState(), isLandscape = true) }
    }

    @Test fun projectSettings() {
        paparazzi.snapshot { PlayRxScreen(playingState().copy(showProjectSettings = true), isLandscape = true) }
    }

    @Test fun seqEditor() {
        paparazzi.snapshot { PlayRxScreen(seqState(), isLandscape = true) }
    }

    @Test fun songTimeline() {
        paparazzi.snapshot { PlayRxScreen(songState(), isLandscape = true) }
    }

    @Test fun projectsOverlay() {
        paparazzi.snapshot { PlayRxScreen(projectsState(), isLandscape = true) }
    }

    @Test fun fxPanel() {
        paparazzi.snapshot { PlayRxScreen(fxState(), isLandscape = true) }
    }

    @Test fun mixerEq() {
        paparazzi.snapshot { PlayRxScreen(mixerEqState(), isLandscape = true) }
    }

    @Test fun editComplete() {
        paparazzi.snapshot { PlayRxScreen(editState(), isLandscape = true) }
    }

    @Test fun samplesSearch() {
        paparazzi.snapshot { PlayRxScreen(samplesState(), isLandscape = true) }
    }
}


class CompactConsoleScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 945, screenHeight = 1680, fontScale = 1.5f),
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    @Test fun recordingTransport() {
        val saving = playingState().copy(recordMode = "MASTER", masterExportInProgress = true)
        paparazzi.snapshot { PlayRxScreen(saving, isLandscape = false) }
    }

    @Test fun finalDrumBank() {
        paparazzi.snapshot { PlayRxScreen(drumState().copy(drumBank = 2), isLandscape = false) }
    }
}

// Cover full workspaces that can otherwise be obscured by a tool pane or dialog.
@org.junit.runner.RunWith(org.junit.runners.Parameterized::class)
class LiveWorkspaceScreenshotTest(private val landscape: Boolean) {
    companion object {
        @JvmStatic
        @org.junit.runners.Parameterized.Parameters(name = "landscape={0}")
        fun orientations() = listOf(false, true)
    }

    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(
            orientation = if (landscape) ScreenOrientation.LANDSCAPE else ScreenOrientation.PORTRAIT,
        ),
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    private fun capture(state: PlayRxState) = paparazzi.snapshot { PlayRxScreen(state, isLandscape = landscape) }

    private val liveSet = playingState().copy(
        liveScenes = com.playrx.live.audio.ArrangerStarter.project().liveScenes,
        activeProjectName = "Arranger Starter",
        padNames = PadNames(colorCodes = false),
        activeSceneId = "verse",
        queuedSceneId = "chorus",
    )

    @Test fun launchScenes() = capture(liveSet)
    @Test fun manageScenes() = capture(liveSet.copy(showScenes = true))
    @Test fun midiSetup() = capture(liveSet.copy(showMidiSetup = true, followLiveChords = true))
    @Test fun arrangeSong() = capture(songState().copy(selectedPanel = null))
    @Test fun editSequence() = capture(seqState().copy(selectedStep = -1))
    @Test fun savedTake() = capture(liveSet.copy(savedTake = "take.wav"))
}

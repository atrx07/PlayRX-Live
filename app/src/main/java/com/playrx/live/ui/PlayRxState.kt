package com.playrx.live.ui

import com.playrx.live.audio.LiveScene
import com.playrx.live.audio.PadNames
import com.playrx.live.audio.PadTuning
import com.playrx.live.audio.PadSample
import com.playrx.live.audio.PlayMode
import com.playrx.live.audio.PlaybackMeters
import com.playrx.live.audio.SampleBank
import com.playrx.live.audio.LibraryEdit
import com.playrx.live.audio.SampleClipboard
import com.playrx.live.audio.SampleFolder
import com.playrx.live.audio.SampleInfo

/**
 * All state the PlayRX screen renders, as plain data.
 *
 * MainActivity builds this from the live PlaybackEngine + MIDI state.
 * Paparazzi screenshot tests build it directly with canned values, so
 * the screen can be rendered on the JVM with no Activity, no engine,
 * and no MIDI device.
 */
data class PlayRxState(
    val chordText: String = "No chord",
    val midiStatus: String = "MIDI disconnected",
    val isPlaying: Boolean = false,
    val showStartupCue: Boolean = false,
    val bpm: Float = 120f,
    val masterVolume: Float = 0.8f,
    val delayOn: Boolean = false,
    // ---- FX (2026-11-08) ----
    val delayDivisionBeats: Float = 0.75f,
    val delayMix: Float = 0.25f,
    val delayFeedback: Float = 0.35f,
    val beatRepeat: String = "Off",
    val beatRepeatMix: Float = 0.7f,
    /** Master low-pass cutoff Hz; 0 = bypass. */
    val masterFilterCutoffHz: Float = 0f,
    val columnSends: List<Float> = List(8) { 0.5f },
    val columnFilters: List<Float> = List(8) { 0f },
    /** Mixer inner tab: "Volumes" or "Eq Filter". */
    val mixerTab: String = "Volumes",
    val currentStep: Int = -1,
    /** Circular beat counter: bar (1-based), beat in bar (1..4), progress through the bar 0..1. */
    val transportBar: Int = 1,
    val transportBeat: Int = 1,
    val barProgress: Float = 0f,
    /** Project settings overlay (gear menu) open or not. */
    val showMidiSetup: Boolean = false,
    val showSync: Boolean = false,
    val sync: SyncSettings = SyncSettings(),
    val showProjectSettings: Boolean = false,
    /** Project defaults for newly assigned loops. */
    val defaultQuantizeBeats: Float = 4f,
    val defaultSnapToTempo: Boolean = true,
    val activeLoops: Set<Int> = emptySet(),
    /** Loop pads tapped while playing, waiting for the next bar/beat. */
    val armedLoops: Set<Int> = emptySet(),
    /** Audible pads scheduled to stop at their quantize boundary. */
    val stoppingLoops: Set<Int> = emptySet(),
    val selectedPad: Int = 0,
    val editPattern: Boolean = false,
    val selectedTab: String = "LOOP",
    /** Open tool panel, or null to give the performance surface the full workspace. */
    val selectedPanel: String? = null,
    val loopBank: Int = 0,
    val drumBank: Int = 0,
    val drumKeys: Boolean = false,
    val padVolumes: List<Float> = List(SampleBank.PAD_COUNT) { 1f },
    val padMuted: List<Boolean> = List(SampleBank.PAD_COUNT) { false },
    val padSolo: List<Boolean> = List(SampleBank.PAD_COUNT) { false },
    val columnVolumes: List<Float> = List(SampleBank.COLUMNS) { 1f },
    val columnMuted: List<Boolean> = List(SampleBank.COLUMNS) { false },
    val columnSolo: List<Boolean> = List(SampleBank.COLUMNS) { false },
    /** steps[pad][step], 48 pads by the selected pattern length. */
    val steps: List<List<Boolean>> = List(SampleBank.PAD_COUNT) { List(16) { false } },
    // ---- Sample import / advanced engine (2026-11-01) ----
    /** Project key as a pitch class 0..11 (C=0). Drives key dynamics. */
    val projectKeyMidi: Int = 0,
    val samples: List<SampleInfo> = emptyList(),
    val sampleFolders: List<SampleFolder> = emptyList(),
    val sampleFolder: String = "",
    val sampleClipboard: SampleClipboard? = null,
    /** Pending assignment, also used when replacing a sample from Edit. */
    val sampleSetup: PadSample? = null,
    val sampleImportInProgress: Boolean = false,
    val sampleAssignInProgress: Boolean = false,
    val sampleImportMessage: String? = null,
    val audioPreviewId: String? = null,
    /** Sample assigned to the selected pad, or null = built-in synth. */
    val selectedPadSampleName: String? = null,
    val editorTab: EditorTab = EditorTab.WAVEFORM,
    val editorInfo: SampleInfo? = null,
    val padTuning: PadTuning? = null,
    val renderedBeats: Float? = null,
    val fadeInMs: Float = 0f,
    val fadeOutMs: Float = 0f,
    val detectingSource: Boolean = false,
    val samplePlayMode: String = "LOOP",
    val sampleTranspose: Int = 0,
    val sampleFitLoopToBars: Boolean = false,
    val sampleSnapToTempo: Boolean = true,
    val sampleFollowsChord: Boolean = false,
    val sampleFollowsProjectKey: Boolean = true,
    val sampleCutToGrid: Boolean = false,
    val sampleReverse: Boolean = false,
    /** Original BPM of the selected pad's sample, or null = unknown. */
    val sampleOriginalBpm: Float? = null,
    /** Original key (pitch class) of the selected pad's sample. */
    val sampleOriginalKey: Int? = null,
    /** Quantize start and stop for the selected pad's sample: 0 = off, 1 = beat, 4 = bar. */
    val sampleQuantizeBeats: Float = 4f,
    /** Result of the last Detect-tempo run, shown in EDIT. */
    val sampleTempoDetectResult: String? = null,
    val sampleImportError: String? = null,
    // ---- EDIT completeness (2026-11-08) ----
    val sampleGain: Float = 1f,
    /** -1 = left, 0 = centre, 1 = right (real stereo pan). */
    val samplePan: Float = 0f,
    /** Per-sample low-pass cutoff Hz; 20000 = fully open. */
    val sampleFilterHz: Float = 20000f,
    val sampleRepeat: Int = 1,
    /** Trim as fractions of the sample (0..1). */
    val sampleTrimStart: Float = 0f,
    val sampleTrimEnd: Float = 1f,
    /** Waveform peaks for the selected pad's sample (0..1). */
    val samplePeaks: List<Float> = emptyList(),
    /** Pads whose assigned sample plays in GATE mode (hold to play). */
    val gatePads: Set<Int> = emptySet(),
    val padPlayModes: Map<Int, PlayMode> = emptyMap(),
    val heldGatePads: Set<Int> = emptySet(),
    val readMeters: ((PlaybackMeters) -> Boolean)? = null,
    val meterRevision: Int = 0,
    val padNames: PadNames = PadNames(),
    val padSampleNames: Map<Int, String> = emptyMap(),
    // ---- SAMPLES collection (2026-11-08) ----
    val samplesSearch: String = "",
    /** "All" or a SampleCategory name. */
    val samplesCategory: String = "All",
    // ---- SEQ for real (2026-11-08) ----
    /** Sequence list: (id, name, step count). */
    val sequences: List<Triple<String, String, Int>> = listOf(Triple("seq-1", "Seq 1", 0)),
    val selectedSequenceId: String = "seq-1",
    val selectedSequenceLoop: Boolean = true,
    val selectedSequenceGain: Float = 1f,
    val sequenceBars: Int = 1,
    /** Step selected in the SEQ editor for per-step detail, -1 = none. */
    val selectedStep: Int = -1,
    /** Per-step parameters of the selected step (defaults when off). */
    val stepVelocity: Float = 1f,
    val stepOffset: Float = 0f,
    val stepDuration: Float = 0.25f,
    val stepRoll: Int = 1,
    val stepPitch: Int = 0,
    /** Drums & Sounds recording: pad taps quantize into the sequence. */
    val isRecording: Boolean = false,
    // ---- DRUM Scale Keyboard (2026-11-08) ----
    /** Scale flavour; root follows the project key. */
    val scaleName: String = "Major",
    /** MIDI octave of the keyboard's first note (2..6, C4 = 4). */
    val scaleOctave: Int = 4,
    // ---- SONG timeline (2026-11-08) ----
    val songClips: List<com.playrx.live.audio.SongClip> = emptyList(),
    val selectedClipId: String? = null,
    val canUndoSong: Boolean = false,
    val canRedoSong: Boolean = false,
    val exportingSong: Boolean = false,
    val songExportMessage: String? = null,
    val songLengthBars: Int = 16,
    /** Bars visible at once: 4 (wide cells), 8, or 16. */
    val songVisibleBars: Int = 8,
    /** Current bar inside the song loop (1..lengthBars). */
    val songBar: Int = 1,
    // ---- Projects + Live Set + recording (2026-11-08) ----
    val showProjects: Boolean = false,
    val showScenes: Boolean = false,
    val liveScenes: List<LiveScene> = emptyList(),
    val sceneName: String = "",
    val activeSceneId: String? = null,
    val queuedSceneId: String? = null,
    val queuedProjectName: String? = null,
    val openingProject: String? = null,
    val preparingProject: Boolean = false,
    val followLiveChords: Boolean = false,
    val midiClockEnabled: Boolean = false,
    val clockTempo: Float? = null,
    val clockHasPosition: Boolean = false,
    val chordSplit: Int = 128,
    val hasUnsavedWork: Boolean = false,
    val activeProjectName: String? = null,
    val projectHasChanges: Boolean = true,
    val projectListReady: Boolean = true,
    /** Saved projects, newest modification first. */
    val projects: List<com.playrx.live.audio.ProjectMeta> = emptyList(),
    /** OFF / SONG / DRUMS / MASTER. */
    val recordMode: String = "OFF",
    val masterRecording: Boolean = false,
    val masterCaptureFull: Boolean = false,
    val masterExportInProgress: Boolean = false,
    /** WAV files in filesDir/recordings, newest first. */
    val recordings: List<String> = emptyList(),
    val savedTake: String? = null,
    val projectMessage: String? = null,
)

/** Every user action the screen can trigger. No-ops by default for screenshots. */
data class PlayRxActions(
    val onPadClick: (Int) -> Unit = {},
    val onDismissStartupCue: () -> Unit = {},
    val onPadRename: (Int, String) -> Unit = { _, _ -> },
    val onPadSelect: (Int) -> Unit = {},
    val onPlayToggle: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onMidiSetupToggle: () -> Unit = {},
    val sync: SyncActions = SyncActions(),
    val onConnectMidi: () -> Unit = {},
    val onBpmChange: (Float) -> Unit = {},
    val onVolumeChange: (Float) -> Unit = {},
    val onDelayChange: (Boolean) -> Unit = {},
    val onDelayDivision: (Float) -> Unit = {},
    val onDelayMix: (Float) -> Unit = {},
    val onDelayFeedback: (Float) -> Unit = {},
    val onBeatRepeat: (String) -> Unit = {},
    val onBeatRepeatMix: (Float) -> Unit = {},
    val onMasterFilterCutoff: (Float) -> Unit = {},
    val onColumnSend: (Int, Float) -> Unit = { _, _ -> },
    val onColumnFilter: (Int, Float) -> Unit = { _, _ -> },
    val onMixerTab: (String) -> Unit = {},
    val onXy: (Float, Float) -> Unit = { _, _ -> },
    val onEditorTab: (EditorTab) -> Unit = {},
    val onEditorPreview: (Int?) -> Unit = {},
    val readWaveform: ((Int) -> List<Float>)? = null,
    val onFade: (Boolean, Float) -> Unit = { _, _ -> },
    val onSampleDetectKey: () -> Unit = {},
    val onEditToggle: () -> Unit = {},
    val onTabSelect: (String) -> Unit = {},
    val onPanelSelect: (String?) -> Unit = {},
    val onLoopBankSelect: (Int) -> Unit = {},
    val onDrumBankSelect: (Int) -> Unit = {},
    val onDrumKeysChange: (Boolean) -> Unit = {},
    val onPadVolume: (Int, Float) -> Unit = { _, _ -> },
    val onPadMuteToggle: (Int) -> Unit = {},
    val onPadSoloToggle: (Int) -> Unit = {},
    val onColumnVolume: (Int, Float) -> Unit = { _, _ -> },
    val onColumnMuteToggle: (Int) -> Unit = {},
    val onColumnSoloToggle: (Int) -> Unit = {},
    val onStepToggle: (Int, Int) -> Unit = { _, _ -> },
    val onProjectKeyChange: (Int) -> Unit = {},
    val onImportSample: () -> Unit = {},
    val onLibraryImport: () -> Unit = {},
    val onLibraryEdit: (LibraryEdit) -> Unit = {},
    val onBrowseFolder: (String) -> Unit = {},
    val onSampleClipboard: (SampleClipboard?) -> Unit = {},
    val onOpenSampleSetup: (String) -> Unit = {},
    val onSampleSetupChange: (PadSample) -> Unit = {},
    val onDismissSampleSetup: () -> Unit = {},
    val onAssignSampleSetup: (Float?, Int?) -> Unit = { _, _ -> },
    val onSamplePreview: (String) -> Unit = {},
    val onSamplePlayMode: (String) -> Unit = {},
    val onSampleTranspose: (Int) -> Unit = {},
    val onFitLoopToBars: (Boolean) -> Unit = {},
    val onSampleSnapToggle: () -> Unit = {},
    val onSampleFollowKeyToggle: () -> Unit = {},
    val onSampleCutToggle: () -> Unit = {},
    val onSampleReverseToggle: () -> Unit = {},
    val onSampleOriginalBpm: (Float) -> Unit = {},
    val onSampleOriginalKey: (Int?) -> Unit = {},
    val onSampleQuantize: (Float) -> Unit = {},
    val onSampleDetectTempo: () -> Unit = {},
    val onSampleGain: (Float) -> Unit = {},
    val onSamplePan: (Float) -> Unit = {},
    val onSampleFilter: (Float) -> Unit = {},
    val onSampleRepeat: (Int) -> Unit = {},
    val onSampleTrimStart: (Float) -> Unit = {},
    val onSampleTrimEnd: (Float) -> Unit = {},
    val onSampleUnload: () -> Unit = {},
    val onSampleReplace: () -> Unit = {},
    val onPadPress: (Int) -> Unit = {},
    val onPadRelease: (Int) -> Unit = {},
    val onSamplesSearch: (String) -> Unit = {},
    val onSamplesCategory: (String) -> Unit = {},
    val onProjectSettingsToggle: () -> Unit = {},
    val onDefaultQuantize: (Float) -> Unit = {},
    val onDefaultSnapToggle: () -> Unit = {},
    val onSequenceSelect: (String) -> Unit = {},
    val onSequenceNew: () -> Unit = {},
    val onSequenceDelete: (String) -> Unit = {},
    val onSequenceLoopToggle: () -> Unit = {},
    val onSequenceGain: (Float) -> Unit = {},
    val onSequenceResize: (Int) -> Unit = {},
    val onSequenceCopy: () -> Unit = {},
    val onStepSelect: (Int) -> Unit = {},
    val onStepCellVelocity: (Float) -> Unit = {},
    val onStepCellOffset: (Float) -> Unit = {},
    val onStepCellDuration: (Float) -> Unit = {},
    val onStepCellRoll: (Int) -> Unit = {},
    val onStepCellPitch: (Int) -> Unit = {},
    val onRecordingToggle: () -> Unit = {},
    val onDrumPadClick: (Int) -> Unit = {},
    val onScaleSelect: (String) -> Unit = {},
    val onScaleOctave: (Int) -> Unit = {},
    val onScaleNote: (Int) -> Unit = {},
    val onExportSong: (Boolean) -> Unit = {},
    val onSongUndo: () -> Unit = {},
    val onSongRedo: () -> Unit = {},
    val onSongClipPlace: (Int, Int) -> Unit = { _, _ -> },
    val onSongClipSelect: (String?) -> Unit = {},
    val onSongClipMove: (Int) -> Unit = {},
    val onSongClipLength: (Int) -> Unit = {},
    val onSongClipDuplicate: () -> Unit = {},
    val onSongClipSplit: () -> Unit = {},
    val onSongClipDelete: () -> Unit = {},
    val onSongZoom: (Int) -> Unit = {},
    val onProjectsToggle: () -> Unit = {},
    val onOpenDemo: () -> Unit = {},
    val onCancelProjectOpen: () -> Unit = {},
    val onSampleFollowChord: (Boolean) -> Unit = {},
    val onOpenStarter: () -> Unit = {},
    val onQueueProject: (String) -> Unit = {},
    val onCancelQueuedProject: () -> Unit = {},
    val onScenesToggle: () -> Unit = {},
    val onSceneName: (String) -> Unit = {},
    val onSaveScene: () -> Unit = {},
    val onLaunchScene: (String) -> Unit = {},
    val onCancelScene: () -> Unit = {},
    val onRemoveScene: (String) -> Unit = {},
    val onChordFollow: (Boolean) -> Unit = {},
    val onMidiClockEnabled: (Boolean) -> Unit = {},
    val onChordSplit: (Int) -> Unit = {},
    val onProjectSave: (String) -> Unit = {},
    val onNewBlankProject: (String) -> Unit = {},
    val onProjectLoad: (String) -> Unit = {},
    val onProjectDelete: (String) -> Unit = {},
    val onRecordMode: (String) -> Unit = {},
    val onRecordingShare: (String) -> Unit = {},
    val onRecordingPreview: (String) -> Unit = {},
    val onDismissSavedTake: () -> Unit = {},
)

package com.playrx.live

import android.content.Intent
import android.media.MediaPlayer
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.FileProvider
import com.playrx.live.audio.PlayMode
import com.playrx.live.audio.PlaybackEngine
import com.playrx.live.audio.PadSample
import com.playrx.live.audio.ProjectData
import com.playrx.live.audio.ProjectFile
import com.playrx.live.audio.ProjectStore
import com.playrx.live.audio.RecordMode
import com.playrx.live.audio.SampleBank
import com.playrx.live.audio.SampleInfo
import com.playrx.live.audio.SampleStore
import com.playrx.live.audio.WavWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.playrx.live.midi.MidiEngine
import com.playrx.live.ui.PlayRxActions
import com.playrx.live.ui.PlayRxScreen
import com.playrx.live.ui.PlayRxState

/** Wires the performance console to the audio engine, sample library, projects and MIDI. */
class MainActivity : ComponentActivity() {

    private val importPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val targetPad = importTargetPad
        if (uri == null) return@registerForActivityResult
        sampleImportInProgress = true
        sampleImportError = null
        sampleImportMessage = null
        Thread({
            val info = runCatching {
                SampleStore.importUri(
                    applicationContext, uri, SampleStore.categoryForColumn(SampleBank.columnOf(targetPad)),
                )
            }.getOrNull()
            mainHandler.post {
                if (isDestroyed) return@post
                sampleImportInProgress = false
                if (info == null) {
                    sampleImportError = "Could not import audio. Choose a WAV, OGG, MP3 or AAC file."
                } else {
                    sampleList = SampleStore.loadManifest(this)
                    openSampleSetup(info.id, targetPad)
                }
            }
        }, "playrx-import").start()
    }

    private lateinit var midiEngine: MidiEngine
    private lateinit var engine: PlaybackEngine
    private val mainHandler = Handler(Looper.getMainLooper())

    private var chordText by mutableStateOf("No chord")
    private var midiStatus by mutableStateOf("MIDI disconnected")
    private var isPlaying by mutableStateOf(false)
    private var showStartupCue by mutableStateOf(false)
    private var bpm by mutableStateOf(120f)
    private var masterVolume by mutableStateOf(0.8f)
    private var delayOn by mutableStateOf(false)
    private var currentStep by mutableStateOf(-1)
    private var activeLoops by mutableStateOf(setOf<Int>())
    private var armedLoops by mutableStateOf(setOf<Int>())
    private var heldGatePads by mutableStateOf(setOf<Int>())
    private var selectedPad by mutableStateOf(0)
    private var editPattern by mutableStateOf(false)
    private var patternVersion by mutableStateOf(0)
    private var mixerVersion by mutableStateOf(0)
    private var selectedTab by mutableStateOf("LOOP")
    private var selectedPanel by mutableStateOf<String?>(null)
    private var loopBank by mutableStateOf(0)
    private var drumBank by mutableStateOf(0)
    private var drumKeys by mutableStateOf(false)
    private var projectKeyMidi by mutableStateOf(0)
    private var sampleList by mutableStateOf(listOf<SampleInfo>())
    private var sampleImportError by mutableStateOf<String?>(null)
    private var sampleImportMessage by mutableStateOf<String?>(null)
    private var sampleImportInProgress by mutableStateOf(false)
    private var sampleAssignInProgress by mutableStateOf(false)
    private var sampleSetup by mutableStateOf<PadSample?>(null)
    private var sampleVersion by mutableStateOf(0)
    private var transportBar by mutableStateOf(1)
    private var transportBeat by mutableStateOf(1)
    private var barProgress by mutableStateOf(0f)
    private var showProjectSettings by mutableStateOf(false)
    private var defaultQuantizeBeats by mutableStateOf(4f)
    private var defaultSnapToTempo by mutableStateOf(true)
    private var sampleTempoDetectResult by mutableStateOf<String?>(null)
    private var selectedStep by mutableStateOf(-1)
    private var isRecording by mutableStateOf(false)
    private var scaleName by mutableStateOf("Major")
    private var scaleOctave by mutableStateOf(4)
    private var selectedClipId by mutableStateOf<String?>(null)
    private var songVisibleBars by mutableStateOf(8)
    private var songVersion by mutableStateOf(0)
    private var showProjects by mutableStateOf(false)
    private var newProjectName by mutableStateOf("")
    private var activeProjectName by mutableStateOf<String?>(null)
    private var savedProjectRevision by mutableStateOf<ProjectRevision?>(null)
    private var projects by mutableStateOf(listOf<Pair<String, Long>>())
    private var recordings by mutableStateOf(listOf<String>())
    private var savedTake by mutableStateOf<String?>(null)
    private var audioPreviewId by mutableStateOf<String?>(null)
    private var audioPreview: MediaPlayer? = null
    private var projectMessage by mutableStateOf<String?>(null)
    private var recordMode by mutableStateOf("OFF")
    private var masterExportInProgress by mutableStateOf(false)
    private var masterCaptureFull by mutableStateOf(false)
    private var delayDivisionBeats by mutableStateOf(0.75f)
    private var delayMix by mutableStateOf(0.25f)
    private var delayFeedback by mutableStateOf(0.35f)
    private var beatRepeat by mutableStateOf("Off")
    private var beatRepeatMix by mutableStateOf(0.7f)
    private var masterFilterCutoffHz by mutableStateOf(0f)
    private var columnSends by mutableStateOf(List(8) { 0.5f })
    private var columnFilters by mutableStateOf(List(8) { 0f })
    private var mixerTab by mutableStateOf("Volumes")
    private var samplesSearch by mutableStateOf("")
    private var samplesCategory by mutableStateOf("All")
    private var importTargetPad = 0

    private data class ProjectRevision(
        val bpm: Float,
        val key: Int,
        val volume: Float,
        val quantize: Float,
        val sync: Boolean,
        val patterns: Int,
        val samples: Int,
        val song: Int,
    )

    private fun projectRevision() = ProjectRevision(
        bpm, projectKeyMidi, masterVolume, defaultQuantizeBeats, defaultSnapToTempo,
        patternVersion, sampleVersion, songVersion,
    )

    private fun dismissStartupCue() {
        if (!showStartupCue) return
        showStartupCue = false
        getPreferences(MODE_PRIVATE).edit().putBoolean("dismissed_first_pad_hint", true).apply()
    }

    private fun launchSampleImport() {
        if (sampleImportInProgress) return
        importTargetPad = selectedPad
        importPicker.launch("audio/*")
    }

    private fun openSampleSetup(id: String, pad: Int) {
        if (sampleList.none { it.id == id }) return
        sampleImportError = null
        sampleImportMessage = null
        val mode = if (SampleBank.isLoopPad(pad)) PlayMode.LOOP else PlayMode.ONE_SHOT
        sampleSetup = PadSample(
            pad = pad, sampleId = id, playMode = mode, snapToTempo = defaultSnapToTempo, followProjectKey = false,
            quantizeBeats = if (mode == PlayMode.LOOP) defaultQuantizeBeats else 0f,
        )
    }

    private fun dismissSampleSetup() {
        val setup = sampleSetup ?: return
        if (sampleAssignInProgress) return
        if (audioPreviewId == setup.sampleId) stopAudioPreview()
        sampleSetup = null
        sampleImportError = null
    }

    private fun assignSampleSetup(sourceBpm: Float?, sourceKey: Int?) {
        val assignment = sampleSetup ?: return
        val info = sampleList.firstOrNull { it.id == assignment.sampleId } ?: return
        if (sampleAssignInProgress) return
        val updated = info.copy(
            originalBpm = sourceBpm,
            originalKeyMidi = sourceKey,
            originalKeyMode = info.originalKeyMode.takeIf { info.originalKeyMidi == sourceKey },
        )
        stopAudioPreview()
        sampleAssignInProgress = true
        sampleImportError = null
        Thread({
            val success = runCatching {
                val decoded = SampleStore.decodeStored(this, info) ?: return@runCatching false
                if (updated != info) {
                    if (!SampleStore.updateSampleInfo(this, updated)) return@runCatching false
                    engine.updateImportedSampleInfo(info.id, updated)
                }
                val targetInfo = updated.copy(
                    category = SampleStore.categoryForColumn(SampleBank.columnOf(assignment.pad)),
                )
                engine.assignImportedSample(assignment.pad, decoded.frames, assignment, targetInfo)
                true
            }.getOrDefault(false)
            mainHandler.post {
                if (isDestroyed) return@post
                sampleAssignInProgress = false
                sampleList = SampleStore.loadManifest(this)
                if (success) {
                    selectedPad = assignment.pad
                    loopBank = assignment.pad / 16
                    drumBank = assignment.pad / 16
                    selectedStep = -1
                    sampleTempoDetectResult = null
                    sampleVersion++
                    dismissSampleSetup()
                    sampleImportMessage = "Assigned ${info.name} to ${SampleBank.PAD_NAMES[assignment.pad]}"
                } else {
                    sampleImportError = "Could not assign ${info.name}. Try again."
                }
            }
        }, "playrx-assign").start()
    }

    private fun stopAudioPreview() {
        audioPreview?.release()
        audioPreview = null
        audioPreviewId = null
    }

    private fun toggleAudioPreview(id: String, file: File) {
        val wasPlaying = audioPreviewId == id
        stopAudioPreview()
        if (wasPlaying) return

        val player = MediaPlayer()
        audioPreview = player
        audioPreviewId = id
        fun onFailure() {
            if (audioPreview !== player) return
            stopAudioPreview()
            Toast.makeText(this, "Could not play ${file.name}", Toast.LENGTH_SHORT).show()
        }
        try {
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { if (audioPreview === it) it.start() }
            player.setOnCompletionListener { if (audioPreview === it) stopAudioPreview() }
            player.setOnErrorListener { _, _, _ ->
                onFailure()
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            onFailure()
        }
    }

    private fun refreshProjectLists() {
        projects = ProjectStore.list(this).map { it.name to it.lastModified }
        recordings = ProjectStore.recordingsDir(this).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".wav") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.name } ?: emptyList()
    }

    private fun buildProjectData(name: String): ProjectData {
        val assignments = engine.importedPadAssignments().entries.joinToString(
            separator = ",", prefix = "[", postfix = "]",
        ) { (pad, pair) -> ProjectFile.padAssignmentToJson(pad, pair.first, pair.second) }
        return ProjectData(
            name = name,
            bpm = bpm,
            projectKeyMidi = projectKeyMidi,
            masterVolume = masterVolume,
            defaultQuantizeBeats = defaultQuantizeBeats,
            defaultSnapToTempo = defaultSnapToTempo,
            sequencesJson = engine.sequenceStore.toJson(),
            songJson = engine.songTimeline.toJson(),
            assignmentsJson = assignments,
        )
    }

    private fun loadProject(name: String) {
        val data = runCatching {
            val json = ProjectStore.load(this, name) ?: return@runCatching null
            val project = ProjectFile.fromJson(json) ?: return@runCatching null
            val samples = sampleList.associateBy { it.id }
            val loaded = engine.loadProject(project) resolve@{ sampleId ->
                val info = samples[sampleId] ?: return@resolve null
                SampleStore.decodeStored(this, info)?.let { it.frames to info }
            }
            project.takeIf { loaded }
        }.getOrNull()
        if (data == null) {
            projectMessage = "Could not open $name"
            return
        }

        resetTransportUi()
        bpm = data.bpm
        projectKeyMidi = engine.projectKeyMidi ?: 0
        masterVolume = data.masterVolume
        defaultQuantizeBeats = data.defaultQuantizeBeats
        defaultSnapToTempo = data.defaultSnapToTempo
        selectedStep = -1
        selectedClipId = null
        sampleTempoDetectResult = null
        sampleVersion++
        songVersion++
        patternVersion++
        activeProjectName = name
        savedProjectRevision = projectRevision()
        newProjectName = ""
        projectMessage = "Loaded $name"
        showProjects = false
    }

    private fun resetTransportUi() {
        isPlaying = false
        activeLoops = emptySet()
        armedLoops = emptySet()
        heldGatePads = emptySet()
        transportBar = 1
        transportBeat = 1
        barProgress = 0f
        currentStep = -1
    }

    private fun applyRecordMode(mode: RecordMode) {
        val capturingSong = engine.recordMode == RecordMode.SONG
        engine.setRecordMode(mode)
        if (capturingSong) songVersion++
        masterCaptureFull = engine.masterCaptureFull
        isRecording = engine.isRecording
        recordMode = mode.name
    }

    private fun changeRecordMode(mode: RecordMode) {
        if (masterExportInProgress || mode == engine.recordMode) return
        if (engine.recordMode != RecordMode.MASTER) {
            applyRecordMode(mode)
            return
        }

        val recording = engine.finishMasterRecording()
        if (recording == null) {
            applyRecordMode(mode)
            projectMessage = "Recording too short to save"
            return
        }

        // Keep the capture available until the background file write succeeds.
        masterExportInProgress = true
        val context = applicationContext
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        Thread({
            val file = try {
                WavWriter.saveMasterRecording(ProjectStore.recordingsDir(context), "master-$stamp", recording)
            } catch (_: Exception) {
                null
            }
            mainHandler.post {
                masterExportInProgress = false
                if (!isDestroyed) {
                    if (file != null) {
                        applyRecordMode(mode)
                        savedTake = file.name
                        projectMessage = "Saved ${file.name}"
                        refreshProjectLists()
                    } else {
                        val message = "Could not save the recording. Switch recording modes again to retry."
                        projectMessage = message
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, "playrx-wav-export").start()
    }

    private fun currentState(): PlayRxState {
        // Read the version counters so pad/column/step edits recompose.
        @Suppress("UNUSED_VARIABLE")
        val pattern = patternVersion
        @Suppress("UNUSED_VARIABLE")
        val mixer = mixerVersion
        @Suppress("UNUSED_VARIABLE")
        val sampleV = sampleVersion
        @Suppress("UNUSED_VARIABLE")
        val songV = songVersion
        val selectedSeq = engine.selectedSequence()
        val stepCell = if (selectedStep in 0..15) engine.getStepCell(selectedPad, selectedStep)
            else com.playrx.live.audio.StepCell()
        return PlayRxState(
            chordText = chordText,
            midiStatus = midiStatus,
            isPlaying = isPlaying,
            showStartupCue = showStartupCue,
            bpm = bpm,
            masterVolume = masterVolume,
            delayOn = delayOn,
            delayDivisionBeats = delayDivisionBeats,
            delayMix = delayMix,
            delayFeedback = delayFeedback,
            beatRepeat = beatRepeat,
            beatRepeatMix = beatRepeatMix,
            masterFilterCutoffHz = masterFilterCutoffHz,
            columnSends = columnSends,
            columnFilters = columnFilters,
            mixerTab = mixerTab,
            currentStep = currentStep,
            transportBar = transportBar,
            transportBeat = transportBeat,
            barProgress = barProgress,
            showProjectSettings = showProjectSettings,
            defaultQuantizeBeats = defaultQuantizeBeats,
            defaultSnapToTempo = defaultSnapToTempo,
            sampleTempoDetectResult = sampleTempoDetectResult,
            sequences = engine.sequences().map { Triple(it.id, it.name, it.stepCount()) },
            selectedSequenceId = selectedSeq?.id ?: "seq-1",
            selectedSequenceLoop = selectedSeq?.loop ?: true,
            selectedSequenceGain = selectedSeq?.gain ?: 1f,
            selectedStep = selectedStep,
            stepVelocity = stepCell.velocity,
            stepOffset = stepCell.offsetBeats,
            stepDuration = stepCell.durationBeats,
            stepRoll = stepCell.roll,
            stepPitch = stepCell.pitchSemitones,
            isRecording = isRecording,
            scaleName = scaleName,
            scaleOctave = scaleOctave,
            songClips = engine.songTimeline.list(),
            selectedClipId = selectedClipId,
            songLengthBars = engine.songTimeline.lengthBars,
            songVisibleBars = songVisibleBars,
            songBar = ((transportBar - 1) % engine.songTimeline.lengthBars.coerceAtLeast(1)) + 1,
            showProjects = showProjects,
            projects = projects,
            activeProjectName = activeProjectName,
            projectHasChanges = savedProjectRevision != projectRevision(),
            newProjectName = newProjectName,
            recordMode = recordMode,
            masterRecording = engine.masterRecording,
            masterCaptureFull = masterCaptureFull,
            masterExportInProgress = masterExportInProgress,
            recordings = recordings,
            savedTake = savedTake,
            projectMessage = projectMessage,
            activeLoops = activeLoops,
            armedLoops = armedLoops,
            heldGatePads = heldGatePads,
            padSampleNames = engine.importedPadIds().mapNotNull { pad ->
                engine.importedSampleName(pad)?.let { pad to it }
            }.toMap(),
            selectedPad = selectedPad,
            editPattern = editPattern,
            selectedTab = selectedTab,
            selectedPanel = selectedPanel,
            loopBank = loopBank,
            drumBank = drumBank,
            drumKeys = drumKeys,
            projectKeyMidi = projectKeyMidi,
            samples = sampleList,
            sampleSetup = sampleSetup,
            sampleImportInProgress = sampleImportInProgress,
            sampleAssignInProgress = sampleAssignInProgress,
            sampleImportMessage = sampleImportMessage,
            audioPreviewId = audioPreviewId,
            selectedPadSampleName = engine.importedSampleName(selectedPad),
            samplePlayMode = (engine.importedAssignment(selectedPad)?.playMode?.name ?: "LOOP"),
            sampleTranspose = engine.importedAssignment(selectedPad)?.transposeSemitones ?: 0,
            sampleSnapToTempo = engine.importedAssignment(selectedPad)?.snapToTempo ?: true,
            sampleFollowsProjectKey = engine.importedAssignment(selectedPad)?.followProjectKey ?: true,
            sampleCutToGrid = engine.importedAssignment(selectedPad)?.cutToGrid ?: false,
            sampleReverse = engine.importedAssignment(selectedPad)?.reverse ?: false,
            sampleOriginalBpm = engine.importedSampleInfo(selectedPad)?.originalBpm,
            sampleOriginalKey = engine.importedSampleInfo(selectedPad)?.originalKeyMidi?.mod(12),
            sampleQuantizeBeats = engine.importedAssignment(selectedPad)?.quantizeBeats ?: 4f,
            sampleImportError = sampleImportError,
            sampleGain = engine.importedAssignment(selectedPad)?.gain ?: 1f,
            samplePan = engine.importedAssignment(selectedPad)?.pan ?: 0f,
            sampleFilterHz = engine.importedAssignment(selectedPad)?.filterCutoffHz ?: 20000f,
            sampleRepeat = engine.importedAssignment(selectedPad)?.repeatCount ?: 1,
            sampleTrimStart = run {
                val a = engine.importedAssignment(selectedPad)
                val info = engine.importedSampleInfo(selectedPad)
                if (a == null || info == null || a.startFrame < 0 || info.frames <= 0) 0f
                else (a.startFrame.toFloat() / info.frames).coerceIn(0f, 1f)
            },
            sampleTrimEnd = run {
                val a = engine.importedAssignment(selectedPad)
                val info = engine.importedSampleInfo(selectedPad)
                if (a == null || info == null || a.endFrame < 0 || info.frames <= 0) 1f
                else (a.endFrame.toFloat() / info.frames).coerceIn(0f, 1f)
            },
            samplePeaks = engine.samplePeaks(selectedPad).toList(),
            gatePads = engine.importedPadIds().filter {
                engine.importedAssignment(it)?.playMode == PlayMode.GATE
            }.toSet(),
            samplesSearch = samplesSearch,
            samplesCategory = samplesCategory,
            padPlayModes = engine.importedPadAssignments().mapValues { it.value.second.playMode },
            padVolumes = List(SampleBank.PAD_COUNT) { engine.getPadVolume(it) },
            padMuted = List(SampleBank.PAD_COUNT) { engine.isPadMuted(it) },
            padSolo = List(SampleBank.PAD_COUNT) { engine.isPadSolo(it) },
            columnVolumes = List(SampleBank.COLUMNS) { engine.getColumnVolume(it) },
            columnMuted = List(SampleBank.COLUMNS) { engine.isColumnMuted(it) },
            columnSolo = List(SampleBank.COLUMNS) { engine.isColumnSolo(it) },
            steps = List(SampleBank.PAD_COUNT) { pad ->
                List(16) { step -> engine.getStep(pad, step) }
            },
        )
    }

    private fun togglePlayback() {
        val next = !isPlaying
        engine.setPlaying(next)
        isPlaying = next
    }

    private fun detectSampleTempo() {
        val detected = engine.detectImportedTempo(selectedPad)
        if (detected != null) {
            val info = engine.importedSampleInfo(selectedPad)
            if (info != null) {
                sampleList = sampleList.map { if (it.id == info.id) info else it }
                SampleStore.updateSampleInfo(this, info)
            }
            sampleTempoDetectResult = "Detected ${detected.toInt()} BPM"
        } else {
            sampleTempoDetectResult = "No clear tempo found — set it manually."
        }
        sampleVersion++
    }

    private fun saveProject() {
        val current = activeProjectName
        val name = if (current != null && newProjectName.isBlank()) {
            current.takeIf { ProjectStore.saveCurrent(this, it, ::buildProjectData) }
        } else {
            ProjectStore.save(this, newProjectName, ::buildProjectData)
        }
        projectMessage = if (name != null) "Saved $name" else "Could not save project"
        if (name != null) {
            activeProjectName = name
            savedProjectRevision = projectRevision()
            newProjectName = ""
            refreshProjectLists()
        }
    }

    private fun actions(): PlayRxActions = PlayRxActions(
        onDismissStartupCue = ::dismissStartupCue,
        onPadClick = { pad ->
            if (editPattern) {
                selectedPad = pad
            } else {
                dismissStartupCue()
                engine.triggerPad(pad)
                if (engine.isRecording) patternVersion++
                if (engine.recordMode == RecordMode.SONG) songVersion++
                selectedPad = pad
                activeLoops = engine.activeLoopPads()
                armedLoops = engine.armedLoopPads()
                isPlaying = engine.isPlaying
            }
        },
        onPlayToggle = ::togglePlayback,
        onStop = {
            stopAudioPreview()
            engine.stopAll()
            if (engine.recordMode == RecordMode.SONG) songVersion++
            resetTransportUi()
        },
        onConnectMidi = {
            val devices = midiEngine.listDevices()
            if (devices.isNotEmpty()) {
                midiEngine.open(devices.first())
            } else {
                midiStatus = "No USB MIDI device found — connect the keyboard via USB OTG"
            }
        },
        onBpmChange = {
            bpm = it
            engine.setTempo(it)
        },
        onVolumeChange = {
            masterVolume = it
            engine.masterVolume = it
        },
        onDelayChange = {
            delayOn = it
            engine.setDelayEnabled(it)
        },
        onDelayDivision = {
            delayDivisionBeats = it
            engine.setDelayDivision(it)
        },
        onDelayMix = {
            delayMix = it
            engine.setDelayMix(it)
        },
        onDelayFeedback = {
            delayFeedback = it
            engine.setDelayFeedback(it)
        },
        onBeatRepeat = {
            beatRepeat = it
            engine.setBeatRepeat(com.playrx.live.audio.BeatRepeat.fromLabel(it))
        },
        onBeatRepeatMix = {
            beatRepeatMix = it
            engine.setBeatRepeatMix(it)
        },
        onMasterFilterCutoff = {
            masterFilterCutoffHz = it
            engine.setMasterFilterCutoff(it)
        },
        onColumnSend = { col, value ->
            columnSends = columnSends.mapIndexed { i, v -> if (i == col) value else v }
            engine.setColumnSend(col, value)
        },
        onColumnFilter = { col, hz ->
            columnFilters = columnFilters.mapIndexed { i, v -> if (i == col) hz else v }
            engine.setColumnFilter(col, hz)
        },
        onMixerTab = { mixerTab = it },
        onXy = { x, y ->
            engine.setXy(x, y)
            masterFilterCutoffHz = engine.fxState.masterFilterCutoffHz
            delayMix = engine.fxState.delayMix
        },
        onEditToggle = { editPattern = !editPattern },
        onTabSelect = selectTab@{ tab ->
            if (sampleAssignInProgress) return@selectTab
            dismissSampleSetup()
            showProjects = false
            showProjectSettings = false
            if (selectedTab != tab) {
                selectedTab = tab
                selectedPanel = null
                editPattern = false
                engine.setSongEnabled(tab == "SONG")
            }
        },
        onPanelSelect = { panel ->
            selectedPanel = panel
            editPattern = panel == "EDIT"
        },
        onLoopBankSelect = { loopBank = it },
        onDrumBankSelect = { drumBank = it },
        onDrumKeysChange = { drumKeys = it },
        onProjectKeyChange = { key ->
            projectKeyMidi = key
            engine.setProjectKey(key)
        },
        onImportSample = ::launchSampleImport,
        onOpenSampleSetup = { id -> openSampleSetup(id, selectedPad) },
        onSampleSetupChange = { sampleSetup = it },
        onDismissSampleSetup = ::dismissSampleSetup,
        onAssignSampleSetup = ::assignSampleSetup,
        onSamplePreview = { id ->
            sampleList.firstOrNull { it.id == id }?.let {
                toggleAudioPreview(id, SampleStore.sampleFile(this, it))
            }
        },
        onSamplePlayMode = { mode ->
            val cur = engine.importedAssignment(selectedPad)
            val parsed = if (cur == null) null else runCatching { PlayMode.valueOf(mode) }.getOrNull()
            if (cur != null && parsed != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(playMode = parsed))
                sampleVersion++
            }
        },
        onSampleTranspose = { semitones ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(transposeSemitones = semitones))
                sampleVersion++
            }
        },
        onSampleSnapToggle = {
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(snapToTempo = !cur.snapToTempo))
                sampleVersion++
            }
        },
        onSampleFollowKeyToggle = {
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(followProjectKey = !cur.followProjectKey))
                sampleVersion++
            }
        },
        onSampleCutToggle = {
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(cutToGrid = !cur.cutToGrid))
                sampleVersion++
            }
        },
        onSampleReverseToggle = {
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(reverse = !cur.reverse))
                sampleVersion++
            }
        },
        onSampleOriginalBpm = { bpmValue ->
            val info = engine.importedSampleInfo(selectedPad)
            if (info != null) {
                val updated = info.copy(originalBpm = bpmValue.coerceIn(30f, 260f))
                engine.updateImportedSampleInfo(info.id, updated)
                sampleList = sampleList.map { if (it.id == info.id) updated else it }
                SampleStore.updateSampleInfo(this, updated)
                sampleVersion++
            }
        },
        onSampleOriginalKey = { key ->
            val info = engine.importedSampleInfo(selectedPad)
            if (info != null) {
                val updated = info.copy(originalKeyMidi = key, originalKeyMode = null)
                engine.updateImportedSampleInfo(info.id, updated)
                sampleList = sampleList.map { if (it.id == info.id) updated else it }
                SampleStore.updateSampleInfo(this, updated)
                sampleVersion++
            }
        },
        onSampleQuantize = { q ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(quantizeBeats = q))
                sampleVersion++
            }
        },
        onSampleDetectTempo = ::detectSampleTempo,
        onSampleGain = { gain ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(gain = gain.coerceIn(0f, 2f)))
                sampleVersion++
            }
        },
        onSamplePan = { pan ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(pan = pan.coerceIn(-1f, 1f)))
                sampleVersion++
            }
        },
        onSampleFilter = { hz ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(filterCutoffHz = hz.coerceIn(200f, 20000f)))
                sampleVersion++
            }
        },
        onSampleRepeat = { count ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(repeatCount = count.coerceIn(1, 8)))
                sampleVersion++
            }
        },
        onSampleTrimStart = { fraction ->
            val cur = engine.importedAssignment(selectedPad)
            val info = engine.importedSampleInfo(selectedPad)
            if (cur != null && info != null && info.frames > 0) {
                val start = (fraction * info.frames).toInt().coerceIn(0, info.frames - 1)
                engine.updateImportedAssignment(selectedPad, cur.copy(startFrame = start))
                sampleVersion++
            }
        },
        onSampleTrimEnd = { fraction ->
            val cur = engine.importedAssignment(selectedPad)
            val info = engine.importedSampleInfo(selectedPad)
            if (cur != null && info != null && info.frames > 0) {
                val end = (fraction * info.frames).toInt().coerceIn(1, info.frames)
                engine.updateImportedAssignment(selectedPad, cur.copy(endFrame = end))
                sampleVersion++
            }
        },
        onSampleUnload = {
            engine.clearImportedSample(selectedPad)
            activeLoops = engine.activeLoopPads()
            armedLoops = engine.armedLoopPads()
            sampleTempoDetectResult = null
            sampleVersion++
        },
        onSampleReplace = ::launchSampleImport,
        onPadPress = { pad ->
            dismissStartupCue()
            selectedPad = pad
            engine.pressGatePad(pad)
            heldGatePads = engine.activeGatePads()
        },
        onPadRelease = { pad ->
            engine.releaseGatePad(pad)
            heldGatePads = engine.activeGatePads()
        },
        onSamplesSearch = { samplesSearch = it },
        onSamplesCategory = { samplesCategory = it },
        onProjectSettingsToggle = openSettings@{
            if (sampleAssignInProgress) return@openSettings
            dismissSampleSetup()
            showProjects = false
            showProjectSettings = !showProjectSettings
        },
        onDeleteSample = { id ->
            val info = sampleList.firstOrNull { it.id == id }
            if (info != null && SampleStore.deleteSample(this, info)) {
                if (audioPreviewId == id) stopAudioPreview()
                if (engine.importedPadAssignments().values.any { it.first == id }) sampleVersion++
                engine.clearImportedSamplesById(id)
                sampleList = SampleStore.loadManifest(this)
                activeLoops = engine.activeLoopPads()
                armedLoops = engine.armedLoopPads()
                if (engine.importedSampleName(selectedPad) == null) sampleTempoDetectResult = null
            } else {
                sampleImportError = "Could not delete that sample."
            }
        },
        onDefaultQuantize = { q -> defaultQuantizeBeats = q },
        onDefaultSnapToggle = { defaultSnapToTempo = !defaultSnapToTempo },
        onPadSelect = { pad ->
            selectedPad = pad
            selectedStep = -1
        },
        onSequenceSelect = { id ->
            engine.selectSequence(id)
            selectedStep = -1
            patternVersion++
        },
        onSequenceNew = {
            engine.createSequence()
            selectedStep = -1
            patternVersion++
        },
        onSequenceDelete = { id ->
            engine.deleteSequence(id)
            selectedStep = -1
            patternVersion++
        },
        onSequenceLoopToggle = {
            val cur = engine.selectedSequence()
            if (cur != null) {
                engine.setSequenceLoop(!cur.loop)
                patternVersion++
            }
        },
        onSequenceGain = { gain ->
            engine.setSequenceGain(gain)
            patternVersion++
        },
        onStepSelect = { step ->
            selectedStep = step
        },
        onStepCellVelocity = { v ->
            if (selectedStep in 0..15) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(velocity = v))
                patternVersion++
            }
        },
        onStepCellOffset = { v ->
            if (selectedStep in 0..15) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(offsetBeats = v))
                patternVersion++
            }
        },
        onStepCellDuration = { v ->
            if (selectedStep in 0..15) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(durationBeats = v))
                patternVersion++
            }
        },
        onStepCellRoll = { roll ->
            if (selectedStep in 0..15) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(roll = roll))
                patternVersion++
            }
        },
        onStepCellPitch = { pitch ->
            if (selectedStep in 0..15) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(pitchSemitones = pitch))
                patternVersion++
            }
        },
        onRecordingToggle = {
            // The ● Rec button in SEQ mirrors DRUMS mode in the Rec dropdown.
            val next = if (engine.recordMode == RecordMode.DRUMS) RecordMode.OFF else RecordMode.DRUMS
            changeRecordMode(next)
        },
        onProjectsToggle = openProjects@{
            if (sampleAssignInProgress) return@openProjects
            dismissSampleSetup()
            showProjectSettings = false
            showProjects = !showProjects
            if (showProjects) refreshProjectLists()
        },
        onNewProjectName = { newProjectName = it },
        onProjectSave = ::saveProject,
        onProjectLoad = ::loadProject,
        onProjectDelete = { name ->
            if (ProjectStore.delete(this, name)) {
                projectMessage = "Deleted $name"
                if (activeProjectName == name) {
                    activeProjectName = null
                    savedProjectRevision = null
                }
                refreshProjectLists()
            } else {
                projectMessage = "Could not delete $name"
            }
        },
        onRecordMode = { mode ->
            changeRecordMode(runCatching { RecordMode.valueOf(mode) }.getOrNull() ?: RecordMode.OFF)
        },
        onRecordingShare = { fileName ->
            val file = File(ProjectStore.recordingsDir(this), fileName)
            if (file.exists()) {
                val uri = FileProvider.getUriForFile(this, "com.playrx.live.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/wav"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "Share recording"))
            } else {
                projectMessage = "Recording not found: $fileName"
            }
        },
        onRecordingPreview = { fileName ->
            toggleAudioPreview(fileName, File(ProjectStore.recordingsDir(this), fileName))
        },
        onDismissSavedTake = {
            if (audioPreviewId == savedTake) stopAudioPreview()
            savedTake = null
        },
        onDrumPadClick = { pad ->
            dismissStartupCue()
            engine.triggerOneShot(pad)
            if (engine.isRecording) patternVersion++
            selectedPad = pad
            activeLoops = engine.activeLoopPads()
            armedLoops = engine.armedLoopPads()
            isPlaying = engine.isPlaying
        },
        onScaleSelect = { scale ->
            if (scale in com.playrx.live.audio.ScaleKeyboard.SCALES) scaleName = scale
        },
        onScaleOctave = { delta ->
            scaleOctave = (scaleOctave + delta).coerceIn(2, 6)
        },
        onScaleNote = { midi ->
            dismissStartupCue()
            engine.playNote(midi, pad = selectedPad)
            if (engine.isRecording) patternVersion++
        },
        onSongClipPlace = { track, bar ->
            val clip = engine.songTimeline.addClip(
                track, bar, 1, selectedPad, SampleBank.PAD_NAMES[selectedPad],
            )
            selectedClipId = clip?.id
            songVersion++
        },
        onSongClipSelect = { id ->
            selectedClipId = id
        },
        onSongClipMove = { delta ->
            val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
            if (clip != null) {
                engine.songTimeline.moveClip(clip.id, clip.track, clip.startBar + delta)
                songVersion++
            }
        },
        onSongClipLength = { delta ->
            val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
            if (clip != null) {
                engine.songTimeline.resizeClip(clip.id, clip.lengthBars + delta)
                songVersion++
            }
        },
        onSongClipDuplicate = {
            val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
            if (clip != null) {
                // First free slot of the same length at/after the clip end.
                var bar = clip.endBar + 1
                var dup: com.playrx.live.audio.SongClip? = null
                while (bar + clip.lengthBars - 1 <= engine.songTimeline.lengthBars && dup == null) {
                    dup = engine.songTimeline.duplicateClip(clip.id, bar)
                    bar++
                }
                selectedClipId = dup?.id ?: selectedClipId
                songVersion++
            }
        },
        onSongClipSplit = {
            val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
            if (clip != null && clip.lengthBars >= 2) {
                engine.songTimeline.splitClip(clip.id, clip.startBar + clip.lengthBars / 2)
                songVersion++
            }
        },
        onSongClipDelete = {
            if (selectedClipId != null) {
                engine.songTimeline.removeClip(selectedClipId!!)
                selectedClipId = null
                songVersion++
            }
        },
        onSongZoom = { bars ->
            songVisibleBars = bars
        },
        onPadVolume = { pad, volume ->
            engine.setPadVolume(pad, volume)
            mixerVersion++
        },
        onPadMuteToggle = { pad ->
            engine.setPadMuted(pad, !engine.isPadMuted(pad))
            mixerVersion++
        },
        onPadSoloToggle = { pad ->
            engine.setPadSolo(pad, !engine.isPadSolo(pad))
            mixerVersion++
        },
        onColumnVolume = { col, volume ->
            engine.setColumnVolume(col, volume)
            mixerVersion++
        },
        onColumnMuteToggle = { col ->
            engine.setColumnMuted(col, !engine.isColumnMuted(col))
            mixerVersion++
        },
        onColumnSoloToggle = { col ->
            engine.setColumnSolo(col, !engine.isColumnSolo(col))
            mixerVersion++
        },
        onStepToggle = { pad, step ->
            // SEQ covers every sound, not just drum pads: a sequence
            // row can hold a bass note or a synth stab as well as a kick.
            engine.setStep(pad, step, !engine.getStep(pad, step))
            patternVersion++
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        showStartupCue = !getPreferences(MODE_PRIVATE).getBoolean("dismissed_first_pad_hint", false)
        importTargetPad = savedInstanceState?.getInt("importTargetPad") ?: 0
        engine = PlaybackEngine()
        engine.setProjectKey(projectKeyMidi)
        sampleList = SampleStore.loadManifest(this)
        engine.setTempo(bpm)
        engine.masterVolume = masterVolume
        engine.onStepChanged = { step ->
            mainHandler.post { currentStep = step }
        }
        engine.onTransportPositionChanged = { bar, beat, progress ->
            mainHandler.post {
                transportBar = bar
                transportBeat = beat
                barProgress = progress
            }
        }
        engine.onLoopsChanged = { loops ->
            mainHandler.post {
                activeLoops = loops
                armedLoops = engine.armedLoopPads()
                heldGatePads = engine.activeGatePads()
                isPlaying = engine.isPlaying
            }
        }
        engine.onMasterCaptureLimitReached = {
            mainHandler.post { masterCaptureFull = engine.masterCaptureFull }
        }
        engine.start()

        midiEngine = MidiEngine(this)
        midiEngine.onChordChanged = { chord ->
            mainHandler.post {
                chordText = chord?.name ?: "No chord"
            }
        }
        midiEngine.onDeviceStatus = { status ->
            mainHandler.post { midiStatus = status }
        }
        midiEngine.onTransport = { transport ->
            if (transport == MidiEngine.Transport.PLAY) {
                mainHandler.post {
                    engine.setPlaying(true)
                    isPlaying = true
                }
            }
        }

        setContent {
            BackHandler(sampleSetup != null || showProjects || showProjectSettings || selectedPanel != null) {
                when {
                    sampleSetup != null -> dismissSampleSetup()
                    showProjects -> showProjects = false
                    showProjectSettings -> showProjectSettings = false
                    else -> {
                        selectedPanel = null
                        editPattern = false
                    }
                }
            }
            val isLandscape =
                LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            PlayRxScreen(state = currentState(), actions = actions(), isLandscape = isLandscape)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("importTargetPad", importTargetPad)
    }

    override fun onDestroy() {
        stopAudioPreview()
        midiEngine.close()
        engine.stop()
        super.onDestroy()
    }
}

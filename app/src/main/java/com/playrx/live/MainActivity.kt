package com.playrx.live

import android.content.Intent
import android.net.Uri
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
import com.playrx.live.audio.NightDriveDemo
import com.playrx.live.audio.ArrangerStarter
import com.playrx.live.audio.LiveScene
import com.playrx.live.audio.PlayMode
import com.playrx.live.audio.PlaybackEngine
import com.playrx.live.audio.PadSample
import com.playrx.live.audio.ProjectData
import com.playrx.live.audio.PadNames
import com.playrx.live.audio.ProjectFile
import com.playrx.live.audio.ProjectStore
import com.playrx.live.audio.RecordMode
import com.playrx.live.audio.SampleBank
import com.playrx.live.audio.LibraryEdit
import com.playrx.live.audio.SampleClipboard
import com.playrx.live.audio.SampleLibrary
import com.playrx.live.audio.SampleInfo
import com.playrx.live.audio.SampleStore
import com.playrx.live.audio.SongBounce
import com.playrx.live.audio.SongTimeline
import com.playrx.live.audio.WavWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import com.playrx.live.midi.MidiEngine
import com.playrx.live.midi.MidiClockPulse
import com.playrx.live.ui.EditorTab
import com.playrx.live.ui.SyncActions
import com.playrx.live.audio.SampleEngine
import com.playrx.live.ui.PlayRxActions
import com.playrx.live.ui.PlayRxScreen
import com.playrx.live.ui.PlayRxState

/** Wires the performance console to the audio engine, sample library, projects and MIDI. */
class MainActivity : ComponentActivity() {

    private val importPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importSamples(listOf(uri), assign = true)
    }
    private val libraryPicker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) importSamples(uris.distinct(), assign = false)
    }

    private fun importSamples(uris: List<Uri>, assign: Boolean) {
        val targetPad = importTargetPad
        val folder = importFolder
        val category = SampleStore.categoryForColumn(SampleBank.columnOf(targetPad))
        sampleImportInProgress = true
        sampleImportError = null
        sampleImportMessage = null
        libraryWorker.execute {
            val result = runCatching {
                SampleStore.importUris(applicationContext, uris, category, folder) { index ->
                    mainHandler.post { sampleImportMessage = "Importing $index of ${uris.size}…" }
                }
            }.getOrNull()
            mainHandler.post {
                if (isDestroyed) return@post
                sampleImportInProgress = false
                sampleImportMessage = null
                if (result == null) {
                    sampleImportError = "Import failed. Check the folder and available storage."
                    return@post
                }
                sampleLibrary = result.first
                val count = result.second.size
                when {
                    count == 0 -> sampleImportError = "Could not import audio. Check the files and available storage."
                    assign -> openSampleSetup(result.second.first().id, targetPad)
                    count < uris.size -> sampleImportError = "Imported $count of ${uris.size}. ${uris.size - count} failed."
                    else -> sampleImportMessage = "Imported $count · Tap a sample to assign"
                }
            }
        }
    }

    private fun browseFolder(id: String) {
        sampleFolder = id
        samplesSearch = ""
        samplesCategory = "All"
        if (!sampleImportInProgress) {
            sampleImportMessage = null
            sampleImportError = null
        }
    }

    private fun editLibrary(change: LibraryEdit) {
        if (sampleImportInProgress || sampleAssignInProgress) return
        if (change is LibraryEdit.Delete) clearProjectQueue()
        sampleImportInProgress = true
        sampleImportMessage = if (change is LibraryEdit.Paste && !change.clipboard.cut) "Copying…" else "Saving…"
        sampleImportError = null
        libraryWorker.execute {
            val result = runCatching { SampleStore.edit(applicationContext, change) }
            mainHandler.post {
                if (isDestroyed) return@post
                sampleImportInProgress = false
                sampleImportMessage = null
                val library = result.getOrElse {
                    sampleImportError = if (it is IllegalArgumentException) it.message else "Could not save changes. Check storage."
                    return@post
                }
                if (change is LibraryEdit.Delete) {
                    val removed = sampleLibrary.subtree(change.ids)
                    if (audioPreviewId in removed) stopAudioPreview()
                    if (sampleClipboard?.ids?.any { it in removed } == true) sampleClipboard = null
                    val affected = engine.importedPadAssignments().values.map { it.first }.toSet().intersect(removed)
                    if (affected.isNotEmpty()) {
                        affected.forEach(engine::clearImportedSamplesById)
                        sampleVersion++
                        loopStatus = engine.loopStatus()
                        if (engine.importedSampleName(selectedPad) == null) sampleTempoDetectResult = null
                    }
                }
                sampleLibrary = library
                if (change is LibraryEdit.Paste) sampleClipboard = null
                browseFolder(sampleFolder.takeIf { id -> library.folders.any { it.id == id } }.orEmpty())
            }
        }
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
    private var loopStatus by mutableStateOf(PlaybackEngine.LoopStatus())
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
    private var sampleLibrary by mutableStateOf(SampleLibrary())
    private val sampleList get() = sampleLibrary.samples
    private var sampleFolder by mutableStateOf("")
    private var sampleClipboard by mutableStateOf<SampleClipboard?>(null)
    private var importFolder = ""
    private var sampleImportError by mutableStateOf<String?>(null)
    private var sampleImportMessage by mutableStateOf<String?>(null)
    private var sampleImportInProgress by mutableStateOf(false)
    private var sampleAssignInProgress by mutableStateOf(false)
    private var sampleSetup by mutableStateOf<PadSample?>(null)
    private var sampleVersion by mutableStateOf(0)
    private var transportBar by mutableStateOf(1)
    private var transportBeat by mutableStateOf(1)
    private var barProgress by mutableStateOf(0f)
    private var showMidiSetup by mutableStateOf(false)
    private var showSync by mutableStateOf(false)
    private lateinit var syncController: SyncController
    private var showProjectSettings by mutableStateOf(false)
    private var defaultQuantizeBeats by mutableStateOf(4f)
    private var defaultSnapToTempo by mutableStateOf(true)
    private var editorTab by mutableStateOf(EditorTab.WAVEFORM)
    private var detectingSource by mutableStateOf(false)
    private var detectionSourceId: String? = null
    private var sampleTempoDetectResult by mutableStateOf<String?>(null)
    private var selectedStep by mutableStateOf(-1)
    private var isRecording by mutableStateOf(false)
    private var scaleName by mutableStateOf("Major")
    private var scaleOctave by mutableStateOf(4)
    private var selectedClipId by mutableStateOf<String?>(null)
    private var songVisibleBars by mutableStateOf(8)
    private var songVersion by mutableStateOf(0)
    private var showProjects by mutableStateOf(false)
    private var meterRevision by mutableStateOf(0)
    private var padNames by mutableStateOf(PadNames())
    private var activeProjectName by mutableStateOf<String?>(null)
    private var savedProjectRevision by mutableStateOf<ProjectRevision?>(null)
    private val libraryWorker = Executors.newSingleThreadExecutor()
    private var libraryRevision = 0
    private var projectListReady by mutableStateOf(false)
    private var projects by mutableStateOf(listOf<com.playrx.live.audio.ProjectMeta>())
    private var recordings by mutableStateOf(listOf<String>())
    private var savedTake by mutableStateOf<String?>(null)
    private var exportingSong by mutableStateOf(false)
    private var songExportMessage by mutableStateOf<String?>(null)
    private val songUndo = ArrayDeque<String>()
    private val songRedo = ArrayDeque<String>()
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
    private var liveScenes by mutableStateOf(emptyList<LiveScene>())
    private var activeSceneId by mutableStateOf<String?>(null)
    private var queuedSceneId by mutableStateOf<String?>(null)
    private var showScenes by mutableStateOf(false)
    private var sceneName by mutableStateOf("")
    private var followLiveChords by mutableStateOf(true)
    private var midiClockEnabled by mutableStateOf(false)
    private var chordSplit by mutableStateOf(128)
    private var clockHasPosition by mutableStateOf(false)
    private var clockTempo by mutableStateOf<Float?>(null)
    private var lastTempoRequest = 0L
    @Volatile private var requestedTempo = 120f
    private var tempoRequest: java.util.concurrent.Future<*>? = null
    private var projectRequest = 0
    private var queuedProjectName by mutableStateOf<String?>(null)
    private var openingProject by mutableStateOf<String?>(null)
    private var projectTask: java.util.concurrent.Future<*>? = null
    private var preparingProject by mutableStateOf(false)
    private val tempoWorker = Executors.newSingleThreadExecutor()
    private val clockExpired = Runnable {
        clockTempo = null
        clockHasPosition = false
        prepareClockTempo(bpm)
    }
    private lateinit var initialProjectRevision: ProjectRevision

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
        val scenes: List<LiveScene>,
        val chordFollow: Boolean,
        val mixer: Int,
        val names: PadNames,
    )

    private fun projectRevision() = ProjectRevision(
        bpm, projectKeyMidi, masterVolume, defaultQuantizeBeats, defaultSnapToTempo,
        patternVersion, sampleVersion, songVersion, liveScenes, followLiveChords, mixerVersion, padNames,
    )

    private fun dismissStartupCue() {
        if (!showStartupCue) return
        showStartupCue = false
        getPreferences(MODE_PRIVATE).edit().putBoolean("dismissed_first_pad_hint", true).apply()
    }

    private fun launchSampleImport(batch: Boolean = false) {
        if (sampleImportInProgress) return
        if (queuedProjectName != null || preparingProject) clearProjectQueue()
        importTargetPad = selectedPad
        importFolder = if (batch) sampleFolder else ""
        if (batch) {
            browseFolder(importFolder)
            libraryPicker.launch("audio/*")
        } else importPicker.launch("audio/*")
    }

    private fun openSampleSetup(id: String, pad: Int) {
        if (sampleList.none { it.id == id }) return
        if (queuedProjectName != null || preparingProject) clearProjectQueue()
        sampleImportError = null
        sampleImportMessage = null
        val mode = if (SampleBank.isLoopPad(pad)) PlayMode.LOOP else PlayMode.ONE_SHOT
        sampleSetup = PadSample(
            pad = pad, sampleId = id, playMode = mode, snapToTempo = defaultSnapToTempo, followProjectKey = false, fitLoopToBars = false,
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
                engine.assignImportedSample(assignment.pad, decoded.pcm, assignment, targetInfo)
                true
            }.getOrDefault(false)
            mainHandler.post {
                if (isDestroyed) return@post
                sampleAssignInProgress = false
                if (success) {
                    sampleLibrary = sampleLibrary.copy(samples = sampleList.map { if (it.id == info.id) updated else it })
                    selectedPad = assignment.pad
                    loopBank = assignment.pad / 16
                    drumBank = assignment.pad / 16
                    selectedStep = -1
                    sampleTempoDetectResult = null
                    sampleVersion++
                    dismissSampleSetup()
                    sampleImportMessage = "Assigned ${info.name} to ${padNames[assignment.pad]}"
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
        val revision = ++libraryRevision
        libraryWorker.execute {
            val saved = ProjectStore.list(this)
            val takes = ProjectStore.recordingsDir(this).listFiles()
                ?.filter { it.isFile && (it.name.endsWith(".wav") || it.name.endsWith(".zip")) }
                ?.sortedByDescending { it.lastModified() }
                ?.map { it.name }.orEmpty()
            mainHandler.post {
                if (!isDestroyed && revision == libraryRevision) {
                    projectListReady = true
                    projects = saved
                    recordings = takes
                }
            }
        }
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
            padNames = padNames,
            liveScenes = liveScenes,
            followLiveChords = followLiveChords,
            mixer = engine.snapshotMixer(),
            activeSequenceId = engine.selectedSequence()?.id,
        )
    }

    private fun loadProject(name: String) = prepareSavedProject(name, cue = false)

    private fun queueProject(name: String) {
        if (!isPlaying || engine.isRecording || engine.recordMode == RecordMode.SONG || preparingProject) return
        prepareSavedProject(name, cue = true)
    }

    private fun prepareSavedProject(name: String, cue: Boolean) {
        clearProjectQueue()
        val request = projectRequest
        val samples = sampleList.associateBy { it.id }
        val externalTempo = clockTempo
        if (cue) {
            preparingProject = true
            projectMessage = "Preparing $name…"
        } else {
            openingProject = name
            projectMessage = null
        }
        projectTask = libraryWorker.submit {
            var failure = "Could not open $name. Check the project and its audio files."
            val prepared = try {
                val json = checkNotNull(ProjectStore.load(this, name))
                val data = checkNotNull(ProjectFile.fromJson(json)).copy(name = name)
                engine.prepareProject(data, externalTempo ?: data.bpm) resolve@{ id ->
                    val info = samples[id] ?: return@resolve null
                    if (!SampleStore.sampleFile(this, info).isFile) return@resolve null
                    val pcm = engine.loadedSource(info) ?: checkNotNull(SampleStore.decodeStored(this, info)).pcm
                    pcm to info
                }
            } catch (error: Exception) {
                android.util.Log.e("PlayRX", "Could not prepare saved project", error)
                null
            } catch (error: OutOfMemoryError) {
                failure = "Not enough memory to open $name. Restart PlayRX and try again."
                android.util.Log.e("PlayRX", "Insufficient memory to prepare saved project", error)
                null
            }
            mainHandler.post {
                if (isDestroyed || request != projectRequest) return@post
                projectTask = null
                openingProject = null
                preparingProject = false
                if (prepared == null) {
                    projectMessage = failure
                    if (!showProjects) Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
                } else if (!cue) {
                    tempoRequest?.cancel(false)
                    engine.loadPreparedProject(prepared)
                    applyProjectUi(prepared.data, name, keepPlaying = false)
                } else if (engine.queueProject(prepared)) {
                    queuedProjectName = name
                    projectMessage = "Queued $name for the next bar"
                    showProjects = false
                } else {
                    projectMessage = "Could not queue $name"
                }
            }
        }
    }

    private fun applyProjectUi(data: ProjectData, name: String, keepPlaying: Boolean) {
        if (!keepPlaying) resetTransportUi()
        else {
            selectedTab = "LOOP"
            selectedPanel = null
            editPattern = false
            showScenes = false
            isPlaying = engine.isPlaying
        }
        bpm = data.bpm
        requestedTempo = engine.bpm
        projectKeyMidi = engine.projectKeyMidi ?: 0
        masterVolume = data.masterVolume
        defaultQuantizeBeats = data.defaultQuantizeBeats
        defaultSnapToTempo = data.defaultSnapToTempo
        liveScenes = data.liveScenes
        padNames = data.padNames
        followLiveChords = data.followLiveChords
        data.mixer?.fx?.let { fx ->
            delayOn = fx.delayEnabled
            delayDivisionBeats = fx.delayDivisionBeats
            delayMix = fx.delayMix
            delayFeedback = fx.delayFeedback
            beatRepeat = fx.beatRepeat.label
            beatRepeatMix = fx.beatRepeatMix
            masterFilterCutoffHz = fx.masterFilterCutoffHz
            columnSends = fx.columnSends
            columnFilters = fx.columnFilterCutoffHz
            mixerVersion++
        }
        selectedStep = -1
        selectedClipId = null
        songUndo.clear()
        songRedo.clear()
        songExportMessage = null
        sampleTempoDetectResult = null
        sampleVersion++
        songVersion++
        patternVersion++
        activeProjectName = name
        savedProjectRevision = projectRevision()
        projectMessage = "Loaded $name"
        showProjects = false
    }

    private fun clearProjectQueue() {
        projectTask?.cancel(true)
        projectTask = null
        openingProject = null
        projectRequest++
        preparingProject = false
        queuedProjectName = null
        engine.cancelQueuedProject()
    }

    private fun openStarter() = openTemplate(ArrangerStarter.project())

    private fun openTemplate(starter: ProjectData) {
        val name = ProjectStore.save(this, starter.name) { starter.copy(name = it) }
        if (name == null) {
            projectMessage = "Could not create project"
            return
        }
        selectedTab = "LOOP"
        selectedPanel = null
        editPattern = false
        engine.setSongEnabled(false)
        showScenes = false
        loadProject(name)
        dismissStartupCue()
    }

    private fun openDemo() {
        if (openingProject != null || sampleAssignInProgress || sampleImportInProgress || engine.isRecording) return
        clearProjectQueue()
        val request = projectRequest
        val data = NightDriveDemo.project()
        val tempo = clockTempo ?: data.bpm
        openingProject = data.name
        projectTask = libraryWorker.submit {
            val result = runCatching {
                val samples = SampleStore.installNightDrive(this)
                val prepared = checkNotNull(engine.prepareProject(data, tempo) { id ->
                    val info = samples.first { it.id == id }
                    checkNotNull(SampleStore.decodeStored(this, info)).pcm to info
                })
                samples to prepared
            }.getOrNull()
            mainHandler.post {
                if (isDestroyed || request != projectRequest) return@post
                projectTask = null
                openingProject = null
                val name = result?.let { ProjectStore.save(this, data.name) { data.copy(name = it) } }
                if (result == null || name == null) {
                    Toast.makeText(this, "Could not open Night Drive", Toast.LENGTH_LONG).show()
                    return@post
                }
                sampleLibrary = sampleLibrary.copy(samples = result.first)
                tempoRequest?.cancel(false)
                engine.loadPreparedProject(result.second)
                engine.setSongEnabled(false)
                selectedTab = "LOOP"
                selectedPanel = null
                editPattern = false
                showScenes = false
                applyProjectUi(data, name, keepPlaying = false)
                selectedPad = 4
                launchScene("groove")
                refreshProjectLists()
            }
        }
    }

    private fun toggleScenes() {
        showScenes = !showScenes
        if (showScenes) {
            showProjects = false
            showProjectSettings = false
        }
    }

    private fun saveScene() {
        val sequence = engine.selectedSequence() ?: return
        val name = sceneName.trim().take(32).ifBlank { "Scene ${liveScenes.size + 1}" }
        liveScenes = liveScenes + LiveScene(
            UUID.randomUUID().toString(), name, sequence.id, engine.activeLoopPads().sorted(),
        )
        sceneName = ""
    }

    private fun launchScene(id: String) {
        val scene = liveScenes.firstOrNull { it.id == id } ?: return
        if (queuedProjectName != null || preparingProject) clearProjectQueue()
        if (engine.launchScene(scene)) {
            dismissStartupCue()
            isPlaying = engine.isPlaying
        }
    }

    private fun prepareClockTempo(tempo: Float) {
        requestedTempo = tempo
        tempoRequest?.cancel(false)
        tempoRequest = tempoWorker.submit { engine.setTempo(tempo) { requestedTempo == tempo } }
    }

    private fun receiveMidiPulse(pulse: MidiClockPulse) {
        if (!midiClockEnabled || !pulse.isFresh(System.nanoTime())) return
        clockHasPosition = pulse.beat != null
        val previous = clockTempo
        if (previous == null || abs(previous - pulse.bpm) > 0.7f) {
            clockTempo = pulse.bpm.roundToInt().toFloat()
        }
        mainHandler.removeCallbacks(clockExpired)
        mainHandler.postDelayed(clockExpired, 500)
        val now = System.nanoTime()
        if (abs(requestedTempo - (clockTempo ?: pulse.bpm)) >= 0.5f && now - lastTempoRequest >= 100_000_000L) {
            lastTempoRequest = now
            prepareClockTempo(clockTempo ?: pulse.bpm)
        }
    }

    private fun setExternalClock(enabled: Boolean) {
        midiClockEnabled = enabled
        engine.setMidiClockEnabled(enabled)
        getPreferences(MODE_PRIVATE).edit().putBoolean("external_clock", enabled).apply()
        if (!enabled) {
            mainHandler.removeCallbacks(clockExpired)
            clockExpired.run()
        }
    }

    private fun receiveMidiTransport(command: MidiEngine.Transport) {
        if (!midiClockEnabled) {
            if (command == MidiEngine.Transport.PLAY) {
                engine.setPlaying(true)
                isPlaying = true
            }
            return
        }
        if (command == MidiEngine.Transport.START || command == MidiEngine.Transport.CONTINUE) {
            lastTempoRequest = 0L
        }
        isPlaying = engine.isPlaying
    }

    private fun resetTransportUi() {
        meterRevision++
        isPlaying = false
        loopStatus = PlaybackEngine.LoopStatus()
        heldGatePads = emptySet()
        transportBar = 1
        transportBeat = 1
        barProgress = 0f
        currentStep = -1
    }

    private fun applyRecordMode(mode: RecordMode) {
        val capturingSong = engine.recordMode == RecordMode.SONG
        if (mode == RecordMode.DRUMS || mode == RecordMode.SONG) clearProjectQueue()
        if (mode == RecordMode.SONG) {
            songUndo.clear()
            songRedo.clear()
            songVersion++
        }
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

    private fun exportSong(stems: Boolean) {
        if (exportingSong) return
        val snapshot = buildProjectData(activeProjectName ?: "Untitled")
        val library = sampleList.associateBy { it.id }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = if (stems) "song-stems-$stamp.zip" else "song-mix-$stamp.wav"
        val file = File(ProjectStore.recordingsDir(this), name)
        exportingSong = true
        songExportMessage = if (stems) "Rendering stems…" else "Rendering mix…"
        Thread({
            val success = runCatching {
                val decoded = mutableMapOf<String, Pair<com.playrx.live.audio.Pcm, SampleInfo>>()
                SongBounce.export(file, stems, snapshot) resolve@{ id ->
                    decoded[id]?.let { return@resolve it }
                    val info = library[id] ?: return@resolve null
                    SampleStore.decodeStored(applicationContext, info)?.let {
                        (it.pcm to info).also { value -> decoded[id] = value }
                    }
                }
            }.getOrDefault(false)
            mainHandler.post {
                if (isDestroyed) return@post
                exportingSong = false
                songExportMessage = if (success) "Exported $name" else "Could not export. Add clips or sequence hits and try again."
                if (success) {
                    savedTake = name
                    refreshProjectLists()
                }
            }
        }, "playrx-song-export").start()
    }

    private inline fun editSong(change: () -> Unit) {
        val before = engine.songTimeline.toJson()
        change()
        if (engine.songTimeline.toJson() != before) {
            if (songUndo.size == 30) songUndo.removeFirst()
            songUndo.addLast(before)
            songRedo.clear()
            songVersion++
        }
    }

    private fun restoreSongHistory(from: ArrayDeque<String>, to: ArrayDeque<String>) {
        val saved = from.removeLastOrNull()?.let(SongTimeline::fromJson) ?: return
        to.addLast(engine.songTimeline.toJson())
        engine.songTimeline.loadFrom(saved)
        selectedClipId = null
        songVersion++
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
        val stepCell = if (selectedStep >= 0) engine.getStepCell(selectedPad, selectedStep)
            else com.playrx.live.audio.StepCell()
        fun libraryName(pad: Int) = engine.importedSampleInfo(pad)?.let { sampleLibrary.byId[it.id]?.name ?: it.name }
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
            showMidiSetup = showMidiSetup,
            showSync = showSync,
            sync = syncController.state,
            showProjectSettings = showProjectSettings,
            defaultQuantizeBeats = defaultQuantizeBeats,
            defaultSnapToTempo = defaultSnapToTempo,
            sampleTempoDetectResult = sampleTempoDetectResult.takeIf { engine.importedSampleInfo(selectedPad)?.id == detectionSourceId },
            sequences = engine.sequences().map { Triple(it.id, it.name, it.stepCount()) },
            selectedSequenceId = selectedSeq?.id ?: "seq-1",
            selectedSequenceLoop = selectedSeq?.loop ?: true,
            selectedSequenceGain = selectedSeq?.gain ?: 1f,
            sequenceBars = selectedSeq?.bars ?: 1,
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
            canUndoSong = songUndo.isNotEmpty(),
            canRedoSong = songRedo.isNotEmpty(),
            exportingSong = exportingSong,
            songExportMessage = songExportMessage,
            songLengthBars = engine.songTimeline.lengthBars,
            songVisibleBars = songVisibleBars,
            songBar = ((transportBar - 1) % engine.songTimeline.lengthBars.coerceAtLeast(1)) + 1,
            showProjects = showProjects,
            showScenes = showScenes,
            liveScenes = liveScenes,
            sceneName = sceneName,
            activeSceneId = activeSceneId,
            queuedSceneId = queuedSceneId,
            queuedProjectName = queuedProjectName,
            preparingProject = preparingProject,
            openingProject = openingProject,
            followLiveChords = followLiveChords,
            midiClockEnabled = midiClockEnabled,
            clockTempo = clockTempo,
            clockHasPosition = clockHasPosition,
            chordSplit = chordSplit,
            hasUnsavedWork = projectRevision() != (savedProjectRevision ?: initialProjectRevision),
            projects = projects,
            projectListReady = projectListReady,
            activeProjectName = activeProjectName,
            projectHasChanges = savedProjectRevision != projectRevision(),
            recordMode = recordMode,
            masterRecording = engine.masterRecording,
            masterCaptureFull = masterCaptureFull,
            masterExportInProgress = masterExportInProgress,
            recordings = recordings,
            savedTake = savedTake,
            projectMessage = projectMessage,
            activeLoops = loopStatus.active,
            armedLoops = loopStatus.armed,
            stoppingLoops = loopStatus.stopping,
            heldGatePads = heldGatePads,
            readMeters = engine::readMeters,
            meterRevision = meterRevision,
            padNames = padNames,
            padSampleNames = engine.importedPadIds().mapNotNull { pad ->
                libraryName(pad)?.let { pad to it }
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
            sampleFolder = sampleFolder,
            sampleFolders = sampleLibrary.folders,
            sampleClipboard = sampleClipboard,
            sampleSetup = sampleSetup,
            sampleImportInProgress = sampleImportInProgress,
            sampleAssignInProgress = sampleAssignInProgress,
            sampleImportMessage = sampleImportMessage,
            audioPreviewId = audioPreviewId,
            selectedPadSampleName = libraryName(selectedPad),
            samplePlayMode = (engine.importedAssignment(selectedPad)?.playMode?.name ?: "LOOP"),
            sampleTranspose = engine.importedAssignment(selectedPad)?.transposeSemitones ?: 0,
            sampleFitLoopToBars = engine.importedAssignment(selectedPad)?.fitLoopToBars ?: false,
            sampleSnapToTempo = engine.importedAssignment(selectedPad)?.snapToTempo ?: true,
            sampleFollowsChord = engine.padFollowsChordRoot(selectedPad),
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
            editorTab = editorTab,
            editorInfo = engine.importedSampleInfo(selectedPad),
            renderedBeats = engine.renderedBeats(selectedPad),
            padTuning = if (selectedPanel == "EDIT") engine.padTuning(selectedPad) else null,
            fadeInMs = (engine.importedAssignment(selectedPad)?.fadeInFrames ?: 0) * 1000f / SampleBank.SAMPLE_RATE,
            fadeOutMs = (engine.importedAssignment(selectedPad)?.fadeOutFrames ?: 0) * 1000f / SampleBank.SAMPLE_RATE,
            detectingSource = detectingSource,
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
                List(selectedSeq?.totalSteps ?: 16) { step -> selectedSeq?.cell(pad, step)?.on == true }
            },
        )
    }

    private fun togglePlayback() {
        val next = !isPlaying
        engine.setPlaying(next)
        isPlaying = next
    }

    private fun detectSource(key: Boolean) {
        if (detectingSource) return
        val pad = selectedPad
        val info = engine.importedSampleInfo(pad) ?: return
        val pcm = engine.loadedSource(info) ?: return
        detectingSource = true
        detectionSourceId = info.id
        sampleTempoDetectResult = null
        libraryWorker.execute {
            val updated = runCatching {
                val frames = pcm.analysisFrames()
                if (key) SampleEngine.detectKey(frames, info.sampleRate)?.let {
                    info.copy(originalKeyMidi = it.pitchClass, originalKeyMode = it.mode)
                } else SampleEngine.detectBpm(frames, info.sampleRate)?.let { info.copy(originalBpm = it) }
            }.getOrNull()
            mainHandler.post {
                detectingSource = false
                if (isDestroyed || selectedPad != pad || engine.importedSampleInfo(pad) != info ||
                    engine.loadedSource(info) !== pcm) return@post
                if (updated == null) {
                    sampleTempoDetectResult = if (key) "No clear key. Choose a source key."
                        else "No clear tempo. Set the source BPM."
                } else {
                    setSourceInfo(updated, updateKey = key)
                    sampleTempoDetectResult = if (key) "Detected key updated." else "Detected tempo updated."
                }
            }
        }
    }

    private fun setSourceInfo(updated: SampleInfo, updateKey: Boolean = false) {
        sampleTempoDetectResult = null
        engine.updateImportedSampleInfo(updated.id, updated)
        if (updateKey && updated.originalKeyMidi != null && engine.importedAssignment(selectedPad)?.followChordRoot == null) {
            engine.setPadChordFollow(selectedPad, true)
        }
        val original = sampleLibrary.byId[updated.id] ?: return
        val info = updated.copy(category = original.category, name = original.name, folderId = original.folderId)
        sampleLibrary = sampleLibrary.copy(samples = sampleList.map { if (it.id == updated.id) info else it })
        libraryWorker.execute { SampleStore.updateSampleInfo(applicationContext, info) }
        sampleVersion++
    }

    private fun saveProject(newProjectName: String) {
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
            refreshProjectLists()
        }
    }

    private fun actions(): PlayRxActions = PlayRxActions(
        onDismissStartupCue = ::dismissStartupCue,
        onOpenStarter = ::openStarter,
        onNewBlankProject = { name ->
            openTemplate(ProjectData(
                name = name, bpm = 120f, projectKeyMidi = 0, masterVolume = 0.8f,
                defaultQuantizeBeats = 4f, defaultSnapToTempo = true, sequencesJson = "[]",
                songJson = "{\"lengthBars\":16,\"clips\":[]}", assignmentsJson = "[]",
                followLiveChords = true, mixer = com.playrx.live.audio.ProjectMix(),
            ))
        },
        onOpenDemo = ::openDemo,
        onCancelProjectOpen = ::clearProjectQueue,
        onQueueProject = ::queueProject,
        onCancelQueuedProject = ::clearProjectQueue,
        onScenesToggle = ::toggleScenes,
        onSceneName = { sceneName = it },
        onSaveScene = ::saveScene,
        onLaunchScene = ::launchScene,
        onCancelScene = engine::cancelQueuedScene,
        onRemoveScene = { id ->
            if (id == queuedSceneId) engine.cancelQueuedScene()
            liveScenes = liveScenes.filterNot { it.id == id }
        },
        onChordFollow = { enabled ->
            followLiveChords = enabled
            engine.setFollowLiveChords(enabled)
        },
        onMidiClockEnabled = ::setExternalClock,
        sync = SyncActions(
            toggle = {
                if (showSync) syncController.cancel()
                showSync = !showSync
            },
            adjust = syncController::adjust,
            click = syncController::toggleClick,
            start = { mic ->
                stopAudioPreview()
                syncController.start(mic)
            },
            cancel = syncController::cancel,
        ),
        onChordSplit = { split ->
            chordSplit = split
            midiEngine.setChordSplit(split)
            getPreferences(MODE_PRIVATE).edit().putInt("chord_split", split).apply()
        },
        onPadClick = { pad ->
            if (editPattern) {
                selectedPad = pad
            } else {
                dismissStartupCue()
                engine.triggerPad(pad)
                if (!engine.isPlaying) meterRevision++
                if (engine.isRecording) patternVersion++
                if (engine.recordMode == RecordMode.SONG) songVersion++
                selectedPad = pad
                loopStatus = engine.loopStatus()
                isPlaying = engine.isPlaying
            }
        },
        onPlayToggle = ::togglePlayback,
        onStop = {
            stopAudioPreview()
            clearProjectQueue()
            engine.stopAll()
            if (engine.recordMode == RecordMode.SONG) songVersion++
            resetTransportUi()
        },
        onMidiSetupToggle = { showMidiSetup = !showMidiSetup },
        onConnectMidi = {
            showMidiSetup = true
            val devices = midiEngine.listDevices()
            if (devices.isNotEmpty()) {
                midiEngine.open(devices.first())
            } else {
                midiStatus = "No USB MIDI device found — connect the keyboard via USB OTG"
            }
        },
        onBpmChange = {
            bpm = it
            if (clockTempo == null) prepareClockTempo(it)
        },
        onVolumeChange = {
            masterVolume = it
            engine.masterVolume = it
        },
        onDelayChange = {
            delayOn = it
            engine.setDelayEnabled(it)
            mixerVersion++
        },
        onDelayDivision = {
            delayDivisionBeats = it
            engine.setDelayDivision(it)
            mixerVersion++
        },
        onDelayMix = {
            delayMix = it
            engine.setDelayMix(it)
            mixerVersion++
        },
        onDelayFeedback = {
            delayFeedback = it
            engine.setDelayFeedback(it)
            mixerVersion++
        },
        onBeatRepeat = {
            beatRepeat = it
            engine.setBeatRepeat(com.playrx.live.audio.BeatRepeat.fromLabel(it))
            mixerVersion++
        },
        onBeatRepeatMix = {
            beatRepeatMix = it
            engine.setBeatRepeatMix(it)
            mixerVersion++
        },
        onMasterFilterCutoff = {
            masterFilterCutoffHz = it
            engine.setMasterFilterCutoff(it)
            mixerVersion++
        },
        onColumnSend = { col, value ->
            columnSends = columnSends.mapIndexed { i, v -> if (i == col) value else v }
            engine.setColumnSend(col, value)
            mixerVersion++
        },
        onColumnFilter = { col, hz ->
            columnFilters = columnFilters.mapIndexed { i, v -> if (i == col) hz else v }
            engine.setColumnFilter(col, hz)
            mixerVersion++
        },
        onMixerTab = { mixerTab = it },
        onXy = { x, y ->
            engine.setXy(x, y)
            masterFilterCutoffHz = engine.fxState.masterFilterCutoffHz
            delayMix = engine.fxState.delayMix
            mixerVersion++
        },
        onEditToggle = { editPattern = !editPattern },
        onTabSelect = selectTab@{ tab ->
            if (sampleAssignInProgress) return@selectTab
            dismissSampleSetup()
            showProjects = false
            showProjectSettings = false
            showScenes = false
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
        onImportSample = { launchSampleImport() },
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
        onFitLoopToBars = { enabled ->
            engine.importedAssignment(selectedPad)?.let {
                engine.updateImportedAssignment(selectedPad, it.copy(fitLoopToBars = enabled))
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
        onSampleFollowChord = { follow ->
            engine.setPadChordFollow(selectedPad, follow)
            sampleVersion++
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
        onSampleOriginalBpm = { value ->
            engine.importedSampleInfo(selectedPad)?.let { setSourceInfo(it.copy(originalBpm = value.coerceIn(30f, 260f))) }
        },
        onSampleOriginalKey = { key ->
            engine.importedSampleInfo(selectedPad)?.let {
                setSourceInfo(it.copy(originalKeyMidi = key, originalKeyMode = null), updateKey = true)
            }
        },
        onSampleQuantize = { q ->
            val cur = engine.importedAssignment(selectedPad)
            if (cur != null) {
                engine.updateImportedAssignment(selectedPad, cur.copy(quantizeBeats = q))
                sampleVersion++
            }
        },
        onSampleDetectTempo = { detectSource(key = false) },
        onSampleDetectKey = { detectSource(key = true) },
        onEditorTab = { editorTab = it },
        onEditorPreview = { pad ->
            if (pad != null) stopAudioPreview()
            engine.previewPad(pad)
            if (!isPlaying) meterRevision++
        },
        readWaveform = { pad -> engine.samplePeaks(pad, 768).toList() },
        onFade = { fadeIn, ms ->
            engine.importedAssignment(selectedPad)?.let { current ->
                val frames = (ms * SampleBank.SAMPLE_RATE / 1000f).toInt()
                engine.updateImportedAssignment(selectedPad, if (fadeIn) current.copy(fadeInFrames = frames)
                    else current.copy(fadeOutFrames = frames))
                sampleVersion++
            }
        },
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
            loopStatus = engine.loopStatus()
            sampleTempoDetectResult = null
            sampleVersion++
        },
        onSampleReplace = { launchSampleImport() },
        onPadPress = { pad ->
            dismissStartupCue()
            selectedPad = pad
            engine.pressGatePad(pad)
            if (!engine.isPlaying) meterRevision++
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
            showScenes = false
            showProjectSettings = !showProjectSettings
        },
        onLibraryEdit = ::editLibrary,
        onLibraryImport = { launchSampleImport(batch = true) },
        onBrowseFolder = ::browseFolder,
        onSampleClipboard = {
            sampleClipboard = it
            browseFolder(sampleFolder)
        },
        onDefaultQuantize = { q -> defaultQuantizeBeats = q },
        onDefaultSnapToggle = { defaultSnapToTempo = !defaultSnapToTempo },
        onPadRename = { pad, name -> padNames = padNames.rename(pad, name) },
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
            if (engine.deleteSequence(id)) {
                if (liveScenes.any { it.id == queuedSceneId && it.sequenceId == id }) engine.cancelQueuedScene()
                liveScenes = liveScenes.filterNot { it.sequenceId == id }
            }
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
        onSequenceResize = { bars ->
            if (engine.resizeSequence(bars)) {
                selectedStep = -1
                patternVersion++
            } else {
                Toast.makeText(this, "Clear the last bar before removing it", Toast.LENGTH_SHORT).show()
            }
        },
        onSequenceCopy = {
            engine.duplicateSequence()
            selectedStep = -1
            patternVersion++
        },
        onSequenceGain = { gain ->
            engine.setSequenceGain(gain)
            patternVersion++
        },
        onStepSelect = { step ->
            selectedStep = step
        },
        onStepCellVelocity = { v ->
            if (selectedStep >= 0) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(velocity = v))
                patternVersion++
            }
        },
        onStepCellOffset = { v ->
            if (selectedStep >= 0) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(offsetBeats = v))
                patternVersion++
            }
        },
        onStepCellDuration = { v ->
            if (selectedStep >= 0) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(durationBeats = v))
                patternVersion++
            }
        },
        onStepCellRoll = { roll ->
            if (selectedStep >= 0) {
                val cur = engine.getStepCell(selectedPad, selectedStep)
                engine.setStepCell(selectedPad, selectedStep, cur.copy(roll = roll))
                patternVersion++
            }
        },
        onStepCellPitch = { pitch ->
            if (selectedStep >= 0) {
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
            showScenes = false
            showProjects = !showProjects
            if (showProjects) refreshProjectLists()
        },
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
                    type = if (fileName.endsWith(".zip")) "application/zip" else "audio/wav"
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
            if (!engine.isPlaying) meterRevision++
            if (engine.isRecording) patternVersion++
            selectedPad = pad
            loopStatus = engine.loopStatus()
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
        onExportSong = ::exportSong,
        onSongUndo = { restoreSongHistory(songUndo, songRedo) },
        onSongRedo = { restoreSongHistory(songRedo, songUndo) },
        onSongClipPlace = { track, bar ->
            editSong {
                val clip = engine.songTimeline.addClip(
                    track, bar, 1, selectedPad, SampleBank.PAD_NAMES[selectedPad],
                )
                selectedClipId = clip?.id
            }
        },
        onSongClipSelect = { id ->
            selectedClipId = id
        },
        onSongClipMove = { delta ->
            editSong {
                val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
                if (clip != null) {
                    engine.songTimeline.moveClip(clip.id, clip.track, clip.startBar + delta)
                }
            }
        },
        onSongClipLength = { delta ->
            editSong {
                val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
                if (clip != null) {
                    engine.songTimeline.resizeClip(clip.id, clip.lengthBars + delta)
                }
            }
        },
        onSongClipDuplicate = {
            editSong {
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
                }
            }
        },
        onSongClipSplit = {
            editSong {
                val clip = engine.songTimeline.list().firstOrNull { it.id == selectedClipId }
                if (clip != null && clip.lengthBars >= 2) {
                    engine.songTimeline.splitClip(clip.id, clip.startBar + clip.lengthBars / 2)
                }
            }
        },
        onSongClipDelete = {
            editSong {
                if (selectedClipId != null) {
                    engine.songTimeline.removeClip(selectedClipId!!)
                    selectedClipId = null
                }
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
        val preferences = getPreferences(MODE_PRIVATE)
        midiClockEnabled = preferences.getBoolean("external_clock", false)
        chordSplit = preferences.getInt("chord_split", 128)
        engine.setMidiClockEnabled(midiClockEnabled)
        initialProjectRevision = projectRevision()
        engine.onProjectSwitched = { project ->
            mainHandler.post {
                if (queuedProjectName != project.name) return@post
                tempoRequest?.cancel(false)
                queuedProjectName = null
                applyProjectUi(project, project.name, keepPlaying = true)
            }
        }
        engine.onSceneChanged = { active, queued ->
            mainHandler.post {
                if (activeSceneId != active) {
                    activeSceneId = active
                    selectedStep = -1
                }
                queuedSceneId = queued
                isPlaying = engine.isPlaying
            }
        }
        engine.setProjectKey(projectKeyMidi)
        engine.setFollowLiveChords(followLiveChords)
        sampleLibrary = SampleStore.loadLibrary(this)
        importFolder = savedInstanceState?.getString("importFolder").orEmpty()
        sampleFolder = savedInstanceState?.getString("sampleFolder").orEmpty()
        if (savedInstanceState?.getBoolean("browsingSamples") == true) selectedPanel = "SAMPLES"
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
        engine.onLoopsChanged = {
            mainHandler.post {
                loopStatus = engine.loopStatus()
                heldGatePads = engine.activeGatePads()
                isPlaying = engine.isPlaying
            }
        }
        engine.onMasterCaptureLimitReached = {
            mainHandler.post { masterCaptureFull = engine.masterCaptureFull }
        }
        engine.start()
        syncController = SyncController(this, engine)

        midiEngine = MidiEngine(this, engine)
        midiEngine.setChordSplit(chordSplit)
        midiEngine.onChordChanged = { chord ->
            chordText = chord?.name ?: "No chord"
            engine.setLiveChord(chord)
        }
        midiEngine.onDeviceStatus = { status ->
            midiStatus = status
            if (!status.startsWith("Connected:")) {
                engine.clearLiveChord()
                if (midiClockEnabled) clockExpired.run()
            }
        }
        midiEngine.onClockPulse = ::receiveMidiPulse
        midiEngine.onTransport = ::receiveMidiTransport

        setContent {
            BackHandler(sampleSetup != null || showProjects || showProjectSettings || showScenes || selectedPanel != null) {
                when {
                    sampleSetup != null -> dismissSampleSetup()
                    showProjects -> showProjects = false
                    showProjectSettings -> showProjectSettings = false
                    showScenes -> showScenes = false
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
        outState.putString("sampleFolder", sampleFolder)
        outState.putString("importFolder", importFolder)
        outState.putBoolean("browsingSamples", selectedPanel == "SAMPLES")
    }

    override fun onStop() {
        syncController.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        syncController.close()
        stopAudioPreview()
        midiEngine.close()
        mainHandler.removeCallbacks(clockExpired)
        libraryWorker.shutdownNow()
        tempoWorker.shutdownNow()
        engine.stop()
        super.onDestroy()
    }
}

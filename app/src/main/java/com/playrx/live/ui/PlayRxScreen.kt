package com.playrx.live.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playrx.live.audio.BeatRepeat
import com.playrx.live.audio.DelayDivision
import com.playrx.live.audio.FxMath
import com.playrx.live.audio.SampleBank
import com.playrx.live.audio.ScaleKeyboard
import kotlin.math.ln

// Dark palette, shared by every composable below.
internal val DarkBg = Color(0xFF10151E)
internal val DarkPanel = Color(0xFF192231)
internal val DarkTab = Color(0xFF263247)
internal val TextMain = Color(0xFFF1F5FA)
internal val TextDim = Color(0xFFB6C2D3)
internal val AccentAmber = Color(0xFFFFCF77)
internal val PlayingTeal = Color(0xFF77DED0)

@Composable
fun PlayRxScreen(
    state: PlayRxState,
    actions: PlayRxActions = PlayRxActions(),
    isLandscape: Boolean,
) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = DarkBg,
            surface = DarkBg,
            surfaceVariant = DarkPanel,
            primary = AccentAmber,
            onBackground = TextMain,
            onSurface = TextMain,
            onSurfaceVariant = TextDim,
        )
    ) {
        Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
            PerformanceConsole(state, actions, isLandscape)
            if (state.loadingDemo) AlertDialog(
                onDismissRequest = actions.onCancelDemo,
                title = { Text("Opening Night Drive…") },
                confirmButton = { TextButton(onClick = actions.onCancelDemo) { Text("Cancel") } },
            )
        }
    }
}

private val PitchNames = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
internal fun pitchName(pc: Int): String = PitchNames[((pc % 12) + 12) % 12]

internal fun columnColor(col: Int): Color = when (col) {
    0 -> Color(0xFFD32F2F) // Kick red
    1 -> Color(0xFFEF6C00) // Snare orange
    2 -> Color(0xFFF9A825) // Tops yellow
    3 -> Color(0xFF43A047) // Bass green
    4 -> Color(0xFF00ACC1) // Synth cyan
    5 -> Color(0xFFEC407A) // Pad pink
    6 -> Color(0xFF7E57C2) // Vox purple
    else -> Color(0xFF42A5F5) // FX blue
}

private val ProjectTempoRange = 60f..180f

internal fun bpmText(bpm: Float): String = "%.2f".format(java.util.Locale.ROOT, bpm).trimEnd('0').trimEnd('.')

@Composable
internal fun ProjectSettingsOverlay(state: PlayRxState, actions: PlayRxActions) {
    var tempoText by rememberSaveable { mutableStateOf(bpmText(state.bpm)) }
    val focus = LocalFocusManager.current
    val inputValid = tempoText.toFloatOrNull()?.let { it in ProjectTempoRange } == true
    LaunchedEffect(state.bpm) {
        if (tempoText.toFloatOrNull() != state.bpm) tempoText = bpmText(state.bpm)
    }
    Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Project settings", style = MaterialTheme.typography.titleLarge, color = TextMain, modifier = Modifier.weight(1f))
                Button(
                    onClick = actions.onProjectSettingsToggle,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                ) { Text("Done") }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConsoleButton("−1", enabled = state.bpm > ProjectTempoRange.start) {
                    actions.onBpmChange((state.bpm - 1f).coerceIn(ProjectTempoRange))
                    tempoText = bpmText((state.bpm - 1f).coerceIn(ProjectTempoRange))
                }
                TextField(
                    value = tempoText,
                    onValueChange = { text ->
                        if (text.length <= 7 && text.all { it.isDigit() || it == '.' || it == ',' }) {
                            tempoText = text.replace(',', '.')
                            tempoText.toFloatOrNull()?.takeIf { it in ProjectTempoRange }?.let(actions.onBpmChange)
                        }
                    },
                    label = { Text("BPM") },
                    singleLine = true,
                    isError = !inputValid && tempoText.isNotEmpty(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (inputValid) focus.clearFocus()
                    }),
                    modifier = Modifier.weight(1f),
                )
                ConsoleButton("+1", enabled = state.bpm < ProjectTempoRange.endInclusive) {
                    actions.onBpmChange((state.bpm + 1f).coerceIn(ProjectTempoRange))
                    tempoText = bpmText((state.bpm + 1f).coerceIn(ProjectTempoRange))
                }
            }
            if (!inputValid && tempoText.isNotEmpty()) Text("Enter 60–180 BPM", color = MaterialTheme.colorScheme.error)
            Slider(
                value = state.bpm, onValueChange = actions.onBpmChange, valueRange = ProjectTempoRange,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
            )
            MidiControls(state, actions)
            Text("Project key: ${pitchName(state.projectKeyMidi)}", color = TextMain)
            Slider(
                value = state.projectKeyMidi.toFloat(),
                onValueChange = { actions.onProjectKeyChange(it.toInt()) },
                valueRange = 0f..11f, steps = 10,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
            )
            Text("Master volume: ${(state.masterVolume * 100).toInt()}%", color = TextMain)
            Slider(
                value = state.masterVolume, onValueChange = actions.onVolumeChange, valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
            )
            Text("Default loop start for newly assigned loops", color = TextMain)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, q) in listOf("Off" to 0f, "Beat" to 1f, "Bar" to 4f)) {
                    val sel = state.defaultQuantizeBeats == q
                    Button(
                        onClick = { actions.onDefaultQuantize(q) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (sel) AccentAmber else DarkTab,
                            contentColor = if (sel) Color.Black else TextMain,
                        ),
                    ) { Text(label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Snap new samples to project tempo by default", color = TextMain, modifier = Modifier.weight(1f))
                Switch(checked = state.defaultSnapToTempo, onCheckedChange = { actions.onDefaultSnapToggle() })
            }
            Text(
                "Per-pad tempo/key/quantize for a sample already assigned are still in EDIT. " +
                    "These project settings are the defaults a new assignment starts from.",
                style = MaterialTheme.typography.bodySmall, color = TextDim,
            )
        }
    }
}

@Composable
private fun MidiControls(state: PlayRxState, actions: PlayRxActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Follow USB MIDI clock", color = TextMain)
            if (state.midiClockEnabled) {
                Text(
                    state.clockTempo?.let {
                        "${bpmText(it)} BPM from MIDI · " + if (state.clockHasPosition) "Following keyboard bars" else "Waiting for keyboard transport"
                    } ?: "Waiting for clock · using project BPM",
                    color = TextDim, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Switch(checked = state.midiClockEnabled, onCheckedChange = actions.onMidiClockEnabled)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Follow played chords", color = TextMain)
            if (state.followLiveChords) Text(
                "Built-in parts follow chord voicings. Keyed melodic samples follow the chord root.", color = TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = state.followLiveChords, onCheckedChange = actions.onChordFollow)
    }
    if (state.followLiveChords) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chord notes", Modifier.weight(1f))
            ChoiceButton("Full keyboard", state.chordSplit == 128) { actions.onChordSplit(128) }
            ChoiceButton("Below C4", state.chordSplit == 60) { actions.onChordSplit(60) }
        }
    }
}

@Composable
internal fun MidiSetupDialog(state: PlayRxState, actions: PlayRxActions) {
    AlertDialog(
        onDismissRequest = actions.onMidiSetupToggle,
        title = { Text("MIDI setup") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(state.midiStatus)
                MidiControls(state, actions)
            }
        },
        confirmButton = { TextButton(onClick = actions.onMidiSetupToggle) { Text("Done") } },
        dismissButton = { TextButton(onClick = actions.onConnectMidi) { Text("Reconnect") } },
    )
}

@Composable
internal fun OpenStarterButton(state: PlayRxState, actions: PlayRxActions, demo: Boolean = false) {
    val open = if (demo) actions.onOpenDemo else actions.onOpenStarter
    var confirm by rememberSaveable { mutableStateOf(false) }
    ConsoleButton(if (demo) "Play demo" else "Open starter", highlighted = demo,
        enabled = !demo || (!state.sampleAssignInProgress && !state.sampleImportInProgress && !state.isRecording)) {
        if (state.hasUnsavedWork) confirm = true else open()
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (demo) "Play Night Drive?" else "Open Arranger Starter?") },
        text = { Text("Opening the starter discards your unsaved edits.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                open()
            }) { Text("Discard and open") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun ProjectsOverlay(state: PlayRxState, actions: PlayRxActions) {
    // Projects + Live Set (2026-11-08): the home-screen set of
    // projects, newest first, plus the Master Audio recordings.
    var loadTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingProject by remember { mutableStateOf<String?>(null) }
    pendingProject?.let { name ->
        AlertDialog(
            onDismissRequest = { pendingProject = null },
            title = { Text("Cue $name?") },
            text = { Text("The next set starts on a bar and replaces the current workspace. Save your edits first to keep them.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingProject = null
                    actions.onQueueProject(name)
                }) { Text("Cue project") }
            },
            dismissButton = { TextButton(onClick = { pendingProject = null }) { Text("Cancel") } },
        )
    }
    loadTarget?.let { name ->
        AlertDialog(
            onDismissRequest = { loadTarget = null },
            title = { Text("Load $name?") },
            text = { Text("Loading this project discards your unsaved edits.") },
            confirmButton = {
                TextButton(onClick = {
                    loadTarget = null
                    actions.onProjectLoad(name)
                }) { Text("Discard and load") }
            },
            dismissButton = { TextButton(onClick = { loadTarget = null }) { Text("Cancel") } },
        )
    }
    Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Projects — Live Set", style = MaterialTheme.typography.titleLarge, color = TextMain, modifier = Modifier.weight(1f))
                Button(
                    onClick = actions.onProjectsToggle,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                ) { Text("Done") }
            }
            Row(
                Modifier.fillMaxWidth().background(DarkPanel, RoundedCornerShape(10.dp)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Night Drive", style = MaterialTheme.typography.titleSmall)
                    Text("100 BPM · G minor · drums, melody and pad", color = TextDim, style = MaterialTheme.typography.bodySmall)
                }
                OpenStarterButton(state, actions, demo = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Arranger Starter", style = MaterialTheme.typography.titleSmall)
                    Text("Verse and chorus with chord-following bass and synth", color = TextDim,
                        style = MaterialTheme.typography.bodySmall)
                }
                OpenStarterButton(state, actions)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = state.newProjectName,
                    onValueChange = actions.onNewProjectName,
                    label = { Text(if (state.activeProjectName == null) "Project name" else "Name for a copy") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = DarkTab,
                        unfocusedContainerColor = DarkTab,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedLabelColor = TextDim,
                        unfocusedLabelColor = TextDim,
                        cursorColor = AccentAmber,
                    ),
                    placeholder = { state.activeProjectName?.let { Text(it) } },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = actions.onProjectSave,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                ) { Text(if (state.activeProjectName != null && state.newProjectName.isNotBlank()) "Save copy" else "Save") }
            }
            if (state.projectMessage != null) {
                Text(state.projectMessage, style = MaterialTheme.typography.bodySmall, color = AccentAmber)
            }
            if (state.projects.isEmpty()) {
                Text("No saved projects yet.", style = MaterialTheme.typography.bodySmall, color = TextDim)
            } else {
                for ((name, _) in state.projects) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(name, color = TextMain, modifier = Modifier.weight(1f), maxLines = 1)
                        Button(
                            onClick = {
                                if (state.hasUnsavedWork) loadTarget = name else actions.onProjectLoad(name)
                            },
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                        ) { Text("Load") }
                        if (state.isPlaying && state.recordMode in listOf("OFF", "MASTER")) {
                            ConsoleButton("Cue", enabled = !state.preparingProject) {
                                if (state.hasUnsavedWork) pendingProject = name else actions.onQueueProject(name)
                            }
                        }
                        Button(
                            onClick = { actions.onProjectDelete(name) },
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = Color(0xFFFF6B6B)),
                        ) { Text("Delete") }
                    }
                }
            }
            Text("Recordings and exports", style = MaterialTheme.typography.titleMedium, color = TextMain)
            if (state.masterCaptureFull) {
                Text(
                    "Master capture hit its 5-minute cap and stopped itself.",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF6B6B),
                )
            }
            if (state.recordings.isEmpty()) {
                Text(
                    "No recordings yet. Rec → Master Audio, play, then switch Rec off to save a WAV.",
                    style = MaterialTheme.typography.bodySmall, color = TextDim,
                )
            } else {
                for (file in state.recordings) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(file, color = TextMain, modifier = Modifier.weight(1f), maxLines = 1)
                        if (!file.endsWith(".zip")) ConsoleButton(if (state.audioPreviewId == file) "Stop take" else "Play take") {
                            actions.onRecordingPreview(file)
                        }
                        Button(
                            onClick = { actions.onRecordingShare(file) },
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                        ) { Text("Share") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnMixer(state: PlayRxState, actions: PlayRxActions) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val perRow = if (maxWidth >= 640.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (first in 0 until SampleBank.COLUMNS step perRow) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (col in first until first + perRow) {
                        VolumeStrip(state, actions, col, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeStrip(state: PlayRxState, actions: PlayRxActions, col: Int, modifier: Modifier) {
    val colColor = columnColor(col)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(SampleBank.COLUMN_NAMES[col], modifier = Modifier.width(52.dp), color = TextMain)
        Slider(
            value = state.columnVolumes[col],
            onValueChange = { actions.onColumnVolume(col, it) },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = colColor,
                activeTrackColor = colColor,
                inactiveTrackColor = colColor.copy(alpha = 0.25f),
            ),
            modifier = Modifier.weight(1f),
        )
        val muted = state.columnMuted[col]
        Button(
            onClick = { actions.onColumnMuteToggle(col) },
            modifier = Modifier.semantics {
                contentDescription = "Mute ${SampleBank.COLUMN_NAMES[col]}"
                selected = muted
            },
            contentPadding = PaddingValues(4.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (muted) Color.White else DarkTab,
                contentColor = if (muted) Color.Black else TextDim,
            ),
        ) {
            Text("M")
        }
        val solo = state.columnSolo[col]
        Button(
            onClick = { actions.onColumnSoloToggle(col) },
            modifier = Modifier.semantics {
                contentDescription = "Solo ${SampleBank.COLUMN_NAMES[col]}"
                selected = solo
            },
            contentPadding = PaddingValues(4.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (solo) AccentAmber else DarkTab,
                contentColor = if (solo) Color.Black else TextDim,
            ),
        ) {
            Text("S")
        }
    }
}

@Composable
private fun FxPanel(state: PlayRxState, actions: PlayRxActions) {
    // FX panel (2026-11-08): tempo-synced delay, beat repeat, XY
    // pad (X = master filter, Y = delay mix), per-column sends.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(0.9f)) { PerformanceFxPad(state, actions) }
                Column(Modifier.weight(1.1f)) { DelayControls(state, actions) }
            }
        } else {
            Column {
                PerformanceFxPad(state, actions)
                DelayControls(state, actions)
            }
        }
    }
    Text("Beat repeat", style = MaterialTheme.typography.titleMedium, color = TextMain)
    Text(
        "Freezes the slice you just played and stutters it until Off.",
        style = MaterialTheme.typography.bodySmall, color = TextDim,
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (rep in BeatRepeat.values()) {
            val sel = state.beatRepeat == rep.label
            Button(
                onClick = { actions.onBeatRepeat(rep.label) },
                contentPadding = PaddingValues(4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (sel) AccentAmber else DarkTab,
                    contentColor = if (sel) Color.Black else TextDim,
                ),
            ) { Text(rep.label, fontSize = 10.sp, maxLines = 1, softWrap = false) }
        }
    }
    if (state.beatRepeat != "Off") {
        Text("Repeat mix: ${(state.beatRepeatMix * 100).toInt()}%", color = TextMain)
        Slider(
            value = state.beatRepeatMix,
            onValueChange = actions.onBeatRepeatMix,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
        )
    }
    Text("Routing — delay send per column", style = MaterialTheme.typography.titleMedium, color = TextMain)
    for (col in 0 until SampleBank.COLUMNS) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(SampleBank.COLUMN_NAMES[col], modifier = Modifier.width(52.dp), color = TextMain)
            Slider(
                value = state.columnSends[col],
                onValueChange = { actions.onColumnSend(col, it) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = columnColor(col),
                    activeTrackColor = columnColor(col),
                    inactiveTrackColor = columnColor(col).copy(alpha = 0.25f),
                ),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PerformanceFxPad(state: PlayRxState, actions: PlayRxActions) {
    Text("XY · Filter and delay", style = MaterialTheme.typography.titleMedium, color = TextMain)
    XyPad(state, actions)
    Text(
        "Filter: ${formatCutoff(state.masterFilterCutoffHz)} · Delay mix: ${(state.delayMix * 100).toInt()}%",
        style = MaterialTheme.typography.bodySmall, color = TextDim,
    )
}

@Composable
private fun DelayControls(state: PlayRxState, actions: PlayRxActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Delay", color = TextMain, modifier = Modifier.weight(1f))
        Switch(checked = state.delayOn, onCheckedChange = actions.onDelayChange)
    }
    if (state.delayOn) {
        Text("Division", color = TextMain)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (div in DelayDivision.values()) {
                val sel = state.delayDivisionBeats == div.beats
                Button(
                    onClick = { actions.onDelayDivision(div.beats) },
                    contentPadding = PaddingValues(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (sel) AccentAmber else DarkTab,
                        contentColor = if (sel) Color.Black else TextDim,
                    ),
                ) { Text(div.label, fontSize = 10.sp, maxLines = 1, softWrap = false) }
            }
        }
        Text("Mix: ${(state.delayMix * 100).toInt()}%", color = TextMain)
        Slider(
            value = state.delayMix,
            onValueChange = actions.onDelayMix,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
        )
        Text("Feedback: ${(state.delayFeedback * 100).toInt()}%", color = TextMain)
        Slider(
            value = state.delayFeedback,
            onValueChange = actions.onDelayFeedback,
            valueRange = 0f..0.95f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
        )
    }
}

private fun formatCutoff(hz: Float): String = when {
    hz <= 0f || hz >= 20000f -> "Off"
    hz >= 1000f -> "%.1f kHz".format(hz / 1000f)
    else -> "${hz.toInt()} Hz"
}

/** Slider 0..1 <-> cutoff Hz (log 200..18000); 0 = bypass. */
private fun filterSliderToHz(t: Float): Float =
    if (t <= 0.02f) 0f else (200f * kotlin.math.exp(t * ln(90f)))

private fun filterHzToSlider(hz: Float): Float =
    if (hz <= 0f) 0f else (ln(hz / 200f) / ln(90f)).coerceIn(0f, 1f)

/** EDIT filter slider: same log curve, but the top is 20000 Hz =
 * fully open (PadSample's default), shown as Off. */
private fun editFilterSliderToHz(t: Float): Float =
    if (t >= 0.98f) 20000f else (200f * kotlin.math.exp(t * ln(90f)))

private fun editFilterHzToSlider(hz: Float): Float =
    if (hz >= 20000f) 1f else (ln(hz / 200f) / ln(90f)).coerceIn(0f, 1f)

@Composable
private fun XyPad(state: PlayRxState, actions: PlayRxActions) {
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    val x = FxMath.cutoffToXy(state.masterFilterCutoffHz)
    val y = state.delayMix
    Canvas(
        modifier = Modifier.fillMaxWidth().height(112.dp)
            .onSizeChanged { padSize = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        if (padSize.width > 0 && padSize.height > 0) {
                            actions.onXy(
                                (offset.x / padSize.width).coerceIn(0f, 1f),
                                1f - (offset.y / padSize.height).coerceIn(0f, 1f),
                            )
                        }
                    },
                    onDrag = { change, _ ->
                        if (padSize.width > 0 && padSize.height > 0) {
                            actions.onXy(
                                (change.position.x / padSize.width).coerceIn(0f, 1f),
                                1f - (change.position.y / padSize.height).coerceIn(0f, 1f),
                            )
                        }
                    },
                )
            },
    ) {
        drawRect(color = DarkTab, size = size)
        val px = x * size.width
        val py = (1f - y) * size.height
        drawLine(AccentAmber, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
        drawLine(AccentAmber, Offset(0f, py), Offset(size.width, py), strokeWidth = 2f)
        drawCircle(color = AccentAmber, radius = 14f, center = Offset(px, py))
        drawCircle(color = Color.Black, radius = 6f, center = Offset(px, py))
    }
}

@Composable
private fun WaveformView(state: PlayRxState) {
    // EDIT waveform (2026-11-08): peak bars from the assigned
    // sample's raw frames, with white trim markers. Built-in synth
    // pads have no waveform to show.
    val peaks = state.samplePeaks
    Canvas(modifier = Modifier.fillMaxWidth().height(72.dp)) {
        drawRect(color = DarkTab, size = size)
        if (peaks.isNotEmpty()) {
            val barW = size.width / peaks.size
            for (i in peaks.indices) {
                val h = (peaks[i] * size.height).coerceAtLeast(2f)
                val top = (size.height - h) / 2f
                drawRect(
                    color = AccentAmber,
                    topLeft = Offset(i * barW + 1f, top),
                    size = Size((barW - 2f).coerceAtLeast(1f), h),
                )
            }
            val sx = state.sampleTrimStart * size.width
            val ex = state.sampleTrimEnd * size.width
            drawLine(Color.White, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 2f)
            drawLine(Color.White, Offset(ex, 0f), Offset(ex, size.height), strokeWidth = 2f)
        }
    }
}

@Composable
private fun ColumnFilterPanel(state: PlayRxState, actions: PlayRxActions) {
    Text(
        "One-pole low-pass per column. Slider left = bypass; right = 18 kHz.",
        style = MaterialTheme.typography.bodySmall, color = TextDim,
    )
    for (col in 0 until SampleBank.COLUMNS) {
        val hz = state.columnFilters[col]
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(SampleBank.COLUMN_NAMES[col], modifier = Modifier.width(52.dp), color = TextMain)
            Slider(
                value = filterHzToSlider(hz),
                onValueChange = { actions.onColumnFilter(col, filterSliderToHz(it)) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = columnColor(col),
                    activeTrackColor = columnColor(col),
                    inactiveTrackColor = columnColor(col).copy(alpha = 0.25f),
                ),
                modifier = Modifier.weight(1f),
            )
            Text(formatCutoff(hz), modifier = Modifier.width(64.dp), color = TextDim, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun BottomPanel(state: PlayRxState, actions: PlayRxActions, modifier: Modifier = Modifier) {
    // The side panel itself is a dark card, so the panel area reads
    // as one Remixlive-style lower panel, not as loose controls on
    // the background.
    Column(modifier = modifier.background(DarkPanel, RoundedCornerShape(16.dp)).padding(12.dp)) {
        when (state.selectedPanel) {
            "EDIT" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = actions.onEditToggle,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.editPattern) AccentAmber else DarkTab,
                            contentColor = if (state.editPattern) Color.Black else TextMain,
                        ),
                    ) {
                        Text(if (state.editPattern) "Audition pads" else "Select pads")
                    }
                }
                // Advanced sample engine (2026-11-01): these controls
                // only change the sound when a sample is assigned to
                // the selected pad; with the built-in synth they are
                // shown for the pad's future sample, not faked as live.
                Text(
                    "Sample: ${state.selectedPadSampleName ?: "Built-in synth (no sample assigned)"}",
                    style = MaterialTheme.typography.bodySmall, color = TextDim,
                )
                if (state.samplePeaks.isNotEmpty()) {
                    Text("Waveform", color = TextMain)
                    WaveformView(state)
                }
                PadEditPanel(state, actions)
                Text("Play mode", color = TextMain)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in listOf("LOOP", "ONE_SHOT", "GATE")) {
                        val sel = state.samplePlayMode == mode
                        Button(
                            onClick = { actions.onSamplePlayMode(mode) },
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (sel) AccentAmber else DarkTab,
                                contentColor = if (sel) Color.Black else TextDim,
                            ),
                        ) {
                            Text(mode, fontSize = 10.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Text("Transpose: ${state.sampleTranspose} semitones", color = TextMain)
                Slider(
                    value = state.sampleTranspose.toFloat(),
                    onValueChange = { actions.onSampleTranspose(it.toInt()) },
                    valueRange = -12f..12f, steps = 23,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val snap = state.sampleSnapToTempo
                    Button(
                        onClick = actions.onSampleSnapToggle,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (snap) AccentAmber else DarkTab,
                            contentColor = if (snap) Color.Black else TextMain,
                        ),
                    ) { Text(if (snap) "Snap: On" else "Snap: Off") }
                    val cut = state.sampleCutToGrid
                    Button(
                        onClick = actions.onSampleCutToggle,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (cut) AccentAmber else DarkTab,
                            contentColor = if (cut) Color.Black else TextMain,
                        ),
                    ) { Text(if (cut) "Cut: On" else "Cut: Off") }
                    val rev = state.sampleReverse
                    Button(
                        onClick = actions.onSampleReverseToggle,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (rev) AccentAmber else DarkTab,
                            contentColor = if (rev) Color.Black else TextMain,
                        ),
                    ) { Text(if (rev) "Reverse: On" else "Reverse") }
                }
                if (state.selectedPadSampleName != null) {
                    Text(
                        "Original BPM: ${state.sampleOriginalBpm?.let(::bpmText) ?: "Unknown"} — Snap uses this to match the project tempo.",
                        color = TextMain,
                    )
                    Slider(
                        value = (state.sampleOriginalBpm ?: state.bpm).coerceIn(30f, 260f),
                        onValueChange = { actions.onSampleOriginalBpm(it) },
                        valueRange = 30f..260f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    if (state.samplePlayMode == "LOOP" && state.sampleSnapToTempo && state.sampleOriginalBpm != null) {
                        FitLoopControl(state.sampleFitLoopToBars, true, actions.onFitLoopToBars)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = actions.onSampleDetectTempo,
                            colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                        ) { Text("Detect tempo") }
                        // One-tap octave correction: tempo detection
                        // is inherently ambiguous for half-time /
                        // double-time feels, so a wrong octave must
                        // not mean dragging the slider across the range.
                        Button(
                            onClick = { actions.onSampleOriginalBpm((state.sampleOriginalBpm ?: state.bpm) * 2f) },
                            colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                        ) { Text("×2") }
                        Button(
                            onClick = { actions.onSampleOriginalBpm((state.sampleOriginalBpm ?: state.bpm) / 2f) },
                            colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                        ) { Text("÷2") }
                        if (state.sampleTempoDetectResult != null) {
                            Text(state.sampleTempoDetectResult, style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.weight(1f))
                        }
                    }
                    Text("Original key: ${state.sampleOriginalKey?.let(::pitchName) ?: "Unknown"} — sets the source for project-key transposition.", color = TextMain)
                    Slider(
                        value = (state.sampleOriginalKey ?: state.projectKeyMidi).toFloat(),
                        onValueChange = { actions.onSampleOriginalKey(it.toInt()) },
                        valueRange = 0f..11f, steps = 10,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    SampleChordControl(state.sampleFollowsChord, state.followLiveChords, state.sampleOriginalKey,
                        true, actions.onSampleFollowChord)
                    if (!SampleBank.isDrumPad(state.selectedPad)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Follow project key", Modifier.weight(1f))
                            Switch(
                                checked = state.sampleFollowsProjectKey,
                                onCheckedChange = { actions.onSampleFollowKeyToggle() },
                            )
                        }
                    }
                    Text("Loop start: ${if (state.sampleQuantizeBeats == 0f) "Immediate" else if (state.sampleQuantizeBeats == 1f) "Next beat" else "Next bar"} — a loop tapped mid-bar waits for this boundary, so you never have to time the tap.", color = TextMain)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((label, q) in listOf("Off" to 0f, "Beat" to 1f, "Bar" to 4f)) {
                            val sel = state.sampleQuantizeBeats == q
                            Button(
                                onClick = { actions.onSampleQuantize(q) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (sel) AccentAmber else DarkTab,
                                    contentColor = if (sel) Color.Black else TextMain,
                                ),
                            ) { Text(label) }
                        }
                    }
                    // Waveform + Gain / Pan / Filter / Repeat / Trim
                    // (2026-11-08): the EDIT completeness slice. All
                    // of these re-render the pad's sample through the
                    // existing update path, so a change lands live on
                    // a playing loop via the voice swap.
                    Text("Gain: ${(state.sampleGain * 100).toInt()}%", color = TextMain)
                    Slider(
                        value = state.sampleGain,
                        onValueChange = actions.onSampleGain,
                        valueRange = 0f..2f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    Text("Pan: ${if (state.samplePan == 0f) "Centre" else if (state.samplePan < 0f) "Left ${(-state.samplePan * 100).toInt()}%" else "Right ${(state.samplePan * 100).toInt()}%"}", color = TextMain)
                    Slider(
                        value = state.samplePan,
                        onValueChange = actions.onSamplePan,
                        valueRange = -1f..1f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    Text("Filter: ${formatCutoff(state.sampleFilterHz)}", color = TextMain)
                    Slider(
                        value = editFilterHzToSlider(state.sampleFilterHz),
                        onValueChange = { actions.onSampleFilter(editFilterSliderToHz(it)) },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    if (state.samplePlayMode != "LOOP") {
                        Text("Repeat: ${state.sampleRepeat}x", color = TextMain)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { actions.onSampleRepeat((state.sampleRepeat - 1).coerceAtLeast(1)) },
                                colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                            ) { Text("−") }
                            Text("${state.sampleRepeat}x", color = TextMain, modifier = Modifier.weight(1f))
                            Button(
                                onClick = { actions.onSampleRepeat((state.sampleRepeat + 1).coerceAtMost(8)) },
                                colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                            ) { Text("+") }
                        }
                    }
                    Text("Trim: ${(state.sampleTrimStart * 100).toInt()}% – ${(state.sampleTrimEnd * 100).toInt()}%", color = TextMain)
                    Slider(
                        value = state.sampleTrimStart,
                        onValueChange = { actions.onSampleTrimStart(it.coerceIn(0f, state.sampleTrimEnd - 0.01f)) },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    Slider(
                        value = state.sampleTrimEnd,
                        onValueChange = { actions.onSampleTrimEnd(it.coerceIn(state.sampleTrimStart + 0.01f, 1f)) },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = actions.onSampleUnload,
                            colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = Color(0xFFFF6B6B)),
                        ) { Text("Unload") }
                        Button(
                            onClick = actions.onSampleReplace,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                        ) { Text("Replace…") }
                    }
                }
                Text(
                    "Snap = tempo-stretch to project BPM, pitch kept. " +
                        "Cut = start/end snap to the 16th grid at project BPM. " +
                        "Follow project key transposes melodic samples with a source key.",
                    style = MaterialTheme.typography.bodySmall, color = TextDim,
                )
            }
            "FX" -> {
                FxPanel(state, actions)
            }
            "SAMPLES" -> SamplesPanel(state, actions)
            else -> {
                // MIXER: inner tabs Volumes / Eq Filter (2026-11-02
                // Volumes; 2026-11-08 Eq Filter = per-column one-pole
                // low-pass). Tempo, project key and master volume live
                // in the Project settings menu (top bar), not here.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tab in listOf("Volumes", "Eq Filter")) {
                        val sel = state.mixerTab == tab
                        Button(
                            onClick = { actions.onMixerTab(tab) },
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (sel) AccentAmber else DarkTab,
                                contentColor = if (sel) Color.Black else TextDim,
                            ),
                        ) { Text(tab, fontSize = 11.sp, maxLines = 1, softWrap = false) }
                    }
                }
                if (state.mixerTab == "Eq Filter") {
                    ColumnFilterPanel(state, actions)
                } else {
                    ColumnMixer(state, actions)
                }
            }
        }
    }
}

@Composable
private fun PadEditPanel(state: PlayRxState, actions: PlayRxActions) {
    val pad = state.selectedPad
    val type = if (SampleBank.isLoopPad(pad)) "Loop" else "One-shot"
    val col = columnColor(SampleBank.columnOf(pad))
    Column {
        Text(
            "${SampleBank.PAD_NAMES[pad]} · $type",
            style = MaterialTheme.typography.bodySmall, color = TextDim,
        )
        Text("Pad volume: ${(state.padVolumes[pad] * 100).toInt()}%", color = TextMain)
        Slider(
            value = state.padVolumes[pad],
            onValueChange = { actions.onPadVolume(pad, it) },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = col, activeTrackColor = col, inactiveTrackColor = col.copy(alpha = 0.25f)),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val muted = state.padMuted[pad]
            Button(
                onClick = { actions.onPadMuteToggle(pad) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (muted) Color.White else DarkTab,
                    contentColor = if (muted) Color.Black else TextMain,
                ),
            ) {
                Text(if (muted) "Muted" else "Mute")
            }
            val solo = state.padSolo[pad]
            Button(
                onClick = { actions.onPadSoloToggle(pad) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (solo) AccentAmber else DarkTab,
                    contentColor = if (solo) Color.Black else TextMain,
                ),
            ) {
                Text(if (solo) "Soloed" else "Solo")
            }
        }
    }
}

@Composable
internal fun ScaleKeyboardView(state: PlayRxState, actions: PlayRxActions, modifier: Modifier = Modifier) {
    // Scale Keyboard (2026-11-08): the expandable keyboard at the
    // bottom of Drum View. Root follows the project key, so the keys
    // are always in key; scale flavour and octave are the player's
    // choice. Notes play live over the loops, and with ● Rec on in
    // SEQ they quantize into the sequence with their pitch.
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Scale keyboard — root ${pitchName(state.projectKeyMidi)} (project key)",
            color = TextMain,
        )
        val notes = ScaleKeyboard.notes(state.projectKeyMidi, state.scaleName, state.scaleOctave)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val octaveSize = ScaleKeyboard.intervals(state.scaleName).size
            val capacity = ((maxWidth + 4.dp) / 52.dp).toInt().coerceAtLeast(1)
            val columns = when {
                capacity >= notes.size -> notes.size
                capacity >= octaveSize -> octaveSize
                else -> capacity
            }.coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in notes.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((midi, name) in row) {
                            val root = midi % 12 == state.projectKeyMidi
                            Button(
                                onClick = { actions.onScaleNote(midi) },
                                modifier = Modifier.weight(1f).height(56.dp),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(2.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (root) PlayingTeal else TextMain,
                                    contentColor = DarkBg,
                                ),
                            ) { Text(name, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        }
                        repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            for (scale in ScaleKeyboard.SCALES) {
                val sel = state.scaleName == scale
                Button(
                    onClick = { actions.onScaleSelect(scale) },
                    contentPadding = PaddingValues(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (sel) AccentAmber else DarkTab,
                        contentColor = if (sel) Color.Black else TextMain,
                    ),
                ) { Text(scale, fontSize = 11.sp, maxLines = 1, softWrap = false) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { actions.onScaleOctave(-1) },
                colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
            ) { Text("Oct −") }
            Text(
                "Octave ${state.scaleOctave}", color = TextMain,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { actions.onScaleOctave(1) },
                colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
            ) { Text("Oct +") }
        }

    }
}

@Composable
private fun SequencerRow(state: PlayRxState, actions: PlayRxActions) {
    Text(
        "Sequencer — ${SampleBank.PAD_NAMES[state.selectedPad]} (tap Edit pattern, pick a drum pad, then toggle steps)",
        style = MaterialTheme.typography.bodySmall, color = TextDim,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        for (step in 0 until 16) {
            val on = state.steps[state.selectedPad][step]
            val isCurrent = state.currentStep == step && state.isPlaying
            // Same pad read as the grid: off = pale/dim, on = filled,
            // current + on = filled + dark outline.
            Button(
                onClick = { actions.onStepToggle(state.selectedPad, step) },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(0.dp),
                border = when {
                    isCurrent && on -> BorderStroke(2.dp, Color.Black)
                    isCurrent -> BorderStroke(2.dp, Color.White)
                    on -> BorderStroke(1.dp, Color.Black.copy(alpha = 0.35f))
                    else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = when {
                        on -> PlayingTeal
                        else -> DarkTab
                    },
                    contentColor = if (on) Color.Black else TextDim,
                ),
                modifier = Modifier.weight(1f),
            ) {
                Text((step + 1).toString(), fontSize = 9.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun SeqView(state: PlayRxState, actions: PlayRxActions) {
    var page by rememberSaveable(state.selectedSequenceId) { mutableStateOf(0) }
    val bar = page.coerceIn(0, state.sequenceBars - 1)
    // SEQ for real (2026-11-08): the sequence list + step editor.
    // List on top (tap to select, Delete removes), general controls
    // (Loop / One shot, Gain), pad chips for the sounds in the
    // sequence, the 16-step row for the selected pad, and the
    // per-step detail strip (Velocity / Offset / Duration / Roll /
    // Pitch) for the tapped step.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Sequences", style = MaterialTheme.typography.titleMedium, color = TextMain,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = actions.onRecordingToggle,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isRecording) Color(0xFFD32F2F) else DarkTab,
                    contentColor = if (state.isRecording) Color.White else TextMain,
                ),
            ) { Text(if (state.isRecording) "● Recording" else "● Rec") }
            Button(
                onClick = actions.onSequenceNew,
                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
            ) { Text("+ New") }
        }
        if (state.isRecording) {
            Text("LOOP and DRUM taps record into this sequence.", style = MaterialTheme.typography.bodySmall, color = TextDim)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 640.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.width(244.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SequenceListControls(state, actions)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SequenceSteps(state, actions, bar) { page = it }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SequenceListControls(state, actions)
                    SequenceSteps(state, actions, bar) { page = it }
                }
            }
        }
    }
    if (state.selectedStep in 0 until state.sequenceBars * 16) StepEditor(state, actions)
}

@Composable
private fun SequenceListControls(state: PlayRxState, actions: PlayRxActions) {
    for ((id, name, count) in state.sequences) {
        val sel = id == state.selectedSequenceId
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { actions.onSequenceSelect(id) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (sel) AccentAmber else DarkTab,
                    contentColor = if (sel) Color.Black else TextMain,
                ),
                modifier = Modifier.weight(1f),
            ) { Text("$name  •  $count steps", maxLines = 1) }
            Button(
                onClick = { actions.onSequenceDelete(id) },
                contentPadding = PaddingValues(4.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = Color(0xFFFF6B6B)),
            ) { Text("Delete") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = actions.onSequenceLoopToggle,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.selectedSequenceLoop) AccentAmber else DarkTab,
                contentColor = if (state.selectedSequenceLoop) Color.Black else TextMain,
            ),
        ) { Text(if (state.selectedSequenceLoop) "Loop" else "One shot") }
        Text(
            "Gain: ${(state.selectedSequenceGain * 100).toInt()}%",
            color = TextMain, fontSize = 12.sp,
        )
        Slider(
            value = state.selectedSequenceGain,
            onValueChange = actions.onSequenceGain,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SequenceSteps(state: PlayRxState, actions: PlayRxActions, bar: Int, selectPage: (Int) -> Unit) {
    val visibleSteps = bar * 16 until (bar + 1) * 16
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Sound: ${SampleBank.PAD_NAMES[state.selectedPad]}" + if (state.sequenceBars > 1) " · Bar ${bar + 1}" else "",
            style = MaterialTheme.typography.bodySmall, color = TextDim,
            modifier = Modifier.weight(1f),
        )
        Box {
            var choosingStep by remember { mutableStateOf(false) }
            ConsoleButton("Edit step…") { choosingStep = true }
            DropdownMenu(expanded = choosingStep, onDismissRequest = { choosingStep = false }) {
                for (step in visibleSteps) {
                    val on = state.steps[state.selectedPad][step]
                    DropdownMenuItem(
                        text = { Text("Step ${step + 1} · ${if (on) "On" else "Off"}") },
                        onClick = {
                            choosingStep = false
                            actions.onStepSelect(step)
                        },
                    )
                }
            }
        }
    }
    val padsWithSteps = (listOf(state.selectedPad) +
        state.steps.indices.filter { pad -> state.steps[pad].any { it } })
        .distinct().sorted()
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
        for (pad in padsWithSteps) {
            val sel = pad == state.selectedPad
            Button(
                onClick = { actions.onPadSelect(pad) },
                contentPadding = PaddingValues(4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (sel) Color.White else DarkTab,
                    contentColor = if (sel) Color.Black else TextDim,
                ),
            ) { Text(SampleBank.PAD_NAMES[pad], fontSize = 10.sp, maxLines = 1, softWrap = false) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 760.dp) 16 else 8
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            visibleSteps.chunked(columns).forEach { steps ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (step in steps) {
                        val on = state.steps[state.selectedPad][step]
                        val current = state.currentStep == step && state.isPlaying
                        Button(
                            onClick = { actions.onStepToggle(state.selectedPad, step) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(0.dp),
                            border = BorderStroke(
                                1.dp, if (current) AccentAmber else Color.White.copy(alpha = 0.15f),
                            ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (on) PlayingTeal else DarkTab,
                                contentColor = if (on) Color.Black else TextDim,
                            ),
                            modifier = Modifier.weight(1f).semantics { stateDescription = if (on) "On" else "Off" },
                        ) {
                            Text((step + 1).toString(), fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConsoleButton("− Bar", enabled = state.sequenceBars > 1) {
            actions.onSequenceResize(state.sequenceBars - 1)
        }
        for (index in 0 until state.sequenceBars) {
            ChoiceButton("Bar ${index + 1}", index == bar) { selectPage(index) }
        }
        ConsoleButton("+ Bar", enabled = state.sequenceBars < 8) {
            actions.onSequenceResize(state.sequenceBars + 1)
            selectPage(state.sequenceBars)
        }
        ConsoleButton("Copy pattern", onClick = actions.onSequenceCopy)
    }
}

@Composable
private fun StepEditor(state: PlayRxState, actions: PlayRxActions) {
    val step = state.selectedStep
    val dismiss = { actions.onStepSelect(-1) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Step ${step + 1} · ${SampleBank.PAD_NAMES[state.selectedPad]}") },
        confirmButton = { TextButton(onClick = dismiss) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hit", Modifier.weight(1f))
                    Switch(
                        checked = state.steps[state.selectedPad][step],
                        onCheckedChange = { actions.onStepToggle(state.selectedPad, step) },
                    )
                }
                Text("Velocity: ${(state.stepVelocity * 100).toInt()}%", color = TextMain)
                Slider(
                    value = state.stepVelocity, onValueChange = actions.onStepCellVelocity, valueRange = 0.05f..1f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                )
                Text("Offset: ${"%.2f".format(state.stepOffset)} beats (early ← → late)", color = TextMain)
                Slider(
                    value = state.stepOffset, onValueChange = actions.onStepCellOffset, valueRange = -0.25f..0.25f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                )
                Text("Duration: ${"%.2f".format(state.stepDuration)} beats", color = TextMain)
                Slider(
                    value = state.stepDuration, onValueChange = actions.onStepCellDuration, valueRange = 0.0625f..1f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Roll:", color = TextMain)
                    for (roll in listOf(1, 2, 4)) {
                        val sel = state.stepRoll == roll
                        Button(
                            onClick = { actions.onStepCellRoll(roll) },
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (sel) AccentAmber else DarkTab,
                                contentColor = if (sel) Color.Black else TextMain,
                            ),
                        ) { Text("x$roll") }
                    }
                }
                Text("Pitch: ${state.stepPitch} semitones (synth pads; imported samples keep their own transpose)", color = TextMain)
                Slider(
                    value = state.stepPitch.toFloat(), onValueChange = { actions.onStepCellPitch(it.toInt()) },
                    valueRange = -12f..12f, steps = 23,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber, inactiveTrackColor = DarkTab),
                )
            }
        },
    )
}

@Composable
internal fun SongView(state: PlayRxState, actions: PlayRxActions) {
    // SONG for real (2026-11-08): a timeline, not a grid. Bars
    // across the top, the 8 instrument columns as tracks down the
    // left, clips placed on it. Tap an empty cell to place the
    // selected pad as a 1-bar clip; tap a clip to edit it (move,
    // grow/shrink, duplicate, split, delete). The amber outline is
    // the playhead bar while the transport runs in SONG.
    val cellWidth = when (state.songVisibleBars) {
        4 -> 72.dp
        8 -> 48.dp
        else -> 28.dp
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Song — timeline", style = MaterialTheme.typography.titleMedium, color = TextMain,
                modifier = Modifier.weight(1f),
            )
            for (zoom in listOf(4, 8, 16)) {
                val sel = state.songVisibleBars == zoom
                Button(
                    onClick = { actions.onSongZoom(zoom) },
                    contentPadding = PaddingValues(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (sel) AccentAmber else DarkTab,
                        contentColor = if (sel) Color.Black else TextMain,
                    ),
                ) { Text("$zoom bars", fontSize = 10.sp, maxLines = 1, softWrap = false) }
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ConsoleButton("Undo", enabled = state.canUndoSong, onClick = actions.onSongUndo)
            ConsoleButton("Redo", enabled = state.canRedoSong, onClick = actions.onSongRedo)
            ConsoleButton("Export mix", enabled = !state.exportingSong) { actions.onExportSong(false) }
            ConsoleButton("Export stems", enabled = !state.exportingSong) { actions.onExportSong(true) }
        }
        state.songExportMessage?.let { Text(it, color = TextDim, style = MaterialTheme.typography.bodySmall) }
        Text(
            "Tap an empty cell to place ${SampleBank.PAD_NAMES[state.selectedPad]} as a 1-bar clip. " +
                "Tap a clip to edit it. Clips play when the transport runs in SONG.",
            style = MaterialTheme.typography.bodySmall, color = TextDim,
        )
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(modifier = Modifier.width(52.dp))
                for (bar in 1..state.songLengthBars) {
                    Box(
                        modifier = Modifier.width(cellWidth),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$bar",
                            color = if (bar == state.songBar && state.isPlaying) AccentAmber else TextDim,
                            fontSize = 10.sp, fontWeight = if (bar == state.songBar && state.isPlaying) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            for (track in 0 until SampleBank.COLUMNS) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        SampleBank.COLUMN_NAMES[track],
                        modifier = Modifier.width(52.dp),
                        color = columnColor(track), fontSize = 11.sp, maxLines = 1,
                    )
                    var bar = 1
                    while (bar <= state.songLengthBars) {
                        val clip = state.songClips.firstOrNull { it.track == track && it.startBar == bar }
                        if (clip != null) {
                            val sel = clip.id == state.selectedClipId
                            Button(
                                onClick = { actions.onSongClipSelect(clip.id) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(2.dp),
                                border = if (sel) BorderStroke(2.dp, AccentAmber) else BorderStroke(1.dp, Color.Black.copy(alpha = 0.35f)),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = columnColor(track),
                                    contentColor = if (track == 2) Color.Black else Color.White,
                                ),
                                modifier = Modifier.width(cellWidth * clip.lengthBars).height(36.dp),
                            ) {
                                Text(SampleBank.PAD_NAMES[clip.pad], fontSize = 9.sp, maxLines = 1, softWrap = false)
                            }
                            bar += clip.lengthBars
                        } else {
                            val cellBar = bar
                            val isPlayhead = cellBar == state.songBar && state.isPlaying
                            Button(
                                onClick = { actions.onSongClipPlace(track, cellBar) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(0.dp),
                                border = if (isPlayhead) BorderStroke(2.dp, AccentAmber) else BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                                colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextDim),
                                modifier = Modifier.width(cellWidth).height(36.dp).semantics {
                                    contentDescription = "${SampleBank.COLUMN_NAMES[track]}, bar $cellBar"
                                },
                            ) { Text("", fontSize = 9.sp) }
                            bar += 1
                        }
                    }
                }
            }
        }
        val clip = state.songClips.firstOrNull { it.id == state.selectedClipId }
        if (clip != null) {
            Text(
                "Clip: ${SampleBank.PAD_NAMES[clip.pad]} — ${SampleBank.COLUMN_NAMES[clip.track]}, " +
                    "bar ${clip.startBar}, ${clip.lengthBars} bar(s)",
                color = TextMain,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { actions.onSongClipMove(-1) },
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                ) { Text("← Move") }
                Button(
                    onClick = { actions.onSongClipMove(1) },
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                ) { Text("Move →") }
                Button(
                    onClick = { actions.onSongClipLength(-1) },
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                ) { Text("− Bar") }
                Button(
                    onClick = { actions.onSongClipLength(1) },
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                ) { Text("+ Bar") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = actions.onSongClipDuplicate,
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                ) { Text("Duplicate") }
                Button(
                    onClick = actions.onSongClipSplit,
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
                ) { Text("Split") }
                Button(
                    onClick = actions.onSongClipDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = Color(0xFFFF6B6B)),
                ) { Text("Delete") }
            }
        } else {
            Text(
                "No clip selected.",
                style = MaterialTheme.typography.bodySmall, color = TextDim,
            )
        }
    }
}

package com.playrx.live.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playrx.live.audio.PlayMode
import com.playrx.live.audio.SampleBank
import kotlin.math.roundToInt

private val Workspaces = listOf("LOOP", "SEQ", "DRUM", "SONG")
private val Tools = listOf("EDIT" to "Edit", "MIXER" to "Mixer", "FX" to "FX", "SAMPLES" to "Samples")
internal val ControlShape = RoundedCornerShape(9.dp)
private const val PADS_PER_BANK = 16
private val StarterLoopPad = SampleBank.PAD_NAMES.indexOf("Pad 1")

internal val PadBanks = (0 until SampleBank.PAD_COUNT).chunked(PADS_PER_BANK)

internal enum class PadInput { SELECT, ONE_SHOT, HOLD, TRIGGER }

internal fun PlayRxState.padInput(pad: Int): PadInput = when {
    editPattern || selectedPanel == "SAMPLES" -> PadInput.SELECT
    selectedTab == "DRUM" -> PadInput.ONE_SHOT
    pad in gatePads -> PadInput.HOLD
    else -> PadInput.TRIGGER
}

@Composable
internal fun PerformanceConsole(state: PlayRxState, actions: PlayRxActions, isLandscape: Boolean) {
    if (state.showSync) SyncDialog(state, actions)
    else if (state.showMidiSetup) MidiSetupDialog(state, actions)
    if (state.showProjects && state.sampleSetup == null) {
        ProjectsOverlay(state, actions)
        return
    }
    WithBeatCounters(state) { ConsoleSurface(state, actions, isLandscape) }
}

@Composable
private fun ConsoleSurface(state: PlayRxState, actions: PlayRxActions, isLandscape: Boolean) {
    Column(Modifier.fillMaxSize()) {
        ConsoleHeader(state, actions)
        HorizontalDivider(color = DarkTab)

        state.queuedProjectName?.let { name ->
            Row(
                Modifier.fillMaxWidth().background(DarkPanel).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Next project · $name", Modifier.weight(1f), color = PlayingTeal, fontSize = 12.sp)
                ConsoleButton("Cancel cue", onClick = actions.onCancelQueuedProject)
            }
        }
        state.savedTake?.let { SavedTakeBar(it, state.audioPreviewId == it, actions) }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val setup = state.sampleSetup
            val sample = setup?.let { pending -> state.samples.firstOrNull { it.id == pending.sampleId } }
            when {
                setup != null && sample != null -> SampleSetupScreen(state, actions, setup, sample)
                state.showProjectSettings -> ProjectSettingsOverlay(state, actions)
                state.showScenes -> ScenePanel(state, actions)
                else -> ConsoleWorkspace(state, actions, isLandscape)
            }
        }

        HorizontalDivider(color = DarkTab)
        Row(
            modifier = Modifier.fillMaxWidth().background(DarkPanel).padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1.3f).clickable(role = Role.Button, onClickLabel = "Projects") {
                    actions.onProjectsToggle()
                },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    state.activeProjectName ?: "Untitled",
                    modifier = Modifier.weight(1f, fill = false),
                    color = TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                )
                Text(if (state.projectHasChanges) "Unsaved" else "Saved", color = TextDim, fontSize = 11.sp, maxLines = 1)
            }
            Text(
                state.midiStatus,
                color = TextDim,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "MIDI setup", onClick = actions.onMidiSetupToggle),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                state.chordText,
                color = if (state.chordText == "No chord") TextDim else PlayingTeal,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.background(DarkBg, ControlShape).padding(horizontal = 8.dp, vertical = 3.dp).widthIn(max = 124.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SavedTakeBar(file: String, playing: Boolean, actions: PlayRxActions) {
    Row(
        Modifier.fillMaxWidth().background(DarkPanel).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val archive = file.endsWith(".zip")
        Text(if (archive) "Saved stems" else "Saved stereo WAV", color = PlayingTeal, modifier = Modifier.weight(1f), fontSize = 12.sp)
        if (!archive) ConsoleButton(if (playing) "Stop take" else "Play take") { actions.onRecordingPreview(file) }
        ConsoleButton("Share") { actions.onRecordingShare(file) }
        ConsoleButton("Dismiss take") { actions.onDismissSavedTake() }
    }
}

@Composable
private fun ConsoleHeader(state: PlayRxState, actions: PlayRxActions) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(DarkPanel).padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        val transportWidth = (maxWidth * 0.48f).coerceIn(336.dp, 440.dp)
        val showTitle = maxWidth >= 960.dp
        if (maxWidth >= 600.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showTitle) {
                    Text("PlayRX", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                TransportControls(state, actions, Modifier.width(transportWidth))
                WorkspaceTabs(state, actions, Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TransportControls(state, actions, Modifier.fillMaxWidth())
                WorkspaceTabs(state, actions, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun WorkspaceTabs(state: PlayRxState, actions: PlayRxActions, modifier: Modifier) {
    val counters = LocalCounters.current
    Row(modifier.background(DarkBg, ControlShape).padding(horizontal = 2.dp)) {
        for (tab in Workspaces) {
            val active = state.selectedTab == tab
            Box(
                Modifier.weight(1f).height(40.dp)
                    .clickable(role = Role.Tab) { actions.onTabSelect(tab) }
                    .semantics { selected = active },
                contentAlignment = Alignment.Center,
            ) {
                val counter = when (tab) {
                    "LOOP" -> counters.loop
                    "SEQ" -> counters.sequence
                    "DRUM" -> counters.drums
                    else -> counters.song
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CounterRing(counter, if (active) PlayingTeal else TextDim, Modifier.size(18.dp), small = true)
                    Text(tab, color = if (active) TextMain else TextDim, fontSize = 11.sp, maxLines = 1,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
                if (active) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.55f)
                    .height(3.dp).background(PlayingTeal, CircleShape))
            }
        }
    }
}

@Composable
private fun TransportControls(state: PlayRxState, actions: PlayRxActions, modifier: Modifier) {
    Row(
        modifier = modifier.height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConsoleButton(
            if (state.isPlaying) "Pause" else "Play",
            Modifier.width(60.dp),
            highlighted = state.isPlaying,
            onClick = actions.onPlayToggle,
        )
        ConsoleButton("Stop", Modifier.width(56.dp), onClick = actions.onStop)
        TempoControl(state, Modifier.weight(1f), onClick = actions.onProjectSettingsToggle)
        RecordControl(state, actions)
        ConsoleMenu(state, actions)
    }
}

@Composable
private fun TempoControl(state: PlayRxState, modifier: Modifier, onClick: () -> Unit) {
    val displayTempo = state.clockTempo ?: state.bpm
    val bpm = displayTempo.roundToInt()
    Button(
        onClick = onClick,
        shape = ControlShape,
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
        colors = ButtonDefaults.buttonColors(containerColor = DarkTab, contentColor = TextMain),
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = "Tempo and project settings"
            stateDescription = "${bpmText(displayTempo)} beats per minute, bar ${state.transportBar}, beat ${state.transportBeat}"
        },
    ) {
        BoxWithConstraints(Modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            val tempoColumn = 29.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            if (maxWidth >= 31.dp + tempoColumn) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.width(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        BeatRing(state, Modifier.size(25.dp))
                        Text(
                            "Bar ${state.transportBar}",
                            color = TextDim,
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(bpm.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("BPM", color = TextDim, fontSize = 8.sp, lineHeight = 10.sp, maxLines = 1)
                    }
                }
            } else {
                val diameter = minOf(maxWidth, 23.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BeatRing(state, Modifier.size(diameter))
                    Text(
                        "$bpm BPM",
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BeatRing(state: PlayRxState, modifier: Modifier) {
    val progress = state.barProgress.coerceIn(0f, 1f)
    val indicator = if (state.isPlaying) PlayingTeal else TextDim
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = 2.dp.toPx()
            val inset = strokeWidth / 2f
            val diameter = (size.minDimension - strokeWidth).coerceAtLeast(0f)
            drawCircle(TextDim.copy(alpha = 0.3f), radius = diameter / 2f, style = Stroke(strokeWidth))
            drawArc(
                color = indicator,
                startAngle = -90f,
                sweepAngle = (progress * 360f).coerceAtLeast(2f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(diameter, diameter),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        Text(
            state.transportBeat.toString(),
            color = if (state.isPlaying) TextMain else TextDim,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun RecordControl(state: PlayRxState, actions: PlayRxActions) {
    var expanded by remember { mutableStateOf(false) }
    val label = when {
        state.masterExportInProgress -> "Saving…"
        state.masterCaptureFull && state.recordMode == "MASTER" -> "Save take"
        state.masterRecording -> "Master rec"
        state.recordMode == "MASTER" -> "Retry save"
        state.recordMode == "DRUMS" -> "Drum rec"
        state.recordMode == "SONG" -> "Song rec"
        else -> "Rec"
    }
    Box {
        ConsoleButton(
            label,
            Modifier.width(88.dp),
            highlighted = state.masterRecording || state.recordMode == "DRUMS" || state.recordMode == "SONG",
            enabled = !state.masterExportInProgress,
            highlightColor = Color(0xFFFF9A98),
        ) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for ((mode, label) in listOf(
                "OFF" to if (state.recordMode == "MASTER") "Stop and save WAV" else "Recording off",
                "MASTER" to "Master audio · WAV",
                "DRUMS" to "Drums and sounds · Sequence",
                "SONG" to "Song · Timeline",
            )) {
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        actions.onRecordMode(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun ConsoleMenu(state: PlayRxState, actions: PlayRxActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ConsoleButton("Menu", Modifier.width(58.dp)) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Projects") }, onClick = {
                expanded = false
                if (!state.showProjects) actions.onProjectsToggle()
            })
            DropdownMenuItem(text = { Text("Scenes") }, onClick = {
                expanded = false
                if (!state.showScenes) actions.onScenesToggle()
            })
            DropdownMenuItem(text = { Text("Connect MIDI") }, onClick = {
                expanded = false
                actions.onConnectMidi()
            })
        }
    }
}

@Composable
internal fun ConsoleButton(
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    highlightColor: Color = PlayingTeal,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ControlShape,
        contentPadding = PaddingValues(horizontal = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (highlighted) highlightColor else DarkTab,
            contentColor = if (highlighted) DarkBg else TextMain,
        ),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ChoiceButton(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ControlShape,
        contentPadding = PaddingValues(horizontal = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) Color(0xFF314B58) else DarkTab,
            contentColor = if (active) PlayingTeal else TextDim,
        ),
        modifier = modifier.heightIn(min = 48.dp).semantics { selected = active },
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ConsoleWorkspace(state: PlayRxState, actions: PlayRxActions, isLandscape: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(5.dp)) {
        val panel = state.selectedPanel
        val toolWidth = if (panel == "EDIT") (maxWidth * 0.38f).coerceIn(274.dp, 480.dp)
            else (maxWidth * 0.35f).coerceIn(282.dp, 416.dp)
        val splitTools = state.selectedTab == "LOOP" &&
            ((panel == "EDIT" && maxWidth >= 690.dp) || (panel == "SAMPLES" && maxWidth >= 740.dp))
        if (isLandscape && maxWidth >= 560.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (panel == null) {
                    WorkspaceContent(state, actions, isLandscape, Modifier.weight(1f))
                } else if (splitTools) {
                    WorkspaceContent(state, actions, isLandscape, Modifier.weight(1f))
                    ToolPane(state, actions, panel, Modifier.width(toolWidth), showGridMode = true)
                } else {
                    ToolPane(state, actions, panel, Modifier.weight(1f))
                }
                Column(Modifier.width(48.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceAround) {
                    ToolButtons(state, actions, { Modifier.fillMaxWidth().weight(1f, fill = false) })
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (panel == null) {
                    WorkspaceContent(state, actions, isLandscape, Modifier.weight(1f))
                } else {
                    ToolPane(state, actions, panel, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToolButtons(state, actions, { Modifier.weight(1f) })
                }
            }
        }
    }
}

@Composable
private fun ToolButtons(state: PlayRxState, actions: PlayRxActions, buttonModifier: () -> Modifier) {
    for ((panel, label) in Tools) {
        val open = state.selectedPanel == panel
        Box(
            buttonModifier().height(48.dp).clip(ControlShape)
                .background(if (open) PlayingTeal else DarkTab)
                .clickable(role = Role.Button) { actions.onPanelSelect(if (open) null else panel) }
                .semantics {
                    contentDescription = label
                    selected = open
                },
            contentAlignment = Alignment.Center,
        ) {
            ToolIcon(panel, if (open) DarkBg else TextMain)
        }
    }
}

@Composable
private fun ToolPane(state: PlayRxState, actions: PlayRxActions, panel: String, modifier: Modifier, showGridMode: Boolean = false) {
    Column(
        modifier = modifier.fillMaxHeight().fillMaxWidth().clip(ControlShape).background(DarkPanel),
    ) {
        if (panel == "EDIT") {
            PadEditor(state, actions, showGridMode)
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                Tools.firstOrNull { it.first == panel }?.second ?: panel,
                modifier = Modifier.weight(1f),
                color = TextMain,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            if (panel == "SAMPLES") {
                PadSelector(state, state.selectedPad, prefix = "Pad: ", onSelect = actions.onPadSelect)
            }
            ConsoleButton("Close") { actions.onPanelSelect(null) }
        }
        HorizontalDivider(color = DarkTab)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (panel == "SAMPLES") {
                Box(Modifier.padding(horizontal = 12.dp)) { SampleImportFeedback(state) }
            }
            BottomPanel(state, actions, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun PadSelector(state: PlayRxState, pad: Int, prefix: String = "", enabled: Boolean = true, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ConsoleButton(prefix + state.padNames[pad], Modifier.widthIn(max = 124.dp), enabled = enabled) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SampleBank.PAD_NAMES.indices.forEach { pad ->
                val name = state.padNames[pad]
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    expanded = false
                    onSelect(pad)
                })
            }
        }
    }
}

@Composable
private fun WorkspaceContent(state: PlayRxState, actions: PlayRxActions, isLandscape: Boolean, modifier: Modifier) {
    when (state.selectedTab) {
        "LOOP" -> BoxWithConstraints(modifier.fillMaxSize()) {
            val fullGrid = maxWidth >= when {
                isLandscape && state.selectedPanel == "EDIT" -> 350.dp
                isLandscape -> 440.dp
                else -> 600.dp
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val sequenceHasHits = state.sequences.any { it.first == state.selectedSequenceId && it.third > 0 }
                if (state.isPlaying && state.activeLoops.isEmpty() && state.heldGatePads.isEmpty() && !sequenceHasHits) {
                    Text("No clips playing", color = TextDim, fontSize = 12.sp)
                }
                if (state.showStartupCue && state.selectedPanel == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OpenStarterButton(state, actions, demo = true)
                        ConsoleButton("Try ${state.padNames[StarterLoopPad]}", highlighted = true) { actions.onPadClick(StarterLoopPad) }
                        OpenStarterButton(state, actions)
                        ConsoleButton("Hide hint", onClick = actions.onDismissStartupCue)
                    }
                }
                if (state.liveScenes.isNotEmpty()) SceneLaunchBar(state, actions)
                if (!fullGrid) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BankButtons(state.loopBank, actions.onLoopBankSelect)
                    }
                }
                val pads = if (fullGrid) SampleBank.PAD_NAMES.indices.toList() else PadBanks[state.loopBank]
                PerformanceGrid(state, actions, pads, if (fullGrid) 8 else 4, Modifier.weight(1f))
            }
        }
        "DRUM" -> DrumWorkspace(state, actions, modifier)
        else -> Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp)) {
            if (state.selectedTab == "SEQ") SeqView(state, actions)
            else SongView(state, actions)
        }
    }
}

@Composable
private fun DrumWorkspace(state: PlayRxState, actions: PlayRxActions, modifier: Modifier) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ChoiceButton("Pads", !state.drumKeys, Modifier.width(58.dp)) { actions.onDrumKeysChange(false) }
            ChoiceButton("Keys", state.drumKeys, Modifier.width(58.dp)) { actions.onDrumKeysChange(true) }
            if (!state.drumKeys) {
                Box(Modifier.weight(1f))
                BankButtons(state.drumBank, actions.onDrumBankSelect)
            }
        }
        if (state.drumKeys) {
            ScaleKeyboardView(state, actions, Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(4.dp))
        } else {
            PerformanceGrid(state, actions, PadBanks[state.drumBank], 4, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BankButtons(current: Int, onSelect: (Int) -> Unit) {
    PadBanks.indices.forEach { bank ->
        val letter = 'A' + bank
        ChoiceButton(
            "$letter",
            current == bank,
            Modifier.width(48.dp).semantics { contentDescription = "Bank $letter" },
        ) { onSelect(bank) }
    }
}

@Composable
private fun PerformanceGrid(
    state: PlayRxState,
    actions: PlayRxActions,
    pads: List<Int>,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val gap = 4.dp
        val rows = (pads.size + columns - 1) / columns
        val minimumHeight = if (columns == 8) 36.dp else 48.dp
        val padHeight = ((maxHeight - gap * (rows - 1)) / rows).coerceAtLeast(minimumHeight)
        val padWidth = (maxWidth - gap * (columns - 1)) / columns
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val editing = state.selectedPanel == "EDIT" && columns == 8
        val stack = editing || (padWidth < 105.dp * fontScale && padHeight >= 64.dp * fontScale)
        val terse = editing || (!stack && (padWidth < 93.dp * fontScale || padHeight < 33.dp * fontScale))
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(pads, key = { it }) { pad ->
                PerformancePad(state, actions, pad, columns == 8, stack, terse, Modifier.height(padHeight))
            }
        }
    }
}

@Composable
private fun PerformancePad(
    state: PlayRxState,
    actions: PlayRxActions,
    pad: Int,
    compact: Boolean,
    stack: Boolean,
    terse: Boolean,
    modifier: Modifier,
) {
    val input = state.padInput(pad)
    val currentActions by rememberUpdatedState(actions)
    val armed = pad in state.armedLoops
    val stopping = pad in state.stoppingLoops
    val playing = pad in state.activeLoops || pad in state.heldGatePads
    val chosen = state.selectedPad == pad
    val mode = when {
        state.selectedTab == "DRUM" -> PlayMode.ONE_SHOT
        pad in state.gatePads -> PlayMode.GATE
        else -> state.padPlayModes[pad] ?: if (SampleBank.isLoopPad(pad)) PlayMode.LOOP else PlayMode.ONE_SHOT
    }
    val color = columnColor(SampleBank.columnOf(pad))
    val status = when {
        stopping -> "Stop queued"
        armed -> "Queued"
        pad in state.heldGatePads -> "Held"
        playing -> "Playing"
        input == PadInput.HOLD -> "Hold"
        else -> null
    }
    val panelColor = color.copy(alpha = if (playing) 0.46f else 0.18f).compositeOver(DarkPanel)
    val meter = LocalCounters.current.pads[pad]
    val ink = Color.White.copy(alpha = 0.27f).compositeOver(color)
    val border = when {
        stopping -> StopCue
        chosen -> TextMain
        armed -> AccentAmber
        playing -> color
        else -> color.copy(alpha = 0.38f)
    }
    val shape = RoundedCornerShape(8.dp)
    val press = if (input == PadInput.HOLD) {
        Modifier.pointerInput(pad) {
            detectTapGestures(onPress = {
                val pressedActions = currentActions
                pressedActions.onPadPress(pad)
                try {
                    tryAwaitRelease()
                } finally {
                    pressedActions.onPadRelease(pad)
                }
            })
        }.semantics {
            role = Role.Button
            onClick(label = "Play pad") {
                currentActions.onPadClick(pad)
                true
            }
        }
    } else {
        Modifier.clickable(role = Role.Button, onClickLabel = when {
            input == PadInput.SELECT -> "Select pad"
            input == PadInput.TRIGGER && stopping -> "Cancel stop"
            input == PadInput.TRIGGER && armed -> "Cancel start"
            else -> "Trigger pad"
        }) {
            when (input) {
                PadInput.SELECT -> actions.onPadSelect(pad)
                PadInput.ONE_SHOT -> actions.onDrumPadClick(pad)
                PadInput.TRIGGER, PadInput.HOLD -> actions.onPadClick(pad)
            }
        }
    }
    val padName = state.padNames[pad]
    Box(
        modifier.fillMaxWidth()
            .clip(shape)
            .background(panelColor)
            .border(if (chosen || armed || stopping) 2.dp else 1.dp, border, shape)
            .then(press)
            .semantics {
                selected = chosen
                stateDescription = status ?: mode.label()
            },
    ) {
        val tint = when {
            stopping -> StopCue
            armed -> AccentAmber
            else -> ink
        }
        val detail = status ?: state.padSampleNames[pad] ?: mode.label()
        if (stack) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                PadIndicator(mode, meter, tint, Modifier.size(if (terse) 16.dp else if (compact) 21.dp else 26.dp))
                PadTitle(padName, compact)
                if (!terse) PadDetail(detail, armed, playing)
            }
        } else {
            Row(
                Modifier.fillMaxSize().padding(horizontal = if (terse) 3.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (terse) 3.dp else 6.dp),
            ) {
                PadIndicator(mode, meter, tint, Modifier.size(if (terse) 18.dp else if (compact) 23.dp else 27.dp))
                Column(Modifier.weight(1f)) {
                    PadTitle(padName, compact || terse)
                    if (!terse) PadDetail(detail, armed, playing)
                }
            }
        }
        if (stopping) StopIndicator(Modifier.align(Alignment.TopEnd))
    }
}

private val StopCue = Color(0xFFFF9999)

// Keep the beat ring readable. Only this square redraws while the stop is queued.
@Composable
private fun StopIndicator(modifier: Modifier) {
    val blink = rememberInfiniteTransition(label = "Queued stop")
    val alpha by blink.animateFloat(
        initialValue = 1f, targetValue = .3f,
        animationSpec = infiniteRepeatable(tween(300), RepeatMode.Reverse),
        label = "Stop indicator",
    )
    Canvas(modifier.padding(3.dp).size(10.dp)) {
        drawRect(DarkBg)
        drawRect(StopCue, Offset(1.dp.toPx(), 1.dp.toPx()), Size(8.dp.toPx(), 8.dp.toPx()), alpha)
    }
}

@Composable
private fun PadTitle(name: String, compact: Boolean) {
    Text(
        name, color = TextMain, fontSize = if (compact) 12.sp else 15.sp,
        lineHeight = if (compact) 15.sp else 19.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PadDetail(detail: String, armed: Boolean, playing: Boolean) {
    Text(
        detail, color = if (armed) AccentAmber else if (playing) PlayingTeal else TextDim,
        fontSize = 10.sp, fontWeight = FontWeight.Medium,
        lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PadIndicator(mode: PlayMode, meter: BeatCounter, tint: Color, modifier: Modifier) {
    if (mode == PlayMode.LOOP || meter.beat > 0) {
        CounterRing(meter, tint, modifier)
    } else {
        Canvas(modifier) {
            val height = size.height
            val width = 2.dp.toPx()
            repeat(5) { index ->
                val extent = when (index) {
                    0, 4 -> 0.11f
                    1 -> 0.3f
                    2 -> 0.42f
                    else -> 0.22f
                }
                val x = size.width * (0.1f + 0.2f * index)
                drawLine(tint, Offset(x, height * (0.5f - extent)), Offset(x, height * (0.5f + extent)),
                    strokeWidth = width, cap = StrokeCap.Round)
            }
        }
    }
}

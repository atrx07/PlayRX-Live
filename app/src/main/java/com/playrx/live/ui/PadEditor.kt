package com.playrx.live.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playrx.live.audio.PadNames
import com.playrx.live.audio.SampleBank

enum class EditorTab(val title: String) {
    WAVEFORM("Waveform"), PLAYBACK("Playback"), SOUND("Sound"), HARMONY("Harmony")
}

internal val LocalPadInk = staticCompositionLocalOf { PlayingTeal }
internal fun editorPitch(key: Int): String = when (key.mod(12)) {
    3 -> "E♭"
    10 -> "B♭"
    else -> pitchName(key)
}

internal val EditShape = RoundedCornerShape(7.dp)

@Composable
internal fun PadEditor(state: PlayRxState, actions: PlayRxActions, showGridMode: Boolean) {
    val pad = state.selectedPad
    val color = columnColor(SampleBank.columnOf(pad))
    val ink = Color.White.copy(alpha = 0.42f).compositeOver(color)
    val stop by rememberUpdatedState(actions.onEditorPreview)
    DisposableEffect(pad, state.editorInfo?.id) { onDispose { stop(null) } }
    CompositionLocalProvider(LocalPadInk provides ink) {
        EditorHeader(state, actions, color, showGridMode)
        EditorTabs(state.editorTab, actions.onEditorTab)
        // Remount only the controls and scroll position when changing pad or tab.
        key(pad, state.editorInfo?.id, state.editorTab) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.sampleImportError != null || state.sampleImportInProgress) SampleImportFeedback(state)
                if (state.selectedPadSampleName == null && state.editorTab != EditorTab.SOUND) {
                    BuiltInPad(state, actions)
                } else when (state.editorTab) {
                    EditorTab.WAVEFORM -> WaveEditor(state, actions)
                    EditorTab.PLAYBACK -> PlaybackEditor(state, actions)
                    EditorTab.SOUND -> SoundEditor(state, actions)
                    EditorTab.HARMONY -> HarmonyEditor(state, actions)
                }
            }
        }
    }
}

@Composable
private fun EditorHeader(state: PlayRxState, actions: PlayRxActions, color: Color, showGridMode: Boolean) {
    val pad = state.selectedPad
    var rename by remember(pad) { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    if (rename) {
        var draft by remember { mutableStateOf(state.padNames[pad]) }
        fun apply() {
            actions.onPadRename(pad, draft)
            rename = false
        }
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                draft, { if (it.length <= PadNames.MAX_LENGTH) draft = it }, Modifier.weight(1f),
                label = { Text("Pad name") }, singleLine = true,
                supportingText = { Text("Clear for ${state.padNames.default(pad)}") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { apply() }),
            )
            TextButton(onClick = { apply() }) { Text("Apply") }
            IconButton(onClick = { rename = false }) { Icon(Icons.Default.Close, "Cancel rename") }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().background(DarkTab).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(6.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Choose pad") { choose = true }
            .padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.padNames[pad], Modifier.weight(1f, fill = false), color = TextMain,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp), tint = TextDim)
            }
            val meta = if (state.selectedPadSampleName == null) "Built-in sound" else listOfNotNull(
                state.renderedBeats?.let { "${bpmText(it)} beats" },
                state.sampleOriginalBpm?.let { "${bpmText(it)} BPM" } ?: "— BPM",
                state.sampleOriginalKey?.let(::editorPitch) ?: "—",
            ).joinToString("  ·  ")
            Text(meta, color = TextDim, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DropdownMenu(choose, { choose = false }) {
                for (id in 0 until SampleBank.PAD_COUNT) {
                    DropdownMenuItem(text = { Text(state.padNames[id]) }, onClick = {
                        choose = false
                        actions.onPadSelect(id)
                    })
                }
            }
        }
        IconButton(onClick = { rename = true }, Modifier.size(38.dp)) {
            Icon(Icons.Default.Edit, "Rename pad", Modifier.size(18.dp), tint = TextMain)
        }
        if (showGridMode) {
            EditButton(if (state.editPattern) "Select" else "Play", Modifier.width(60.dp).semantics {
                contentDescription = if (state.editPattern) "Pads select only. Tap to play pads" else "Pads play. Tap for select only"
            }, selected = state.editPattern, onClick = actions.onEditToggle)
        }
        IconButton(onClick = { actions.onPanelSelect(null) }, Modifier.size(40.dp)) {
            Icon(Icons.Default.Close, "Close editor", Modifier.size(21.dp), tint = TextMain)
        }
    }
}

@Composable
private fun EditorTabs(current: EditorTab, onSelect: (EditorTab) -> Unit) {
    val ink = LocalPadInk.current
    Row(Modifier.fillMaxWidth().background(DarkBg)) {
        for (tab in EditorTab.entries) {
            val active = tab == current
            val tint = if (active) ink else TextDim
            Column(
                Modifier.weight(1f).height(47.dp).background(if (active) DarkPanel else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(tab) }.semantics { selected = active },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (tab) {
                    EditorTab.WAVEFORM -> WaveIcon(tint)
                    EditorTab.PLAYBACK -> Icon(Icons.Default.PlayArrow, null, Modifier.size(21.dp), tint = tint)
                    EditorTab.SOUND -> ToolIcon("MIXER", tint)
                    EditorTab.HARMONY -> KeysIcon(tint)
                }
                Text(tab.title, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 10.sp,
                    lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth(0.64f).height(2.dp).background(if (active) tint else Color.Transparent))
            }
        }
    }
}

@Composable
internal fun EditButton(label: String, modifier: Modifier = Modifier, selected: Boolean = false,
                        enabled: Boolean = true, onClick: () -> Unit) {
    val ink = LocalPadInk.current
    Box(
        modifier.heightIn(min = 38.dp).clip(EditShape).background(if (selected) ink else DarkTab)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }.padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = when {
                !enabled -> TextDim.copy(alpha = 0.5f)
                selected -> DarkBg
                else -> TextMain
            })
    }
}

@Composable
private fun BuiltInPad(state: PlayRxState, actions: PlayRxActions) {
    val pad = state.selectedPad
    Text(SampleBank.PAD_NAMES[pad], fontWeight = FontWeight.Bold, color = LocalPadInk.current)
    Text("Assign a sample to edit its waveform, playback and tuning. Pad level, mute and solo are in Sound.",
        fontSize = 13.sp, lineHeight = 18.sp, color = TextDim)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        PreviewButton(state, actions, Modifier.weight(1f))
        EditButton("Samples", Modifier.weight(1f), selected = true) { actions.onPanelSelect("SAMPLES") }
        EditButton("Import", Modifier.weight(1f), enabled = !state.sampleImportInProgress, onClick = actions.onImportSample)
    }
}

@Composable
internal fun PreviewButton(state: PlayRxState, actions: PlayRxActions, modifier: Modifier) {
    val previewing = LocalCounters.current.previewPad == state.selectedPad
    EditButton(if (previewing) "Stop preview" else "Preview", modifier, selected = true) {
        actions.onEditorPreview(if (previewing) null else state.selectedPad)
    }
}

@Composable
private fun WaveIcon(tint: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(21.dp)) {
        repeat(5) { i ->
            val dy = size.height * when (i) { 1 -> .32f; 2 -> .45f; 3 -> .25f; else -> .12f }
            val x = size.width * (.1f + .2f * i)
            drawLine(tint, center.copy(x, center.y - dy), center.copy(x, center.y + dy), 2.dp.toPx())
        }
    }
}

@Composable
private fun KeysIcon(tint: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(21.dp)) {
        val w = size.width
        drawRoundRect(tint, topLeft = center.copy(0f, .16f * w), size = size.copy(height = w * .68f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
        repeat(3) { i ->
            val x = (i + 1) * w / 4
            drawLine(DarkBg, center.copy(x, .16f * w), center.copy(x, .84f * w), 1.dp.toPx())
            drawLine(DarkBg, center.copy(x, .16f * w), center.copy(x, .56f * w), 3.dp.toPx())
        }
    }
}

package com.playrx.live.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun WaveEditor(state: PlayRxState, actions: PlayRxActions) {
    val reader = actions.readWaveform
    val pad = state.selectedPad
    val peaks by produceState(state.samplePeaks, pad, state.editorInfo?.id) {
        if (reader != null) value = withContext(Dispatchers.Default) { reader(pad) }
    }
    var expanded by remember { mutableStateOf(false) }
    Text(state.selectedPadSampleName.orEmpty(), fontSize = 12.sp, lineHeight = 16.sp,
        color = TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    TrimWave(state, actions, peaks, Modifier.height(105.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        PreviewButton(state, actions, Modifier.weight(1.3f))
        EditButton("Expand", Modifier.weight(1f)) { expanded = true }
        EditButton("Replace", Modifier.weight(1f), enabled = !state.sampleImportInProgress, onClick = actions.onSampleReplace)
    }
    FadeSliders(state, actions)
    EditButton("Unload sample", Modifier.fillMaxWidth(), onClick = actions.onSampleUnload)
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            BoxWithConstraints(Modifier.fillMaxSize().background(DarkPanel).safeDrawingPadding()) {
                val waveHeight = (maxHeight - 175.dp).coerceIn(110.dp, 320.dp)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(state.padNames[pad], Modifier.weight(1f).padding(top = 8.dp), color = LocalPadInk.current,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        PreviewButton(state, actions, Modifier.width(102.dp))
                        EditButton("Done", Modifier.width(72.dp)) { expanded = false }
                    }
                    TrimWave(state, actions, peaks, Modifier.height(waveHeight))
                    FadeSliders(state, actions)
                    EditButton("Reset trim", Modifier.fillMaxWidth()) {
                        if (state.sampleTrimStart != 0f) actions.onSampleTrimStart(0f)
                        if (state.sampleTrimEnd != 1f) actions.onSampleTrimEnd(1f)
                    }
                }
            }
        }
    }
}

@Composable
private fun FadeSliders(state: PlayRxState, actions: PlayRxActions) {
    val duration = (state.editorInfo?.durationSeconds ?: 1f) * (state.sampleTrimEnd - state.sampleTrimStart)
    val range = 0f..(duration * 500f).coerceAtLeast(1f)
    for (fadeIn in listOf(true, false)) {
        EditorSlider(if (fadeIn) "Fade in" else "Fade out", if (fadeIn) state.fadeInMs else state.fadeOutMs,
            range, 0f, { "${it.roundToInt()} ms" }) { actions.onFade(fadeIn, it) }
    }
}

@Composable
private fun TrimWave(state: PlayRxState, actions: PlayRxActions, peaks: List<Float>, modifier: Modifier) {
    val ink = LocalPadInk.current
    val duration = state.editorInfo?.durationSeconds
    val initialStart = state.sampleTrimStart
    val initialEnd = state.sampleTrimEnd
    // Keep an audible interval even on long recordings, without a percentage-based trim limit.
    val minGap = minOf(.005f / (duration ?: 1f).coerceAtLeast(.005f), initialEnd - initialStart).coerceAtLeast(0f)
    var start by remember(initialStart) { mutableFloatStateOf(initialStart) }
    var end by remember(initialEnd) { mutableFloatStateOf(initialEnd) }
    val latest by rememberUpdatedState(actions)
    fun time(fraction: Float) = if (duration != null) "%.3f s".format(java.util.Locale.ROOT, duration * fraction)
        else "${(fraction * 100).roundToInt()}%"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("In  ${time(start)}", color = ink, fontSize = 11.sp, lineHeight = 14.sp)
        Text("Drag edges", color = TextDim, fontSize = 11.sp, lineHeight = 14.sp)
        Text("Out  ${time(end)}", color = ink, fontSize = 11.sp, lineHeight = 14.sp)
    }
    Canvas(modifier.fillMaxWidth().background(DarkBg, EditShape)
        .semantics {
            contentDescription = "Trim from ${time(start)} to ${time(end)}"
            val nudge = .01f / (duration ?: 1f).coerceAtLeast(.01f)
            customActions = listOf(
                CustomAccessibilityAction("Move start earlier") { latest.onSampleTrimStart((start - nudge).coerceAtLeast(0f)); true },
                CustomAccessibilityAction("Move start later") { latest.onSampleTrimStart((start + nudge).coerceAtMost(end - minGap)); true },
                CustomAccessibilityAction("Move end earlier") { latest.onSampleTrimEnd((end - nudge).coerceAtLeast(start + minGap)); true },
                CustomAccessibilityAction("Move end later") { latest.onSampleTrimEnd((end + nudge).coerceAtMost(1f)); true },
            )
        }
        .pointerInput(initialStart, initialEnd) {
            var left = false
            detectHorizontalDragGestures(
                onDragStart = {
                    val x = it.x / size.width
                    left = abs(x - start) <= abs(x - end)
                },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    val x = change.position.x / size.width
                    if (left) start = x.coerceIn(0f, (end - minGap).coerceAtLeast(0f))
                    else end = x.coerceIn((start + minGap).coerceAtMost(1f), 1f)
                },
                onDragEnd = {
                    if (left) latest.onSampleTrimStart(start) else latest.onSampleTrimEnd(end)
                    start = initialStart
                    end = initialEnd
                },
                onDragCancel = { start = initialStart; end = initialEnd },
            )
        }) {
        val w = size.width
        val h = size.height
        drawRect(ink.copy(alpha = .09f), Offset(start * w, 0f), Size((end - start) * w, h))
        drawLine(ink.copy(alpha = .5f), Offset(0f, center.y), Offset(w, center.y))
        peaks.forEachIndexed { i, peak ->
            val f = (i + .5f) / peaks.size
            val dy = peak.coerceIn(0f, 1f) * h * .47f
            drawLine(if (f in start..end) ink else TextDim.copy(alpha = .4f),
                Offset(f * w, center.y - dy), Offset(f * w, center.y + dy), w / peaks.size + .5f)
        }
        val handle = 9.dp.toPx()
        for (f in listOf(start, end)) {
            val x = (f * w).coerceIn(1.dp.toPx(), w - 1.dp.toPx())
            drawLine(ink, Offset(x, 0f), Offset(x, h), 2.dp.toPx())
            drawRect(ink, Offset(if (f == start) x else x - handle, (h - handle * 3) / 2), Size(handle, handle * 3))
        }
    }
}

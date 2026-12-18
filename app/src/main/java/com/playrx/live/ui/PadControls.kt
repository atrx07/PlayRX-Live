package com.playrx.live.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private val gap = Arrangement.spacedBy(5.dp)

@Composable
internal fun PlaybackEditor(state: PlayRxState, actions: PlayRxActions) {
    val loop = state.samplePlayMode == "LOOP"
    Row(horizontalArrangement = gap) {
        for ((mode, label) in listOf("LOOP" to "Loop", "ONE_SHOT" to "One-shot", "GATE" to "Gate")) {
            EditButton(label, Modifier.weight(1f), selected = mode == state.samplePlayMode) {
                if (mode != state.samplePlayMode) actions.onSamplePlayMode(mode)
            }
        }
    }
    Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
        if (loop) {
            Text("Quantize", color = TextDim, fontSize = 12.sp, modifier = Modifier.width(66.dp))
            for ((q, label) in listOf(0f to "Off", 1f to "Beat", 4f to "Bar")) {
                EditButton(label, Modifier.weight(1f), selected = state.sampleQuantizeBeats == q) {
                    actions.onSampleQuantize(q)
                }
            }
        } else {
            Text("Repeat", Modifier.weight(1f), color = TextDim, fontSize = 13.sp)
            Stepper(state.sampleRepeat, 1..8, "${state.sampleRepeat}×", actions.onSampleRepeat)
        }
    }
    Row(horizontalArrangement = gap) {
        EditButton("Time stretch", Modifier.weight(1f), state.sampleSnapToTempo, onClick = actions.onSampleSnapToggle)
        EditButton("Reverse", Modifier.weight(1f), state.sampleReverse, onClick = actions.onSampleReverseToggle)
    }
    Row(horizontalArrangement = gap) {
        EditButton("Cut to grid", Modifier.weight(1f), state.sampleCutToGrid, onClick = actions.onSampleCutToggle)
        if (loop && state.sampleSnapToTempo && state.sampleOriginalBpm != null) {
            EditButton("Fit to bars", Modifier.weight(1f), state.sampleFitLoopToBars) {
                actions.onFitLoopToBars(!state.sampleFitLoopToBars)
            }
        } else PreviewButton(state, actions, Modifier.weight(1f))
    }
    if (loop) Text("Quantize sets when the loop starts and stops.", color = TextDim, fontSize = 12.sp, lineHeight = 16.sp)
    if (state.sampleSnapToTempo && state.sampleOriginalBpm == null) {
        Text("Set source BPM in Harmony to sync the sample.", color = TextDim, fontSize = 12.sp)
    }
}

@Composable
private fun Stepper(value: Int, range: IntRange, display: String, onChange: (Int) -> Unit) {
    EditButton("−", Modifier.width(44.dp), enabled = value > range.first) { onChange(value - 1) }
    Text(display, Modifier.width(48.dp), color = LocalPadInk.current, fontSize = 14.sp, textAlign = TextAlign.Center)
    EditButton("+", Modifier.width(44.dp), enabled = value < range.last) { onChange(value + 1) }
}

private fun percent(value: Float) = "${(value * 100).roundToInt()}%"
private fun signed(value: Int) = if (value > 0) "+$value" else value.toString()

@Composable
internal fun SoundEditor(state: PlayRxState, actions: PlayRxActions) {
    val pad = state.selectedPad
    if (state.selectedPadSampleName != null) {
        EditorSlider("Gain", state.sampleGain, 0f..2f, 1f, ::percent, onChange = actions.onSampleGain)
        EditorSlider("Pan", state.samplePan, -1f..1f, 0f, {
            when {
                abs(it) < .005f -> "Center"
                it < 0 -> "L ${percent(-it)}"
                else -> "R ${percent(it)}"
            }
        }, onChange = actions.onSamplePan)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            Text("Transpose", Modifier.weight(1f), fontSize = 13.sp, color = TextMain)
            Stepper(state.sampleTranspose, -12..12, signed(state.sampleTranspose), actions.onSampleTranspose)
        }
        EditorSlider("Low-pass", editFilterHzToSlider(state.sampleFilterHz), 0f..1f, 1f,
            { formatCutoff(editFilterSliderToHz(it)) }) { actions.onSampleFilter(editFilterSliderToHz(it)) }
    }
    EditorSlider("Pad level", state.padVolumes[pad], 0f..1f, 1f, ::percent) { actions.onPadVolume(pad, it) }
    Row(horizontalArrangement = gap) {
        EditButton("Mute", Modifier.weight(1f), state.padMuted[pad]) { actions.onPadMuteToggle(pad) }
        EditButton("Solo", Modifier.weight(1f), state.padSolo[pad]) { actions.onPadSoloToggle(pad) }
        PreviewButton(state, actions, Modifier.weight(1.4f))
    }
    Text("Double-tap a slider to reset it.", fontSize = 12.sp, color = TextDim)
}

@Composable
internal fun HarmonyEditor(state: PlayRxState, actions: PlayRxActions) {
    val tuning = state.padTuning
    val source = state.sampleOriginalKey
    val busy = state.detectingSource
    val bpm = state.sampleOriginalBpm ?: state.bpm
    val chord = tuning?.chord ?: state.chordText.takeUnless { it == "No chord" }
    val held = chord != null && state.chordText == "No chord"
    Row(Modifier.fillMaxWidth().background(DarkBg, EditShape).padding(vertical = 5.dp)) {
        for ((label, value) in listOf(
            "Source" to (source?.let(::editorPitch) ?: "—"),
            (if (held) "Held chord" else "MIDI chord") to (chord ?: "—"),
            "Shift" to (tuning?.let { "${signed(it.semitones)} st" } ?: "—"),
            "Output" to (tuning?.outputKey?.let(::editorPitch) ?: "—"),
        )) {
            Column(Modifier.weight(if (label.endsWith("chord")) 1.6f else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = TextDim, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
                Text(value, color = LocalPadInk.current, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
    Row(horizontalArrangement = gap) {
        EditButton("Follow MIDI", Modifier.weight(1f), state.sampleFollowsChord) {
            actions.onSampleFollowChord(!state.sampleFollowsChord)
        }
        if (state.editorInfo?.category?.followsProjectKey == true) {
            EditButton("Project key · ${pitchName(state.projectKeyMidi)}", Modifier.weight(1f),
                state.sampleFollowsProjectKey, onClick = actions.onSampleFollowKeyToggle)
        }
    }
    if (state.sampleFollowsChord && !state.followLiveChords) {
        EditButton("Enable MIDI chord follow globally", Modifier.fillMaxWidth(), selected = true) { actions.onChordFollow(true) }
    }
    val result = if (busy) "Analyzing sample…" else state.sampleTempoDetectResult
    if (result != null) Text(result, fontSize = 12.sp, lineHeight = 16.sp, color = LocalPadInk.current)
    Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SourceKeyControl(state.editorInfo?.sourceKeyLabel(source) ?: source?.let(::editorPitch) ?: "Unknown",
                busy, actions.onSampleOriginalKey)
        }
        EditButton("Detect key", Modifier.width(92.dp), enabled = !busy, onClick = actions.onSampleDetectKey)
    }
    Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            EditorSlider("BPM", bpm, 30f..260f, state.bpm, { it.roundToInt().toString() },
                labelWidth = 38, valueWidth = 36) { actions.onSampleOriginalBpm(it.roundToInt().toFloat()) }
        }
        EditButton("Detect BPM", Modifier.width(92.dp), enabled = !busy, onClick = actions.onSampleDetectTempo)
    }
    Row(horizontalArrangement = gap) {
        for ((label, value) in listOf("÷2" to bpm / 2, "−1" to bpm - 1, "+1" to bpm + 1, "×2" to bpm * 2)) {
            EditButton(label, Modifier.weight(1f), enabled = !busy && value in 30f..260f) { actions.onSampleOriginalBpm(value) }
        }
    }
    Text("Source key and BPM apply to every pad using this sample.", fontSize = 12.sp, lineHeight = 16.sp, color = TextDim)
}

// Keep edits local during the gesture. Rebuilding a stretched sample on every move is expensive.
@Composable
internal fun EditorSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, reset: Float,
    display: (Float) -> String, labelWidth: Int = 68, valueWidth: Int = 68, onChange: (Float) -> Unit,
) {
    val ink = LocalPadInk.current
    var draft by remember { mutableStateOf<Float?>(null) }
    val current = (draft ?: value).coerceIn(range)
    val span = range.endInclusive - range.start
    val commit by rememberUpdatedState(onChange)
    fun androidx.compose.ui.input.pointer.PointerInputScope.at(x: Float): Float {
        val edge = 9.dp.toPx()
        val fraction = (x - edge) / (size.width - 2 * edge).coerceAtLeast(1f)
        return range.start + fraction.coerceIn(0f, 1f) * span
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 38.dp).background(DarkTab, EditShape),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(labelWidth.dp).padding(start = 7.dp), fontSize = 12.sp, color = TextMain)
        Canvas(Modifier.weight(1f).height(38.dp)
            .progressSemantics(current, range)
            .semantics {
                contentDescription = label
                stateDescription = display(current)
                setProgress { commit(it.coerceIn(range)); true }
            }
            .onKeyEvent {
                val delta = when (it.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onKeyEvent false
                }
                if (it.type == KeyEventType.KeyDown) commit((current + span * delta / 100).coerceIn(range))
                true
            }.focusable()
            .pointerInput(range, reset) {
                detectTapGestures(onDoubleTap = { commit(reset.coerceIn(range)) },
                    onTap = { commit(at(it.x)) })
            }
            .pointerInput(range) {
                detectHorizontalDragGestures(
                    onDragEnd = { draft?.let(commit); draft = null },
                    onDragCancel = { draft = null },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        draft = at(change.position.x)
                    },
                )
            }) {
            val edge = 9.dp.toPx()
            val start = Offset(edge, center.y)
            val end = Offset(size.width - edge, center.y)
            val pos = Offset(edge + (end.x - edge) * (current - range.start) / span, center.y)
            drawLine(DarkBg, start, end, 4.dp.toPx(), StrokeCap.Round)
            drawLine(ink, start, pos, 4.dp.toPx(), StrokeCap.Round)
            drawCircle(ink, 8.dp.toPx(), pos)
        }
        Text(display(current), Modifier.width(valueWidth.dp).padding(end = 7.dp), fontSize = 12.sp,
            textAlign = TextAlign.End, color = ink, maxLines = 1)
    }
}

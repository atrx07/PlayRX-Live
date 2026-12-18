package com.playrx.live.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.playrx.live.audio.PadSample
import com.playrx.live.audio.PlayMode
import com.playrx.live.audio.SampleBank
import com.playrx.live.audio.SampleCategory
import com.playrx.live.audio.SampleInfo
import com.playrx.live.audio.SampleStore

internal fun PlayMode.label(): String = when (this) {
    PlayMode.LOOP -> "Loop"
    PlayMode.ONE_SHOT -> "One-shot"
    PlayMode.GATE -> "Gate"
}

private val sourcePitchNames = listOf("C", "C# / D♭", "D", "D# / E♭", "E", "F", "F# / G♭", "G", "G# / A♭", "A", "A# / B♭", "B")

internal fun SampleInfo.sourceKeyLabel(key: Int?): String {
    if (key == null) return "Unknown"
    val mode = originalKeyMode.takeIf { key == originalKeyMidi }
    val name = sourcePitchNames[key.mod(12)]
    return if (mode == null) name else "$name ${mode.name.lowercase()}"
}

@Composable
internal fun SampleImportFeedback(state: PlayRxState) {
    if (state.sampleSetup != null) return
    val error = state.sampleImportError
    val message = when {
        state.sampleImportInProgress -> "Analyzing audio…"
        error != null -> error
        else -> state.sampleImportMessage
    }
    if (message != null) {
        Text(
            message, style = MaterialTheme.typography.bodySmall,
            color = if (error == null) PlayingTeal else MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun SamplesPanel(state: PlayRxState, actions: PlayRxActions) {
    Button(onClick = actions.onImportSample, enabled = !state.sampleImportInProgress) {
        Text("Import sample…")
    }
    TextField(
        value = state.samplesSearch,
        onValueChange = actions.onSamplesSearch,
        label = { Text("Search samples") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
        for (category in listOf("All") + SampleCategory.entries.map { it.name }) {
            ChoiceButton(category, state.samplesCategory == category) { actions.onSamplesCategory(category) }
        }
    }
    val query = state.samplesSearch.trim()
    val samples = state.samples.filter {
        it.name.contains(query, ignoreCase = true) &&
            (state.samplesCategory == "All" || state.samplesCategory == it.category.name)
    }
    if (samples.isEmpty()) {
        Text(if (state.samples.isEmpty()) "No samples yet." else "Nothing matches.", color = TextDim)
        return
    }
    val category = SampleStore.categoryForColumn(SampleBank.columnOf(state.selectedPad))
    val suggested = if (query.isEmpty()) samples.filter { it.category == category }.take(3) else emptyList()
    if (suggested.isNotEmpty()) {
        Text("Suggested for ${state.padNames[state.selectedPad]}", style = MaterialTheme.typography.bodySmall, color = TextDim)
        for (sample in suggested) SampleLibraryRow(sample, state, actions)
    }
    for (sample in samples - suggested.toSet()) SampleLibraryRow(sample, state, actions)
}

@Composable
private fun SampleLibraryRow(sample: SampleInfo, state: PlayRxState, actions: PlayRxActions) {
    HorizontalDivider(color = DarkTab)
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(sample.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val tempo = sample.originalBpm?.let { "${bpmText(it)} BPM" } ?: "BPM unknown"
        Text("$tempo · Key ${sample.sourceKeyLabel(sample.originalKeyMidi)}", style = MaterialTheme.typography.bodySmall, color = TextDim)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            ConsoleButton(if (state.audioPreviewId == sample.id) "Stop preview" else "Preview") {
                actions.onSamplePreview(sample.id)
            }
            ConsoleButton("Assign…", highlighted = true) { actions.onOpenSampleSetup(sample.id) }
            TextButton(onClick = { actions.onDeleteSample(sample.id) }) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun SampleSetupScreen(state: PlayRxState, actions: PlayRxActions, setup: PadSample, sample: SampleInfo) {
    val originalTempoText = sample.originalBpm?.let(::bpmText).orEmpty()
    var tempo by rememberSaveable(sample.id) { mutableStateOf(originalTempoText) }
    var key by rememberSaveable(sample.id) { mutableStateOf(sample.originalKeyMidi?.mod(12)) }
    val sourceBpm = if (tempo == originalTempoText) sample.originalBpm else tempo.toFloatOrNull()
    val tempoValid = tempo.isEmpty() || (sourceBpm != null && sourceBpm in 30f..260f)
    val busy = state.sampleAssignInProgress

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                sample.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            ConsoleButton("Close setup", enabled = !busy, onClick = actions.onDismissSampleSetup)
        }
        HorizontalDivider(color = DarkTab)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val source: @Composable () -> Unit = {
                ConsoleButton(
                    if (state.audioPreviewId == sample.id) "Stop preview" else "Preview original",
                    enabled = !busy,
                ) { actions.onSamplePreview(sample.id) }
                TextField(
                    value = tempo,
                    onValueChange = {
                        if (it.length <= 7 && it.all { ch -> ch.isDigit() || ch == '.' || ch == ',' }) {
                            tempo = it.replace(',', '.')
                        }
                    },
                    label = { Text("Source BPM") },
                    placeholder = { Text("Unknown") },
                    singleLine = true,
                    isError = !tempoValid,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!tempoValid) Text("Enter 30–260 BPM", color = MaterialTheme.colorScheme.error)
                SourceKeyControl(sample.sourceKeyLabel(key), busy) { selected ->
                    key = selected
                    if (selected != null && setup.followChordRoot == null) {
                        actions.onSampleSetupChange(setup.copy(followChordRoot = true))
                    }
                }
            }
            val scroll = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)
            if (maxWidth >= 600.dp) {
                Row(scroll, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { source() }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssignmentControls(state, actions, setup, sample, key, sourceBpm, busy)
                    }
                }
            } else {
                Column(scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    source()
                    AssignmentControls(state, actions, setup, sample, key, sourceBpm, busy)
                }
            }
        }
        HorizontalDivider(color = DarkTab)
        state.sampleImportError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = { actions.onAssignSampleSetup(sourceBpm, key) },
            enabled = tempoValid && !busy,
            modifier = Modifier.align(Alignment.End).widthIn(max = 360.dp).fillMaxWidth(),
        ) {
            Text(if (busy) "Assigning…" else "Assign to ${state.padNames[setup.pad]}")
        }
    }
}

@Composable
private fun AssignmentControls(state: PlayRxState, actions: PlayRxActions, setup: PadSample, sample: SampleInfo, key: Int?, sourceBpm: Float?, busy: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Destination", Modifier.weight(1f))
        PadSelector(state, setup.pad, enabled = !busy) { pad ->
            actions.onSampleSetupChange(setup.copy(pad = pad))
        }
    }
    if (state.padSampleNames.containsKey(setup.pad)) {
        Text("Replaces ${state.padSampleNames[setup.pad]}", style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (mode in PlayMode.entries) {
            ChoiceButton(mode.label(), setup.playMode == mode, enabled = !busy) {
                actions.onSampleSetupChange(
                    setup.copy(
                        playMode = mode,
                        quantizeBeats = if (mode == PlayMode.LOOP) state.defaultQuantizeBeats else 0f,
                    ),
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Sync to project tempo", Modifier.weight(1f))
        Switch(
            checked = setup.snapToTempo,
            onCheckedChange = { actions.onSampleSetupChange(setup.copy(snapToTempo = it)) },
            enabled = !busy,
        )
    }
    if (setup.snapToTempo && setup.playMode == PlayMode.LOOP && sourceBpm != null) {
        FitLoopControl(setup.fitLoopToBars, !busy) { actions.onSampleSetupChange(setup.copy(fitLoopToBars = it)) }
    }
    if (setup.snapToTempo && sourceBpm == null) {
        Text("Set a source BPM to sync this sample.", style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
    if (SampleStore.categoryForColumn(SampleBank.columnOf(setup.pad)).followsProjectKey) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Follow project key (${pitchName(state.projectKeyMidi)})", Modifier.weight(1f))
            Switch(
                checked = setup.followProjectKey,
                onCheckedChange = { actions.onSampleSetupChange(setup.copy(followProjectKey = it)) },
                enabled = !busy,
            )
        }
    }
    val target = sample.copy(category = SampleStore.categoryForColumn(SampleBank.columnOf(setup.pad)))
    SampleChordControl(setup.followsChordRoot(target), state.followLiveChords, key, !busy) {
        actions.onSampleSetupChange(setup.copy(followChordRoot = it))
    }
    if (setup.playMode == PlayMode.LOOP) LoopLaunchControl(setup, actions, busy)
}

@Composable
internal fun SampleChordControl(follow: Boolean, projectEnabled: Boolean, source: Int?, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Follow MIDI chord root")
            val hint = when {
                !follow -> null
                source == null -> "Choose the sample’s source key."
                !projectEnabled -> "Enable Follow played chords in MIDI settings."
                else -> "Source ${pitchName(source)}"
            }
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = TextDim)
        }
        Switch(checked = follow, onCheckedChange = change, enabled = enabled)
    }
}

@Composable
internal fun FitLoopControl(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Fit length to whole bars", Modifier.weight(1f))
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

@Composable
internal fun SourceKeyControl(label: String, busy: Boolean, onSelect: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Source key", Modifier.weight(1f))
        Box {
            var expanded by remember { mutableStateOf(false) }
            ConsoleButton(label, enabled = !busy) { expanded = true }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (key in listOf(null) + (0..11)) {
                    DropdownMenuItem(
                        text = { Text(key?.let { sourcePitchNames[it] } ?: "Unknown") },
                        onClick = {
                            expanded = false
                            onSelect(key)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LoopLaunchControl(setup: PadSample, actions: PlayRxActions, busy: Boolean) {
    Text("Loop start and stop", color = TextDim)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((label, beats) in listOf("Immediate" to 0f, "Beat" to 1f, "Bar" to 4f)) {
            ChoiceButton(label, setup.quantizeBeats == beats, enabled = !busy) {
                actions.onSampleSetupChange(setup.copy(quantizeBeats = beats))
            }
        }
    }
}

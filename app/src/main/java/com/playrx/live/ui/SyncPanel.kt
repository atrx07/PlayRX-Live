package com.playrx.live.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.playrx.live.audio.SyncCalibration
import kotlin.math.roundToInt

data class SyncSettings(
    val output: String? = null,
    val usb: Boolean = false,
    val offsetMs: Int = 0,
    val busy: Boolean = false,
    val click: Boolean = false,
    val verified: Boolean = false,
    val message: String? = null,
)

data class SyncActions(
    val toggle: () -> Unit = {},
    val adjust: (Int) -> Unit = {},
    val click: () -> Unit = {},
    val start: (Boolean) -> Unit = {},
    val cancel: () -> Unit = {},
)

internal fun signedMs(ms: Int) = (if (ms > 0) "+" else "") + "$ms ms"

@Composable
internal fun SyncDialog(state: PlayRxState, actions: PlayRxActions) {
    val context = LocalContext.current
    var requestMic by remember { mutableStateOf(false) }
    var permissionPending by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionPending = false
        actions.sync.start(requestMic)
    }
    Dialog(onDismissRequest = actions.sync.toggle, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(8.dp).widthIn(max = 680.dp).fillMaxWidth(), shape = ControlShape, color = DarkPanel) {
            SyncPanel(state, actions, permissionPending) { mic ->
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    actions.sync.start(mic)
                } else {
                    requestMic = mic
                    permissionPending = true
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }
}

@Composable
internal fun SyncPanel(state: PlayRxState, actions: PlayRxActions, permissionPending: Boolean, onAuto: (Boolean) -> Unit) {
    val sync = state.sync
    val controls = actions.sync
    val locked = sync.busy || permissionPending
    val adjustable = !locked && sync.output != null
    val clock = state.clockTempo
    var mic by remember(sync.output) { mutableStateOf(!sync.usb) }
    val hint = when {
        sync.output == null -> "Waiting for an audio output."
        !state.midiClockEnabled -> "Enable Follow USB MIDI clock in MIDI setup."
        state.recordMode != "OFF" -> "End recording before calibrating."
        !state.isPlaying || !state.clockHasPosition || clock == null -> "Start a straight rhythm on the keyboard. Send MIDI Start and Clock."
        clock !in SyncCalibration.tempoRange -> "For Auto, use a straight beat at 70–150 BPM."
        else -> null
    }
    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Sync calibration", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(sync.output ?: "No output", color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ConsoleButton(if (sync.busy) "Cancel" else "Done", Modifier.width(74.dp),
                onClick = if (sync.busy) controls.cancel else controls.toggle)
        }
        if (sync.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = PlayingTeal)
        val message = sync.message ?: hint
        if (message != null) Text(message, color = if (sync.verified || sync.busy) PlayingTeal else AccentAmber,
            fontSize = 13.sp, lineHeight = 17.sp)
        BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            val wide = maxWidth >= 520.dp
            val scroll = Modifier.verticalScroll(rememberScrollState())
            val manual: @Composable () -> Unit = {
                ManualSync(sync, controls, adjustable, state.midiClockEnabled && state.recordMode == "OFF")
            }
            val auto: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChoiceButton("USB return", !mic, Modifier.weight(1f), enabled = sync.usb && !locked) { mic = false }
                        ChoiceButton("Phone mic", mic, Modifier.weight(1f), enabled = !locked) { mic = true }
                    }
                    ConsoleButton(if (sync.busy) "Calibrating…" else "Auto calibrate", Modifier.fillMaxWidth(),
                        highlighted = true, enabled = hint == null && !locked) { onAuto(mic) }
                    Text(if (mic) "Place the phone near the speaker in a quiet room."
                         else "Enable keyboard Audio Loop Back (E463 function 056). Turn off input monitoring.",
                        color = TextMain, fontSize = 12.sp, lineHeight = 16.sp)
                    Text("Use a steady kick on every beat. Auto temporarily solos the test clicks and checks twice. Audio stays in memory.",
                        color = TextDim, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
            if (wide) Row(scroll, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1f)) { manual() }
                Box(Modifier.weight(1f)) { auto() }
            } else Column(scroll, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                manual()
                auto()
            }
        }
    }
}

@Composable
private fun ManualSync(sync: SyncSettings, controls: SyncActions, enabled: Boolean, canClick: Boolean) {
    val ms = sync.offsetMs
    val limit = SyncCalibration.LIMIT
    Column(Modifier.background(DarkBg, ControlShape).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ConsoleButton("−", Modifier.width(46.dp).semantics { contentDescription = "Earlier by 1 millisecond" },
                enabled = enabled && ms > -limit) { controls.adjust(ms - 1) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(signedMs(ms), fontSize = 22.sp, color = PlayingTeal, fontWeight = FontWeight.Bold)
            }
            ConsoleButton("+", Modifier.width(46.dp).semantics { contentDescription = "Later by 1 millisecond" },
                enabled = enabled && ms < limit) { controls.adjust(ms + 1) }
        }
        Slider(ms.toFloat(), { controls.adjust(it.roundToInt()) },
            Modifier.semantics { contentDescription = "MIDI sync offset in milliseconds" },
            enabled = enabled, valueRange = -limit.toFloat()..limit.toFloat(),
            colors = SliderDefaults.colors(thumbColor = TextMain, activeTrackColor = PlayingTeal, inactiveTrackColor = DarkTab))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("−100 earlier", color = TextDim, fontSize = 12.sp)
            Text("+100 later", color = TextDim, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceButton(if (sync.click) "Stop click" else "Test click", sync.click, Modifier.weight(1f),
                enabled = enabled && canClick, onClick = controls.click)
            ConsoleButton("Reset", Modifier.weight(.7f), enabled = enabled && ms != 0) { controls.adjust(0) }
        }
    }
}

package com.playrx.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.playrx.live.audio.PlaybackEngine
import com.playrx.live.audio.SyncCalibration
import com.playrx.live.audio.SyncClick
import com.playrx.live.ui.SyncSettings
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs

private val AudioDeviceInfo.usb: Boolean get() = type == AudioDeviceInfo.TYPE_USB_DEVICE ||
    type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_ACCESSORY

internal fun syncProfile(type: Int, model: String, address: String, usb: Boolean): String {
    // USB card numbers and Android audio port IDs can change after reconnect.
    val identity = if (usb || address.isBlank()) model else address
    return "sync.v1.$type.${identity.trim()}"
}

private val AudioDeviceInfo.profile: String get() =
    syncProfile(type, productName.toString(), if (Build.VERSION.SDK_INT >= 28) address else "", usb)

private class CalibrationFailure(message: String) : Exception(message)

/** One activity, one output route, one explicitly requested capture at a time. */
internal class SyncController(private val context: Context, private val engine: PlaybackEngine) {
    private val prefs = context.getSharedPreferences("sync-calibration", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val track = engine.outputTrack
    private var route: AudioDeviceInfo? = null
    private var task: Future<*>? = null
    @Volatile private var revision = 0
    private var closed = false
    private val routing = AudioRouting.OnRoutingChangedListener { refreshRoute() }
    private val retry = Runnable { refreshRoute() }
    var state by mutableStateOf(SyncSettings())
        private set

    init {
        track?.addOnRoutingChangedListener(routing, main)
        refreshRoute()
    }

    private fun refreshRoute() {
        if (closed) return
        val device = track?.routedDevice
        main.removeCallbacks(retry)
        if (device == null) main.postDelayed(retry, 1500)
        if (device?.id == route?.id && device?.profile == route?.profile) return
        val measuring = state.busy
        cancel()
        route = device
        val offset = device?.let { prefs.getInt(it.profile, 0).coerceIn(-SyncCalibration.LIMIT, SyncCalibration.LIMIT) } ?: 0
        engine.configureSync(offset)
        val name = device?.productName?.toString().orEmpty()
        state = SyncSettings(
            output = when {
                device == null -> null
                device.usb -> "USB · $name"
                device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker"
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired · $name"
                else -> name
            },
            usb = device?.usb == true, offsetMs = offset,
            message = if (measuring) "Output changed. Calibration canceled." else null,
        )
    }

    fun adjust(value: Int) {
        val output = route ?: return
        if (state.busy || closed) return
        val ms = value.coerceIn(-SyncCalibration.LIMIT, SyncCalibration.LIMIT)
        if (ms == state.offsetMs) return
        engine.configureSync(ms, if (state.click) SyncClick.Mode.LISTEN else SyncClick.Mode.OFF)
        state = state.copy(offsetMs = ms, message = null, verified = false)
        prefs.edit().putInt(output.profile, ms).apply()
    }

    fun toggleClick() {
        if (state.busy || closed) return
        val click = !state.click
        engine.configureSync(state.offsetMs, if (click) SyncClick.Mode.LISTEN else SyncClick.Mode.OFF)
        state = state.copy(click = click)
    }

    @Synchronized
    fun cancel() {
        revision++
        task?.cancel(true)
        task = null
        engine.configureSync(state.offsetMs)
        state = state.copy(busy = false, click = false, message = if (state.busy) null else state.message)
    }

    fun close() {
        closed = true
        main.removeCallbacks(retry)
        track?.removeOnRoutingChangedListener(routing)
        cancel()
        worker.shutdownNow()
    }

    fun start(useMic: Boolean) {
        if (closed || state.busy) return
        refreshRoute()
        val output = route ?: return
        val tempo = engine.calibrationTempo()
        val problem = when {
            !useMic && !output.usb -> "Choose Phone mic for this output."
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                "Recording permission is needed for Auto. Manual adjustment is still available."
            tempo == null -> "Stop recording and start a rhythm with MIDI clock and transport enabled."
            tempo !in SyncCalibration.tempoRange -> "Choose a steady 70–150 BPM rhythm for calibration."
            engine.masterVolume < .1f -> "Raise the PlayRX master volume above 10%."
            else -> null
        }
        if (problem != null || tempo == null) {
            state = state.copy(message = problem, verified = false)
            return
        }
        cancel()
        val token = revision
        state = state.copy(busy = true, verified = false, message = "Measuring · keep the keyboard rhythm steady")
        engine.configureSync(0, SyncClick.Mode.MEASURE)
        task = worker.submit {
            try {
                val result = capture(token, output, tempo, useMic)
                main.post {
                    if (token != revision) return@post
                    val valid = track?.routedDevice?.id == output.id && engine.calibrationTempo() != null
                    cancel()
                    if (valid) {
                        adjust(result.first.candidate)
                        val check = result.second
                        state = state.copy(verified = true, message =
                            "Verified · ${"%.1f".format(abs(check.lateMs))} ms remaining · ${check.matches}/${check.intervals} hits agree")
                    } else state = state.copy(message = "Output or clock changed. Offset unchanged.")
                }
            } catch (failure: Exception) {
                main.post {
                    if (token != revision) return@post
                    cancel()
                    val reason = (failure as? CalibrationFailure)?.message ?: "Audio input unavailable. Check permission and routing."
                    state = state.copy(message = "$reason Offset unchanged.")
                }
            }
        }
    }

    private fun inputFor(output: AudioDeviceInfo, mic: Boolean): AudioDeviceInfo {
        val manager = context.getSystemService(AudioManager::class.java)
        val inputs = manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        if (mic) return inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            ?: throw CalibrationFailure("Phone microphone unavailable.")
        val usb = inputs.filter { it.usb }
        return usb.singleOrNull { it.productName.toString() == output.productName.toString() }
            ?: usb.singleOrNull() ?: throw CalibrationFailure("No matching USB input. Try Phone mic.")
    }

    @android.annotation.SuppressLint("MissingPermission") // checked in start() after the runtime permission prompt
    private fun capture(token: Int, output: AudioDeviceInfo, tempo: Float, mic: Boolean):
        Pair<SyncCalibration.Reading, SyncCalibration.Reading> {
        val input = inputFor(output, mic)
        val rate = SyncCalibration.RATE
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) throw CalibrationFailure("This input cannot record at 44.1 kHz.")
        val record = AudioRecord.Builder()
            .setAudioSource(if (mic) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.DEFAULT)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minimum, rate / 2))
            .build()
        try {
            if (!record.setPreferredDevice(input)) throw CalibrationFailure("Could not select that input.")
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw CalibrationFailure("Recording unavailable.")
            val samples = ShortArray(SyncCalibration.frames(tempo))
            fun pass(): SyncCalibration.Reading {
                // Drain warmup or queued data from the previous analysis before measuring.
                var discard = rate + record.bufferSizeInFrames
                var used = 0
                var nextRouteCheck = 0L
                val deadline = System.nanoTime() + ((samples.size + discard).toLong() * 1_000_000_000L / rate) + 3_000_000_000L
                while (used < samples.size) {
                    if (token != revision || Thread.interrupted()) throw InterruptedException()
                    val now = System.nanoTime()
                    if (now > deadline) throw CalibrationFailure("Input timed out.")
                    // Avoid an audio service round trip for every input buffer.
                    if (now >= nextRouteCheck) {
                        val current = engine.calibrationTempo()
                        if (current == null || abs(current - tempo) > 2) throw CalibrationFailure("Keyboard clock changed or stopped.")
                        if (discard <= 0 && (record.routedDevice?.id != input.id || track?.routedDevice?.id != output.id)) {
                            throw CalibrationFailure("Android changed the audio route.")
                        }
                        nextRouteCheck = now + 100_000_000L
                    }
                    val amount = minOf(2048, if (discard > 0) discard else samples.size - used)
                    val n = record.read(samples, used, amount, AudioRecord.READ_NON_BLOCKING)
                    if (n < 0) throw CalibrationFailure("Audio input disconnected.")
                    if (n == 0) Thread.sleep(10)
                    else if (discard > 0) discard -= n else used += n
                }
                if (record.routedDevice?.id != input.id || track?.routedDevice?.id != output.id) {
                    throw CalibrationFailure("Android changed the audio route.")
                }
                return SyncCalibration.measure(samples, tempo)
                    ?: throw CalibrationFailure("Could not separate both sounds. Use a straight beat or try another input.")
            }
            val first = pass()
            if (abs(first.candidate) > SyncCalibration.LIMIT) throw CalibrationFailure("Delay exceeds 100 ms.")
            synchronized(this) {
                if (token != revision) throw InterruptedException()
                engine.configureSync(first.candidate, SyncClick.Mode.MEASURE)
            }
            main.post {
                if (token == revision) state = state.copy(message = "Verifying ${first.candidate} ms · keep playing")
            }
            val second = pass()
            if (!first.verifiedBy(second)) throw CalibrationFailure("Verification was inconsistent. Retry with a simpler beat.")
            return first to second
        } finally {
            record.release()
        }
    }
}

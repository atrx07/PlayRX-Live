package com.playrx.live.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper

class MidiEngine(context: Context, private val timing: TimingTarget) {
    // Called on the MIDI receiver thread, in wire order. Only UI notifications
    // go through the main looper, which can be busy drawing the project.
    interface TimingTarget {
        fun acceptMidiClock(pulse: MidiClockPulse)
        fun acceptMidiTransport(command: Transport, beat: Double, timestamp: Long)
    }

    enum class Transport { PLAY, START, CONTINUE, STOP, POSITION }

    var onChordChanged: ((ChordDetector.Chord?) -> Unit)? = null
    var onTransport: ((Transport) -> Unit)? = null
    var onClockPulse: ((MidiClockPulse) -> Unit)? = null
    var onDeviceStatus: ((String) -> Unit)? = null

    private val manager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0
    private var device: MidiDevice? = null
    private var port: MidiOutputPort? = null

    private val held = mutableSetOf<Int>()
    private var lowestLeadNote = 128
    private var clock = MidiBeatClock()
    private val stream = MidiStream { status, first, second, timestamp ->
        when (status) {
            0xf8 -> clock.tick(timestamp)?.let { pulse ->
                if (pulse.isFresh(System.nanoTime())) {
                    timing.acceptMidiClock(pulse)
                    deliver { onClockPulse?.invoke(pulse) }
                }
            }
            0xfa -> {
                clock.start()
                transport(Transport.START, timestamp)
            }
            0xfb -> {
                clock.resume()
                transport(Transport.CONTINUE, timestamp)
            }
            0xfc -> {
                clock.stop()
                transport(Transport.STOP, timestamp)
            }
            0xf2 -> {
                clock.position(first + (second shl 7))
                transport(Transport.POSITION, timestamp)
            }
            else -> when (status shr 4) {
                8, 9 -> {
                    val note = (status and 15) * 128 + first
                    if (status shr 4 == 9 && second > 0) held.add(note) else held.remove(note)
                    reportChord()
                }
                11 -> if (first == 120 || first == 123) {
                    held.removeAll { it / 128 == (status and 15) }
                    reportChord()
                } else if (first == 0x7a && second > 0) transport(Transport.PLAY, timestamp)
            }
        }
    }
    private val receiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            synchronized(this@MidiEngine) {
                stream.accept(msg, offset, count, if (timestamp == 0L) System.nanoTime() else timestamp)
            }
        }
    }
    private val devices = object : MidiManager.DeviceCallback() {
        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            if (device?.info?.id == info.id) {
                closeDevice()
                onDeviceStatus?.invoke("MIDI disconnected")
            }
        }
    }

    init { manager?.registerDeviceCallback(devices, main) }

    @Synchronized
    fun setChordSplit(firstLeadNote: Int) {
        lowestLeadNote = firstLeadNote
        reportChord()
    }

    fun listDevices(): List<MidiDeviceInfo> = manager?.devices?.toList().orEmpty()

    fun open(info: MidiDeviceInfo) {
        closeDevice()
        val request = generation
        manager?.openDevice(info, { opened ->
            if (request != generation) {
                opened?.close()
            } else {
                device = opened
                val output = info.ports.firstOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }
                port = output?.let { opened?.openOutputPort(it.portNumber) }
                port?.connect(receiver)
                onDeviceStatus?.invoke(
                    if (port == null) "Could not open MIDI output"
                    else "Connected: ${info.properties.getString(MidiDeviceInfo.PROPERTY_NAME)}",
                )
            }
        }, main)
    }

    fun close() {
        manager?.unregisterDeviceCallback(devices)
        closeDevice()
    }

    private fun closeDevice() {
        synchronized(this) {
            generation++
            held.clear()
            stream.reset()
            clock = MidiBeatClock()
        }
        runCatching { port?.disconnect(receiver) }
        runCatching { port?.close() }
        runCatching { device?.close() }
        port = null
        device = null
        onChordChanged?.invoke(null)
    }

    private fun reportChord() {
        val chord = ChordDetector.detect(held.map { it % 128 }.filter { it < lowestLeadNote }.toSet())
        deliver { onChordChanged?.invoke(chord) }
    }

    private fun transport(command: Transport, timestamp: Long) {
        timing.acceptMidiTransport(command, clock.beat, timestamp)
        deliver { onTransport?.invoke(command) }
    }

    private fun deliver(action: () -> Unit) {
        val request = generation
        main.post { if (request == generation) action() }
    }
}

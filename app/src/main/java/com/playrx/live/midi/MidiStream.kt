package com.playrx.live.midi

/** MIDI realtime bytes can arrive inside a message and leave running status intact. */
internal class MidiStream(
    private val onMessage: (Int, Int, Int, Long) -> Unit,
) {
    private var status = 0
    private var first = -1
    private var sysex = false

    fun reset() {
        status = 0
        first = -1
        sysex = false
    }

    fun accept(bytes: ByteArray, offset: Int, count: Int, timestamp: Long) {
        for (index in offset until offset + count) {
            val value = bytes[index].toInt() and 0xff
            if (value >= 0xf8) {
                onMessage(value, 0, 0, timestamp)
            } else if (value >= 0x80) {
                first = -1
                sysex = value == 0xf0
                status = if (value < 0xf0 || value == 0xf2) value else 0
            } else if (!sysex && status != 0) {
                if (status shr 4 in 0xc..0xd) {
                    onMessage(status, value, 0, timestamp)
                } else if (first == -1) {
                    first = value
                } else {
                    onMessage(status, first, value, timestamp)
                    first = -1
                    if (status == 0xf2) status = 0
                }
            }
        }
    }
}

data class MidiClockPulse(val bpm: Float, val timestampNanos: Long, val beat: Double?) {
    fun isFresh(now: Long): Boolean = now - timestampNanos in 0..500_000_000L
}

/** Converts 24 MIDI clocks per quarter note to a smoothed tempo and an optional song position. */
internal class MidiBeatClock {
    var beat = 0.0
        private set
    private var lastNanos = 0L
    private var pulseNanos = 0.0
    private var intervals = 0
    private var running = false
    private var positionKnown = false

    fun start() {
        position(0)
        running = true
    }

    fun resume() { running = true }
    fun stop() { running = false }

    fun position(sixteenths: Int) {
        beat = sixteenths / 4.0
        positionKnown = true
    }

    fun tick(timestamp: Long): MidiClockPulse? {
        val position = beat.takeIf { running && positionKnown }
        if (running) beat += 1.0 / 24
        val delta = timestamp - lastNanos
        if (lastNanos != 0L && delta == 0L) return null
        if (lastNanos == 0L || delta !in 7_000_000L..110_000_000L) {
            pulseNanos = 0.0
            intervals = 0
        } else {
            pulseNanos = if (intervals == 0) delta.toDouble()
            else pulseNanos + (delta - pulseNanos) * 0.15
            intervals++
        }
        lastNanos = timestamp
        if (intervals < 4) return null
        return MidiClockPulse((60e9 / (pulseNanos * 24)).toFloat(), timestamp, position)
    }
}

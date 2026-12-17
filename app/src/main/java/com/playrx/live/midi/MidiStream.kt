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
    private var songTicks = 0L
    val beat: Double get() = songTicks / 24.0
    private val times = LongArray(65)
    private var next = 0
    private var count = 0
    private var running = false
    private var positionKnown = false
    private var stoppedWithoutTicks = false

    fun start() {
        position(0)
        resume()
    }

    fun resume() {
        // A style-only source can stop and restart inside the normal gap
        // timeout. Keep the fit only if clocks continued while stopped.
        if (stoppedWithoutTicks) count = 0
        running = true
    }

    fun stop() {
        running = false
        stoppedWithoutTicks = true
    }

    fun position(sixteenths: Int) {
        songTicks = sixteenths.toLong() * 6
        positionKnown = true
    }

    private data class Fit(val period: Double, val uncertainty: Double, val lastTime: Long)

    private fun timeAt(index: Int): Long = times[(next + times.size - count + index) % times.size]

    // Fit arrival time against pulse number. Duplicate timestamps mark batched
    // messages: their positions count, but individual arrival times are unknown.
    private fun fit(start: Int, size: Int): Fit? {
        fun singleton(i: Int): Boolean = (i == 0 || timeAt(i) != timeAt(i - 1)) &&
            (i == count - 1 || timeAt(i) != timeAt(i + 1))
        val range = start until start + size
        val useSingles = range.count(::singleton) >= maxOf(3, size / 2)
        val origin = timeAt(start)
        var n = 0
        var meanX = 0.0
        var meanY = 0.0
        var xx = 0.0
        var xy = 0.0
        var yy = 0.0
        for (i in range) {
            if (useSingles && !singleton(i)) continue
            if (!useSingles && i < count - 1 && timeAt(i) == timeAt(i + 1)) continue
            n++
            val dx = i - meanX
            val y = (timeAt(i) - origin).toDouble()
            val dy = y - meanY
            meanX += dx / n
            meanY += dy / n
            xx += dx * (i - meanX)
            xy += dx * (y - meanY)
            yy += dy * (y - meanY)
        }
        if (n < 2) return null
        val period = xy / xx
        val variance = maxOf(0.0, yy - period * xy) / maxOf(1, n - 2)
        return Fit(period, kotlin.math.sqrt(variance / xx), origin + (meanY + (count - 1 - meanX) * period).toLong())
    }

    fun tick(timestamp: Long): MidiClockPulse? {
        val position = beat.takeIf { running && positionKnown }
        if (running) songTicks++ else stoppedWithoutTicks = false
        if (count > 0) {
            val gap = timestamp - times[(next + times.size - 1) % times.size]
            if (gap < 0 || gap > 250_000_000L) count = 0
        }
        times[next] = timestamp
        next = (next + 1) % times.size
        count = minOf(count + 1, times.size)
        if (count < 3) return null

        // Compare disjoint windows. A genuine change must exceed the timing
        // noise measured on this connection as well as a minimum relative step.
        val recent = 13
        if (count >= recent + 17) {
            val previous = fit(0, count - recent)
            val latest = fit(count - recent, recent)
            if (previous != null && latest != null) {
                val uncertainty = kotlin.math.hypot(previous.uncertainty, latest.uncertainty)
                if (kotlin.math.abs(latest.period - previous.period) > maxOf(previous.period * 0.012, 4.5 * uncertainty)) {
                    count = 5 // Retain pulses after the transition, discard the mixed window.
                }
            }
        }
        val estimate = fit(0, count) ?: return null
        if (estimate.period !in 7_000_000.0..110_000_000.0) return null
        return MidiClockPulse((60e9 / (estimate.period * 24)).toFloat(), minOf(timestamp, estimate.lastTime), position)
    }
}

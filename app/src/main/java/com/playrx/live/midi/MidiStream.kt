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
    private val times = LongArray(49)
    private val recentPeriods = DoubleArray(5)
    private var next = 0
    private var count = 0
    private var running = false
    private var positionKnown = false

    fun start() {
        position(0)
        running = true
    }

    fun resume() { running = true }
    fun stop() { running = false }

    fun position(sixteenths: Int) {
        songTicks = sixteenths.toLong() * 6
        positionKnown = true
    }

    private fun medianPeriod(end: Int): Double {
        for (i in recentPeriods.indices) {
            val newest = (end + times.size - 1 - i) % times.size
            recentPeriods[i] = (times[newest] - times[(newest + times.size - 8) % times.size]) / 8.0
        }
        recentPeriods.sort()
        return recentPeriods[2]
    }

    fun tick(timestamp: Long): MidiClockPulse? {
        val position = beat.takeIf { running && positionKnown }
        if (running) songTicks++
        if (count > 0) {
            val gap = timestamp - times[(next + times.size - 1) % times.size]
            if (gap < 0 || gap > 250_000_000L) count = 0
        }
        times[next] = timestamp
        next = (next + 1) % times.size
        count = minOf(count + 1, times.size)
        if (count < 3) return null

        // Overlapping eight-clock spans reject isolated USB packet jitter.
        // Discard the old tempo history once a majority confirms a step change.
        if (count >= 22) {
            val first = (next + times.size - count) % times.size
            val previous = medianPeriod((first + 13) % times.size)
            val median = medianPeriod(next)
            if (previous > 0 && kotlin.math.abs(median - previous) > previous * 0.018 &&
                recentPeriods[3] - recentPeriods[1] < previous * 0.018) count = 13
        }

        // Fit timestamp against pulse number. USB packets can contain several
        // clocks with one timestamp; each clock still advances song position.
        val oldest = (next + times.size - count) % times.size
        val origin = times[oldest]
        val center = (count - 1) / 2.0
        var covariance = 0.0
        var sum = 0.0
        for (i in 0 until count) {
            val time = (times[(oldest + i) % times.size] - origin).toDouble()
            covariance += (i - center) * time
            sum += time
        }
        val period = if (count in 13..31) medianPeriod(next) else covariance * 12 / (count * (count * count - 1))
        if (period !in 7_000_000.0..110_000_000.0) return null
        val fittedTime = origin + (sum / count + center * period).toLong()
        return MidiClockPulse((60e9 / (period * 24)).toFloat(), minOf(timestamp, fittedTime), position)
    }
}

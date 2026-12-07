package com.playrx.live.midi

import org.junit.Assert.*
import org.junit.Test

class MidiPerformanceTest {
    @Test
    fun realtimeBytesPreserveRunningStatusAcrossUsbPackets() {
        val messages = mutableListOf<Triple<Int, Int, Int>>()
        val stream = MidiStream { status, first, second, _ -> messages.add(Triple(status, first, second)) }
        val packets = listOf(
            byteArrayOf(0x90.toByte(), 60, 0xf8.toByte()),
            byteArrayOf(100, 64, 100, 67, 0xf8.toByte(), 100, 60, 0),
            byteArrayOf(0xf2.toByte(), 8, 0xf8.toByte(), 0, 0xfb.toByte()),
        )
        for (packet in packets) stream.accept(packet, 0, packet.size, 1L)
        assertEquals(
            listOf(Triple(248, 0, 0), Triple(144, 60, 100), Triple(144, 64, 100),
                Triple(248, 0, 0), Triple(144, 67, 100), Triple(144, 60, 0),
                Triple(248, 0, 0), Triple(242, 8, 0), Triple(251, 0, 0)),
            messages,
        )
    }

    @Test
    fun usbClockTracksTempoStartStopAndSongPosition() {
        val clock = MidiBeatClock()
        val period = 20_833_333L
        val origin = 1_000_000_000L
        clock.start()
        var pulse: MidiClockPulse? = null
        (0..96).forEach { pulse = clock.tick(origin + it * period) }
        val last = checkNotNull(pulse)
        assertEquals(120f, last.bpm, 0.01f)
        assertEquals(4.0, last.beat ?: -1.0, 1e-10)
        assertTrue(last.isFresh(last.timestampNanos + 490_000_000L))
        assertFalse(last.isFresh(last.timestampNanos + 510_000_000L))
        clock.stop()
        assertNull(clock.tick(origin + 97 * period)?.beat)
        clock.position(32)
        clock.resume()
        assertEquals(8.0, clock.tick(origin + 98 * period)?.beat ?: -1.0, 1e-10)
    }
}

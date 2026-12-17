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

    @Test
    fun jitterAndBatchedUsbClocksKeepTempoAndBarPosition() {
        val clock = MidiBeatClock()
        clock.start()
        val origin = 1_000_000_000L
        var time = origin.toDouble()
        var packetTime = origin
        for (i in 0..384) {
            val bpm = if (i < 192) 130 else 145
            time += 60e9 / (bpm * 24)
            val jitter = if (i % 2 == 0) 1_700_000 else -1_700_000
            if (i % 13 != 1) packetTime = time.toLong() + jitter
            val pulse = clock.tick(packetTime) ?: continue
            assertEquals(i / 24.0, pulse.beat!!, 1e-10)
            if (i in 49..191 || i >= 242) assertEquals(bpm.toFloat(), pulse.bpm, 0.45f)
        }
    }

    @Test fun locksWithinTwoIntervalsAndTracksSmallAndLargeTempoSteps() {
        val clock = MidiBeatClock()
        clock.start()
        var now = 1_000_000_000L
        var ticks = 0
        for (tempo in listOf(130, 135, 145, 110)) {
            repeat(96) { i ->
                now += (60e9 / (24 * tempo)).toLong()
                val jitter = if (ticks % 2 == 0) 900_000L else -900_000L
                val pulse = clock.tick(now + jitter)
                if (ticks >= 2) {
                    assertNotNull(pulse)
                    assertEquals(ticks / 24.0, pulse!!.beat!!, 1e-10)
                    if (i >= 12) assertEquals("pulse $i at $tempo BPM", tempo.toFloat(), pulse.bpm, 0.65f)
                }
                ticks++
            }
        }
    }

    @Test fun quickRestartDoesNotCountSilentTimeAsPartOfTheNewTempo() {
        val clock = MidiBeatClock()
        var now = 1_000_000_000L
        clock.start()
        repeat(96) { clock.tick(now); now += 25_000_000L }
        clock.stop()
        now += 140_000_000L // Shorter than the ordinary gap timeout.
        clock.start()
        val pulse = (0..2).map { clock.tick(now + it * 20_000_000L) }.last()!!
        assertEquals(125f, pulse.bpm, 0.01f)
        assertEquals(2 / 24.0, pulse.beat!!, 1e-10)
    }

    @Test fun continuousIdleClockStillProvidesTempoOnFirstDownbeat() {
        val clock = MidiBeatClock()
        var now = 1_000_000_000L
        repeat(96) { clock.tick(now); now += 20_000_000L }
        clock.start()
        val pulse = clock.tick(now)!!
        assertEquals(125f, pulse.bpm, 0.01f)
        assertEquals(0.0, pulse.beat!!, 1e-10)
    }

    @Test fun fastSteadyTemposResistRandomJitterAndBatchedDelivery() {
        for (tempo in listOf(90, 130, 160, 200, 240)) {
            val clock = MidiBeatClock()
            val random = java.util.Random(912)
            val period = (60e9 / (24 * tempo)).toLong()
            var time = 1_000_000_000L
            var delivery = time
            clock.start()
            repeat(1000) { tick ->
                time += period
                if (tick % 17 != 1) delivery = time + random.nextInt(2_800_001) - 1_400_000
                val pulse = clock.tick(delivery)
                if (tick > 65) {
                    assertNotNull(pulse)
                    assertEquals(tick / 24.0, pulse!!.beat!!, 1e-10)
                    assertEquals("pulse $tick at $tempo BPM", tempo.toFloat(), pulse.bpm, 0.7f)
                }
            }
        }
    }
}

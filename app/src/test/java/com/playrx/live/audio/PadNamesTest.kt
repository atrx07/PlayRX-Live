package com.playrx.live.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PadNamesTest {
    @Test fun blankProjectsHaveUniqueColorAndRowNames() {
        val names = PadNames()
        assertEquals("R1", names[0])
        assertEquals("Y1", names[2])
        assertEquals("P2", names[13])
        assertEquals("V4", names[30])
        assertEquals("B6", names[47])
        assertEquals(48, (0..47).map { names[it] }.distinct().size)
    }

    @Test fun namesSurviveProjectRoundTripWithoutAnAssignedSample() {
        val names = PadNames().rename(2, "  B♭ · \"Lead\" [1], {}  ").rename(47, "Crash")
        val data = ArrangerStarter.project().copy(padNames = names)
        val restored = checkNotNull(ProjectFile.fromJson(ProjectFile.toJson(data)))
        assertEquals(data, restored)
        assertEquals("B♭ · \"Lead\" [1], {}", restored.padNames[2])
        assertEquals("Y1", restored.padNames.rename(2, "  ")[2])
        assertEquals("Crash", restored.padNames[47])
    }

    @Test fun templatesAndOldFilesRetainInstrumentNames() {
        for (project in listOf(NightDriveDemo.project(), ArrangerStarter.project())) {
            val restored = checkNotNull(ProjectFile.fromJson(ProjectFile.toJson(project)))
            assertEquals("Kick 1", restored.padNames[0])
            assertEquals("Pad 1", restored.padNames.rename(5, "Bed").rename(5, "")[5])
        }
        assertEquals("Snare 1", ProjectFile.fromJson("""{"name":"Legacy"}""")!!.padNames[1])
    }
}

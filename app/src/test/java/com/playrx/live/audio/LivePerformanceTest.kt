package com.playrx.live.audio

import com.playrx.live.midi.ChordDetector
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class LivePerformanceTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun queuedProjectKeepsClockAndTakeWhileRestoringMix() {
        val engine = PlaybackEngine()
        val current = ArrangerStarter.project()
        assertTrue(engine.loadProject(current) { null })
        engine.setRecordMode(RecordMode.MASTER)
        engine.launchScene(current.liveScenes.first())
        val block = ShortArray(1024)
        repeat(50) { engine.renderBlock(block) }
        val mix = ProjectMix(
            columns = List(8) { if (it == 3) MixStrip(0.37f, muted = true) else MixStrip() },
            fx = FxState(delayEnabled = true, beatRepeat = BeatRepeat.QUARTER),
        )
        val next = checkNotNull(ProjectFile.fromJson(ProjectFile.toJson(current.copy(name = "Second", mixer = mix))))
        assertEquals(mix, next.mixer)
        val prepared = checkNotNull(engine.prepareProject(next) { null })
        var switched: String? = null
        val bars = mutableListOf<Int>()
        engine.onProjectSwitched = { switched = it.name }
        engine.onTransportPositionChanged = { bar, _, _ -> bars.add(bar) }
        assertTrue(engine.queueProject(prepared))
        repeat(100) { engine.renderBlock(block) }
        assertNull(switched)
        repeat(50) { engine.renderBlock(block) }
        assertEquals("Second", switched)
        assertEquals(2, bars.last())
        assertTrue(engine.isPlaying)
        assertEquals(mix, engine.snapshotMixer())
        assertEquals(200 * 512, engine.finishMasterRecording()?.frames)
    }

    @Test
    fun multibarPatternsRoundTripAndRecordInTheirSecondBar() {
        val store = SequenceStore()
        store.updateSelected { it.withBars(4) }
        assertEquals(18, store.recordTap(1, 4.5))
        val saved = checkNotNull(Sequence.fromJson(store.selected()!!.toJson()))
        assertEquals(4, saved.bars)
        assertTrue(saved.cell(1, 18).on)
        assertEquals(4, saved.withBars(1).bars)
        assertEquals(2, saved.withBars(2).bars)
    }

    @Test
    fun offlineMixAndStemsHaveTheSameStereoLength() {
        val song = SongTimeline(2).apply { addClip(0, 2, 1, 0, "Kick") }
        val oneShot = Sequence("seq-1", "One bar", loop = false)
        val project = ArrangerStarter.project().copy(
            bpm = 180f, sequencesJson = "[${oneShot.toJson()}]", songJson = song.toJson(), followLiveChords = false,
        )
        val folder = files.newFolder()
        val mix = folder.resolve("mix.wav")
        val stems = folder.resolve("stems.zip")
        assertTrue(SongBounce.export(mix, false, project) { null })
        assertEquals(WavWriter.WavInfo(44100, 2, 117600), WavWriter.readInfo(mix))
        assertTrue(mix.readBytes().drop(44).any { it != 0.toByte() })
        assertTrue(SongBounce.export(stems, true, project) { null })
        ZipFile(stems).use { zip ->
            assertEquals(8, zip.size())
            for (entry in zip.entries()) {
                val wav = zip.getInputStream(entry).use { it.readBytes() }
                assertEquals(mix.length().toInt(), wav.size)
                assertEquals(2, wav[22].toInt())
                val audible = wav.drop(44).any { it != 0.toByte() }
                assertEquals(entry.name == "1-Kick.wav", audible)
            }
        }
    }

    @Test
    fun stereoDecodesAndStaysPhaseLinkedAtNativeAndChangedTempo() {
        val size = 44100
        val bytes = ByteBuffer.allocate(44 + size * 4).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + size * 4)
        bytes.put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
        bytes.putInt(44100).putInt(176400).putShort(4).putShort(16)
        bytes.put("data".toByteArray()).putInt(size * 4)
        repeat(size) { frame ->
            val s = (15_000 * sin(2 * PI * 220 * frame / 44100)).toInt()
            bytes.putShort(s.toShort()).putShort((-s).toShort())
        }
        val source = checkNotNull(SampleEngine.parseWav(bytes.array())).pcm
        assertTrue(source.left.any { it > 0.4f })
        assertNotNull(source.right)
        for (tempo in listOf(0.8, 1.0, 1.2)) {
            val rendered = SampleEngine.timeStretch(source, tempo)
            val right = checkNotNull(rendered.right)
            assertEquals((size / tempo).toInt(), rendered.size)
            assertTrue(rendered.left.any { it > 0.3f })
            assertTrue(rendered.left.indices.all { rendered.left[it] == -right[it] })
        }
        val engine = PlaybackEngine()
        val info = SampleInfo("wide", "wide.wav", "wide.wav", 44100, 2, size, null, null, SampleCategory.PAD)
        engine.assignImportedSample(5, source, PadSample(5, "wide"), info)
        engine.triggerOneShot(5)
        val out = ShortArray(2048)
        engine.renderBlock(out)
        assertTrue(out.any { it > 0 })
        assertTrue((0 until out.size / 2).all { out[it * 2].toInt() == -out[it * 2 + 1].toInt() })
    }

    @Test
    fun starterChangesSceneAtBarAndRecordsContinuously() {
        val engine = PlaybackEngine()
        val project = checkNotNull(ProjectFile.fromJson(ProjectFile.toJson(ArrangerStarter.project())))
        assertEquals(listOf("Verse", "Chorus"), project.liveScenes.map { it.name })
        assertTrue(project.followLiveChords)
        assertTrue(engine.loadProject(project) { null })
        engine.setFollowLiveChords(true)
        engine.setRecordMode(RecordMode.MASTER)
        val events = mutableListOf<Pair<String?, String?>>()
        engine.onSceneChanged = { active, queued -> events.add(active to queued) }
        assertTrue(engine.launchScene(project.liveScenes[0]))
        val block = ShortArray(512 * 2)
        repeat(50) { engine.renderBlock(block) }
        assertTrue(engine.launchScene(project.liveScenes[1]))
        repeat(100) { engine.renderBlock(block) }
        assertEquals("Verse", engine.selectedSequence()?.name)
        repeat(50) { engine.renderBlock(block) }
        assertEquals("Chorus", engine.selectedSequence()?.name)
        assertEquals(listOf("verse" to null, "verse" to "chorus", "chorus" to null), events)
        assertTrue(engine.isPlaying)
        val recorded = checkNotNull(engine.finishMasterRecording())
        assertEquals(200 * 512, recorded.frames)
        assertTrue(recorded.samples.take(recorded.frames * 2).any { it != 0.toShort() })
    }

    @Test
    fun generatedPartChangesThirdOnTheNextBeat() {
        val engine = PlaybackEngine()
        val patternId = checkNotNull(engine.selectedSequence()).id
        // Solo the harmony column so the test measures actual generated parts.
        engine.setColumnSolo(4, true)
        for (step in listOf(0, 4)) {
            engine.setStepCell(4, step, StepCell(on = true, durationBeats = 0.8f))
        }
        engine.setFollowLiveChords(true)
        engine.launchScene(LiveScene("s", "Test", patternId))
        fun render(blocks: Int): DoubleArray {
            val pcm = ShortArray(1024)
            return DoubleArray(blocks * 512).also { output ->
                repeat(blocks) { n ->
                    engine.renderBlock(pcm)
                    repeat(512) { i -> output[n * 512 + i] = pcm[i * 2].toDouble() }
                }
            }
        }
        fun energy(signal: DoubleArray, frequency: Double): Double {
            var real = 0.0
            var imag = 0.0
            for (i in signal.indices) {
                val angle = i * 2 * PI * frequency / 44100
                real += signal[i] * cos(angle)
                imag += signal[i] * sin(angle)
            }
            return real * real + imag * imag
        }
        val major = render(24)
        engine.setLiveChord(checkNotNull(ChordDetector.detect(setOf(48, 51, 55))))
        render(22)
        val minor = render(23)
        assertTrue(energy(major, 164.81) > 4 * energy(major, 155.56))
        assertTrue(energy(minor, 155.56) > 4 * energy(minor, 164.81))
    }

    @Test
    fun runningImportedLoopFollowsChordRootAndDrumsStayAtSourcePitch() {
        val bb = 233.08188
        val c = 261.62557
        for (pad in listOf(4, 0)) {
            val engine = PlaybackEngine()
            val src = SampleEngine.sineTone(bb, 1.0)
            val info = SampleInfo("bb", "Bb", "bb.wav", 44100, 1, src.size, null, 10,
                SampleStore.categoryForColumn(pad))
            engine.assignImportedSample(pad, src,
                PadSample(pad, "bb", PlayMode.LOOP, snapToTempo = false, followProjectKey = false), info)
            engine.setFollowLiveChords(true)
            engine.triggerPad(pad)
            val block = ShortArray(512 * 2)
            fun powerRatio(): Double {
                repeat(4) { engine.renderBlock(block) } // allow the overlap to settle
                val signal = DoubleArray(8192)
                repeat(16) { n ->
                    engine.renderBlock(block)
                    for (i in 0 until 512) signal[n * 512 + i] = block[i * 2].toDouble()
                }
                fun power(hz: Double): Double {
                    var re = 0.0
                    var im = 0.0
                    for (i in signal.indices) {
                        val angle = i * 2 * PI * hz / 44100
                        re += signal[i] * cos(angle)
                        im += signal[i] * sin(angle)
                    }
                    return re * re + im * im
                }
                return power(c) / power(bb)
            }
            assertTrue(powerRatio() < 0.1)
            engine.setLiveChord(checkNotNull(ChordDetector.detect(setOf(48, 52, 55))))
            val ratio = powerRatio()
            assertTrue("pad=$pad C/B-flat energy=$ratio", if (pad == 4) ratio > 10 else ratio < 0.1)
            assertEquals(setOf(pad), engine.activeLoopPads())
            engine.setFollowLiveChords(false)
            assertTrue(powerRatio() < 0.1)
        }
    }

    @Test
    fun externalClockCorrectsAWholeBarAtOutputPresentationTime() {
        val engine = PlaybackEngine()
        engine.setMidiClockEnabled(true)
        engine.setPlaying(true)
        var bar = 0
        var beat = 0
        engine.onTransportPositionChanged = { b, q, _ -> bar = b; beat = q }
        val now = 1_000_000_000L
        engine.acceptMidiClock(com.playrx.live.midi.MidiClockPulse(120f, now, 7.9))
        engine.renderBlock(ShortArray(1024), now, now + 60_000_000L)
        assertEquals(3, bar)
        assertEquals(1, beat)
        engine.seekMidiClock(0.0)
        engine.renderBlock(ShortArray(1024), now + 20_000_000L)
        assertEquals(1, bar)
        assertEquals(1, beat)
    }

    @Test
    fun drumDownbeatsReachTheSimulatedOutputWithTheKeyboard() {
        val engine = PlaybackEngine()
        val rate = SampleBank.SAMPLE_RATE
        val bpm = 130f
        val beatFrames = rate * 60.0 / bpm
        val origin = 1_000_000_000L
        val queuedFrames = 1024
        val click = FloatArray(512) { if (it < 32) 0.8f else 0f }
        engine.assignImportedSample(0, click, PadSample(0, "kick", snapToTempo = false),
            SampleInfo("kick", "Kick", "kick.wav", rate, 1, click.size, null, null, SampleCategory.DRUM))
        engine.setStepCell(0, 0, StepCell(on = true))
        engine.setMidiClockEnabled(true)
        engine.setPlaying(true)
        val pcm = ShortArray(256)
        var tick = 0
        var wasLoud = false
        val attacks = mutableListOf<Int>()
        for (frame in 0 until (beatFrames * 17).toInt() step 128) {
            val now = origin + (frame * 1e9 / rate).toLong()
            while (tick * beatFrames / 24 <= frame) {
                val time = origin + (tick * 60e9 / (24 * bpm)).toLong()
                engine.acceptMidiClock(com.playrx.live.midi.MidiClockPulse(bpm, time, tick / 24.0))
                tick++
            }
            engine.renderBlock(pcm, now, now + (queuedFrames * 1e9 / rate).toLong())
            for (i in 0 until 128) {
                val loud = pcm[2 * i] > 1000
                if (loud && !wasLoud) attacks.add(frame + i + queuedFrames)
                wasLoud = loud
            }
        }
        assertEquals(5, attacks.size)
        for (bar in 1..4) {
            val error = kotlin.math.abs(attacks[bar] - bar * 4 * beatFrames)
            assertTrue("bar=${bar + 1} error=$error frames", error <= 130)
        }
    }

    @Test fun armedLoopStartsOnFirstKeyboardDownbeat() {
        val engine = PlaybackEngine()
        engine.setMidiClockEnabled(true)
        engine.setPlaying(true)
        repeat(20) { engine.renderBlock(ShortArray(1024)) }
        val pad = 5
        engine.triggerPad(pad)
        assertTrue(pad in engine.armedLoopPads())
        val scene = LiveScene("armed", "Armed", engine.sequenceStore.list().first().id, listOf(7))
        assertTrue(engine.launchScene(scene))
        val t = 2_000_000_000L
        engine.startMidiTransport(0.0, t)
        engine.renderBlock(ShortArray(256), t, t)
        assertEquals(setOf(pad, 7), engine.activeLoopPads())
    }
}

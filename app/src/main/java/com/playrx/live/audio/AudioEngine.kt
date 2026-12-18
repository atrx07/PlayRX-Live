package com.playrx.live.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.playrx.live.midi.ChordDetector
import com.playrx.live.midi.MidiClockPulse
import com.playrx.live.midi.MidiEngine
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Functional audio core for PlayRX Live (Phase 1).
 *
 * No external sample files are needed: every sound is synthesized in code,
 * so the app is fully open-source with no sample-licensing problem.
 *
 * Architecture (deliberately simple and BPM-accurate):
 * - One AudioTrack streaming thread mixes everything. Pads 0-15 are one-shot
 *   sounds (drums + bass notes) triggered immediately.
 * - Pads 16-23 are LOOP pads. A loop pad is not a rendered WAV — it is a
 *   16-step pattern that repeats every bar while the pad is active. Because
 *   patterns are triggered from the transport clock, changing BPM never
 *   drifts a loop out of sync (a pre-rendered loop would).
 * - The step sequencer (drum pads 0-7, 16 steps each) runs on the same clock.
 * - A simple feedback delay (dotted-eighth at the current BPM) is the v1 FX.
 *
 * MIDI is NOT handled here — MidiEngine feeds chord/transport events in,
 * and this engine only plays sound. MIDI hardware testing comes later.
 *
 * Known v1 limitation: the audio path is AudioTrack (Kotlin), not the
 * native Oboe path. That is a latency trade-off for getting a working,
 * compilable engine now; Oboe replaces this mixer in a later phase without
 * changing the pad/pattern API.
 */
object SampleBank {
    const val SAMPLE_RATE = 44100

    // 8x6 grid, familiar to Remixlive users, PlayRX's own sounds and names.
    // Columns are instrument types; rows are variations 1..6.
    // Pad index = row * 8 + column.
    const val COLUMNS = 8
    const val ROWS = 6
    const val PAD_COUNT = 48
    val COLUMN_NAMES = listOf("Kick", "Snare", "Tops", "Bass", "Synth", "Pad", "Vox", "FX")
    val PAD_NAMES: List<String> = (0 until ROWS).flatMap { row ->
        COLUMN_NAMES.map { col -> "$col ${row + 1}" }
    }

    fun columnOf(pad: Int): Int = pad % COLUMNS
    fun rowOf(pad: Int): Int = pad / COLUMNS
    fun isLoopPad(pad: Int): Boolean = columnOf(pad) in listOf(5, 7)
    fun isDrumPad(pad: Int): Boolean = columnOf(pad) in listOf(0, 1, 2)

    // Internal (non-grid) samples used by loop patterns.
    const val SYNTH_STAB = 100
    const val PAD_CHORD = 101
    const val DRONE = 102

    private val BASS_FREQS = doubleArrayOf(
        65.41, 73.42, 82.41, 87.31, 98.00, 110.00, 123.47, 130.81
    )

    private fun noiseBuffer(seconds: Double, seed: Long): FloatArray {
        val n = (seconds * SAMPLE_RATE).toInt()
        val rnd = java.util.Random(seed)
        val out = FloatArray(n)
        var last = 0f
        for (i in out.indices) {
            // Slight high-pass (difference) so hats/crash are bright, not rumbly.
            val white = rnd.nextFloat() * 2f - 1f
            val hp = white - last * 0.7f
            last = white
            out[i] = hp
        }
        return out
    }

    private fun sineNote(freq: Double, seconds: Double, decay: Double): FloatArray {
        val n = (seconds * SAMPLE_RATE).toInt()
        val out = FloatArray(n)
        for (i in out.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            out[i] = (sin(2 * PI * freq * t) * exp(-t * decay)).toFloat()
        }
        return out
    }

    private fun mixInto(dst: FloatArray, src: FloatArray, offset: Int, vol: Float) {
        for (i in src.indices) {
            val d = offset + i
            if (d in dst.indices) dst[d] += src[i] * vol
        }
    }

    fun oneShot(index: Int): FloatArray {
        if (index in 0 until PAD_COUNT) return oneShotPad(index)
        return when (index) {
            SYNTH_STAB -> { // C major stab (legacy internal sample)
                val n = (0.6 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                val freqs = doubleArrayOf(261.63, 329.63, 392.00)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    var v = 0.0
                    for (f in freqs) v += sin(2 * PI * f * t)
                    out[i] = (v / 3.0 * exp(-t * 6)).toFloat()
                }
                out
            }
            PAD_CHORD -> {
                val n = (2.0 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                val freqs = doubleArrayOf(261.63, 329.63, 392.00, 523.25)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val attack = minOf(1.0, t / 0.15)
                    var v = 0.0
                    for (f in freqs) v += sin(2 * PI * f * t)
                    out[i] = (v / 4.0 * attack * exp(-t * 1.2)).toFloat()
                }
                out
            }
            DRONE -> {
                val n = (2.0 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    out[i] = ((sin(2 * PI * 55 * t) + 0.5 * sin(2 * PI * 110 * t)) * 0.4 * exp(-t * 0.8)).toFloat()
                }
                out
            }
            else -> FloatArray(0)
        }
    }

    private fun oneShotPad(pad: Int): FloatArray {
        val col = columnOf(pad)
        val row = rowOf(pad)
        return when (col) {
            0 -> { // Kick: pitch drop, row varies depth/decay
                val n = (0.35 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val freq = 50.0 + (100 - row * 10).toDouble() * exp(-t * (25 - row * 2).toDouble())
                    phase += 2 * PI * freq / SAMPLE_RATE
                    out[i] = (sin(phase) * exp(-t * (9 - row).toDouble())).toFloat()
                }
                out
            }
            1 -> { // Snare: noise + body
                val noise = noiseBuffer(0.25, (11 + row).toLong())
                val body = sineNote(190.0 - row * 10.0, 0.25, 18.0)
                val out = FloatArray(noise.size)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    out[i] = (noise[i] * exp(-t * 14).toFloat() * 0.7f + body[i] * 0.6f)
                }
                out
            }
            2 -> { // Tops: even rows closed hat, odd rows open hat
                val noise = noiseBuffer(if (row % 2 == 0) 0.06 else 0.35, (22 + row).toLong())
                val out = FloatArray(noise.size)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    out[i] = (noise[i] * exp(-t * (if (row % 2 == 0) 90.0 else 12.0))).toFloat()
                }
                out
            }
            3 -> { // Bass: C D E F G A across rows
                val freq = BASS_FREQS[row]
                val n = (0.5 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val v = sin(2 * PI * freq * t) + 0.3 * sin(2 * PI * freq * 2 * t)
                    out[i] = (v * exp(-t * 5) * 0.7).toFloat()
                }
                out
            }
            4 -> { // Synth stab: root transposed by row (C scale)
                val root = BASS_FREQS[row] * 4
                val n = (0.6 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                val freqs = doubleArrayOf(root, root * 1.25, root * 1.5)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    var v = 0.0
                    for (f in freqs) v += sin(2 * PI * f * t)
                    out[i] = (v / 3.0 * exp(-t * 6)).toFloat()
                }
                out
            }
            5 -> { // Pad chord: sustained, row varies root
                val root = BASS_FREQS[row] * 4
                val n = (2.0 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                val freqs = doubleArrayOf(root, root * 1.25, root * 1.5, root * 2)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val attack = minOf(1.0, t / 0.15)
                    var v = 0.0
                    for (f in freqs) v += sin(2 * PI * f * t)
                    out[i] = (v / 4.0 * attack * exp(-t * 1.2)).toFloat()
                }
                out
            }
            6 -> { // Vox: sine + vibrato, row varies pitch
                val freq = 300.0 + row * 50.0
                val n = (0.8 * SAMPLE_RATE).toInt()
                val out = FloatArray(n)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val vib = sin(2 * PI * 5 * t) * 8
                    out[i] = (sin(2 * PI * (freq + vib) * t) * exp(-t * 3)).toFloat()
                }
                out
            }
            7 -> { // FX: noise sweep, row varies length
                val noise = noiseBuffer(0.4 + row.toDouble() * 0.2, (55 + row).toLong())
                val out = FloatArray(noise.size)
                for (i in out.indices) {
                    val t = i.toDouble() / SAMPLE_RATE
                    out[i] = (noise[i] * exp(-t * (3 + row).toDouble())).toFloat()
                }
                out
            }
            else -> FloatArray(0)
        }
    }

    /** Loop patterns: loop pad -> list of (step 0..15, pad sample index). */
    fun loopPattern(pad: Int): List<Pair<Int, Int>> {
        if (!isLoopPad(pad)) return emptyList()
        val row = rowOf(pad)
        val kick = row * COLUMNS + 0
        val snare = row * COLUMNS + 1
        val tops = row * COLUMNS + 2
        val bass = row * COLUMNS + 3
        val synth = row * COLUMNS + 4
        return when (columnOf(pad)) {
            5 -> listOf(0 to kick, 4 to kick, 8 to kick, 12 to kick, 4 to snare, 12 to snare, 0 to tops, 2 to tops, 4 to tops, 6 to tops, 8 to tops, 10 to tops, 12 to tops, 14 to tops, 0 to synth, 8 to bass)
            else -> listOf(0 to kick, 3 to kick, 6 to kick, 10 to kick, 4 to snare, 12 to snare, 1 to tops, 5 to tops, 9 to tops, 13 to tops, 0 to synth)
        }
    }
}

data class PadTuning(val chord: String?, val semitones: Int, val outputKey: Int?)

class PlaybackEngine : MidiEngine.TimingTarget {
    // Playback mutations and rendering share the engine monitor. Each block
    // observes one state, and AudioTrack writes and sample processing stay outside it.
    @Volatile
    var bpm: Float = 120f
        private set
    @Volatile var isPlaying: Boolean = false
        private set
    @Volatile @set:Synchronized var masterVolume: Float = 0.8f

    /** FX panel state (2026-11-08, see FxEngine.kt). The mixer
     * reads it every block; the UI writes it through the setters
     * below so beat-repeat enable/disable can freeze its slice. */
    @Volatile var fxState: FxState = FxState()
        private set
    // Per-column filter state, stereo (see the mixer: pan is real
    // stereo since 2026-11-08, so each side has its own state).
    private val columnFilterYL = FloatArray(8)
    private val columnFilterYR = FloatArray(8)
    private var masterFilterYL = 0f
    private var masterFilterYR = 0f
    private val repeatBuf = FloatArray(SampleBank.SAMPLE_RATE * 10)
    private val repeatRight = FloatArray(repeatBuf.size)
    private var repeatWritePos = 0
    private var repeatStartPos = 0
    private var repeatLenFrames = 0
    private var repeatActive = false

    @Synchronized
    fun setDelayEnabled(enabled: Boolean) {
        fxState = fxState.copy(delayEnabled = enabled)
    }

    @Synchronized
    fun setDelayDivision(beats: Float) {
        fxState = fxState.copy(delayDivisionBeats = beats.coerceIn(0.25f, 2f))
    }

    @Synchronized
    fun setDelayMix(mix: Float) {
        fxState = fxState.copy(delayMix = mix.coerceIn(0f, 1f))
    }

    @Synchronized
    fun setDelayFeedback(feedback: Float) {
        fxState = fxState.copy(delayFeedback = feedback.coerceIn(0f, 0.95f))
    }

    /** Enabling freezes the slice that just played (length =
     * the division at the current BPM) and stutters it until Off. */
    @Synchronized
    fun setBeatRepeat(repeat: BeatRepeat) {
        if (repeat == fxState.beatRepeat) return
        fxState = fxState.copy(beatRepeat = repeat)
        if (repeat == BeatRepeat.OFF) {
            repeatActive = false
        } else {
            repeatLenFrames = FxMath.divisionFrames(repeat.beats, bpm, SampleBank.SAMPLE_RATE)
            repeatStartPos = ((repeatWritePos - repeatLenFrames) % repeatBuf.size + repeatBuf.size) % repeatBuf.size
            repeatActive = true
        }
    }

    @Synchronized
    fun setBeatRepeatMix(mix: Float) {
        fxState = fxState.copy(beatRepeatMix = mix.coerceIn(0f, 1f))
    }

    @Synchronized
    fun setMasterFilterCutoff(hz: Float) {
        fxState = fxState.copy(masterFilterCutoffHz = hz.coerceIn(0f, 18000f))
    }

    @Synchronized
    fun setColumnSend(col: Int, value: Float) {
        if (col in 0..7) fxState = fxState.withColumnSend(col, value)
    }

    @Synchronized
    fun setColumnFilter(col: Int, hz: Float) {
        if (col in 0..7) fxState = fxState.withColumnFilter(col, hz)
    }

    /** XY pad: X = master filter cutoff (log 80..18000 Hz),
     * Y = delay mix (0..1, top = 1). */
    @Synchronized
    fun setXy(x: Float, y: Float) {
        fxState = fxState.copy(
            masterFilterCutoffHz = FxMath.xyToCutoff(x),
            delayMix = y.coerceIn(0f, 1f),
        )
    }

    var onStepChanged: ((Int) -> Unit)? = null
    /** Bar (1-based), beat in bar (1..4), progress through the bar 0..1. */
    var onTransportPositionChanged: ((Int, Int, Float) -> Unit)? = null
    var onLoopsChanged: (() -> Unit)? = null
    var onMasterCaptureLimitReached: (() -> Unit)? = null

    // Sequencer: the selected sequence's cells are the pattern.
    // Every step is a StepCell (velocity / offset / duration /
    // roll / pitch), and the store holds the whole sequence list
    // (see Sequencer.kt).
    @Volatile var sequenceStore = SequenceStore()
        private set

    // SONG timeline (2026-11-08, see SongEngine.kt): the
    // arrangement drives loop pads while the transport runs in
    // SONG. songEnabled is set by the UI from the selected tab —
    // the timeline must not hijack pads while the player is in
    // LOOP / DRUM / SEQ. songActivePads are the pads the song
    // itself started, so leaving SONG (or a clip ending) stops
    // exactly those, never a pad the player tapped by hand — with
    // one honest exception, noted in docs/SONG.md: a pad the song
    // started is stopped by the song at the clip end even if the
    // player tapped it too in the meantime.
    @Volatile var songTimeline = SongTimeline()
        private set
    var songEnabled: Boolean = false
        private set
    private var songActivePads = mutableSetOf<Int>()
    private var lastSongBar = 1

    @Synchronized
    fun setSongEnabled(enabled: Boolean) {
        if (songEnabled == enabled) return
        songEnabled = enabled
        if (!enabled) {
            for (pad in songActivePads) stopLoopPad(pad)
            songActivePads.clear()
            onLoopsChanged?.invoke()
        } else if (isPlaying) {
            updateSongClips((totalBeats / 4).toInt() + 1)
        }
    }

    /** Start/stop loop pads for [bar] (1-based, transport bar).
     * Loop pads start for their clip's bars; one-shot pads fire
     * once at the clip's start. Called on every bar change while
     * the transport runs in SONG. */
    @Synchronized
    fun updateSongClips(bar: Int) {
        if (!songEnabled) return
        val songBar = ((bar - 1) % songTimeline.lengthBars.coerceAtLeast(1)) + 1
        val active = songTimeline.clipsAtBar(songBar)
        val want = active.map { it.pad }.toSet()
        for (pad in songActivePads - want) stopLoopPad(pad)
        for (clip in active) {
            val pad = clip.pad
            if (pad in songActivePads) continue
            val assignment = importedPads[pad]?.assignment
            val isLooping = assignment?.playMode == PlayMode.LOOP ||
                (assignment == null && SampleBank.isLoopPad(pad))
            if (isLooping) {
                if (pad !in activeLoops) startLoopPad(pad, importedSampleFor(pad))
            } else {
                triggerSample(pad, 0.9f, pad)
            }
        }
        songActivePads = want.toMutableSet()
        onLoopsChanged?.invoke()
    }
    @Volatile @set:Synchronized var isRecording: Boolean = false

    // Recording modes (2026-11-08, Projects slice): the Rec dropdown.
    // DRUMS is the old isRecording path (pad taps -> sequence).
    // SONG captures loop taps as timeline clips. MASTER captures
    // the live mix to a WAV (see finishMasterRecording).
    @Volatile var recordMode: RecordMode = RecordMode.OFF
        private set
    private val songRecordStarts = mutableMapOf<Int, Int>()
    private var masterCapture: ShortArray? = null
    private var masterFrames = 0
    /** Five minutes of stereo 44.1 kHz, stored as 16-bit PCM. */
    private val maxMasterFrames = SampleBank.SAMPLE_RATE * 60 * 5
    @Volatile var masterRecording: Boolean = false
        private set
    @Volatile var masterCaptureFull: Boolean = false
        private set

    fun setRecordMode(mode: RecordMode) {
        if (recordMode == mode) return
        val capture = if (mode == RecordMode.MASTER) ShortArray(maxMasterFrames * 2) else null
        synchronized(this) {
            if (recordMode == mode) return
            if (recordMode == RecordMode.SONG) closeSongRecordClips()
            recordMode = mode
            isRecording = (mode == RecordMode.DRUMS)
            masterCapture = capture
            masterFrames = 0
            if (mode == RecordMode.MASTER) masterCaptureFull = false
            masterRecording = (capture != null)
        }
    }

    /** Freeze the take for export. It stays available until the mode changes,
     * so a failed write can be retried. */
    @Synchronized
    internal fun finishMasterRecording(): MasterRecording? {
        masterRecording = false
        val capture = masterCapture ?: return null
        return if (masterFrames < SampleBank.SAMPLE_RATE / 10) null
        else MasterRecording(capture, masterFrames)
    }

    private fun rawBarNow(): Int = (totalBeats / 4).toInt() + 1

    /** A stop on a downbeat leaves the new bar free for the next clip. */
    private fun closeSongRecordClip(pad: Int, endBeat: Double = totalBeats) {
        val startRaw = songRecordStarts.remove(pad) ?: return
        val lenBars = songTimeline.lengthBars.coerceAtLeast(1)
        val startBar = ((startRaw - 1) % lenBars) + 1
        val lastBar = kotlin.math.ceil((endBeat - 1e-9) / 4).toInt()
        val length = (lastBar - startRaw + 1).coerceIn(1, lenBars - startBar + 1)
        songTimeline.addClip(SampleBank.columnOf(pad), startBar, length, pad, SampleBank.PAD_NAMES[pad])
    }

    private fun closeSongRecordClips() {
        for (pad in songRecordStarts.keys.toList()) closeSongRecordClip(pad)
    }

    /** Pads with imported samples: pad -> (sampleId, assignment).
     * Projects persist this; the sample files stay in SampleStore. */
    fun importedPadAssignments(): Map<Int, Pair<String, PadSample>> =
        importedPads.mapValues { (_, v) -> v.info.id to v.assignment }

    fun sequences(): List<Sequence> = sequenceStore.list()
    fun selectedSequence(): Sequence? = sequenceStore.selected()
    fun createSequence(): Sequence = sequenceStore.create()
    fun deleteSequence(id: String): Boolean = sequenceStore.delete(id)
    @Synchronized
    fun selectSequence(id: String): Boolean {
        if (!sequenceStore.select(id)) return false
        sequenceStartBar = (totalBeats / 4).toInt()
        lastStep = -1
        return true
    }

    @Synchronized
    fun resizeSequence(bars: Int): Boolean {
        val current = sequenceStore.selected() ?: return false
        val resized = current.withBars(bars)
        if (resized === current) return false
        sequenceStore.updateSelected { resized }
        lastStep = -1
        return true
    }

    @Synchronized
    fun duplicateSequence() {
        val source = sequenceStore.selected() ?: return
        val copy = sequenceStore.create()
        sequenceStore.updateSelected { source.copy(id = copy.id, name = "${source.name.take(19)} copy") }
        selectSequence(copy.id)
    }
    fun renameSequence(id: String, name: String): Boolean = sequenceStore.rename(id, name)
    fun setSequenceLoop(loop: Boolean) {
        sequenceStore.updateSelected { it.copy(loop = loop) }
    }

    fun setSequenceGain(gain: Float) {
        sequenceStore.updateSelected { it.copy(gain = gain.coerceIn(0f, 1f)) }
    }

    fun getStepCell(pad: Int, step: Int): StepCell =
        sequenceStore.selected()?.cell(pad, step) ?: StepCell()

    fun setStepCell(pad: Int, step: Int, cell: StepCell) {
        sequenceStore.updateSelected { it.withCell(pad, step, cell) }
    }

    /** Quantize a live tap into the selected sequence (Drums &
     * Sounds recording). Returns the step, or -1 when not recording
     * or the pad is invalid. [beats] defaults to the live transport
     * clock; tests pass it explicitly. */
    @Synchronized
    fun recordPadTap(pad: Int, beats: Double = totalBeats): Int {
        if (!isRecording) return -1
        return sequenceStore.recordTap(pad, beats - sequenceStartBar * 4.0)
    }

    /** Record a scale-keyboard note into the selected sequence. */
    @Synchronized
    fun recordNote(pad: Int, midi: Int, beats: Double = totalBeats): Int {
        if (!isRecording) return -1
        return sequenceStore.recordNoteStep(pad, beats - sequenceStartBar * 4.0, ScaleKeyboard.recordedPitch(midi))
    }

    /** Play a scale-keyboard note live (synth, not a pad sample).
     * If recording, the note is also written into the selected
     * sequence on [pad] (the selected pad, passed by the UI). */
    private val noteCache = mutableMapOf<Int, FloatArray>()
    @Synchronized
    fun playNote(midi: Int, velocity: Float = 0.9f, pad: Int = 0) {
        if (midi !in 24..108 || pad !in 0 until SampleBank.PAD_COUNT) return
        if (isRecording) recordNote(pad, midi)
        val freq = ScaleKeyboard.frequency(midi)
        val buffer = noteCache.getOrPut(midi) {
            val n = (0.8 * SampleBank.SAMPLE_RATE).toInt()
            val out = FloatArray(n)
            for (i in out.indices) {
                val t = i.toDouble() / SampleBank.SAMPLE_RATE
                val v = sin(2 * PI * freq * t) +
                    0.3 * sin(2 * PI * freq * 2 * t) +
                    0.15 * sin(2 * PI * freq * 3 * t)
                out[i] = (v * exp(-t * 3) * 0.7).toFloat()
            }
            out
        }
        pending.add(Voice(Pcm(buffer), 0, velocity.coerceIn(0f, 1f), pad))
    }

    /** Drum View tap: fire a pad once, even if it is a loop pad.
     * Loops keep playing underneath (Remixlive: loops keep playing
     * when you switch to Drum). Records like any other tap. */
    @Synchronized
    fun triggerOneShot(pad: Int) {
        if (pad !in 0 until SampleBank.PAD_COUNT) return
        if (isRecording) recordPadTap(pad)
        val buffer = importedSampleFor(pad) ?: Pcm(sample(pad))
        pending.add(Voice(buffer, 0, 1f, pad))
    }
    // Editor previews use their own one-shot voice. Do not toggle live pads,
    // start the transport or record a note in the sequence or arrangement.
    @Synchronized
    fun previewPad(pad: Int?) {
        voices.removeAll { it.preview }
        if (pad == null || pad !in 0 until SampleBank.PAD_COUNT) return
        val audio = importedSampleFor(pad) ?: Pcm(sample(pad))
        voices.add(Voice(audio, 0, 1f, pad, preview = true))
    }

    private val activeLoops = mutableSetOf<Int>()
    // A pad can have one pending toggle. Playing pads stay active until their
    // stop boundary. Every other start/removal clears that pad's pending toggle.
    private val pendingLoops = mutableMapOf<Int, Double>()

    data class LoopStatus(
        val active: Set<Int> = emptySet(),
        val armed: Set<Int> = emptySet(),
        val stopping: Set<Int> = emptySet(),
    )

    @Synchronized
    fun loopStatus() = LoopStatus(activeLoops.toSet(), armedLoopPads(), stoppingLoopPads())

    @Synchronized
    fun armedLoopPads(): Set<Int> = pendingLoops.keys - activeLoops
    @Synchronized
    fun armedLoopPadsWithBeat(): Map<Int, Double> = pendingLoops.filterKeys { it !in activeLoops }
    @Synchronized
    fun stoppingLoopPads(): Set<Int> = pendingLoops.keys.intersect(activeLoops)

    // Imported samples (SampleEngine, 2026-11-01): per pad, the raw
    // decoded frames + assignment + info, and the rendered buffer
    // actually played. Rendered buffers are rebuilt whenever BPM or
    // project key changes, so tempo snap and key dynamics stay live.
    internal data class ImportedPad(
        val raw: Pcm,
        val assignment: PadSample,
        val info: SampleInfo,
        val rendered: Pcm,
    ) {
        val followsChordRoot = assignment.followsChordRoot(info)
    }
    // Prepare rendered samples on the control thread, then publish the
    // complete map at a block boundary.
    private val sampleEdits = Any()
    @Volatile private var projectGeneration = 0
    @Volatile private var importedPads: Map<Int, ImportedPad> = emptyMap()
    @Volatile var projectKeyMidi: Int? = null
        private set

    fun setProjectKey(midiPitchClass: Int?) {
        synchronized(sampleEdits) {
            val generation = projectGeneration
            val key = midiPitchClass?.let { ((it % 12) + 12) % 12 }
            val rendered = renderImportedSamples(bpm, key)
            synchronized(this) {
                if (generation != projectGeneration) return
                projectKeyMidi = key
                publishImportedPads(rendered, generation)
            }
        }
    }

    fun assignImportedSample(pad: Int, raw: FloatArray, assignment: PadSample, info: SampleInfo) =
        assignImportedSample(pad, Pcm(raw), assignment, info)

    fun assignImportedSample(pad: Int, raw: Pcm, assignment: PadSample, info: SampleInfo) {
        if (pad !in 0 until SampleBank.PAD_COUNT) return
        synchronized(sampleEdits) {
            val generation = projectGeneration
            val rendered = SampleEngine.renderPadSample(raw, assignment, info, bpm, projectKeyMidi)
            publishImportedPads(importedPads + (pad to ImportedPad(raw, assignment, info, rendered)), generation)
        }
    }

    internal class PreparedProject(
        val data: ProjectData,
        val sequences: SequenceStore,
        val song: SongTimeline,
        val pads: Map<Int, ImportedPad>,
        val tempo: Float,
        val voicing: LiveVoicing?,
    )

    internal fun prepareProject(
        data: ProjectData, tempo: Float = data.bpm, decodeSample: (String) -> Pair<Pcm, SampleInfo>?,
    ): PreparedProject? {
        if (!tempo.isFinite() || tempo <= 0f || !data.masterVolume.isFinite()) return null
        val sequences = SequenceStore()
        if (data.sequencesJson != "[]" && !sequences.loadJson(data.sequencesJson)) return null
        data.activeSequenceId?.let(sequences::select)
        val song = SongTimeline.fromJson(data.songJson) ?: return null
        val key = data.projectKeyMidi.mod(12)
        // Pads can share an immutable source. Only share a rendered buffer
        // when the source, lane category and all playback edits match.
        val sources = mutableMapOf<String, Pair<Pcm, SampleInfo>>()
        val existing = synchronized(this) {
            if (tempo == bpm && key == projectKeyMidi) importedPads else emptyMap()
        }
        val pads = mutableMapOf<Int, ImportedPad>()
        for (obj in ProjectFile.splitAssignmentObjects(data.assignmentsJson)) {
            if (Thread.currentThread().isInterrupted) return null
            val (pad, sampleId, assignment) = ProjectFile.padAssignmentFromJson(obj) ?: return null
            if (pad !in 0 until SampleBank.PAD_COUNT) continue
            val (raw, info) = sources[sampleId] ?: decodeSample(sampleId)?.also { sources[sampleId] = it } ?: continue
            val target = info.copy(category = SampleStore.categoryForColumn(SampleBank.columnOf(pad)))
            val previous = existing[pad]
            val rendered = when {
                previous != null && previous.raw === raw && previous.info == target &&
                    previous.assignment == assignment -> previous.rendered
                else -> pads.values.firstOrNull {
                    it.raw === raw && it.info == target && it.assignment.copy(pad = pad) == assignment
                }?.rendered ?: SampleEngine.renderPadSample(raw, assignment, target, tempo, key)
            }
            pads[pad] = ImportedPad(raw, assignment, target, rendered)
        }
        val voicing = if (data.followLiveChords) {
            LiveHarmony.voicing(lastChord ?: ChordDetector.Chord(key, key, ""))
        } else null
        return PreparedProject(data, sequences, song, pads, tempo, voicing)
    }

    internal fun loadProject(data: ProjectData, decodeSample: (String) -> Pair<Pcm, SampleInfo>?): Boolean {
        val prepared = prepareProject(data, decodeSample = decodeSample) ?: return false
        loadPreparedProject(prepared)
        return true
    }

    internal fun loadPreparedProject(project: PreparedProject) {
        synchronized(sampleEdits) {
            synchronized(this) {
                stopAll()
                activateProject(project)
            }
        }
    }

    var onProjectSwitched: ((ProjectData) -> Unit)? = null
    private var nextProject: PreparedProject? = null
    private var projectBoundary = 0.0

    @Synchronized
    internal fun queueProject(project: PreparedProject): Boolean {
        if (!isPlaying || recordMode == RecordMode.DRUMS || recordMode == RecordMode.SONG) return false
        cancelQueuedScene()
        nextProject = project
        projectBoundary = (kotlin.math.floor(totalBeats / 4) + 1) * 4.0
        return true
    }

    @Synchronized
    fun cancelQueuedProject() { nextProject = null }

    private fun activateProject(project: PreparedProject) {
        projectGeneration++
        bpm = project.tempo
        projectKeyMidi = project.data.projectKeyMidi.mod(12)
        masterVolume = project.data.masterVolume
        sequenceStore = project.sequences
        songTimeline = project.song
        importedPads = project.pads
        followLiveChords = project.data.followLiveChords
        targetVoicing = project.voicing
        soundingVoicing = project.voicing
        project.data.mixer?.let(::restoreMixer)
    }

    private fun switchProject(project: PreparedProject) {
        nextProject = null
        voices.clear()
        pending.clear()
        delayedVoices.clear()
        gateVoices.clear()
        activeLoops.clear()
        pendingLoops.clear()
        sceneLoopPads.clear()
        activeSceneId = null
        queuedScene = null
        songActivePads.clear()
        songEnabled = false
        voiceSwapRequested = false
        lastStep = -1
        sequenceStartBar = (totalBeats / 4).toInt()
        blendFromLeft = lastOutputLeft
        blendFromRight = lastOutputRight
        switchBlend = 128
        activateProject(project)
        val scene = project.data.liveScenes.firstOrNull()
        if (scene != null) applyScene(scene, projectBoundary)
        else {
            onLoopsChanged?.invoke()
            onSceneChanged?.invoke(null, null)
        }
        onProjectSwitched?.invoke(project.data)
    }

    /** Unload one pad's sample and return it to the built-in synth. */
    fun clearImportedSample(pad: Int) {
        synchronized(sampleEdits) {
            if (pad in importedPads) clearImportedPads(setOf(pad))
        }
    }

    fun clearImportedSamplesById(sampleId: String) {
        synchronized(sampleEdits) {
            clearImportedPads(importedPads.filterValues { it.info.id == sampleId }.keys)
        }
    }

    @Synchronized
    private fun clearImportedPads(pads: Set<Int>) {
        if (pads.isEmpty()) return
        importedPads = importedPads - pads
        for (pad in pads) {
            stopLoopPad(pad)
        }
        onLoopsChanged?.invoke()
    }

    internal fun loadedSource(info: SampleInfo): Pcm? = importedPads.values.firstOrNull {
        it.info.id == info.id && it.info.fileName == info.fileName
    }?.raw

    /** Actual playback length after trim, repeat, pitch and stretch. */
    fun renderedBeats(pad: Int): Float? =
        importedPads[pad]?.let { it.rendered.size.toFloat() / SampleBank.SAMPLE_RATE * bpm / 60f }

    private fun liveShift(root: Int?, base: Int?, pad: ImportedPad?): Int =
        if (root != null && base != null && pad?.followsChordRoot == true)
            (root - base + 6).mod(12) - 6 else 0

    private fun renderedBase(pad: ImportedPad): Int? =
        if (pad.assignment.followProjectKey && pad.info.category.followsProjectKey)
            projectKeyMidi ?: pad.info.originalKeyMidi else pad.info.originalKeyMidi

    /** Pitch of a fresh trigger. MIDI keeps the last recognized root after key release. */
    fun padTuning(pad: Int): PadTuning? {
        val sample = importedPads[pad] ?: return null
        val chord = lastChord
        val base = renderedBase(sample)
        val shift = liveShift(chord?.rootPitchClass.takeIf { followLiveChords }, base, sample)
        val total = SampleEngine.totalTransposeSemitones(sample.assignment, sample.info, projectKeyMidi) + shift
        return PadTuning(chord?.name, total, sample.info.originalKeyMidi?.let { (it + total).mod(12) })
    }

    fun importedSampleName(pad: Int): String? = importedPads[pad]?.info?.name
    fun importedSampleInfo(pad: Int): SampleInfo? = importedPads[pad]?.info
    fun importedAssignment(pad: Int): PadSample? = importedPads[pad]?.assignment
    fun padFollowsChordRoot(pad: Int): Boolean = importedPads[pad]?.followsChordRoot == true

    fun importedPadIds(): Set<Int> = importedPads.keys.toSet()

    fun updateImportedAssignment(pad: Int, assignment: PadSample) {
        synchronized(sampleEdits) {
            val generation = projectGeneration
            val cur = importedPads[pad] ?: return
            val rendered = SampleEngine.renderPadSample(cur.raw, assignment, cur.info, bpm, projectKeyMidi)
            publishImportedPads(importedPads + (pad to cur.copy(assignment = assignment, rendered = rendered)), generation)
        }
    }

    /** Re-detect the tempo and update every pad using the same sample. */
    fun detectImportedTempo(pad: Int): Float? {
        synchronized(sampleEdits) {
            val cur = importedPads[pad] ?: return null
            val detected = SampleEngine.detectBpm(cur.raw.analysisFrames(), cur.info.sampleRate) ?: return null
            updateImportedSampleInfo(cur.info.id, cur.info.copy(originalBpm = detected))
            return detected
        }
    }

    fun updateImportedSampleInfo(sampleId: String, info: SampleInfo) {
        synchronized(sampleEdits) {
            val generation = projectGeneration
            val tempo = bpm
            val key = projectKeyMidi
            publishImportedPads(importedPads.mapValues { (_, cur) ->
                if (cur.info.id != sampleId) cur
                else {
                    val target = info.copy(category = cur.info.category)
                    cur.copy(info = target, rendered = SampleEngine.renderPadSample(cur.raw, cur.assignment, target, tempo, key))
                }
            }, generation)
        }
    }

    fun setPadChordFollow(pad: Int, enabled: Boolean) {
        synchronized(sampleEdits) {
            val generation = projectGeneration
            val current = importedPads[pad] ?: return
            publishImportedPads(importedPads + (pad to current.copy(
                assignment = current.assignment.copy(followChordRoot = enabled),
            )), generation)
        }
    }

    fun setTempo(tempo: Float, current: () -> Boolean = { true }) {
        synchronized(sampleEdits) {
            if (bpm == tempo || !current()) return
            val generation = projectGeneration
            val rendered = importedPads.mapValues { (_, pad) ->
                if (!current()) return
                if (pad.assignment.snapToTempo || pad.assignment.cutToGrid) {
                    pad.copy(rendered = SampleEngine.renderPadSample(pad.raw, pad.assignment, pad.info, tempo, projectKeyMidi))
                } else pad
            }
            synchronized(this) {
                if (generation != projectGeneration || !current()) return
                bpm = tempo
                publishImportedPads(rendered, generation)
            }
        }
    }

    private fun renderImportedSamples(tempo: Float, key: Int?): Map<Int, ImportedPad> =
        importedPads.mapValues { (_, cur) ->
            cur.copy(rendered = SampleEngine.renderPadSample(cur.raw, cur.assignment, cur.info, tempo, key))
        }

    var onSceneChanged: ((String?, String?) -> Unit)? = null
    private var activeSceneId: String? = null
    private var queuedScene: LiveScene? = null
    private var sceneBoundary = 0.0
    private val sceneLoopPads = mutableSetOf<Int>()

    @Synchronized
    fun launchScene(scene: LiveScene): Boolean {
        if (sequenceStore.list().none { it.id == scene.sequenceId }) return false
        if (totalBeats == 0.0 && !isPlaying) {
            isPlaying = true
            applyScene(scene)
        } else {
            queuedScene = scene
            sceneBoundary = (kotlin.math.floor(totalBeats / 4) + 1) * 4.0
            isPlaying = true
            onSceneChanged?.invoke(activeSceneId, scene.id)
        }
        return true
    }

    @Synchronized
    fun cancelQueuedScene() {
        queuedScene = null
        onSceneChanged?.invoke(activeSceneId, null)
    }

    private fun applyScene(scene: LiveScene, launchBeat: Double = totalBeats) {
        queuedScene = null
        if (!selectSequence(scene.sequenceId)) {
            onSceneChanged?.invoke(activeSceneId, null)
            return
        }
        val wanted = scene.loopPads.filter { pad ->
            pad in 0 until SampleBank.PAD_COUNT &&
                (importedPads[pad]?.assignment?.playMode?.let { it == PlayMode.LOOP } ?: SampleBank.isLoopPad(pad))
        }.toSet()
        for (pad in sceneLoopPads - wanted) stopLoopPad(pad, launchBeat)
        for (pad in wanted) {
            pendingLoops.remove(pad)
            if (pad !in activeLoops) {
                startLoopPad(pad, importedSampleFor(pad), userInitiated = true, launchBeat = launchBeat)
                sceneLoopPads.add(pad)
            }
        }
        activeSceneId = scene.id
        onLoopsChanged?.invoke()
        onSceneChanged?.invoke(activeSceneId, null)
    }

    @Volatile private var followLiveChords = false
    private var targetVoicing: LiveVoicing? = null
    private var soundingVoicing: LiveVoicing? = null
    @Volatile private var lastChord: ChordDetector.Chord? = null

    fun setFollowLiveChords(enabled: Boolean) {
        val fallbackKey = projectKeyMidi ?: 0
        val prepared = if (enabled) LiveHarmony.voicing(lastChord ?: ChordDetector.Chord(fallbackKey, fallbackKey, "")) else null
        synchronized(this) {
            followLiveChords = enabled
            targetVoicing = prepared
            if (!isPlaying || !enabled) soundingVoicing = prepared
        }
    }

    fun setLiveChord(chord: ChordDetector.Chord?) {
        if (chord == null || lastChord == chord) return
        lastChord = chord
        if (followLiveChords) {
            val prepared = LiveHarmony.voicing(chord)
            synchronized(this) { targetVoicing = prepared }
        }
    }

    @Synchronized
    fun clearLiveChord() {
        lastChord = null
    }

    @Volatile private var followMidiClock = false
    private var midiPulse: MidiClockPulse? = null
    private var firstLockBeat = Double.POSITIVE_INFINITY
    private val syncClick = SyncClick()
    private var syncOffsetMs = 0
    private var offsetNanos = 0L

    internal val outputTrack get() = track

    @Synchronized
    internal fun configureSync(offsetMs: Int, mode: SyncClick.Mode = SyncClick.Mode.OFF) {
        syncOffsetMs = offsetMs.coerceIn(-SyncCalibration.LIMIT, SyncCalibration.LIMIT)
        syncClick.mode = mode
    }

    @Synchronized
    internal fun calibrationTempo(now: Long = System.nanoTime()): Float? {
        if (!followMidiClock || !isPlaying || recordMode != RecordMode.OFF) return null
        return midiPulse?.takeIf { it.beat != null && it.isFresh(now) }?.bpm
    }

    // Negative means earlier. Shift the output prediction, never MIDI timestamps,
    // freshness checks or tempo. Slew live adjustments to avoid transport jumps.
    private fun syncPresentation(presentation: Long, frames: Int): Long {
        val step = frames * 250_000_000L / SampleBank.SAMPLE_RATE
        offsetNanos += (syncOffsetMs * 1_000_000L - offsetNanos).coerceIn(-step, step)
        return presentation - offsetNanos
    }

    @Synchronized
    fun setMidiClockEnabled(enabled: Boolean) {
        followMidiClock = enabled
        midiPulse = null
        firstLockBeat = Double.POSITIVE_INFINITY
    }

    @Synchronized
    override fun acceptMidiTransport(command: MidiEngine.Transport, beat: Double, timestamp: Long) {
        if (!followMidiClock) return
        when (command) {
            MidiEngine.Transport.START -> startMidiTransport(beat, timestamp)
            MidiEngine.Transport.CONTINUE -> startMidiTransport(beat, timestamp, restart = false)
            MidiEngine.Transport.STOP -> {
                // Pause immediately. Commit requested removals so they cannot
                // restart on Continue. Other loops keep their resume position.
                setPlaying(false)
                val stopping = stoppingLoopPads()
                for (pad in stopping) stopLoopPad(pad)
                for (pad in activeLoops) if (pad !in importedPads) releasePad(pad)
                if (stopping.isNotEmpty()) onLoopsChanged?.invoke()
            }
            MidiEngine.Transport.POSITION -> seekMidiClock(beat)
            MidiEngine.Transport.PLAY -> Unit
        }
    }

    @Synchronized
    override fun acceptMidiClock(pulse: MidiClockPulse) {
        if (followMidiClock) midiPulse = pulse
    }

    @Synchronized
    fun seekMidiClock(beat: Double) {
        midiPulse = null
        firstLockBeat = Double.POSITIVE_INFINITY
        alignTransport(beat)
    }

    @Synchronized
    fun startMidiTransport(beat: Double, timestamp: Long, restart: Boolean = true) {
        val tempo = midiPulse?.takeIf { it.isFresh(timestamp) }?.bpm ?: bpm
        alignTransport(beat, start = true, restart = restart)
        // Sound the attack immediately. After two measured intervals we can
        // align the rest of the phrase without jumping over that attack.
        firstLockBeat = beat + 2.0 / 24
        midiPulse = MidiClockPulse(tempo, timestamp, beat)
        setPlaying(true)
    }

    private fun alignTransport(beat: Double, start: Boolean = false, restart: Boolean = false) {
        totalBeats = beat.coerceAtLeast(0.0)
        sequenceStartBar = 0
        lastStep = -1
        sceneBoundary = if (start) kotlin.math.ceil(totalBeats / 4) * 4.0
            else (kotlin.math.floor(totalBeats / 4) + 1) * 4.0
        projectBoundary = sceneBoundary
        for ((pad, _) in pendingLoops.toMap()) {
            val division = importedPads[pad]?.assignment?.quantizeBeats?.takeIf { it > 0f } ?: 4f
            pendingLoops[pad] = if (start) kotlin.math.ceil(totalBeats / division) * division
                else (kotlin.math.floor(totalBeats / division) + 1) * division
        }
        delayedVoices.clear()
        fun align(voice: Voice) {
            if (!voice.transportLocked) return
            if (restart) voice.launchBeat = 0.0
            voice.pos = transportAlignedPos(voice.sample.size, voice.launchBeat)
            voice.pitch = null
        }
        voices.forEach(::align)
        pending.forEach(::align)
        if (songEnabled) {
            lastSongBar = rawBarNow()
            updateSongClips(lastSongBar)
        }
        onStepChanged?.invoke(-1)
        onTransportPositionChanged?.invoke(rawBarNow(), (totalBeats % 4).toInt() + 1, ((totalBeats % 4) / 4).toFloat())
    }

    private fun nextTransportBeat(frames: Int, pulse: MidiClockPulse?, presentationNanos: Long, acquiring: Boolean): Double {
        val advance = frames.toDouble() / SampleBank.SAMPLE_RATE * ((pulse?.bpm ?: bpm) / 60.0)
        val beat = pulse?.beat ?: return totalBeats + advance
        val target = beat + (presentationNanos - pulse.timestampNanos) * pulse.bpm / 60e9
        val error = target - totalBeats
        if (kotlin.math.abs(error) >= 0.5) {
            alignTransport(target)
            return totalBeats + advance
        }
        // Catch up once on initial lock. Never rewind across a fired step.
        if (acquiring && target >= totalBeats) return target + advance
        return totalBeats + advance + (error * 0.18).coerceIn(-advance * 0.35, advance * 0.35)
    }

    private var voiceSwapRequested = false

    @Synchronized
    private fun publishImportedPads(pads: Map<Int, ImportedPad>, generation: Int) {
        if (generation != projectGeneration) return
        val stoppedPads = (activeLoops + pendingLoops.keys).filter { pad ->
            pads[pad]?.let { it.assignment.playMode != PlayMode.LOOP } == true
        }
        val releasedGates = gateVoices.keys.filter { pad ->
            pads[pad]?.let { it.assignment.playMode != PlayMode.GATE } == true
        }
        for (pad in stoppedPads) stopLoopPad(pad)
        for (pad in releasedGates) releasePad(pad)
        importedPads = pads
        if (activeLoops.any { it in pads }) voiceSwapRequested = true
        if (stoppedPads.isNotEmpty() || releasedGates.isNotEmpty()) onLoopsChanged?.invoke()
    }

    /** Keep a sounding loop at the same musical offset from its launch, including
     * loops whose recorded phrase spans a fractional number of bars. */
    private fun transportAlignedPos(renderedSize: Int, launchBeat: Double, atBeat: Double = totalBeats): Int {
        if (renderedSize <= 0) return 0
        val elapsedFrames = (atBeat - launchBeat) * SampleBank.SAMPLE_RATE * 60.0 / bpm
        return elapsedFrames.mod(renderedSize.toDouble()).toInt().coerceIn(0, renderedSize - 1)
    }

    /** Stop all voices belonging to one pad (GATE release). */
    @Synchronized
    fun releasePad(pad: Int) {
        voices.removeAll { it.sourcePad == pad }
        pending.removeAll { it.sourcePad == pad }
        delayedVoices.removeAll { it.sourcePad == pad }
        gateVoices.remove(pad)
    }

    /** Waveform peaks for the EDIT panel: the assigned sample's raw
     * frames reduced to [buckets] peak-abs values (0..1). Empty
     * when the pad has no sample (built-in synth has no waveform). */
    fun samplePeaks(pad: Int, buckets: Int = 64): FloatArray {
        val raw = importedPads[pad]?.raw ?: return FloatArray(0)
        if (!raw.isNotEmpty() || buckets <= 0) return FloatArray(0)
        val out = FloatArray(buckets)
        val per = raw.size.toDouble() / buckets
        for (b in 0 until buckets) {
            val start = (b * per).toInt()
            val end = minOf(raw.size, ((b + 1) * per).toInt().coerceAtLeast(start + 1))
            var peak = 0f
            for (i in start until end) {
                val v = maxOf(kotlin.math.abs(raw.left[i]), kotlin.math.abs(raw.right?.get(i) ?: 0f))
                if (v > peak) peak = v
            }
            out[b] = peak.coerceIn(0f, 1f)
        }
        return out
    }

    // GATE hold-to-play (2026-11-08): a GATE pad sounds only while
    // held. pressGatePad starts a voice tracked here; releaseGatePad
    // stops it. Taps through triggerPad still fire once (sequencer
    // steps use that path), so a held pad and a sequenced GATE hit
    // never share a voice.
    private val gateVoices = mutableMapOf<Int, Voice>()

    /** Pads currently sounding from a hold (test + UI state). */
    @Synchronized
    fun activeGatePads(): Set<Int> = gateVoices.keys.toSet()

    @Synchronized
    fun pressGatePad(pad: Int) {
        val assignment = importedPads[pad]?.assignment
        if (assignment?.playMode != PlayMode.GATE) return
        if (gateVoices.containsKey(pad)) return
        val buffer = importedSampleFor(pad) ?: return
        val voice = Voice(buffer, 0, 1f, pad)
        gateVoices[pad] = voice
        pending.add(voice)
    }

    @Synchronized
    fun releaseGatePad(pad: Int) {
        val voice = gateVoices.remove(pad) ?: return
        voices.remove(voice)
        pending.remove(voice)
    }

    // Full-pad mixer: per-pad volume, mute, solo (48 pads) plus
    // per-column mixer (8 instrument columns, like a channel strip).
    private val padVolumes = FloatArray(SampleBank.PAD_COUNT) { 1f }
    private val padMuted = BooleanArray(SampleBank.PAD_COUNT)
    private val padSolo = BooleanArray(SampleBank.PAD_COUNT)
    private val columnVolumes = FloatArray(SampleBank.COLUMNS) { 1f }
    private val columnMuted = BooleanArray(SampleBank.COLUMNS)
    private val columnSolo = BooleanArray(SampleBank.COLUMNS)

    @Synchronized
    fun setPadVolume(pad: Int, volume: Float) {
        if (pad in 0 until SampleBank.PAD_COUNT) padVolumes[pad] = volume.coerceIn(0f, 1f)
    }

    @Synchronized
    fun getPadVolume(pad: Int): Float = if (pad in 0 until SampleBank.PAD_COUNT) padVolumes[pad] else 1f
    @Synchronized
    fun setPadMuted(pad: Int, muted: Boolean) {
        if (pad in 0 until SampleBank.PAD_COUNT) padMuted[pad] = muted
    }

    @Synchronized
    fun isPadMuted(pad: Int): Boolean = pad in 0 until SampleBank.PAD_COUNT && padMuted[pad]
    @Synchronized
    fun setPadSolo(pad: Int, solo: Boolean) {
        if (pad in 0 until SampleBank.PAD_COUNT) padSolo[pad] = solo
    }

    @Synchronized
    fun isPadSolo(pad: Int): Boolean = pad in 0 until SampleBank.PAD_COUNT && padSolo[pad]
    @Synchronized
    fun setColumnVolume(col: Int, volume: Float) {
        if (col in 0 until SampleBank.COLUMNS) columnVolumes[col] = volume.coerceIn(0f, 1f)
    }

    @Synchronized
    fun getColumnVolume(col: Int): Float = if (col in 0 until SampleBank.COLUMNS) columnVolumes[col] else 1f
    @Synchronized
    fun setColumnMuted(col: Int, muted: Boolean) {
        if (col in 0 until SampleBank.COLUMNS) columnMuted[col] = muted
    }

    @Synchronized
    fun isColumnMuted(col: Int): Boolean = col in 0 until SampleBank.COLUMNS && columnMuted[col]
    @Synchronized
    fun setColumnSolo(col: Int, solo: Boolean) {
        if (col in 0 until SampleBank.COLUMNS) columnSolo[col] = solo
    }

    @Synchronized
    fun isColumnSolo(col: Int): Boolean = col in 0 until SampleBank.COLUMNS && columnSolo[col]

    @Synchronized
    fun snapshotMixer(): ProjectMix = ProjectMix(
        pads = padVolumes.indices.map { MixStrip(padVolumes[it], padMuted[it], padSolo[it]) },
        columns = columnVolumes.indices.map { MixStrip(columnVolumes[it], columnMuted[it], columnSolo[it]) },
        fx = fxState,
    )

    private fun restoreMixer(mix: ProjectMix) {
        for (i in padVolumes.indices) {
            val strip = mix.pads[i]
            padVolumes[i] = strip.gain
            padMuted[i] = strip.muted
            padSolo[i] = strip.solo
        }
        for (i in columnVolumes.indices) {
            val strip = mix.columns[i]
            columnVolumes[i] = strip.gain
            columnMuted[i] = strip.muted
            columnSolo[i] = strip.solo
        }
        fxState = mix.fx.copy(beatRepeat = BeatRepeat.OFF)
        setBeatRepeat(mix.fx.beatRepeat)
    }

    private val mixerGainL = FloatArray(SampleBank.PAD_COUNT)
    private val mixerGainR = FloatArray(SampleBank.PAD_COUNT)
    private val stereoGainL = FloatArray(SampleBank.PAD_COUNT)
    private val stereoGainR = FloatArray(SampleBank.PAD_COUNT)

    private fun updateMixerGains() {
        val anySolo = padSolo.any { it } || columnSolo.any { it }
        for (pad in mixerGainL.indices) {
            val column = SampleBank.columnOf(pad)
            val audible = !padMuted[pad] && !columnMuted[column] &&
                (!anySolo || padSolo[pad] || columnSolo[column])
            val gain = if (audible) padVolumes[pad] * columnVolumes[column] else 0f
            val (panL, panR) = FxMath.panGains(importedPads[pad]?.assignment?.pan ?: 0f)
            mixerGainL[pad] = gain * panL
            mixerGainR[pad] = gain * panR
            stereoGainL[pad] = gain * (panL * 1.41421356f).coerceAtMost(1f)
            stereoGainR[pad] = gain * (panR * 1.41421356f).coerceAtMost(1f)
        }
    }

    fun setStep(track: Int, step: Int, on: Boolean) {
        if (track in 0 until SampleBank.PAD_COUNT && step >= 0) {
            val cur = getStepCell(track, step)
            setStepCell(track, step, if (on) cur.copy(on = true) else cur.copy(on = false))
        }
    }

    fun getStep(track: Int, step: Int): Boolean =
        getStepCell(track, step).on

    @Synchronized
    fun activeLoopPads(): Set<Int> = activeLoops.toSet()

    private inner class Voice(
        val sample: Pcm,
        var pos: Int,
        val volume: Float,
        val sourcePad: Int,
        val transportLocked: Boolean = false,
        /** Cut the voice short after this many frames (-1 = whole sample).
         * Per-step Duration in the sequencer. */
        val maxFrames: Int = -1,
        var launchBeat: Double = 0.0,
        val preview: Boolean = false,
    ) {
        // Keep the source tuning of held notes even when a clock update
        // replaces the render used by future hits on this pad.
        val importedSource = importedPads[sourcePad]?.takeIf { it.rendered === sample }
        val baseKey = importedSource?.let(::renderedBase)
        var pitch: LiveSamplePitch? = null
    }

    /** A step hit waiting out its Offset / Roll subdivision before
     * it sounds. Counted down in frames inside mixLoop, so a 16th
     * nudge or a roll subdivision lands on the sample clock, not
     * on the UI thread. */
    private data class DelayedVoice(
        var framesLeft: Int,
        val sample: Pcm,
        val volume: Float,
        val sourcePad: Int,
        val maxFrames: Int = -1,
    )

    private val delayedVoices = mutableListOf<DelayedVoice>()

    private val pending = ArrayDeque<Voice>()
    private val voices = mutableListOf<Voice>()

    // The display pulls a short snapshot. No UI callbacks or meter work in renderBlock.
    @Synchronized
    fun readMeters(out: PlaybackMeters): Boolean {
        out.transport = totalBeats
        out.sequence = totalBeats - sequenceStartBar * 4.0
        out.duration.fill(0f)
        out.longestLoop = -1
        out.previewPad = null
        val beatsPerFrame = bpm / (60f * SampleBank.SAMPLE_RATE)
        for (voice in voices) {
            val pad = voice.sourcePad
            if (voice.preview) out.previewPad = pad
            if (pad !in out.duration.indices || (!voice.transportLocked && pad in activeLoops)) continue
            val frames = if (voice.maxFrames > 0) minOf(voice.maxFrames, voice.sample.size) else voice.sample.size
            if (frames > 0) {
                out.set(pad, (voice.pos % frames) * beatsPerFrame, frames * beatsPerFrame, voice.transportLocked)
            }
        }
        // Built-in loops are sequencer patterns, not continuous audio buffers.
        for (pad in activeLoops) {
            if (pad !in importedPads) out.set(pad, out.sequence.mod(4.0).toFloat(), 4f, true)
        }
        return isPlaying || pending.isNotEmpty() || voices.any { !it.transportLocked }
    }

    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    @Volatile private var totalBeats = 0.0
    private var lastStep = -1
    private var sequenceStartBar = 0

    // One-shot cache so taps don't re-synthesize every time.
    private val oneShotCache = mutableMapOf<Int, FloatArray>()
    private fun sample(index: Int): FloatArray =
        oneShotCache.getOrPut(index) { SampleBank.oneShot(index) }

    /** Rendered imported buffer for a pad, or null if it uses synth. */
    private fun importedSampleFor(pad: Int): Pcm? = importedPads[pad]?.rendered

    fun start() {
        if (running) return
        val minBuf = AudioTrack.getMinBufferSize(
            SampleBank.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufSize = maxOf(minBuf, 2 * 512 * 4)
        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SampleBank.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufSize * 4)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        val at = builder.build()
        at.setBufferSizeInFrames(bufSize / 4) // stereo, 16-bit
        track = at
        running = true
        at.play()
        thread = Thread({ mixLoop(at) }, "playrx-mixer").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        stopAll()
    }

    @Synchronized
    fun setPlaying(playing: Boolean) {
        isPlaying = playing
        if (!playing) {
            firstLockBeat = Double.POSITIVE_INFINITY
            lastStep = -1
            // A hit still waiting out its offset/roll delay dies on
            // pause — it must not fire late on resume.
            delayedVoices.clear()
        } else if (totalBeats == 0.0 && songEnabled) {
            // Starting from Stop in SONG: bar 1 clips start now.
            lastSongBar = 1
            updateSongClips(1)
        }
    }

    @Synchronized
    fun stopAll() {
        // Stopping closes any open SONG-record clips at this bar,
        // before totalBeats resets to 0 below.
        if (recordMode == RecordMode.SONG) closeSongRecordClips()
        voices.clear()
        pending.clear()
        delayedVoices.clear()
        gateVoices.clear()
        songActivePads.clear()
        lastSongBar = 1
        voiceSwapRequested = false
        activeLoops.clear()
        pendingLoops.clear()
        sceneLoopPads.clear()
        activeSceneId = null
        cancelQueuedScene()
        cancelQueuedProject()
        switchBlend = 0
        lastOutputLeft = 0
        lastOutputRight = 0
        delayBuf.fill(0f)
        delayRight.fill(0f)
        delayPos = 0
        repeatBuf.fill(0f)
        repeatRight.fill(0f)
        columnFilterYL.fill(0f)
        columnFilterYR.fill(0f)
        masterFilterYL = 0f
        masterFilterYR = 0f
        isPlaying = false
        firstLockBeat = Double.POSITIVE_INFINITY
        lastStep = -1
        totalBeats = 0.0
        sequenceStartBar = 0
        onLoopsChanged?.invoke()
        onStepChanged?.invoke(-1)
        onTransportPositionChanged?.invoke(1, 1, 0f)
    }

    /** Running loops start and stop on the same grid. A second tap before
     * the boundary cancels either request. Off and stopped transport are immediate. */
    @Synchronized
    fun triggerPad(pad: Int) {
        if (pad !in 0 until SampleBank.PAD_COUNT) return
        // Drums & Sounds recording: every tap lands in the selected
        // sequence, quantized to the nearest 16th (see Sequencer.kt).
        if (isRecording) recordPadTap(pad)
        val imported = importedSampleFor(pad)
        val assignment = importedPads[pad]?.assignment
        // An imported pad's play mode wins over the column default:
        // a LOOP-mode imported sample on any column toggles like a
        // loop pad; a ONE_SHOT imported sample on a loop column fires
        // once. GATE is held via releasePad (see docs).
        val isLooping = when {
            assignment != null -> assignment.playMode == PlayMode.LOOP
            else -> SampleBank.isLoopPad(pad)
        }
        if (isLooping) {
            if (pendingLoops.remove(pad) != null) {
                onLoopsChanged?.invoke()
                return
            }
            val grid = assignment?.quantizeBeats ?: 4f
            val wait = SampleEngine.beatsToNextQuantize(totalBeats, grid)
            if (isPlaying && wait > 1e-6 && grid - wait > 1e-6) {
                pendingLoops[pad] = totalBeats + wait
                onLoopsChanged?.invoke()
            } else {
                toggleLoopNow(pad, totalBeats)
            }
        } else {
            // SONG recording: a one-shot tap becomes a 1-bar clip
            // that fires once at its start bar on playback.
            if (recordMode == RecordMode.SONG) {
                val lenBars = songTimeline.lengthBars.coerceAtLeast(1)
                val startBar = ((rawBarNow() - 1) % lenBars) + 1
                songTimeline.addClip(
                    SampleBank.columnOf(pad), startBar, 1, pad, SampleBank.PAD_NAMES[pad],
                )
            }
            pending.add(Voice(imported ?: Pcm(sample(pad)), 0, 1f, pad))
        }
    }

    private fun toggleLoopNow(pad: Int, beat: Double) {
        if (pad in activeLoops) {
            stopLoopPad(pad, beat)
            onLoopsChanged?.invoke()
        } else {
            startLoopPad(pad, importedSampleFor(pad), userInitiated = true, launchBeat = beat)
        }
    }

    private fun stopLoopPad(pad: Int, beat: Double = totalBeats) {
        pendingLoops.remove(pad)
        activeLoops.remove(pad)
        sceneLoopPads.remove(pad)
        releasePad(pad)
        if (recordMode == RecordMode.SONG) closeSongRecordClip(pad, beat)
    }

    private fun startLoopPad(
        pad: Int, imported: Pcm?, userInitiated: Boolean = false, launchBeat: Double = totalBeats,
    ) {
        pendingLoops.remove(pad)
        activeLoops.add(pad)
        // SONG recording: a loop the player starts becomes a clip
        // from this bar until the player stops it. Song-driven
        // starts (updateSongClips) are NOT recorded — they are the
        // timeline playing back, not a performance to capture.
        if (userInitiated && recordMode == RecordMode.SONG && pad !in songRecordStarts) {
            songRecordStarts[pad] = (launchBeat / 4).toInt() + 1
        }
        if (!isPlaying) isPlaying = true
        // Loop pads with imported samples are voiced by the mixer;
        // synth loop pads use their 16-step pattern there. Imported
        // loops play as a whole buffer, looped by the voice below.
        if (imported != null) pending.add(Voice(imported, 0, 1f, pad, transportLocked = true, launchBeat = launchBeat))
        onLoopsChanged?.invoke()
    }

    // Pitch-shifted synth one-shots, cached per (pad, semitones):
    // a step's Pitch param resamples the synth buffer, it does not
    // re-synthesize. Imported samples ignore per-step pitch — they
    // keep their own transpose (see docs/SEQUENCER.md).
    private val pitchedCache = mutableMapOf<Pair<Int, Int>, FloatArray>()
    private fun pitchedSample(index: Int, semitones: Int): FloatArray {
        if (semitones == 0) return sample(index)
        return pitchedCache.getOrPut(index to semitones) {
            val src = sample(index)
            val rate = SampleEngine.pitchRate(semitones)
            val outLen = maxOf(1, (src.size / rate).toInt())
            val out = FloatArray(outLen)
            for (i in out.indices) {
                val pos = i * rate
                val lo = pos.toInt().coerceIn(0, src.size - 1)
                val hi = (lo + 1).coerceIn(0, src.size - 1)
                val frac = (pos - lo).toFloat()
                out[i] = src[lo] * (1f - frac) + src[hi] * frac
            }
            out
        }
    }

    private fun triggerSample(index: Int, volume: Float = 0.9f, sourcePad: Int = -1) {
        triggerStepSample(index, volume, sourcePad, StepCell(on = true))
    }

    /** Fire one sequencer step, honouring its cell: velocity scales
     * the hit, offset delays it, roll retriggers inside the step,
     * duration caps the ring, pitch resamples synth pads. A pad
     * with an imported sample plays that sample (not the synth) —
     * the old code always played the synth from sequencer steps. */
    private fun triggerStepSample(index: Int, volume: Float, sourcePad: Int, cell: StepCell) {
        val pad = if (sourcePad in 0 until SampleBank.PAD_COUNT) sourcePad else index
        val vol = volume * cell.velocity
        if (vol <= 0f) return
        val imported = importedSampleFor(pad)
        val harmony = if (followLiveChords && index in 0 until SampleBank.PAD_COUNT) {
            when (SampleBank.columnOf(index)) {
                3 -> soundingVoicing?.bass
                4, 5 -> soundingVoicing?.chord
                else -> null
            }
        } else null
        val buffer = imported ?: harmony ?: Pcm(pitchedSample(index, cell.pitchSemitones))
        val framesPerBeat = (SampleBank.SAMPLE_RATE * 60.0 / bpm).toInt().coerceAtLeast(1)
        val stepFrames = framesPerBeat / 4
        val hitFrames = (cell.durationBeats * framesPerBeat).toInt().coerceAtLeast(1)
        val roll = cell.roll.coerceIn(1, 4)
        for (k in 0 until roll) {
            // Offset applies to the first hit; roll hits subdivide
            // the step evenly after it.
            val delayBeats = cell.offsetBeats + if (roll > 1) k * (0.25f / roll) else 0f
            val delayFrames = (delayBeats * framesPerBeat).toInt().coerceAtLeast(0)
            val hitMax = if (roll > 1) (hitFrames / roll).coerceAtLeast(1) else hitFrames
            if (delayFrames <= 0) {
                pending.add(Voice(buffer, 0, vol, pad, maxFrames = hitMax))
            } else {
                delayedVoices.add(DelayedVoice(delayFrames, buffer, vol, pad, maxFrames = hitMax))
            }
        }
    }

    // Four seconds covers the longest delay division at 60 BPM.
    private val delayBuf = FloatArray(SampleBank.SAMPLE_RATE * 4)
    private val delayRight = FloatArray(delayBuf.size)
    private var delayPos = 0
    private val colSumL = FloatArray(SampleBank.COLUMNS)
    private val colSumR = FloatArray(SampleBank.COLUMNS)
    private val columnAlphas = FloatArray(SampleBank.COLUMNS)

    private var lastOutputLeft = 0
    private var lastOutputRight = 0
    private var blendFromLeft = 0
    private var blendFromRight = 0
    private var switchBlend = 0

    private fun mixLoop(at: AudioTrack) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        val localBlock = ShortArray(512 * 2)
        val midiBlock = ShortArray(128 * 2)
        val stamp = android.media.AudioTimestamp()
        val nsPerFrame = 1e9 / SampleBank.SAMPLE_RATE
        var written = 0L
        var underruns = at.underrunCount
        var nextPoll = 0L
        var clockAnchor = 0L
        var anchorFrame = 0L
        while (running) {
            val external = followMidiClock
            val outShorts = if (external) midiBlock else localBlock
            val now = System.nanoTime()
            if (now >= nextPoll || (external && clockAnchor == 0L)) {
                val currentUnderruns = at.underrunCount
                if (currentUnderruns > underruns) {
                    at.setBufferSizeInFrames(minOf(at.bufferCapacityInFrames, at.bufferSizeInFrames + 512))
                    underruns = currentUnderruns
                }
                clockAnchor = 0L
                if (external) {
                    if (at.getTimestamp(stamp) && now - stamp.nanoTime in 0..500_000_000L) {
                        clockAnchor = stamp.nanoTime
                        anchorFrame = stamp.framePosition
                    } else {
                        val queued = (written - at.playbackHeadPosition).toInt().coerceIn(0, at.bufferSizeInFrames)
                        clockAnchor = now
                        anchorFrame = written - queued
                    }
                }
                nextPoll = now + 100_000_000L
            }
            val presentation = if (external) clockAnchor + ((written - anchorFrame) * nsPerFrame).toLong() else now
            renderBlock(outShorts, now, presentation.coerceIn(now, now + 500_000_000L))
            var offset = 0
            while (running && offset < outShorts.size) {
                val count = at.write(outShorts, offset, outShorts.size - offset)
                if (count <= 0) return
                offset += count
                written += count / 2
            }
        }
    }

    @Synchronized
    internal fun renderBlock(outShorts: ShortArray, now: Long = System.nanoTime(), presentationNanos: Long = now) {
        val blockFrames = outShorts.size / 2
        val startBeat = totalBeats
        var clickReady = false
        // Drain pending one-shots into the voice list.
        while (true) {
            val v = pending.removeFirstOrNull() ?: break
            voices.add(v)
        }

        var firstFrame = 0
        // Advance the transport clock and fire step events.
        // The clock ONLY advances while playing: pausing used to
        // keep totalBeats running, so a bar boundary computed
        // while paused was already in the past on resume, and
        // imported loops kept looping out of phase with the bar.
        if (isPlaying) {
            val previousBar = rawBarNow()
            val pulse = midiPulse?.takeIf { it.isFresh(now) }
            val acquiring = pulse?.beat != null && pulse.beat + 1e-9 >= firstLockBeat
            if (acquiring) firstLockBeat = Double.POSITIVE_INFINITY
            val presentation = if (pulse?.beat != null) syncPresentation(presentationNanos, blockFrames)
                else presentationNanos
            clickReady = pulse?.beat != null
            val endBeat = nextTransportBeat(blockFrames, pulse, presentation, acquiring)
            if (pulse?.beat != null && (acquiring || (endBeat / 4).toInt() + 1 != previousBar)) {
                val outputBeat = pulse.beat + (presentation - pulse.timestampNanos) * pulse.bpm / 60e9
                for (voice in voices) {
                    if (!voice.transportLocked) continue
                    val pad = importedPads[voice.sourcePad] ?: continue
                    if (!pad.assignment.snapToTempo || pad.info.originalBpm == null) continue
                    val target = transportAlignedPos(voice.sample.size, voice.launchBeat, outputBeat)
                    val distance = kotlin.math.abs(target - voice.pos)
                    if (minOf(distance, voice.sample.size - distance) > blockFrames) {
                        voice.pos = target
                        voice.pitch = null
                        blendFromLeft = lastOutputLeft
                        blendFromRight = lastOutputRight
                        switchBlend = 128
                    }
                }
            }
            // A grid line can fall inside this buffer. Mix the outgoing pads up
            // to that frame before changing the live set. Use the clock's actual
            // advance, including MIDI corrections, without advancing it twice.
            if (pendingLoops.isNotEmpty()) {
                val firstBeat = if (acquiring)
                    endBeat - blockFrames * pulse.bpm / (60.0 * SampleBank.SAMPLE_RATE) else totalBeats
                while (pendingLoops.isNotEmpty()) {
                    val boundary = pendingLoops.values.minOrNull() ?: break
                    if (boundary > endBeat + 1e-9) break
                    val frame = if (endBeat <= firstBeat) 0 else
                        ((boundary - firstBeat) * blockFrames / (endBeat - firstBeat)).roundToInt().coerceIn(firstFrame, blockFrames)
                    if (frame > firstFrame) mixFrames(outShorts, firstFrame, frame)
                    firstFrame = frame
                    totalBeats = boundary
                    applyProjectAndScene()
                    applyPadChanges()
                }
            }
            totalBeats = endBeat
            applyProjectAndScene()
            val sequence = sequenceStore.selected()
            val sequencePosition = (totalBeats * 4).toInt() - sequenceStartBar * 16
            val step = sequencePosition.mod(sequence?.totalSteps ?: 16)
            if (step != lastStep) {
                val wrapped = lastStep > step
                if (wrapped && sequence?.loop == false && !songEnabled) {
                    // One-shot sequence: the bar finished, stop
                    // the transport instead of looping it.
                    lastStep = -1
                    isPlaying = false
                    onStepChanged?.invoke(-1)
                    onTransportPositionChanged?.invoke(1, 1, 0f)
                } else {
                    lastStep = step
                    if (step % 4 == 0 || soundingVoicing == null) soundingVoicing = targetVoicing
                    onStepChanged?.invoke(step)
                    // Circular beat counter (2026-11-02): the baseline
                    // starts at Bar 1 Beat 1 when Play is tapped or
                    // the first loop starts (totalBeats = 0 after
                    // Stop), and advances from there while playing.
                    val bar = (totalBeats / 4).toInt() + 1
                    val beatInBar = (totalBeats % 4).toInt() + 1
                    val progress = ((totalBeats % 4) / 4).toFloat()
                    onTransportPositionChanged?.invoke(bar, beatInBar, progress)
                    if (sequence != null && (!songEnabled || sequence.loop || sequencePosition < sequence.totalSteps)) {
                        for (pad in 0 until SampleBank.PAD_COUNT) {
                            val cell = sequence.cell(pad, step)
                            if (cell.on) triggerStepSample(pad, 0.9f * sequence.gain, pad, cell)
                        }
                    }
                    for (loopPad in activeLoops) {
                        if (importedPads.containsKey(loopPad)) continue
                        for ((s, sampleIdx) in SampleBank.loopPattern(loopPad)) {
                            if (s == step % 16) triggerSample(sampleIdx, 0.85f, loopPad)
                        }
                    }
                    // Drain voices triggered by this step immediately.
                    while (true) {
                        val v = pending.removeFirstOrNull() ?: break
                        voices.add(v)
                    }
                }
            }
            // Offset / roll hits wait out their delay on the
            // sample clock, frozen while paused.
            val delayIter = delayedVoices.iterator()
            while (delayIter.hasNext()) {
                val d = delayIter.next()
                d.framesLeft -= blockFrames
                if (d.framesLeft <= 0) {
                    delayIter.remove()
                    voices.add(Voice(d.sample, 0, d.volume, d.sourcePad, maxFrames = d.maxFrames))
                }
            }
            // SONG timeline: on every bar line, start/stop the
            // clips covering the new bar.
            if (songEnabled) {
                val barNow = (totalBeats / 4).toInt() + 1
                if (barNow != lastSongBar) {
                    lastSongBar = barNow
                    updateSongClips(barNow)
                }
            }
        }
        if (firstFrame < blockFrames) mixFrames(outShorts, firstFrame, blockFrames)
        if (syncClick.mode != SyncClick.Mode.OFF && isPlaying && clickReady && recordMode == RecordMode.OFF) {
            syncClick.mix(outShorts, startBeat, totalBeats, masterVolume)
        }
    }

    private fun applyProjectAndScene() {
        val project = nextProject
        if (project != null && totalBeats + 1e-9 >= projectBoundary) switchProject(project)
        val scene = queuedScene
        if (scene != null && totalBeats + 1e-9 >= sceneBoundary) applyScene(scene, sceneBoundary)
    }

    private fun applyPadChanges() {
        // Scenes and project changes take priority over older pad taps.
        val due = pendingLoops.filterValues { it <= totalBeats + 1e-9 }
        for ((pad, beat) in due) toggleLoopNow(pad, beat)
        // Imported loops can launch between sequencer steps, too.
        while (pending.isNotEmpty()) voices.add(pending.removeFirst())
    }

    private fun mixFrames(outShorts: ShortArray, firstFrame: Int, endFrame: Int) {
        // Live re-render swap: if BPM, key, Detect, or any
        // EDIT change re-rendered an imported loop that is
        // already sounding, swap its voice to the new buffer
        // HERE, in the mixer thread, at the transport-aligned
        // position — not at the next trigger, and not at its
        // old (wrong-tempo) position. Paused voices get the
        // same swap; they stay frozen (transportLocked) until
        // resume, so they resume at the new tempo in phase.
        // One-shot voices are never swapped: a one-shot that
        // already fired is an event, not a loop.
        if (voiceSwapRequested) {
            voiceSwapRequested = false
            val swapped = mutableListOf<Voice>()
            val swapIter = voices.iterator()
            while (swapIter.hasNext()) {
                val v = swapIter.next()
                if (v.transportLocked && v.sourcePad in activeLoops) {
                    val pad = importedPads[v.sourcePad]
                    val rendered = pad?.rendered
                    if (rendered != null && rendered.isNotEmpty() && rendered !== v.sample) {
                        val position = if (pad.assignment.snapToTempo && (pad.info.originalBpm ?: 0f) > 0f) {
                            transportAlignedPos(rendered.size, v.launchBeat)
                        } else {
                            v.pos % rendered.size
                        }
                        swapIter.remove()
                        swapped.add(
                            Voice(
                                rendered,
                                position,
                                v.volume, v.sourcePad, transportLocked = true, launchBeat = v.launchBeat,
                            )
                        )
                    }
                }
            }
            voices.addAll(swapped)
        }
        val root = lastChord?.rootPitchClass.takeIf { followLiveChords }
        for (voice in voices) {
            val imported = importedPads[voice.sourcePad]
            val source = voice.importedSource
            val shift = if (source != null && source.info.id == imported?.info?.id)
                liveShift(root, voice.baseKey, imported) else 0
            if (shift != 0 && voice.pitch == null) voice.pitch = LiveSamplePitch(voice.sample, voice.transportLocked)
            voice.pitch?.let {
                it.semitones = shift
                if (it.isDry()) voice.pitch = null
            }
        }
        updateMixerGains()
        val fx = fxState
        val cutoff = fx.masterFilterCutoffHz
        val masterAlpha = if (cutoff > 0f && cutoff < 18000f) FxMath.onePoleAlpha(cutoff, SampleBank.SAMPLE_RATE) else 0f
        for (col in columnAlphas.indices) {
            val hz = fx.columnFilterCutoffHz[col]
            columnAlphas[col] = if (hz > 0f && hz < 18000f) FxMath.onePoleAlpha(hz, SampleBank.SAMPLE_RATE) else 0f
        }
        val delaySamples = if (fx.delayEnabled) {
            FxMath.divisionFrames(fx.delayDivisionBeats, bpm, SampleBank.SAMPLE_RATE).coerceIn(1, delayBuf.size - 1)
        } else 0
        for (frame in firstFrame until endFrame) {
            // Sum voices per column, stereo: the per-column
            // filter and delay send work on column sums. Apply the
            // current pad gain and pan to every voice.
            java.util.Arrays.fill(colSumL, 0f)
            java.util.Arrays.fill(colSumR, 0f)
            val iter = voices.iterator()
            while (iter.hasNext()) {
                val v = iter.next()
                // Transport-locked (imported loop) voices freeze
                // while paused: they make no sound and do not
                // advance, so they resume exactly on the bar
                // instead of looping out of phase under a pause.
                // One-shot voices still play out while paused.
                if (!isPlaying && v.transportLocked) continue
                // Per-step Duration: cut the voice short.
                if (v.maxFrames > 0 && v.pos >= v.maxFrames) {
                    iter.remove()
                    continue
                }
                if (v.pos >= v.sample.size) {
                    if (v.transportLocked && v.sample.isNotEmpty()) {
                        v.pos = 0
                    } else {
                        iter.remove()
                        continue
                    }
                }
                val source = v.sourcePad
                val col = SampleBank.columnOf(source)
                val pitch = v.pitch
                pitch?.readFrame(v.pos)
                val left = (pitch?.left ?: v.sample.left[v.pos]) * v.volume
                val right = v.sample.right
                if (right == null) {
                    colSumL[col] += left * mixerGainL[source]
                    colSumR[col] += left * mixerGainR[source]
                } else {
                    colSumL[col] += left * stereoGainL[source]
                    colSumR[col] += (pitch?.right ?: right[v.pos]) * v.volume * stereoGainR[source]
                }
                v.pos++
            }
            // Per-column one-pole low-pass (Mixer "Eq Filter" tab),
            // then the master sum; the delay eats a per-column
            // send of the stereo filtered signal.
            var dryL = 0f
            var dryR = 0f
            var delayInputL = 0f
            var delayInputR = 0f
            for (c in colSumL.indices) {
                var filteredL = colSumL[c]
                var filteredR = colSumR[c]
                val alpha = columnAlphas[c]
                if (alpha > 0f) {
                    filteredL = FxMath.onePole(filteredL, columnFilterYL[c], alpha)
                    filteredR = FxMath.onePole(filteredR, columnFilterYR[c], alpha)
                    columnFilterYL[c] = filteredL
                    columnFilterYR[c] = filteredR
                }
                dryL += filteredL
                dryR += filteredR
                delayInputL += filteredL * fx.columnSends[c]
                delayInputR += filteredR * fx.columnSends[c]
            }
            dryL *= masterVolume
            dryR *= masterVolume
            // Master filter (XY pad X): one-pole low-pass on the mix.
            if (masterAlpha > 0f) {
                masterFilterYL = FxMath.onePole(dryL, masterFilterYL, masterAlpha)
                masterFilterYR = FxMath.onePole(dryR, masterFilterYR, masterAlpha)
                dryL = masterFilterYL
                dryR = masterFilterYR
            }
            repeatBuf[repeatWritePos] = dryL
            repeatRight[repeatWritePos] = dryR
            repeatWritePos = (repeatWritePos + 1) % repeatBuf.size
            if (repeatActive) {
                val readPos = FxMath.repeatReadPos(
                    repeatWritePos, repeatStartPos, repeatLenFrames, repeatBuf.size,
                )
                dryL = dryL * (1f - fx.beatRepeatMix) + repeatBuf[readPos] * fx.beatRepeatMix
                dryR = dryR * (1f - fx.beatRepeatMix) + repeatRight[readPos] * fx.beatRepeatMix
            }
            if (delaySamples > 0) {
                if (delayPos >= delaySamples) delayPos %= delaySamples
                val delayedL = delayBuf[delayPos]
                val delayedR = delayRight[delayPos]
                dryL += delayedL * fx.delayMix
                dryR += delayedR * fx.delayMix
                delayBuf[delayPos] = delayInputL * masterVolume + delayedL * fx.delayFeedback
                delayRight[delayPos] = delayInputR * masterVolume + delayedR * fx.delayFeedback
                delayPos = (delayPos + 1) % delaySamples
            }
            // Soft clip (tanh) instead of a hard clamp: several
            // loops + one-shots summing past 1.0 used to square
            // off into harsh distortion. tanh rounds the top off.
            val clampedL = kotlin.math.tanh(dryL.toDouble()).toFloat()
            val clampedR = kotlin.math.tanh(dryR.toDouble()).toFloat()
            var sampleLeft = (clampedL * 32767).toInt()
            var sampleRight = (clampedR * 32767).toInt()
            if (switchBlend > 0) {
                val mix = switchBlend / 128f
                sampleLeft = (sampleLeft * (1 - mix) + blendFromLeft * mix).toInt()
                sampleRight = (sampleRight * (1 - mix) + blendFromRight * mix).toInt()
                switchBlend--
            }
            lastOutputLeft = sampleLeft
            lastOutputRight = sampleRight
            val shortL = sampleLeft.toShort()
            val shortR = sampleRight.toShort()
            if (masterRecording) {
                val capture = checkNotNull(masterCapture)
                capture[masterFrames * 2] = shortL
                capture[masterFrames * 2 + 1] = shortR
                masterFrames++
                if (masterFrames == maxMasterFrames) {
                    masterRecording = false
                    masterCaptureFull = true
                    onMasterCaptureLimitReached?.invoke()
                }
            }
            outShorts[frame * 2] = shortL
            outShorts[frame * 2 + 1] = shortR
        }
    }
}

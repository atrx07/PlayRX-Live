package com.playrx.live.audio

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Advanced sample engine for PlayRX Live — pure Kotlin, no Android
 * APIs, so it is unit-testable on the JVM and shared by the live
 * mixer and the screenshot tests.
 *
 * This is the engine behind "sample import, but build all the
 * advanced engine over it" (user, 2026-11-01), modelled on what the
 * Remixlive Tutorial Tour shows, with PlayRX's own names and code:
 *
 * - Import: a user-owned WAV (PCM) file, or an OGG/MP3/AAC file
 *   decoded by Android's MediaCodec (see SampleDecoder.kt). The
 *   file is copied into app-private storage; PlayRX never bundles
 *   or downloads a Remixlive pack, even for testing.
 * - Tempo snap: a sample recorded at [SampleInfo.originalBpm] is
 *   time-stretched to the project BPM, pitch preserved (granular
 *   overlap-add, below). Turn snap off and the sample plays at
 *   its natural tempo.
 * - Cut to grid: start/end are snapped to the project-tempo grid
 *   (e.g. 1 beat = quarter note, 0.25 = 16th) so a sliced loop
 *   lands exactly on a bar/beat boundary.
 * - Transpose: per-pad semitone shift, plus octave shift.
 * - Project-key dynamics: when the project key changes, melodic
 *   samples (Bass, Melody/Synth, Pad, Vox, FX, Other) transpose by
 *   the in-key delta from their original key to the new project
 *   key, so they stay in key. Drum samples are exempt — a kick
 *   does not transpose with the key, in Remixlive or here.
 *   Per-pad Follow project key controls whether a known source key
 *   participates in transposition. Drum pads are exempt.
 * - Play modes: LOOP (repeat while active), ONE_SHOT (fire once),
 *   GATE (play while held).
 * - Per-pad: gain, stereo pan, one-pole
 *   low-pass filter, reverse, fade in/out, quantize (start and stop
 *   snapped to the next quantize boundary, in beats).
 *
 * Pitch + tempo, honestly: true independent pitch-shift +
 * time-stretch needs a phase vocoder. V1 does it in two real
 * steps that are testable and audible: (1) pitch-shift by
 * resampling at 2^(semitones/12), (2) time-stretch the pitched
 * buffer with windowed overlap-add (OLA) to the tempo-snapped
 * length, which preserves the pitched pitch while changing the
 * duration. OLA is not studio-grade, but it is real, it does not
 * pretend to be a vocoder, and it keeps loop pads in sync with
 * the transport clock.
 */

enum class PlayMode { LOOP, ONE_SHOT, GATE }

enum class KeyMode { MAJOR, MINOR }

data class DetectedKey(val pitchClass: Int, val mode: KeyMode?)

enum class SampleCategory {
    DRUM, BASS, MELODY, PAD, VOX, FX, OTHER;

    /** Only melodic categories follow a project-key change. */
    val followsProjectKey: Boolean
        get() = this != DRUM
}

data class SampleInfo(
    val id: String,
    val name: String,
    val fileName: String,
    val sampleRate: Int,
    val channels: Int,
    val frames: Int,
    val originalBpm: Float?,
    val originalKeyMidi: Int?,
    val category: SampleCategory,
    val originalKeyMode: KeyMode? = null,
    val folderId: String = "",
) {
    val durationSeconds: Float
        get() = if (sampleRate > 0) frames.toFloat() / sampleRate else 0f

    /** Length in beats at the sample's own BPM, if known. */
    val beatsAtOriginalBpm: Float?
        get() = originalBpm?.let { durationSeconds * it / 60f }
}

data class PadSample(
    val pad: Int,
    val sampleId: String,
    val playMode: PlayMode = PlayMode.ONE_SHOT,
    val gain: Float = 1f,
    val pan: Float = 0f,
    val transposeSemitones: Int = 0,
    val octaveShift: Int = 0,
    val snapToTempo: Boolean = true,
    val cutToGrid: Boolean = false,
    /** Grid division in beats: 1.0 = quarter, 0.5 = 8th, 0.25 = 16th. */
    val gridDivisionBeats: Float = 0.25f,
    val reverse: Boolean = false,
    /** -1 = whole sample. Frames are in the sample's own rate. */
    val startFrame: Int = -1,
    val endFrame: Int = -1,
    val fadeInFrames: Int = 0,
    val fadeOutFrames: Int = 0,
    /** Hz, 20000 = fully open. */
    val filterCutoffHz: Float = 20000f,
    /** Quantize loop starts and stops in beats: 0 = none, 1 = beat, 4 = bar. */
    val quantizeBeats: Float = 0f,
    val followProjectKey: Boolean = true,
    /** Retrigger count for ONE_SHOT / GATE pads (1 = once).
     * LOOP pads ignore it — they loop until stopped. */
    val repeatCount: Int = 1,
    val fitLoopToBars: Boolean = true,
    val followChordRoot: Boolean? = null,
) {
    fun followsChordRoot(info: SampleInfo): Boolean = followChordRoot ?:
        (info.category.followsProjectKey || SampleEngine.keyFromFilename(info.name) != null)
}

object SampleEngine {
    val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun pitchClassName(midiPitchClass: Int): String =
        NOTE_NAMES[((midiPitchClass % 12) + 12) % 12]

    fun midiNoteName(midi: Int): String {
        val pc = ((midi % 12) + 12) % 12
        val octave = midi / 12 - 1
        return "${NOTE_NAMES[pc]}$octave"
    }

    /** Parse "C3", "F#4", "Bb2", "C" (pitch class only, octave 4). */
    fun parseNoteName(name: String): Int? {
        val s = name.trim()
        if (s.isEmpty()) return null
        val letter = s[0].uppercaseChar()
        val base = when (letter) {
            'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11
            else -> return null
        }
        var i = 1
        var accidental = 0
        if (i < s.length && (s[i] == '#' || s[i] == 'b')) {
            accidental = if (s[i] == '#') 1 else -1
            i++
        }
        val octave = if (i < s.length) s.substring(i).toIntOrNull() ?: return null else 4
        return (octave + 1) * 12 + base + accidental
    }

    /** Playback rate for a semitone shift: +12 = 2x (octave up). */
    fun pitchRate(semitones: Int): Double = 2.0.pow(semitones / 12.0)

    /** Tempo-snap rate: project BPM / original BPM, or 1 if unknown. */
    fun tempoRate(projectBpm: Float, originalBpm: Float?): Double {
        if (originalBpm == null || originalBpm <= 0f || projectBpm <= 0f) return 1.0
        return (projectBpm / originalBpm).toDouble()
    }

    /**
     * In-key delta from a sample's original key to the project key,
     * as a 0..11 upward shift (nearest in-key pitch, octave kept).
     * E.g. original C (0) -> project F (5) = +5. Drums never call this.
     */
    fun keyDeltaSemitones(projectKeyMidi: Int?, originalKeyMidi: Int?): Int {
        if (projectKeyMidi == null || originalKeyMidi == null) return 0
        val p = ((projectKeyMidi % 12) + 12) % 12
        val o = ((originalKeyMidi % 12) + 12) % 12
        return (p - o + 12) % 12
    }

    /** Total semitone shift for a pad, including project-key dynamics. */
    fun totalTransposeSemitones(
        assignment: PadSample,
        info: SampleInfo,
        projectKeyMidi: Int?,
    ): Int {
        val keyDelta = if (assignment.followProjectKey && info.category.followsProjectKey) {
            keyDeltaSemitones(projectKeyMidi, info.originalKeyMidi)
        } else 0
        return assignment.transposeSemitones + assignment.octaveShift * 12 + keyDelta
    }

    /** Frames in one grid division at [bpm] and [sampleRate]. */
    fun gridFrames(sampleRate: Int, bpm: Float, divisionBeats: Float): Int {
        if (sampleRate <= 0 || bpm <= 0f || divisionBeats <= 0f) return 0
        return (sampleRate * 60.0 / bpm * divisionBeats).roundToInt()
    }

    /** Snap [start]/[end] to the grid: start down, end up, clamped. */
    fun cutToGrid(
        startFrame: Int,
        endFrame: Int,
        sampleRate: Int,
        bpm: Float,
        divisionBeats: Float,
    ): Pair<Int, Int> {
        val grid = gridFrames(sampleRate, bpm, divisionBeats)
        if (grid <= 0) return startFrame to endFrame
        val snappedStart = (startFrame / grid) * grid
        val snappedEnd = ((endFrame + grid - 1) / grid) * grid
        return snappedStart to maxOf(snappedEnd, snappedStart + grid)
    }

    /** Beats until the next quantize boundary from [currentBeat]. */
    fun beatsToNextQuantize(currentBeat: Double, quantizeBeats: Float): Double {
        if (quantizeBeats <= 0f) return 0.0
        val q = quantizeBeats.toDouble()
        val rem = currentBeat % q
        return if (rem == 0.0) 0.0 else q - rem
    }

    /** Cubic (Catmull-Rom) resample: rate > 1 = shorter + higher.
     * Linear interpolation aliases badly on pitched-up material;
     * cubic keeps transients and highs far cleaner for the same cost
     * class (render-time only, never realtime). */
    fun resample(input: FloatArray, rate: Double): FloatArray {
        if (input.isEmpty() || !rate.isFinite() || rate <= 0.0) return FloatArray(0)
        if (rate == 1.0) return input.copyOf()
        val output = FloatArray((input.size / rate).toInt().coerceAtLeast(1))
        val taps = 32
        val half = taps / 2
        val phases = 128
        val cutoff = 0.94 / maxOf(1.0, rate)
        val kernel = Array(phases) { phase ->
            val row = FloatArray(taps) { tap ->
                val x = tap - half + 1 - phase.toDouble() / phases
                val theta = PI * x / half
                val window = 0.42 + 0.5 * kotlin.math.cos(theta) + 0.08 * kotlin.math.cos(2 * theta)
                val sinc = if (kotlin.math.abs(x) < 1e-8) cutoff else sin(PI * cutoff * x) / (PI * x)
                (window * sinc).toFloat()
            }
            val sum = row.sum()
            for (i in row.indices) row[i] /= sum
            row
        }
        for (i in output.indices) {
            val position = i * rate
            val base = position.toInt()
            val weights = kernel[((position - base) * phases).toInt().coerceIn(0, phases - 1)]
            var value = 0f
            for (tap in weights.indices) {
                val source = (base + tap - half + 1).coerceIn(0, input.lastIndex)
                value += input[source] * weights[tap]
            }
            output[i] = value
        }
        return output
    }

    fun timeStretch(input: FloatArray, rate: Double, grain: Int = 1024): FloatArray =
        timeStretch(Pcm(input), rate, grain).left

    /** Linked-channel WSOLA with an absolute input clock and normalized overlap matching. */
    fun timeStretch(input: Pcm, rate: Double, grain: Int = 1024): Pcm {
        if (!input.isNotEmpty() || !rate.isFinite() || rate <= 0.0) return Pcm(FloatArray(0))
        if (rate == 1.0) return input.mapChannel { it.copyOf() }
        val target = (input.size / rate).toInt().coerceAtLeast(1)
        val windowSize = minOf(grain, input.size, target)
        if (windowSize < 64) return input.mapChannel { resample(it, rate) }
        val hop = windowSize / 2
        val left = FloatArray(target)
        val right = input.right?.let { FloatArray(target) }
        val weight = FloatArray(target)
        val window = FloatArray(windowSize) { i ->
            (0.5 - 0.5 * kotlin.math.cos(2 * PI * (i + 0.5) / windowSize)).toFloat()
        }

        // Match both channels against the same offset to retain stereo width and phase.
        fun score(tail: Int, head: Int): Double {
            var dot = 0.0
            var aEnergy = 0.0
            var bEnergy = 0.0
            for (i in 0 until hop step 4) {
                val a = input.left[tail + i]
                val b = input.left[head + i]
                dot += a * b
                aEnergy += a * a
                bEnergy += b * b
                input.right?.let {
                    val ar = it[tail + i]
                    val br = it[head + i]
                    dot += ar * br
                    aEnergy += ar * ar
                    bEnergy += br * br
                }
            }
            val energy = kotlin.math.sqrt(aEnergy * bEnergy)
            return if (energy < 1e-8) 0.0 else dot / energy
        }

        val lastRead = input.size - windowSize
        val range = minOf(512, hop)
        var previous = 0
        var write = 0
        while (write < target) {
            val expected = (write * rate).roundToInt().coerceIn(0, lastRead)
            var read = expected
            if (write > 0 && expected < lastRead) {
                val tail = previous + hop
                val low = (expected - range).coerceAtLeast(0)
                val high = (expected + range).coerceAtMost(lastRead)
                fun ranked(candidate: Int) = score(tail, candidate) -
                    0.12 * kotlin.math.abs(candidate - expected) / range
                var best = ranked(expected)
                for (candidate in low..high step 8) {
                    val rank = ranked(candidate)
                    if (rank > best) {
                        best = rank
                        read = candidate
                    }
                }
                for (candidate in maxOf(low, read - 7)..minOf(high, read + 7)) {
                    val rank = ranked(candidate)
                    if (rank > best) {
                        best = rank
                        read = candidate
                    }
                }
            }
            for (i in 0 until minOf(windowSize, target - write)) {
                val w = window[i]
                left[write + i] += input.left[read + i] * w
                if (right != null) right[write + i] += checkNotNull(input.right)[read + i] * w
                weight[write + i] += w
            }
            previous = read
            write += hop
        }
        for (i in weight.indices) {
            left[i] /= weight[i]
            if (right != null) right[i] /= weight[i]
        }
        return Pcm(left, right)
    }

    /** One-pole low-pass. Cutoff >= 20000 (or sampleRate/2) = bypass. */
    fun lowPass(input: FloatArray, cutoffHz: Float, sampleRate: Int): FloatArray {
        if (input.isEmpty() || cutoffHz >= 20000f || cutoffHz <= 0f || sampleRate <= 0) {
            return input.copyOf()
        }
        val rc = 1.0 / (2 * PI * cutoffHz)
        val dt = 1.0 / sampleRate
        val alpha = (dt / (rc + dt)).toFloat()
        val out = FloatArray(input.size)
        var prev = 0f
        for (i in input.indices) {
            prev += alpha * (input[i] - prev)
            out[i] = prev
        }
        return out
    }

    /**
     * Full render for one pad assignment: slice, cut-to-grid, reverse,
     * fades, pitch-shift, tempo-stretch, filter, gain. Pure, so the
     * mixer can re-render on BPM or project-key change without
     * re-reading the file.
     */
    /** Output rate of the mixer. Rendered buffers are always this rate. */
    const val OUTPUT_SAMPLE_RATE = 44100

    /**
     * Full render for one pad assignment: rate-convert to the mixer
     * rate, slice, cut-to-grid, reverse, fades, pitch-shift,
     * tempo-stretch, bar-length snap (LOOP only), filter, gain.
     * Pure, so the mixer can re-render on BPM or project-key change
     * without re-reading the file.
     *
     * Order matters, and two of these were the tempo bugs reported
     * 2026-11-02:
     * - Rate conversion FIRST: a 48 kHz file played at 44.1 kHz
     *   without conversion sounds ~8% slow and flat, and its tempo
     *   never matches the project. Converted buffers are always
     *   44100 Hz, so grid/bar math below is in output frames.
     * - Bar-length snap for LOOP pads: after tempo stretch, the
     *   buffer is stretched again to the nearest whole number of
     *   bars at the project BPM (min 1 bar) when tempo sync is enabled
     *   and source BPM is known. Without sync a loop
     *   whose length is not a bar multiple drifts a little further
     *   out of phase on every repeat, even if it starts on a bar.
     */
    fun renderPadSample(
        input: FloatArray,
        assignment: PadSample,
        info: SampleInfo,
        projectBpm: Float,
        projectKeyMidi: Int?,
    ): FloatArray = renderPadSample(Pcm(input), assignment, info, projectBpm, projectKeyMidi).left

    fun renderPadSample(
        input: Pcm,
        assignment: PadSample,
        info: SampleInfo,
        projectBpm: Float,
        projectKeyMidi: Int?,
    ): Pcm {
        if (!input.isNotEmpty()) return input
        val outRate = OUTPUT_SAMPLE_RATE
        // Convert the whole file to the mixer rate, then scale the
        // slice bounds into output frames. At 44100 Hz this is a no-op.
        var buf = input
        if (info.sampleRate > 0 && info.sampleRate != outRate) {
            buf = input.mapChannel { resample(it, info.sampleRate.toDouble() / outRate) }
        }
        val scale = if (info.sampleRate > 0) outRate.toDouble() / info.sampleRate else 1.0
        var start = if (assignment.startFrame >= 0) (assignment.startFrame * scale).toInt() else 0
        var end = if (assignment.endFrame >= 0) (assignment.endFrame * scale).toInt() else buf.size
        start = start.coerceIn(0, buf.size)
        end = end.coerceIn(start, buf.size)
        if (assignment.cutToGrid) {
            val (s, e) = cutToGrid(start, end, outRate, projectBpm, assignment.gridDivisionBeats)
            start = s.coerceIn(0, buf.size)
            end = e.coerceIn(start, buf.size)
        }
        buf = buf.mapChannel { channel ->
            val slice = channel.copyOfRange(start, end)
            if (assignment.reverse) slice.reverse()
            val fadeIn = minOf(assignment.fadeInFrames, slice.size)
            val fadeOut = minOf(assignment.fadeOutFrames, slice.size)
            for (i in 0 until fadeIn) slice[i] *= i.toFloat() / fadeIn
            for (i in 0 until fadeOut) slice[slice.lastIndex - i] *= i.toFloat() / fadeOut
            slice
        }
        // Pitch first (resample), then ONE tempo stretch (WSOLA,
        // pitch preserved). V2 combines tempo snap and bar-length
        // snap into a single stretch: v1 stretched twice in a row
        // (tempo, then bar), and every stretch adds artifacts.
        // The band-limited resampler suppresses pitch-up aliasing.
        val semitones = totalTransposeSemitones(assignment, info, projectKeyMidi)
        var stretchRate = 1.0
        // Audit fix 2026-11-02: pitch resampling changes duration,
        // so the tempo stretch applied to the *pitched* buffer must
        // be tempoRate / pitchRate, not tempoRate. With the old
        // value a transposed one-shot came out short/long by the
        // pitch factor (an octave up played at half duration even
        // with Snap on and project BPM = original BPM). LOOP pads
        // were accidentally saved by bar snap, which recomputes
        // the total stretch to a whole bar; one-shots have no bar
        // snap, so they carried the bug audibly. With the corrected
        // rate, afterTempo below is exactly the tempo-correct
        // length, and bar snap then only rounds to whole bars.
        var pitchRateValue = 1.0
        if (semitones != 0) {
            val pr = pitchRate(semitones)
            pitchRateValue = pr
            buf = buf.mapChannel { resample(it, pr) }
        }
        if (assignment.snapToTempo) {
            val rate = tempoRate(projectBpm, info.originalBpm) / pitchRateValue
            if (rate != 1.0) stretchRate = rate
        }
        // LOOP bar snap, folded into the same stretch: compute the
        // length after the tempo stretch, round it to whole bars,
        // and stretch once to that length instead of twice.
        val grain = if (info.category == SampleCategory.DRUM) 1024 else 2048
        if (assignment.playMode == PlayMode.LOOP && assignment.fitLoopToBars && assignment.snapToTempo &&
            (info.originalBpm ?: 0f) > 0f && projectBpm > 0f && buf.size > 4096
        ) {
            val afterTempo = (buf.size / stretchRate).toInt()
            val barFrames = outRate * 240.0 / projectBpm
            if (barFrames > 0) {
                val bars = maxOf(1, ((afterTempo.toDouble() / barFrames) + 0.5).toInt())
                val target = (bars * barFrames).roundToInt()
                if (kotlin.math.abs(target - afterTempo) > 1) {
                    stretchRate = buf.size.toDouble() / target
                }
            }
        }
        if (stretchRate != 1.0) buf = timeStretch(buf, stretchRate, grain)
        // Preserve short seams without altering the loop period.
        return buf.mapChannel { channel ->
            if (assignment.playMode == PlayMode.LOOP && channel.size > 4096) {
                val fade = minOf(128, channel.size / 4)
                for (i in 0 until fade) {
                    val f = i.toFloat() / fade
                    channel[i] *= f
                    channel[channel.lastIndex - i] *= f
                }
            }
            // The slice is already private to this render. Bypassing the
            // filter needs no second full-length copy of each channel.
            val cutoff = assignment.filterCutoffHz
            val filtered = if (cutoff >= 20000f || cutoff <= 0f) channel else lowPass(channel, cutoff, outRate)
            if (assignment.gain != 1f) {
                for (i in filtered.indices) filtered[i] *= assignment.gain
            }
            val repeats = assignment.repeatCount.coerceIn(1, 8)
            if (repeats == 1 || assignment.playMode == PlayMode.LOOP || filtered.isEmpty()) filtered
            else {
                val frames = minOf(filtered.size.toLong() * repeats, outRate.toLong() * 30).toInt()
                FloatArray(frames) { filtered[it % filtered.size] }
            }
        }
    }


    data class SourceMetadata(val bpm: Float?, val key: DetectedKey?)

    private val bpmLabel = Regex("""(?i)(?<![\p{L}\d.])(\d{2,3}(?:\.\d{1,2})?)[ _-]*bpm(?![\p{L}\d])""")
    private val keyLabel = Regex("""(?i)(?<![\p{L}\d])([A-G])([#♯b♭]?)[ _-]*(major|minor|maj|min|m)(?![\p{L}\d])""")

    fun keyFromFilename(name: String): DetectedKey? = keyLabel.find(name.substringBeforeLast('.', name))?.let { match ->
        val (letter, accidental, mode) = match.destructured
        val note = parseNoteName(letter + accidental.replace('♯', '#').replace('♭', 'b').lowercase())
        note?.let { DetectedKey(it.mod(12), if (mode == "M" || mode.startsWith("maj", true)) KeyMode.MAJOR else KeyMode.MINOR) }
    }

    fun analyzeSource(name: String, frames: FloatArray, sampleRate: Int): SourceMetadata {
        val stem = name.substringBeforeLast('.', name)
        val labeledBpm = bpmLabel.find(stem)?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { it in 30f..260f }
        val labeledKey = keyFromFilename(name)
        return SourceMetadata(labeledBpm ?: detectBpm(frames, sampleRate), labeledKey ?: detectKey(frames, sampleRate))
    }

    /**
     * Autodetect a sample's tempo (2026-11-02, user request).
     * Returns BPM in 60..200, or null when no clear tempo exists
     * (one-shot, pad, noise, too short). Never throws.
     *
     * Method, deliberately simple and loop-shaped:
     * - Low-pass the audio (one-pole, ~200 Hz) so kick/bass — which
     *   sit on beats — dominate over hats, which sit on eighths and
     *   would otherwise pull the answer to double tempo.
     * - RMS envelope, hop 512 samples. Autocorrelate the envelope
     *   for beat lags 60..200 BPM. Take the strongest peak, then
     *   prefer the earliest peak within 90% of it (so a 2-beat
     *   repetition does not win over the beat itself).
     * - Bar snap for loops: if the loop's duration is close to a
     *   whole number of bars at a nearby BPM (4/8/16/32 beats,
     *   within 5%), snap to that BPM. Loops are almost always whole
     *   bars, and this corrects small autocorrelation errors.
     * - A full-band envelope is tried too; the stronger peak wins.
     * Analysis is capped at the first 30 seconds so a long file
     * does not stall the import.
     */
    /**
     * Autodetect a sample's tempo (2026-11-02, v2 2026-11-02).
     * Returns BPM in 60..200, or null when no clear tempo exists
     * (one-shot, pad, noise, too short). Never throws.
     *
     * Why v2: v1 used only an RMS envelope. On real loops that
     * failed in two ways — eighth-note hats pulled it to double
     * tempo, and a flat tone's tiny RMS ripple invented a tempo
     * (fixed by a variation check, but the envelope itself was
     * still weak for melodic loops with no kick). V2 combines three
     * onset envelopes and lets them vote:
     * - Low-pass RMS (kick/bass, ~200 Hz one-pole): beats, not hats.
     * - Full-band RMS: general energy onsets.
     * - Spectral flux (STFT, Hann 1024, hop 512): magnitude increases
     *   across bins — responds to pitch changes and drum hits even
     *   when the overall level barely moves (melodic loops).
     * Each envelope is autocorrelated for beat lags 60..200 BPM.
     * Candidates within 4 BPM cluster together and their peaks sum;
     * the strongest cluster wins. If no cluster forms, the strongest
     * single candidate wins, but the low-pass (kick) candidate wins
     * any near-tie (within 10% of the best peak) — kick onsets are
     * the beat, hat onsets are the subdivision.
     * Analysis uses the loudest 30-second segment for long files
     * (a song's quiet intro must not set the tempo), and the whole
     * file for loops (almost always under 30 s). A whole-bar snap
     * (within 3%, tighter than v1's 5%) still applies to loops.
     * Tempo is inherently ambiguous for half-time/double-time feels;
     * the EDIT panel's x2 / /2 buttons exist for exactly that case,
     * and manual edit is never removed.
     */
    fun detectBpm(frames: FloatArray, sampleRate: Int): Float? {
        if (frames.isEmpty() || sampleRate <= 0) return null
        if (frames.size < sampleRate) return null // under 1 second
        // Loudest 30-second segment for long files.
        val maxFrames = sampleRate * 30
        val data: FloatArray = if (frames.size <= maxFrames) {
            frames
        } else {
            val block = sampleRate * 5
            var bestBlock = 0
            var bestRms = -1.0
            var b = 0
            while (b * block < frames.size) {
                val start = b * block
                val end = minOf(frames.size, start + block)
                var sum = 0.0
                for (i in start until end) sum += (frames[i] * frames[i]).toDouble()
                val rms = sum / (end - start).coerceAtLeast(1)
                if (rms > bestRms) { bestRms = rms; bestBlock = b }
                b++
            }
            val segStart = (bestBlock * block).coerceAtMost(frames.size - sampleRate * 10)
            val segEnd = minOf(frames.size, segStart + maxFrames)
            if (segEnd - segStart >= sampleRate * 10) frames.copyOfRange(segStart, segEnd) else frames.copyOfRange(0, maxFrames)
        }
        val hop = 512
        fun rmsEnvelope(lowPass: Boolean): FloatArray {
            val win = 512
            val n = maxOf(1, (data.size - win) / hop + 1)
            val env = FloatArray(n)
            var prev = 0f
            val alpha = if (lowPass) {
                val rc = 1.0 / (2 * PI * 200.0)
                val dt = 1.0 / sampleRate
                (dt / (rc + dt)).toFloat()
            } else 1f
            for (h in 0 until n) {
                var sum = 0.0
                for (i in 0 until win) {
                    var v = data[h * hop + i]
                    if (lowPass) {
                        prev += alpha * (v - prev)
                        v = prev
                    }
                    sum += (v * v).toDouble()
                }
                env[h] = kotlin.math.sqrt(sum / win).toFloat()
            }
            return finishEnvelope(env)
        }
        fun fluxEnvelope(): FloatArray {
            // STFT magnitude flux, Hann 1024, hop 512. Pure Kotlin FFT.
            val fftSize = 1024
            val nFrames = maxOf(1, (data.size - fftSize) / hop + 1)
            val env = FloatArray(nFrames)
            val window = DoubleArray(fftSize) { i ->
                0.5 * (1 - kotlin.math.cos(2 * PI * i / (fftSize - 1)))
            }
            var prevMag = DoubleArray(fftSize / 2 + 1)
            for (f in 0 until nFrames) {
                val re = DoubleArray(fftSize)
                val im = DoubleArray(fftSize)
                for (i in 0 until fftSize) {
                    re[i] = data[f * hop + i].toDouble() * window[i]
                }
                fft(re, im)
                var flux = 0.0
                for (k in 0..fftSize / 2) {
                    val mag = kotlin.math.sqrt(re[k] * re[k] + im[k] * im[k])
                    val diff = mag - prevMag[k]
                    if (diff > 0) flux += diff
                    prevMag[k] = mag
                }
                env[f] = flux.toFloat()
            }
            return finishEnvelope(env)
        }
        fun autocorrPeak(env: FloatArray): Pair<Float, Float>? {
            val hopsPerSecond = sampleRate.toDouble() / hop
            val lagMin = (hopsPerSecond * 60.0 / 200.0).toInt().coerceAtLeast(1)
            val lagMax = (hopsPerSecond * 60.0 / 60.0).toInt()
            if (env.size <= lagMax + 4) return null
            var varSum = 0.0
            for (v in env) varSum += (v * v).toDouble()
            if (varSum <= 0.0) return null
            val ac = DoubleArray(lagMax + 1)
            for (lag in lagMin..lagMax) {
                var s = 0.0
                for (i in 0 until env.size - lag) {
                    s += env[i].toDouble() * env[i + lag].toDouble()
                }
                ac[lag] = s / varSum
            }
            var maxVal = 0.0
            for (lag in lagMin..lagMax) if (ac[lag] > maxVal) maxVal = ac[lag]
            if (maxVal < 0.25) return null
            // Peak-picking fix (2026-11-02, melody-loop bug):
            // the old code took the *earliest* lag at >= 90% of
            // the max, then applied parabolic refinement to it
            // unclamped. For a melodic loop the RMS envelope is
            // smooth, so its autocorrelation peak is broad and
            // flat-topped: the earliest >= 90% point sits on the
            // rising edge, not on a peak, and there a - 2b + c
            // is ~0.006, so the refinement shift exploded to
            // ~-9 hops and turned a true 80 BPM peak into 97 BPM
            // (reproduced exactly on a real 80 BPM melody loop:
            // low/full both peaked at 80.7 yet returned 96.6/98.0,
            // while flux, whose peak is sharper, returned 80.4
            // and was outvoted). Two guards, both principled:
            // (1) take the earliest *local* peak >= 90% of max,
            // not any rising-edge point — a beat lag is a local
            // peak, and this still prefers the beat over a
            // stronger 2-beat repetition, which is what the
            // earliest rule was for; (2) only refine a concave
            // peak (denom < 0) and clamp the shift to half a hop,
            // because a valid parabolic shift for a local maximum
            // can never exceed that. With both guards the same
            // melody loop returns 80.2 on all three envelopes.
            var bestLag = lagMin
            var foundLocalPeak = false
            for (lag in (lagMin + 1) until lagMax) {
                if (ac[lag] >= maxVal * 0.9 && ac[lag] >= ac[lag - 1] && ac[lag] >= ac[lag + 1]) {
                    bestLag = lag; foundLocalPeak = true; break
                }
            }
            if (!foundLocalPeak) {
                for (lag in lagMin..lagMax) {
                    if (ac[lag] == maxVal) { bestLag = lag; break }
                }
            }
            var refined = bestLag.toDouble()
            if (bestLag > lagMin && bestLag < lagMax) {
                val a = ac[bestLag - 1]; val b = ac[bestLag]; val c = ac[bestLag + 1]
                val denom = a - 2 * b + c
                if (denom < 0.0) {
                    val shift = (0.5 * (a - c) / denom).coerceIn(-0.5, 0.5)
                    refined += shift
                }
            }
            val bpm = (60.0 * hopsPerSecond / refined).toFloat()
            if (bpm < 60f || bpm > 200f) return null
            return bpm to maxVal.toFloat()
        }
        val candidates = mutableListOf<Pair<Float, Float>>()
        val low = autocorrPeak(rmsEnvelope(lowPass = true))
        val full = autocorrPeak(rmsEnvelope(lowPass = false))
        val onset = fluxEnvelope()
        val flux = autocorrPeak(onset)
        if (low != null) candidates.add(low)
        if (full != null) candidates.add(full)
        if (flux != null) candidates.add(flux)
        val gridTempo = loopGridTempo(onset, frames.size, sampleRate, hop)
        if (candidates.isEmpty()) return gridTempo
        // Cluster candidates within 4 BPM, sum peaks per cluster.
        val clusters = mutableListOf<MutableList<Pair<Float, Float>>>()
        for (cand in candidates.sortedBy { it.first }) {
            val cluster = clusters.firstOrNull { kotlin.math.abs(it[0].first - cand.first) <= 4f }
            if (cluster != null) cluster.add(cand) else clusters.add(mutableListOf(cand))
        }
        val bestCluster = clusters.maxByOrNull { cluster -> cluster.sumOf { it.second.toDouble() } }!!
        var bpm = (bestCluster.sumOf { (it.first * it.second).toDouble() } / bestCluster.sumOf { it.second.toDouble() }).toFloat()
        // Kick tie-break: if the low-pass candidate is within 10% of
        // the best peak but was outvoted by a subdivision cluster,
        // trust the kick — it marks beats, not subdivisions.
        val bestPeak = candidates.maxOf { it.second }
        if (low != null && low.second >= bestPeak * 0.9f && kotlin.math.abs(low.first - bpm) > 4f) {
            bpm = low.first
        }
        // Bar snap, tightened to 3%: loops are whole bars.
        val durationSec = frames.size.toDouble() / sampleRate
        var snapped = bpm
        var bestErr = 0.03f
        for (beats in listOf(4, 8, 16, 32, 64)) {
            val candidate = (beats * 60.0 / durationSec).toFloat()
            if (candidate < 60f || candidate > 200f) continue
            val err = kotlin.math.abs(candidate - bpm) / bpm
            if (err < bestErr) { bestErr = err; snapped = candidate }
        }
        if (snapped != bpm || gridTempo == null) return snapped
        return gridTempo
    }

    /** A trimmed loop suggests a few possible tempos. Accept one only when
     * distinct attacks repeatedly land at the same subdivision phase. */
    private fun loopGridTempo(onset: FloatArray, length: Int, sampleRate: Int, hop: Int): Float? {
        val threshold = (onset.maxOrNull() ?: return null) * 0.12f
        if (threshold <= 0) return null
        val attacks = (2 until onset.size - 2).filter { i ->
            onset[i] > threshold && onset[i] > onset[i - 1] && onset[i] >= onset[i + 1] &&
                onset[i] > onset[i - 2] && onset[i] >= onset[i + 2]
        }
        if (attacks.size < 6 || attacks.last() - attacks.first() < onset.size / 2) return null
        val weight = attacks.sumOf { onset[it].toDouble() }
        fun coherence(bpm: Double, subdivision: Int): Double {
            val radiansPerHop = 2 * PI * bpm * subdivision * hop / (60 * sampleRate)
            var x = 0.0
            var y = 0.0
            for (i in attacks) {
                x += onset[i] * kotlin.math.cos(i * radiansPerHop)
                y += onset[i] * sin(i * radiansPerHop)
            }
            return kotlin.math.hypot(x, y) / weight
        }
        // Prefer a conventional quarter-note interpretation in half/double-time ties.
        var best: Float? = null
        var bestScore = 0.36
        for (beats in listOf(4, 8, 16, 32, 64, 128, 256)) {
            val bpm = beats * 60.0 * sampleRate / length
            if (bpm !in 60.0..200.0) continue
            val alignment = maxOf(coherence(bpm, 2), coherence(bpm, 4))
            val score = alignment - if (bpm in 80.0..165.0) 0.0 else 0.08
            if (score > bestScore) {
                bestScore = score
                best = bpm.toFloat()
            }
        }
        return best
    }

    /** Mean-removal + flat-envelope guard, shared by all envelopes. */
    private fun finishEnvelope(env: FloatArray): FloatArray {
        if (env.isEmpty()) return env
        val mean = env.average().toFloat()
        var varSum = 0.0
        for (v in env) varSum += (v - mean) * (v - mean)
        val std = kotlin.math.sqrt(varSum / env.size)
        if (mean > 0f && std < 0.05f * mean) return FloatArray(env.size)
        for (i in env.indices) env[i] -= mean
        return env
    }

    /**
     * Estimate major/minor key from spectral peaks spread across the clip.
     * Ignore weak, broadband and ambiguous results so a drum hit or a
     * noisy transient does not become a source key for automatic transposition.
     * A sustained fundamental can establish pitch class without establishing mode.
     */
    fun detectKey(frames: FloatArray, sampleRate: Int): DetectedKey? {
        val size = 16384
        if (sampleRate < 8000 || frames.size < sampleRate / 8) return null
        val windowSize = minOf(size, frames.size)
        val window = DoubleArray(windowSize) { 0.5 - 0.5 * kotlin.math.cos(2 * PI * it / (windowSize - 1)) }
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        val magnitude = DoubleArray(size / 2)
        val chroma = DoubleArray(12)
        val windows = (1 + (frames.size - windowSize) / (windowSize / 2)).coerceAtMost(16)
        val firstBin = (30.0 * size / sampleRate).toInt().coerceAtLeast(2)
        val lastBin = minOf((2200.0 * size / sampleRate).toInt(), magnitude.lastIndex - 1)
        val singleNotes = IntArray(12)
        var tonalWindows = 0
        val frequencies = DoubleArray(lastBin + 1)
        val strengths = DoubleArray(lastBin + 1)
        for (index in 0 until windows) {
            val start = if (windows == 1) 0 else ((frames.size - windowSize).toLong() * index / (windows - 1)).toInt()
            re.fill(0.0)
            im.fill(0.0)
            for (i in 0 until windowSize) re[i] = frames[start + i] * window[i]
            fft(re, im)
            for (bin in firstBin - 1..lastBin + 1) {
                magnitude[bin] = kotlin.math.hypot(re[bin], im[bin])
            }
            val peak = (firstBin..lastBin).maxOfOrNull { magnitude[it] } ?: continue
            if (peak < 0.01) continue
            val mean = (firstBin..lastBin).sumOf { magnitude[it] } / (lastBin - firstBin + 1)
            if (peak < 8 * mean) continue
            var peaks = 0
            for (bin in firstBin..lastBin) {
                val center = magnitude[bin]
                val left = magnitude[bin - 1]
                val right = magnitude[bin + 1]
                if (center < 0.15 * peak || center <= left || center <= right) continue
                val offset = 0.5 * (left - right) / (left - 2 * center + right)
                val hz = (bin + offset) * sampleRate / size
                frequencies[peaks] = hz
                strengths[peaks++] = center - 0.25 * (left - right) * offset
            }
            if (peaks == 0) continue
            tonalWindows++
            var fundamentalPower = 0.0
            var strongestPower = 0.0
            var single = 0
            for (i in 0 until peaks) {
                // A strong fifth or third in the overtone series of one note
                // is not evidence of a separate chord tone.
                val overtone = (0 until i).any { lower ->
                    val ratio = frequencies[i] / frequencies[lower]
                    val harmonic = ratio.roundToInt()
                    harmonic in 2..10 && kotlin.math.abs(ratio / harmonic - 1) < 0.009 &&
                        strengths[lower] >= strengths[i] * 0.25
                }
                if (overtone) continue
                val note = (69 + 12 * kotlin.math.log2(frequencies[i] / 440.0)).roundToInt().mod(12)
                chroma[note] += kotlin.math.sqrt(strengths[i])
                val power = strengths[i] * strengths[i]
                fundamentalPower += power
                if (power > strongestPower) {
                    strongestPower = power
                    single = note
                }
            }
            // Short attacks can put weak sidebands around the same pitched note.
            if (strongestPower >= fundamentalPower * 0.90) singleNotes[single]++
        }
        val single = singleNotes.indices.maxBy { singleNotes[it] }
        if (tonalWindows > 0 && singleNotes[single] >= tonalWindows * 0.9 &&
            tonalWindows >= (windows + 1) / 2) {
            return DetectedKey(single, null)
        }
        val strongest = chroma.maxOrNull() ?: return null
        if (strongest == 0.0 || chroma.count { it >= strongest * 0.12 } < 3) return null

        // Krumhansl–Schmuckler key profiles, compared with Pearson correlation.
        val profiles = mapOf(
            KeyMode.MAJOR to doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88),
            KeyMode.MINOR to doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17),
        )
        val mean = chroma.average()
        val norm = kotlin.math.sqrt(chroma.sumOf { (it - mean) * (it - mean) })
        if (norm == 0.0) return null
        val scores = profiles.flatMap { (mode, profile) ->
            val profileMean = profile.average()
            val centered = profile.map { it - profileMean }
            val profileNorm = kotlin.math.sqrt(centered.sumOf { it * it })
            (0 until 12).map { root ->
                val score = centered.indices.sumOf { degree ->
                    centered[degree] * (chroma[(root + degree) % 12] - mean)
                } / (norm * profileNorm)
                DetectedKey(root, mode) to score
            }
        }.sortedByDescending { it.second }
        val (key, score) = scores.first()
        return key.takeIf { score >= 0.7 && score - scores[1].second >= 0.06 }
    }

    /** Iterative radix-2 FFT, in place on [re]/[im]. Size must be a power of two. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = kotlin.math.cos(ang)
            val wi = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var wpr = 1.0
                var wpi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * wpr - im[i + k + len / 2] * wpi
                    val vi = re[i + k + len / 2] * wpi + im[i + k + len / 2] * wpr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nwr = wpr * wr - wpi * wi
                    wpi = wpr * wi + wpi * wr
                    wpr = nwr
                }
                i += len
            }
            len *= 2
        }
    }

    // ---- WAV parsing (PCM 16/24/32 + float32, RIFF, planar PCM) ----

    data class WavData(val sampleRate: Int, val channels: Int, val pcm: Pcm) {
        val frames: FloatArray get() = pcm.left
    }

    private fun u16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, o: Int): Int {
        var v = 0
        for (i in 0 until 4) v = v or ((b[o + i].toInt() and 0xFF) shl (8 * i))
        return v
    }

    private fun s16(b: ByteArray, o: Int): Int {
        val v = u16(b, o)
        return if (v >= 32768) v - 65536 else v
    }

    /** Returns null for non-WAV / unsupported formats — never throws. */
    fun parseWav(bytes: ByteArray): WavData? {
        if (bytes.size < 44) return null
        if (!(bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte())) return null
        if (!(bytes[8] == 'W'.code.toByte() && bytes[9] == 'A'.code.toByte() &&
                bytes[10] == 'V'.code.toByte() && bytes[11] == 'E'.code.toByte())) return null
        var pos = 12
        var audioFormat = -1
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataStart = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = u32(bytes, pos + 4)
            val body = pos + 8
            if (size < 0) return null
            val next = body.toLong() + size + (size and 1)
            val available = minOf(size, bytes.size - body)
            when (id) {
                "fmt " -> {
                    if (available >= 16) {
                        audioFormat = u16(bytes, body)
                        channels = u16(bytes, body + 2)
                        sampleRate = u32(bytes, body + 4)
                        bitsPerSample = u16(bytes, body + 14)
                        if (audioFormat == 0xfffe && available >= 40) {
                            audioFormat = u32(bytes, body + 24)
                        }
                    }
                }
                "data" -> {
                    dataStart = body
                    dataLen = available
                }
            }
            if (next > bytes.size) break
            pos = next.toInt()
        }
        if (dataStart < 0 || channels !in 1..32 || sampleRate <= 0) return null
        when (audioFormat) {
            1 -> if (bitsPerSample !in listOf(8, 16, 24, 32)) return null
            3 -> if (bitsPerSample != 32) return null
            else -> return null
        }
        val bytesPerSample = when (audioFormat) {
            1 -> bitsPerSample / 8
            else -> 4 // float32
        }
        if (bytesPerSample <= 0) return null
        val frameBytes = bytesPerSample * channels
        val frames = minOf(dataLen / frameBytes, (bytes.size - dataStart) / frameBytes)
        if (frames <= 0) return null
        val pcm = decodePcm(frames, channels) { f, ch ->
            val o = dataStart + f * frameBytes + ch * bytesPerSample
            when {
                audioFormat == 3 -> {
                    val bits = u32(bytes, o)
                    java.lang.Float.intBitsToFloat(bits)
                }
                bitsPerSample == 16 -> s16(bytes, o) / 32768f
                bitsPerSample == 24 -> {
                    val raw = (bytes[o].toInt() and 0xFF) or
                        ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                        (bytes[o + 2].toInt() shl 16)
                    raw / 8388608f
                }
                bitsPerSample == 32 -> {
                    // u32() returns a signed Int; dividing it as a
                    // float already gives the correct -1..1 range.
                    u32(bytes, o).toFloat() / 2147483648f
                }
                bitsPerSample == 8 -> ((bytes[o].toInt() and 0xFF) - 128) / 128f
                else -> 0f
            }
        }
        return WavData(sampleRate, channels, pcm)
    }

    // ---- Manifest JSON (manual — no Gson/serialization dependency) ----

    private fun esc(s: String): String = s
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r")

    fun manifestToJson(samples: List<SampleInfo>, folders: List<SampleFolder> = emptyList()): String {
        val sb = StringBuilder()
        sb.append("[")
        samples.forEachIndexed { idx, s ->
            if (idx > 0) sb.append(",")
            sb.append("{")
            sb.append("\"id\":\"${esc(s.id)}\",")
            sb.append("\"name\":\"${esc(s.name)}\",")
            sb.append("\"fileName\":\"${esc(s.fileName)}\",")
            sb.append("\"sampleRate\":${s.sampleRate},")
            sb.append("\"channels\":${s.channels},")
            sb.append("\"frames\":${s.frames},")
            sb.append("\"originalBpm\":${s.originalBpm?.toString() ?: "null"},")
            sb.append("\"originalKeyMidi\":${s.originalKeyMidi?.toString() ?: "null"},")
            if (s.folderId.isNotEmpty()) sb.append("\"folderId\":\"${esc(s.folderId)}\",")
            s.originalKeyMode?.let { sb.append("\"originalKeyMode\":\"${it.name}\",") }
            sb.append("\"category\":\"${s.category.name}\"")
            sb.append("}")
        }
        folders.forEachIndexed { idx, folder ->
            if (idx > 0 || samples.isNotEmpty()) sb.append(",")
            sb.append("{\"id\":\"${esc(folder.id)}\",\"name\":\"${esc(folder.name)}\",")
            sb.append("\"parentId\":\"${esc(folder.parentId)}\"}")
        }
        sb.append("]")
        return sb.toString()
    }

    // These patterns are shared by every entry, including large batch imports.
    private val stringFields = listOf("id", "name", "fileName", "folderId", "parentId", "category", "originalKeyMode")
        .associateWith { Regex("\"$it\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"") }
    private val intFields = listOf("sampleRate", "channels", "frames", "originalKeyMidi")
        .associateWith { Regex("\"$it\"\\s*:\\s*(-?\\d+)") }
    private val bpmField = Regex("\"originalBpm\"\\s*:\\s*(-?[0-9.]+)")

    private fun jsonString(obj: String, key: String): String? {
        val m = stringFields.getValue(key).find(obj) ?: return null
        return m.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\")
    }

    private fun jsonInt(obj: String, key: String): Int? =
        intFields.getValue(key).find(obj)?.groupValues?.get(1)?.toIntOrNull()

    /** Parses what [manifestToJson] wrote. Malformed entries are skipped. */
    fun manifestFromJson(json: String): List<SampleInfo> = libraryFromJson(json).samples

    internal fun libraryFromJson(json: String): SampleLibrary {
        val folders = mutableListOf<SampleFolder>()
        val out = mutableListOf<SampleInfo>()
        var depth = 0
        var start = -1
        var quoted = false
        var escaped = false
        for (i in json.indices) {
            if (quoted) {
                if (escaped) escaped = false
                else if (json[i] == '\\') escaped = true
                else if (json[i] == '"') quoted = false
                continue
            }
            if (json[i] == '"') {
                quoted = true
                continue
            }
            when (json[i]) {
                '{' -> { if (depth == 0) start = i; depth++ }
                '}' -> {
                    depth--
                    if (depth == 0 && start >= 0) {
                        val obj = json.substring(start, i + 1)
                        val id = jsonString(obj, "id") ?: continue
                        val name = jsonString(obj, "name") ?: continue
                        val parent = jsonString(obj, "parentId")
                        if (parent != null) {
                            folders.add(SampleFolder(id, name, parent))
                            continue
                        }
                        val fileName = jsonString(obj, "fileName") ?: continue
                        val sr = jsonInt(obj, "sampleRate") ?: continue
                        val ch = jsonInt(obj, "channels") ?: continue
                        val frames = jsonInt(obj, "frames") ?: continue
                        val catName = jsonString(obj, "category") ?: "OTHER"
                        val cat = runCatching { SampleCategory.valueOf(catName) }.getOrDefault(SampleCategory.OTHER)
                        out.add(
                            SampleInfo(
                                id, name, fileName, sr, ch, frames,
                                bpmField.find(obj)?.groupValues?.get(1)?.toFloatOrNull(),
                                jsonInt(obj, "originalKeyMidi"),
                                cat,
                                KeyMode.entries.firstOrNull { it.name == jsonString(obj, "originalKeyMode") },
                                jsonString(obj, "folderId").orEmpty(),
                            )
                        )
                        start = -1
                    }
                }
            }
        }
        return SampleLibrary(out, folders)
    }

    /** Sine test tone, for unit tests and for a silent-free fallback. */
    fun sineTone(freqHz: Double, seconds: Double, sampleRate: Int = 44100): FloatArray {
        val n = (seconds * sampleRate).toInt()
        return FloatArray(n) { i ->
            sin(2 * PI * freqHz * i / sampleRate).toFloat()
        }
    }
}

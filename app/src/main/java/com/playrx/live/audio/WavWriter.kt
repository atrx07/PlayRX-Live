package com.playrx.live.audio

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A completed interleaved stereo capture and the number of valid frames in its buffer. */
internal class MasterRecording(val samples: ShortArray, val frames: Int)

/**
 * WAV export (2026-11-08) — Master Audio recording writes the live
 * mix to a 16-bit PCM WAV file, pure Kotlin + java.io so the writer
 * itself is unit-testable on the JVM with temp files.
 *
 * Format: RIFF/WAVE, PCM (format 1), mono or stereo, 44100 Hz,
 * 16-bit samples. Float samples are expected in -1..1 and are
 * hard-clipped on write (the live mixer already soft-clips with
 * tanh; this is the last-resort guard for an offline render).
 */
object WavWriter {
    fun writeWav(file: File, samples: FloatArray, sampleRate: Int, channels: Int = 1): Boolean =
        writePcm(file, samples.size, sampleRate, channels) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767).toInt().toShort()
        }

    @Synchronized
    internal fun saveMasterRecording(directory: File, name: String, recording: MasterRecording): File? {
        val names = sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name-$it" }
        val file = names.map { File(directory, "$it.wav") }.first { !it.exists() }
        val saved = writePcm(file, recording.frames * 2, SampleBank.SAMPLE_RATE, 2) { recording.samples[it] }
        return file.takeIf { saved }
    }

    private inline fun writePcm(
        file: File,
        sampleCount: Int,
        sampleRate: Int,
        channels: Int,
        sampleAt: (Int) -> Short,
    ): Boolean {
        if (sampleRate <= 0 || channels !in 1..2 || sampleCount < channels) return false
        return writeAtomically(file) { temp ->
            val frames = sampleCount / channels
            FileOutputStream(temp).use { out ->
                out.write(header(frames, sampleRate, channels))
                val pcm = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until frames * channels) {
                    if (!pcm.hasRemaining()) {
                        out.write(pcm.array())
                        pcm.clear()
                    }
                    pcm.putShort(sampleAt(i))
                }
                out.write(pcm.array(), 0, pcm.position())
                out.fd.sync()
            }
        }
    }

    private fun header(frames: Int, sampleRate: Int, channels: Int): ByteArray {
        val blockAlign = channels * 2
        val dataSize = frames * blockAlign
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * blockAlign)
        header.putShort(blockAlign.toShort())
        header.putShort(16) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        return header.array()
    }

    internal fun writeStereo(output: OutputStream, frames: Int, render: (ShortArray) -> Unit) {
        output.write(header(frames, SampleBank.SAMPLE_RATE, 2))
        val block = ShortArray(1024)
        val pcm = ByteBuffer.allocate(block.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        var remaining = frames
        while (remaining > 0) {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
            val samples = if (remaining >= 512) block else ShortArray(remaining * 2)
            render(samples)
            pcm.clear()
            for (sample in samples) pcm.putShort(sample)
            output.write(pcm.array(), 0, pcm.position())
            remaining -= samples.size / 2
        }
    }

    /** Minimal RIFF header read-back, for the unit test and for
     * validating an export before sharing it. */
    data class WavInfo(val sampleRate: Int, val channels: Int, val frames: Int)

    fun readInfo(file: File): WavInfo? {
        return try {
            val bytes = file.readBytes()
            if (bytes.size < 44) return null
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (String(bytes.copyOfRange(0, 4), Charsets.US_ASCII) != "RIFF") return null
            if (String(bytes.copyOfRange(8, 12), Charsets.US_ASCII) != "WAVE") return null
            val channels = buf.getShort(22).toInt()
            val sampleRate = buf.getInt(24)
            val dataSize = buf.getInt(40)
            val frames = if (channels > 0) dataSize / (channels * 2) else 0
            WavInfo(sampleRate, channels, frames)
        } catch (_: Exception) {
            null
        }
    }
}

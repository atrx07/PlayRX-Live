package com.playrx.live.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/**
 * Android decoder for non-WAV files (OGG Vorbis, MP3, AAC/M4A).
 *
 * WAV files never reach here — SampleEngine.parseWav handles them
 * in pure Kotlin. This file exists so "import" is not WAV-only:
 * MediaExtractor + MediaCodec decode the file to PCM 16-bit, which
 * keeps the left and right channels, just like a WAV buffer.
 *
 * Failure is not fatal: callers catch and report "could not decode
 * this file" instead of crashing. A 30-second cap keeps a bad file
 * from hanging the import.
 */
object SampleDecoder {
    fun decodeToPcm(context: Context, uri: Uri): SampleEngine.WavData? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            extractor.selectTrack(trackIndex)
            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                // Keep codec output in primitive chunks. Boxing every sample
                // can exhaust the heap while the previous set is still playing.
                val chunks = mutableListOf<ShortArray>()
                var sampleCount = 0
                var inputDone = false
                var outputDone = false
                val deadline = System.currentTimeMillis() + 30_000
                val info = MediaCodec.BufferInfo()
                while (!outputDone && System.currentTimeMillis() < deadline) {
                    if (Thread.currentThread().isInterrupted) return null
                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val buf = codec.getInputBuffer(inIndex) ?: continue
                            buf.clear()
                            val read = extractor.readSampleData(buf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIndex >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIndex)
                            if (outBuf != null && info.size > 0) {
                                val shorts = ShortArray(info.size / 2)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.asShortBuffer().get(shorts)
                                if (shorts.size > Int.MAX_VALUE - sampleCount) return null
                                chunks.add(shorts)
                                sampleCount += shorts.size
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val output = codec.outputFormat
                            sampleRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> { /* loop */ }
                    }
                }
                if (!outputDone || channels <= 0 || sampleCount < channels) return null
                val frames = sampleCount / channels
                val left = FloatArray(frames)
                val right = if (channels > 1) FloatArray(frames) else null
                var index = 0
                for (chunk in chunks) {
                    for (value in chunk) {
                        val frame = index / channels
                        if (frame == frames) break
                        when (index % channels) {
                            0 -> left[frame] = value / 32768f
                            1 -> right!![frame] = value / 32768f
                        }
                        index++
                    }
                }
                return SampleEngine.WavData(sampleRate, channels, Pcm(left, right))
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { extractor.release() }
        }
    }
}

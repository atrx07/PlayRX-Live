package com.playrx.live.audio

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil

/** Offline stereo mix and column stems rendered by the same mixer as playback. */
internal object SongBounce {
    fun export(
        target: File,
        stems: Boolean,
        project: ProjectData,
        decodeSample: (String) -> Pair<Pcm, SampleInfo>?,
    ): Boolean {
        val preparation = PlaybackEngine()
        val prepared = preparation.prepareProject(project, decodeSample = decodeSample) ?: return false
        val lastClipBar = prepared.song.list().maxOfOrNull { it.endBar }
        val bars = lastClipBar ?: prepared.sequences.selected()?.takeIf { it.stepCount() > 0 }?.bars ?: return false
        val frames = ceil(bars * 4 * 60.0 * SampleBank.SAMPLE_RATE / prepared.tempo).toInt()

        fun render(output: OutputStream, column: Int? = null) {
            val engine = PlaybackEngine()
            engine.loadPreparedProject(prepared)
            if (column != null) {
                for (index in 0 until SampleBank.COLUMNS) {
                    if (index != column) engine.setColumnMuted(index, true)
                }
            }
            engine.setSongEnabled(true)
            engine.setPlaying(true)
            WavWriter.writeStereo(output, frames, engine::renderBlock)
        }

        return writeAtomically(target) { temp ->
            FileOutputStream(temp).use { stream ->
                if (stems) {
                    ZipOutputStream(stream.buffered()).use { zip ->
                        for ((index, name) in SampleBank.COLUMN_NAMES.withIndex()) {
                            zip.putNextEntry(ZipEntry("${index + 1}-$name.wav"))
                            render(zip, index)
                            zip.closeEntry()
                        }
                    }
                } else {
                    render(stream)
                    stream.fd.sync()
                }
            }
        }
    }
}

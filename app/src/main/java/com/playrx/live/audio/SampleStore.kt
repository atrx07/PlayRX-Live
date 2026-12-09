package com.playrx.live.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/**
 * App-private sample library: files + manifest.
 *
 * - Files live in filesDir/samples/ (private, no storage permission
 *   needed for playback, and no sample is ever uploaded anywhere).
 * - The manifest is filesDir/samples/manifest.json, written by
 *   SampleEngine.manifestToJson and read by manifestFromJson.
 * - Import flow: SAF picker -> copy bytes -> WAV parse, or
 *   MediaCodec decode for OGG/MP3/AAC -> write a canonical WAV
 *   copy? No — v1 keeps the original bytes as copied, and stores
 *   the decoded PCM in memory only. On next launch, the manifest
 *   is re-read and each file is re-decoded (WAV fast, MediaCodec
 *   for the rest). That keeps the store simple and the manifest
 *   the single source of truth.
 * - Import stores BPM and key estimates when the audio supports them.
 *   Unknown source metadata stays unset until the user enters it.
 */
object SampleStore {
    private const val DIR = "samples"
    private const val MANIFEST = "manifest.json"

    private fun dir(context: Context): File {
        val d = File(context.filesDir, DIR)
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun loadManifest(context: Context): List<SampleInfo> {
        val f = File(dir(context), MANIFEST)
        if (!f.exists()) return emptyList()
        return runCatching { SampleEngine.manifestFromJson(f.readText()) }.getOrDefault(emptyList())
    }

    private fun saveManifest(context: Context, samples: List<SampleInfo>): Boolean =
        writeAtomically(File(dir(context), MANIFEST)) { it.writeText(SampleEngine.manifestToJson(samples)) }

    fun sampleFile(context: Context, info: SampleInfo): File = File(dir(context), info.fileName)

    /** Delete the app's copy of the sample and its manifest entry. */
    @Synchronized
    fun deleteSample(context: Context, info: SampleInfo): Boolean {
        if (!saveManifest(context, loadManifest(context).filter { it.id != info.id })) return false
        sampleFile(context, info).delete()
        return true
    }

    @Synchronized
    fun updateSampleInfo(context: Context, updated: SampleInfo): Boolean =
        saveManifest(context, loadManifest(context).map { if (it.id == updated.id) updated else it })

    /** Decode, analyze and add the original file to the private library. */
    fun importUri(context: Context, uri: Uri, category: SampleCategory): SampleInfo? {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        val displayName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "sample-${System.currentTimeMillis()}"
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(80)
        val fileName = "${UUID.randomUUID()}_$safeName"
        val decoded = SampleEngine.parseWav(bytes) ?: SampleDecoder.decodeToPcm(context, uri) ?: return null
        if (decoded.frames.isEmpty()) return null

        val analysis = decoded.pcm.analysisFrames()
        val metadata = SampleEngine.analyzeSource(displayName, analysis, decoded.sampleRate)
        val info = SampleInfo(
            id = fileName,
            name = displayName,
            fileName = fileName,
            sampleRate = decoded.sampleRate,
            channels = decoded.channels,
            frames = decoded.frames.size,
            originalBpm = metadata.bpm,
            originalKeyMidi = metadata.key?.pitchClass,
            category = category,
            originalKeyMode = metadata.key?.mode,
        )
        val file = sampleFile(context, info)
        if (!writeAtomically(file) { it.writeBytes(bytes) }) return null
        synchronized(this) {
            if (!saveManifest(context, loadManifest(context) + info)) {
                file.delete()
                return null
            }
        }
        return info
    }

    @Synchronized
    internal fun installNightDrive(context: Context): List<SampleInfo> {
        val library = loadManifest(context).associateBy { it.id }.toMutableMap()
        for (clip in NightDriveDemo.clips) {
            val info = clip.info
            val file = sampleFile(context, info)
            if (!file.isFile || file.length() != 44L + info.frames * 4L) {
                check(writeAtomically(file) { temp ->
                    context.assets.open("night-drive/${clip.asset}.wav").use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                })
            }
            library.putIfAbsent(info.id, info)
        }
        val samples = library.values.toList()
        check(saveManifest(context, samples))
        return samples
    }

    /** Decode a stored sample back to planar PCM. */
    fun decodeStored(context: Context, info: SampleInfo): SampleEngine.WavData? {
        val file = sampleFile(context, info)
        if (!file.exists()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val wav = SampleEngine.parseWav(bytes)
        if (wav != null) return wav
        return SampleDecoder.decodeToPcm(context, Uri.fromFile(file))
    }

    fun categoryForColumn(col: Int): SampleCategory = when (col) {
        0, 1, 2 -> SampleCategory.DRUM
        3 -> SampleCategory.BASS
        4 -> SampleCategory.MELODY
        5 -> SampleCategory.PAD
        6 -> SampleCategory.VOX
        7 -> SampleCategory.FX
        else -> SampleCategory.OTHER
    }
}

package com.playrx.live.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/** Original bytes live under stable private filenames. The manifest owns all display paths. */
object SampleStore {
    private const val DIR = "samples"
    private const val MANIFEST = "manifest.json"

    private fun dir(context: Context): File {
        val d = File(context.filesDir, DIR)
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun read(context: Context): SampleLibrary {
        val file = File(dir(context), MANIFEST)
        return if (file.exists()) SampleEngine.libraryFromJson(file.readText()) else SampleLibrary()
    }

    internal fun loadLibrary(context: Context): SampleLibrary =
        runCatching { read(context) }.getOrDefault(SampleLibrary())

    private fun save(context: Context, library: SampleLibrary): Boolean =
        writeAtomically(File(dir(context), MANIFEST)) {
            it.writeText(SampleEngine.manifestToJson(library.samples, library.folders))
        }

    fun sampleFile(context: Context, info: SampleInfo): File = File(dir(context), info.fileName)

    @Synchronized
    internal fun edit(context: Context, change: LibraryEdit): SampleLibrary {
        val before = read(context)
        val created = mutableListOf<File>()
        val after = try {
            val library = before.edit(change) { source, target ->
                val file = sampleFile(context, target)
                check(writeAtomically(file) { sampleFile(context, source).copyTo(it, overwrite = true) })
                created.add(file)
            }
            check(save(context, library))
            library
        } catch (e: Exception) {
            created.forEach { it.delete() }
            throw e
        }
        if (change is LibraryEdit.Delete) {
            val kept = after.samples.mapTo(hashSetOf()) { it.fileName }
            before.samples.filterNot { it.fileName in kept }.forEach { sampleFile(context, it).delete() }
        }
        return after
    }

    @Synchronized
    fun updateSampleInfo(context: Context, updated: SampleInfo): Boolean = runCatching {
        val library = read(context)
        if (library.samples.none { it.id == updated.id }) return false
        save(context, library.copy(samples = library.samples.map {
            if (it.id == updated.id) updated.copy(name = it.name, folderId = it.folderId) else it
        }))
    }.getOrDefault(false)

    /** Analyze one file at a time. Keep only metadata until the batch is published. */
    internal fun importUris(
        context: Context, uris: List<Uri>, category: SampleCategory, folderId: String,
        progress: (Int) -> Unit,
    ): Pair<SampleLibrary, List<SampleInfo>> {
        val staged = mutableListOf<SampleInfo>()
        var committed = false
        try {
            uris.forEachIndexed { index, uri ->
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                progress(index + 1)
                runCatching { prepare(context, uri, category, folderId) }.getOrNull()?.let(staged::add)
            }
            synchronized(this) {
                val library = read(context)
                val imported = library.forImport(staged, folderId)
                val result = library.copy(samples = library.samples + imported)
                if (imported.isNotEmpty()) check(save(context, result))
                committed = true
                return result to imported
            }
        } finally {
            if (!committed) staged.forEach { sampleFile(context, it).delete() }
        }
    }

    private fun prepare(context: Context, uri: Uri, category: SampleCategory, folderId: String): SampleInfo? {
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
            folderId = folderId,
            originalKeyMode = metadata.key?.mode,
        )
        val file = sampleFile(context, info)
        if (!writeAtomically(file) { it.writeBytes(bytes) }) return null
        return info
    }

    @Synchronized
    internal fun installNightDrive(context: Context): List<SampleInfo> {
        val current = read(context)
        val library = current.samples.associateBy { it.id }.toMutableMap()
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
        check(save(context, current.copy(samples = samples)))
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

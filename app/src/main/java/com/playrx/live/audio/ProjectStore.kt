package com.playrx.live.audio

import java.io.File
import java.io.FileOutputStream

/**
 * Projects + Live Set (2026-11-08) — save/load for a whole project,
 * as two layers:
 *
 * - [ProjectFile] is pure Kotlin: one project's JSON. It bundles
 *   the project settings (BPM, key, master, defaults), the
 *   sequences ([SequenceStore.toJson]), the song
 *   ([SongTimeline.toJson]) and the per-pad sample assignments
 *   (pad -> sample id + [PadSample]). Sample *files* are not
 *   duplicated here — they live in SampleStore's manifest and are
 *   looked up by id on load; a pad whose sample was deleted loads
 *   back to the built-in synth, never as an error.
 * - [ProjectStore] is the Android file layer: one JSON file per
 *   project under filesDir/projects/. The Live Set is simply this
 *   list in modified order (newest first), which is the
 *   home-screen set of projects in Remixlive terms.
 *
 * Recording modes live with the engine (see AudioEngine):
 * Song (loop taps become timeline clips), Drums & Sounds (pad
 * taps quantize into the sequence), Master Audio (the live mix is
 * captured and written with [WavWriter]).
 */
enum class RecordMode { OFF, SONG, DRUMS, MASTER }

data class ProjectData(
    val name: String,
    val bpm: Float,
    val projectKeyMidi: Int,
    val masterVolume: Float,
    val defaultQuantizeBeats: Float,
    val defaultSnapToTempo: Boolean,
    val sequencesJson: String,
    val songJson: String,
    /** One object per assigned pad: {"pad":0,"sampleId":"..","assignment":{...}}. */
    val assignmentsJson: String,
    val liveScenes: List<LiveScene> = emptyList(),
    val followLiveChords: Boolean = false,
    val mixer: ProjectMix? = null,
    val activeSequenceId: String? = null,
    val padNames: PadNames = PadNames(),
)

object ProjectFile {
    fun padAssignmentToJson(pad: Int, sampleId: String, a: PadSample): String {
        val follow = a.followChordRoot?.let { "\"followChordRoot\":$it," }.orEmpty()
        return "{${follow}\"pad\":$pad,\"sampleId\":\"$sampleId\"," +
            "\"playMode\":\"${a.playMode.name}\"," +
            "\"gain\":${a.gain},\"pan\":${a.pan}," +
            "\"transpose\":${a.transposeSemitones},\"octave\":${a.octaveShift}," +
            "\"snap\":${a.snapToTempo},\"fitBars\":${a.fitLoopToBars},\"cut\":${a.cutToGrid}," +
            "\"grid\":${a.gridDivisionBeats},\"reverse\":${a.reverse}," +
            "\"start\":${a.startFrame},\"end\":${a.endFrame}," +
            "\"fadeIn\":${a.fadeInFrames},\"fadeOut\":${a.fadeOutFrames}," +
            "\"filter\":${a.filterCutoffHz},\"quantize\":${a.quantizeBeats}," +
            "\"followKey\":${a.followProjectKey},\"repeat\":${a.repeatCount}}"
    }

    fun padAssignmentFromJson(obj: String): Triple<Int, String, PadSample>? {
        val pad = Regex("\"pad\":(\\d+)").find(obj)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val sampleId = Regex("\"sampleId\":\"([^\"]+)\"").find(obj)?.groupValues?.get(1) ?: return null
        fun floatField(name: String, default: Float): Float =
            Regex("\"$name\":([0-9.\\-]+)").find(obj)?.groupValues?.get(1)?.toFloatOrNull() ?: default
        fun intField(name: String, default: Int): Int =
            Regex("\"$name\":(-?\\d+)").find(obj)?.groupValues?.get(1)?.toIntOrNull() ?: default
        fun boolField(name: String, default: Boolean): Boolean =
            Regex("\"$name\":(true|false)").find(obj)?.groupValues?.get(1)?.toBoolean() ?: default
        val mode = Regex("\"playMode\":\"([A-Z_]+)\"").find(obj)?.groupValues?.get(1)
            ?.let { runCatching { PlayMode.valueOf(it) }.getOrNull() } ?: PlayMode.ONE_SHOT
        val assignment = PadSample(
            pad = pad, sampleId = sampleId, playMode = mode,
            gain = floatField("gain", 1f), pan = floatField("pan", 0f),
            transposeSemitones = intField("transpose", 0),
            octaveShift = intField("octave", 0),
            snapToTempo = boolField("snap", true),
            fitLoopToBars = boolField("fitBars", true),
            followChordRoot = if ("\"followChordRoot\":" in obj) boolField("followChordRoot", false) else null,
            cutToGrid = boolField("cut", false),
            gridDivisionBeats = floatField("grid", 0.25f),
            reverse = boolField("reverse", false),
            startFrame = intField("start", -1),
            endFrame = intField("end", -1),
            fadeInFrames = intField("fadeIn", 0),
            fadeOutFrames = intField("fadeOut", 0),
            filterCutoffHz = floatField("filter", 20000f),
            quantizeBeats = floatField("quantize", 0f),
            repeatCount = intField("repeat", 1),
            followProjectKey = boolField("followKey", true),
        )
        return Triple(pad, sampleId, assignment)
    }

    fun toJson(data: ProjectData): String {
        val sb = StringBuilder()
        sb.append("{\"name\":\"").append(data.name.replace("\"", "\\\"")).append("\",")
        sb.append("\"bpm\":").append(data.bpm).append(",")
        sb.append("\"key\":").append(data.projectKeyMidi).append(",")
        sb.append("\"master\":").append(data.masterVolume).append(",")
        sb.append("\"defaultQuantize\":").append(data.defaultQuantizeBeats).append(",")
        sb.append("\"defaultSnap\":").append(data.defaultSnapToTempo).append(",")
        sb.append("\"sequences\":").append(data.sequencesJson).append(",")
        sb.append("\"song\":").append(data.songJson).append(",")
        sb.append("\"assignments\":").append(data.assignmentsJson).append(",")
        sb.append("\"scenes\":").append(LiveSceneFile.write(data.liveScenes)).append(",")
        sb.append("\"followLiveChords\":").append(data.followLiveChords)
        if (data.padNames.colorCodes) sb.append(",\"colorCodes\":true")
        val labels = data.padNames.encode()
        if (labels.isNotEmpty()) sb.append(",\"padLabels\":\"$labels\"")
        data.mixer?.let { sb.append(",\"mixer\":").append(it.toJson()) }
        data.activeSequenceId?.let { sb.append(",\"activeSequence\":\"").append(it).append("\"") }
        sb.append("}")
        return sb.toString()
    }

    private fun stringField(json: String, field: String): String? {
        val key = "\"$field\":\""
        val start = json.indexOf(key)
        if (start < 0) return null
        val from = start + key.length
        var i = from
        while (i < json.length) {
            if (json[i] == '\\' && i + 1 < json.length) i += 2
            else if (json[i] == '"') return json.substring(from, i).replace("\\\"", "\"")
            else i++
        }
        return null
    }

    internal fun balancedSection(json: String, field: String): String? {
        val key = "\"$field\":"
        val start = json.indexOf(key)
        if (start < 0) return null
        var i = start + key.length
        val open = json.getOrNull(i) ?: return null
        if (open != '[' && open != '{') return null
        val close = if (open == '[') ']' else '}'
        var depth = 0
        while (i < json.length) {
            when (json[i]) {
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return json.substring(start + key.length, i + 1)
                }
            }
            i++
        }
        return null
    }

    fun fromJson(json: String): ProjectData? {
        if (json.lastOrNull { !it.isWhitespace() } != '}') return null
        val name = stringField(json, "name") ?: return null
        fun floatField(field: String, default: Float): Float =
            Regex("\"$field\":([0-9.\\-]+)").find(json)?.groupValues?.get(1)?.toFloatOrNull() ?: default
        fun intField(field: String, default: Int): Int =
            Regex("\"$field\":(-?\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull() ?: default
        return ProjectData(
            name = name,
            bpm = floatField("bpm", 120f),
            projectKeyMidi = intField("key", 0),
            masterVolume = floatField("master", 0.8f),
            defaultQuantizeBeats = floatField("defaultQuantize", 4f),
            defaultSnapToTempo = json.contains("\"defaultSnap\":true"),
            sequencesJson = balancedSection(json, "sequences") ?: "[]",
            songJson = balancedSection(json, "song") ?: "{\"lengthBars\":16,\"clips\":[]}",
            assignmentsJson = balancedSection(json, "assignments") ?: "[]",
            liveScenes = LiveSceneFile.read(balancedSection(json, "scenes") ?: "[]"),
            followLiveChords = json.contains("\"followLiveChords\":true"),
            mixer = balancedSection(json, "mixer")?.let(ProjectMix::fromJson),
            padNames = PadNames.decode(json.contains("\"colorCodes\":true"), stringField(json, "padLabels")),
            activeSequenceId = stringField(json, "activeSequence"),
        )
    }

    /** Split the assignments array into its top-level objects. */
    fun splitAssignmentObjects(assignmentsJson: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        var start = -1
        for (i in assignmentsJson.indices) {
            when (assignmentsJson[i]) {
                '{' -> {
                    if (depth == 0) start = i
                    depth++
                }
                '}' -> {
                    depth--
                    if (depth == 0 && start >= 0) {
                        out.add(assignmentsJson.substring(start, i + 1))
                        start = -1
                    }
                }
            }
        }
        return out
    }
}

data class ProjectMeta(val name: String, val lastModified: Long, val bpm: Float? = null, val key: Int? = null)

object ProjectStore {
    private const val DIR = "projects"
    private const val MAX_NAME_LENGTH = 48

    fun sanitizeName(name: String): String {
        val clean = name.trim().replace(Regex("[^A-Za-z0-9 _\\-()]+"), "").trim()
        return clean.ifBlank { "Untitled" }.take(MAX_NAME_LENGTH).trimEnd()
    }

    private fun dir(context: android.content.Context): File {
        val d = File(context.filesDir, DIR)
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun list(context: android.content.Context): List<ProjectMeta> {
        val d = dir(context)
        return (d.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".json") }
            .map { file ->
                var bpm: Float? = null
                var key: Int? = null
                runCatching {
                    android.util.JsonReader(file.bufferedReader()).use { reader ->
                        reader.beginObject()
                        while (reader.hasNext() && (bpm == null || key == null)) {
                            when (reader.nextName()) {
                                "bpm" -> bpm = reader.nextDouble().toFloat().takeIf { it.isFinite() && it > 0 }
                                "key" -> key = reader.nextInt().takeIf { it in 0..11 }
                                "sequences", "song", "assignments" -> break
                                else -> reader.skipValue()
                            }
                        }
                    }
                }
                ProjectMeta(file.nameWithoutExtension, file.lastModified(), bpm, key)
            }
            .sortedByDescending { it.lastModified }
    }

    fun save(context: android.content.Context, requestedName: String, data: (String) -> ProjectData): String? =
        save(dir(context), requestedName, data)

    @Synchronized
    internal fun save(directory: File, requestedName: String, data: (String) -> ProjectData): String? {
        val name = if (requestedName.isBlank()) {
            generateSequence(1) { it + 1 }.map { "Project $it" }
        } else {
            val base = sanitizeName(requestedName)
            sequenceOf(base) + generateSequence(2) { it + 1 }.map {
                val suffix = " ($it)"
                base.take(MAX_NAME_LENGTH - suffix.length).trimEnd() + suffix
            }
        }.first { !File(directory, "$it.json").exists() }
        return name.takeIf { writeProject(File(directory, "$name.json"), name, data) }
    }

    @Synchronized
    internal fun saveCurrent(directory: File, name: String, data: (String) -> ProjectData): Boolean {
        val file = projectFile(directory, name)
        return file.isFile && writeProject(file, name, data)
    }

    fun saveCurrent(context: android.content.Context, name: String, data: (String) -> ProjectData): Boolean =
        saveCurrent(dir(context), name, data)

    private fun writeProject(file: File, name: String, data: (String) -> ProjectData): Boolean = writeAtomically(file) { temp ->
        val json = ProjectFile.toJson(data(name))
        FileOutputStream(temp).use { out ->
            out.write(json.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
    }

    fun load(context: android.content.Context, name: String): String? {
        return try {
            projectFile(dir(context), name).takeIf { it.isFile }?.readText()
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun delete(context: android.content.Context, name: String): Boolean {
        return try {
            projectFile(dir(context), name).delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun projectFile(directory: File, name: String): File {
        // Older saves could end in a space when a name was truncated.
        val exact = File(directory, "$name.json")
        if (exact.parentFile == directory && exact.isFile) return exact
        return File(directory, "${sanitizeName(name)}.json")
    }

    fun recordingsDir(context: android.content.Context): File {
        val d = File(context.filesDir, "recordings")
        if (!d.exists()) d.mkdirs()
        return d
    }
}

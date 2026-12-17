package com.playrx.live.audio

import java.util.Base64

data class LiveScene(
    val id: String,
    val name: String,
    val sequenceId: String,
    val loopPads: List<Int> = emptyList(),
)

internal object LiveSceneFile {
    fun write(scenes: List<LiveScene>): String = scenes.joinToString(prefix = "[", postfix = "]") { scene ->
        val name = Base64.getUrlEncoder().withoutPadding().encodeToString(scene.name.toByteArray(Charsets.UTF_8))
        val pads = scene.loopPads.joinToString(",")
        """{"id":"${scene.id}","label":"$name","pattern":"${scene.sequenceId}","pads":[$pads]}"""
    }

    fun read(json: String): List<LiveScene> = ProjectFile.splitAssignmentObjects(json).mapNotNull { entry ->
        val match = pattern.matchEntire(entry) ?: return@mapNotNull null
        val (id, label, sequence, pads) = match.destructured
        val name = runCatching {
            Base64.getUrlDecoder().decode(label).toString(Charsets.UTF_8)
        }.getOrNull() ?: return@mapNotNull null
        LiveScene(id, name, sequence, pads.split(',').mapNotNull(String::toIntOrNull)
            .filter { it in 0 until SampleBank.PAD_COUNT }.distinct())
    }

    private val pattern = Regex("""\{"id":"([\w-]+)","label":"([\w-]+)","pattern":"([\w-]+)","pads":\[([\d,]*)\]\}""")
}

/** Original patterns voiced by the built-in drum and harmony instruments. */
internal object ArrangerStarter {
    const val name = "Arranger Starter"

    fun project(): ProjectData {
        val verse = Sequence("seq-1", "Verse")
            .hits(0, listOf(0, 8))
            .hits(1, listOf(4, 12))
            .hits(2, listOf(2, 6, 10, 14), velocity = 0.45f)
            .hits(3, listOf(0, 8), duration = 0.65f)
            .hits(4, listOf(0, 8), velocity = 0.55f, duration = 1f)

        val chorus = Sequence("seq-2", "Chorus")
            .hits(8, listOf(0, 4, 8, 12))
            .hits(9, listOf(4, 12), velocity = 0.85f)
            .hits(10, listOf(2, 6, 10, 14), velocity = 0.65f)
            .hits(11, listOf(0, 6, 8, 14), duration = 0.4f)
            .hits(12, listOf(0, 4, 8, 12), velocity = 0.7f, duration = 0.85f)

        return ProjectData(
            padNames = PadNames(colorCodes = false),
            name = name,
            bpm = 108f,
            projectKeyMidi = 0,
            masterVolume = 0.68f,
            defaultQuantizeBeats = 4f,
            defaultSnapToTempo = true,
            sequencesJson = listOf(verse, chorus).joinToString(prefix = "[", postfix = "]") { it.toJson() },
            songJson = SongTimeline().toJson(),
            assignmentsJson = "[]",
            liveScenes = listOf(LiveScene("verse", "Verse", verse.id), LiveScene("chorus", "Chorus", chorus.id)),
            followLiveChords = true,
            mixer = ProjectMix(),
        )
    }

    private fun Sequence.hits(
        pad: Int, steps: List<Int>, velocity: Float = 0.8f, duration: Float = 0.25f,
    ): Sequence = steps.fold(this) { pattern, step ->
        pattern.withCell(pad, step, StepCell(on = true, velocity = velocity, durationBeats = duration))
    }
}

package com.playrx.live.audio

/** Offline performance set. Pad ids keep the kit, melody and bed on separate mixer strips. */
internal object NightDriveDemo {
    const val name = "Night Drive"
    data class Clip(val pad: Int, val asset: String, val title: String, val bars: Int) {
        val melodic = SampleBank.columnOf(pad) in 4..5
        val info = SampleInfo(
            "night-drive-original-v1-$asset", title, "night-drive-original-v1-$asset.wav",
            44100, 2, 105840 * bars, 100f, if (melodic) 7 else null,
            SampleStore.categoryForColumn(SampleBank.columnOf(pad)), if (melodic) KeyMode.MINOR else null,
        )
    }
    val clips = listOf(
        Clip(0, "intro", "Night Drive · intro kit", 2),
        Clip(8, "groove", "Night Drive · groove", 2),
        Clip(16, "fill", "Night Drive · fill", 1),
        Clip(4, "melody", "Night Drive · melody", 4),
        Clip(5, "pad", "Night Drive · pad", 4),
    )

    fun project(): ProjectData {
        val pattern = Sequence("night-drive", name)
        val scenes = listOf(
            LiveScene("intro", "Intro", pattern.id, listOf(0, 5)),
            LiveScene("groove", "Groove", pattern.id, listOf(8, 4, 5)),
            LiveScene("break", "Break", pattern.id, listOf(16, 5)),
        )
        val song = SongTimeline(8)
        fun section(scene: LiveScene, bar: Int, length: Int) {
            for (pad in scene.loopPads) {
                val clip = clips.first { it.pad == pad }
                song.addClip(SampleBank.columnOf(pad), bar, length, pad, clip.title)
            }
        }
        section(scenes[0], 1, 2)
        section(scenes[1], 3, 4)
        section(scenes[2], 7, 2)
        return ProjectData(
            padNames = PadNames(colorCodes = false),
            name = name, bpm = 100f, projectKeyMidi = 7, masterVolume = 0.78f,
            defaultQuantizeBeats = 4f, defaultSnapToTempo = true,
            sequencesJson = "[${pattern.toJson()}]", songJson = song.toJson(),
            assignmentsJson = clips.joinToString(prefix = "[", postfix = "]") { clip ->
                val assignment = PadSample(clip.pad, clip.info.id, PlayMode.LOOP, quantizeBeats = 4f,
                    fitLoopToBars = false, followProjectKey = false, followChordRoot = clip.melodic)
                ProjectFile.padAssignmentToJson(clip.pad, clip.info.id, assignment)
            },
            liveScenes = scenes, followLiveChords = true, mixer = ProjectMix(), activeSequenceId = pattern.id,
        )
    }
}

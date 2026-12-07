package com.playrx.live.audio

data class MixStrip(val gain: Float = 1f, val muted: Boolean = false, val solo: Boolean = false)

data class ProjectMix(
    val pads: List<MixStrip> = List(SampleBank.PAD_COUNT) { MixStrip() },
    val columns: List<MixStrip> = List(SampleBank.COLUMNS) { MixStrip() },
    val fx: FxState = FxState(),
) {
    internal fun toJson(): String {
        fun strips(values: List<MixStrip>) = values.joinToString(prefix = "[", postfix = "]") {
            "[${it.gain},${if (it.muted) 1 else 0},${if (it.solo) 1 else 0}]"
        }
        return """{"pads":${strips(pads)},"columns":${strips(columns)},"delay":${fx.delayEnabled},"division":${fx.delayDivisionBeats},"delayMix":${fx.delayMix},"feedback":${fx.delayFeedback},"repeat":"${fx.beatRepeat.name}","repeatMix":${fx.beatRepeatMix},"masterFilter":${fx.masterFilterCutoffHz},"sends":${fx.columnSends},"filters":${fx.columnFilterCutoffHz}}"""
    }

    companion object {
        internal fun fromJson(json: String): ProjectMix {
            val defaults = FxState()
            fun array(key: String) = ProjectFile.balancedSection(json, key).orEmpty()
            fun strips(key: String, count: Int): List<MixStrip> {
                val stored = Regex("""\[([0-9.]+),([01]),([01])]""").findAll(array(key)).map {
                    MixStrip(it.groupValues[1].toFloat().coerceIn(0f, 1f), it.groupValues[2] == "1", it.groupValues[3] == "1")
                }.toList()
                return List(count) { stored.getOrElse(it) { MixStrip() } }
            }
            fun number(key: String, default: Float, range: ClosedFloatingPointRange<Float>): Float =
                Regex("\"$key\":([0-9.]+)").find(json)?.groupValues?.get(1)?.toFloatOrNull()?.coerceIn(range) ?: default

            fun values(key: String, defaults: List<Float>, max: Float): List<Float> {
                val stored = array(key).removePrefix("[").removeSuffix("]").split(',')
                return defaults.mapIndexed { index, default ->
                    stored.getOrNull(index)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, max) ?: default
                }
            }

            val repeat = Regex(""""repeat":"([A-Z0-9_]+)"""").find(json)?.groupValues?.getOrNull(1)
            return ProjectMix(
                pads = strips("pads", SampleBank.PAD_COUNT),
                columns = strips("columns", SampleBank.COLUMNS),
                fx = FxState(
                    delayEnabled = json.contains("\"delay\":true"),
                    delayDivisionBeats = number("division", defaults.delayDivisionBeats, 0.25f..2f),
                    delayMix = number("delayMix", defaults.delayMix, 0f..1f),
                    delayFeedback = number("feedback", defaults.delayFeedback, 0f..0.95f),
                    beatRepeat = BeatRepeat.entries.firstOrNull { it.name == repeat } ?: BeatRepeat.OFF,
                    beatRepeatMix = number("repeatMix", defaults.beatRepeatMix, 0f..1f),
                    masterFilterCutoffHz = number("masterFilter", defaults.masterFilterCutoffHz, 0f..18000f),
                    columnSends = values("sends", defaults.columnSends, 1f),
                    columnFilterCutoffHz = values("filters", defaults.columnFilterCutoffHz, 18000f),
                ),
            )
        }
    }
}

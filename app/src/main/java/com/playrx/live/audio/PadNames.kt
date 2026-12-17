package com.playrx.live.audio

import java.util.Base64

/** Project-local labels. Changing a pad's sound never moves or renames its slot. */
data class PadNames(
    val colorCodes: Boolean = true,
    private val custom: Map<Int, String> = emptyMap(),
) {
    fun default(pad: Int): String = if (colorCodes) codes[pad] else SampleBank.PAD_NAMES[pad]
    operator fun get(pad: Int): String = custom[pad] ?: default(pad)

    fun rename(pad: Int, input: String): PadNames {
        require(pad in codes.indices)
        val name = input.trim().take(MAX_LENGTH)
        return copy(custom = if (name.isBlank() || name == default(pad)) custom - pad else custom + (pad to name))
    }

    // Use the same URL-safe encoding as scene names. Punctuation in labels
    // must not be interpreted as delimiters by the project section parser.
    internal fun encode(): String = custom.entries.joinToString(",") { (pad, name) ->
        "$pad:" + Base64.getUrlEncoder().withoutPadding().encodeToString(name.toByteArray())
    }

    companion object {
        const val MAX_LENGTH = 24
        private val codes = List(SampleBank.PAD_COUNT) {
            "ROYGCPVB"[SampleBank.columnOf(it)].toString() + (it / SampleBank.COLUMNS + 1)
        }

        internal fun decode(colorCodes: Boolean, labels: String?): PadNames {
            var names = PadNames(colorCodes)
            for (part in labels.orEmpty().split(',')) {
                val pad = part.substringBefore(':').toIntOrNull() ?: continue
                if (pad !in codes.indices) continue
                val name = runCatching {
                    Base64.getUrlDecoder().decode(part.substringAfter(':', "")).toString(Charsets.UTF_8)
                }.getOrNull() ?: continue
                names = names.rename(pad, name)
            }
            return names
        }
    }
}

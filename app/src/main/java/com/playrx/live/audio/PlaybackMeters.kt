package com.playrx.live.audio

/** Reused by the display. Positions are in beats, lengths include any trim and stretch. */
class PlaybackMeters {
    val position = FloatArray(SampleBank.PAD_COUNT)
    val duration = FloatArray(SampleBank.PAD_COUNT)
    var previewPad: Int? = null
    var longestLoop = -1
    var transport = 0.0
    var sequence = 0.0

    internal fun set(pad: Int, beat: Float, length: Float, loop: Boolean) {
        position[pad] = beat
        duration[pad] = length
        if (loop && (longestLoop < 0 || length > duration[longestLoop])) longestLoop = pad
    }
}

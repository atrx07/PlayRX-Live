package com.playrx.live.audio

/** Planar PCM in mixer order. A missing right channel is a centered mono source. */
data class Pcm(val left: FloatArray, val right: FloatArray? = null) {
    init {
        require(right == null || right.size == left.size)
    }

    val size: Int get() = left.size
    fun isNotEmpty(): Boolean = left.isNotEmpty()

    internal inline fun mapChannel(transform: (FloatArray) -> FloatArray): Pcm =
        Pcm(transform(left), right?.let(transform))

    /** Analyze a real channel so opposite-polarity stereo still has a tempo and key. */
    fun analysisFrames(): FloatArray {
        val other = right ?: return left
        val leftEnergy = left.fold(0.0) { sum, value -> sum + value * value }
        val rightEnergy = other.fold(0.0) { sum, value -> sum + value * value }
        return if (leftEnergy >= rightEnergy) left else other
    }
}

/** Stereo sources retain both channels. Multichannel sources retain the front pair. */
internal inline fun decodePcm(frameCount: Int, channels: Int, sampleAt: (Int, Int) -> Float): Pcm {
    val left = FloatArray(frameCount) { sampleAt(it, 0) }
    val right = if (channels >= 2) FloatArray(frameCount) { sampleAt(it, 1) } else null
    return Pcm(left, right)
}

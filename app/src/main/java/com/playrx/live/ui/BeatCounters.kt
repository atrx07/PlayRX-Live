package com.playrx.live.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.playrx.live.audio.PlaybackMeters
import com.playrx.live.audio.SampleBank
import kotlinx.coroutines.delay

internal class BeatCounter {
    var progress by mutableFloatStateOf(0f)
        private set
    var beat by mutableIntStateOf(0)
        private set

    fun update(position: Float, length: Float) {
        progress = if (length > 0f) (position / length).coerceIn(0f, 1f) else 0f
        beat = if (length > 0f) position.toInt() + 1 else 0
    }
}

internal class ConsoleCounters {
    val pads = List(SampleBank.PAD_COUNT) { BeatCounter() }
    var previewPad by mutableIntStateOf(-1)
    val loop = BeatCounter()
    val sequence = BeatCounter()
    val drums = BeatCounter()
    val song = BeatCounter()

    fun refresh(meters: PlaybackMeters, patternBars: Int, songBars: Int) {
        previewPad = meters.previewPad ?: -1
        for (pad in pads.indices) pads[pad].update(meters.position[pad], meters.duration[pad])
        val bar = meters.transport.mod(4.0).toFloat()
        val longest = meters.longestLoop
        if (longest < 0) loop.update(bar, 4f)
        else loop.update(meters.position[longest], meters.duration[longest])
        drums.update(bar, 4f)
        val pattern = patternBars.coerceAtLeast(1) * 4.0
        sequence.update(meters.sequence.mod(pattern).toFloat(), pattern.toFloat())
        val bars = songBars.coerceAtLeast(1)
        song.update((meters.transport / 4.0).mod(bars.toDouble()).toFloat(), bars.toFloat())
    }
}

internal val LocalCounters = staticCompositionLocalOf<ConsoleCounters> { error("Missing playback counters") }

@Composable
internal fun WithBeatCounters(state: PlayRxState, content: @Composable () -> Unit) {
    val meters = remember { PlaybackMeters() }
    val counters = remember { ConsoleCounters() }
    val read = state.readMeters
    if (read == null) {
        // Static previews have transport information but no audio thread.
        meters.transport = (state.transportBar - 1 + state.barProgress.toDouble()) * 4
        meters.sequence = meters.transport
        meters.duration.fill(0f)
        meters.longestLoop = -1
        for (pad in state.activeLoops) meters.set(pad, state.barProgress * 4, 4f, true)
        counters.refresh(meters, state.sequenceBars, state.songLengthBars)
    } else {
        LaunchedEffect(read, state.isPlaying, state.meterRevision, state.sequenceBars, state.songLengthBars, state.activeLoops) {
            do {
                val active = read(meters)
                counters.refresh(meters, state.sequenceBars, state.songLengthBars)
                if (!active) break
                // Sample actual playback at ~30 Hz. Slow frames cannot accumulate drift.
                delay(33)
            } while (true)
        }
    }
    CompositionLocalProvider(LocalCounters provides counters, content = content)
}

@Composable
internal fun CounterRing(counter: BeatCounter, tint: Color, modifier: Modifier, small: Boolean = false) {
    val beat = counter.beat
    Box(modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = (if (small) 1.5.dp else 2.dp).toPx()
            val diameter = (size.minDimension - width).coerceAtLeast(0f)
            val bounds = Size(diameter, diameter)
            val origin = Offset(width / 2f, width / 2f)
            val stroke = Stroke(width = width, cap = StrokeCap.Round)
            if (beat == 0) {
                repeat(4) { drawArc(tint, it * 90f + 9f, 72f, false, origin, bounds, style = stroke) }
            } else {
                drawCircle(tint.copy(alpha = 0.3f), diameter / 2f, style = stroke)
                drawArc(tint, -90f, (counter.progress * 360f).coerceAtLeast(2f), false, origin, bounds, style = stroke)
            }
        }
        if (beat > 0 && beat < 100) {
            val font = if (small) 9.sp else 11.sp
            Text(beat.toString(), color = TextMain, fontSize = font, lineHeight = font, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

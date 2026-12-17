package com.playrx.live.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

@Composable
internal fun ToolIcon(panel: String, tint: Color) {
    if (panel == "EDIT") {
        Icon(Icons.Default.Edit, null, Modifier.size(22.dp), tint = tint)
        return
    }
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            fun line(x: Float, y: Float, endX: Float, endY: Float) {
                drawLine(tint, Offset(x, y), Offset(endX, endY), 1.9f, StrokeCap.Round)
            }
            when (panel) {
                "MIXER" -> {
                    fun fader(x: Float, y: Float) {
                        line(x, 3f, x, y - 3f)
                        line(x, y + 3f, x, 21f)
                        line(x - 2f, y, x + 2f, y)
                    }
                    fader(5f, 14f)
                    fader(12f, 7f)
                    fader(19f, 16f)
                }
                "FX" -> {
                    line(2f, 13f, 5f, 13f)
                    line(5f, 13f, 8f, 5f)
                    line(8f, 5f, 12f, 20f)
                    line(12f, 20f, 15f, 10f)
                    line(15f, 10f, 17f, 14f)
                    line(17f, 14f, 22f, 14f)
                    line(19f, 3f, 19f, 8f)
                    line(16.5f, 5.5f, 21.5f, 5.5f)
                }
                "SAMPLES" -> {
                    drawPath(Path().apply {
                        moveTo(2f, 5f)
                        lineTo(9f, 5f)
                        lineTo(11f, 7.5f)
                        lineTo(22f, 7.5f)
                        lineTo(22f, 19f)
                        lineTo(2f, 19f)
                        close()
                    }, tint, style = Stroke(1.9f, join = StrokeJoin.Round))
                    line(2f, 10f, 22f, 10f)
                }
            }
        }
    }
}

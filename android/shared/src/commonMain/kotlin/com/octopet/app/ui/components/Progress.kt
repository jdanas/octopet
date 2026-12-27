package com.octopet.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.octopet.app.ui.theme.*

@Composable
fun Spinner(modifier: Modifier = Modifier, color: Color = Ink) =
    CircularProgressIndicator(modifier, color = color, strokeWidth = 2.dp)

@Composable
fun OctoProgressBar(value: Float, color: Color = Moss) = OctoProgressBar(value, SolidColor(color), height = 8.dp)

@Composable
fun OctoProgressBar(value: Float, fill: Brush, height: Dp) {
    val shape = RoundedCornerShape(height / 2)
    Box(Modifier.fillMaxWidth().height(height).clip(shape).background(PaperLine)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).clip(shape).background(fill))
    }
}

@Composable
fun RingProgress(value: Float, color: Color, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 10.dp.toPx()
            val radius = (size.width - width) / 2f
            drawCircle(color.copy(alpha = 0.3f), radius, style = Stroke(width))
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = value.coerceIn(0f, 1f) * 360f,
                useCenter = false,
                topLeft = center - Offset(radius, radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

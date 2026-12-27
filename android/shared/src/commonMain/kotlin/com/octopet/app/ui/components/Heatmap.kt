package com.octopet.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.ui.theme.*
import kotlin.math.roundToInt

private const val DAYS_IN_WEEK = 7
private val HEAT_COLORS = listOf(Heat0, Heat1, Heat2, Heat3, Heat4)

private fun heatColor(count: Int): Color = when {
    count == 0  -> Heat0
    count <= 3  -> Heat1
    count <= 8  -> Heat2
    count <= 16 -> Heat3
    else        -> Heat4
}

/** One column per week, oldest first, with cells sized so that every week fits the width. */
@Composable
fun Heatmap(grid: List<List<Int>>, gap: Dp) {
    if (grid.isEmpty()) return
    fun cellSize(width: Float, space: Float) = (width - space * (grid.size - 1)) / grid.size
    Layout(
        modifier = Modifier.fillMaxWidth().drawBehind {
            val space = gap.toPx()
            val cell = cellSize(size.width, space)
            val corner = CornerRadius(minOf(2.dp.toPx(), cell / 3))
            grid.forEachIndexed { w, week ->
                // Weeks start on Sunday, so when the first one is incomplete its early days are missing.
                val firstRow = if (w == 0) DAYS_IN_WEEK - week.size else 0
                week.forEachIndexed { d, count ->
                    drawRoundRect(
                        color = heatColor(count),
                        topLeft = Offset(w * (cell + space), (firstRow + d) * (cell + space)),
                        size = Size(cell, cell),
                        cornerRadius = corner,
                    )
                }
            }
        },
    ) { _, constraints ->
        val space = gap.toPx()
        val cell = cellSize(constraints.maxWidth.toFloat(), space)
        layout(constraints.maxWidth, (cell * DAYS_IN_WEEK + space * (DAYS_IN_WEEK - 1)).roundToInt()) {}
    }
}

@Composable
fun HeatmapLegend() {
    Row(Modifier.fillMaxWidth(), Arrangement.End, Alignment.CenterVertically) {
        MonoText("less", 10.sp)
        Spacer(Modifier.width(4.dp))
        HEAT_COLORS.forEach { color ->
            Spacer(Modifier.width(2.dp))
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(color))
        }
        Spacer(Modifier.width(4.dp))
        MonoText("more", 10.sp)
    }
}

package com.octopet.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.octopet.app.ui.theme.*

private val PaperGlow = Brush.radialGradient(
    colors = listOf(Color(0x10C8A050), Color.Transparent),
    center = Offset(0.2f, 0.1f),
    radius = 800f,
)

@Composable
fun PaperBg(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Paper).background(PaperGlow), content = content)
}

@Composable
fun ScreenColumn(
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) = PaperBg {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll).systemBarsPadding().padding(bottom = 100.dp),
        content = content,
    )
}

@Composable
fun SpreadRow(
    modifier: Modifier = Modifier,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) = Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, verticalAlignment, content)

fun Modifier.screenWidth(): Modifier = padding(horizontal = 16.dp).fillMaxWidth()

fun Modifier.panel(color: Color, shape: Shape, outline: Color = PaperLine): Modifier =
    clip(shape).background(color).border(1.dp, outline, shape)

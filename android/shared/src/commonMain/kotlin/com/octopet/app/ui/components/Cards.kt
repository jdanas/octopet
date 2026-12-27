package com.octopet.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.PetStage
import com.octopet.app.ui.theme.*

enum class CardTone(val color: Color) {
    DEFAULT(Color.White), MOSS(MossSoft), CORAL(CoralSoft), LAVENDER(LavenderSoft), BUTTER(ButterSoft)
}

private val CardShape = RoundedCornerShape(20.dp)
private val CardBorder = BorderStroke(1.dp, PaperLine)

@Composable
fun OctoCard(
    modifier: Modifier = Modifier,
    tone: CardTone = CardTone.DEFAULT,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = tone.color)
    val elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    val body: @Composable ColumnScope.() -> Unit = { Column(Modifier.padding(16.dp), content = content) }
    if (onClick == null) Card(modifier, CardShape, colors, elevation, CardBorder, body)
    else Card(onClick, modifier, shape = CardShape, colors = colors, elevation = elevation, border = CardBorder, content = body)
}

@Composable
fun IconTile(icon: String, background: Color, color: Color = Color.Unspecified) {
    Box(
        Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        Text(icon, fontSize = 14.sp, color = color)
    }
}

@Composable
fun StageBadge(stage: PetStage) {
    Surface(shape = CircleShape, color = Ink) {
        Text(
            stage.title,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            color = Paper,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        )
    }
}

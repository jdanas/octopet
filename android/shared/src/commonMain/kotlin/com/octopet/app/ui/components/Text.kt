package com.octopet.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.ui.theme.*

@Composable
fun MonoText(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = InkMuted,
    weight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
) = Text(
    text,
    modifier,
    color = color,
    fontSize = size,
    fontWeight = weight,
    fontFamily = JetBrainsMono,
    letterSpacing = letterSpacing,
    maxLines = maxLines,
    overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
)

@Composable
fun StatNumber(value: String, size: TextUnit, letterSpacing: TextUnit = TextUnit.Unspecified) =
    MonoText(value, size, color = Ink, weight = FontWeight.Bold, letterSpacing = letterSpacing)

@Composable
fun ScreenHeader(subtitle: String, title: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        MonoText(subtitle, 13.sp)
        Spacer(Modifier.height(4.dp))
        Text(title, color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    MonoText(text.uppercase(), 11.sp, modifier, weight = FontWeight.SemiBold, letterSpacing = 0.6.sp)

@Composable
fun CardTitle(text: String) =
    Text(text, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

@Composable
fun CardHeader(title: String, detail: String) = SpreadRow {
    CardTitle(title)
    MonoText(detail, 12.sp)
}

@Composable
fun Note(text: String) = Text(text, color = InkMuted, fontSize = 13.sp, lineHeight = 19.sp)

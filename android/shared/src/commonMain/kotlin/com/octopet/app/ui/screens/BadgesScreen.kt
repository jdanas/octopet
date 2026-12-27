package com.octopet.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.Badge
import com.octopet.app.data.BadgesState
import com.octopet.app.ui.components.*
import com.octopet.app.ui.theme.*

@Composable
fun BadgesScreen(state: BadgesState, onRetry: () -> Unit) {
    val badges = (state as? BadgesState.Loaded)?.badges.orEmpty()
    val earned = badges.count { it.earned }

    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().padding(bottom = 100.dp)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp)) {
            ScreenHeader(
                subtitle = when (state) {
                    is BadgesState.Loaded -> "$earned of ${badges.size} earned"
                    BadgesState.Loading   -> "Checking your GitHub history…"
                    is BadgesState.Failed -> "Could not load badges"
                },
                title = "Achievements",
            )
            Spacer(Modifier.height(16.dp))
            OctoProgressBar(earned.toFloat() / badges.size.coerceAtLeast(1), EarnedFill, height = 6.dp)
        }
        when (state) {
            BadgesState.Loading   -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
            is BadgesState.Failed -> Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
                Text(state.message, color = InkMuted, fontSize = 13.sp)
                SmallButton("Retry", onRetry)
            }
            is BadgesState.Loaded -> BadgeGrid(badges)
        }
    }
}

private val EarnedFill = Brush.horizontalGradient(listOf(Moss, Lavender))

@Composable
private fun BadgeGrid(badges: List<Badge>) {
    val (earned, others) = remember(badges) { badges.partition { it.earned } }
    val (unchecked, locked) = remember(badges) { others.partition { it.unchecked } }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        section("Earned", earned)
        if (unchecked.isNotEmpty()) section("Not checked yet", unchecked, Modifier.padding(top = 14.dp))
        section("Locked", locked, Modifier.padding(top = 14.dp))
    }
}

private fun LazyGridScope.section(title: String, badges: List<Badge>, modifier: Modifier = Modifier) {
    item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("$title · ${badges.size}", modifier) }
    items(badges, key = { it.id }) { BadgeCard(it) }
}

private val BadgeShape = RoundedCornerShape(18.dp)

@Composable
private fun BadgeCard(badge: Badge) {
    val earned = badge.earned
    Box(Modifier.fillMaxWidth().panel(if (earned) Color.White else PaperDeep, BadgeShape).padding(14.dp)) {
        Column {
            BadgeTile(badge)
            Spacer(Modifier.height(10.dp))
            Text(badge.name, color = if (earned) Ink else InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(badge.desc, color = InkMuted, fontSize = 11.sp, lineHeight = 15.sp)
            if (earned && badge.date != null) {
                Spacer(Modifier.height(6.dp))
                MonoText(badge.date, 10.sp)
            }
        }
        if (!earned) Box(Modifier.matchParentSize().clip(BadgeShape).background(Color.White.copy(alpha = 0.35f)))
    }
}

@Composable
private fun BadgeTile(badge: Badge) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (badge.earned) LavenderSoft else PaperDeep),
        contentAlignment = Alignment.Center,
    ) {
        Text(badge.icon.emoji, fontSize = 22.sp, color = if (badge.earned) Lavender else InkFaint)
        if (!badge.earned && !badge.unchecked) Box(
            Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).size(18.dp).panel(PaperDeep, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("🔒", fontSize = 8.sp)
        }
    }
}

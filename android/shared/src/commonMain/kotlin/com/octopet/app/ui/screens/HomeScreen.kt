package com.octopet.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.*
import com.octopet.app.ui.components.*
import com.octopet.app.ui.theme.*

private const val WEEKS_SHOWN = 20

@Composable
fun HomeScreen(
    state: AppState,
    grid: List<List<Int>>,
    user: User,
    activity: List<ActivityItem>,
    freshness: DataFreshness,
    celebration: Celebration?,
    levelUp: Int?,
    onCelebrationShown: () -> Unit,
    onShowCard: () -> Unit,
    xpCard: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    ScreenColumn(scroll) {
        Greeting(user)
        if (freshness is DataFreshness.Cached && freshness.offline) OfflineNotice(freshness)
        PetHero(state, user.firstName, scroll, celebration, levelUp, onCelebrationShown, onShowCard)
        Spacer(Modifier.height(16.dp))
        xpCard()
        Spacer(Modifier.height(12.dp))
        QuickStats(state.stats)
        Spacer(Modifier.height(12.dp))
        RecentWeeks(grid, state.stats.totalContributions)
        Spacer(Modifier.height(12.dp))
        ActivityCard(activity, freshness)
    }
}

@Composable
private fun Greeting(user: User) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp)) {
        MonoText("@${user.username}", 13.sp)
        Text("Hey, ${user.firstName}", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    }
}

@Composable
private fun OfflineNotice(freshness: DataFreshness.Cached) {
    Text(
        offlineMessage(freshness.savedOn),
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .fillMaxWidth()
            .panel(ButterSoft, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        color = InkSoft,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
}

@Composable
private fun QuickStats(stats: Stats) {
    Row(Modifier.screenWidth(), Arrangement.spacedBy(10.dp)) {
        QuickStat("🔥", 16.sp, "Streak", stats.currentStreak, CardTone.CORAL, unit = " days")
        QuickStat("⬤", 10.sp, "This week", stats.thisWeek, CardTone.DEFAULT)
    }
}

@Composable
private fun RowScope.QuickStat(icon: String, iconSize: TextUnit, label: String, value: Int, tone: CardTone, unit: String? = null) {
    OctoCard(Modifier.weight(1f), tone) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = iconSize, color = MossDeep)
            Spacer(Modifier.width(6.dp))
            Text(label, color = InkSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            StatNumber("$value", 26.sp)
            if (unit != null) Text(unit, Modifier.padding(bottom = 3.dp), color = InkMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RecentWeeks(grid: List<List<Int>>, total: Int) {
    OctoCard(Modifier.screenWidth()) {
        CardHeader("Last $WEEKS_SHOWN weeks", "$total total")
        Spacer(Modifier.height(12.dp))
        Heatmap(remember(grid) { grid.takeLast(WEEKS_SHOWN) }, gap = 3.dp)
        Spacer(Modifier.height(10.dp))
        HeatmapLegend()
    }
}

@Composable
private fun ActivityCard(activity: List<ActivityItem>, freshness: DataFreshness) {
    OctoCard(Modifier.screenWidth()) {
        CardTitle("Recent activity")
        Spacer(Modifier.height(10.dp))
        if (activity.isEmpty()) Note(
            when {
                freshness !is DataFreshness.Cached ->
                    "Nothing here yet. Push a commit or open a pull request, and it will show up here."
                freshness.offline -> "Couldn't reach GitHub to load recent activity."
                else              -> "Checking GitHub…"
            },
        )
        activity.forEachIndexed { i, item ->
            if (i > 0) HorizontalDivider(color = PaperLine)
            ActivityRow(item)
        }
    }
}

private val ActivityKind.tile: Pair<String, Color>
    get() = when (this) {
        ActivityKind.COMMIT -> "●" to MossSoft
        ActivityKind.PR     -> "⟲" to LavenderSoft
        ActivityKind.ISSUE  -> "◎" to CoralSoft
    }

@Composable
private fun ActivityRow(item: ActivityItem) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val (icon, background) = item.kind.tile
        IconTile(icon, background)
        Column(Modifier.weight(1f)) {
            Text(item.message, color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            MonoText("${item.repo} · ${item.timeAgo} ago", 11.sp)
        }
    }
}

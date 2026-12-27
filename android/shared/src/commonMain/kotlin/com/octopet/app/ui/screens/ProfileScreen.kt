package com.octopet.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.*
import com.octopet.app.ui.components.*
import com.octopet.app.ui.creature.OctoPet
import com.octopet.app.ui.theme.*

@Composable
fun ProfileScreen(
    state: AppState,
    grid: List<List<Int>>,
    badges: BadgesState,
    user: User,
    demo: Boolean,
    onSignOut: () -> Unit,
    onShowCard: () -> Unit,
    onReplayHatching: () -> Unit,
) {
    var confirmSignOut by remember { mutableStateOf(false) }
    if (confirmSignOut) SignOutDialog(
        username = user.username,
        onConfirm = { confirmSignOut = false; onSignOut() },
        onDismiss = { confirmSignOut = false },
    )

    ScreenColumn {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), contentAlignment = Alignment.CenterEnd) {
            if (!demo) CircleButton("⏏", "Sign out") { confirmSignOut = true }
        }
        ProfileHeader(state, user, onShowCard, onReplayHatching)
        Spacer(Modifier.height(20.dp))
        StatTiles(state.stats, badges)
        Spacer(Modifier.height(16.dp))
        Breakdown(state.stats)
        Spacer(Modifier.height(16.dp))
        OctoCard(Modifier.screenWidth()) {
            CardHeader("12 months", "since ${user.joinedAt}")
            Spacer(Modifier.height(12.dp))
            Heatmap(grid, gap = 1.5.dp)
        }
        Spacer(Modifier.height(8.dp))
        PrivacyLink(Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun SignOutDialog(username: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        title = { Text("Sign out?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your pet stays on this phone and comes back when you sign in again as @$username.")
                Text("Octopet stays connected to your GitHub account until you remove it there.")
                Text(
                    "Manage on GitHub",
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) { uriHandler.openUri(GITHUB_APP_SETTINGS_URL) }
                        .padding(vertical = 4.dp),
                    color = MossDeep,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline,
                )
            }
        },
        confirmButton = { QuietButton("Sign out", color = Coral, onClick = onConfirm) },
        dismissButton = { QuietButton("Cancel", color = Ink, onClick = onDismiss) },
    )
}

@Composable
private fun ProfileHeader(state: AppState, user: User, onShowCard: () -> Unit, onReplayHatching: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        OctoPet(
            stage = state.stage,
            mood = PetMood.HAPPY,
            size = 120.dp,
            variantSeed = state.variantSeed,
            interactive = true,
        )
        Spacer(Modifier.height(8.dp))
        Text(user.displayName, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        MonoText("@${user.username}", 14.sp)
        Spacer(Modifier.height(12.dp))
        Surface(shape = CircleShape, color = MossSoft) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("✦", fontSize = 12.sp, color = MossDeep)
                Text(state.stage.title, color = MossDeep, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onShowCard,
            border = BorderStroke(1.dp, Ink),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
        ) {
            Text("Share pet card", fontWeight = FontWeight.SemiBold)
        }
        if (state.stage != PetStage.EGG) QuietButton("Replay hatching", onClick = onReplayHatching)
    }
}

@Composable
private fun StatTiles(stats: Stats, badges: BadgesState) {
    val earned = when (badges) {
        is BadgesState.Loaded -> "${badges.badges.count { it.earned }}"
        BadgesState.Loading   -> "…"
        is BadgesState.Failed -> "–"
    }
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Total contributions", "${stats.totalContributions}", CardTone.MOSS)
            StatTile("Current streak", "${stats.currentStreak}d", CardTone.CORAL)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Longest streak", "${stats.longestStreak}d", CardTone.BUTTER)
            StatTile("Badges earned", earned, CardTone.LAVENDER)
        }
    }
}

@Composable
private fun RowScope.StatTile(label: String, value: String, tone: CardTone) {
    OctoCard(Modifier.weight(1f), tone) {
        Text(label.uppercase(), color = InkSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
        Spacer(Modifier.height(6.dp))
        StatNumber(value, 28.sp, letterSpacing = (-0.5).sp)
    }
}

@Composable
private fun Breakdown(stats: Stats) {
    OctoCard(Modifier.screenWidth()) {
        CardTitle("Breakdown")
        Spacer(Modifier.height(14.dp))
        BreakdownRow("●", "Commits", stats.commits, MossDeep)
        HorizontalDivider(color = PaperLine)
        BreakdownRow("⟲", "Pull requests", stats.prs, Lavender)
        HorizontalDivider(color = PaperLine)
        BreakdownRow("◎", "Issues", stats.issues, Coral)
    }
}

@Composable
private fun BreakdownRow(icon: String, label: String, value: Int, iconColor: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        IconTile(icon, PaperDeep, iconColor)
        Text(label, Modifier.weight(1f), color = Ink, fontSize = 14.sp)
        StatNumber("$value", 16.sp)
    }
}

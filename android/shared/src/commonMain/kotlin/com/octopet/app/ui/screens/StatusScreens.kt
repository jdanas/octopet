package com.octopet.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.ui.components.QuietButton
import com.octopet.app.ui.components.SmallButton
import com.octopet.app.ui.components.Spinner
import com.octopet.app.ui.components.SpreadRow
import com.octopet.app.ui.theme.*

@Composable
internal fun LoadingScreen() = CenteredColumn(spacing = 16.dp) {
    Spinner()
    Text("Waking your pet…", color = InkMuted, fontSize = 14.sp)
}

@Composable
internal fun ErrorScreen(
    message: String,
    accessEnded: Boolean,
    onRetry: () -> Unit,
    onSignInAgain: () -> Unit,
) = CenteredColumn(spacing = 12.dp, padding = 32.dp) {
    if (accessEnded) {
        ErrorText("GitHub signed you out", "Your pet is safe. Sign in again to see it.")
        SmallButton("Sign in again", onSignInAgain)
    } else {
        ErrorText("Could not fetch data", message)
        SmallButton("Retry", onRetry)
        QuietButton("Sign in again", onClick = onSignInAgain)
    }
}

@Composable
internal fun DemoBar(onConnect: () -> Unit) {
    SpreadRow(Modifier.background(ButterSoft).padding(start = 20.dp, end = 8.dp)) {
        Text("Demo with sample data", color = Ink, fontSize = 13.sp)
        QuietButton("Connect GitHub", color = Ink, onClick = onConnect)
    }
}

@Composable
private fun ErrorText(title: String, detail: String) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    Text(detail, fontSize = 13.sp, color = InkMuted)
}

@Composable
private fun CenteredColumn(spacing: Dp, padding: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Paper), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(padding), Arrangement.spacedBy(spacing), Alignment.CenterHorizontally, content)
    }
}

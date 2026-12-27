package com.octopet.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.PRIVACY_POLICY_URL
import com.octopet.app.ui.theme.*

@Composable
fun PrimaryButton(label: String, enabled: Boolean = true, loading: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(28.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Ink,
            contentColor = Paper,
            disabledContainerColor = InkFaint,
            disabledContentColor = Paper,
        ),
    ) {
        if (loading) Spinner(Modifier.size(20.dp), color = Paper)
        else Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SmallButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Paper),
    ) {
        Text(label)
    }
}

@Composable
fun QuietButton(label: String, modifier: Modifier = Modifier, color: Color = InkMuted, onClick: () -> Unit) {
    TextButton(onClick, modifier) { Text(label, color = color) }
}

@Composable
fun PrivacyLink(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    QuietButton("Privacy policy", modifier) { uriHandler.openUri(PRIVACY_POLICY_URL) }
}

@Composable
fun CircleButton(icon: String, description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .semantics { contentDescription = description }
            .size(40.dp)
            .border(1.dp, PaperLine, CircleShape)
            .background(Color.White, CircleShape),
    ) {
        Text(icon, fontSize = 16.sp, color = Ink)
    }
}

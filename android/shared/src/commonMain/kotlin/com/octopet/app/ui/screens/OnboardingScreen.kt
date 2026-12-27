package com.octopet.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.OAuthStep
import com.octopet.app.UiState
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.ui.components.*
import com.octopet.app.ui.creature.OctoPet
import com.octopet.app.ui.theme.*

private enum class Step(val title: String, val text: String, val button: String) {
    MEET("Meet your\nOcto-pet.", "A little companion that grows every time you ship code.", "Continue"),
    MYSTERY(
        "A mystery\nawaits.",
        "Your egg is a mystery. You won't know what hatches until you commit enough to crack it open. Every developer's pet is unique.",
        "I'm in",
    ),
    CONNECT(
        "Connect\nGitHub",
        "Octo-pet counts your contributions, public and private. It can't open your private code or change anything.",
        "Connect with GitHub",
    ),
}

@Composable
fun OnboardingScreen(uiState: UiState, onStartOAuth: () -> Unit, onStartDemo: () -> Unit = {}) {
    var stepIndex by rememberSaveable { mutableStateOf(if (uiState.introSeen) Step.CONNECT.ordinal else 0) }
    val step = Step.entries[stepIndex]
    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }

    PaperBg {
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 28.dp)) {
            val compact = maxHeight < 500.dp
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(if (compact) 10.dp else 24.dp))
                StepBars(step)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(if (compact) 8.dp else 40.dp))
                    // The sign-in code needs the room on a small phone.
                    StepPicture(step, compact || uiState.oauthStep == OAuthStep.AWAITING_AUTH)
                    Spacer(Modifier.height(if (compact) 8.dp else 32.dp))
                    StepText(step, compact)
                    if (step == Step.MYSTERY) {
                        Spacer(Modifier.height(if (compact) 14.dp else 28.dp))
                        StagePills()
                    }
                    if (step == Step.CONNECT) {
                        Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
                        SignInStatus(uiState)
                        Text("Not affiliated with GitHub.", color = InkMuted, fontSize = 12.sp)
                        PrivacyLink()
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Spacer(Modifier.height(8.dp))
                if (step == Step.CONNECT && uiState.oauthStep == OAuthStep.AWAITING_AUTH) {
                    OpenGitHubButton(uiState.userCode, uiState.verificationUri)
                } else {
                    PrimaryButton(
                        step.button,
                        loading = step == Step.CONNECT && uiState.oauthStep != OAuthStep.IDLE,
                        onClick = { if (step == Step.CONNECT) onStartOAuth() else stepIndex++ },
                    )
                }
                if (step == Step.CONNECT && uiState.oauthStep == OAuthStep.IDLE) {
                    QuietButton("Try the demo", Modifier.fillMaxWidth().height(44.dp), onClick = onStartDemo)
                }
                if (step == Step.MEET) QuietButton("Skip intro", Modifier.fillMaxWidth().height(44.dp)) {
                    stepIndex = Step.CONNECT.ordinal
                }
                Spacer(Modifier.height(if (compact) 12.dp else 44.dp))
            }
        }
    }
}

@Composable
private fun StepBars(current: Step) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Step.entries.forEach { step ->
            Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (step <= current) Ink else PaperLine))
        }
    }
}

@Composable
private fun StepPicture(step: Step, compact: Boolean) {
    if (step != Step.CONNECT) {
        OctoPet(stage = PetStage.EGG, mood = PetMood.HAPPY, size = if (compact) 96.dp else 200.dp)
        return
    }
    Box(Modifier.height(if (compact) 48.dp else 200.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(if (compact) 48.dp else 76.dp).clip(RoundedCornerShape(if (compact) 14.dp else 22.dp)).background(Ink),
            contentAlignment = Alignment.Center,
        ) {
            Text("GH", color = Paper, fontSize = if (compact) 18.sp else 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun StepText(step: Step, compact: Boolean) {
    Text(
        step.title,
        modifier = Modifier.fillMaxWidth(),
        color = Ink,
        fontSize = if (compact) 28.sp else 40.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = if (compact) 32.sp else 42.sp,
        letterSpacing = if (compact) (-0.8).sp else (-1.2).sp,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(if (compact) 6.dp else 16.dp))
    Text(
        step.text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        color = InkMuted,
        fontSize = if (compact) 14.sp else 16.sp,
        lineHeight = if (compact) 20.sp else 24.sp,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun StagePills() {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        PetStage.entries.forEach { stage ->
            val first = stage == PetStage.SPROUT
            Column(
                Modifier
                    .panel(if (first) MossSoft else Color.Transparent, RoundedCornerShape(12.dp), outline = if (first) Moss else PaperLine)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stage.label, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
                MonoText("${stage.minContribs}+", 10.sp)
            }
        }
    }
}

@Composable
private fun SignInStatus(uiState: UiState) {
    when (uiState.oauthStep) {
        OAuthStep.IDLE, OAuthStep.REQUESTING -> {}
        OAuthStep.AWAITING_AUTH -> DeviceCode(uiState.userCode, uiState.verificationUri)
        OAuthStep.FETCHING_DATA -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Spinner()
            Text("Fetching your contributions…", color = InkMuted, fontSize = 14.sp)
        }
    }
    uiState.error?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, Modifier.fillMaxWidth(), color = Coral, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun DeviceCode(code: String, uri: String) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text("Enter this code at:", color = InkMuted, fontSize = 14.sp)
        MonoText(uri, 13.sp, color = Ink, weight = FontWeight.SemiBold)
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink).padding(vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            MonoText(code, 32.sp, color = Paper, weight = FontWeight.Bold, letterSpacing = 6.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spinner(Modifier.size(16.dp))
            Text("Waiting for authorization…", color = InkMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun OpenGitHubButton(code: String, uri: String) {
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    OutlinedButton(
        onClick = {
            clipboard.setText(AnnotatedString(code))
            uriHandler.openUri(uri)
        },
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, Ink),
    ) {
        Text("Copy code and open GitHub ↗", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

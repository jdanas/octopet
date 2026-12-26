package com.octopet.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.ImageSharer
import com.octopet.app.data.AppState
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.data.User
import com.octopet.app.ui.components.PaperBg
import com.octopet.app.ui.components.StageBadge
import com.octopet.app.ui.creature.OctoPet
import com.octopet.app.ui.creature.PetAnimator
import com.octopet.app.ui.creature.variantFor
import com.octopet.app.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

/** In pixels, so that the picture is sharp whatever screen it was made on. */
internal const val PICTURE_WIDTH = 1080

/** Shows the pet card, and shares a picture of it. */
@Composable
internal fun PetCardScreen(
    state: AppState,
    user: User,
    level: Int?,
    sharer: ImageSharer,
    onClose: () -> Unit,
) {
    val picture = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    PaperBg {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Pet card", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .semantics { contentDescription = "Close" }
                        .size(40.dp)
                        .border(1.dp, PaperLine, CircleShape)
                        .background(Color.White, CircleShape),
                ) {
                    Text("✕", fontSize = 16.sp, color = Ink)
                }
            }
            Spacer(Modifier.height(24.dp))
            // The corners are rounded only on screen. Apps that drop transparency would turn them black in the picture.
            val shape = RoundedCornerShape(28.dp)
            Box(
                Modifier
                    .clip(shape)
                    .border(1.dp, PaperLine, shape)
                    .drawWithContent {
                        val zoom = PICTURE_WIDTH / size.width
                        picture.record(size = IntSize(PICTURE_WIDTH, (size.height * zoom).roundToInt())) {
                            scale(zoom, pivot = Offset.Zero) { this@drawWithContent.drawContent() }
                        }
                        drawContent()
                    },
            ) {
                // Large text settings would push things off the card, and it looks the same to everyone it is sent to.
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
                    PetCard(state, user, level)
                }
            }
            Spacer(Modifier.height(28.dp))
            PrimaryButton("Share", enabled = !sharing) {
                sharing = true
                failed = false
                scope.launch {
                    try {
                        sharer.share(picture.toImageBitmap())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        sharing = false
                    }
                }
            }
            if (failed) {
                Spacer(Modifier.height(12.dp))
                Text("Couldn't make the picture. Please try again.", color = Coral, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun PetCard(state: AppState, user: User, level: Int?) {
    val variant = remember(state.variantSeed) { variantFor(state.variantSeed) }
    val egg = state.stage == PetStage.EGG
    // Standing still in the middle of a wave, so the picture never catches it blinking.
    val pet = remember(state.stage) {
        PetAnimator(state.stage, PetMood.HAPPY, Random(1)).apply {
            if (!egg) tap(100f, 100f)
            repeat(40) { step(1 / 60f) }
        }
    }
    Column(
        modifier = Modifier
            .width(320.dp)
            .background(Paper)
            // The color stays secret until the egg hatches.
            .background(Brush.verticalGradient(listOf(if (egg) ButterSoft else variant.belly, Paper)))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Octo-pet", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            StageBadge(stage = state.stage.label, stageIndex = state.stage.ordinal)
        }
        Spacer(Modifier.height(16.dp))
        OctoPet(
            stage = state.stage,
            mood = PetMood.HAPPY,
            size = 210.dp,
            animated = false,
            variantSeed = state.variantSeed,
            pet = pet,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (egg) "Mystery egg" else "${variant.name} octopet",
            color = Ink,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.8).sp,
        )
        Text(
            "raised by @${user.username}",
            color = InkSoft,
            fontFamily = JetBrainsMono,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardStat("${state.petContributions}", "contributions", Modifier.weight(1.25f))
            CardStat("${state.stats.currentStreak}", "day streak", Modifier.weight(1f))
            if (level != null) CardStat("$level", "level", Modifier.weight(0.8f))
        }
    }
}

@Composable
private fun CardStat(value: String, label: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono)
        Text(label, color = InkMuted, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

package com.octopet.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.octopet.app.resources.Res
import com.octopet.app.resources.jetbrains_mono_bold
import com.octopet.app.resources.jetbrains_mono_medium
import com.octopet.app.resources.jetbrains_mono_regular
import com.octopet.app.resources.jetbrains_mono_semibold
import com.octopet.app.resources.space_grotesk_bold
import com.octopet.app.resources.space_grotesk_medium
import com.octopet.app.resources.space_grotesk_regular
import com.octopet.app.resources.space_grotesk_semibold
import org.jetbrains.compose.resources.Font

internal val LocalSpaceGrotesk = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
internal val LocalJetBrainsMono = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

val SpaceGrotesk: FontFamily
    @Composable get() = LocalSpaceGrotesk.current

val JetBrainsMono: FontFamily
    @Composable get() = LocalJetBrainsMono.current

@Composable
internal fun rememberSpaceGroteskFontFamily(): FontFamily {
    val regular = Font(Res.font.space_grotesk_regular, FontWeight.Normal)
    val medium = Font(Res.font.space_grotesk_medium, FontWeight.Medium)
    val semiBold = Font(Res.font.space_grotesk_semibold, FontWeight.SemiBold)
    val bold = Font(Res.font.space_grotesk_bold, FontWeight.Bold)
    return remember(regular, medium, semiBold, bold) {
        FontFamily(regular, medium, semiBold, bold)
    }
}

@Composable
internal fun rememberJetBrainsMonoFontFamily(): FontFamily {
    val regular = Font(Res.font.jetbrains_mono_regular, FontWeight.Normal)
    val medium = Font(Res.font.jetbrains_mono_medium, FontWeight.Medium)
    val semiBold = Font(Res.font.jetbrains_mono_semibold, FontWeight.SemiBold)
    val bold = Font(Res.font.jetbrains_mono_bold, FontWeight.Bold)
    return remember(regular, medium, semiBold, bold) {
        FontFamily(regular, medium, semiBold, bold)
    }
}

internal fun octopetTypography(spaceGrotesk: FontFamily): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Bold,
            fontSize = 40.sp,
            lineHeight = 44.sp,
            letterSpacing = (-1.2).sp,
        ),
        displayMedium = base.displayMedium.copy(fontFamily = spaceGrotesk),
        displaySmall = base.displaySmall.copy(fontFamily = spaceGrotesk),
        headlineLarge = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.8).sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.5).sp,
        ),
        headlineSmall = base.headlineSmall.copy(fontFamily = spaceGrotesk),
        titleLarge = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.4).sp,
        ),
        titleMedium = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            lineHeight = 22.sp,
        ),
        titleSmall = base.titleSmall.copy(fontFamily = spaceGrotesk),
        bodyLarge = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        ),
        labelLarge = base.labelLarge.copy(fontFamily = spaceGrotesk),
        labelMedium = base.labelMedium.copy(fontFamily = spaceGrotesk),
        labelSmall = TextStyle(
            fontFamily = spaceGrotesk,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.4.sp,
        ),
    )
}

// Convenience style for monospace stats
val MonoStyle: TextStyle
    @Composable get() = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
    )

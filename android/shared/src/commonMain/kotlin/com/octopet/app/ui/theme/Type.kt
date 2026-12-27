package com.octopet.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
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

internal fun octopetTypography(font: FontFamily): Typography {
    fun style(size: Int, lineHeight: Int, weight: FontWeight, spacing: TextUnit = TextUnit.Unspecified) =
        TextStyle(fontFamily = font, fontWeight = weight, fontSize = size.sp, lineHeight = lineHeight.sp, letterSpacing = spacing)

    val base = Typography()
    return base.copy(
        displayLarge   = style(40, 44, FontWeight.Bold, (-1.2).sp),
        displayMedium  = base.displayMedium.copy(fontFamily = font),
        displaySmall   = base.displaySmall.copy(fontFamily = font),
        headlineLarge  = style(32, 36, FontWeight.Bold, (-0.8).sp),
        headlineMedium = style(26, 30, FontWeight.Bold, (-0.5).sp),
        headlineSmall  = base.headlineSmall.copy(fontFamily = font),
        titleLarge     = style(22, 26, FontWeight.SemiBold, (-0.4).sp),
        titleMedium    = style(17, 22, FontWeight.SemiBold),
        titleSmall     = base.titleSmall.copy(fontFamily = font),
        bodyLarge      = style(16, 24, FontWeight.Normal),
        bodyMedium     = style(14, 20, FontWeight.Normal),
        bodySmall      = style(12, 16, FontWeight.Normal),
        labelLarge     = base.labelLarge.copy(fontFamily = font),
        labelMedium    = base.labelMedium.copy(fontFamily = font),
        labelSmall     = style(11, 14, FontWeight.Medium, 0.4.sp),
    )
}

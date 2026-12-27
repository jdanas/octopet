package com.octopet.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

val OctopetColorScheme = lightColorScheme(
    primary = Ink,
    onPrimary = Paper,
    primaryContainer = MossSoft,
    onPrimaryContainer = MossDeep,
    secondary = Moss,
    onSecondary = Paper,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = PaperDeep,
    onSurfaceVariant = InkSoft,
    outline = PaperLine,
)

@Composable
fun OctopetTheme(content: @Composable () -> Unit) {
    val spaceGrotesk = rememberSpaceGroteskFontFamily()
    val jetBrainsMono = rememberJetBrainsMonoFontFamily()
    val typography = remember(spaceGrotesk) { octopetTypography(spaceGrotesk) }
    CompositionLocalProvider(
        LocalSpaceGrotesk provides spaceGrotesk,
        LocalJetBrainsMono provides jetBrainsMono,
    ) {
        MaterialTheme(
            colorScheme = OctopetColorScheme,
            typography = typography,
            content = content,
        )
    }
}

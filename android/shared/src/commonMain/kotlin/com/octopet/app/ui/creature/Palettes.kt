package com.octopet.app.ui.creature

import androidx.compose.ui.graphics.Color
import kotlin.random.Random

data class OctoVariant(
    val name: String,
    val body: Color,
    val bodyDark: Color,
    val belly: Color,
    val cheek: Color,
)

/** The colors the egg can hatch into. The egg looks the same for all of them, so the color stays a surprise. */
internal val PALETTES = listOf(
    OctoVariant("Moss", Color(0xFF6B9E4F), Color(0xFF4A7A36), Color(0xFFC8E0A8), Color(0xFFF5A9A0)),
    OctoVariant("Coral", Color(0xFFD96B4A), Color(0xFFA34B30), Color(0xFFFAE3DA), Color(0xFFFFC9A8)),
    OctoVariant("Lavender", Color(0xFF9278D4), Color(0xFF6B539E), Color(0xFFEDE7FA), Color(0xFFF5A9A0)),
    OctoVariant("Sky", Color(0xFF5A8FB8), Color(0xFF3F6C8E), Color(0xFFD4E8F3), Color(0xFFF5A9A0)),
    OctoVariant("Rose", Color(0xFFD86B8E), Color(0xFFA34B68), Color(0xFFFAD9E3), Color(0xFFFAC4D2)),
    OctoVariant("Sand", Color(0xFFC9A050), Color(0xFF8E6F2E), Color(0xFFFAF1D6), Color(0xFFF5A9A0)),
    OctoVariant("Mint", Color(0xFF52B79A), Color(0xFF347D67), Color(0xFFD2EFE3), Color(0xFFF5A9A0)),
    OctoVariant("Slate", Color(0xFF6E7A8A), Color(0xFF4A5563), Color(0xFFDDE3EB), Color(0xFFF5A9A0)),
)

private val DefaultVariant = PALETTES[0]

fun variantFor(seed: Long): OctoVariant {
    if (seed == 0L) return DefaultVariant
    return PALETTES[Random(seed).nextInt(PALETTES.size)]
}

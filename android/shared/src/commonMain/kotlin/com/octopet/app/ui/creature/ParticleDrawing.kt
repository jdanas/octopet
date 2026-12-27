package com.octopet.app.ui.creature

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.octopet.app.ui.theme.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val BITES = listOf(Heat3, Heat2, Heat4)
private val CONFETTI = listOf(Coral, Butter, Moss, Lavender)

internal fun DrawScope.drawParticle(p: Particle) {
    val r = p.size * (p.life / 0.12f).coerceAtMost(1f)
    val alpha = ((1f - p.life) / 0.4f).coerceIn(0f, 1f)
    when (p.kind) {
        ParticleKind.INK -> drawCircle(Color(0xFF3A3550).copy(alpha = alpha * 0.55f), radius = r * (0.6f + p.life), center = Offset(p.x, p.y))
        ParticleKind.CHIP -> drawCircle(EggShellDark.copy(alpha = alpha), radius = r, center = Offset(p.x, p.y))
        ParticleKind.SHELL -> withTransform({ rotate(p.age * (if (p.tint % 2 == 0) 340f else -260f) + p.tint * 50f, pivot = Offset(p.x, p.y)) }) {
            val piece = Path().apply {
                moveTo(p.x - r, p.y + r * 0.3f)
                lineTo(p.x - r * 0.4f, p.y - r * 0.8f)
                lineTo(p.x + r * 0.7f, p.y - r * (0.5f + p.tint % 3 * 0.15f))
                lineTo(p.x + r, p.y + r * 0.4f)
                lineTo(p.x + r * 0.2f, p.y + r * 0.2f)
                lineTo(p.x - r * 0.3f, p.y + r * 0.8f)
                close()
            }
            drawPath(piece, (if (p.tint % 3 == 0) EggShellDark else EggShell).copy(alpha = alpha))
        }
        ParticleKind.HEART -> {
            val x = p.x + sin(p.age * 5f) * 3f
            val heart = Path().apply {
                moveTo(x, p.y + r)
                cubicTo(x - r * 1.9f, p.y - r * 0.2f, x - r * 0.8f, p.y - r * 1.4f, x, p.y - r * 0.4f)
                cubicTo(x + r * 0.8f, p.y - r * 1.4f, x + r * 1.9f, p.y - r * 0.2f, x, p.y + r)
                close()
            }
            drawPath(heart, Color(0xFFE8607A).copy(alpha = alpha))
        }
        ParticleKind.BITE -> withTransform({ rotate(p.age * 260f, pivot = Offset(p.x, p.y)) }) {
            drawRoundRect(BITES[p.tint % BITES.size], Offset(p.x - r, p.y - r), Size(r * 2f, r * 2f), CornerRadius(r * 0.45f))
        }
        ParticleKind.CONFETTI -> withTransform({ rotate(p.age * 300f + p.tint * 40f, pivot = Offset(p.x, p.y)) }) {
            val w = r * (0.25f + 0.75f * abs(cos(p.age * 7f + p.tint)))
            drawRect(CONFETTI[p.tint % CONFETTI.size].copy(alpha = alpha), Offset(p.x - w / 2f, p.y - r * 0.8f), Size(w, r * 1.6f))
        }
        ParticleKind.STAR -> drawStar(p.x, p.y, r, p.age * 4f, alpha)
        ParticleKind.ZZZ -> {
            val z = Path().apply {
                moveTo(p.x - r / 2f, p.y - r / 2f); lineTo(p.x + r / 2f, p.y - r / 2f)
                lineTo(p.x - r / 2f, p.y + r / 2f); lineTo(p.x + r / 2f, p.y + r / 2f)
            }
            drawPath(z, Ink.copy(alpha = alpha * 0.5f), style = line(1.8f))
        }
    }
}

internal fun DrawScope.drawStar(x: Float, y: Float, r: Float, spin: Float, alpha: Float) {
    val star = Path()
    for (i in 0 until 10) {
        val a = spin + i * PI.toFloat() / 5f
        val d = if (i % 2 == 0) r else r * 0.48f
        if (i == 0) star.moveTo(x + sin(a) * d, y - cos(a) * d) else star.lineTo(x + sin(a) * d, y - cos(a) * d)
    }
    star.close()
    drawPath(star, CrownGold.copy(alpha = alpha))
}

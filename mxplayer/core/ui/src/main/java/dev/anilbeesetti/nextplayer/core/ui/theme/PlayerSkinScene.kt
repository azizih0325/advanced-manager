package dev.anilbeesetti.nextplayer.core.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.anilbeesetti.nextplayer.core.model.PlayerSkin
import kotlin.math.sin

/**
 * Illustrated nature/tech backdrop for a [PlayerSkin], drawn with Canvas so
 * no bitmap assets are needed. Used behind the video surface and as the
 * base layer of the music now-playing backdrop.
 */
@Composable
fun PlayerSkinSceneBackground(skin: PlayerSkin, modifier: Modifier = Modifier) {
    val palette = skin.palette()
    if (palette.scene == PlayerSkinScene.NONE) {
        Box(modifier = modifier.background(palette.background))
        return
    }
    Canvas(modifier = modifier) {
        drawPlayerSkinScene(scene = palette.scene, palette = palette)
    }
}

private fun DrawScope.drawPlayerSkinScene(scene: PlayerSkinScene, palette: PlayerSkinPalette) {
    when (scene) {
        PlayerSkinScene.NONE -> drawRect(palette.background, size = size)

        PlayerSkinScene.SKY -> {
            drawVerticalSky(
                listOf(Color(0xFF2E6DB4), Color(0xFF2196F3), Color(0xFF0D1B2E)),
            )
            glowCircle(
                center = Offset(size.width * 0.78f, size.height * 0.15f),
                radius = size.width * 0.065f,
                color = Color(0xFFFFE9A8),
            )
            drawClouds(color = Color.White, alpha = 0.32f)
            drawPath(hillPath(baseY = size.height * 0.80f, amp = size.width * 0.035f, phase = 0f), Color(0xFF16456E))
            drawPath(hillPath(baseY = size.height * 0.91f, amp = size.width * 0.045f, phase = 2.1f), Color(0xFF0B2239))
        }

        PlayerSkinScene.SKY_LIGHT -> {
            drawVerticalSky(
                listOf(Color(0xFFBFE0FF), Color(0xFFE8F4FF), Color(0xFFF7FBFF)),
            )
            glowCircle(
                center = Offset(size.width * 0.20f, size.height * 0.14f),
                radius = size.width * 0.06f,
                color = Color(0xFFFFF2B0),
            )
            drawClouds(color = Color.White, alpha = 0.85f)
            drawPath(hillPath(baseY = size.height * 0.84f, amp = size.width * 0.03f, phase = 0f), Color(0xFFB7D9A8))
            drawPath(hillPath(baseY = size.height * 0.93f, amp = size.width * 0.04f, phase = 1.8f), Color(0xFF8FCB8F))
        }

        PlayerSkinScene.NIGHT_SKY -> {
            drawVerticalSky(
                listOf(Color(0xFF07030F), Color(0xFF1D0F3D), Color(0xFF120826)),
            )
            drawStars(count = 90, maxYFraction = 0.62f)
            glowCircle(
                center = Offset(size.width * 0.76f, size.height * 0.17f),
                radius = size.width * 0.055f,
                color = Color(0xFFF5F0DC),
            )
            drawPath(hillPath(baseY = size.height * 0.86f, amp = size.width * 0.035f, phase = 0.6f), Color(0xFF0A0518))
            drawPath(hillPath(baseY = size.height * 0.95f, amp = size.width * 0.045f, phase = 2.6f), Color(0xFF050310))
        }

        PlayerSkinScene.OCEAN -> {
            drawVerticalSky(
                listOf(Color(0xFF7ED3E8), Color(0xFF2FB3D8), Color(0xFF0B556E)),
            )
            glowCircle(
                center = Offset(size.width * 0.74f, size.height * 0.16f),
                radius = size.width * 0.06f,
                color = Color(0xFFFFF6D8),
            )
            drawClouds(color = Color.White, alpha = 0.5f)
            drawPath(hillPath(baseY = size.height * 0.66f, amp = size.width * 0.018f, phase = 0f), Color(0xFF1293B8))
            drawPath(hillPath(baseY = size.height * 0.78f, amp = size.width * 0.026f, phase = 1.9f), Color(0xFF0B6E8F))
            drawPath(hillPath(baseY = size.height * 0.90f, amp = size.width * 0.034f, phase = 3.7f), Color(0xFF07455C))
        }

        PlayerSkinScene.SUNSET -> {
            drawVerticalSky(
                listOf(Color(0xFF2A1350), Color(0xFF8A2E6E), Color(0xFFE85D3D), Color(0xFFF59E0B)),
            )
            drawClouds(color = Color(0xFF2A1350), alpha = 0.5f)
            val horizonY = size.height * 0.60f
            val sunX = size.width * 0.5f
            glowCircle(
                center = Offset(sunX, horizonY),
                radius = size.width * 0.085f,
                color = Color(0xFFFFD27A),
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFB44A2A), Color(0xFF4A1E12)),
                    startY = horizonY,
                    endY = size.height,
                ),
                topLeft = Offset(0f, horizonY),
                size = Size(size.width, size.height - horizonY),
            )
            // Sun reflection shimmering on the water.
            for (i in 0..6) {
                val y = horizonY + size.height * 0.028f + i * size.height * 0.052f
                val w = size.width * (0.16f - i * 0.016f).coerceAtLeast(0.05f)
                val x = sunX - w / 2 + sin(i * 2.7f) * size.width * 0.02f
                drawRoundRect(
                    color = Color(0xFFFFD27A).copy(alpha = 0.55f - i * 0.07f),
                    topLeft = Offset(x, y),
                    size = Size(w, size.height * 0.012f),
                    cornerRadius = CornerRadius(size.height * 0.006f),
                )
            }
        }

        PlayerSkinScene.FOREST -> {
            drawVerticalSky(
                listOf(Color(0xFF052E22), Color(0xFF0C4A32), Color(0xFF14663F)),
            )
            glowCircle(
                center = Offset(size.width * 0.5f, size.height * 0.60f),
                radius = size.width * 0.09f,
                color = Color(0xFFF2C14E),
            )
            val backBaseY = size.height * 0.68f
            val backAmp = size.width * 0.05f
            drawPath(hillPath(baseY = backBaseY, amp = backAmp, phase = 0f), Color(0xFF0A3D28))
            val midBaseY = size.height * 0.80f
            val midAmp = size.width * 0.06f
            val midPhase = 1.7f
            drawPath(hillPath(baseY = midBaseY, amp = midAmp, phase = midPhase), Color(0xFF072E1F))
            listOf(0.10f, 0.24f, 0.40f, 0.58f, 0.72f, 0.88f).forEachIndexed { i, fx ->
                val x = size.width * fx
                val y = hillY(x, midBaseY, midAmp, midPhase)
                drawPineTree(
                    x = x,
                    baseY = y + size.height * 0.012f,
                    height = size.width * (0.085f + (i % 3) * 0.02f),
                    color = Color(0xFF072E1F),
                )
            }
            val frontBaseY = size.height * 0.92f
            val frontAmp = size.width * 0.055f
            val frontPhase = 3.4f
            drawPath(hillPath(baseY = frontBaseY, amp = frontAmp, phase = frontPhase), Color(0xFF04170F))
            listOf(0.16f, 0.34f, 0.62f, 0.80f).forEachIndexed { i, fx ->
                val x = size.width * fx
                val y = hillY(x, frontBaseY, frontAmp, frontPhase)
                drawPineTree(
                    x = x,
                    baseY = y + size.height * 0.014f,
                    height = size.width * (0.12f + (i % 2) * 0.03f),
                    color = Color(0xFF04170F),
                )
            }
        }

        PlayerSkinScene.DUSK -> {
            drawVerticalSky(
                listOf(Color(0xFF2A1220), Color(0xFF6E2A4A), Color(0xFFD99A82)),
            )
            drawStars(count = 42, maxYFraction = 0.45f)
            glowCircle(
                center = Offset(size.width * 0.24f, size.height * 0.20f),
                radius = size.width * 0.05f,
                color = Color(0xFFFFE9DC),
            )
            drawPath(hillPath(baseY = size.height * 0.82f, amp = size.width * 0.035f, phase = 0.4f), Color(0xFF3A1B2E))
            drawPath(hillPath(baseY = size.height * 0.94f, amp = size.width * 0.045f, phase = 2.2f), Color(0xFF170A12))
        }

        PlayerSkinScene.CYBER -> {
            drawVerticalSky(
                listOf(Color(0xFF04070D), Color(0xFF0A1526)),
            )
            val step = size.width * 0.07f
            var x = 0f
            while (x <= size.width) {
                drawLine(palette.accentSecondary.copy(alpha = 0.10f), Offset(x, 0f), Offset(x, size.height), 1f)
                x += step
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(palette.accentSecondary.copy(alpha = 0.10f), Offset(0f, y), Offset(size.width, y), 1f)
                y += step
            }
            val horizonY = size.height * 0.62f
            glowCircle(
                center = Offset(size.width * 0.5f, horizonY),
                radius = size.width * 0.075f,
                color = palette.accent,
            )
            drawRect(
                color = palette.accentSecondary.copy(alpha = 0.55f),
                topLeft = Offset(0f, horizonY),
                size = Size(size.width, 2f),
            )
        }
    }
}

private fun DrawScope.drawVerticalSky(colors: List<Color>) {
    drawRect(brush = Brush.verticalGradient(colors), size = size)
}

private fun DrawScope.glowCircle(center: Offset, radius: Float, color: Color) {
    val glowRadius = radius * 2.8f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = 0.5f), Color.Transparent),
            center = center,
            radius = glowRadius,
        ),
        center = center,
        radius = glowRadius,
    )
    drawCircle(color = color, center = center, radius = radius)
}

private fun DrawScope.drawClouds(color: Color, alpha: Float = 0.5f) {
    val clouds = listOf(
        Triple(0.22f, 0.15f, 1.0f),
        Triple(0.68f, 0.27f, 0.75f),
        Triple(0.45f, 0.07f, 0.55f),
        Triple(0.86f, 0.11f, 0.6f),
    )
    clouds.forEach { (fx, fy, scale) ->
        val cx = size.width * fx
        val cy = size.height * fy
        val r = size.width * 0.055f * scale
        drawOval(
            color = color.copy(alpha = alpha * 0.55f),
            topLeft = Offset(cx - r * 1.6f, cy - r * 0.5f),
            size = Size(r * 3.2f, r * 1.1f),
        )
        drawOval(
            color = color.copy(alpha = alpha),
            topLeft = Offset(cx - r * 0.9f, cy - r * 0.85f),
            size = Size(r * 1.9f, r * 1.3f),
        )
        drawOval(
            color = color.copy(alpha = alpha * 0.8f),
            topLeft = Offset(cx + r * 0.5f, cy - r * 0.65f),
            size = Size(r * 1.6f, r * 1.0f),
        )
    }
}

private fun DrawScope.drawStars(count: Int, maxYFraction: Float) {
    for (i in 0 until count) {
        val fx = ((i * 37.51) % 97.0).toFloat() / 97f
        val fy = (((i * 53.77) % 89.0).toFloat() / 89f) * maxYFraction
        val radius = 1.1f + (i % 3) * 0.8f
        drawCircle(
            color = Color.White.copy(alpha = 0.35f + (i % 5) * 0.12f),
            center = Offset(size.width * fx, size.height * fy),
            radius = radius,
        )
    }
}

private fun hillY(x: Float, baseY: Float, amp: Float, phase: Float): Float =
    baseY + sin(x * 0.006f + phase) * amp

private fun DrawScope.hillPath(baseY: Float, amp: Float, phase: Float): Path {
    val path = Path()
    path.moveTo(0f, size.height)
    path.lineTo(0f, hillY(0f, baseY, amp, phase))
    var x = 0f
    while (x < size.width) {
        x = minOf(x + 14f, size.width)
        path.lineTo(x, hillY(x, baseY, amp, phase))
    }
    path.lineTo(size.width, size.height)
    path.close()
    return path
}

private fun DrawScope.drawPineTree(x: Float, baseY: Float, height: Float, color: Color) {
    val trunkW = height * 0.07f
    val trunkH = height * 0.16f
    drawRect(
        color = color,
        topLeft = Offset(x - trunkW / 2, baseY - trunkH),
        size = Size(trunkW, trunkH),
    )
    for (t in 0 until 3) {
        val tierH = height * 0.38f
        val tierBaseY = baseY - trunkH * 0.55f - t * height * 0.24f
        val halfW = height * (0.34f - t * 0.085f)
        val path = Path().apply {
            moveTo(x, tierBaseY - tierH)
            lineTo(x - halfW, tierBaseY)
            lineTo(x + halfW, tierBaseY)
            close()
        }
        drawPath(path, color)
    }
}

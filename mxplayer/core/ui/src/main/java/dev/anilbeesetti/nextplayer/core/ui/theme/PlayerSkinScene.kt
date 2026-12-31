package dev.anilbeesetti.nextplayer.core.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import dev.anilbeesetti.nextplayer.core.model.PlayerSkin
import kotlin.math.sin

/** Draws the skin's decorative backdrop scene (soft glow or spectrum bars). */
@Composable
fun PlayerSkinSceneBackground(
    skin: PlayerSkin,
    modifier: Modifier = Modifier,
) {
    val scheme = skin.skinColorScheme()
    Canvas(modifier = modifier) {
        when (skin.scene) {
            PlayerSkinScene.NONE -> Unit

            PlayerSkinScene.GLOW -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            scheme.primary.copy(alpha = 0.32f),
                            scheme.primary.copy(alpha = 0f),
                        ),
                        center = Offset(size.width / 2f, size.height * 0.30f),
                        radius = size.minDimension * 1.05f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            scheme.secondary.copy(alpha = 0.16f),
                            scheme.secondary.copy(alpha = 0f),
                        ),
                        center = Offset(size.width * 0.85f, size.height),
                        radius = size.minDimension * 0.95f,
                    ),
                )
            }

            PlayerSkinScene.SPECTRUM -> {
                val barCount = 24
                val gap = size.width * 0.012f
                val barWidth = (size.width - gap * (barCount - 1)) / barCount
                val maxHeight = size.height * 0.30f
                val brush = Brush.verticalGradient(
                    colors = listOf(scheme.secondary, scheme.primary),
                    startY = size.height - maxHeight,
                    endY = size.height,
                )
                for (index in 0 until barCount) {
                    val wave = 0.5f + 0.5f * sin(index * 1.7 + sin(index * 0.6) * 2.0).toFloat()
                    val barHeight = maxHeight * (0.25f + 0.75f * wave)
                    drawRoundRect(
                        brush = brush,
                        topLeft = Offset(index * (barWidth + gap), size.height - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }
        }
    }
}

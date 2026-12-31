package dev.anilbeesetti.nextplayer.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import dev.anilbeesetti.nextplayer.core.model.PlayerSkin

/** Decorative backdrop scene drawn behind the player surface / now-playing art. */
enum class PlayerSkinScene {
    NONE,
    GLOW,
    SPECTRUM,
}

val PlayerSkin.scene: PlayerSkinScene
    get() = when (this) {
        PlayerSkin.MX_CLASSIC,
        PlayerSkin.MX_MUSIC,
        PlayerSkin.SPOTIFY,
        PlayerSkin.VLC,
        PlayerSkin.AIMP,
        -> PlayerSkinScene.GLOW

        PlayerSkin.POWERAMP,
        PlayerSkin.MUSIC_PLAYER_PRO,
        -> PlayerSkinScene.SPECTRUM

        PlayerSkin.SAMSUNG_MUSIC,
        PlayerSkin.APPLE_MUSIC,
        PlayerSkin.YT_MUSIC,
        -> PlayerSkinScene.NONE
    }

val PlayerSkin.skinIsDark: Boolean
    get() = when (this) {
        PlayerSkin.SAMSUNG_MUSIC,
        PlayerSkin.APPLE_MUSIC,
        -> false

        else -> true
    }

fun PlayerSkin.skinColorScheme(): ColorScheme = when (this) {
    PlayerSkin.MX_CLASSIC -> skinDarkScheme(
        primary = Color(0xFF2196F3),
        onPrimary = Color.White,
        secondary = Color(0xFF64B5F6),
        background = Color(0xFF0D1622),
        surface = Color(0xFF141E2B),
    )

    PlayerSkin.MX_MUSIC -> skinDarkScheme(
        primary = Color(0xFF42A5F5),
        onPrimary = Color.White,
        secondary = Color(0xFF90CAF9),
        background = Color(0xFF0B0F14),
        surface = Color(0xFF151B24),
    )

    PlayerSkin.SPOTIFY -> skinDarkScheme(
        primary = Color(0xFF1ED760),
        onPrimary = Color.Black,
        secondary = Color(0xFF1DB954),
        background = Color(0xFF121212),
        surface = Color(0xFF181818),
    )

    PlayerSkin.POWERAMP -> skinDarkScheme(
        primary = Color(0xFF1DE9B6),
        onPrimary = Color(0xFF04241C),
        secondary = Color(0xFF69F0AE),
        background = Color(0xFF071716),
        surface = Color(0xFF0D201D),
    )

    PlayerSkin.SAMSUNG_MUSIC -> skinLightScheme(
        primary = Color(0xFF0C7CD5),
        onPrimary = Color.White,
        secondary = Color(0xFF64B5F6),
        background = Color.White,
        surface = Color(0xFFEEF4FB),
    )

    PlayerSkin.APPLE_MUSIC -> skinLightScheme(
        primary = Color(0xFFFA2D48),
        onPrimary = Color.White,
        secondary = Color(0xFFFF8FA3),
        background = Color.White,
        surface = Color(0xFFF6F6F8),
    )

    PlayerSkin.YT_MUSIC -> skinDarkScheme(
        primary = Color(0xFFFF0000),
        onPrimary = Color.White,
        secondary = Color(0xFFFAFAFA),
        onSecondary = Color.Black,
        background = Color.Black,
        surface = Color(0xFF101010),
    )

    PlayerSkin.VLC -> skinDarkScheme(
        primary = Color(0xFFFF7900),
        onPrimary = Color.White,
        secondary = Color(0xFFFFAB40),
        background = Color(0xFF151515),
        surface = Color(0xFF1C1A18),
    )

    PlayerSkin.AIMP -> skinDarkScheme(
        primary = Color(0xFF5AA9FF),
        onPrimary = Color.White,
        secondary = Color(0xFFFFB03A),
        onSecondary = Color(0xFF231600),
        background = Color(0xFF101623),
        surface = Color(0xFF182238),
    )

    PlayerSkin.MUSIC_PLAYER_PRO -> skinDarkScheme(
        primary = Color(0xFFFF5EA8),
        onPrimary = Color.White,
        secondary = Color(0xFFB04DFF),
        background = Color(0xFF150A2E),
        surface = Color(0xFF1D0F42),
    )
}

private fun skinDarkScheme(
    primary: Color,
    onPrimary: Color,
    secondary: Color,
    onSecondary: Color = onPrimary,
    background: Color,
    surface: Color,
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    secondary = secondary,
    onSecondary = onSecondary,
    tertiary = secondary,
    onTertiary = onSecondary,
    background = background,
    onBackground = Color(0xFFF2F5F8),
    surface = surface,
    onSurface = Color(0xFFF2F5F8),
    surfaceVariant = surface,
    onSurfaceVariant = Color(0xFFB4BEC9),
    surfaceContainerLowest = background,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = surface,
    surfaceContainerHighest = surface,
    outline = Color(0xFF6B7684),
    outlineVariant = Color(0xFF39424E),
)

private fun skinLightScheme(
    primary: Color,
    onPrimary: Color,
    secondary: Color,
    onSecondary: Color = onPrimary,
    background: Color,
    surface: Color,
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    secondary = secondary,
    onSecondary = onSecondary,
    tertiary = secondary,
    onTertiary = onSecondary,
    background = background,
    onBackground = Color(0xFF17202B),
    surface = surface,
    onSurface = Color(0xFF17202B),
    surfaceVariant = surface,
    onSurfaceVariant = Color(0xFF5A6B7B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = surface,
    surfaceContainerHighest = surface,
    outline = Color(0xFF8A99A8),
    outlineVariant = Color(0xFFC7D2DE),
)

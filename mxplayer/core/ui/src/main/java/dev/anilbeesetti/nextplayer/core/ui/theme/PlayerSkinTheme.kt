package dev.anilbeesetti.nextplayer.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import dev.anilbeesetti.nextplayer.core.model.PlayerSkin

/**
 * Illustrated backdrop scenes drawn for each skin (nature scenes like
 * forest, sky, ocean and sunset, plus a tech grid for the cyber skin).
 */
enum class PlayerSkinScene {
    NONE,
    SKY,
    SKY_LIGHT,
    NIGHT_SKY,
    OCEAN,
    SUNSET,
    FOREST,
    DUSK,
    CYBER,
}

data class PlayerSkinPalette(
    val accent: Color,
    val onAccent: Color,
    val accentSecondary: Color,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val text: Color,
    val muted: Color,
    val isDark: Boolean,
    val scene: PlayerSkinScene,
)

fun PlayerSkin.palette(): PlayerSkinPalette = when (this) {
    PlayerSkin.MX_CLASSIC -> PlayerSkinPalette(
        accent = Color(0xFF2196F3),
        onAccent = Color.White,
        accentSecondary = Color(0xFF64B5F6),
        background = Color(0xFF0B121C),
        surface = Color(0xFF111C29),
        surfaceVariant = Color(0xFF1B2A3D),
        text = Color.White,
        muted = Color(0xFF8EA6BD),
        isDark = true,
        scene = PlayerSkinScene.SKY,
    )

    PlayerSkin.MIDNIGHT_NEON -> PlayerSkinPalette(
        accent = Color(0xFFA855F7),
        onAccent = Color.White,
        accentSecondary = Color(0xFF22D3EE),
        background = Color(0xFF0D0619),
        surface = Color(0xFF170B2C),
        surfaceVariant = Color(0xFF241243),
        text = Color.White,
        muted = Color(0xFFA08FC7),
        isDark = true,
        scene = PlayerSkinScene.NIGHT_SKY,
    )

    PlayerSkin.AMOLED_BLACK -> PlayerSkinPalette(
        accent = Color.White,
        onAccent = Color.Black,
        accentSecondary = Color(0xFFD4D4D4),
        background = Color.Black,
        surface = Color(0xFF0A0A0A),
        surfaceVariant = Color(0xFF161616),
        text = Color.White,
        muted = Color(0xFF8A8A8A),
        isDark = true,
        scene = PlayerSkinScene.NONE,
    )

    PlayerSkin.OCEAN_GLASS -> PlayerSkinPalette(
        accent = Color(0xFF2DD4BF),
        onAccent = Color(0xFF03202B),
        accentSecondary = Color(0xFF38BDF8),
        background = Color(0xFF05303F),
        surface = Color(0xFF07455C),
        surfaceVariant = Color(0xFF0B556E),
        text = Color.White,
        muted = Color(0xFFA5D8E6),
        isDark = true,
        scene = PlayerSkinScene.OCEAN,
    )

    PlayerSkin.SUNSET_CINEMA -> PlayerSkinPalette(
        accent = Color(0xFFF59E0B),
        onAccent = Color(0xFF2A1408),
        accentSecondary = Color(0xFFF43F5E),
        background = Color(0xFF1A0E07),
        surface = Color(0xFF2A1408),
        surfaceVariant = Color(0xFF3F2010),
        text = Color(0xFFFFF7EC),
        muted = Color(0xFFD8B48F),
        isDark = true,
        scene = PlayerSkinScene.SUNSET,
    )

    PlayerSkin.EMERALD_PRO -> PlayerSkinPalette(
        accent = Color(0xFF10B981),
        onAccent = Color(0xFF04120C),
        accentSecondary = Color(0xFFA3E635),
        background = Color(0xFF04120C),
        surface = Color(0xFF07271A),
        surfaceVariant = Color(0xFF0B3524),
        text = Color.White,
        muted = Color(0xFF8FC7AB),
        isDark = true,
        scene = PlayerSkinScene.FOREST,
    )

    PlayerSkin.CHROME_LIGHT -> PlayerSkinPalette(
        accent = Color(0xFF2563EB),
        onAccent = Color.White,
        accentSecondary = Color(0xFF0891B2),
        background = Color(0xFFEEF1F6),
        surface = Color.White,
        surfaceVariant = Color(0xFFE2E8F0),
        text = Color(0xFF0F172A),
        muted = Color(0xFF64748B),
        isDark = false,
        scene = PlayerSkinScene.SKY_LIGHT,
    )

    PlayerSkin.ROSE_GOLD -> PlayerSkinPalette(
        accent = Color(0xFFD99A82),
        onAccent = Color(0xFF2A1220),
        accentSecondary = Color(0xFFF2C4CE),
        background = Color(0xFF170A12),
        surface = Color(0xFF2A1220),
        surfaceVariant = Color(0xFF3A1B2E),
        text = Color(0xFFFFF1E9),
        muted = Color(0xFFC9A294),
        isDark = true,
        scene = PlayerSkinScene.DUSK,
    )

    PlayerSkin.CYBER_GRID -> PlayerSkinPalette(
        accent = Color(0xFFA3E635),
        onAccent = Color(0xFF04150A),
        accentSecondary = Color(0xFF22D3EE),
        background = Color(0xFF04070D),
        surface = Color(0xFF0A1526),
        surfaceVariant = Color(0xFF0E1E36),
        text = Color(0xFFEAFcff),
        muted = Color(0xFF7D9CB3),
        isDark = true,
        scene = PlayerSkinScene.CYBER,
    )

    PlayerSkin.MONO_MINIMAL -> PlayerSkinPalette(
        accent = Color(0xFFFF453A),
        onAccent = Color.White,
        accentSecondary = Color(0xFFFF6961),
        background = Color(0xFF0A0A0B),
        surface = Color(0xFF131315),
        surfaceVariant = Color(0xFF1C1C1E),
        text = Color(0xFFF5F5F7),
        muted = Color(0xFF98989F),
        isDark = true,
        scene = PlayerSkinScene.NONE,
    )
}

val PlayerSkin.skinIsDark: Boolean
    get() = palette().isDark

fun PlayerSkin.skinColorScheme(): ColorScheme = palette().toColorScheme()

private fun PlayerSkinPalette.toColorScheme(): ColorScheme {
    val scheme = if (isDark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = surfaceVariant,
            onPrimaryContainer = text,
            secondary = accentSecondary,
            onSecondary = onAccent,
            secondaryContainer = surfaceVariant,
            onSecondaryContainer = text,
            tertiary = accentSecondary,
            onTertiary = onAccent,
            tertiaryContainer = surfaceVariant,
            onTertiaryContainer = text,
            background = background,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = muted,
            surfaceContainerLowest = background,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceVariant,
            surfaceContainerHighest = surfaceVariant,
            outline = muted.copy(alpha = 0.55f),
            outlineVariant = muted.copy(alpha = 0.3f),
            scrim = background,
            inverseSurface = text,
            inverseOnSurface = background,
            inversePrimary = accent,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = surfaceVariant,
            onPrimaryContainer = text,
            secondary = accentSecondary,
            onSecondary = onAccent,
            secondaryContainer = surfaceVariant,
            onSecondaryContainer = text,
            tertiary = accentSecondary,
            onTertiary = onAccent,
            tertiaryContainer = surfaceVariant,
            onTertiaryContainer = text,
            background = background,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = muted,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceVariant,
            surfaceContainerHighest = surfaceVariant,
            outline = muted.copy(alpha = 0.7f),
            outlineVariant = muted.copy(alpha = 0.4f),
            scrim = background,
            inverseSurface = text,
            inverseOnSurface = background,
            inversePrimary = accent,
        )
    }
    return scheme
}

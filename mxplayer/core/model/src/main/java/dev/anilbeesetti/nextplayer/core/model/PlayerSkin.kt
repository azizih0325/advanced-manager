package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

/**
 * Visual skins for the player surfaces (video player, music library and
 * now-playing screen, and the player settings pages). A null selection in
 * [PlayerPreferences.playerSkin] means "follow the app theme"; picking a
 * skin overrides the color scheme of the player surfaces only.
 */
@Serializable
enum class PlayerSkin {
    MX_CLASSIC,
    MIDNIGHT_NEON,
    AMOLED_BLACK,
    OCEAN_GLASS,
    SUNSET_CINEMA,
    EMERALD_PRO,
    CHROME_LIGHT,
    ROSE_GOLD,
    CYBER_GRID,
    MONO_MINIMAL,
}

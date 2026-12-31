package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

/**
 * Selectable player skins modeled on famous players:
 * MX Player Pro (video + music screens), Spotify, Poweramp, Samsung Music,
 * Apple Music, YouTube Music, VLC, AIMP, Music Player Pro, Auxio, Vinyl,
 * Metro, Retro and mpv-android.
 */
@Serializable
enum class PlayerSkin {
    MX_CLASSIC,
    MX_MUSIC,
    SPOTIFY,
    POWERAMP,
    SAMSUNG_MUSIC,
    APPLE_MUSIC,
    YT_MUSIC,
    VLC,
    AIMP,
    MUSIC_PLAYER_PRO,
    WINAMP,
    BLACKPLAYER,
    JETAUDIO,
    DEEZER,
    TIDAL,
    AUXIO,
    VINYL,
    METRO,
    RETRO,
    MPV,
}

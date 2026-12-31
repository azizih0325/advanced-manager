package dev.anilbeesetti.nextplayer.feature.player

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import dev.anilbeesetti.nextplayer.feature.player.service.PlayerService

/**
 * Invisible trampoline behind the media notification's tap target.
 *
 * The session activity is a single fixed PendingIntent, but the tap
 * should open whichever player is currently active: music playback
 * opens the music page with the now-playing sheet, video playback
 * opens the video player. PlayerService tracks the current item
 * kind in [PlayerService.activePlaybackIsMusic]; this activity just
 * forwards to the right place and finishes immediately.
 */
class MediaSessionTapRouterActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target =
            if (PlayerService.activePlaybackIsMusic) {
                Intent().apply {
                    component =
                        ComponentName(
                            this@MediaSessionTapRouterActivity,
                            "dev.anilbeesetti.nextplayer.MainActivity",
                        )
                    // Must match MainActivity.EXTRA_OPEN_NOW_PLAYING.
                    putExtra(
                        "dev.anilbeesetti.nextplayer.EXTRA_OPEN_NOW_PLAYING",
                        true,
                    )
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            } else {
                Intent(this, PlayerActivity::class.java)
            }
        startActivity(target)
        finish()
    }
}

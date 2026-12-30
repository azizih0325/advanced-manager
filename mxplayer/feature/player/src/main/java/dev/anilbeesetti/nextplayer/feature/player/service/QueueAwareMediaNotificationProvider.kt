package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.Context
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList

/**
 * Media3 notification provider that fixes two music-playback display issues:
 *
 * 1. Prev/Next order: the default PREVIOUS -> PLAY/PAUSE -> NEXT order is kept
 *    as-is. An earlier version swapped the two buttons for RTL panels, but on
 *    devices whose lock-screen panel renders slots positionally that made the
 *    "next" button issue seek-to-previous and restart the current song.
 *    Manual skip correctness is enforced in the player instead
 *    (SkipAwareForwardingPlayer in PlayerService).
 *
 * 2. Queue position: the notification text is computed from the live player queue
 *    ("Artist • 3/12") instead of trusting the possibly stale suffix baked into the
 *    current item's metadata at queue-build time.
 */
class QueueAwareMediaNotificationProvider(
    context: Context,
) : DefaultMediaNotificationProvider(context) {

    // Captured in getMediaButtons(), which Media3 always calls right before
    // getNotificationContentText() within the same createNotification() pass.
    private var lastPlayer: Player? = null

    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
        lastPlayer = session.player
        return super.getMediaButtons(
            session,
            playerCommands,
            mediaButtonPreferences,
            showPauseButton,
        )
    }

    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? {
        val artist = metadata.artist
        if (metadata.mediaType != MediaMetadata.MEDIA_TYPE_MUSIC) return artist
        val baseArtist = stripQueuePositionSuffix(artist = artist?.toString().orEmpty())
        val player = lastPlayer
        val suffix = if (player != null && player.mediaItemCount > 0) {
            " • ${player.currentMediaItemIndex + 1}/${player.mediaItemCount}"
        } else {
            ""
        }
        val text = (baseArtist + suffix).trim()
        return text.ifEmpty { artist }
    }

    private fun stripQueuePositionSuffix(artist: String): String =
        artist.replace(QUEUE_POSITION_SUFFIX_REGEX, "").trimEnd()

    private companion object {
        val QUEUE_POSITION_SUFFIX_REGEX = Regex("\\s*•\\s*\\d+/\\d+\\s*$")
    }
}

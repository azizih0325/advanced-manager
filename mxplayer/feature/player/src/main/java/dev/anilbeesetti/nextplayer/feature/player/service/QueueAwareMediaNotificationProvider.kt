package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.Context
import android.view.View
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList

/**
 * Media3 notification provider that fixes two music-playback display issues:
 *
 * 1. Prev/Next order: in RTL locales the system panels mirror the button row,
 *    so the default PREVIOUS -> PLAY/PAUSE -> NEXT list renders visually as
 *    NEXT -> PLAY/PAUSE -> PREVIOUS and taps feel reversed. When the layout
 *    direction is RTL the two end buttons swap positions in the list; each
 *    button keeps its own icon + command pairing, so function always follows
 *    the icon and only the visual order is corrected for the mirrored panel.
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

    private val appContext: Context = context.applicationContext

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
        val buttons = super.getMediaButtons(
            session,
            playerCommands,
            mediaButtonPreferences,
            showPauseButton,
        )
        if (appContext.resources.configuration.layoutDirection != View.LAYOUT_DIRECTION_RTL) {
            return buttons
        }
        val previousIndex = buttons.indexOfFirst { button ->
            button.playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ||
                button.playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS
        }
        val nextIndex = buttons.indexOfFirst { button ->
            button.playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                button.playerCommand == Player.COMMAND_SEEK_TO_NEXT
        }
        if (previousIndex < 0 || nextIndex < 0 || previousIndex == nextIndex) {
            return buttons
        }
        val reordered = buttons.toMutableList()
        val previousButton = reordered[previousIndex]
        reordered[previousIndex] = reordered[nextIndex]
        reordered[nextIndex] = previousButton
        return ImmutableList.copyOf(reordered)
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

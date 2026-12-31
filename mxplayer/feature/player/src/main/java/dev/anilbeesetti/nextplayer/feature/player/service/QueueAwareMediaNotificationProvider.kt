package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.Context
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import dev.anilbeesetti.nextplayer.core.common.Logger

/**
 * Media3 notification provider that fixes two music-playback display issues:
 *
 * 1. Prev/Next order: stock PREVIOUS -> PLAY/PAUSE -> NEXT for the
 *    notification (its row is not mirrored). The Android 13+ lock-screen
 *    player mirrors its row in RTL, so PlayerService claims the
 *    back/forward media-button slots with swapped commands; this
 *    provider swaps them back so the notification stays correct.
 *    (Swapping only here inverted the notification on device.)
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
        val previousIndex = buttons.indexOfFirst { button ->
            button.playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ||
                button.playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS
        }
        val nextIndex = buttons.indexOfFirst { button ->
            button.playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                button.playerCommand == Player.COMMAND_SEEK_TO_NEXT
        }
        val ordered =
            if (previousIndex >= 0 && nextIndex >= 0 && nextIndex < previousIndex) {
                buttons.toMutableList().also { reordered ->
                    val previousButton = reordered[previousIndex]
                    reordered[previousIndex] = reordered[nextIndex]
                    reordered[nextIndex] = previousButton
                }
            } else {
                buttons
            }
        Logger.logInfo(
            "MediaButtons",
            "notification buttons=${ordered.map { it.playerCommand }} " +
                "layoutDir=${appContext.resources.configuration.layoutDirection}",
        )
        return ImmutableList.copyOf(ordered)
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

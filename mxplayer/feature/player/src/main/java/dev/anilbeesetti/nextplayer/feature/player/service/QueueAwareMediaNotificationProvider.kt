package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.Context
import android.os.Build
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
 * 1. Prev/Next order: on Android 12+ the lock-screen/QS media panel is rendered by
 *    SystemUI (or the OEM skin) inside an RTL-aware container, so in RTL locales the
 *    default PREVIOUS -> PLAY/PAUSE -> NEXT order appears mirrored. Swapping the
 *    previous/next buttons in the list makes them land on the correct sides again.
 *    Android 11 and older use the framework media notification template, which forces
 *    LTR for the actions container, so the order is intentionally left untouched there.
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
        val buttons = super.getMediaButtons(
            session,
            playerCommands,
            mediaButtonPreferences,
            showPauseButton,
        )
        lastPlayer = session.player
        if (!shouldSwapPrevNextForRtlPanel()) return buttons
        val previousIndex = buttons.indexOfFirst {
            it.playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        }
        val nextIndex = buttons.indexOfFirst {
            it.playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
        }
        if (previousIndex < 0 || nextIndex < 0) return buttons
        val swapped = buttons.toMutableList()
        swapped[previousIndex] = buttons[nextIndex]
        swapped[nextIndex] = buttons[previousIndex]
        return ImmutableList.copyOf(swapped)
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

    private fun shouldSwapPrevNextForRtlPanel(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return appContext.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    }

    private fun stripQueuePositionSuffix(artist: String): String =
        artist.replace(QUEUE_POSITION_SUFFIX_REGEX, "").trimEnd()

    private companion object {
        val QUEUE_POSITION_SUFFIX_REGEX = Regex("\\s*•\\s*\\d+/\\d+\\s*$")
    }
}

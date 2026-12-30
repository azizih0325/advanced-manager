package dev.anilbeesetti.nextplayer.feature.player.buttons

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.feature.player.LocalControlsVisibilityState

@OptIn(UnstableApi::class)
internal fun stepPlayerFrame(player: Player?, direction: Int) {
    val exoPlayer = player as? ExoPlayer ?: return
    exoPlayer.pause()
    val frameRate = exoPlayer.videoFormat?.frameRate ?: 0f
    val stepMs = if (frameRate > 0f) {
        (1_000f / frameRate).toLong().coerceAtLeast(1L)
    } else {
        34L
    }
    val duration = exoPlayer.duration
    val target = (exoPlayer.currentPosition + stepMs * direction).coerceAtLeast(0L)
    exoPlayer.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
}

@OptIn(UnstableApi::class)
@Composable
internal fun PreviousFrameButton(modifier: Modifier = Modifier, player: Player?) {
    val controlsVisibilityState = LocalControlsVisibilityState.current
    val enabled = (player as? ExoPlayer)?.videoFormat != null

    PlayerButton(
        modifier = modifier.size(48.dp),
        enabled = enabled,
        onClick = {
            stepPlayerFrame(player = player, direction = -1)
            controlsVisibilityState?.showControls()
        },
    ) {
        Icon(
            painter = painterResource(coreUiR.drawable.ic_skip_prev),
            contentDescription = stringResource(coreUiR.string.previous_frame),
            modifier = Modifier.size(28.dp),
        )
    }
}

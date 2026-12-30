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
@Composable
internal fun NextFrameButton(modifier: Modifier = Modifier, player: Player?) {
    val controlsVisibilityState = LocalControlsVisibilityState.current
    val enabled = (player as? ExoPlayer)?.videoFormat != null

    PlayerButton(
        modifier = modifier.size(48.dp),
        enabled = enabled,
        onClick = {
            stepPlayerFrame(player = player, direction = 1)
            controlsVisibilityState?.showControls()
        },
    ) {
        Icon(
            painter = painterResource(coreUiR.drawable.ic_skip_next),
            contentDescription = stringResource(coreUiR.string.next_frame),
            modifier = Modifier.size(28.dp),
        )
    }
}

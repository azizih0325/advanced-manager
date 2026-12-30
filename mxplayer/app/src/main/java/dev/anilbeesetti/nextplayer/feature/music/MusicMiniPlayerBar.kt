package dev.anilbeesetti.nextplayer.feature.music

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Dialog
import dev.anilbeesetti.nextplayer.core.model.AudioFxEffect
import dev.anilbeesetti.nextplayer.core.model.AudioFxState
import dev.anilbeesetti.nextplayer.core.model.AudioPlaylistSummary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.audiofx.Visualizer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import dev.anilbeesetti.nextplayer.core.common.Utils
import dev.anilbeesetti.nextplayer.core.data.repository.MusicPlaybackState
import dev.anilbeesetti.nextplayer.core.model.AudioRepeatMode
import dev.anilbeesetti.nextplayer.core.model.AudioTrack
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.SleepTimerMode
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.MxAmoledBlack
import dev.anilbeesetti.nextplayer.core.ui.theme.MxCardSurface
import dev.anilbeesetti.nextplayer.core.ui.theme.MxElevatedCard
import dev.anilbeesetti.nextplayer.core.ui.theme.MxMutedText
import dev.anilbeesetti.nextplayer.core.ui.theme.MxRedBadge
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicMiniPlayerBar(
    playbackState: MusicPlaybackState,
    favoriteUris: Set<String> = emptySet(),
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit = {},
    onCycleRepeatMode: () -> Unit = {},
    onSelectSleepTimer: (SleepTimerMode) -> Unit = {},
    onToggleFavorite: (String) -> Unit = {},
    onJumpToQueueIndex: (Int) -> Unit = {},
    onRemoveFromQueue: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onStop: () -> Unit,
    audioFxState: AudioFxState = AudioFxState(),
    playlists: List<AudioPlaylistSummary> = emptyList(),
    onUpdateAudioFx: (AudioFxState) -> Unit = {},
    onSetVolumeBoost: (Int) -> Unit = {},
    onAddToPlaylist: (Long, String) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, String) -> Unit = { _, _ -> },
    onDeleteTrack: (AudioTrack) -> Unit = {},
    onHideTrack: (AudioTrack) -> Unit = {},
    onPlayTracks: (List<AudioTrack>) -> Unit = {},
    onLoadCollectionTracks: suspend (AudioTrack, Boolean) -> List<AudioTrack> =
        { _, _ -> emptyList() },
    audioSessionId: Int = -1,
    playerPreferences: PlayerPreferences = PlayerPreferences(),
    onUpdatePlayerPreferences: ((PlayerPreferences) -> PlayerPreferences) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showNowPlayingSheet by rememberSaveable { mutableStateOf(false) }
    var showSleepTimerSheet by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showFxSheet by rememberSaveable { mutableStateOf(false) }
    var showSoundSheet by rememberSaveable { mutableStateOf(false) }
    var showArtworkDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var showAddPlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var collectionByAlbum by rememberSaveable { mutableStateOf(true) }
    var showCollectionDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    // The music playback UI always uses a left-to-right layout, including
    // when the app locale is right-to-left (e.g. Persian).
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Ltr,
    ) {

    AnimatedVisibility(
        visible = playbackState.shouldShowMiniPlayer,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
        modifier = modifier,
    ) {
        val track = playbackState.currentTrack ?: return@AnimatedVisibility
        val progress = remember(
            playbackState.currentPositionMs,
            playbackState.durationMs,
        ) {
            if (playbackState.durationMs > 0L) {
                (playbackState.currentPositionMs.toFloat() / playbackState.durationMs.toFloat())
                    .coerceIn(
                        0f,
                        1f,
                    )
            } else {
                0f
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable { showNowPlayingSheet = true },
            shape = RoundedCornerShape(16.dp),
            color = MxElevatedCard,
            tonalElevation = 4.dp,
            shadowElevation = 8.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MxCardSurface,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 10.dp,
                            vertical = 8.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AudioArtworkThumbnail(
                        artworkUri = track.albumArtUriString,
                        isPlayingTrack = false,
                        modifier = Modifier.size(42.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artist.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MxMutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) {
                                NextIcons.Pause
                            } else {
                                NextIcons.Play
                            },
                            contentDescription = stringResource(R.string.play_pause),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = onSkipNext,
                        enabled = playbackState.hasNextTrack,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = NextIcons.SkipNext,
                            contentDescription = stringResource(R.string.next_track),
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = NextIcons.Close,
                            contentDescription = stringResource(R.string.close_player),
                            tint = MxMutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    if (showNowPlayingSheet && playbackState.currentTrack != null) {
        val track = playbackState.currentTrack ?: return@CompositionLocalProvider
        val isFavorite = track.uriString in favoriteUris
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val extractedAccentColors = rememberArtworkAccentColors(artUri = track.albumArtUriString)
        val accentColors = if (playerPreferences.nowPlayingDynamicAccentColorsEnabled) {
            extractedAccentColors
        } else {
            MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.secondary
        }
        var lyrics by remember(track.uriString, playerPreferences.nowPlayingLyricsEnabled) {
            mutableStateOf(emptyList<LyricLine>())
        }
        LaunchedEffect(track.uriString, playerPreferences.nowPlayingLyricsEnabled) {
            lyrics = if (playerPreferences.nowPlayingLyricsEnabled) {
                loadLyrics(
                    context = context,
                    track = track,
                    onlineEnabled = playerPreferences.onlineLyricsEnabled,
                )
            } else {
                emptyList()
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showNowPlayingSheet = false },
            sheetState = sheetState,
            containerColor = MxAmoledBlack,
            dragHandle = null,
            modifier = Modifier.fillMaxHeight(),
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            NowPlayingBackdrop(
                artUri = track.albumArtUriString,
                accent = accentColors.first,
                accentSecondary = accentColors.second,
                enabled = playerPreferences.nowPlayingBlurredBackdropEnabled,
                cinematicZoomEnabled = playerPreferences.nowPlayingBackdropZoomEnabled,
            )
            if (playerPreferences.nowPlayingAnimatedGradientEnabled) {
                AnimatedColorWash(
                    accent = accentColors.first,
                    accentSecondary = accentColors.second,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (playerPreferences.nowPlayingFloatingParticlesEnabled) {
                FloatingLightParticles(
                    accent = accentColors.first,
                    accentSecondary = accentColors.second,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(top = 16.dp)
                    .padding(bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Spacer(modifier = Modifier.size(48.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.now_playing),
                            style = MaterialTheme.typography.labelLarge,
                            color = MxMutedText,
                        )
                        if (playbackState.sleepTimerMode != SleepTimerMode.OFF) {
                            val badgeLabel =
                                if (playbackState.sleepTimerMode == SleepTimerMode.END_OF_TRACK) {
                                    stringResource(R.string.sleep_timer_end_of_track)
                                } else {
                                    stringResource(
                                        R.string.sleep_timer_remaining,
                                        Utils.formatDurationMillis(
                                            playbackState.sleepTimerRemainingMs,
                                        ),
                                    )
                                }
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = NextIcons.MoreVert,
                                contentDescription = stringResource(R.string.more),
                                tint = Color.White,
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.view_artwork)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.Image,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showArtworkDialog = true
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.now_playing_effects)) },
                                onClick = {},
                                enabled = false,
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_blurred_background),
                                icon = NextIcons.Background,
                                selected = playerPreferences.nowPlayingBlurredBackdropEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingBlurredBackdropEnabled =
                                                !preferences.nowPlayingBlurredBackdropEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_vinyl_artwork),
                                icon = NextIcons.Album,
                                selected = playerPreferences.nowPlayingVinylArtworkEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingVinylArtworkEnabled =
                                                !preferences.nowPlayingVinylArtworkEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_live_visualizer),
                                icon = NextIcons.GraphicEq,
                                selected = playerPreferences.nowPlayingVisualizerEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingVisualizerEnabled =
                                                !preferences.nowPlayingVisualizerEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_pulse_rings),
                                icon = NextIcons.Focus,
                                selected = playerPreferences.nowPlayingPulseRingsEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingPulseRingsEnabled =
                                                !preferences.nowPlayingPulseRingsEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_queue_lines),
                                icon = NextIcons.QueueMusic,
                                selected = playerPreferences.nowPlayingQueueLinesEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingQueueLinesEnabled =
                                                !preferences.nowPlayingQueueLinesEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_dynamic_colors),
                                icon = NextIcons.Appearance,
                                selected = playerPreferences.nowPlayingDynamicAccentColorsEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingDynamicAccentColorsEnabled =
                                                !preferences.nowPlayingDynamicAccentColorsEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_glass_controls),
                                icon = NextIcons.Style,
                                selected = playerPreferences.nowPlayingGlassControlsEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingGlassControlsEnabled =
                                                !preferences.nowPlayingGlassControlsEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_live_waveform),
                                icon = NextIcons.Audio,
                                selected = playerPreferences.nowPlayingWaveformEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingWaveformEnabled =
                                                !preferences.nowPlayingWaveformEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_artwork_breathing),
                                icon = NextIcons.Player,
                                selected = playerPreferences.nowPlayingArtworkBreathingEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingArtworkBreathingEnabled =
                                                !preferences.nowPlayingArtworkBreathingEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_backdrop_zoom),
                                icon = NextIcons.Frame,
                                selected = playerPreferences.nowPlayingBackdropZoomEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingBackdropZoomEnabled =
                                                !preferences.nowPlayingBackdropZoomEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_animated_gradient),
                                icon = NextIcons.Contrast,
                                selected = playerPreferences.nowPlayingAnimatedGradientEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingAnimatedGradientEnabled =
                                                !preferences.nowPlayingAnimatedGradientEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_floating_particles),
                                icon = NextIcons.Brightness,
                                selected = playerPreferences.nowPlayingFloatingParticlesEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingFloatingParticlesEnabled =
                                                !preferences.nowPlayingFloatingParticlesEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_artwork_reflection),
                                icon = NextIcons.Reorder,
                                selected = playerPreferences.nowPlayingArtworkReflectionEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingArtworkReflectionEnabled =
                                                !preferences.nowPlayingArtworkReflectionEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_artwork_glow),
                                icon = NextIcons.FlashlightOn,
                                selected = playerPreferences.nowPlayingArtworkGlowEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingArtworkGlowEnabled =
                                                !preferences.nowPlayingArtworkGlowEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_cover_light_sweep),
                                icon = NextIcons.Appearance,
                                selected = playerPreferences.nowPlayingCoverLightSweepEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingCoverLightSweepEnabled =
                                                !preferences.nowPlayingCoverLightSweepEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_title_glow),
                                icon = NextIcons.Title,
                                selected = playerPreferences.nowPlayingTitleGlowEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingTitleGlowEnabled =
                                                !preferences.nowPlayingTitleGlowEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_artwork_transition),
                                icon = NextIcons.SwapHoriz,
                                selected = playerPreferences.nowPlayingTrackTransitionEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingTrackTransitionEnabled =
                                                !preferences.nowPlayingTrackTransitionEnabled,
                                        )
                                    }
                                },
                            )
                            NowPlayingEffectMenuItem(
                                text = stringResource(R.string.now_playing_lyrics),
                                icon = NextIcons.Caption,
                                selected = playerPreferences.nowPlayingLyricsEnabled,
                                onClick = {
                                    onUpdatePlayerPreferences { preferences ->
                                        preferences.copy(
                                            nowPlayingLyricsEnabled =
                                                !preferences.nowPlayingLyricsEnabled,
                                        )
                                    }
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.album)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.Album,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    collectionByAlbum = true
                                    showCollectionDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.artist)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.MusicNote,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    collectionByAlbum = false
                                    showCollectionDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.add_to_playlist)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.PlaylistAdd,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showAddPlaylistSheet = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.share)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.Share,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    shareAudioTrack(context = context, track = track)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.set_as_ringtone)) },
                                onClick = {
                                    showMenu = false
                                    when (setAsRingtone(context = context, track = track)) {
                                        RINGTONE_RESULT_SET -> Toast.makeText(
                                            context,
                                            R.string.ringtone_set,
                                            Toast.LENGTH_SHORT,
                                        ).show()

                                        RINGTONE_RESULT_PERMISSION -> Toast.makeText(
                                            context,
                                            R.string.ringtone_permission_needed,
                                            Toast.LENGTH_LONG,
                                        ).show()

                                        else -> Unit
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.hide)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.HideSource,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onHideTrack(track)
                                    showNowPlayingSheet = false
                                    Toast.makeText(
                                        context,
                                        R.string.moved_to_private_folder,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = NextIcons.Delete,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showDeleteConfirm = true
                                },
                            )
                        }
                    }
                }

                val vinylMode = playerPreferences.nowPlayingVinylArtworkEnabled
                val vinylRotation = remember { Animatable(0f) }
                LaunchedEffect(playbackState.isPlaying) {
                    if (playbackState.isPlaying) {
                        vinylRotation.animateTo(
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 14_000, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart,
                            ),
                        )
                    } else {
                        vinylRotation.stop()
                    }
                }
                val artworkBreathingTransition =
                    rememberInfiniteTransition(label = "nowPlayingArtworkBreathing")
                val artworkBreathingScale by artworkBreathingTransition.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.045f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 3_600, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "artworkBreathingScale",
                )
                val artworkEnterScale = remember { Animatable(1f) }
                LaunchedEffect(
                    track.uriString,
                    playerPreferences.nowPlayingTrackTransitionEnabled,
                ) {
                    if (playerPreferences.nowPlayingTrackTransitionEnabled) {
                        artworkEnterScale.snapTo(0.92f)
                        artworkEnterScale.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = 420,
                                easing = FastOutSlowInEasing,
                            ),
                        )
                    } else {
                        artworkEnterScale.snapTo(1f)
                    }
                }
                val effectiveArtworkScale = artworkEnterScale.value *
                    if (playerPreferences.nowPlayingArtworkBreathingEnabled &&
                        playbackState.isPlaying
                    ) {
                        artworkBreathingScale
                    } else {
                        1f
                    }
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (playbackState.isPlaying &&
                        playerPreferences.nowPlayingPulseRingsEnabled
                    ) {
                        PulseRings(
                            modifier = Modifier.size(252.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(236.dp)
                            .scale(effectiveArtworkScale)
                            .then(
                                if (playerPreferences.nowPlayingArtworkGlowEnabled) {
                                    Modifier.shadow(
                                        elevation = 22.dp,
                                        shape = if (vinylMode) {
                                            CircleShape
                                        } else {
                                            RoundedCornerShape(24.dp)
                                        },
                                        spotColor = accentColors.first,
                                        ambientColor = accentColors.first,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clip(if (vinylMode) CircleShape else RoundedCornerShape(24.dp))
                            .background(MxCardSurface)
                            .clickable {
                                onUpdatePlayerPreferences { preferences ->
                                    preferences.copy(
                                        nowPlayingVinylArtworkEnabled =
                                            !preferences.nowPlayingVinylArtworkEnabled,
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = NextIcons.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(92.dp),
                        )
                        if (track.albumArtUriString.isNotBlank()) {
                            if (vinylMode) {
                                AsyncImage(
                                    model = track.albumArtUriString,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .rotate(vinylRotation.value),
                                )
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    var radius = size.minDimension / 2f - 5f
                                    while (radius > size.minDimension * 0.2f) {
                                        drawCircle(
                                            color = Color.White.copy(alpha = 0.08f),
                                            radius = radius,
                                            center = center,
                                            style = Stroke(width = 1.2f),
                                        )
                                        radius -= 7f
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.85f))
                                        .border(2.dp, Color.White.copy(alpha = 0.65f), CircleShape),
                                )
                            } else {
                                AsyncImage(
                                    model = track.albumArtUriString,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        if (playerPreferences.nowPlayingCoverLightSweepEnabled &&
                            track.albumArtUriString.isNotBlank()
                        ) {
                            CoverLightSweep(modifier = Modifier.fillMaxSize())
                        }
                    }
                }

                if (playerPreferences.nowPlayingArtworkReflectionEnabled &&
                    track.albumArtUriString.isNotBlank()
                ) {
                    Box(
                        modifier = Modifier
                            .width(236.dp)
                            .height(52.dp)
                            .offset(y = (-14).dp)
                            .clip(
                                RoundedCornerShape(
                                    bottomStart = 24.dp,
                                    bottomEnd = 24.dp,
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = track.albumArtUriString,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(scaleX = 1f, scaleY = -1f),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.35f),
                                            MxAmoledBlack,
                                        ),
                                    ),
                                ),
                        )
                    }
                }

                if (playerPreferences.nowPlayingVisualizerEnabled ||
                    playerPreferences.nowPlayingWaveformEnabled
                ) {
                    LiveSpectrumVisualizer(
                        audioSessionId = audioSessionId,
                        isPlaying = playbackState.isPlaying,
                        accent = accentColors.first,
                        accentSecondary = accentColors.second,
                        showBars = playerPreferences.nowPlayingVisualizerEnabled,
                        showWaveform = playerPreferences.nowPlayingWaveformEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 10.dp),
                    )
                }

                if (playerPreferences.nowPlayingLyricsEnabled && lyrics.isNotEmpty()) {
                    val lyricIndex = lyrics.indexAt(playbackState.currentPositionMs)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (lyricIndex in lyrics.indices) {
                            Text(
                                text = lyrics[lyricIndex].text,
                                color = accentColors.first,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (lyricIndex + 1 in lyrics.indices) {
                            Text(
                                text = lyrics[lyricIndex + 1].text,
                                color = Color.White.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (playbackState.queue.size > 1 && playbackState.currentIndex >= 0 &&
                    playerPreferences.nowPlayingQueueLinesEnabled
                ) {
                    val queueTracks = playbackState.queue
                    val queueIndex = playbackState.currentIndex
                    Text(
                        text = queueTracks[
                            (queueIndex - 1 + queueTracks.size) % queueTracks.size
                        ].title,
                        color = Color.White.copy(alpha = 0.35f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleLarge.copy(
                                shadow = if (playerPreferences.nowPlayingTitleGlowEnabled) {
                                    Shadow(
                                        color = accentColors.first.copy(alpha = 0.55f),
                                        offset = Offset.Zero,
                                        blurRadius = 18f,
                                    )
                                } else {
                                    null
                                },
                            ),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val positionText = if (playbackState.queue.isNotEmpty() &&
                            playbackState.currentIndex >= 0
                        ) {
                            "${playbackState.currentIndex + 1}/${playbackState.queue.size}"
                        } else {
                            null
                        }
                        val artistAlbum = listOfNotNull(
                            track.artist.takeIf { it.isNotBlank() },
                            track.album.takeIf { it.isNotBlank() },
                            positionText,
                        ).joinToString(separator = " • ")
                        Text(
                            text = artistAlbum.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MxMutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { onToggleFavorite(track.uriString) }) {
                        Icon(
                            imageVector = if (isFavorite) {
                                NextIcons.Favorite
                            } else {
                                NextIcons.FavoriteBorder
                            },
                            contentDescription = stringResource(
                                if (isFavorite) R.string.unfavorite else R.string.favorite,
                            ),
                            tint = if (isFavorite) MxRedBadge else Color.White,
                        )
                    }
                }

                if (playbackState.queue.size > 1 && playbackState.currentIndex >= 0 &&
                    playerPreferences.nowPlayingQueueLinesEnabled
                ) {
                    val queueTracks = playbackState.queue
                    val queueIndex = playbackState.currentIndex
                    Text(
                        text = queueTracks[(queueIndex + 1) % queueTracks.size].title,
                        color = Color.White.copy(alpha = 0.35f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val durationMs = playbackState.durationMs.coerceAtLeast(1L)
                var isDragging by remember { mutableStateOf(false) }
                var sliderPosition by remember(track.uriString) {
                    mutableStateOf(playbackState.currentPositionMs.toFloat())
                }
                LaunchedEffect(
                    playbackState.currentPositionMs,
                    isDragging,
                ) {
                    if (!isDragging) {
                        sliderPosition = playbackState.currentPositionMs.toFloat()
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = sliderPosition.coerceIn(
                            0f,
                            durationMs.toFloat(),
                        ),
                        onValueChange = {
                            isDragging = true
                            sliderPosition = it
                        },
                        onValueChangeFinished = {
                            isDragging = false
                            onSeekTo(sliderPosition.toLong())
                        },
                        valueRange = 0f..durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = accentColors.first,
                            activeTrackColor = accentColors.first,
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = Utils.formatDurationMillis(sliderPosition.toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MxMutedText,
                        )
                        Text(
                            text = Utils.formatDurationMillis(playbackState.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MxMutedText,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (playerPreferences.nowPlayingGlassControlsEnabled) {
                                Modifier
                                    .clip(RoundedCornerShape(28.dp))
                                    .background(Color.White.copy(alpha = 0.07f))
                                    .border(
                                        1.dp,
                                        Color.White.copy(alpha = 0.12f),
                                        RoundedCornerShape(28.dp),
                                    )
                            } else {
                                Modifier
                            },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    IconButton(
                        onClick = onToggleShuffle,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            imageVector = NextIcons.Shuffle,
                            contentDescription = stringResource(R.string.shuffle),
                            tint = if (playbackState.shuffleEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MxMutedText
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = NextIcons.SkipPrevious,
                            contentDescription = stringResource(R.string.previous_track),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(66.dp)
                            .shadow(
                                elevation = 20.dp,
                                shape = CircleShape,
                                spotColor = accentColors.first,
                                ambientColor = accentColors.first,
                            ),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = accentColors.first,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) {
                                NextIcons.Pause
                            } else {
                                NextIcons.Play
                            },
                            contentDescription = stringResource(R.string.play_pause),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    IconButton(
                        onClick = onSkipNext,
                        enabled = playbackState.hasNextTrack,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = NextIcons.SkipNext,
                            contentDescription = stringResource(R.string.next_track),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(
                        onClick = onCycleRepeatMode,
                        modifier = Modifier.size(44.dp),
                    ) {
                        val repeatIcon = if (playbackState.repeatMode == AudioRepeatMode.ONE) {
                            NextIcons.RepeatOne
                        } else {
                            NextIcons.Repeat
                        }
                        val repeatDesc = when (playbackState.repeatMode) {
                            AudioRepeatMode.OFF -> R.string.repeat_off
                            AudioRepeatMode.ALL -> R.string.repeat_all
                            AudioRepeatMode.ONE -> R.string.repeat_one
                        }
                        Icon(
                            imageVector = repeatIcon,
                            contentDescription = stringResource(repeatDesc),
                            tint = if (playbackState.repeatMode != AudioRepeatMode.OFF) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MxMutedText
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                val audioManager = remember {
                    context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                }
                val maxVolume = remember {
                    audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                }
                var volumeLevel by remember {
                    mutableStateOf(
                        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat(),
                    )
                }
                var showVerticalVolume by remember { mutableStateOf(false) }
                LaunchedEffect(showVerticalVolume, volumeLevel) {
                    if (showVerticalVolume) {
                        delay(2_600)
                        showVerticalVolume = false
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = { showVerticalVolume = !showVerticalVolume }) {
                        Icon(
                            imageVector = NextIcons.VolumeUp,
                            contentDescription = stringResource(R.string.volume),
                            tint = if (showVerticalVolume) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.volume),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                    )
                    if (showVerticalVolume) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier.size(width = 52.dp, height = 176.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Slider(
                                    value = volumeLevel,
                                    onValueChange = { newVolume ->
                                        volumeLevel = newVolume
                                        audioManager.setStreamVolume(
                                            AudioManager.STREAM_MUSIC,
                                            newVolume.toInt(),
                                            0,
                                        )
                                    },
                                    valueRange = 0f..maxVolume.toFloat().coerceAtLeast(1f),
                                    modifier = Modifier
                                        .width(176.dp)
                                        .rotate(-90f),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    NowPlayingActionButton(
                        icon = NextIcons.QueueMusic,
                        label = stringResource(R.string.queue),
                        onClick = { showQueueSheet = true },
                    )
                    NowPlayingActionButton(
                        icon = NextIcons.GraphicEq,
                        label = stringResource(R.string.equalizer),
                        onClick = { showFxSheet = true },
                    )
                    NowPlayingActionButton(
                        icon = NextIcons.VolumeUp,
                        label = stringResource(R.string.sound_settings),
                        onClick = { showSoundSheet = true },
                    )
                    NowPlayingActionButton(
                        icon = NextIcons.Bedtime,
                        label = stringResource(R.string.sleep_timer),
                        tint = if (playbackState.sleepTimerMode != SleepTimerMode.OFF) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White
                        },
                        onClick = { showSleepTimerSheet = true },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
          }
        }
    }

    if (showSleepTimerSheet) {
        SleepTimerBottomSheet(
            selectedMode = playbackState.sleepTimerMode,
            onSelectMode = { mode ->
                onSelectSleepTimer(mode)
                showSleepTimerSheet = false
            },
            onDismiss = { showSleepTimerSheet = false },
        )
    }

    if (showQueueSheet) {
        MusicQueueBottomSheet(
            queue = playbackState.queue,
            currentIndex = playbackState.currentIndex,
            onTrackClick = onJumpToQueueIndex,
            onRemoveTrack = onRemoveFromQueue,
            onMoveTrack = onMoveQueueItem,
            onDismiss = { showQueueSheet = false },
        )
    }

    if (showFxSheet) {
        MusicAudioFxBottomSheet(
            audioFxState = audioFxState,
            onUpdate = onUpdateAudioFx,
            onDismiss = { showFxSheet = false },
        )
    }

    if (showSoundSheet) {
        MusicSoundSettingsBottomSheet(
            audioFxState = audioFxState,
            onUpdate = onUpdateAudioFx,
            onSetVolumeBoost = onSetVolumeBoost,
            onDismiss = { showSoundSheet = false },
        )
    }

    val dialogTrack = playbackState.currentTrack

    if (showArtworkDialog && dialogTrack != null) {
        MusicArtworkDialog(
            track = dialogTrack,
            onDismiss = { showArtworkDialog = false },
        )
    }

    if (showDeleteConfirm && dialogTrack != null) {
        DeleteTracksDialog(
            count = 1,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteTrack(dialogTrack)
                showNowPlayingSheet = false
                Toast.makeText(
                    context,
                    R.string.track_deleted,
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    if (showAddPlaylistSheet && dialogTrack != null) {
        AddToPlaylistBottomSheet(
            playlists = playlists,
            onSelectPlaylist = { playlistId ->
                onAddToPlaylist(playlistId, dialogTrack.uriString)
                showAddPlaylistSheet = false
                Toast.makeText(
                    context,
                    context.resources.getQuantityString(
                        R.plurals.added_tracks_to_playlist,
                        1,
                        1,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onCreateNewClick = {
                showAddPlaylistSheet = false
                showCreatePlaylistDialog = true
            },
            onDismiss = { showAddPlaylistSheet = false },
        )
    }

    if (showCreatePlaylistDialog && dialogTrack != null) {
        PlaylistNameDialog(
            title = stringResource(R.string.create_playlist),
            confirmLabel = stringResource(R.string.create_playlist),
            onConfirm = { name ->
                onCreatePlaylist(name, dialogTrack.uriString)
                showCreatePlaylistDialog = false
                Toast.makeText(
                    context,
                    context.resources.getQuantityString(
                        R.plurals.added_tracks_to_playlist,
                        1,
                        1,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }

    if (showCollectionDialog && dialogTrack != null) {
        MusicCollectionDialog(
            track = dialogTrack,
            byAlbum = collectionByAlbum,
            onLoadTracks = onLoadCollectionTracks,
            onPlayTracks = { tracks ->
                onPlayTracks(tracks)
                showCollectionDialog = false
                showNowPlayingSheet = false
            },
            onDismiss = { showCollectionDialog = false },
        )
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerBottomSheet(
    selectedMode: SleepTimerMode,
    onSelectMode: (SleepTimerMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = remember {
        listOf(
            SleepTimerMode.OFF to R.string.sleep_timer_off,
            SleepTimerMode.MINUTES_15 to R.string.sleep_timer_15_min,
            SleepTimerMode.MINUTES_30 to R.string.sleep_timer_30_min,
            SleepTimerMode.MINUTES_45 to R.string.sleep_timer_45_min,
            SleepTimerMode.MINUTES_60 to R.string.sleep_timer_60_min,
            SleepTimerMode.END_OF_TRACK to R.string.sleep_timer_end_of_track,
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MxCardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.sleep_timer),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(
                    horizontal = 20.dp,
                    vertical = 8.dp,
                ),
            )
            HorizontalDivider(color = MxElevatedCard)
            options.forEach { (mode, labelRes) ->
                val isSelected = mode == selectedMode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectMode(mode) }
                        .padding(
                            horizontal = 20.dp,
                            vertical = 14.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = NextIcons.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicQueueBottomSheet(
    queue: List<AudioTrack>,
    currentIndex: Int,
    onTrackClick: (Int) -> Unit,
    onRemoveTrack: (Int) -> Unit,
    onMoveTrack: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lazyListState = rememberLazyListState()
    val hapticFeedback = LocalHapticFeedback.current
    val reorderableState =
        rememberReorderableLazyListState(lazyListState = lazyListState) { from, to ->
            onMoveTrack(
                from.index,
                to.index,
            )
            hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }

    LaunchedEffect(Unit) {
        if (currentIndex in queue.indices) {
            lazyListState.scrollToItem(currentIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MxAmoledBlack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = 20.dp,
                        vertical = 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.up_next),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.tracks_count,
                        queue.size,
                        queue.size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MxMutedText,
                )
            }
            HorizontalDivider(color = MxElevatedCard)

            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = 12.dp,
                    vertical = 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(
                    items = queue,
                    key = { _, track -> track.uriString },
                ) { index, track ->
                    ReorderableItem(
                        state = reorderableState,
                        key = track.uriString,
                    ) {
                        QueueTrackRow(
                            track = track,
                            isCurrent = index == currentIndex,
                            onClick = { onTrackClick(index) },
                            onRemove = { onRemoveTrack(index) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReorderableCollectionItemScope.QueueTrackRow(
    track: AudioTrack,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onRemove()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MxRedBadge.copy(alpha = 0.25f))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = NextIcons.Delete,
                    contentDescription = stringResource(R.string.remove_from_queue),
                    tint = MxRedBadge,
                )
            }
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isCurrent) MxElevatedCard else MxCardSurface)
                .clickable(onClick = onClick)
                .padding(
                    horizontal = 10.dp,
                    vertical = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = NextIcons.DragHandle,
                contentDescription = stringResource(R.string.reorder),
                tint = if (isCurrent) MaterialTheme.colorScheme.primary else MxMutedText,
                modifier = Modifier.draggableHandle(
                    onDragStarted = {
                        hapticFeedback.performHapticFeedback(
                            HapticFeedbackType.GestureThresholdActivate,
                        )
                    },
                    onDragStopped = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    },
                    interactionSource = interactionSource,
                ),
            )
            AudioArtworkThumbnail(
                artworkUri = track.albumArtUriString,
                isPlayingTrack = isCurrent,
                modifier = Modifier.size(40.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist.ifBlank { stringResource(R.string.unknown_artist) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MxMutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = NextIcons.Close,
                    contentDescription = stringResource(R.string.remove_from_queue),
                    tint = MxMutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private const val RINGTONE_RESULT_FAILED = 0
private const val RINGTONE_RESULT_SET = 1
private const val RINGTONE_RESULT_PERMISSION = 2

private fun shareAudioTrack(context: Context, track: AudioTrack) {
    val mimeType = track.mimeType.takeIf { it.contains('/') } ?: "audio/*"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, track.uriString.toUri())
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, track.title))
}

private fun setAsRingtone(context: Context, track: AudioTrack): Int = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
        !Settings.System.canWrite(context)
    ) {
        val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        RINGTONE_RESULT_PERMISSION
    } else {
        val uri = track.uriString.toUri()
        RingtoneManager.setActualDefaultRingtoneUri(
            context,
            RingtoneManager.TYPE_RINGTONE,
            uri,
        )
        val actualUri = RingtoneManager.getActualDefaultRingtoneUri(
            context,
            RingtoneManager.TYPE_RINGTONE,
        )
        if (actualUri == uri || actualUri?.path == uri.path) {
            RINGTONE_RESULT_SET
        } else {
            RINGTONE_RESULT_FAILED
        }
    }
} catch (e: Exception) {
    RINGTONE_RESULT_FAILED
}

@Composable
private fun NowPlayingActionButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MxMutedText,
            maxLines = 1,
        )
    }
}

private fun fxPreviewBands(effect: AudioFxEffect, current: List<Float>): List<Float> =
    when (effect) {
        AudioFxEffect.NONE, AudioFxEffect.ROTATE_3D -> current
        AudioFxEffect.TUBE -> listOf(5f, 4f, 3f, 1f, 0f, -1f, -2f, -3f, -4f, -5f)
        AudioFxEffect.BASS_TONE -> listOf(7f, 6f, 4f, 1f, 0f, 0f, 0f, 0f, -1f, -2f)
        AudioFxEffect.SURROUND -> List(AudioFxState.EQ_BAND_COUNT) { 0f }
        AudioFxEffect.MAGIC -> listOf(3f, 2f, 0f, -1f, 0f, -1f, 0f, 2f, 3f, 4f)
        AudioFxEffect.LIVE_TREBLE -> listOf(-2f, -1f, 0f, 0f, 1f, 2f, 3f, 4f, 6f, 7f)
    }

private fun fxPreviewBass(effect: AudioFxEffect, current: Int): Int = when (effect) {
    AudioFxEffect.NONE, AudioFxEffect.ROTATE_3D -> current
    AudioFxEffect.TUBE -> 45
    AudioFxEffect.BASS_TONE -> 85
    AudioFxEffect.SURROUND -> 20
    AudioFxEffect.MAGIC -> 30
    AudioFxEffect.LIVE_TREBLE -> 10
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicAudioFxBottomSheet(
    audioFxState: AudioFxState,
    onUpdate: (AudioFxState) -> Unit,
    onDismiss: () -> Unit,
) {
    val effects = listOf(
        AudioFxEffect.NONE to R.string.effect_default,
        AudioFxEffect.TUBE to R.string.effect_tube,
        AudioFxEffect.ROTATE_3D to R.string.effect_rotate_3d,
        AudioFxEffect.BASS_TONE to R.string.effect_bass_tone,
        AudioFxEffect.SURROUND to R.string.effect_surround,
        AudioFxEffect.MAGIC to R.string.effect_magic,
        AudioFxEffect.LIVE_TREBLE to R.string.effect_live_treble,
    )
    val displayBands = fxPreviewBands(audioFxState.effect, audioFxState.eqBandsDb)
    val displayBass = fxPreviewBass(audioFxState.effect, audioFxState.bassBoost)
    val bandLabels = listOf(
        "31Hz", "62Hz", "125Hz", "250Hz", "500Hz",
        "1KHz", "2KHz", "4KHz", "8KHz", "16KHz",
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MxCardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.audio_effects),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            effects.chunked(3).forEach { rowEffects ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowEffects.forEach { (effect, labelRes) ->
                        FilterChip(
                            selected = audioFxState.effect == effect,
                            onClick = {
                                onUpdate(audioFxState.copy(effect = effect))
                            },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
            }
            HorizontalDivider(color = MxElevatedCard)
            Text(
                text = stringResource(R.string.equalizer),
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
            )
            bandLabels.forEachIndexed { index, label ->
                val bandDb = displayBands.getOrElse(index) { 0f }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MxMutedText,
                        modifier = Modifier.width(52.dp),
                    )
                    Slider(
                        value = bandDb,
                        onValueChange = { newValue ->
                            val newBands = displayBands.toMutableList().apply {
                                if (index <= lastIndex) this[index] = newValue
                            }
                            onUpdate(
                                audioFxState.copy(
                                    eqEnabled = true,
                                    effect = AudioFxEffect.NONE,
                                    eqBandsDb = newBands,
                                ),
                            )
                        },
                        valueRange = AudioFxState.EQ_MIN_DB..AudioFxState.EQ_MAX_DB,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${bandDb.toInt()}dB",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.width(44.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.bass_boost),
                    style = MaterialTheme.typography.labelMedium,
                    color = MxMutedText,
                    modifier = Modifier.width(52.dp),
                )
                Slider(
                    value = displayBass.toFloat(),
                    onValueChange = { newValue ->
                        onUpdate(
                            audioFxState.copy(
                                effect = AudioFxEffect.NONE,
                                bassBoost = newValue.toInt(),
                            ),
                        )
                    },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$displayBass%",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.width(44.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicSoundSettingsBottomSheet(
    audioFxState: AudioFxState,
    onUpdate: (AudioFxState) -> Unit,
    onSetVolumeBoost: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MxCardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.sound_settings),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.volume_boost),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                        )
                        Text(
                            text = stringResource(R.string.volume_boost_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MxMutedText,
                        )
                    }
                    Text(
                        text = "${audioFxState.volumeBoostPercent}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                    IconButton(onClick = { onSetVolumeBoost(100) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_reset),
                            contentDescription = null,
                            tint = Color.White,
                        )
                    }
                }
                Slider(
                    value = audioFxState.volumeBoostPercent.toFloat(),
                    onValueChange = { newPercent ->
                        onSetVolumeBoost(newPercent.roundToInt())
                    },
                    valueRange = 100f..200f,
                    steps = 19,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            HorizontalDivider(color = MxElevatedCard)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.speed),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.width(64.dp),
                )
                Slider(
                    value = audioFxState.playbackSpeed,
                    onValueChange = { newValue ->
                        onUpdate(audioFxState.copy(playbackSpeed = newValue))
                    },
                    valueRange = 0.5f..2f,
                    steps = 14,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "%.1f×".format(audioFxState.playbackSpeed),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.width(48.dp),
                )
                IconButton(
                    onClick = { onUpdate(audioFxState.copy(playbackSpeed = 1f)) },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_reset),
                        contentDescription = null,
                        tint = Color.White,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.pitch),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.width(64.dp),
                )
                Slider(
                    value = audioFxState.pitch,
                    onValueChange = { newValue ->
                        onUpdate(audioFxState.copy(pitch = newValue))
                    },
                    valueRange = 0.5f..1.5f,
                    steps = 19,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "%.2f×".format(audioFxState.pitch),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.width(48.dp),
                )
                IconButton(
                    onClick = { onUpdate(audioFxState.copy(pitch = 1f)) },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_reset),
                        contentDescription = null,
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicArtworkDialog(track: AudioTrack, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MxCardSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NextIcons.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(96.dp),
                )
                if (track.albumArtUriString.isNotBlank()) {
                    AsyncImage(
                        model = track.albumArtUriString,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicCollectionDialog(
    track: AudioTrack,
    byAlbum: Boolean,
    onLoadTracks: suspend (AudioTrack, Boolean) -> List<AudioTrack>,
    onPlayTracks: (List<AudioTrack>) -> Unit,
    onDismiss: () -> Unit,
) {
    var tracks by remember(track.uriString, byAlbum) {
        mutableStateOf(emptyList<AudioTrack>())
    }
    LaunchedEffect(track.uriString, byAlbum) {
        tracks = onLoadTracks(track, byAlbum)
    }
    val title = if (byAlbum) {
        track.album.ifBlank { stringResource(R.string.album) }
    } else {
        track.artist.ifBlank { stringResource(R.string.unknown_artist) }
    }
    val subtitle = if (byAlbum) {
        track.artist.ifBlank { stringResource(R.string.unknown_artist) }
    } else {
        track.album
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MxCardSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MxElevatedCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = NextIcons.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        if (track.albumArtUriString.isNotBlank()) {
                            AsyncImage(
                                model = track.albumArtUriString,
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MxMutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = pluralStringResource(
                                R.plurals.tracks_count,
                                tracks.size,
                                tracks.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = { onPlayTracks(tracks) },
                        enabled = tracks.isNotEmpty(),
                    ) {
                        Text(stringResource(R.string.play))
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingBackdrop(
    artUri: String,
    accent: Color,
    accentSecondary: Color,
    enabled: Boolean = true,
    cinematicZoomEnabled: Boolean = true,
) {
    val backdropZoomTransition =
        rememberInfiniteTransition(label = "nowPlayingBackdropZoom")
    val backdropZoom by backdropZoomTransition.animateFloat(
        initialValue = 1.5f,
        targetValue = 1.68f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "backdropZoom",
    )
    val backdropScale = if (cinematicZoomEnabled) backdropZoom else 1.5f
    if (!enabled) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MxAmoledBlack),
        )
        return
    }
    Box(modifier = Modifier.fillMaxSize()) {
        if (artUri.isNotBlank()) {
            val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(36.dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = artUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier)
                    .scale(backdropScale),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(320.dp)
                    .offset(x = (-90).dp, y = (-70).dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.4f)),
            )
            Box(
                modifier = Modifier
                    .size(280.dp)
                    .align(Alignment.BottomEnd)
                    .offset(x = 80.dp, y = 90.dp)
                    .clip(CircleShape)
                    .background(accentSecondary.copy(alpha = 0.35f)),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.42f),
                            Color.Black.copy(alpha = 0.7f),
                            Color.Black.copy(alpha = 0.93f),
                        ),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(accent.copy(alpha = 0.14f)),
        )
    }
}

@Composable
private fun PulseRings(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "nowPlayingPulseRings")
    val scale1 by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring1Scale",
    )
    val alpha1 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring1Alpha",
    )
    val scale2 by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, delayMillis = 1_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring2Scale",
    )
    val alpha2 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, delayMillis = 1_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring2Alpha",
    )
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .scale(scale1)
                .alpha(alpha1)
                .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .scale(scale2)
                .alpha(alpha2)
                .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape),
        )
    }
}

@Composable
private fun LiveSpectrumVisualizer(
    audioSessionId: Int,
    isPlaying: Boolean,
    accent: Color,
    accentSecondary: Color,
    showBars: Boolean = true,
    showWaveform: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val barCount = 28
    var levels by remember(audioSessionId) { mutableStateOf(FloatArray(barCount)) }
    val visualizer = remember(audioSessionId) {
        if (audioSessionId <= 0) {
            null
        } else {
            runCatching {
                Visualizer(audioSessionId).apply {
                    scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                    val range = Visualizer.getCaptureSizeRange()
                    captureSize = range.max()
                    enabled = true
                }
            }.getOrNull()
        }
    }
    DisposableEffect(visualizer) {
        onDispose {
            runCatching {
                visualizer?.enabled = false
                visualizer?.release()
            }
        }
    }
    LaunchedEffect(visualizer, isPlaying) {
        val viz = visualizer ?: return@LaunchedEffect
        if (!isPlaying) {
            levels = FloatArray(barCount)
            return@LaunchedEffect
        }
        val waveform = ByteArray(viz.captureSize)
        while (true) {
            val result = runCatching { viz.getWaveForm(waveform) }
                .getOrDefault(Visualizer.ERROR_BAD_VALUE)
            if (result == Visualizer.SUCCESS) {
                val bucketSize = (waveform.size / barCount).coerceAtLeast(1)
                levels = FloatArray(barCount) { bar ->
                    val start = bar * bucketSize
                    val end = minOf(start + bucketSize, waveform.size)
                    var sum = 0
                    var count = 0
                    for (index in start until end) {
                        sum += kotlin.math.abs((waveform[index].toInt() and 0xFF) - 128)
                        count++
                    }
                    if (count == 0) 0f else (sum / count) / 128f
                }
            }
            delay(90)
        }
    }
    Canvas(modifier = modifier) {
        val gap = size.width * 0.014f
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val brush = Brush.verticalGradient(
            colors = listOf(accentSecondary, accent),
            startY = 0f,
            endY = size.height,
        )
        val minHeight = size.height * 0.08f
        if (showBars) {
            levels.forEachIndexed { index, level ->
                val barHeight = maxOf(minHeight, size.height * level.coerceIn(0f, 1f))
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(
                        x = index * (barWidth + gap),
                        y = size.height - barHeight,
                    ),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
            }
        }
        if (showWaveform) {
            val wavePath = Path()
            levels.forEachIndexed { index, level ->
                val barHeight = maxOf(minHeight, size.height * level.coerceIn(0f, 1f))
                val waveX = index * (barWidth + gap) + barWidth / 2f
                val waveY = size.height - barHeight
                if (index == 0) {
                    wavePath.moveTo(waveX, waveY)
                } else {
                    wavePath.lineTo(waveX, waveY)
                }
            }
            drawPath(
                path = wavePath,
                color = accentSecondary,
                style = Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

@Composable
private fun rememberArtworkAccentColors(artUri: String): Pair<Color, Color> {
    val context = LocalContext.current
    var colors by remember(artUri) {
        mutableStateOf(Color(0xFF1DB954) to Color(0xFF8A7CFF))
    }
    LaunchedEffect(artUri) {
        if (artUri.isBlank()) return@LaunchedEffect
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(artUri)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val options = BitmapFactory.Options().apply { inSampleSize = 8 }
                    BitmapFactory.decodeStream(input, null, options)
                }
            }.getOrNull()?.let(::extractAccentColors)
        }
        if (extracted != null) {
            colors = extracted
        }
    }
    return colors
}

private fun extractAccentColors(bitmap: Bitmap): Pair<Color, Color>? {
    val buckets = mutableMapOf<Int, IntArray>()
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    for (pixel in pixels) {
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        val luminance = (red + green + blue) / 3
        val channelSpread = maxOf(red, green, blue) - minOf(red, green, blue)
        if (luminance < 28 || luminance > 232 || channelSpread < 24) continue
        val key = ((red shr 4) shl 8) or ((green shr 4) shl 4) or (blue shr 4)
        val sums = buckets.getOrPut(key) { IntArray(4) }
        sums[0]++
        sums[1] += red
        sums[2] += green
        sums[3] += blue
    }
    val sorted = buckets.values.sortedByDescending { it[0] }
    fun averageColor(sums: IntArray): Color = Color(
        red = (sums[1] / sums[0]) / 255f,
        green = (sums[2] / sums[0]) / 255f,
        blue = (sums[3] / sums[0]) / 255f,
    )

    fun vivid(color: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV(
            (color.red * 255f).roundToInt(),
            (color.green * 255f).roundToInt(),
            (color.blue * 255f).roundToInt(),
            hsv,
        )
        hsv[1] = maxOf(hsv[1], 0.55f)
        hsv[2] = maxOf(hsv[2], 0.85f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    val first = sorted.firstOrNull() ?: return null
    val firstColor = vivid(averageColor(first))
    val second = sorted.firstOrNull { sums ->
        val candidate = averageColor(sums)
        kotlin.math.abs(candidate.red - firstColor.red) +
            kotlin.math.abs(candidate.green - firstColor.green) +
            kotlin.math.abs(candidate.blue - firstColor.blue) > 0.35f
    }
    val secondColor = second?.let { vivid(averageColor(it)) } ?: firstColor
    return firstColor to secondColor
}

@Composable
private fun NowPlayingEffectMenuItem(
    text: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = NextIcons.Check,
                    contentDescription = null,
                )
            }
        } else {
            null
        },
        onClick = onClick,
    )
}

@Composable
private fun AnimatedColorWash(
    accent: Color,
    accentSecondary: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "nowPlayingColorWash")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11_000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "colorWashProgress",
    )
    Canvas(modifier = modifier) {
        val firstCenter = Offset(
            x = size.width * (0.22f + 0.28f * progress),
            y = size.height * 0.16f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.22f), Color.Transparent),
                center = firstCenter,
                radius = size.width * 0.55f,
            ),
            radius = size.width * 0.55f,
            center = firstCenter,
        )
        val secondCenter = Offset(
            x = size.width * (0.82f - 0.28f * progress),
            y = size.height * 0.72f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentSecondary.copy(alpha = 0.18f), Color.Transparent),
                center = secondCenter,
                radius = size.width * 0.5f,
            ),
            radius = size.width * 0.5f,
            center = secondCenter,
        )
    }
}

@Composable
private fun FloatingLightParticles(
    accent: Color,
    accentSecondary: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "nowPlayingParticles")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "particleProgress",
    )
    Canvas(modifier = modifier) {
        for (index in 0 until 42) {
            val seed = index + 1
            val xFraction = ((seed * 37) % 100) / 100f
            val speed = 0.55f + ((seed * 13) % 10) / 22f
            val baseY = ((seed * 53) % 100) / 100f
            var yFraction = (baseY - progress * speed) % 1f
            if (yFraction < 0f) yFraction += 1f
            val drift = (progress - 0.5f) * size.width * 0.05f * ((seed % 3) - 1)
            val particleColor = when (seed % 3) {
                0 -> accent
                1 -> accentSecondary
                else -> Color.White
            }
            drawCircle(
                color = particleColor.copy(alpha = 0.1f + ((seed % 5) / 4f) * 0.28f),
                radius = size.minDimension * (0.0035f + (seed % 3) * 0.0016f),
                center = Offset(
                    x = size.width * xFraction + drift,
                    y = size.height * yFraction,
                ),
            )
        }
    }
}

@Composable
private fun CoverLightSweep(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "coverLightSweep")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "coverSweepProgress",
    )
    Canvas(modifier = modifier) {
        val sweepCenterX = -size.width * 0.35f + progress * size.width * 1.7f
        val sweepWidth = size.width * 0.45f
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.16f),
                    Color.Transparent,
                ),
                start = Offset(sweepCenterX - sweepWidth, 0f),
                end = Offset(sweepCenterX + sweepWidth, size.height),
            ),
        )
    }
}


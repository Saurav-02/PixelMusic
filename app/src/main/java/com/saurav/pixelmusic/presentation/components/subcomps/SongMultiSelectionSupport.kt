package com.saurav.pixelmusic.presentation.components.subcomps

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.presentation.components.MultiSelectionBottomSheet
import com.saurav.pixelmusic.presentation.components.PlaylistBottomSheet
import com.saurav.pixelmusic.presentation.components.SmartImageCache
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import com.saurav.pixelmusic.presentation.viewmodel.PlaylistViewModel

@Immutable
data class CardSelectionAnimState(
    val scale: Float,
    val visualProgress: Float,
    val borderWidth: Dp,
    val borderColor: Color
)

@Composable
fun rememberCardSelectionAnimState(
    isSelected: Boolean,
    targetScale: Float = 0.97f
): CardSelectionAnimState {
    val performanceModeEnabled = SmartImageCache.performanceModeEnabled
    var hasEverAnimated by remember { mutableStateOf(isSelected) }
    if (isSelected) hasEverAnimated = true

    val visualProgress: Float
    val scaleProgress: Float
    if (performanceModeEnabled || !hasEverAnimated) {
        visualProgress = if (isSelected) 1f else 0f
        scaleProgress = if (isSelected) 1f else 0f
    } else {
        visualProgress = animateFloatAsState(
            targetValue = if (isSelected) 1f else 0f,
            animationSpec = tween(durationMillis = 250),
            label = "cardSelectionVisual"
        ).value
        scaleProgress = animateFloatAsState(
            targetValue = if (isSelected) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            ),
            label = "cardSelectionScale"
        ).value
    }

    val scale = 1f + (targetScale - 1f) * scaleProgress
    val borderWidth = 2.5.dp * visualProgress
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = visualProgress)

    return CardSelectionAnimState(
        scale = scale,
        visualProgress = visualProgress,
        borderWidth = borderWidth,
        borderColor = borderColor
    )
}

fun Modifier.selectionBorder(
    animState: CardSelectionAnimState,
    shape: Shape
): Modifier = if (animState.visualProgress > 0.001f) {
    this.border(width = animState.borderWidth, color = animState.borderColor, shape = shape)
} else {
    this
}

@Composable
fun ExpressiveSelectionOverlayBadge(
    isSelected: Boolean,
    selectionIndex: Int?,
    shape: Shape,
    modifier: Modifier = Modifier,
    iconSize: Dp = 26.dp
) {
    val alpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "selectionBadgeAlpha"
    )
    if (alpha > 0.001f) {
        Box(
            modifier = modifier
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f * alpha),
                    shape = shape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = stringResource(R.string.presentation_batch_g_list_cd_selected),
                tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = alpha),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Reusable floating multi-selection dock + bottom sheets for any song list or card screen.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongMultiSelectionOverlay(
    playerViewModel: PlayerViewModel,
    allSelectableSongs: () -> List<Song>,
    bottomPadding: Dp = 16.dp,
    clearOnDispose: Boolean = true,
    showActionRow: Boolean = true,
    modifier: Modifier = Modifier,
    playlistViewModel: PlaylistViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val multiSelectionState = playerViewModel.multiSelectionStateHolder
    val selectedSongs by multiSelectionState.selectedSongs.collectAsStateWithLifecycle()
    val isSelectionMode by multiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

    var showMultiSelectionSheet by remember { mutableStateOf(false) }
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var playlistSheetSongs by remember { mutableStateOf<List<Song>>(emptyList()) }

    LaunchedEffect(Unit) {
        if (multiSelectionState.isSelectionMode.value) {
            multiSelectionState.clearSelection()
        }
    }

    BackHandler(enabled = isSelectionMode) {
        multiSelectionState.clearSelection()
    }

    DisposableEffect(clearOnDispose) {
        onDispose {
            if (clearOnDispose && multiSelectionState.isSelectionMode.value) {
                multiSelectionState.clearSelection()
            }
        }
    }

    if (showActionRow) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .zIndex(20f)
        ) {
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeIn(tween(180)),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = tween(180)
                ) + fadeOut(tween(140)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .padding(bottom = bottomPadding)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                    )
                ) {
                    SelectionActionRow(
                        selectedCount = selectedSongs.size,
                        onSelectAll = {
                            multiSelectionState.selectAll(allSelectableSongs())
                        },
                        onDeselect = {
                            multiSelectionState.clearSelection()
                        },
                        onOptionsClick = {
                            if (selectedSongs.isNotEmpty()) {
                                showMultiSelectionSheet = true
                            }
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (showMultiSelectionSheet && selectedSongs.isNotEmpty()) {
        val activity = context as? Activity

        MultiSelectionBottomSheet(
            selectedSongs = selectedSongs,
            favoriteSongIds = favoriteIds,
            onDismiss = { showMultiSelectionSheet = false },
            onPlayAll = {
                playerViewModel.playSelectedSongs(selectedSongs)
                showMultiSelectionSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSelectedToQueue(selectedSongs)
                showMultiSelectionSheet = false
            },
            onPlayNext = {
                playerViewModel.addSelectedAsNext(selectedSongs)
                showMultiSelectionSheet = false
            },
            onAddToPlaylist = {
                playlistSheetSongs = selectedSongs
                showMultiSelectionSheet = false
                showPlaylistBottomSheet = true
            },
            onToggleLikeAll = { shouldLike ->
                if (shouldLike) {
                    playerViewModel.likeSelectedSongs(selectedSongs)
                } else {
                    playerViewModel.unlikeSelectedSongs(selectedSongs)
                }
                showMultiSelectionSheet = false
            },
            onShareAll = {
                playerViewModel.shareSelectedAsZip(selectedSongs)
                showMultiSelectionSheet = false
            },
            onDownloadAll = {
                playerViewModel.downloadSelectedSongs(selectedSongs)
                showMultiSelectionSheet = false
            },
            onDeleteAll = { _, onComplete ->
                activity?.let {
                    playerViewModel.deleteSelectedFromDevice(it, selectedSongs) {
                        showMultiSelectionSheet = false
                        onComplete(true)
                    }
                }
            }
        )
    }

    if (showPlaylistBottomSheet) {
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = playlistSheetSongs,
            onDismiss = { showPlaylistBottomSheet = false },
            bottomBarHeight = bottomPadding,
            playerViewModel = playerViewModel
        )
    }
}

package com.saurav.pixelmusic.presentation.screens

import com.saurav.pixelmusic.presentation.components.expressiveTapColorWave

import com.saurav.pixelmusic.ui.blur.ProgressiveStatusBarHeaderBackdrop

import com.saurav.pixelmusic.presentation.navigation.navigateSafely
import com.saurav.pixelmusic.presentation.navigation.navigateSafelyReplacing
import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import com.saurav.pixelmusic.presentation.components.ExpressiveGroupedCardSpacing
import com.saurav.pixelmusic.presentation.components.expressiveGroupedCardShape
import com.saurav.pixelmusic.presentation.components.expressiveListItemScrollAnimation
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import com.saurav.pixelmusic.ui.modifiers.scrollMotionBlur
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.saurav.pixelmusic.presentation.components.SmoothModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import coil.size.Size
import com.saurav.pixelmusic.R
import androidx.compose.animation.core.animateDpAsState
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.presentation.components.ExpressiveHeroCollageHeader
import com.saurav.pixelmusic.presentation.components.MiniPlayerHeight
import com.saurav.pixelmusic.presentation.components.PlaylistBottomSheet
import com.saurav.pixelmusic.presentation.components.QueuePlaylistSongItem
import com.saurav.pixelmusic.presentation.components.SongPickerBottomSheet
import com.saurav.pixelmusic.presentation.components.ExpressiveScrollBar
import com.saurav.pixelmusic.presentation.components.SmartImage
import com.saurav.pixelmusic.presentation.components.SongInfoBottomSheet
import com.saurav.pixelmusic.presentation.components.subcomps.SongMultiSelectionOverlay
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.saurav.pixelmusic.presentation.components.resolveNavBarOccupiedHeight
import com.saurav.pixelmusic.presentation.navigation.Screen
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import com.saurav.pixelmusic.presentation.viewmodel.PlaylistViewModel
import com.saurav.pixelmusic.presentation.viewmodel.PlaylistViewModel.Companion.FOLDER_PLAYLIST_PREFIX
import com.saurav.pixelmusic.presentation.utils.LocalAppHapticsConfig
import com.saurav.pixelmusic.presentation.utils.performAppCompatHapticFeedback
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import com.saurav.pixelmusic.presentation.viewmodel.PlaylistSongsOrderMode
import com.saurav.pixelmusic.utils.formatSongCount
import com.saurav.pixelmusic.utils.formatTotalDuration
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.saurav.pixelmusic.presentation.components.LibrarySortBottomSheet
import com.saurav.pixelmusic.data.model.SortOption
import com.saurav.pixelmusic.data.model.PlaylistShapeType
import kotlinx.coroutines.launch
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class
)
@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    onBackClick: () -> Unit,
    onDeletePlayListClick: () -> Unit,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    navController: NavController
) {
    val uiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
    val playlistCurrentSongId by remember(playerViewModel.stablePlayerState) {
        playerViewModel.stablePlayerState.map { it.currentSong?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val playlistIsPlaying by remember(playerViewModel.stablePlayerState) {
        playerViewModel.stablePlayerState.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val playlistIsShuffleEnabled by remember(playerViewModel.stablePlayerState) {
        playerViewModel.stablePlayerState.map { it.isShuffleEnabled }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val context = LocalContext.current
    val fallbackPlaylistName = stringResource(R.string.shortcut_playlist_short)
    val sortSongsLabel = stringResource(R.string.presentation_batch_b_sort_songs)
    val moreOptionsLabel = stringResource(R.string.presentation_batch_b_more_options)
    val playItLabel = stringResource(R.string.presentation_batch_b_play_it)
    val shuffleLabel = stringResource(R.string.shortcut_shuffle_short)
    val addSongsCd = stringResource(R.string.presentation_batch_b_add_songs)
    val addLabel = stringResource(R.string.presentation_batch_b_add)
    val removeLabel = stringResource(R.string.cd_remove)
    val removeSongsCd = stringResource(R.string.presentation_batch_b_remove_songs)
    val reorderLabel = stringResource(R.string.presentation_batch_b_reorder)
    val reorderSongsCd = stringResource(R.string.presentation_batch_b_reorder_songs)
    val reorderSongCd = stringResource(R.string.presentation_batch_b_reorder_song)
    val playlistEmptyTitle = stringResource(R.string.presentation_batch_b_playlist_empty_title)
    val playlistEmptyFolder = stringResource(R.string.presentation_batch_b_playlist_empty_folder_body)
    val playlistEmptyAddHint = stringResource(R.string.presentation_batch_b_playlist_empty_add_hint)
    val playlistOptionsTitle = stringResource(R.string.presentation_batch_b_playlist_options_title)
    val editPlaylistLabel = stringResource(R.string.presentation_batch_b_edit_playlist)
    val deletePlaylistLabel = stringResource(R.string.presentation_batch_b_delete_playlist)
    val setDefaultTransitionLabel = stringResource(R.string.presentation_batch_b_set_default_transition)
    val exportPlaylistLabel = stringResource(R.string.presentation_batch_b_export_playlist)
    val downloadPlaylistLabel = stringResource(R.string.presentation_batch_b_download_playlist)
    val deletePlaylistConfirmTitle = stringResource(R.string.presentation_batch_b_delete_playlist_confirm_title)
    val deletePlaylistConfirmBody = stringResource(R.string.presentation_batch_b_delete_playlist_confirm_body)
    val sortSheetTitle = stringResource(R.string.presentation_batch_b_sort_songs)
    val toastAddedToQueue = stringResource(R.string.toast_added_to_queue)
    val toastPlayingNext = stringResource(R.string.toast_playing_next)
    
    var songToRemoveFromPlaylist by remember { mutableStateOf<Song?>(null) }
    val currentPlaylist = uiState.currentPlaylistDetails
    val isFolderPlaylist = currentPlaylist?.id?.startsWith(FOLDER_PLAYLIST_PREFIX) == true
    val songsInPlaylist = uiState.currentPlaylistSongs

    // Determine if this playlist actually exists in the local database
    val isSavedLocally by remember(uiState.playlists, currentPlaylist) {
        derivedStateOf {
            uiState.playlists.any { it.id == currentPlaylist?.id }
        }
    }

    val isPlaylistFullyDownloaded by remember(songsInPlaylist) {
        derivedStateOf {
            songsInPlaylist.isNotEmpty() && songsInPlaylist.all { it.path.isNotBlank() }
        }
    }

    LaunchedEffect(playlistId) {
        playerViewModel.clearAiNotifications()
        playlistViewModel.loadPlaylistDetails(playlistId)
    }

    var showAddSongsSheet by remember { mutableStateOf(false) }

    var isReorderModeEnabled by remember { mutableStateOf(false) }
    var isRemoveModeEnabled by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = isReorderModeEnabled || isRemoveModeEnabled) {
        isReorderModeEnabled = false
        isRemoveModeEnabled = false
    }
    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    var showPlaylistOptionsSheet by remember { mutableStateOf(false) }
    var showEditPlaylistDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    val m3uExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        uri?.let {
            currentPlaylist?.let { playlist ->
                playlistViewModel.exportM3u(playlist, it, context)
            }
        }
    }
    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        uri?.let {
            currentPlaylist?.let { playlist ->
                playlistViewModel.exportCsv(playlist, it, context)
            }
        }
    }
    var showExportSheet by remember { mutableStateOf(false) }

    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val multiSelectionState = playerViewModel.multiSelectionStateHolder
    val isSelectionMode by multiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val selectedSongIds by multiSelectionState.selectedSongIds.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current 
    val stableOnMoreOptionsClick: (Song) -> Unit = remember {
        { song ->
            playerViewModel.selectSongForInfo(song)
            showSongInfoBottomSheet = true
        }
    }
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var playlistSheetSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var localReorderableSongs by remember(songsInPlaylist) { mutableStateOf(songsInPlaylist) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    var lastMovedFrom by remember { mutableStateOf<Int?>(null) }
    var lastMovedTo by remember { mutableStateOf<Int?>(null) }

    val reorderableState = rememberReorderableLazyListState(
        lazyListState = listState,
        onMove = { from, to ->
            localReorderableSongs = localReorderableSongs.toMutableList().apply {
                add(to.index, removeAt(from.index))
            }
            if (lastMovedFrom == null) {
                lastMovedFrom = from.index
            }
            lastMovedTo = to.index
        }
    )

    LaunchedEffect(reorderableState.isAnyItemDragging, isFolderPlaylist) {
        if (!isFolderPlaylist && !reorderableState.isAnyItemDragging && lastMovedFrom != null && lastMovedTo != null) {
            currentPlaylist?.let {
                playlistViewModel.reorderSongsInPlaylist(it.id, lastMovedFrom!!, lastMovedTo!!)
            }
            lastMovedFrom = null
            lastMovedTo = null
        } else if (isFolderPlaylist && !reorderableState.isAnyItemDragging) {
            lastMovedFrom = null
            lastMovedTo = null
        }
    }

    val isHeaderCollapsed by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 60
        }
    }
    val heroHeight by animateDpAsState(
        targetValue = if (isHeaderCollapsed) 142.dp else 310.dp,
        label = "playlistHeroHeight"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.isLoading && currentPlaylist == null) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        } else if (uiState.playlistNotFound) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(stringResource(id = R.string.playlist_not_found))
            }
        } else if (currentPlaylist == null) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        } else {
            val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            val playlistSubtitleText = stringResource(
                R.string.presentation_batch_f_status_bullet_step,
                formatSongCount(songsInPlaylist.size),
                formatTotalDuration(songsInPlaylist)
            )
            val playlistActionsSection: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val playbackControlBottomPadding = if (isFolderPlaylist) 8.dp else 6.dp

                    val playButtonShape = remember {
                        AbsoluteSmoothCornerShape(
                            cornerRadiusTL = 60.dp,
                            smoothnessAsPercentTR = 60,
                            cornerRadiusTR = 14.dp,
                            smoothnessAsPercentTL = 60,
                            cornerRadiusBL = 60.dp,
                            smoothnessAsPercentBR = 60,
                            cornerRadiusBR = 14.dp,
                            smoothnessAsPercentBL = 60
                        )
                    }
                    val shuffleButtonShape = remember {
                        AbsoluteSmoothCornerShape(
                            cornerRadiusTL = 14.dp,
                            smoothnessAsPercentTR = 60,
                            cornerRadiusTR = 60.dp,
                            smoothnessAsPercentTL = 60,
                            cornerRadiusBL = 14.dp,
                            smoothnessAsPercentBR = 60,
                            cornerRadiusBR = 60.dp,
                            smoothnessAsPercentBL = 60
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp)
                            .padding(horizontal = 20.dp)
                            .padding(bottom = playbackControlBottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (localReorderableSongs.isNotEmpty()) {
                                    playerViewModel.playSongs(
                                        localReorderableSongs,
                                        localReorderableSongs.first(),
                                        currentPlaylist.name,
                                        currentPlaylist.id
                                    )
                                    if (playlistIsShuffleEnabled) playerViewModel.toggleShuffle()
                                } else if (currentPlaylist.source == "YOUTUBE") {
                                    playerViewModel.playRadio(
                                        playlistId = currentPlaylist.id,
                                        title = currentPlaylist.name
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(76.dp)
                                .expressiveTapColorWave(
                                    waveColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.28f),
                                    shape = playButtonShape,
                                    enabled = currentPlaylist.source == "YOUTUBE" || localReorderableSongs.isNotEmpty()
                                ),
                            enabled = currentPlaylist.source == "YOUTUBE" || localReorderableSongs.isNotEmpty(),
                            shape = playButtonShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            elevation = ButtonDefaults.buttonElevation()
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rounded_play_arrow_filled_24),
                                contentDescription = stringResource(R.string.cd_play),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                            Text(playItLabel)
                        }
                        FilledTonalButton(
                            onClick = {
                                if (localReorderableSongs.isNotEmpty()) {
                                    playerViewModel.playSongsShuffled(
                                        songsToPlay = localReorderableSongs,
                                        queueName = currentPlaylist.name,
                                        playlistId = currentPlaylist.id,
                                        startAtZero = true
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(76.dp)
                                .expressiveTapColorWave(
                                    waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.26f),
                                    shape = shuffleButtonShape,
                                    enabled = localReorderableSongs.isNotEmpty()
                                ),
                            enabled = localReorderableSongs.isNotEmpty(),
                            shape = shuffleButtonShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            elevation = ButtonDefaults.filledTonalButtonElevation()
                        ) {
                            Icon(
                                painterResource(R.drawable.rounded_shuffle_24),
                                contentDescription = shuffleLabel,
                                modifier = Modifier.size(ButtonDefaults.IconSize)
                            )
                            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                            Text(shuffleLabel)
                        }
                    }

                    // Only show a compact exit pill when Remove or Reorder edit mode is active
                    if (!isFolderPlaylist && isSavedLocally && (isRemoveModeEnabled || isReorderModeEnabled)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isRemoveModeEnabled) {
                                Button(
                                    onClick = { isRemoveModeEnabled = false },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiary,
                                        contentColor = MaterialTheme.colorScheme.onTertiary
                                    ),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.rounded_remove_circle_outline_24),
                                        contentDescription = removeSongsCd,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Done $removeLabel", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (isReorderModeEnabled) {
                                Button(
                                    onClick = { isReorderModeEnabled = false },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiary,
                                        contentColor = MaterialTheme.colorScheme.onTertiary
                                    ),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.drag_order_icon),
                                        contentDescription = reorderSongsCd,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Done $reorderLabel", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            val playlistHeaderAndActions: @Composable (Modifier) -> Unit = { headerModifier ->
                Column(modifier = headerModifier) {
                    ExpressiveHeroCollageHeader(
                        title = currentPlaylist.name,
                        subtitle = playlistSubtitleText,
                        songs = songsInPlaylist,
                        headerHeight = heroHeight,
                        showCollage = !isHeaderCollapsed
                    )
                    playlistActionsSection()
                }
            }

            if (isLandscape) {
                Row(modifier = Modifier.fillMaxSize()) {
                    ExpressiveHeroCollageHeader(
                        title = currentPlaylist.name,
                        subtitle = playlistSubtitleText,
                        songs = songsInPlaylist,
                        isLandscapeFullHeight = true,
                        bottomContentPadding = MiniPlayerHeight + systemNavBarInset + 20.dp,
                        showCollage = true,
                        modifier = Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                    )
                    Column(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .padding(top = 8.dp)
                    ) {
                        if (localReorderableSongs.isEmpty()) {
                            playlistActionsSection()
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Text(playlistEmptyTitle, style = MaterialTheme.typography.titleMedium)
                            }
                        } else {
                            Box(modifier = Modifier.fillMaxSize()) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp),
                                    contentPadding = PaddingValues(
                                        top = 8.dp,
                                        bottom = MiniPlayerHeight + systemNavBarInset + 16.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(ExpressiveGroupedCardSpacing)
                                ) {
                                    item(key = "playlist_actions_landscape") {
                                        playlistActionsSection()
                                    }
                                    itemsIndexed(
                                        items = localReorderableSongs,
                                        key = { index, song -> "${song.id}_$index" }
                                    ) { index, song ->
                                        val isSongSelected = selectedSongIds.contains(song.id)
                                        QueuePlaylistSongItem(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .expressiveListItemScrollAnimation(listState),
                                            onClick = {
                                                playerViewModel.playSongs(
                                                    localReorderableSongs,
                                                    song,
                                                    currentPlaylist.name,
                                                    currentPlaylist.id
                                                )
                                            },
                                            song = song,
                                            isCurrentSong = playlistCurrentSongId == song.id,
                                            isPlaying = playlistIsPlaying,
                                            isDragging = false,
                                            onRemoveClick = {
                                                if (!isFolderPlaylist) {
                                                    songToRemoveFromPlaylist = song
                                                }
                                            },
                                            customShape = com.saurav.pixelmusic.presentation.components.expressiveGroupedCardShape(index, localReorderableSongs.size),
                                            isFromPlaylist = true,
                                            isReorderModeEnabled = false,
                                            isDragHandleVisible = false,
                                            isRemoveButtonVisible = isRemoveModeEnabled,
                                            isSelected = isSongSelected,
                                            selectionIndex = if (isSongSelected) multiSelectionState.getSelectionIndex(song.id) else null,
                                            isSelectionMode = isSelectionMode,
                                            onLongPress = {
                                                if (!isRemoveModeEnabled) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    multiSelectionState.toggleSelection(song)
                                                }
                                            },
                                            onMoreOptionsClick = stableOnMoreOptionsClick,
                                            dragHandle = {}
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
            Column(modifier = Modifier.fillMaxSize()) {
                playlistHeaderAndActions(Modifier.fillMaxWidth())

                if (localReorderableSongs.isEmpty()) {
                    Box(Modifier
                        .fillMaxSize()
                        .weight(1f), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(R.drawable.rounded_music_off_24), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Text(playlistEmptyTitle, style = MaterialTheme.typography.titleMedium)
                            val emptyMessage = if (isFolderPlaylist) {
                                playlistEmptyFolder
                            } else {
                                playlistEmptyAddHint
                            }
                            Text(emptyMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .scrollMotionBlur(lazyListState = listState)
                                .clip(
                                    AbsoluteSmoothCornerShape(
                                        cornerRadiusTR = 32.dp,
                                        smoothnessAsPercentTR = 60,
                                        cornerRadiusTL = 32.dp,
                                        smoothnessAsPercentTL = 60,
                                    )
                                )
                                .background(color = MaterialTheme.colorScheme.surfaceContainerHigh),
                            verticalArrangement = Arrangement.spacedBy(com.saurav.pixelmusic.presentation.components.ExpressiveGroupedCardSpacing),
                            contentPadding = PaddingValues(
                                top = 12.dp,
                                bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
                                end = if (listState.canScrollForward || listState.canScrollBackward) 24.dp else 0.dp
                            ).let {
                                PaddingValues(
                                    top = it.calculateTopPadding(),
                                    bottom = it.calculateBottomPadding(),
                                    start = it.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                                    end = if (listState.canScrollForward || listState.canScrollBackward) 24.dp else 0.dp
                                )
                            }
                        ) {
                            itemsIndexed(
                                localReorderableSongs,
                                key = { index, item -> "${item.id}_$index" },
                                contentType = { _, _ -> "playlist_song" }) { index, song ->
                                ReorderableItem(
                                    state = reorderableState,
                                    key = "${song.id}_$index",
                                ) { isDragging ->
                                    val scale by animateFloatAsState(
                                        if (isDragging) 1.05f else 1f,
                                        label = "scale"
                                    )

                                    val isSongSelected = selectedSongIds.contains(song.id)
                                    QueuePlaylistSongItem(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 0.dp)
                                            .expressiveListItemScrollAnimation(listState)
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                            },
                                        onClick = {
                                            playerViewModel.playSongs(
                                                localReorderableSongs,
                                                song,
                                                currentPlaylist.name,
                                                currentPlaylist.id
                                            )
                                        },
                                        song = song,
                                        isCurrentSong = playlistCurrentSongId == song.id,
                                        isPlaying = playlistIsPlaying,
                                        isDragging = isDragging,
                                        onRemoveClick = {
                                            if (!isFolderPlaylist) {
                                                songToRemoveFromPlaylist = song
                                            }
                                        },
                                        customShape = com.saurav.pixelmusic.presentation.components.expressiveGroupedCardShape(index, localReorderableSongs.size),
                                        isFromPlaylist = true,
                                        isReorderModeEnabled = isReorderModeEnabled,
                                        isDragHandleVisible = isReorderModeEnabled,
                                        isRemoveButtonVisible = isRemoveModeEnabled,
                                        isSelected = isSongSelected,
                                        selectionIndex = if (isSongSelected) multiSelectionState.getSelectionIndex(song.id) else null,
                                        isSelectionMode = isSelectionMode,
                                        onLongPress = {
                                            if (!isReorderModeEnabled && !isRemoveModeEnabled) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                multiSelectionState.toggleSelection(song)
                                            }
                                        },
                                        onMoreOptionsClick = stableOnMoreOptionsClick,
                                        dragHandle = {
                                            IconButton(
                                                onClick = {},
                                                modifier = Modifier
                                                    .draggableHandle(
                                                        onDragStarted = {
                                                            performAppCompatHapticFeedback(
                                                                view,
                                                                appHapticsConfig,
                                                                HapticFeedbackConstantsCompat.GESTURE_START
                                                            )
                                                        },
                                                        onDragStopped = {
                                                            performAppCompatHapticFeedback(
                                                                view,
                                                                appHapticsConfig,
                                                                HapticFeedbackConstantsCompat.GESTURE_END
                                                            )
                                                        }
                                                    )
                                                    .size(40.dp)
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.rounded_drag_indicator_24),
                                                    contentDescription = reorderSongCd,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        ExpressiveScrollBar(
                            listState = listState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(
                                    bottom = if (playlistCurrentSongId != null) MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 20.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
                                    end = 14.dp,
                                    top = 18.dp 
                                )
                        )
                    }
                }
            }
            }
        }

        SongMultiSelectionOverlay(
            playerViewModel = playerViewModel,
            playlistViewModel = playlistViewModel,
            allSelectableSongs = { localReorderableSongs },
            bottomPadding = systemNavBarInset + (if (playlistCurrentSongId != null) MiniPlayerHeight else 0.dp)
        )

        ProgressiveStatusBarHeaderBackdrop(
            extraHeight = 64.dp,
            scrimColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // Floating Top Controls over Hero Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                FilledTonalIconButton(
                    modifier = Modifier.size(42.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    onClick = onBackClick
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.auth_cd_back))
                }
            }

            if (currentPlaylist != null) {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            modifier = Modifier.size(42.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            onClick = { playerViewModel.showSortingSheet() }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rounded_sort_24),
                                contentDescription = sortSongsLabel
                            )
                        }
                        FilledTonalIconButton(
                            modifier = Modifier.size(42.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            onClick = { showPlaylistOptionsSheet = true }
                        ) {
                            Icon(Icons.Filled.MoreVert, moreOptionsLabel)
                        }
                    }
                }
            }
        }
    }

    if (showAddSongsSheet && currentPlaylist != null && !isFolderPlaylist && isSavedLocally) {
        SongPickerBottomSheet(
            initiallySelectedSongIds = currentPlaylist.songIds.toSet(),
            onDismiss = { showAddSongsSheet = false },
            onConfirm = { selectedIds ->
                playlistViewModel.addSongsToPlaylist(currentPlaylist.id, selectedIds.toList())
                showAddSongsSheet = false
            }
        )
    }
    
    if (showPlaylistOptionsSheet) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        )

        SmoothModalBottomSheet(
            onDismissRequest = { showPlaylistOptionsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = playlistOptionsTitle,
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = GoogleSansRounded),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    currentPlaylist?.name?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = GoogleSansRounded),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Material You Expressive quick-action pill cards (Add / Remove / Reorder)
                if (!isFolderPlaylist && isSavedLocally && currentPlaylist != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                showPlaylistOptionsSheet = false
                                showAddSongsSheet = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = addSongsCd, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(addLabel, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }

                        FilledTonalButton(
                            onClick = {
                                isRemoveModeEnabled = !isRemoveModeEnabled
                                showPlaylistOptionsSheet = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isRemoveModeEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (isRemoveModeEnabled) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rounded_remove_circle_outline_24),
                                contentDescription = removeSongsCd,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(removeLabel, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }

                        FilledTonalButton(
                            onClick = {
                                isReorderModeEnabled = !isReorderModeEnabled
                                showPlaylistOptionsSheet = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isReorderModeEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (isReorderModeEnabled) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.drag_order_icon),
                                contentDescription = reorderSongsCd,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(reorderLabel, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // Material You Expressive grouped card: Playback & Offline
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp)),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    PlaylistActionItem(
                        icon = painterResource(R.drawable.rounded_queue_music_24),
                        label = stringResource(R.string.cd_add_all_to_queue),
                        onClick = {
                            showPlaylistOptionsSheet = false
                            playerViewModel.addSongsToQueue(localReorderableSongs)
                        }
                    )

                    if (!com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION && currentPlaylist != null) {
                        PlaylistActionItem(
                            icon = if (isPlaylistFullyDownloaded) rememberVectorPainter(Icons.Rounded.Check) else painterResource(R.drawable.rounded_download_24),
                            label = if (isPlaylistFullyDownloaded) "Playlist downloaded" else downloadPlaylistLabel,
                            onClick = {
                                showPlaylistOptionsSheet = false
                                if (!isPlaylistFullyDownloaded) {
                                    playlistViewModel.downloadPlaylist(context, currentPlaylist.id, songsInPlaylist)
                                }
                            }
                        )
                    }

                    if (isSavedLocally && currentPlaylist != null) {
                        PlaylistActionItem(
                            icon = painterResource(R.drawable.rounded_push_pin_24),
                            label = if (currentPlaylist.isPinned) "Unpin Playlist" else "Pin Playlist",
                            onClick = {
                                showPlaylistOptionsSheet = false
                                playlistViewModel.togglePinPlaylist(currentPlaylist.id)
                            }
                        )
                    }
                }

                // Material You Expressive grouped card: Manage & Customize
                if (isSavedLocally && currentPlaylist != null && !isFolderPlaylist) {
                    val actualDeleteLabel = if (currentPlaylist.source == "YOUTUBE") "Remove from Library" else deletePlaylistLabel
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp)),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        PlaylistActionItem(
                            icon = painterResource(R.drawable.rounded_edit_24),
                            label = editPlaylistLabel,
                            onClick = {
                                showPlaylistOptionsSheet = false
                                showEditPlaylistDialog = true
                            }
                        )
                        PlaylistActionItem(
                            icon = painterResource(R.drawable.outline_graph_1_24),
                            label = setDefaultTransitionLabel,
                            onClick = {
                                showPlaylistOptionsSheet = false
                                navController.navigateSafely(Screen.EditTransition.createRoute(playlistId))
                            }
                        )
                        PlaylistActionItem(
                            icon = painterResource(R.drawable.rounded_attach_file_24),
                            label = exportPlaylistLabel,
                            onClick = {
                                showPlaylistOptionsSheet = false
                                showExportSheet = true
                            }
                        )
                        PlaylistActionItem(
                            icon = painterResource(R.drawable.rounded_delete_24),
                            label = actualDeleteLabel,
                            isDestructive = true,
                            onClick = {
                                showPlaylistOptionsSheet = false
                                showDeleteConfirmation = true
                            }
                        )
                    }
                }
            }
        }
    }
    
    if (showEditPlaylistDialog && currentPlaylist != null) {
        val initialShapeType = try {
            currentPlaylist.coverShapeType?.let { PlaylistShapeType.valueOf(it) } ?: PlaylistShapeType.Circle
        } catch (e: Exception) {
            PlaylistShapeType.Circle
        }
        
        EditPlaylistDialog(
            visible = showEditPlaylistDialog,
            currentName = currentPlaylist.name,
            currentImageUri = currentPlaylist.coverImageUri,
            currentColor = currentPlaylist.coverColorArgb,
            currentIconName = currentPlaylist.coverIconName,
            currentShapeType = initialShapeType,
            currentShapeDetail1 = currentPlaylist.coverShapeDetail1,
            currentShapeDetail2 = currentPlaylist.coverShapeDetail2,
            currentShapeDetail3 = currentPlaylist.coverShapeDetail3,
            currentShapeDetail4 = currentPlaylist.coverShapeDetail4,
            onDismiss = { showEditPlaylistDialog = false },
            onSave = { name, imageUri, color, icon, scale, panX, panY, shapeType, d1, d2, d3, d4 ->
                playlistViewModel.updatePlaylistParameters(
                    playlistId = currentPlaylist.id,
                    name = name,
                    coverImageUri = imageUri,
                    coverColor = color,
                    coverIcon = icon,
                    cropScale = scale,
                    cropPanX = panX,
                    cropPanY = panY,
                    coverShapeType = shapeType,
                    coverShapeDetail1 = d1,
                    coverShapeDetail2 = d2,
                    coverShapeDetail3 = d3,
                    coverShapeDetail4 = d4
                )
                showEditPlaylistDialog = false
            }
        )
    }
    if (showDeleteConfirmation && currentPlaylist != null) {
        val isCloud = currentPlaylist.source == "YOUTUBE"
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text(deletePlaylistConfirmTitle) },
            text = {
                Text(
                    if (isCloud) {
                        stringResource(R.string.delete_playlist_confirm_cloud_body, currentPlaylist.name)
                    } else {
                        deletePlaylistConfirmBody
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        playlistViewModel.deletePlaylist(currentPlaylist.id)
                        onDeletePlayListClick()
                        showDeleteConfirmation = false
                    }
                ) {
                    Text(stringResource(R.string.delete_action), color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }

    if (songToRemoveFromPlaylist != null && currentPlaylist != null) {
        val targetSong = songToRemoveFromPlaylist!!
        val isCloud = currentPlaylist.source == "YOUTUBE"
        AlertDialog(
            onDismissRequest = { songToRemoveFromPlaylist = null },
            title = { Text(stringResource(R.string.remove_song_from_playlist_confirm_title)) },
            text = {
                Text(
                    if (isCloud) {
                        stringResource(R.string.remove_song_from_playlist_confirm_cloud_body, targetSong.title, currentPlaylist.name)
                    } else {
                        stringResource(R.string.remove_song_from_playlist_confirm_body, targetSong.title, currentPlaylist.name)
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        playlistViewModel.removeSongFromPlaylist(currentPlaylist.id, targetSong.id)
                        playerViewModel.sendToast(context.getString(R.string.presentation_batch_e_cd_remove_from_playlist))
                        songToRemoveFromPlaylist = null
                    }
                ) {
                    Text(stringResource(R.string.remove_action), color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = {
                TextButton(onClick = { songToRemoveFromPlaylist = null }) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }

    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteIds) {
            derivedStateOf {
                currentSong?.let {
                    favoriteIds.contains(
                        it.id
                    )
                }
            }
        }.value ?: false

        if (currentSong != null) {
            SongInfoBottomSheet(
                song = currentSong,
                isFavorite = isFavorite,
                onToggleFavorite = {
                    scope.launch {
                        playerViewModel.toggleFavoriteSpecificSongSuspending(currentSong)
                        playlistViewModel.refreshCurrentPlaylist()
                    }
                },
                onDismiss = { showSongInfoBottomSheet = false },
                onPlaySong = {
                    playerViewModel.showAndPlaySong(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddToQueue = {
                    playerViewModel.addSongToQueue(currentSong) 
                    showSongInfoBottomSheet = false
                    playerViewModel.sendToast(toastAddedToQueue)
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    showSongInfoBottomSheet = false
                    playerViewModel.sendToast(toastPlayingNext)
                },
                onAddToPlayList = {
                    playlistSheetSongs = listOf(currentSong)
                    showSongInfoBottomSheet = false
                    showPlaylistBottomSheet = true
                },
                onDeleteFromDevice = playerViewModel::deleteFromDevice,
                onNavigateToAlbum = {
                    navController.navigateSafelyReplacing(
                        route = Screen.AlbumDetail.createRoute(currentSong.albumId),
                        patternToPop = Screen.AlbumDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtist = {
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(currentSong.artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtistById = { artistId ->
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToGenre = {},
                onEditSong = { newTitle, newArtist, newAlbum, newAlbumArtist, newComposer, newGenre, newLyrics, newTrackNumber, newDiscNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate ->
                    playerViewModel.editSongMetadata(
                        currentSong,
                        newTitle,
                        newArtist,
                        newAlbum,
                        newAlbumArtist,
                        newComposer,
                        newGenre,
                        newLyrics,
                        newTrackNumber,
                        newDiscNumber,
                        replayGainTrackGainDb,
                        replayGainAlbumGainDb,
                        coverArtUpdate
                    )
                },
                generateAiMetadata = { fields ->
                    playerViewModel.generateAiMetadata(currentSong, fields)
                },
                removeFromListTrigger = {
                    songToRemoveFromPlaylist = currentSong
                },
                isFromPlaylist = true
            )
        }
    }

    if (showPlaylistBottomSheet) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = playlistSheetSongs,
            onDismiss = {
                showPlaylistBottomSheet = false
            },
            currentPlaylistId = playlistId,
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
        )
    }

    val isSortSheetVisible by playerViewModel.isSortingSheetVisible.collectAsStateWithLifecycle()

    if (isSortSheetVisible) {
        val isManualMode = uiState.playlistSongsOrderMode is PlaylistSongsOrderMode.Manual
        val rawOption = uiState.currentPlaylistSongsSortOption
        val currentSortOption = if (isManualMode) {
            SortOption.SongDefaultOrder
        } else if (currentPlaylist != null) {
            rawOption
        } else {
            SortOption.SongTitleAZ
        }

        val songSortOptions = listOf(
            SortOption.SongDefaultOrder,
            SortOption.SongTitleAZ,
            SortOption.SongTitleZA,
            SortOption.SongArtist,
            SortOption.SongArtistDesc,
            SortOption.SongAlbum,
            SortOption.SongAlbumDesc,
            SortOption.SongDateAdded,
            SortOption.SongDateAddedAsc,
            SortOption.SongDuration,
            SortOption.SongDurationAsc
        )

        LibrarySortBottomSheet(
            title = sortSheetTitle,
            options = songSortOptions,
            selectedOption = currentSortOption,
            onDismiss = { playerViewModel.hideSortingSheet() },
            onOptionSelected = { option ->
                 playlistViewModel.sortPlaylistSongs(option)
                 playerViewModel.hideSortingSheet()
                 scope.launch {
                     kotlinx.coroutines.delay(100)
                     listState.animateScrollToItem(0)
                 }
            },
            onDirectionToggle = { option ->
                playlistViewModel.sortPlaylistSongs(option)
                scope.launch {
                    kotlinx.coroutines.delay(100)
                    listState.animateScrollToItem(0)
                }
            },
            showViewToggle = false 
        )
    }

    if (showExportSheet && currentPlaylist != null) {
        ExportPlaylistSheet(
            playlistName = currentPlaylist.name,
            onDismiss = { showExportSheet = false },
            onSaveM3u = {
                showExportSheet = false
                m3uExportLauncher.launch("${currentPlaylist.name}.m3u")
            },
            onSaveCsv = {
                showExportSheet = false
                csvExportLauncher.launch("${currentPlaylist.name}.csv")
            },
            onShareM3u = {
                showExportSheet = false
                playlistViewModel.sharePlaylist(currentPlaylist, asCsv = false, context)
            },
            onShareCsv = {
                showExportSheet = false
                playlistViewModel.sharePlaylist(currentPlaylist, asCsv = true, context)
            }
        )
    }
}


@Composable
private fun PlaylistActionItem(
    icon: Painter,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val containerColor = if (isDestructive) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val iconBgColor = if (isDestructive) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    }
    val iconTint = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val textColor = if (isDestructive) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(iconBgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = GoogleSansRounded),
            color = textColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenamePlaylistDialog(currentName: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var newName by remember { mutableStateOf(TextFieldValue(currentName)) }
    val renameTitle = stringResource(R.string.presentation_batch_b_rename_playlist_dialog_title)
    val newNameLabel = stringResource(R.string.presentation_batch_b_new_name)
    val renameAction = stringResource(R.string.action_rename)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(renameTitle) },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(newNameLabel) },
                shape = CircleShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (newName.text.isNotBlank()) onRename(newName.text) },
                enabled = newName.text.isNotBlank() && newName.text != currentName
            ) { Text(renameAction, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportPlaylistSheet(
    playlistName: String,
    onDismiss: () -> Unit,
    onSaveM3u: () -> Unit,
    onSaveCsv: () -> Unit,
    onShareM3u: () -> Unit,
    onShareCsv: () -> Unit,
) {
    var selectedCsv by remember { mutableStateOf(true) }

    val exportPlaylistTitle = stringResource(R.string.presentation_batch_b_export_playlist)
    val exportAsCsvLabel = stringResource(R.string.presentation_batch_b_export_as_csv)
    val exportAsCsvDesc = stringResource(R.string.presentation_batch_b_export_as_csv_desc)
    val exportAsM3uLabel = stringResource(R.string.presentation_batch_b_export_as_m3u)
    val exportAsM3uDesc = stringResource(R.string.presentation_batch_b_export_as_m3u_desc)
    val saveLabel = stringResource(R.string.presentation_batch_b_export_save)
    val shareLabel = stringResource(R.string.presentation_batch_b_export_share)
    val cancelLabel = stringResource(R.string.cancel)

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    SmoothModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = exportPlaylistTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = GoogleSansRounded,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
            )

            @Composable
            fun FormatTile(
                icon: androidx.compose.ui.graphics.painter.Painter,
                label: String,
                description: String,
                selected: Boolean,
                onClick: () -> Unit
            ) {
                val bgColor by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    label = "tileBg"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(bgColor)
                        .clickable(onClick = onClick)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = icon,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = GoogleSansRounded,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            FormatTile(
                icon = painterResource(R.drawable.rounded_attach_file_24),
                label = exportAsCsvLabel,
                description = exportAsCsvDesc,
                selected = selectedCsv,
                onClick = { selectedCsv = true }
            )

            FormatTile(
                icon = painterResource(R.drawable.rounded_queue_music_24),
                label = exportAsM3uLabel,
                description = exportAsM3uDesc,
                selected = !selectedCsv,
                onClick = { selectedCsv = false }
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1.15f),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(cancelLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                    onClick = { if (selectedCsv) onSaveCsv() else onSaveM3u() },
                    modifier = Modifier.weight(1.4f),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    shape = AbsoluteSmoothCornerShape(
                        cornerRadiusTL = 60.dp, smoothnessAsPercentTL = 60,
                        cornerRadiusTR = 14.dp, smoothnessAsPercentTR = 60,
                        cornerRadiusBL = 60.dp, smoothnessAsPercentBL = 60,
                        cornerRadiusBR = 14.dp, smoothnessAsPercentBR = 60
                    )
                ) {
                    Icon(painterResource(R.drawable.rounded_download_24), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(saveLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = { if (selectedCsv) onShareCsv() else onShareM3u() },
                    modifier = Modifier.weight(1.45f),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    shape = AbsoluteSmoothCornerShape(
                        cornerRadiusTL = 14.dp, smoothnessAsPercentTL = 60,
                        cornerRadiusTR = 60.dp, smoothnessAsPercentTR = 60,
                        cornerRadiusBL = 14.dp, smoothnessAsPercentBL = 60,
                        cornerRadiusBR = 60.dp, smoothnessAsPercentBR = 60
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = 90f }
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(shareLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

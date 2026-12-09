package com.saurav.pixelmusic.presentation.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.saurav.pixelmusic.presentation.components.PixelToast as Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.presentation.components.subcomps.AutoSizingTextToFill
import com.saurav.pixelmusic.utils.formatDuration
import com.saurav.pixelmusic.utils.shapes.RoundedStarShape
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.saurav.pixelmusic.data.ai.SongMetadata
import com.saurav.pixelmusic.data.media.CoverArtUpdate
import com.saurav.pixelmusic.ui.theme.MontserratFamily
import com.saurav.pixelmusic.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch

import androidx.compose.ui.graphics.TransformOrigin
import com.saurav.pixelmusic.presentation.screens.TabAnimation
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import com.saurav.pixelmusic.utils.AudioMetaUtils
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
@Suppress("UNUSED_PARAMETER")
fun SongInfoBottomSheet(
    song: Song,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    onPlaySong: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddNextToQueue: () -> Unit,
    onAddToPlayList: () -> Unit,
    onDeleteFromDevice: (activity: Activity, song: Song, onResult: (Boolean) -> Unit) -> Unit,
    onNavigateToAlbum: () -> Unit,
    onNavigateToArtist: () -> Unit,
    onNavigateToArtistById: (String) -> Unit = { _ -> onNavigateToArtist() },
    onNavigateToGenre: () -> Unit = {},
    onEditSong: (
        title: String,
        artist: String,
        album: String,
        albumArtist: String,
        composer: String,
        genre: String,
        lyrics: String,
        trackNumber: Int,
        discNumber: Int?,
        replayGainTrackGainDb: String,
        replayGainAlbumGainDb: String,
        coverArtUpdate: CoverArtUpdate?
    ) -> Unit,
    generateAiMetadata: suspend (List<String>) -> Result<SongMetadata>,
    removeFromListTrigger: () -> Unit,
    isFromPlaylist: Boolean = false,
    isGeneratingMetadata: Boolean = false,
    aiMetadataSuccess: Boolean = false,
    aiError: String? = null,
    onRetryMetadata: () -> Unit = {},
    songInfoViewModel: SongInfoBottomSheetViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    var showEditSheet by remember { mutableStateOf(false) }
    var showRingtoneTrimmerSheet by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    val audioMeta by songInfoViewModel.audioMeta.collectAsStateWithLifecycle()
    val resolvedArtists by songInfoViewModel.resolvedArtists.collectAsStateWithLifecycle()
    val evenCornerRadiusElems = 26.dp

    val listItemShape = remember {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = 20.dp, smoothnessAsPercentBR = 60, cornerRadiusBR = 20.dp,
            smoothnessAsPercentTL = 60, cornerRadiusTL = 20.dp, smoothnessAsPercentBL = 60,
            cornerRadiusBL = 20.dp, smoothnessAsPercentTR = 60
        )
    }
    val albumArtShape = remember(evenCornerRadiusElems) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = evenCornerRadiusElems, smoothnessAsPercentBR = 60, cornerRadiusBR = evenCornerRadiusElems,
            smoothnessAsPercentTL = 60, cornerRadiusTL = evenCornerRadiusElems, smoothnessAsPercentBL = 60,
            cornerRadiusBL = evenCornerRadiusElems, smoothnessAsPercentTR = 60
        )
    }
    val playButtonShape = remember(evenCornerRadiusElems) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = evenCornerRadiusElems, smoothnessAsPercentBR = 60, cornerRadiusBR = evenCornerRadiusElems,
            smoothnessAsPercentTL = 60, cornerRadiusTL = evenCornerRadiusElems, smoothnessAsPercentBL = 60,
            cornerRadiusBL = evenCornerRadiusElems, smoothnessAsPercentTR = 60
        )
    }

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { true }
    )

    val favoriteButtonCornerRadius by animateDpAsState(
        targetValue = if (isFavorite) evenCornerRadiusElems else 60.dp,
        animationSpec = tween(durationMillis = 300), label = "FavoriteCornerAnimation"
    )
    val favoriteButtonContainerColor by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(durationMillis = 300), label = "FavoriteContainerColorAnimation"
    )
    val favoriteButtonContentColor by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 300), label = "FavoriteContentColorAnimation"
    )
    val favoriteButtonShape = remember(favoriteButtonCornerRadius) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = favoriteButtonCornerRadius, smoothnessAsPercentBR = 60, cornerRadiusBR = favoriteButtonCornerRadius,
            smoothnessAsPercentTL = 60, cornerRadiusTL = favoriteButtonCornerRadius, smoothnessAsPercentBL = 60,
            cornerRadiusBL = favoriteButtonCornerRadius, smoothnessAsPercentTR = 60
        )
    }
    val infoSegmentContainerShape = remember {
        RoundedCornerShape(20.dp)
    }
    val infoSegmentItemShape = remember {
        RoundedCornerShape(8.dp)
    }

    val audioMetaLabel = remember(audioMeta) {
        val meta = audioMeta ?: return@remember null
        val formatLabel = AudioMetaUtils.mimeTypeToFormat(meta.mimeType)
            .takeIf { it != "-" }
            ?.uppercase(java.util.Locale.getDefault())
        val parts = buildList {
            meta.sampleRate?.takeIf { it > 0 }
                ?.let { add(String.format(java.util.Locale.US, "%.1f kHz", it / 1000.0)) }
            meta.bitrate?.takeIf { it > 0 }
                ?.let { add("${it / 1000} kbps") }
            formatLabel?.let { add(it) }
        }
        parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
    val songLocationInfo = remember(song.path, song.contentUriString) {
        songInfoViewModel.getSongLocationInfo(song)
    }

    LaunchedEffect(song.id) {
        songInfoViewModel.loadAudioMeta(song)
        songInfoViewModel.loadArtistsForSong(song)
    }

    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 2 })
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val currentColorScheme = MaterialTheme.colorScheme
    SmoothModalBottomSheet(
        onDismissRequest = {
            if (!showEditSheet && !showRingtoneTrimmerSheet) {
                onDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = currentColorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        MaterialTheme(
            colorScheme = currentColorScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            // AQUÍ APLICAMOS EL FIX: Anulamos la fábrica de overscroll para todo lo que esté aquí adentro
            CompositionLocalProvider(
                LocalOverscrollFactory provides null
            ) {
            val smoothDismiss = LocalSmoothDismiss.current
            val view = LocalView.current
            androidx.compose.runtime.DisposableEffect(view) {
                var parent = view.parent
                while (parent != null) {
                    if (parent is DialogWindowProvider) {
                        val window = parent.window
                        WindowCompat.setDecorFitsSystemWindows(window, false)
                        break
                    }
                    parent = parent.parent
                }
                onDispose { }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                    ) {
                        // Fila para la carátula del álbum y el título (Always visible)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SmartImage(crossfadeDurationMillis = 0, 
                                model = song.albumArtUriString,
                                contentDescription = stringResource(R.string.widget_album_art),
                                shape = albumArtShape,
                                modifier = Modifier.size(80.dp),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                AutoSizingTextToFill(
                                    modifier = Modifier.padding(end = 4.dp),
                                    fontWeight = FontWeight.Light,
                                    text = song.title
                                )
                            }
                            if (com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
                                FilledTonalIconButton(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(vertical = 6.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceBright,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    onClick = { showEditSheet = true },
                                ) {
                                    Icon(
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.cd_edit_song_metadata)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Swipeable Content
                    Box(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .wrapContentHeight()
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) { page ->
                            when (page) {
                                0 -> { // Options / Actions
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (!com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
                                            FilledTonalButton(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 66.dp),
                                                elevation = ButtonDefaults.filledTonalButtonElevation(),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                ),
                                                shape = CircleShape,
                                                onClick = {
                                                    playerViewModel.startMixFromSong(song)
                                                    smoothDismiss(null)
                                                }
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.rounded_shuffle_24),
                                                    contentDescription = "Start Mix from this",
                                                    modifier = Modifier.size(24.dp)
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Text(
                                                    text = "Start Mix from this",
                                                    fontFamily = GoogleSansRounded,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        run {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                MediumExtendedFloatingActionButton(
                                                    modifier = Modifier
                                                        .weight(0.5f)
                                                        .fillMaxHeight(),
                                                    onClick = { smoothDismiss { onPlaySong() } },
                                                    elevation = FloatingActionButtonDefaults.elevation(0.dp),
                                                    shape = playButtonShape,
                                                    icon = {
                                                        Icon(painterResource(R.drawable.rounded_play_arrow_filled_24), contentDescription = stringResource(R.string.cd_play_song_action))
                                                    },
                                                    text = {
                                                        Text(
                                                            modifier = Modifier.padding(end = 10.dp),
                                                            text = stringResource(R.string.play_playback)
                                                        )
                                                    }
                                                )

                                                FilledIconButton(
                                                    modifier = Modifier
                                                        .weight(0.25f)
                                                        .fillMaxHeight(),
                                                    onClick = onToggleFavorite,
                                                    shape = favoriteButtonShape,
                                                    colors = IconButtonDefaults.filledIconButtonColors(
                                                        containerColor = favoriteButtonContainerColor,
                                                        contentColor = favoriteButtonContentColor
                                                    )
                                                ) {
                                                    Icon(
                                                        modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                                                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                        contentDescription = stringResource(
                                                            if (isFavorite) R.string.cd_remove_from_favorites else R.string.cd_add_to_favorites
                                                        )
                                                    )
                                                }

                                                FilledTonalIconButton(
                                                    modifier = Modifier
                                                        .weight(0.25f)
                                                        .fillMaxHeight(),
                                                    onClick = {
                                                        try {
                                                            val isYtSong = !com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION && !song.youtubeId.isNullOrEmpty()
                                                            val link = if (isYtSong) {
                                                                "https://music.youtube.com/watch?v=${song.youtubeId}"
                                                            } else {
                                                                "https://pixelmusic.pages.dev"
                                                            }
                                                            
                                                            // Copy to clipboard
                                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                            val clip = ClipData.newPlainText(
                                                                if (isYtSong) "YouTube Music Link" else "GitHub Link",
                                                                link
                                                            )
                                                            clipboard.setPrimaryClip(clip)
                                                            Toast.makeText(
                                                                context,
                                                                if (isYtSong) "YouTube Music link copied to clipboard" else "App link copied to clipboard",
                                                                Toast.LENGTH_SHORT
                                                            ).show()

                                                            // Share the text link
                                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                                type = "text/plain"
                                                                putExtra(Intent.EXTRA_TEXT, "${song.title} — ${song.displayArtist}\n🎵 $link")
                                                            }
                                                            context.startActivity(
                                                                Intent.createChooser(
                                                                    shareIntent,
                                                                    context.getString(R.string.song_info_share_chooser_title)
                                                                )
                                                            )
                                                        } catch (e: Exception) {
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.error_share_song_format, e.localizedMessage ?: ""),
                                                                Toast.LENGTH_LONG
                                                            ).show()
                                                        }
                                                    },
                                                    shape = CircleShape
                                                ) {
                                                    Icon(
                                                        modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                                                        imageVector = Icons.Rounded.Share,
                                                        contentDescription = stringResource(R.string.cd_share_song_file)
                                                    )
                                                }
                                            }
                                        }
                                        run {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                FilledTonalButton(
                                                    modifier = Modifier
                                                        .weight(0.6f)
                                                        .heightIn(min = 66.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 0.dp),
                                                    shape = CircleShape,
                                                    onClick = { smoothDismiss { onAddToQueue() } }
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.rounded_queue_music_24),
                                                        contentDescription = stringResource(R.string.cd_add_to_queue)
                                                    )
                                                    Spacer(Modifier.width(14.dp))
                                                    Text(stringResource(R.string.action_add_to_queue))
                                                }
                                                FilledTonalButton(
                                                    modifier = Modifier
                                                        .weight(0.4f)
                                                        .heightIn(min = 66.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.tertiary,
                                                        contentColor = MaterialTheme.colorScheme.onTertiary
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 0.dp),
                                                    shape = CircleShape,
                                                    onClick = { smoothDismiss { onAddNextToQueue() } }
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.rounded_queue_music_24),
                                                        contentDescription = stringResource(R.string.cd_play_next_in_queue)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(stringResource(R.string.action_queue_next))
                                                }
                                            }
                                        }

                                        run {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                FilledTonalButton(
                                                    modifier = Modifier
                                                        .weight(0.5f)
                                                        .heightIn(min = 66.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                                    ),
                                                    shape = CircleShape,
                                                    onClick = { smoothDismiss { onAddToPlayList() } }
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.rounded_playlist_add_24),
                                                        contentDescription = stringResource(R.string.cd_add_to_playlist)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(stringResource(R.string.shortcut_playlist_short))
                                                }

                                                if (isFromPlaylist || com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
                                                    FilledTonalButton(
                                                        modifier = Modifier
                                                            .weight(0.5f)
                                                            .heightIn(min = 66.dp),
                                                        colors = ButtonDefaults.filledTonalButtonColors(
                                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                                        ),
                                                        shape = CircleShape,
                                                        onClick = {
                                                            if (isFromPlaylist) {
                                                                smoothDismiss { removeFromListTrigger() }
                                                            } else {
                                                                (context as? Activity)?.let { activity ->
                                                                    onDeleteFromDevice(activity, song) { result ->
                                                                        if (result) {
                                                                            smoothDismiss(null)
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(R.drawable.rounded_delete_forever_24),
                                                            contentDescription = stringResource(if (isFromPlaylist) R.string.presentation_batch_e_cd_remove_from_playlist else R.string.delete_action)
                                                        )
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(
                                                            stringResource(if (isFromPlaylist) R.string.presentation_batch_e_cd_remove_from_playlist else R.string.delete_action),
                                                            maxLines = 1,
                                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                        )
                                                    }
                                                } else {
                                                    FilledTonalButton(
                                                        modifier = Modifier
                                                            .weight(0.5f)
                                                            .heightIn(min = 66.dp),
                                                        colors = ButtonDefaults.filledTonalButtonColors(
                                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                        ),
                                                        shape = CircleShape,
                                                        onClick = {
                                                            playerViewModel.downloadSelectedSongs(listOf(song))
                                                            smoothDismiss(null)
                                                        }
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(R.drawable.rounded_download_24),
                                                            contentDescription = "Download"
                                                        )
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(
                                                            "Download",
                                                            maxLines = 1,
                                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
                                            FilledTonalButton(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 60.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                                ),
                                                shape = CircleShape,
                                                onClick = { showRingtoneTrimmerSheet = true }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Notifications,
                                                    contentDescription = stringResource(R.string.player_option_set_ringtone)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(stringResource(R.string.player_option_set_ringtone))
                                            }
                                        }

                                        if (isFromPlaylist && !com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
                                            FilledTonalButton(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 60.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                ),
                                                shape = CircleShape,
                                                onClick = {
                                                    playerViewModel.downloadSelectedSongs(listOf(song))
                                                    smoothDismiss(null)
                                                }
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.rounded_download_24),
                                                    contentDescription = "Download"
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("Download")
                                            }
                                        }

                                        if (!com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
                                            val interestedIds by playerViewModel.interestedSongIds.collectAsStateWithLifecycle()
                                            val notInterestedIds by playerViewModel.notInterestedSongIds.collectAsStateWithLifecycle()
                                            val isInterested = song.id in interestedIds
                                            val isNotInterested = song.id in notInterestedIds

                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                FilledTonalButton(
                                                    modifier = Modifier
                                                        .weight(0.5f)
                                                        .heightIn(min = 66.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = if (isInterested) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                        contentColor = if (isInterested) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                                    ),
                                                    shape = CircleShape,
                                                    onClick = {
                                                        if (isInterested) {
                                                            playerViewModel.clearSongInterest(song.id)
                                                            Toast.show(context, R.string.toast_interest_cleared)
                                                        } else {
                                                            playerViewModel.markSongInterested(song)
                                                            Toast.show(context, R.string.toast_marked_interested, type = PixelToastType.FAVORITE)
                                                        }
                                                        smoothDismiss(null)
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.ThumbUp,
                                                        contentDescription = stringResource(R.string.action_interested)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        stringResource(R.string.action_interested),
                                                        fontFamily = GoogleSansRounded,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }

                                                FilledTonalButton(
                                                    modifier = Modifier
                                                        .weight(0.5f)
                                                        .heightIn(min = 66.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = if (isNotInterested) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                        contentColor = if (isNotInterested) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                                    ),
                                                    shape = CircleShape,
                                                    onClick = {
                                                        if (isNotInterested) {
                                                            playerViewModel.clearSongInterest(song.id)
                                                            Toast.show(context, R.string.toast_interest_cleared)
                                                        } else {
                                                            playerViewModel.markSongNotInterested(song)
                                                            Toast.show(context, R.string.toast_marked_not_interested)
                                                        }
                                                        smoothDismiss(null)
                                                    }
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.rounded_thumb_down_24),
                                                        contentDescription = stringResource(R.string.action_not_interested)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        stringResource(R.string.action_not_interested),
                                                        fontFamily = GoogleSansRounded,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }



                                        Spacer(Modifier.navigationBarsPadding().height(80.dp))
                                    }
                                }
                                1 -> { // Details / Info
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(infoSegmentContainerShape),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_info_label_duration),
                                                supporting = formatDuration(song.duration),
                                                icon = ImageVector.vectorResource(R.drawable.rounded_schedule_24),
                                                iconDescription = stringResource(R.string.cd_duration_icon),
                                                shape = infoSegmentItemShape,
                                            )

                                            if (!song.genre.isNullOrEmpty()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_field_genre),
                                                    supporting = song.genre,
                                                    icon = ImageVector.vectorResource(R.drawable.rounded_music_note_24),
                                                    iconDescription = stringResource(R.string.cd_genre_icon),
                                                    shape = infoSegmentItemShape,
                                                )
                                            }

                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_field_album),
                                                supporting = song.album,
                                                icon = ImageVector.vectorResource(R.drawable.rounded_album_24),
                                                iconDescription = stringResource(R.string.cd_album_icon),
                                                shape = infoSegmentItemShape,
                                                onClick = { smoothDismiss { onNavigateToAlbum() } },
                                            )

                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_field_artist),
                                                supporting = song.displayArtist,
                                                icon = Icons.Rounded.Person,
                                                iconDescription = stringResource(R.string.cd_artist_icon),
                                                shape = infoSegmentItemShape,
                                                onClick = {
                                                    if (song.artists.size > 1) {
                                                        showArtistPicker = true
                                                    } else {
                                                        val primary = song.primaryArtist
                                                        smoothDismiss {
                                                            onNavigateToArtistById(primary.channelId ?: primary.id.toString())
                                                        }
                                                    }
                                                },
                                            )

                                            if (!audioMetaLabel.isNullOrEmpty()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_info_label_song_metadata),
                                                    supporting = audioMetaLabel,
                                                    icon = Icons.Rounded.Info,
                                                    iconDescription = stringResource(R.string.cd_audio_format_icon),
                                                    shape = infoSegmentItemShape,
                                                )
                                            }

                                            SongInfoSegmentedListItem(
                                                headline = songLocationInfo.label,
                                                supporting = songLocationInfo.value,
                                                icon = ImageVector.vectorResource(
                                                    if (songLocationInfo.isCloud) R.drawable.rounded_cloud_24 else R.drawable.rounded_audio_file_24
                                                ),
                                                iconDescription = stringResource(
                                                    if (songLocationInfo.isCloud) {
                                                        R.string.cd_provider_icon
                                                    } else {
                                                        R.string.cd_file_icon
                                                    }
                                                ),
                                                shape = infoSegmentItemShape,
                                            )
                                        }
                                        Spacer(Modifier.navigationBarsPadding().height(80.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Tab Bar
                PrimaryTabRow(
                    selectedTabIndex = pagerState.currentPage,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(5.dp),
                    containerColor = Color.Transparent,
                    divider = {},
                    indicator = {}
                ) {
                    TabAnimation(
                        index = 0,
                        title = stringResource(R.string.song_info_tab_options),
                        selectedIndex = pagerState.currentPage,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        },
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.cd_options),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.song_info_tab_options_badge),
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    TabAnimation(
                        index = 1,
                        title = stringResource(R.string.song_info_tab_details),
                        selectedIndex = pagerState.currentPage,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(1)
                            }
                        },
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = stringResource(R.string.cd_details_tab),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.song_info_tab_info_badge),
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
        RingtoneTrimmerSheet(
            visible = showRingtoneTrimmerSheet,
            song = song,
            onPauseMainPlayer = {
                if (playerViewModel.stablePlayerState.value.isPlaying) {
                    playerViewModel.playPause()
                }
            },
            onDismiss = { showRingtoneTrimmerSheet = false }
        )

        EditSongSheet(
            visible = showEditSheet,
            song = song,
            onDismiss = { showEditSheet = false },
            onSave = { title, artist, album, albumArtist, composer, genre, lyrics, trackNumber, discNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArt ->
                onEditSong(
                    title,
                    artist,
                    album,
                    albumArtist,
                    composer,
                    genre,
                    lyrics,
                    trackNumber,
                    discNumber,
                    replayGainTrackGainDb,
                    replayGainAlbumGainDb,
                    coverArt
                )
                showEditSheet = false
            },
        )
    }

    val artistPickerSheetState = androidx.compose.material3.rememberBottomSheetState(
        initialValue = androidx.compose.material3.SheetValue.Hidden,
        enabledValues = setOf(androidx.compose.material3.SheetValue.Hidden, androidx.compose.material3.SheetValue.Expanded)
    )
    if (showArtistPicker && resolvedArtists.isNotEmpty()) {
        com.saurav.pixelmusic.presentation.components.player.PlayerArtistPickerBottomSheet(
            song = song,
            artists = resolvedArtists,
            sheetState = artistPickerSheetState,
            onDismiss = { showArtistPicker = false },
            onArtistClick = { artist ->
                                showArtistPicker = false
                                onNavigateToArtistById(artist.channelId ?: artist.id.toString())
                            }
        )
    }
}

@Composable
private fun SongInfoSegmentedListItem(
    headline: String,
    supporting: String,
    icon: ImageVector,
    iconDescription: String,
    shape: Shape,
    onClick: (() -> Unit)? = null,
) {
    val modifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .let { baseModifier ->
            if (onClick != null) {
                baseModifier.clickable(onClick = onClick)
            } else {
                baseModifier
            }
        }

    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(headline) },
            supportingContent = { Text(supporting) },
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = iconDescription,
                )
            }
        )
    }
}

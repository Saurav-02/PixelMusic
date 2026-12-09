package com.saurav.pixelmusic.presentation.components.player.styles

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.model.Lyrics
import com.saurav.pixelmusic.presentation.components.LocalMaterialTheme
import com.saurav.pixelmusic.presentation.components.SmartImage
import com.saurav.pixelmusic.presentation.components.expressiveTapColorWave
import com.saurav.pixelmusic.presentation.components.lyrics.PixelMusicSyncedLyricsView
import com.saurav.pixelmusic.presentation.components.player.AodSourceArtStyle
import com.saurav.pixelmusic.presentation.components.player.ArtworkMorphTracker
import com.saurav.pixelmusic.presentation.components.player.LayoutCoordsHolder
import com.saurav.pixelmusic.presentation.components.player.MarqueeSyncState
import com.saurav.pixelmusic.presentation.components.player.MorphElementBounds
import com.saurav.pixelmusic.presentation.components.player.SharedPlayerMarqueeText
import com.saurav.pixelmusic.presentation.components.player.captureRootCoords
import com.saurav.pixelmusic.presentation.components.player.captureUntransformedBounds
import com.saurav.pixelmusic.presentation.components.scoped.rememberSmoothProgress
import com.saurav.pixelmusic.presentation.viewmodel.PlayerSheetState
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import com.saurav.pixelmusic.utils.formatDuration
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class DynamicPillShape(
    private val rxPx: Float,
    private val ryPx: Float
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline = Outline.Rounded(
        RoundRect(
            left = 0f,
            top = 0f,
            right = size.width,
            bottom = size.height,
            cornerRadius = CornerRadius(rxPx, ryPx)
        )
    )
}

/**
 * Isolated Now Playing Style: Lyric Stage
 *
 * Rich dynamic album-tinted full-bleed canvas with:
 * - Centered live synced lyrics stage (reusing PixelMusicSyncedLyricsView with soft vertical fades)
 *   where tapping opens the full Lyrics sheet, falling back to MaterialShapes.Cookie9Sided artwork
 * - Centered bold song title & artist morphing smoothly from the MiniPlayer
 * - Asymmetric 2-row Material 3 Expressive transport grid:
 *   Row 1: Giant pill Play/Pause text button (Material You corner morphing only) + Cookie9Sided Next
 *   Row 2: Cookie9Sided Previous + interactive Expressive Dotted Seek Bar
 * - Bottom 5-button connected tonal pill dock (Lyrics sheet, Favorite, Audio Output/Cast, Queue, More)
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun LyricStagePlayerLayout(
    params: PlayerStyleParams,
    modifier: Modifier = Modifier
) {
    val baseTheme = LocalMaterialTheme.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val haptics = LocalHapticFeedback.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val (optimizedArtUri, resolvedTitle, resolvedArtist) = rememberResolvedArtAndMeta(
        song = params.song,
        currentSongArtists = params.currentSongArtists,
        albumArtQuality = params.albumArtQuality
    )

    // Follow the active player/app Material 3 color scheme (Dynamic Album Art, App Theme, Light & Dark)
    val canvasColor by animateColorAsState(
        targetValue = baseTheme.primaryContainer,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "lyricStageCanvas"
    )
    val miniSheetSurfaceColor = baseTheme.primaryContainer
    val miniOnSurfaceColor = baseTheme.onPrimaryContainer
    val miniPlayBgColor = baseTheme.primary
    val miniPlayContentColor = baseTheme.onPrimary
    val miniSkipBgColor = baseTheme.onPrimary
    val miniSkipContentColor = baseTheme.primary

    val onCanvasColor by animateColorAsState(
        targetValue = baseTheme.onPrimaryContainer,
        animationSpec = tween(durationMillis = 360),
        label = "lyricStageOnCanvas"
    )
    val onCanvasMuted = onCanvasColor.copy(alpha = 0.68f)
    val accentColor by animateColorAsState(
        targetValue = baseTheme.primary,
        animationSpec = tween(durationMillis = 360),
        label = "lyricStageAccent"
    )
    val onAccentColor by animateColorAsState(
        targetValue = baseTheme.onPrimary,
        animationSpec = tween(durationMillis = 360),
        label = "lyricStageOnAccent"
    )
    val skipContainerColor by animateColorAsState(
        targetValue = lerpColor(baseTheme.primaryContainer, baseTheme.onPrimaryContainer, 0.14f),
        animationSpec = tween(durationMillis = 360),
        label = "lyricStageSkipBg"
    )
    val skipIconTint by animateColorAsState(
        targetValue = baseTheme.onPrimaryContainer,
        animationSpec = tween(durationMillis = 360),
        label = "lyricStageSkipTint"
    )
    val tonalSurfaceColor = onCanvasColor.copy(alpha = 0.11f)
    val tonalActiveColor = accentColor
    val playPillBg = accentColor
    val playPillTextColor = onAccentColor

    val skipCookieShape = MaterialShapes.Cookie9Sided.toShape()
    val artworkCookieShape = MaterialShapes.Cookie9Sided.toShape()

    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }
    val miniArtSizePx = remember(density) { with(density) { 44.dp.toPx() } }
    val miniArtOffsetPx = remember(density) { with(density) { 10.dp.toPx() } }
    val slideOffsetPx = remember(density) { with(density) { 22.dp.toPx() } }
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val rootCoordsHolder = remember { LayoutCoordsHolder() }
    val artBounds = params.aodSourceBounds?.artBounds ?: remember { MorphElementBounds() }
    val morphTracker = remember { ArtworkMorphTracker() }

    params.aodSourceBounds?.let { bounds ->
        bounds.artStyle = AodSourceArtStyle.STANDARD_ROUNDED
        bounds.washColor = canvasColor
        bounds.topShadowHeightDp = 0f
    }

    val isPlaying = params.isPlayingProvider()
    val isFavorite = params.isFavoriteProvider()
    val lyrics = params.lyricsProvider()
    val hasSyncedLyrics = !lyrics?.synced.isNullOrEmpty()
    val hasPlainLyrics = !lyrics?.plain.isNullOrEmpty()
    val showingLyrics = hasSyncedLyrics || hasPlainLyrics

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val t = morphTracker.evaluate(params.expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                drawRect(lerpColor(miniSheetSurfaceColor, canvasColor, t))
            }
            .captureRootCoords(rootCoordsHolder)
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LyricStageHeroArea(
                    optimizedArtUri = optimizedArtUri,
                    resolvedTitle = resolvedTitle,
                    lyrics = lyrics,
                    showingLyrics = showingLyrics,
                    isPlaying = isPlaying,
                    artworkShape = artworkCookieShape,
                    params = params,
                    rootCoordsHolder = rootCoordsHolder,
                    artBounds = artBounds,
                    morphTracker = morphTracker,
                    miniArtSizePx = miniArtSizePx,
                    miniArtOffsetPx = miniArtOffsetPx,
                    onCanvasColor = onCanvasColor,
                    onCanvasMuted = onCanvasMuted,
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                )

                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(4.dp))

                    LyricStageCenteredSongInfo(
                        title = resolvedTitle,
                        artist = resolvedArtist,
                        onCanvasColor = onCanvasColor,
                        onCanvasMuted = onCanvasMuted,
                        miniTitleColor = miniOnSurfaceColor,
                        miniArtistColor = miniOnSurfaceColor.copy(alpha = 0.72f),
                        screenWidthPx = screenWidthPx,
                        rootCoordsHolder = rootCoordsHolder,
                        morphTracker = morphTracker,
                        params = params,
                        titleSizeSp = 28f
                    )

                    LyricStageControlGrid(
                        params = params,
                        isPlaying = isPlaying,
                        playPillBg = playPillBg,
                        playPillTextColor = playPillTextColor,
                        miniPlayBgColor = miniPlayBgColor,
                        miniPlayContentColor = miniPlayContentColor,
                        miniSkipBgColor = miniSkipBgColor,
                        miniSkipContentColor = miniSkipContentColor,
                        skipContainerColor = skipContainerColor,
                        skipIconTint = skipIconTint,
                        accentColor = accentColor,
                        onCanvasColor = onCanvasColor,
                        onCanvasMuted = onCanvasMuted,
                        cookieShape = skipCookieShape,
                        screenWidthPx = screenWidthPx,
                        rootCoordsHolder = rootCoordsHolder,
                        morphTracker = morphTracker,
                        buttonHeight = 68.dp
                    )

                    LyricStageConnectedBottomDock(
                        showingLyrics = showingLyrics,
                        isFavorite = isFavorite,
                        isCastActive = params.isCastActive,
                        isBluetoothActive = params.isBluetoothActive,
                        tonalSurfaceColor = tonalSurfaceColor,
                        tonalActiveColor = tonalActiveColor,
                        onCanvasColor = onCanvasColor,
                        onActiveColor = onAccentColor,
                        morphTracker = morphTracker,
                        expansionFractionProvider = params.expansionFractionProvider,
                        aodTransitionProgressProvider = params.aodTransitionProgressProvider,
                        slideOffsetPx = slideOffsetPx,
                        onLyricsClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            params.onLyricsClick()
                        },
                        onFavoriteToggle = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            params.onFavoriteToggle()
                        },
                        onCastClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            params.onCastClick()
                        },
                        onQueueClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            params.onQueueClick()
                        },
                        onMoreClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            params.onMoreOptionsClick()
                        }
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(
                        start = 22.dp,
                        end = 22.dp,
                        top = 12.dp,
                        bottom = navBarBottomPadding + 14.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // TOP STAGE: Centered Live Synced Lyrics (tap opens full Lyrics sheet)
                LyricStageHeroArea(
                    optimizedArtUri = optimizedArtUri,
                    resolvedTitle = resolvedTitle,
                    lyrics = lyrics,
                    showingLyrics = showingLyrics,
                    isPlaying = isPlaying,
                    artworkShape = artworkCookieShape,
                    params = params,
                    rootCoordsHolder = rootCoordsHolder,
                    artBounds = artBounds,
                    morphTracker = morphTracker,
                    miniArtSizePx = miniArtSizePx,
                    miniArtOffsetPx = miniArtOffsetPx,
                    onCanvasColor = onCanvasColor,
                    onCanvasMuted = onCanvasMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                Spacer(modifier = Modifier.height(14.dp))

                // CENTER METADATA: Bold Centered Title & Artist
                LyricStageCenteredSongInfo(
                    title = resolvedTitle,
                    artist = resolvedArtist,
                    onCanvasColor = onCanvasColor,
                    onCanvasMuted = onCanvasMuted,
                    miniTitleColor = miniOnSurfaceColor,
                    miniArtistColor = miniOnSurfaceColor.copy(alpha = 0.72f),
                    screenWidthPx = screenWidthPx,
                    rootCoordsHolder = rootCoordsHolder,
                    morphTracker = morphTracker,
                    params = params,
                    titleSizeSp = 33f
                )

                Spacer(modifier = Modifier.height(26.dp))

                // ASYMMETRIC 2-ROW EXPRESSIVE TRANSPORT & DOTTED SEEK BAR
                LyricStageControlGrid(
                    params = params,
                    isPlaying = isPlaying,
                    playPillBg = playPillBg,
                    playPillTextColor = playPillTextColor,
                    miniPlayBgColor = miniPlayBgColor,
                    miniPlayContentColor = miniPlayContentColor,
                    miniSkipBgColor = miniSkipBgColor,
                    miniSkipContentColor = miniSkipContentColor,
                    skipContainerColor = skipContainerColor,
                    skipIconTint = skipIconTint,
                    accentColor = accentColor,
                    onCanvasColor = onCanvasColor,
                    onCanvasMuted = onCanvasMuted,
                    cookieShape = skipCookieShape,
                    screenWidthPx = screenWidthPx,
                    rootCoordsHolder = rootCoordsHolder,
                    morphTracker = morphTracker,
                    buttonHeight = 78.dp
                )

                Spacer(modifier = Modifier.height(26.dp))

                // BOTTOM 5-BUTTON EXPRESSIVE CONNECTED PILL DOCK
                LyricStageConnectedBottomDock(
                    showingLyrics = showingLyrics,
                    isFavorite = isFavorite,
                    isCastActive = params.isCastActive,
                    isBluetoothActive = params.isBluetoothActive,
                    tonalSurfaceColor = tonalSurfaceColor,
                    tonalActiveColor = tonalActiveColor,
                    onCanvasColor = onCanvasColor,
                    onActiveColor = onAccentColor,
                    morphTracker = morphTracker,
                    expansionFractionProvider = params.expansionFractionProvider,
                    aodTransitionProgressProvider = params.aodTransitionProgressProvider,
                    slideOffsetPx = slideOffsetPx,
                    onLyricsClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        params.onLyricsClick()
                    },
                    onFavoriteToggle = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        params.onFavoriteToggle()
                    },
                    onCastClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        params.onCastClick()
                    },
                    onQueueClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        params.onQueueClick()
                    },
                    onMoreClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        params.onMoreOptionsClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun LyricStageHeroArea(
    optimizedArtUri: String,
    resolvedTitle: String,
    lyrics: Lyrics?,
    showingLyrics: Boolean,
    isPlaying: Boolean,
    artworkShape: Shape,
    params: PlayerStyleParams,
    rootCoordsHolder: LayoutCoordsHolder,
    artBounds: MorphElementBounds,
    morphTracker: ArtworkMorphTracker,
    miniArtSizePx: Float,
    miniArtOffsetPx: Float,
    onCanvasColor: Color,
    onCanvasMuted: Color,
    modifier: Modifier = Modifier
) {
    val syncedListState = rememberLazyListState()
    val syncedLines = lyrics?.synced.orEmpty()
    val plainLines = remember(lyrics?.plain) {
        lyrics?.plain?.filter { it.isNotBlank() }.orEmpty()
    }
    val verticalFadeBrush = remember {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.16f to Color.Black,
            0.84f to Color.Black,
            1.0f to Color.Transparent
        )
    }

    val showMorphingArt by remember(showingLyrics, params.expansionFractionProvider) {
        derivedStateOf { !showingLyrics || params.expansionFractionProvider() < 0.7f }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // Persistent MiniPlayer-to-Full-Screen morphing artwork layer:
        // When no lyrics exist, it lands directly in the Cookie9Sided frame.
        // When lyrics exist, it smoothly morphs out as the lyrics stage fades in.
        Box(
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .aspectRatio(1f)
                .captureUntransformedBounds(rootCoordsHolder, artBounds)
                .graphicsLayer {
                    val s = morphTracker.evaluate(params.expansionFractionProvider())
                    val destX = if (artBounds.hasBounds) artBounds.offset.x else miniArtOffsetPx
                    val destY = if (artBounds.hasBounds) artBounds.offset.y else miniArtOffsetPx
                    val fullW = size.width.coerceAtLeast(1f)
                    val fullH = size.height.coerceAtLeast(1f)
                    val curW = lerp(miniArtSizePx, fullW, s.sizeT)
                    val curH = lerp(miniArtSizePx, fullH, s.sizeT)
                    val baseScaleX = (curW / fullW) * s.overshootScale
                    val baseScaleY = (curH / fullH) * s.overshootScale

                    val lyricsHideFactor = if (showingLyrics) {
                        (1f - ((s.sizeT - 0.15f) / 0.45f)).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                    val aodFade = if (params.aodTransitionProgressProvider() > 0.001f) 0f else 1f

                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = baseScaleX
                    scaleY = baseScaleY
                    translationX = (miniArtOffsetPx - destX) * (1f - s.posT)
                    translationY = (miniArtOffsetPx - destY) * (1f - s.posT)
                    alpha = lyricsHideFactor * aodFade
                    shape = if (s.sizeT < 0.25f) CircleShape else artworkShape
                    clip = true
                }
                .styleArtworkGestures(
                    aodScreenEnabled = params.aodScreenEnabled,
                    onEnterAodScreen = params.onEnterAodScreen
                )
        ) {
            if (showMorphingArt) {
                SmartImage(
                    model = optimizedArtUri,
                    contentDescription = resolvedTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Centered Live Lyrics Stage with soft top/bottom fade — tapping opens full Lyrics sheet
        if (showingLyrics) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = morphTracker.evaluate(params.expansionFractionProvider())
                        val aodFade = (1f - params.aodTransitionProgressProvider() * 2.2f).coerceIn(0f, 1f)
                        val enterAlpha = ((s.sizeT - 0.30f) / 0.55f).coerceIn(0f, 1f)
                        alpha = enterAlpha * aodFade
                        translationY = (1f - enterAlpha) * 20.dp.toPx()
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = verticalFadeBrush,
                            blendMode = BlendMode.DstIn
                        )
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = params.onLyricsClick
                    )
            ) {
                if (syncedLines.isNotEmpty()) {
                    PixelMusicSyncedLyricsView(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 56.dp, bottom = 56.dp),
                        lines = syncedLines,
                        listState = syncedListState,
                        playbackPositionFlow = params.playbackPositionFlow,
                        lyricsSyncOffset = params.lyricsSyncOffset,
                        positionOverrideMs = null,
                        accentColor = onCanvasColor,
                        contentColor = onCanvasColor,
                        providerName = lyrics?.providerName,
                        lyricsAlignment = "center",
                        showTranslationPref = true,
                        showRomanizationPref = true,
                        performanceModeEnabled = false,
                        immersiveMode = false,
                        isPlaying = isPlaying,
                        blurStrength = 1.6f,
                        onLineClick = { _ ->
                            params.onLyricsClick()
                        }
                    )
                } else if (plainLines.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = params.onLyricsClick
                            ),
                        contentPadding = PaddingValues(vertical = 48.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        items(plainLines) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = GoogleSansRounded,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 21.sp,
                                    lineHeight = 30.sp,
                                    color = onCanvasColor.copy(alpha = 0.88f)
                                ),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = params.onLyricsClick
                                )
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No lyrics available",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = GoogleSansRounded,
                                color = onCanvasMuted
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricStageCenteredSongInfo(
    title: String,
    artist: String,
    onCanvasColor: Color,
    onCanvasMuted: Color,
    miniTitleColor: Color,
    miniArtistColor: Color,
    screenWidthPx: Float,
    rootCoordsHolder: LayoutCoordsHolder,
    morphTracker: ArtworkMorphTracker,
    params: PlayerStyleParams,
    titleSizeSp: Float
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val songInfoBounds = params.aodSourceBounds?.songInfoBounds ?: remember { MorphElementBounds() }
    val miniSongInfoLeftPx = remember(density) { with(density) { 66.dp.toPx() } }
    val miniSongInfoTopPx = remember(density) { with(density) { 13.5.dp.toPx() } }
    val miniReservedWidthPx = remember(density) { with(density) { 210.dp.toPx() } }
    val artistSpacerPx = remember(density) { with(density) { 4.dp.toPx() } }

    val artistSizeSp = 18f
    val baseTitleMiniScale = remember(titleSizeSp) { (15f / titleSizeSp).coerceIn(0.42f, 0.72f) }
    val baseArtistMiniScale = remember(artistSizeSp) { (13f / artistSizeSp).coerceIn(0.65f, 1.0f) }
    val artistCounterScale = remember(baseTitleMiniScale, baseArtistMiniScale) {
        (baseArtistMiniScale / baseTitleMiniScale).coerceIn(1f, 1.85f)
    }

    val titleStyle = MaterialTheme.typography.headlineLarge.copy(
        fontFamily = GoogleSansRounded,
        fontWeight = FontWeight.Bold,
        fontSize = titleSizeSp.sp,
        lineHeight = (titleSizeSp + 6f).sp,
        color = Color.White
    )
    val artistStyle = MaterialTheme.typography.titleMedium.copy(
        fontFamily = GoogleSansRounded,
        fontWeight = FontWeight.Medium,
        fontSize = artistSizeSp.sp,
        lineHeight = (artistSizeSp + 4f).sp,
        color = Color.White
    )

    val titleIntrinsicWidthPx = remember(title, titleSizeSp, density) {
        textMeasurer.measure(text = title, style = titleStyle, maxLines = 1, softWrap = false).size.width.toFloat()
    }
    val artistIntrinsicWidthPx = remember(artist, artistSizeSp, density) {
        textMeasurer.measure(text = artist, style = artistStyle, maxLines = 1, softWrap = false).size.width.toFloat()
    }
    var containerWidthPx by remember { mutableFloatStateOf(0f) }

    val fallbackTitleMarquee = remember { MarqueeSyncState() }
    val fallbackArtistMarquee = remember { MarqueeSyncState() }
    val shouldRunMarquee by remember(params.expansionFractionProvider, params.aodTransitionProgressProvider) {
        derivedStateOf {
            params.expansionFractionProvider() > 0.004f &&
                params.aodTransitionProgressProvider() <= 0.001f
        }
    }
    val shouldRunMarqueeProvider = remember(params.expansionFractionProvider, params.aodTransitionProgressProvider) {
        { params.expansionFractionProvider() > 0.004f && params.aodTransitionProgressProvider() <= 0.001f }
    }
    val morphFractionProvider = remember(morphTracker, params.expansionFractionProvider) {
        { morphTracker.evaluate(params.expansionFractionProvider()).sizeT }
    }
    val miniAvailableWidthPxProvider = remember(params.aodSourceBounds, rootCoordsHolder, screenWidthPx, miniReservedWidthPx) {
        {
            val measuredMiniW = params.aodSourceBounds?.miniSongInfoWidthPx ?: 0f
            if (measuredMiniW > 0f) {
                measuredMiniW
            } else {
                val sheetW = rootCoordsHolder.widthPx.takeIf { it > 0f } ?: screenWidthPx
                (sheetW - miniReservedWidthPx).coerceAtLeast(60f)
            }
        }
    }
    val fullAvailableWidthPxProvider = remember(songInfoBounds, rootCoordsHolder, screenWidthPx) {
        {
            val boundW = songInfoBounds.size.width.toFloat()
            val curRootW = rootCoordsHolder.widthPx.takeIf { it > 0f } ?: screenWidthPx
            val deltaW = (screenWidthPx - curRootW).coerceAtLeast(0f)
            if (boundW > 0f) boundW + deltaW else 0f
        }
    }
    val titleScaleProvider = remember(morphTracker, params.expansionFractionProvider, baseTitleMiniScale) {
        { lerp(baseTitleMiniScale, 1f, morphTracker.evaluate(params.expansionFractionProvider()).sizeT) }
    }
    val artistScaleProvider = remember(morphTracker, params.expansionFractionProvider, baseArtistMiniScale) {
        { lerp(baseArtistMiniScale, 1f, morphTracker.evaluate(params.expansionFractionProvider()).sizeT) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { containerWidthPx = it.width.toFloat() }
            .captureUntransformedBounds(rootCoordsHolder, songInfoBounds)
            .graphicsLayer {
                val s = morphTracker.evaluate(params.expansionFractionProvider())
                val destX = if (songInfoBounds.hasBounds) songInfoBounds.offset.x else miniSongInfoLeftPx
                val destY = if (songInfoBounds.hasBounds) songInfoBounds.offset.y else miniSongInfoTopPx
                val scale = lerp(baseTitleMiniScale, 1f, s.sizeT)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = (miniSongInfoLeftPx - destX) * (1f - s.posT)
                translationY = (miniSongInfoTopPx - destY) * (1f - s.posT)
                alpha = if (params.aodTransitionProgressProvider() > 0.001f) 0f else 1f
            },
        horizontalAlignment = Alignment.Start
    ) {
        // Title: single SharedPlayerMarqueeText (no duplicate marqueeState conflict for long names)
        // gliding smoothly from left-aligned MiniPlayer to centered Lyric Stage with GPU color morph
        SharedPlayerMarqueeText(
            text = title,
            style = titleStyle,
            marqueeState = params.aodSourceBounds?.titleMarquee ?: fallbackTitleMarquee,
            shouldRunMarquee = shouldRunMarquee,
            shouldRunMarqueeProvider = shouldRunMarqueeProvider,
            morphFractionProvider = morphFractionProvider,
            miniAvailableWidthPxProvider = miniAvailableWidthPxProvider,
            fullAvailableWidthPxProvider = fullAvailableWidthPxProvider,
            localScaleProvider = titleScaleProvider,
            baseMiniScale = baseTitleMiniScale,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val s = morphTracker.evaluate(params.expansionFractionProvider())
                    val cw = containerWidthPx.takeIf { it > 0f } ?: size.width
                    val centerOffset = ((cw - titleIntrinsicWidthPx) * 0.5f).coerceAtLeast(0f)
                    translationX = centerOffset * s.sizeT
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val t = morphTracker.evaluate(params.expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                    drawRect(
                        color = lerpColor(miniTitleColor, onCanvasColor, t),
                        blendMode = BlendMode.SrcIn
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = params.onTitleClick
                )
        )

        Spacer(modifier = Modifier.height(4.dp))

        // Artist: single counter-scaled SharedPlayerMarqueeText matching MiniPlayer 13.sp -> Lyric Stage 18.sp
        SharedPlayerMarqueeText(
            text = artist,
            style = artistStyle,
            marqueeState = params.aodSourceBounds?.artistMarquee ?: fallbackArtistMarquee,
            shouldRunMarquee = shouldRunMarquee,
            shouldRunMarqueeProvider = shouldRunMarqueeProvider,
            morphFractionProvider = morphFractionProvider,
            miniAvailableWidthPxProvider = miniAvailableWidthPxProvider,
            fullAvailableWidthPxProvider = fullAvailableWidthPxProvider,
            localScaleProvider = artistScaleProvider,
            baseMiniScale = baseArtistMiniScale,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val s = morphTracker.evaluate(params.expansionFractionProvider())
                    val artistScale = lerp(artistCounterScale, 1f, s.sizeT)
                    val cw = containerWidthPx.takeIf { it > 0f } ?: size.width
                    val centerOffset = ((cw - artistIntrinsicWidthPx) * 0.5f).coerceAtLeast(0f)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = artistScale
                    scaleY = artistScale
                    translationX = centerOffset * s.sizeT
                    translationY = -artistSpacerPx * (1f - s.sizeT)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val t = morphTracker.evaluate(params.expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                    drawRect(
                        color = lerpColor(miniArtistColor, onCanvasMuted, t),
                        blendMode = BlendMode.SrcIn
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = params.onArtistClick
                )
        )
    }
}

@Composable
private fun LyricStageControlGrid(
    params: PlayerStyleParams,
    isPlaying: Boolean,
    playPillBg: Color,
    playPillTextColor: Color,
    miniPlayBgColor: Color,
    miniPlayContentColor: Color,
    miniSkipBgColor: Color,
    miniSkipContentColor: Color,
    skipContainerColor: Color,
    skipIconTint: Color,
    accentColor: Color,
    onCanvasColor: Color,
    onCanvasMuted: Color,
    cookieShape: Shape,
    screenWidthPx: Float,
    rootCoordsHolder: LayoutCoordsHolder,
    morphTracker: ArtworkMorphTracker,
    buttonHeight: Dp
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val miniBtnSizePx = remember(density) { with(density) { 36.dp.toPx() } }
    val miniBtnTopPx = remember(density) { with(density) { 14.dp.toPx() } }
    val miniEndPadPx = remember(density) { with(density) { 12.dp.toPx() } }
    val miniGapPx = remember(density) { with(density) { 8.dp.toPx() } }
    val miniIconSizePx = remember(density) { with(density) { 22.dp.toPx() } }

    val playBounds = params.aodSourceBounds?.playBounds ?: remember { MorphElementBounds() }
    val nextBounds = params.aodSourceBounds?.nextBounds ?: remember { MorphElementBounds() }
    val prevBounds = params.aodSourceBounds?.prevBounds ?: remember { MorphElementBounds() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = if (params.aodTransitionProgressProvider() > 0.001f) 0f else 1f
            },
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // ROW 1: Giant White Pill Play/Pause + MaterialShapes.Cookie9Sided Next Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LyricStagePlayPausePill(
                isPlaying = isPlaying,
                isMuteMode = params.isMuteMode,
                isMuted = params.isMuted,
                containerColor = playPillBg,
                contentColor = playPillTextColor,
                miniContainerColor = miniPlayBgColor,
                miniContentColor = miniPlayContentColor,
                height = buttonHeight,
                elementBounds = playBounds,
                rootCoordsHolder = rootCoordsHolder,
                morphTracker = morphTracker,
                expansionFractionProvider = params.expansionFractionProvider,
                screenWidthPx = screenWidthPx,
                miniBtnSizePx = miniBtnSizePx,
                miniBtnTopPx = miniBtnTopPx,
                miniEndPadPx = miniEndPadPx,
                miniGapPx = miniGapPx,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    params.onPlayPause()
                },
                modifier = Modifier.weight(1f)
            )

            LyricStageCookieSkipButton(
                iconRes = R.drawable.rounded_skip_next_filled_24,
                contentDescription = "Next",
                shape = cookieShape,
                size = buttonHeight,
                containerColor = skipContainerColor,
                iconTint = skipIconTint,
                miniContainerColor = miniSkipBgColor,
                miniIconTint = miniSkipContentColor,
                slot = MiniTransportSlot.NEXT,
                elementBounds = nextBounds,
                rootCoordsHolder = rootCoordsHolder,
                morphTracker = morphTracker,
                expansionFractionProvider = params.expansionFractionProvider,
                screenWidthPx = screenWidthPx,
                miniBtnSizePx = miniBtnSizePx,
                miniBtnTopPx = miniBtnTopPx,
                miniEndPadPx = miniEndPadPx,
                miniGapPx = miniGapPx,
                miniIconSizePx = miniIconSizePx,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    params.onNext()
                }
            )
        }

        // ROW 2: MaterialShapes.Cookie9Sided Previous Button + Expressive Dotted Seek Bar & Timestamps
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LyricStageCookieSkipButton(
                iconRes = R.drawable.rounded_skip_previous_filled_24,
                contentDescription = "Previous",
                shape = cookieShape,
                size = buttonHeight,
                containerColor = skipContainerColor,
                iconTint = skipIconTint,
                miniContainerColor = miniSkipBgColor,
                miniIconTint = miniSkipContentColor,
                slot = MiniTransportSlot.PREVIOUS,
                elementBounds = prevBounds,
                rootCoordsHolder = rootCoordsHolder,
                morphTracker = morphTracker,
                expansionFractionProvider = params.expansionFractionProvider,
                screenWidthPx = screenWidthPx,
                miniBtnSizePx = miniBtnSizePx,
                miniBtnTopPx = miniBtnTopPx,
                miniEndPadPx = miniEndPadPx,
                miniGapPx = miniGapPx,
                miniIconSizePx = miniIconSizePx,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    params.onPrevious()
                }
            )

            LyricStageDottedSeekBar(
                params = params,
                rootCoordsHolder = rootCoordsHolder,
                morphTracker = morphTracker,
                activeDotColor = accentColor,
                inactiveDotColor = onCanvasColor.copy(alpha = 0.24f),
                thumbColor = accentColor,
                timeTextColor = onCanvasMuted,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LyricStagePlayPausePill(
    isPlaying: Boolean,
    isMuteMode: Boolean,
    isMuted: Boolean,
    containerColor: Color,
    contentColor: Color,
    miniContainerColor: Color,
    miniContentColor: Color,
    height: Dp,
    elementBounds: MorphElementBounds,
    rootCoordsHolder: LayoutCoordsHolder,
    morphTracker: ArtworkMorphTracker,
    expansionFractionProvider: () -> Float,
    screenWidthPx: Float,
    miniBtnSizePx: Float,
    miniBtnTopPx: Float,
    miniEndPadPx: Float,
    miniGapPx: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Material You corner morphing only: always full pill at rest, morphing pill -> rounded-rect -> pill on tap/press
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val coroutineScope = rememberCoroutineScope()
    var isTapMorphing by remember { mutableStateOf(false) }
    var tapMorphJob by remember { mutableStateOf<Job?>(null) }

    val cornerRadius by animateDpAsState(
        targetValue = if (isPressed || isTapMorphing) 20.dp else 44.dp,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "lyricPlayCorner"
    )
    val pillShape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .height(height)
            .captureUntransformedBounds(rootCoordsHolder, elementBounds)
            .graphicsLayer {
                val s = morphTracker.evaluate(expansionFractionProvider())
                val cw = rootCoordsHolder.widthPx.takeIf { it > 0f } ?: screenWidthPx
                val miniNextLeftPx = (cw - miniEndPadPx - miniBtnSizePx).coerceAtLeast(0f)
                val miniPlayLeftPx = (miniNextLeftPx - miniGapPx - miniBtnSizePx).coerceAtLeast(0f)
                val destX = elementBounds.offset.x
                val destY = elementBounds.offset.y
                val curW = lerp(miniBtnSizePx, size.width, s.sizeT)
                val curH = lerp(miniBtnSizePx, size.height, s.sizeT)
                val sx = if (size.width > 0f) (curW / size.width).coerceAtLeast(0.01f) else 1f
                val sy = if (size.height > 0f) (curH / size.height).coerceAtLeast(0.01f) else 1f
                val miniCornerPx = if (isPlaying) 11.dp.toPx() else 18.dp.toPx()
                val fullCornerPx = cornerRadius.toPx()
                val visualRadiusPx = lerp(miniCornerPx, fullCornerPx, s.sizeT)

                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = sx
                scaleY = sy
                translationX = (miniPlayLeftPx - destX) * (1f - s.posT)
                translationY = (miniBtnTopPx - destY) * (1f - s.posT)
                shape = DynamicPillShape(
                    rxPx = visualRadiusPx / sx,
                    ryPx = visualRadiusPx / sy
                )
                clip = true
            }
            .drawBehind {
                val t = morphTracker.evaluate(expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                drawRect(lerpColor(miniContainerColor, containerColor, t))
            }
            .expressiveTapColorWave(
                waveColor = contentColor.copy(alpha = 0.18f),
                shape = pillShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    tapMorphJob?.cancel()
                    isTapMorphing = true
                    tapMorphJob = coroutineScope.launch {
                        delay(170L)
                        isTapMorphing = false
                    }
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        // Counter-scaled content container so neither the MiniPlayer icon nor Play/Pause text distorts
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = morphTracker.evaluate(expansionFractionProvider())
                    val curW = lerp(miniBtnSizePx, size.width, s.sizeT)
                    val curH = lerp(miniBtnSizePx, size.height, s.sizeT)
                    val sx = if (size.width > 0f) (curW / size.width).coerceAtLeast(0.01f) else 1f
                    val sy = if (size.height > 0f) (curH / size.height).coerceAtLeast(0.01f) else 1f
                    scaleX = 1f / sx
                    scaleY = 1f / sy
                },
            contentAlignment = Alignment.Center
        ) {
            // MiniPlayer Play/Pause icon (fades out cleanly as pill expands)
            val miniIconRes = when {
                isMuteMode -> if (isMuted) R.drawable.rounded_volume_off_filled_24 else R.drawable.rounded_volume_up_filled_24
                isPlaying -> R.drawable.rounded_pause_filled_24
                else -> R.drawable.rounded_play_arrow_filled_24
            }
            Icon(
                imageVector = ImageVector.vectorResource(miniIconRes),
                contentDescription = null,
                tint = miniContentColor,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        val t = morphTracker.evaluate(expansionFractionProvider()).sizeT
                        alpha = ((0.42f - t) / 0.28f).coerceIn(0f, 1f)
                    }
            )

            // Full-screen Play/Pause text label (fades in cleanly once pill has room)
            val label = when {
                isMuteMode -> if (isMuted) "Unmute" else "Mute"
                isPlaying -> "Pause"
                else -> "Play"
            }
            Box(
                modifier = Modifier.graphicsLayer {
                    val t = morphTracker.evaluate(expansionFractionProvider()).sizeT
                    alpha = ((t - 0.36f) / 0.34f).coerceIn(0f, 1f)
                },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = label,
                    contentAlignment = Alignment.Center,
                    transitionSpec = {
                        val goingToPause = targetState == "Pause" || targetState == "Mute"
                        val dir = if (goingToPause) 1 else -1
                        (slideInVertically(
                            animationSpec = tween(durationMillis = 200, delayMillis = 50, easing = FastOutSlowInEasing),
                            initialOffsetY = { (it * 0.45f * dir).toInt() }
                        ) + fadeIn(
                            animationSpec = tween(durationMillis = 170, delayMillis = 50, easing = FastOutSlowInEasing)
                        )) togetherWith (slideOutVertically(
                            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
                            targetOffsetY = { (-it * 0.45f * dir).toInt() }
                        ) + fadeOut(
                            animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing)
                        )) using SizeTransform(clip = false)
                    },
                    label = "lyricPlayPauseLabel"
                ) { currentLabel ->
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = GoogleSansRounded,
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp,
                            color = contentColor
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricStageCookieSkipButton(
    iconRes: Int,
    contentDescription: String,
    shape: Shape,
    size: Dp,
    containerColor: Color,
    iconTint: Color,
    miniContainerColor: Color,
    miniIconTint: Color,
    slot: MiniTransportSlot,
    elementBounds: MorphElementBounds,
    rootCoordsHolder: LayoutCoordsHolder,
    morphTracker: ArtworkMorphTracker,
    expansionFractionProvider: () -> Float,
    screenWidthPx: Float,
    miniBtnSizePx: Float,
    miniBtnTopPx: Float,
    miniEndPadPx: Float,
    miniGapPx: Float,
    miniIconSizePx: Float,
    onClick: () -> Unit
) {
    val density = LocalDensity.current
    val fullBtnPx = remember(density, size) { with(density) { size.toPx().coerceAtLeast(1f) } }
    val fullIconPx = remember(density) { with(density) { 28.dp.toPx().coerceAtLeast(1f) } }
    val currentOnClick by rememberUpdatedState(onClick)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "cookieSkipPressScale"
    )

    Box(
        modifier = Modifier
            .size(size)
            .captureUntransformedBounds(rootCoordsHolder, elementBounds)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = { currentOnClick() }
            )
            .graphicsLayer {
                val s = morphTracker.evaluate(expansionFractionProvider())
                val cw = rootCoordsHolder.widthPx.takeIf { it > 0f } ?: screenWidthPx
                val miniNextLeftPx = (cw - miniEndPadPx - miniBtnSizePx).coerceAtLeast(0f)
                val miniPlayLeftPx = (miniNextLeftPx - miniGapPx - miniBtnSizePx).coerceAtLeast(0f)
                val miniPrevLeftPx = (miniPlayLeftPx - miniGapPx - miniBtnSizePx).coerceAtLeast(0f)
                val miniLeftPx = if (slot == MiniTransportSlot.NEXT) miniNextLeftPx else miniPrevLeftPx
                val destX = elementBounds.offset.x
                val destY = elementBounds.offset.y
                val curSize = lerp(miniBtnSizePx, this.size.width, s.sizeT)
                val baseScale = if (this.size.width > 0f) (curSize / this.size.width).coerceAtLeast(0.01f) else 1f
                val finalScale = baseScale * pressScale

                transformOrigin = if (s.sizeT >= 0.98f) TransformOrigin.Center else TransformOrigin(0f, 0f)
                scaleX = finalScale
                scaleY = finalScale
                translationX = (miniLeftPx - destX) * (1f - s.posT)
                translationY = (miniBtnTopPx - destY) * (1f - s.posT)
                this.shape = if (s.sizeT < 0.22f) CircleShape else shape
                clip = true
            }
            .drawBehind {
                val t = morphTracker.evaluate(expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                drawRect(lerpColor(miniContainerColor, containerColor, t))
            },
        contentAlignment = Alignment.Center
    ) {
        val iconVector = ImageVector.vectorResource(iconRes)

        // Counter-scaled icon smoothly morphing from MiniPlayer 22dp (miniIconTint) to 28dp (iconTint)
        Box(
            modifier = Modifier.graphicsLayer {
                val s = morphTracker.evaluate(expansionFractionProvider())
                val curSize = lerp(miniBtnSizePx, fullBtnPx, s.sizeT)
                val baseScale = (curSize / fullBtnPx).coerceAtLeast(0.01f)
                val visualIconScale = lerp(miniIconSizePx / fullIconPx, 1f, s.sizeT) / baseScale
                scaleX = visualIconScale
                scaleY = visualIconScale
            },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = null,
                tint = miniIconTint,
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        val t = morphTracker.evaluate(expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                        alpha = 1f - t
                    }
            )
            Icon(
                imageVector = iconVector,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        val t = morphTracker.evaluate(expansionFractionProvider()).sizeT.coerceIn(0f, 1f)
                        alpha = t
                    }
            )
        }
    }
}

@Composable
private fun LyricStageDottedSeekBar(
    params: PlayerStyleParams,
    rootCoordsHolder: LayoutCoordsHolder,
    morphTracker: ArtworkMorphTracker,
    activeDotColor: Color,
    inactiveDotColor: Color,
    thumbColor: Color,
    timeTextColor: Color,
    modifier: Modifier = Modifier
) {
    val isVisible by remember(params.expansionFractionProvider) {
        derivedStateOf { params.expansionFractionProvider() > 0.01f }
    }
    val isExpanded by remember(params.currentSheetState, params.expansionFractionProvider) {
        derivedStateOf {
            params.currentSheetState == PlayerSheetState.EXPANDED && params.expansionFractionProvider() >= 0.995f
        }
    }
    val shouldRunRealtimeUpdates = params.allowRealtimeUpdates && isVisible

    val reportedDuration = params.totalDurationValue.coerceAtLeast(0L)
    val hintDuration = params.song.duration.coerceAtLeast(0L)
    val displayDurationValue = when {
        reportedDuration <= 0L && hintDuration <= 0L -> 0L
        reportedDuration <= 0L -> hintDuration
        hintDuration <= 0L -> reportedDuration
        abs(reportedDuration - hintDuration) <= 1500L -> reportedDuration
        else -> minOf(reportedDuration, hintDuration)
    }
    val durationForCalc = displayDurationValue.coerceAtLeast(1L)

    val (smoothProgressState, _) = rememberSmoothProgress(
        isPlayingProvider = params.isPlayingProvider,
        currentPositionProvider = params.currentPositionProvider,
        totalDuration = displayDurationValue,
        songId = params.song.id,
        sampleWhilePlayingMs = if (isExpanded) 180L else 320L,
        sampleWhilePausedMs = 800L,
        isVisible = shouldRunRealtimeUpdates
    )

    var sliderDragValue by remember(params.song.id) { mutableStateOf<Float?>(null) }
    var targetSeekFraction by remember(params.song.id) { mutableFloatStateOf(-1f) }
    var lastSeekFinishedTime by remember(params.song.id) { mutableLongStateOf(0L) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(params.song.id) {
        sliderDragValue = null
        targetSeekFraction = -1f
        lastSeekFinishedTime = 0L
    }

    LaunchedEffect(params.song.id) {
        snapshotFlow { smoothProgressState.value }.collect { progress ->
            if (sliderDragValue != null) return@collect
            val target = targetSeekFraction
            if (target < 0f) return@collect
            val elapsed = System.currentTimeMillis() - lastSeekFinishedTime
            if (abs(progress - target) < 0.025f || elapsed > 1200L) {
                targetSeekFraction = -1f
            }
        }
    }

    val displayFraction = (
        sliderDragValue
            ?: if (targetSeekFraction >= 0f) targetSeekFraction else smoothProgressState.value
    ).coerceIn(0f, 1f)
    params.aodSourceBounds?.currentSeekProgress = displayFraction

    val displayedPositionMs = (displayFraction * durationForCalc).roundToLong()
    val progressBounds = params.aodSourceBounds?.progressBounds ?: remember { MorphElementBounds() }
    val thumbScale by animateFloatAsState(
        targetValue = if (sliderDragValue != null) 1.24f else 1f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "dottedThumbScale"
    )
    val haptics = LocalHapticFeedback.current
    val latestDurationForCalc by rememberUpdatedState(durationForCalc)

    Column(
        modifier = modifier
            .graphicsLayer {
                val aodFade = (1f - params.aodTransitionProgressProvider() * 2.2f).coerceIn(0f, 1f)
                val a = morphTracker.evaluate(params.expansionFractionProvider()).nonArtAlpha * aodFade
                alpha = a
                translationY = (1f - a) * 14.dp.toPx()
            },
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .captureUntransformedBounds(rootCoordsHolder, progressBounds)
                .onSizeChanged { size: IntSize ->
                    trackWidthPx = size.width.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(params.song.id) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        targetSeekFraction = frac
                        lastSeekFinishedTime = System.currentTimeMillis()
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        params.onSeek((frac * latestDurationForCalc).roundToLong())
                    }
                }
                .pointerInput(params.song.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            sliderDragValue = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            sliderDragValue = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val committed = sliderDragValue ?: return@detectHorizontalDragGestures
                            targetSeekFraction = committed
                            lastSeekFinishedTime = System.currentTimeMillis()
                            sliderDragValue = null
                            params.onSeek((committed * latestDurationForCalc).roundToLong())
                        },
                        onDragCancel = {
                            sliderDragValue = null
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dotCount = 14
                val thumbBaseRadius = 11.dp.toPx()
                val thumbRadius = thumbBaseRadius * thumbScale
                val activeDotRadius = 3.8.dp.toPx()
                val inactiveDotRadius = 2.9.dp.toPx()

                val startX = thumbBaseRadius
                val endX = (size.width - thumbBaseRadius).coerceAtLeast(startX + 1f)
                val span = endX - startX
                val centerY = size.height * 0.5f
                val thumbX = startX + span * displayFraction

                for (i in 0 until dotCount) {
                    val dotFraction = i.toFloat() / (dotCount - 1).toFloat()
                    val dotX = startX + span * dotFraction
                    val distToThumb = abs(dotX - thumbX)
                    if (distToThumb < thumbRadius * 1.15f) continue

                    val isElapsed = dotX < thumbX
                    drawCircle(
                        color = if (isElapsed) activeDotColor else inactiveDotColor,
                        radius = if (isElapsed) activeDotRadius else inactiveDotRadius,
                        center = Offset(dotX, centerY)
                    )
                }

                drawCircle(
                    color = thumbColor,
                    radius = thumbRadius,
                    center = Offset(thumbX, centerY)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isVisible) formatDuration(displayedPositionMs) else "--:--",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansRounded,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = timeTextColor
                )
            )

            Text(
                text = if (isVisible) formatDuration(displayDurationValue) else "--:--",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansRounded,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = timeTextColor
                )
            )
        }
    }
}

@Composable
private fun LyricStageConnectedBottomDock(
    showingLyrics: Boolean,
    isFavorite: Boolean,
    isCastActive: Boolean,
    isBluetoothActive: Boolean,
    tonalSurfaceColor: Color,
    tonalActiveColor: Color,
    onCanvasColor: Color,
    onActiveColor: Color,
    morphTracker: ArtworkMorphTracker,
    expansionFractionProvider: () -> Float,
    aodTransitionProgressProvider: () -> Float,
    slideOffsetPx: Float,
    onLyricsClick: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onCastClick: () -> Unit,
    onQueueClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val castIconRes = when {
        isCastActive -> R.drawable.rounded_cast_24
        isBluetoothActive -> R.drawable.rounded_bluetooth_24
        else -> R.drawable.rounded_mobile_speaker_24
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .graphicsLayer {
                val aodFade = (1f - aodTransitionProgressProvider() * 2.2f).coerceIn(0f, 1f)
                val a = morphTracker.evaluate(expansionFractionProvider()).nonArtAlpha * aodFade
                alpha = a
                translationY = (1f - a) * slideOffsetPx
            },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ConnectedDockSegment(
            iconRes = R.drawable.rounded_lyrics_24,
            contentDescription = "Lyrics",
            isActive = showingLyrics,
            isFirst = true,
            isLast = false,
            activeBg = tonalActiveColor,
            inactiveBg = tonalSurfaceColor,
            activeIconTint = onActiveColor,
            inactiveIconTint = onCanvasColor,
            onClick = onLyricsClick,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )

        ConnectedDockSegment(
            iconRes = if (isFavorite) R.drawable.round_favorite_24 else R.drawable.rounded_favorite_24,
            contentDescription = "Favorite",
            isActive = isFavorite,
            isFirst = false,
            isLast = false,
            activeBg = tonalActiveColor,
            inactiveBg = tonalSurfaceColor,
            activeIconTint = onActiveColor,
            inactiveIconTint = onCanvasColor,
            onClick = onFavoriteToggle,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )

        ConnectedDockSegment(
            iconRes = castIconRes,
            contentDescription = "Audio Output",
            isActive = isCastActive || isBluetoothActive,
            isFirst = false,
            isLast = false,
            activeBg = tonalActiveColor,
            inactiveBg = tonalSurfaceColor,
            activeIconTint = onActiveColor,
            inactiveIconTint = onCanvasColor,
            onClick = onCastClick,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )

        ConnectedDockSegment(
            iconRes = R.drawable.rounded_queue_music_24,
            contentDescription = "Queue",
            isActive = false,
            isFirst = false,
            isLast = false,
            activeBg = tonalActiveColor,
            inactiveBg = tonalSurfaceColor,
            activeIconTint = onActiveColor,
            inactiveIconTint = onCanvasColor,
            onClick = onQueueClick,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )

        ConnectedDockSegment(
            iconRes = R.drawable.rounded_more_vert_24,
            contentDescription = "More options",
            isActive = false,
            isFirst = false,
            isLast = true,
            activeBg = tonalActiveColor,
            inactiveBg = tonalSurfaceColor,
            activeIconTint = onActiveColor,
            inactiveIconTint = onCanvasColor,
            onClick = onMoreClick,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun ConnectedDockSegment(
    iconRes: Int,
    contentDescription: String,
    isActive: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    activeBg: Color,
    inactiveBg: Color,
    activeIconTint: Color,
    inactiveIconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (isActive) activeBg else inactiveBg,
        animationSpec = tween(220),
        label = "dockSegBg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isActive) activeIconTint else inactiveIconTint,
        animationSpec = tween(220),
        label = "dockSegTint"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (isActive) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "dockSegScale"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isActive) 18.dp else 11.dp,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "dockSegCorner"
    )
    val startR = if (isFirst) 29.dp else innerCorner
    val endR = if (isLast) 29.dp else innerCorner
    val shape = RoundedCornerShape(
        topStart = startR,
        bottomStart = startR,
        topEnd = endR,
        bottomEnd = endR
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor, shape)
            .expressiveTapColorWave(
                waveColor = iconTint.copy(alpha = 0.22f),
                shape = shape
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
    }
}

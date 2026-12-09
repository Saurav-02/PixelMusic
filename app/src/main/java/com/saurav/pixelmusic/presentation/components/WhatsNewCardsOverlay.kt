@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.saurav.pixelmusic.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saurav.pixelmusic.BuildConfig
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import kotlin.math.abs

enum class WhatsNewIconType {
    WRAPPED,
    SPARKLES,
    MUSIC_NOTE,
    WAVEFORM,
    PALETTE,
    ROCKET
}

data class WhatsNewFeatureCard(
    val id: String,
    val pillLabel: String,
    val title: String,
    val description: String,
    val imageUrl: String? = null,
    val iconType: WhatsNewIconType = WhatsNewIconType.SPARKLES,
    val accentIndex: Int = 0
)

data class WhatsNewOverlayState(
    val isVisible: Boolean = false,
    val versionName: String = BuildConfig.VERSION_NAME,
    val cards: List<WhatsNewFeatureCard> = emptyList()
)

object WhatsNewOverlayController {
    private val _state = MutableStateFlow(WhatsNewOverlayState())
    val state: StateFlow<WhatsNewOverlayState> = _state.asStateFlow()

    fun show(versionName: String, rawChangelog: String?) {
        val effectiveChangelog = rawChangelog
            ?.takeIf { it.isNotBlank() && !it.startsWith("Welcome to the latest version", ignoreCase = true) }
            ?: BuildConfig.LOCAL_WHATS_NEW
        val cards = buildWhatsNewCards(versionName, effectiveChangelog)
        _state.value = WhatsNewOverlayState(
            isVisible = true,
            versionName = versionName,
            cards = cards
        )
    }

    fun dismiss() {
        _state.value = _state.value.copy(isVisible = false)
    }
}

private fun buildWhatsNewCards(versionName: String, rawChangelog: String?): List<WhatsNewFeatureCard> {
    val parsed = parseChangelogToCards(versionName, rawChangelog)
    if (parsed.isNotEmpty()) return parsed

    return if (BuildConfig.IS_OFFLINE_EDITION) {
        listOf(
            WhatsNewFeatureCard(
                id = "offline_wrapped",
                pillLabel = "NEW",
                title = "Pixel Wrapped",
                description = "Relive your top tracks, favorite artists, and listening persona right inside the Offline edition.",
                iconType = WhatsNewIconType.WRAPPED,
                accentIndex = 0
            ),
            WhatsNewFeatureCard(
                id = "offline_ringtone",
                pillLabel = "AUDIO TOOLS",
                title = "Ringtone Trimmer",
                description = "Trim any local track with precision waveform handles and set it directly as your ringtone.",
                iconType = WhatsNewIconType.WAVEFORM,
                accentIndex = 1
            ),
            WhatsNewFeatureCard(
                id = "offline_art",
                pillLabel = "LIBRARY",
                title = "Online Cover Art Fetcher",
                description = "Missing album art? Fetch crisp artwork for your local songs straight from the song editor.",
                iconType = WhatsNewIconType.PALETTE,
                accentIndex = 2
            )
        )
    } else {
        listOf(
            WhatsNewFeatureCard(
                id = "ytm_wrapped",
                pillLabel = "NEW",
                title = "Pixel Wrapped",
                description = "Your offline and YouTube Music plays come together in a rich, animated year-in-review story.",
                iconType = WhatsNewIconType.WRAPPED,
                accentIndex = 0
            ),
            WhatsNewFeatureCard(
                id = "ytm_sync",
                pillLabel = "LIBRARY & SYNC",
                title = "Seamless Sync",
                description = "Pull-to-refresh your library for instant background YouTube Music syncing and smoother playback.",
                iconType = WhatsNewIconType.MUSIC_NOTE,
                accentIndex = 1
            ),
            WhatsNewFeatureCard(
                id = "ytm_expressive",
                pillLabel = "DESIGN",
                title = "Material Expressive",
                description = "Refined animations, tonal surfaces, and smoother transitions across every screen.",
                iconType = WhatsNewIconType.PALETTE,
                accentIndex = 2
            )
        )
    }
}

private fun parseChangelogToCards(versionName: String, rawChangelog: String?): List<WhatsNewFeatureCard> {
    if (rawChangelog.isNullOrBlank()) return emptyList()
    val cards = mutableListOf<WhatsNewFeatureCard>()
    var pendingImageUrl: String? = null
    val iconCycle = WhatsNewIconType.entries

    val lines = rawChangelog.lines()
    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.matches(Regex("^-{3,}|_{3,}|\\*{3,}$"))) continue

        val lower = line.lowercase()
        if (lower.contains("pixelmusic.pages.dev") || lower.contains("download page") || lower.contains("apk page")) {
            continue
        }

        val mdImg = Regex("""^!\[.*?\]\((https?://[^\s)]+)\)""").find(line)?.groupValues?.getOrNull(1)
        val htmlImg = Regex("""^<img\s+[^>]*src=["'](https?://[^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.getOrNull(1)
        val directImg = Regex("""^(https?://[^\s]+?\.(?:png|jpg|jpeg|webp|gif|svg)(?:\?[^\s]*)?)$""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.getOrNull(1)
        val mediaUrl = mdImg ?: htmlImg ?: directImg
        if (mediaUrl != null) {
            if (cards.isNotEmpty() && cards.last().imageUrl == null) {
                cards[cards.lastIndex] = cards.last().copy(imageUrl = mediaUrl)
            } else {
                pendingImageUrl = mediaUrl
            }
            continue
        }

        val plainHeaderCheck = line.replace("*", "").replace("#", "").trim().lowercase()
        if (plainHeaderCheck.startsWith("what's new") ||
            (line.startsWith("#") && line.length < 40 && line.contains("v", ignoreCase = true))
        ) {
            continue
        }

        val cleaned = line
            .removePrefix("- ")
            .removePrefix("* ")
            .removePrefix("• ")
            .replace(Regex("^#+\\s*"), "")
            .trim()
        if (cleaned.length < 6) continue

        val boldColonSplit = Regex("""^(?:[^\p{L}\p{N}]+\s*)?\*\*(.+?)\*\*\s*(.+)$""").find(cleaned)
        val colonSplit = Regex("""^([^:]{3,44}):\s+(.+)$""").find(cleaned.replace("**", ""))

        val (rawTitle, rawDesc) = when {
            boldColonSplit != null -> {
                val t = boldColonSplit.groupValues[1].trim().trimEnd(':', '-', '–', '—')
                val d = boldColonSplit.groupValues[2].trim().trimStart(':', '-', '–', '—', ' ')
                t to d
            }
            colonSplit != null -> colonSplit.groupValues[1].trim() to colonSplit.groupValues[2].trim()
            else -> {
                val plain = cleaned.replace("**", "")
                val words = plain.split(" ")
                if (words.size > 5) {
                    words.take(3).joinToString(" ") to plain
                } else {
                    plain to "Included in PixelMusic $versionName."
                }
            }
        }

        val idx = cards.size
        cards.add(
            WhatsNewFeatureCard(
                id = "changelog_$idx",
                pillLabel = if (idx == 0) "NEW" else "WHAT'S NEW",
                title = rawTitle,
                description = rawDesc,
                imageUrl = pendingImageUrl,
                iconType = iconCycle[idx % iconCycle.size],
                accentIndex = idx
            )
        )
        pendingImageUrl = null
        if (cards.size >= 12) break
    }
    return cards
}

@Composable
fun WhatsNewCardsOverlayHost() {
    val state by WhatsNewOverlayController.state.collectAsStateWithLifecycle()
    if (!state.isVisible || state.cards.isEmpty()) return

    WhatsNewCardsOverlay(
        cards = state.cards,
        onDismiss = { WhatsNewOverlayController.dismiss() }
    )
}

@Composable
private fun WhatsNewCardsOverlay(
    cards: List<WhatsNewFeatureCard>,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var currentIndex by remember(cards) { mutableIntStateOf(0) }
    var lastSwipeDirection by remember(cards) { mutableIntStateOf(1) }
    var isClosing by remember { mutableStateOf(false) }

    val startOffsetY = with(density) { 40.dp.toPx() }
    val cardDropOffsetY = remember { Animatable(startOffsetY) }
    val cardScale = remember { Animatable(0.90f) }
    val cardAlpha = remember { Animatable(0f) }
    val rootAlpha = remember { Animatable(0f) }

    val triggerDismiss: () -> Unit = {
        if (!isClosing) {
            isClosing = true
        }
    }

    BackHandler(enabled = !isClosing) {
        triggerDismiss()
    }

    LaunchedEffect(Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        launch { rootAlpha.animateTo(1f, animationSpec = tween(durationMillis = 260)) }
        launch {
            cardDropOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.94f, stiffness = 360f)
            )
        }
        launch {
            cardScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.94f, stiffness = 360f)
            )
        }
        launch { cardAlpha.animateTo(1f, animationSpec = tween(durationMillis = 260)) }
    }

    LaunchedEffect(isClosing) {
        if (isClosing) {
            launch { rootAlpha.animateTo(0f, animationSpec = tween(durationMillis = 200)) }
            launch {
                cardDropOffsetY.animateTo(
                    targetValue = startOffsetY * 0.6f,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )
            }
            launch {
                cardScale.animateTo(0.90f, animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing))
            }
            cardAlpha.animateTo(0f, animationSpec = tween(durationMillis = 180))
            onDismiss()
        }
    }

    val cardShape = remember {
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = 32.dp,
            smoothnessAsPercentTR = 60,
            cornerRadiusTR = 32.dp,
            smoothnessAsPercentTL = 60,
            cornerRadiusBL = 32.dp,
            smoothnessAsPercentBR = 60,
            cornerRadiusBR = 32.dp,
            smoothnessAsPercentBL = 60
        )
    }

    // Full-screen scrim that blocks all background touches (mini player, nav bar, home screen)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
            .graphicsLayer { alpha = rootAlpha.value }
            .background(Color.Black.copy(alpha = 0.64f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        val currentCard = cards.getOrNull(currentIndex)
        val remainingCount = (cards.size - currentIndex).coerceAtLeast(0)

        // Full-size centered container so alpha/scale layers NEVER clip peeking bottom cards or horizontal swipes
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 44.dp)
                .graphicsLayer {
                    clip = false
                    translationY = cardDropOffsetY.value
                    scaleX = cardScale.value
                    scaleY = cardScale.value
                    alpha = cardAlpha.value
                },
            contentAlignment = Alignment.Center
        ) {
            // Stack depth layer 2 (furthest back, peeking cleanly beneath layer 1 like stacked notifications)
            if (remainingCount > 2) {
                Surface(
                    modifier = Modifier
                        .width(268.dp)
                        .height(424.dp)
                        .offset(y = 34.dp),
                    shape = cardShape,
                    color = cardContainerColor(cards[currentIndex + 2].accentIndex).copy(alpha = 0.78f),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {}
            }

            // Stack depth layer 1 (next card peeking cleanly at the bottom edge)
            if (remainingCount > 1) {
                Surface(
                    modifier = Modifier
                        .width(288.dp)
                        .height(424.dp)
                        .offset(y = 18.dp),
                    shape = cardShape,
                    color = cardContainerColor(cards[currentIndex + 1].accentIndex).copy(alpha = 0.92f),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {}
            }

            // Animated stack transition inside a generously sized box so neither bottom peek nor horizontal exit ever clips
            AnimatedContent(
                targetState = currentCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(500.dp),
                contentAlignment = Alignment.Center,
                contentKey = { it?.id },
                transitionSpec = {
                    val enter = fadeIn(animationSpec = tween(320, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.935f, animationSpec = tween(320, easing = FastOutSlowInEasing)) +
                        slideInVertically(
                            initialOffsetY = { with(density) { 18.dp.roundToPx() } },
                            animationSpec = tween(320, easing = FastOutSlowInEasing)
                        )

                    val exit = slideOutHorizontally(
                        targetOffsetX = { fullWidth -> lastSwipeDirection * fullWidth },
                        animationSpec = tween(290, easing = FastOutSlowInEasing)
                    ) + fadeOut(animationSpec = tween(240, easing = FastOutSlowInEasing))

                    ContentTransform(
                        targetContentEnter = enter,
                        initialContentExit = exit,
                        targetContentZIndex = -1f,
                        sizeTransform = SizeTransform(clip = false)
                    )
                },
                label = "WhatsNewCardStackTransition"
            ) { card ->
                if (card != null) {
                    val dragX = remember(card.id) { Animatable(0f) }
                    val dismissThresholdPx = with(density) { 64.dp.toPx() }

                    // Put pointerInput on the stationary full-width wrapper so velocity is always in true screen space
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(card.id) {
                                val velocityTracker = VelocityTracker()
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        val vx = velocityTracker.calculateVelocity().x
                                        val dx = dragX.value
                                        scope.launch {
                                            val shouldDismiss = abs(dx) > dismissThresholdPx || abs(vx) > 450f
                                            if (shouldDismiss && !isClosing) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                // Always follow the user's actual swipe direction
                                                lastSwipeDirection = when {
                                                    abs(dx) > 12f -> if (dx > 0f) 1 else -1
                                                    vx >= 0f -> 1
                                                    else -> -1
                                                }
                                                if (currentIndex + 1 >= cards.size) {
                                                    triggerDismiss()
                                                } else {
                                                    currentIndex += 1
                                                }
                                            } else {
                                                dragX.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = spring(dampingRatio = 0.92f, stiffness = 460f)
                                                )
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch {
                                            dragX.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(dampingRatio = 0.92f, stiffness = 460f)
                                            )
                                        }
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        scope.launch {
                                            dragX.snapTo(dragX.value + dragAmount)
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        WhatsNewExpressiveCard(
                            card = card,
                            index = currentIndex,
                            totalCount = cards.size,
                            cardShape = cardShape,
                            modifier = Modifier
                                .width(308.dp)
                                .height(424.dp)
                                .graphicsLayer {
                                    translationX = dragX.value
                                }
                        )
                    }
                }
            }
        }

        // Bottom Skip pill + progress dots
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
                .graphicsLayer { alpha = cardAlpha.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                cards.forEachIndexed { idx, _ ->
                    val isActive = idx == currentIndex
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(if (isActive) 22.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primaryContainer
                                else Color.White.copy(alpha = 0.38f)
                            )
                    )
                }
            }

            FilledTonalButton(
                onClick = triggerDismiss,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Skip",
                    fontFamily = GoogleSansRounded,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }
    }
}

@Composable
private fun cardContainerColor(accentIndex: Int): Color = when (accentIndex % 3) {
    0 -> MaterialTheme.colorScheme.primaryContainer
    1 -> MaterialTheme.colorScheme.tertiaryContainer
    else -> MaterialTheme.colorScheme.secondaryContainer
}

@Composable
private fun WhatsNewExpressiveCard(
    card: WhatsNewFeatureCard,
    index: Int,
    totalCount: Int,
    cardShape: Shape,
    modifier: Modifier = Modifier
) {
    val containerColor: Color
    val onContainerColor: Color
    val pillBgColor: Color
    val pillTextColor: Color
    val cornerShapeTopRight: Shape
    val cornerShapeBottomLeft: Shape

    when (card.accentIndex % 3) {
        0 -> {
            containerColor = MaterialTheme.colorScheme.primaryContainer
            onContainerColor = MaterialTheme.colorScheme.onPrimaryContainer
            pillBgColor = MaterialTheme.colorScheme.primary
            pillTextColor = MaterialTheme.colorScheme.onPrimary
            cornerShapeTopRight = MaterialShapes.Cookie9Sided.toShape()
            cornerShapeBottomLeft = MaterialShapes.Sunny.toShape()
        }
        1 -> {
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
            onContainerColor = MaterialTheme.colorScheme.onTertiaryContainer
            pillBgColor = MaterialTheme.colorScheme.tertiary
            pillTextColor = MaterialTheme.colorScheme.onTertiary
            cornerShapeTopRight = MaterialShapes.Sunny.toShape()
            cornerShapeBottomLeft = MaterialShapes.Clover4Leaf.toShape()
        }
        else -> {
            containerColor = MaterialTheme.colorScheme.secondaryContainer
            onContainerColor = MaterialTheme.colorScheme.onSecondaryContainer
            pillBgColor = MaterialTheme.colorScheme.secondary
            pillTextColor = MaterialTheme.colorScheme.onSecondary
            cornerShapeTopRight = MaterialShapes.Clover4Leaf.toShape()
            cornerShapeBottomLeft = MaterialShapes.Cookie9Sided.toShape()
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "whats_new_bg_shapes")
    val cwRotate by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "whats_new_cw_rotate"
    )
    val ccwRotate by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 34000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "whats_new_ccw_rotate"
    )

    Surface(
        modifier = modifier,
        shape = cardShape,
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Top-right expressive Material shape in the background
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 46.dp, y = (-42).dp)
                    .size(164.dp)
                    .graphicsLayer { rotationZ = cwRotate }
                    .clip(cornerShapeTopRight)
                    .background(pillBgColor.copy(alpha = 0.14f))
            )

            // Bottom-left expressive Material shape in the background
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-52).dp, y = 52.dp)
                    .size(180.dp)
                    .graphicsLayer { rotationZ = ccwRotate }
                    .clip(cornerShapeBottomLeft)
                    .background(pillBgColor.copy(alpha = 0.12f))
            )

            // Foreground content
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top row: Feature Pill + Card Index Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = pillBgColor
                    ) {
                        Text(
                            text = card.pillLabel.uppercase(),
                            fontFamily = GoogleSansRounded,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            softWrap = false,
                            color = pillTextColor,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = onContainerColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "${index + 1} / $totalCount",
                            fontFamily = GoogleSansRounded,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            color = onContainerColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Big Expressive Header + Description centered cleanly
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = card.title,
                        fontFamily = GoogleSansRounded,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 27.sp,
                        lineHeight = 32.sp,
                        color = onContainerColor,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = card.description,
                        style = MaterialTheme.typography.bodyLarge,
                        fontSize = 15.5.sp,
                        lineHeight = 23.sp,
                        color = onContainerColor.copy(alpha = 0.88f),
                        maxLines = 7,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Bottom swipe hint
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = onContainerColor.copy(alpha = 0.55f),
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Swipe to continue",
                        fontFamily = GoogleSansRounded,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        color = onContainerColor.copy(alpha = 0.58f)
                    )
                }
            }
        }
    }
}

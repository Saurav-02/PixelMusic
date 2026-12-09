package com.saurav.pixelmusic.presentation.components

import android.Manifest
import com.saurav.pixelmusic.R
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.saurav.pixelmusic.data.shazam.MusicRecognizer
import com.saurav.pixelmusic.data.shazam.RecognitionResult
import com.saurav.pixelmusic.data.shazam.RecognitionStatus
import com.saurav.pixelmusic.ui.effects.successSweepEffect
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@Composable
fun MusicRecognitionOverlay(
    isExternalWindow: Boolean = false,
    onDismiss: () -> Unit,
    onPlayMusic: (RecognitionResult) -> Unit
) {
    var status by remember { mutableStateOf<RecognitionStatus>(RecognitionStatus.Ready) }
    var isOpeningApp by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }
    var recognitionJob by remember { mutableStateOf<Job?>(null) }

    val coroutineScope = rememberCoroutineScope()

    val startRecognition: () -> Unit = {
        recognitionJob?.cancel()
        status = RecognitionStatus.Listening
        recognitionJob = coroutineScope.launch {
            val result = MusicRecognizer.recognizeCurrentAudio()
            result.onSuccess {
                status = RecognitionStatus.Success(it)
            }.onFailure {
                status = RecognitionStatus.Error(it.message ?: "Could not recognize song")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recognitionJob?.cancel()
        }
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val screenHeight = configuration.screenHeightDp.dp
    val screenWidth = configuration.screenWidthDp.dp
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp

    val screenCornerRadius = remember(view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val insets = view.rootWindowInsets
            val radiusPx = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
            if (radiusPx > 0) (radiusPx / view.resources.displayMetrics.density).dp else 36.dp
        } else {
            36.dp
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startRecognition()
        } else {
            status = RecognitionStatus.Error("Microphone permission is required to listen to music.")
        }
    }

    LaunchedEffect(Unit) {
        if (status is RecognitionStatus.Ready) {
            val permissionCheck = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
                startRecognition()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val hapticFeedback = LocalHapticFeedback.current

    val onScannerClick: () -> Unit = {
        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (status is RecognitionStatus.Ready || status is RecognitionStatus.Error) {
            val permissionCheck = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
                startRecognition()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val isListening = status is RecognitionStatus.Listening
    val isSuccess = status is RecognitionStatus.Success

    // Success sweep only — ripple-on-listening removed
    val rootShaderModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Modifier.successSweepEffect(isTriggered = isSuccess)
    } else {
        Modifier
    }

    val overlayBackground = Color.Black.copy(alpha = 0.78f)
    val textColor = Color.White
    val subTextColor = Color.White.copy(alpha = 0.70f)

    // ANIMATION SETUP
    val offscreenStartY = with(density) {
        if (isExternalWindow) -250.dp.toPx() else -(screenHeight.toPx() + 450.dp.toPx())
    }
    val cardDropOffsetY = remember { Animatable(offscreenStartY) }

    val initialScale = if (isExternalWindow) 0.4f else 1f
    val cardScale = remember { Animatable(initialScale) }

    val initialAlpha = if (isExternalWindow) 0f else 1f
    val cardAlpha = remember { Animatable(initialAlpha) }

    val rootAlpha = remember { Animatable(1f) }

    val triggerDismiss: () -> Unit = {
        if (isExternalWindow) {
            if (!isClosing) isClosing = true
        } else {
            onDismiss()
        }
    }

    if (isExternalWindow) {
        BackHandler(enabled = !isClosing) {
            triggerDismiss()
        }
    }

    // ENTRANCE ANIMATIONS
    LaunchedEffect(status) {
        if (status is RecognitionStatus.Success && !isClosing) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            cardDropOffsetY.snapTo(offscreenStartY)
            cardScale.snapTo(initialScale)
            cardAlpha.snapTo(initialAlpha)

            if (isExternalWindow) {
                launch {
                    cardDropOffsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 100f)
                    )
                }
                launch {
                    cardScale.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 100f)
                    )
                }
                launch {
                    cardAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 400)
                    )
                }
            } else {
                launch {
                    cardDropOffsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.70f, stiffness = 340f)
                    )
                }
            }
        }
    }

    // EXIT ANIMATIONS
    LaunchedEffect(isClosing) {
        if (isClosing && isExternalWindow) {
            launch {
                rootAlpha.animateTo(targetValue = 0f, animationSpec = tween(durationMillis = 350))
            }

            if (status is RecognitionStatus.Success) {
                launch {
                    cardDropOffsetY.animateTo(
                        targetValue = offscreenStartY,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 100f)
                    )
                }
                launch {
                    cardScale.animateTo(
                        targetValue = initialScale,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 100f)
                    )
                }
                launch {
                    cardAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 250)
                    )
                }
            }

            delay(350)
            onDismiss()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(if (isExternalWindow) rootAlpha.value else 1f)
            .then(rootShaderModifier)
            .clip(RoundedCornerShape(screenCornerRadius))
            .background(overlayBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { triggerDismiss() }
            ),
        contentAlignment = Alignment.Center
    ) {
        IconButton(
            onClick = { triggerDismiss() },
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 16.dp, top = if (isLandscape) 12.dp else 16.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close",
                tint = textColor
            )
        }

        val reducedMotion = remember(context) {
            runCatching {
                android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) == 0f
            }.getOrDefault(false)
        }
        val orbEaseOut = remember { androidx.compose.animation.core.CubicBezierEasing(0.23f, 1f, 0.32f, 1f) }
        val orbAppearProgress = remember { Animatable(0f) }
        val orbZoomScale = remember { Animatable(0.94f) }
        val orbZoomAlpha = remember { Animatable(0f) }
        val orbLabelAlpha = remember { Animatable(0f) }
        val orbLabelOffsetY = remember { Animatable(with(density) { 14.dp.toPx() }) }
        LaunchedEffect(status, reducedMotion) {
            when (status) {
                is RecognitionStatus.Listening -> {
                    if (reducedMotion) {
                        orbAppearProgress.snapTo(1f)
                        orbZoomScale.snapTo(1f)
                        orbZoomAlpha.snapTo(1f)
                        orbLabelAlpha.snapTo(1f)
                        orbLabelOffsetY.snapTo(0f)
                    } else {
                        orbAppearProgress.snapTo(0f)
                        orbZoomScale.snapTo(0.94f)
                        orbZoomAlpha.snapTo(0f)
                        orbLabelAlpha.snapTo(0f)
                        orbLabelOffsetY.snapTo(with(density) { 14.dp.toPx() })
                        launch {
                            orbAppearProgress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 720, easing = orbEaseOut)
                            )
                        }
                        launch {
                            orbZoomScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.86f, stiffness = 190f)
                            )
                        }
                        launch {
                            orbZoomAlpha.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 480, easing = orbEaseOut)
                            )
                        }
                        launch {
                            orbLabelAlpha.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 360, delayMillis = 130, easing = orbEaseOut)
                            )
                        }
                        launch {
                            orbLabelOffsetY.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 400, delayMillis = 130, easing = orbEaseOut)
                            )
                        }
                    }
                }
                is RecognitionStatus.Success -> {
                    if (reducedMotion) {
                        orbZoomAlpha.snapTo(0f)
                        orbLabelAlpha.snapTo(0f)
                    } else {
                        launch {
                            orbZoomScale.animateTo(
                                targetValue = 3.8f,
                                animationSpec = spring(dampingRatio = 0.78f, stiffness = 85f)
                            )
                        }
                        launch {
                            orbZoomAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 520, easing = orbEaseOut)
                            )
                        }
                        launch {
                            orbLabelAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 180, easing = orbEaseOut)
                            )
                        }
                    }
                }
                else -> {
                    orbAppearProgress.snapTo(0f)
                    orbZoomScale.snapTo(0.94f)
                    orbZoomAlpha.snapTo(0f)
                    orbLabelAlpha.snapTo(0f)
                    orbLabelOffsetY.snapTo(with(density) { 14.dp.toPx() })
                }
            }
        }

        if (status is RecognitionStatus.Listening || (status is RecognitionStatus.Success && orbZoomAlpha.value > 0.01f)) {
            val listeningTransition = rememberInfiniteTransition(label = "orb_listening_breath")
            val glowPulse by listeningTransition.animateFloat(
                initialValue = if (reducedMotion) 1f else 0.88f,
                targetValue = if (reducedMotion) 1f else 1.12f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1800, easing = orbEaseOut),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "glow_pulse"
            )
            val orbBreathScale by listeningTransition.animateFloat(
                initialValue = 1f,
                targetValue = if (reducedMotion) 1f else 1.035f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "orb_breath_scale"
            )
            val labelBreathAlpha by listeningTransition.animateFloat(
                initialValue = if (reducedMotion) 1f else 0.78f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "label_breath_alpha"
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .padding(32.dp)
                    .graphicsLayer {
                        val combinedScale = orbZoomScale.value *
                            if (status is RecognitionStatus.Listening) orbBreathScale else 1f
                        scaleX = combinedScale
                        scaleY = combinedScale
                        alpha = orbZoomAlpha.value
                    }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(240.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val baseRadius = (size.minDimension / 2f) * glowPulse
                        drawCircle(
                            brush = androidx.compose.ui.graphics.Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    Color(0xFFD8E6FF).copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = baseRadius
                            ),
                            radius = baseRadius
                        )
                    }
                    ThinkingOrb(
                        state = ThinkingOrbState.COMPOSING,
                        size = 204.dp,
                        speed = 1.15,
                        appearProgress = orbAppearProgress.value,
                        inkColor = Color.White,
                        paperColor = Color(0xFF2B2D38)
                    )
                }
                if (status is RecognitionStatus.Listening || orbLabelAlpha.value > 0.01f) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = "Listening for music…",
                        style = MaterialTheme.typography.headlineSmall,
                        fontFamily = GoogleSansRounded,
                        fontWeight = FontWeight.Bold,
                        color = textColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.graphicsLayer {
                            alpha = orbLabelAlpha.value *
                                if (status is RecognitionStatus.Listening) labelBreathAlpha else 1f
                            translationY = orbLabelOffsetY.value
                        }
                    )
                }
            }
        }

        when (val currentStatus = status) {
            is RecognitionStatus.Success -> {
                val song = currentStatus.result
                val cardModifier = Modifier
                    .offset { IntOffset(0, cardDropOffsetY.value.roundToInt()) }
                    .scale(cardScale.value)
                    .alpha(cardAlpha.value)
                    .blur(
                        radiusX = 0.dp,
                        radiusY = if (isExternalWindow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            (abs(cardDropOffsetY.velocity) / 150f).coerceIn(0f, 24f).dp
                        } else 0.dp
                    )
                    .then(
                        if (isLandscape) {
                            Modifier
                                .widthIn(max = minOf(540.dp, (screenWidth - 64.dp).coerceAtLeast(320.dp)))
                                .fillMaxWidth()
                                .wrapContentHeight()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        } else {
                            Modifier
                                .width(330.dp)
                                .heightIn(min = 520.dp)
                                .padding(horizontal = 16.dp)
                        }
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )

                Surface(
                    modifier = cardModifier,
                    shape = AbsoluteSmoothCornerShape(32.dp, 60),
                    color = Color(0xFF1E1E1E),
                    tonalElevation = 8.dp,
                    shadowElevation = 18.dp
                ) {
                    if (isLandscape) {
                        val artSize = minOf(196.dp, (screenHeight * 0.56f).coerceAtLeast(140.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp)
                        ) {
                            AsyncImage(
                                model = song.coverArtHqUrl ?: song.coverArtUrl,
                                contentDescription = "Album Art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(artSize)
                                    .clip(AbsoluteSmoothCornerShape(22.dp, 60))
                                    .background(Color(0xFF2C2C2C))
                            )

                            Column(
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                horizontalAlignment = Alignment.Start,
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.Start,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
                                        fontFamily = GoogleSansRounded,
                                        fontWeight = FontWeight.Bold,
                                        color = textColor,
                                        textAlign = TextAlign.Start,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Text(
                                        text = song.artist,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = subTextColor,
                                        textAlign = TextAlign.Start,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (!isOpeningApp) {
                                            isOpeningApp = true
                                            onPlayMusic(song)
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    AnimatedContent(
                                        targetState = isOpeningApp,
                                        label = "play_button_state_landscape"
                                    ) { loading ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            if (loading) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(20.dp),
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    strokeWidth = 2.5.dp
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = "Loading...",
                                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                            } else {
                                                Icon(
                                                    painter = painterResource(R.drawable.rounded_play_arrow_filled_24),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Play on PixelMusic",
                                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp)
                        ) {
                            AsyncImage(
                                model = song.coverArtHqUrl ?: song.coverArtUrl,
                                contentDescription = "Album Art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 210.dp, height = 265.dp)
                                    .clip(AbsoluteSmoothCornerShape(22.dp, 60))
                                    .background(Color(0xFF2C2C2C))
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                                    fontFamily = GoogleSansRounded,
                                    fontWeight = FontWeight.Bold,
                                    color = textColor,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = song.artist,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = subTextColor,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.height(22.dp))

                            Button(
                                onClick = {
                                    if (!isOpeningApp) {
                                        isOpeningApp = true
                                        onPlayMusic(song)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                AnimatedContent(
                                    targetState = isOpeningApp,
                                    label = "play_button_state"
                                ) { loading ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        if (loading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                strokeWidth = 2.5.dp
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = "Loading...",
                                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        } else {
                                            Icon(
                                                painter = painterResource(R.drawable.rounded_play_arrow_filled_24),
                                                contentDescription = null,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Play on PixelMusic",
                                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is RecognitionStatus.Error -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Error",
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = currentStatus.message,
                        style = MaterialTheme.typography.titleMedium,
                        color = textColor,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = onScannerClick,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Try Again")
                    }
                }
            }

            is RecognitionStatus.Listening -> {
                // Rendered above with zoom-out transition into Success
            }

            else -> Unit
        }


    }
}

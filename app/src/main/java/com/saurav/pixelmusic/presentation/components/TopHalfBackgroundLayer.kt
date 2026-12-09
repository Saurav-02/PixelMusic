package com.saurav.pixelmusic.presentation.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.preferences.AppBackgroundStyle
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import kotlin.math.roundToInt

/**
 * Fast 2-pass separable box blur executed once off the main thread on a downscaled 128x128 bitmap
 * and cached by Coil, eliminating live per-frame GPU RenderEffect blur passes during crossfades.
 */
private class FastBlurTransformation(radius: Int) : Transformation {
    private val blurRadius = radius.coerceIn(1, 24)

    override val cacheKey: String = "fast_blur_r$blurRadius"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = input.width.coerceAtLeast(1)
        val height = input.height.coerceAtLeast(1)
        val src = if (input.config == Bitmap.Config.ARGB_8888 && input.isMutable) {
            input
        } else {
            input.copy(Bitmap.Config.ARGB_8888, true) ?: return input
        }
        val pixels = IntArray(width * height)
        val temp = IntArray(width * height)
        src.getPixels(pixels, 0, width, 0, 0, width, height)

        // Two separable box-blur passes approximate a smooth Gaussian blur at < 1.5 ms for 128x128.
        repeat(2) {
            boxBlurHorizontal(pixels, temp, width, height, blurRadius)
            boxBlurVertical(temp, pixels, width, height, blurRadius)
        }

        src.setPixels(pixels, 0, width, 0, 0, width, height)
        return src
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val window = r * 2 + 1
        for (y in 0 until h) {
            val rowOffset = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -r..r) {
                val px = src[rowOffset + i.coerceIn(0, w - 1)]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (x in 0 until w) {
                dst[rowOffset + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val addIdx = (x + r + 1).coerceAtMost(w - 1)
                val subIdx = (x - r).coerceAtLeast(0)
                val addPx = src[rowOffset + addIdx]
                val subPx = src[rowOffset + subIdx]
                rSum += ((addPx ushr 16) and 0xFF) - ((subPx ushr 16) and 0xFF)
                gSum += ((addPx ushr 8) and 0xFF) - ((subPx ushr 8) and 0xFF)
                bSum += (addPx and 0xFF) - (subPx and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val window = r * 2 + 1
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -r..r) {
                val px = src[i.coerceIn(0, h - 1) * w + x]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val addIdx = (y + r + 1).coerceAtMost(h - 1)
                val subIdx = (y - r).coerceAtLeast(0)
                val addPx = src[addIdx * w + x]
                val subPx = src[subIdx * w + x]
                rSum += ((addPx ushr 16) and 0xFF) - ((subPx ushr 16) and 0xFF)
                gSum += ((addPx ushr 8) and 0xFF) - ((subPx ushr 8) and 0xFF)
                bSum += (addPx and 0xFF) - (subPx and 0xFF)
            }
        }
    }
}

/**
 * Renders the user-selected ambient background wallpaper strictly across the top half
 * of Home and Explore screens, fading smoothly into [MaterialTheme.colorScheme.background]
 * toward the middle of the viewport (similar to Gemini / YouTube Music).
 */
@Composable
fun TopHalfBackgroundLayer(
    userPreferencesRepository: UserPreferencesRepository,
    currentArtUri: String?,
    modifier: Modifier = Modifier,
) {
    val backgroundStyle by userPreferencesRepository.appBackgroundStyleFlow
        .collectAsStateWithLifecycle(initialValue = AppBackgroundStyle.DEFAULT)
    if (backgroundStyle == AppBackgroundStyle.DEFAULT) return

    val backgroundCustomUri by userPreferencesRepository.appBackgroundCustomUriFlow
        .collectAsStateWithLifecycle(initialValue = "")
    val backgroundOpacity by userPreferencesRepository.appBackgroundOpacityFlow
        .collectAsStateWithLifecycle(initialValue = 0.5f)
    val backgroundBlur by userPreferencesRepository.appBackgroundBlurFlow
        .collectAsStateWithLifecycle(initialValue = 0f)

    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val baseBackground = colorScheme.background
    val isLightTheme = baseBackground.luminance() > 0.5f

    val targetKey = remember(backgroundStyle, currentArtUri, backgroundCustomUri) {
        Triple(backgroundStyle, currentArtUri, backgroundCustomUri)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(0.54f)
    ) {
        Crossfade(
            targetState = targetKey,
            animationSpec = tween(durationMillis = 700),
            label = "TopHalfBackgroundCrossfade",
            modifier = Modifier.fillMaxSize()
        ) { (style, artUri, customUri) ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = backgroundOpacity.coerceIn(0.1f, 1f) }
            ) {
                when (style) {
                    AppBackgroundStyle.DEFAULT -> Unit

                    AppBackgroundStyle.GRADIENT_BLUR -> {
                        val primary = colorScheme.primary
                        val tertiary = colorScheme.tertiary
                        val secondary = colorScheme.secondary
                        val primaryContainer = colorScheme.primaryContainer
                        val tertiaryContainer = colorScheme.tertiaryContainer
                        val intensity = if (isLightTheme) 0.55f else 0.72f
                        Spacer(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val w = size.width
                                    val h = size.height
                                    val orb1 = Brush.radialGradient(
                                        colors = listOf(
                                            primary.copy(alpha = intensity),
                                            primaryContainer.copy(alpha = intensity * 0.55f),
                                            Color.Transparent
                                        ),
                                        center = Offset(w * 0.18f, h * 0.16f),
                                        radius = w * 0.88f
                                    )
                                    val orb2 = Brush.radialGradient(
                                        colors = listOf(
                                            tertiary.copy(alpha = intensity * 0.9f),
                                            tertiaryContainer.copy(alpha = intensity * 0.45f),
                                            Color.Transparent
                                        ),
                                        center = Offset(w * 0.86f, h * 0.22f),
                                        radius = w * 0.82f
                                    )
                                    val orb3 = Brush.radialGradient(
                                        colors = listOf(
                                            secondary.copy(alpha = intensity * 0.55f),
                                            Color.Transparent
                                        ),
                                        center = Offset(w * 0.50f, h * 0.42f),
                                        radius = w * 0.75f
                                    )
                                    onDrawBehind {
                                        drawRect(brush = orb1)
                                        drawRect(brush = orb2)
                                        drawRect(brush = orb3)
                                    }
                                }
                        )
                    }

                    AppBackgroundStyle.MUSIC_NOTES -> {
                        Image(
                            painter = painterResource(id = R.drawable.bg_music_notes_tintable),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.tint(colorScheme.primary),
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    AppBackgroundStyle.LIVE_BLUR -> {
                        if (!artUri.isNullOrBlank()) {
                            val blurRadius = ((backgroundBlur.coerceAtLeast(18f)) * 0.45f).roundToInt().coerceIn(6, 18)
                            val blurredRequest = remember(context, artUri, blurRadius) {
                                ImageRequest.Builder(context)
                                    .data(artUri)
                                    .size(Size(128, 128))
                                    .transformations(FastBlurTransformation(blurRadius))
                                    .build()
                            }
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = blurredRequest,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(baseBackground.copy(alpha = 0.52f))
                                        .background(colorScheme.primary.copy(alpha = 0.08f))
                                )
                            }
                        }
                    }

                    AppBackgroundStyle.CUSTOM -> {
                        if (!customUri.isNullOrBlank()) {
                            val customBlurRadius = (backgroundBlur * 0.45f).roundToInt().coerceIn(0, 18)
                            val customRequest = remember(context, customUri, customBlurRadius) {
                                ImageRequest.Builder(context)
                                    .data(customUri)
                                    .apply {
                                        if (customBlurRadius > 0) {
                                            size(Size(128, 128))
                                            transformations(FastBlurTransformation(customBlurRadius))
                                        }
                                    }
                                    .build()
                            }
                            AsyncImage(
                                model = customRequest,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        // Smooth fade-out scrim into the solid app background at the bottom of the top half
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Transparent,
                            0.36f to baseBackground.copy(alpha = 0.14f),
                            0.64f to baseBackground.copy(alpha = 0.58f),
                            0.84f to baseBackground.copy(alpha = 0.90f),
                            0.93f to baseBackground,
                            1.00f to baseBackground
                        )
                    )
                )
        )
    }
}

package com.saurav.pixelmusic.presentation.components

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size // Import Coil's Size
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.saurav.pixelmusic.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.saurav.pixelmusic.presentation.viewmodel.ConnectivityStateHolder
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.preferences.AlbumArtQuality
import com.saurav.pixelmusic.utils.ThumbnailUrlUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SmartImageEntryPoint {
    fun connectivityStateHolder(): ConnectivityStateHolder
    fun userPreferencesRepository(): UserPreferencesRepository
}

val SmartImageCompactListTargetSize = Size(96, 96)
val SmartImageListTargetSize = Size(128, 128)
private val DefaultSmartImageSize = SafeOriginalAlbumArtSize
private val DefaultThumbnailCapSize = Size(360, 360)

@Composable
fun SmartImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderResId: Int = R.drawable.ic_music_placeholder,
    errorResId: Int = R.drawable.ic_music_placeholder,
    shape: Shape = RectangleShape,
    contentScale: ContentScale = ContentScale.Crop,
    crossfadeDurationMillis: Int = 0,
    useDiskCache: Boolean = true,
    useMemoryCache: Boolean = true,
    allowHardware: Boolean = true,
    targetSize: Size = DefaultSmartImageSize,
    colorFilter: ColorFilter? = null,
    alpha: Float = 1f,
    placeholderModel: Any? = null,
    placeHolderBackgroundColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    isThumbnail: Boolean = false,
    usePreferredQuality: Boolean = (targetSize == Size.ORIGINAL),
    onState: ((AsyncImagePainter.State) -> Unit)? = null
) {
    val context = LocalContext.current
    if (!SmartImageCache.isInitialized) {
        val appContext = context.applicationContext
        val entryPoint = remember(appContext) {
            EntryPointAccessors.fromApplication(appContext, SmartImageEntryPoint::class.java)
        }
        SmartImageCache.initialize(
            entryPoint.connectivityStateHolder(),
            entryPoint.userPreferencesRepository()
        )
    }

    val effectiveColorFilter = colorFilter

    val clippedModifier = modifier.clip(shape)

    // Handle direct models (Bitmap, Vector, etc) early to avoid ImageRequest overhead
    if (model == null || model is ImageVector || model is Painter || model is ImageBitmap || model is Bitmap) {
        if (model == null) {
            Placeholder(
                modifier = clippedModifier,
                drawableResId = placeholderResId,
                contentDescription = contentDescription,
                containerColor = placeHolderBackgroundColor,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                alpha = alpha
            )
        } else {
            handleDirectModel(
                data = model,
                modifier = clippedModifier,
                contentDescription = contentDescription,
                contentScale = contentScale,
                colorFilter = effectiveColorFilter,
                alpha = alpha
            )
        }
        return
    }

    // Extract raw string whether passed as String, Uri, or ImageRequest
    val rawModelString = when (model) {
        is String -> model
        is android.net.Uri -> model.toString()
        is ImageRequest -> model.data.toString()
        else -> null
    }

    // Two-tier artwork quality: browse/showcase/list/mini-player surfaces default to fast 360p (LOW),
    // while full-resolution Now Playing / AOD surfaces opt into the user's preferred quality tier.
    val effectiveQuality = remember(rawModelString, usePreferredQuality) {
        if (usePreferredQuality) SmartImageCache.getEffectiveQuality() else AlbumArtQuality.LOW
    }

    // When callers omit targetSize (DefaultSmartImageSize), let Coil's ConstraintsSizeResolver decode
    // at the actual Composable layout bounds instead of forcing 720p/1280p LOS bitmaps for every small card.
    val hasExplicitTargetSize = targetSize != DefaultSmartImageSize
    val requestTargetSize: Size? = remember(targetSize, isThumbnail, effectiveQuality) {
        when {
            hasExplicitTargetSize -> {
                val baseSize = safeAlbumArtTargetSize(targetSize)
                val maxSize = effectiveQuality.maxSize
                if (maxSize > 0) {
                    val widthPx = (baseSize.width as? coil.size.Dimension.Pixels)?.px ?: maxSize
                    val heightPx = (baseSize.height as? coil.size.Dimension.Pixels)?.px ?: maxSize
                    Size(minOf(widthPx, maxSize), minOf(heightPx, maxSize))
                } else {
                    baseSize
                }
            }
            isThumbnail -> DefaultThumbnailCapSize
            else -> null
        }
    }

    val optimizedModel = remember(rawModelString, effectiveQuality) {
        if (rawModelString != null) {
            val transformed = ThumbnailUrlUtils.optimizeArtworkUrl(rawModelString, effectiveQuality) ?: rawModelString
            if (model is ImageRequest) {
                val canonicalKey = ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(transformed, effectiveQuality) ?: transformed
                model.newBuilder().data(transformed).diskCacheKey(model.diskCacheKey ?: canonicalKey).build()
            } else {
                transformed
            }
        } else {
            model
        }
    }

    val request = remember(
        context,
        optimizedModel,
        effectiveQuality,
        crossfadeDurationMillis,
        useDiskCache,
        useMemoryCache,
        allowHardware,
        requestTargetSize
    ) {
        if (optimizedModel is ImageRequest) {
            val diskKey = optimizedModel.diskCacheKey
                ?: ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(optimizedModel.data.toString(), effectiveQuality)
                ?: optimizedModel.data.toString()
            val placeholderKey = if (effectiveQuality != AlbumArtQuality.LOW && rawModelString != null) {
                ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(rawModelString, AlbumArtQuality.LOW) ?: diskKey
            } else {
                diskKey
            }
            optimizedModel.newBuilder(context)
                .diskCacheKey(diskKey)
                .placeholderMemoryCacheKey(placeholderKey)
                .precision(coil.size.Precision.INEXACT)
                .apply {
                    if (requestTargetSize != null) {
                        val memKey = ThumbnailUrlUtils.getCanonicalMemoryCacheKey(diskKey, requestTargetSize, effectiveQuality)
                        memoryCacheKey(memKey)
                        size(requestTargetSize)
                    }
                }
                .build()
        } else {
            val modelStr = optimizedModel.toString()
            val canonicalDiskKey = ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(modelStr, effectiveQuality) ?: modelStr
            val placeholderKey = if (effectiveQuality != AlbumArtQuality.LOW && rawModelString != null) {
                ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(rawModelString, AlbumArtQuality.LOW) ?: canonicalDiskKey
            } else {
                canonicalDiskKey
            }
            ImageRequest.Builder(context)
                .data(optimizedModel)
                .diskCacheKey(canonicalDiskKey)
                .placeholderMemoryCacheKey(placeholderKey)
                .precision(coil.size.Precision.INEXACT)
                .crossfade(crossfadeDurationMillis > 0)
                .diskCachePolicy(if (useDiskCache) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .memoryCachePolicy(if (useMemoryCache) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .allowHardware(allowHardware)
                .apply {
                    if (requestTargetSize != null) {
                        val canonicalMemKey = ThumbnailUrlUtils.getCanonicalMemoryCacheKey(canonicalDiskKey, requestTargetSize, effectiveQuality)
                        memoryCacheKey(canonicalMemKey)
                        size(requestTargetSize)
                    }
                }
                .build()
        }
    }

    if (placeholderModel != null) {
        SubcomposeAsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = clippedModifier,
            contentScale = contentScale,
            colorFilter = effectiveColorFilter,
            alpha = alpha
        ) {
            val state = painter.state
            LaunchedEffect(state) {
                onState?.invoke(state)
            }

            when (state) {
                is AsyncImagePainter.State.Success -> {
                    SubcomposeAsyncImageContent()
                }
                is AsyncImagePainter.State.Loading -> {
                    AsyncImage(
                        model = placeholderModel,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = contentScale,
                        colorFilter = effectiveColorFilter,
                        alpha = alpha
                    )
                }
                else -> {
                    Placeholder(
                        modifier = Modifier.fillMaxSize(),
                        drawableResId = if (state is AsyncImagePainter.State.Error) errorResId else placeholderResId,
                        contentDescription = contentDescription,
                        containerColor = placeHolderBackgroundColor,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        alpha = alpha
                    )
                }
            }
        }
    } else {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = clippedModifier,
            contentScale = contentScale,
            colorFilter = effectiveColorFilter,
            alpha = alpha,
            placeholder = painterResource(placeholderResId),
            error = painterResource(errorResId),
            onLoading = onState?.let { cb -> { cb(it) } },
            onSuccess = onState?.let { cb -> { cb(it) } },
            onError = onState?.let { cb -> { cb(it) } }
        )
    }
}

@Composable
private fun handleDirectModel(
    data: Any?,
    modifier: Modifier,
    contentDescription: String?,
    contentScale: ContentScale,
    colorFilter: ColorFilter?,
    alpha: Float
): Any? {
    return when (data) {
        is ImageVector -> {
            Image(
                imageVector = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is Painter -> {
            Image(
                painter = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is ImageBitmap -> {
            Image(
                bitmap = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is Bitmap -> {
            Image(
                bitmap = data.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        else -> null
    }
}

@Composable
private fun Placeholder(
    modifier: Modifier,
    @DrawableRes drawableResId: Int,
    contentDescription: String?,
    containerColor: Color,
    iconColor: Color,
    alpha: Float,
) {
    Box(
        modifier = modifier
            .alpha(alpha)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(drawableResId),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = Modifier.size(32.dp),
            contentScale = ContentScale.Fit
        )
    }
}

object SmartImageCache {
    @Volatile
    var isMeteredNetwork: Boolean = false
        private set
    @Volatile
    var albumArtQualityWifi: AlbumArtQuality = AlbumArtQuality.HIGH
        private set
    @Volatile
    var albumArtQualityMobile: AlbumArtQuality = AlbumArtQuality.HIGH
        private set
    @Volatile
    var performanceModeEnabled: Boolean = false
        private set

    @Volatile
    var isInitialized: Boolean = false
        private set
    private val cacheScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    fun initialize(
        connectivityStateHolder: ConnectivityStateHolder,
        userPreferencesRepository: UserPreferencesRepository
    ) {
        if (isInitialized) return
        synchronized(this) {
            if (isInitialized) return
            isInitialized = true
        }

        // Pre-warm with initial values from ConnectivityStateHolder
        isMeteredNetwork = connectivityStateHolder.isMeteredNetwork.value

        cacheScope.launch {
            connectivityStateHolder.isMeteredNetwork.collect { isMeteredNetwork = it }
        }
        cacheScope.launch {
            userPreferencesRepository.albumArtQualityFlow.collect { albumArtQualityWifi = it }
        }
        cacheScope.launch {
            userPreferencesRepository.albumArtQualityMobileFlow.collect { albumArtQualityMobile = it }
        }
        cacheScope.launch {
            userPreferencesRepository.performanceModeEnabledFlow.collect { performanceModeEnabled = it }
        }
    }

    fun getEffectiveQuality(): AlbumArtQuality {
        return com.saurav.pixelmusic.utils.ThumbnailUrlUtils.getEffectiveQuality(
            isMetered = isMeteredNetwork,
            qualityWifi = albumArtQualityWifi,
            qualityMobile = albumArtQualityMobile,
            performanceMode = performanceModeEnabled
        )
    }
}

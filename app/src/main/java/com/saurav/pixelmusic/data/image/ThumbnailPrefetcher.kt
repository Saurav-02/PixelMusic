package com.saurav.pixelmusic.data.image

import android.content.Context
import coil.ImageLoader
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import com.saurav.pixelmusic.data.preferences.AlbumArtQuality
import com.saurav.pixelmusic.utils.LocalArtworkUri
import com.saurav.pixelmusic.utils.ThumbnailUrlUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight, throttled Coil thumbnail prefetcher that warms both DiskCache and MemoryCache
 * as soon as cached/fresh Home, QuickPicks, Explore, or Podcasts items become available,
 * so thumbnails appear instantaneously without blank placeholders or scroll-time network stalls.
 */
@Singleton
class ThumbnailPrefetcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageLoader: ImageLoader
) {
    fun prefetchUrls(
        urls: Iterable<String?>,
        maxCount: Int = DEFAULT_MAX_PREFETCH_COUNT,
        sizePx: Int = DEFAULT_THUMBNAIL_PREFETCH_PX,
        quality: AlbumArtQuality = AlbumArtQuality.LOW
    ) {
        enqueuePrefetch(context, imageLoader, urls, maxCount, sizePx, quality)
    }

    companion object {
        const val DEFAULT_THUMBNAIL_PREFETCH_PX = 360
        const val DEFAULT_MAX_PREFETCH_COUNT = 24
        private const val PREFETCH_DEDUP_WINDOW_MS = 10 * 60 * 1000L
        private const val MAX_TRACKED_KEYS = 512

        private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val recentPrefetchTimestamps = ConcurrentHashMap<String, Long>()

        fun prefetch(
            context: Context,
            urls: Iterable<String?>,
            maxCount: Int = DEFAULT_MAX_PREFETCH_COUNT,
            sizePx: Int = DEFAULT_THUMBNAIL_PREFETCH_PX,
            quality: AlbumArtQuality = AlbumArtQuality.LOW
        ) {
            val appContext = context.applicationContext
            enqueuePrefetch(appContext, appContext.imageLoader, urls, maxCount, sizePx, quality)
        }

        private fun enqueuePrefetch(
            appContext: Context,
            loader: ImageLoader,
            urls: Iterable<String?>,
            maxCount: Int,
            sizePx: Int,
            quality: AlbumArtQuality
        ) {
            val candidates = urls.asSequence()
                .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
                .distinct()
                .take(maxCount)
                .toList()
            if (candidates.isEmpty()) return

            prefetchScope.launch {
                val now = System.currentTimeMillis()
                if (recentPrefetchTimestamps.size > MAX_TRACKED_KEYS) {
                    val cutoff = now - PREFETCH_DEDUP_WINDOW_MS
                    recentPrefetchTimestamps.entries.removeIf { it.value < cutoff }
                }

                val effectiveQuality = quality
                val clampedPx = sizePx.coerceAtMost(effectiveQuality.maxSize.coerceAtLeast(DEFAULT_THUMBNAIL_PREFETCH_PX))
                val targetSize = Size(clampedPx, clampedPx)
                val memoryCache = loader.memoryCache

                for (rawUrl in candidates) {
                    val isLocal = LocalArtworkUri.isLocalArtworkUri(rawUrl)
                    val optimizedUrl = if (isLocal) {
                        rawUrl
                    } else {
                        ThumbnailUrlUtils.optimizeArtworkUrl(rawUrl, effectiveQuality) ?: rawUrl
                    }
                    val canonicalDiskKey = ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(optimizedUrl, effectiveQuality)
                        ?: optimizedUrl

                    // Already warm in RAM — no work needed.
                    if (memoryCache?.get(MemoryCache.Key(canonicalDiskKey)) != null) {
                        continue
                    }

                    val lastQueued = recentPrefetchTimestamps[canonicalDiskKey]
                    if (lastQueued != null && (now - lastQueued) < PREFETCH_DEDUP_WINDOW_MS) {
                        continue
                    }
                    recentPrefetchTimestamps[canonicalDiskKey] = now

                    val request = ImageRequest.Builder(appContext)
                        .data(optimizedUrl)
                        .diskCacheKey(if (isLocal) null else canonicalDiskKey)
                        .memoryCacheKey(canonicalDiskKey)
                        .diskCachePolicy(if (isLocal) CachePolicy.DISABLED else CachePolicy.ENABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .size(targetSize)
                        .precision(Precision.INEXACT)
                        .allowHardware(true)
                        .build()

                    loader.enqueue(request)
                }
            }
        }
    }
}

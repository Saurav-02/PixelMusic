package com.saurav.pixelmusic.data.image

import android.content.Context
import android.net.Uri
import coil.imageLoader
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult
import com.saurav.pixelmusic.data.preferences.AlbumArtQuality
import com.saurav.pixelmusic.presentation.components.SmartImageCache
import com.saurav.pixelmusic.utils.LocalArtworkUri
import com.saurav.pixelmusic.utils.ThumbnailUrlUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Ensures that a song's album art is downloaded at most ONCE across all app surfaces
 * (MiniPlayer, Now Playing, Lock Screen, Notification, AOD, Widget, Palette extractor, Preloader)
 * by:
 * 1. Normalizing all remote artwork URLs to the active [AlbumArtQuality] setting (e.g. 720p)
 *    and assigning a single canonical diskCacheKey per song + quality tier.
 * 2. Coalescing concurrent requests for the same canonical artwork key with a per-key [Mutex]
 *    so simultaneous requests (when a track starts playing) wait for the single network download
 *    and then read directly from Coil's MemoryCache / DiskCache.
 * 3. Transparently falling back (`maxresdefault` -> `sddefault` -> `hqdefault`) if a high-res
 *    YouTube thumbnail returns HTTP 404, while storing the result under the same canonical key.
 */
class ArtworkSingleFlightInterceptor(
    private val context: Context? = null
) : Interceptor {

    private val keyLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(key: String): Mutex {
        if (keyLocks.size > 512) {
            val iterator = keyLocks.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (!entry.value.isLocked) {
                    iterator.remove()
                }
            }
        }
        return keyLocks.computeIfAbsent(key) { Mutex() }
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val originalRequest = chain.request
        val rawData = originalRequest.data
        val rawUrl = when (rawData) {
            is String -> rawData
            is Uri -> rawData.toString()
            else -> null
        }

        if (rawUrl.isNullOrBlank() ||
            LocalArtworkUri.isLocalArtworkUri(rawUrl) ||
            (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://") && !rawUrl.startsWith("//"))
        ) {
            return chain.proceed(originalRequest)
        }

        // Fast path: if this request is already warm in MemoryCache, skip disk I/O and Mutex locking.
        val loader = context?.imageLoader
        val memoryCache = loader?.memoryCache
        val requestedMemKey = originalRequest.memoryCacheKey
        if (memoryCache != null &&
            originalRequest.memoryCachePolicy.readEnabled &&
            requestedMemKey != null &&
            memoryCache[requestedMemKey] != null
        ) {
            return chain.proceed(originalRequest)
        }

        // Respect explicit quality tier encoded by showcase/browse (360p LOW) vs Now Playing/Notification (user preference).
        val requestedQuality = when {
            originalRequest.diskCacheKey?.endsWith("_q${AlbumArtQuality.LOW.maxSize}") == true -> AlbumArtQuality.LOW
            originalRequest.diskCacheKey?.endsWith("_q${AlbumArtQuality.HIGH.maxSize}") == true -> AlbumArtQuality.HIGH
            rawUrl.contains("=w360") || rawUrl.contains("=s360") || rawUrl.contains("/w360") || rawUrl.contains("hqdefault") -> AlbumArtQuality.LOW
            else -> SmartImageCache.getEffectiveQuality()
        }
        var optimizedUrl = ThumbnailUrlUtils.optimizeArtworkUrl(rawUrl, requestedQuality) ?: rawUrl
        var canonicalKey = ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(optimizedUrl, requestedQuality)
            ?: optimizedUrl

        // Fast path on canonical memory key before touching DiskCache or acquiring a per-key Mutex.
        if (memoryCache != null &&
            originalRequest.memoryCachePolicy.readEnabled &&
            memoryCache[coil.memory.MemoryCache.Key(canonicalKey)] != null
        ) {
            val fastRequest = originalRequest.newBuilder()
                .data(optimizedUrl)
                .diskCacheKey(canonicalKey)
                .build()
            return chain.proceed(fastRequest)
        }

        // Let Coil's built-in DiskCache path check disk once without redundant pre-flight snapshot opens.

        val normalizedRequest = originalRequest.newBuilder()
            .data(optimizedUrl)
            .diskCacheKey(canonicalKey)
            .build()

        val mutex = lockFor(canonicalKey)
        return mutex.withLock {
            var result = chain.proceed(normalizedRequest)
            if (result is ErrorResult) {
                val fallbacks = ThumbnailUrlUtils.getFallbackArtworkUrls(optimizedUrl)
                for (fallbackUrl in fallbacks) {
                    val fallbackRequest = normalizedRequest.newBuilder()
                        .data(fallbackUrl)
                        .diskCacheKey(canonicalKey)
                        .build()
                    result = chain.proceed(fallbackRequest)
                    if (result !is ErrorResult) {
                        break
                    }
                }
            }
            result
        }
    }


}

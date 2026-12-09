package com.saurav.pixelmusic.data.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class OnlineCoverArtCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val thumbnailUrl: String,
    val fullResUrl: String,
    val source: String
)

object OnlineCoverArtFetcher {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun searchCoverArt(query: String): List<OnlineCoverArtCandidate> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        coroutineScope {
            val deezerDeferred = async { searchDeezer(trimmed) }
            val itunesDeferred = async { searchItunes(trimmed) }

            val combined = deezerDeferred.await() + itunesDeferred.await()
            val seen = HashSet<String>()
            combined.filter { candidate ->
                val key = candidate.fullResUrl.lowercase()
                seen.add(key)
            }
        }
    }

    suspend fun downloadToTempUri(context: Context, imageUrl: String): Uri? = withContext(Dispatchers.IO) {
        try {
            cleanupOldTempFiles(context)
            val request = Request.Builder()
                .url(imageUrl)
                .header("User-Agent", "PixelMusic/1.0 (Android)")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val bytes = response.body.bytes()
                if (bytes.isEmpty()) return@withContext null

                val tempFile = File(context.cacheDir, "online_cover_art_${System.currentTimeMillis()}.jpg")
                tempFile.writeBytes(bytes)
                Uri.fromFile(tempFile)
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to download online cover art from $imageUrl")
            null
        }
    }

    private fun searchDeezer(query: String): List<OnlineCoverArtCandidate> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val request = Request.Builder()
                .url("https://api.deezer.com/search?q=$encoded&limit=8")
                .header("User-Agent", "PixelMusic/1.0 (Android)")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body.string()
                val data = JSONObject(body).optJSONArray("data") ?: return emptyList()

                buildList {
                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                        val artist = item.optJSONObject("artist")?.optString("name").orEmpty()
                        val albumObj = item.optJSONObject("album") ?: continue
                        val album = albumObj.optString("title").orEmpty()
                        val thumb = albumObj.optString("cover_medium")
                            .ifBlank { albumObj.optString("cover_big") }
                        val full = albumObj.optString("cover_xl")
                            .ifBlank { albumObj.optString("cover_big") }
                            .ifBlank { thumb }

                        if (full.isNotBlank()) {
                            add(
                                OnlineCoverArtCandidate(
                                    title = title,
                                    artist = artist,
                                    album = album,
                                    thumbnailUrl = thumb.ifBlank { full },
                                    fullResUrl = full,
                                    source = "Deezer"
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Deezer cover art search failed")
            emptyList()
        }
    }

    private fun searchItunes(query: String): List<OnlineCoverArtCandidate> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val request = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&entity=song&limit=8")
                .header("User-Agent", "PixelMusic/1.0 (Android)")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body.string()
                val results = JSONObject(body).optJSONArray("results") ?: return emptyList()

                buildList {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val title = item.optString("trackName").takeIf { it.isNotBlank() } ?: continue
                        val artist = item.optString("artistName").orEmpty()
                        val album = item.optString("collectionName").orEmpty()
                        val art100 = item.optString("artworkUrl100").takeIf { it.isNotBlank() } ?: continue
                        val thumb = art100.replace("100x100bb", "300x300bb")
                        val full = art100.replace("100x100bb", "1000x1000bb")

                        add(
                            OnlineCoverArtCandidate(
                                title = title,
                                artist = artist,
                                album = album,
                                thumbnailUrl = thumb,
                                fullResUrl = full,
                                source = "iTunes"
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "iTunes cover art search failed")
            emptyList()
        }
    }

    private fun cleanupOldTempFiles(context: Context) {
        try {
            context.cacheDir.listFiles { file ->
                file.name.startsWith("online_cover_art_") && file.name.endsWith(".jpg")
            }?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }
}

package com.saurav.pixelmusic.data.cache

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.reflect.TypeToken
import com.saurav.pixelmusic.presentation.screens.MoodSectionData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.AlbumItem
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.PlaylistItem
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.YTItem
import saurav.shru.pixelmusic.innertube.pages.ChartsPage
import timber.log.Timber
import java.io.File
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap

/**
 * Persistent memory + disk cache for YTM browse screens (Podcasts, Charts, New Releases,
 * Moods & Genres, and Mood Detail) so content loads once and stays cached across navigations
 * and app restarts until the user explicitly triggers pull-to-refresh.
 */
object BrowseScreenCache {

    private const val CACHE_DIR_NAME = "browse_screen_cache"

    private val gson: Gson by lazy {
        GsonBuilder()
            .registerTypeAdapter(YTItem::class.java, YTItemTypeAdapter())
            .create()
    }

    @Volatile
    private var podcastsMemory: YouTube.PodcastsPage? = null
    private val chartsMemory = ConcurrentHashMap<String, ChartsPage>()
    @Volatile
    private var newReleasesMemory: List<AlbumItem>? = null
    @Volatile
    private var moodsAndGenresMemory: List<YouTube.MoodsAndGenresSection>? = null
    private val moodDetailMemory = ConcurrentHashMap<String, List<MoodSectionData>>()

    private fun cacheFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        val safeName = key.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120)
        return File(dir, "$safeName.json")
    }

    // ---- Podcasts ----

    fun peekPodcasts(): YouTube.PodcastsPage? = podcastsMemory

    suspend fun getPodcasts(context: Context): YouTube.PodcastsPage? {
        podcastsMemory?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(context, "podcasts")
                if (!file.exists()) return@withContext null
                gson.fromJson(file.readText(), YouTube.PodcastsPage::class.java)?.also {
                    podcastsMemory = it
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to read podcasts cache")
                null
            }
        }
    }

    suspend fun putPodcasts(context: Context, page: YouTube.PodcastsPage) {
        podcastsMemory = page
        withContext(Dispatchers.IO) {
            try {
                cacheFile(context, "podcasts").writeText(gson.toJson(page))
            } catch (e: Exception) {
                Timber.w(e, "Failed to write podcasts cache")
            }
        }
    }

    // ---- Charts ----

    private fun chartsKey(countryCode: String?): String = "charts_${countryCode ?: "GLOBAL"}"

    fun peekCharts(countryCode: String?): ChartsPage? = chartsMemory[chartsKey(countryCode)]

    suspend fun getCharts(context: Context, countryCode: String?): ChartsPage? {
        val key = chartsKey(countryCode)
        chartsMemory[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(context, key)
                if (!file.exists()) return@withContext null
                gson.fromJson(file.readText(), ChartsPage::class.java)?.also {
                    chartsMemory[key] = it
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to read charts cache for $key")
                null
            }
        }
    }

    suspend fun putCharts(context: Context, countryCode: String?, page: ChartsPage) {
        val key = chartsKey(countryCode)
        chartsMemory[key] = page
        withContext(Dispatchers.IO) {
            try {
                cacheFile(context, key).writeText(gson.toJson(page))
            } catch (e: Exception) {
                Timber.w(e, "Failed to write charts cache for $key")
            }
        }
    }

    // ---- New Releases ----

    fun peekNewReleases(): List<AlbumItem>? = newReleasesMemory

    suspend fun getNewReleases(context: Context): List<AlbumItem>? {
        newReleasesMemory?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(context, "new_releases")
                if (!file.exists()) return@withContext null
                val type = object : TypeToken<List<AlbumItem>>() {}.type
                val list: List<AlbumItem>? = gson.fromJson(file.readText(), type)
                list?.takeIf { it.isNotEmpty() }?.also { newReleasesMemory = it }
            } catch (e: Exception) {
                Timber.w(e, "Failed to read new releases cache")
                null
            }
        }
    }

    suspend fun putNewReleases(context: Context, albums: List<AlbumItem>) {
        newReleasesMemory = albums
        withContext(Dispatchers.IO) {
            try {
                cacheFile(context, "new_releases").writeText(gson.toJson(albums))
            } catch (e: Exception) {
                Timber.w(e, "Failed to write new releases cache")
            }
        }
    }

    // ---- Moods & Genres ----

    fun peekMoodsAndGenres(): List<YouTube.MoodsAndGenresSection>? = moodsAndGenresMemory

    suspend fun getMoodsAndGenres(context: Context): List<YouTube.MoodsAndGenresSection>? {
        moodsAndGenresMemory?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(context, "moods_and_genres")
                if (!file.exists()) return@withContext null
                val type = object : TypeToken<List<YouTube.MoodsAndGenresSection>>() {}.type
                val list: List<YouTube.MoodsAndGenresSection>? = gson.fromJson(file.readText(), type)
                list?.takeIf { it.isNotEmpty() }?.also { moodsAndGenresMemory = it }
            } catch (e: Exception) {
                Timber.w(e, "Failed to read moods & genres cache")
                null
            }
        }
    }

    suspend fun putMoodsAndGenres(context: Context, sections: List<YouTube.MoodsAndGenresSection>) {
        moodsAndGenresMemory = sections
        withContext(Dispatchers.IO) {
            try {
                cacheFile(context, "moods_and_genres").writeText(gson.toJson(sections))
            } catch (e: Exception) {
                Timber.w(e, "Failed to write moods & genres cache")
            }
        }
    }

    // ---- Mood Detail ----

    private fun moodDetailKey(cacheKey: String): String = "mood_detail_${cacheKey.hashCode()}"

    fun peekMoodDetail(cacheKey: String): List<MoodSectionData>? = moodDetailMemory[cacheKey]

    suspend fun getMoodDetail(context: Context, cacheKey: String): List<MoodSectionData>? {
        moodDetailMemory[cacheKey]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(context, moodDetailKey(cacheKey))
                if (!file.exists()) return@withContext null
                val type = object : TypeToken<List<MoodSectionData>>() {}.type
                val list: List<MoodSectionData>? = gson.fromJson(file.readText(), type)
                list?.takeIf { it.isNotEmpty() }?.also { moodDetailMemory[cacheKey] = it }
            } catch (e: Exception) {
                Timber.w(e, "Failed to read mood detail cache")
                null
            }
        }
    }

    suspend fun putMoodDetail(context: Context, cacheKey: String, sections: List<MoodSectionData>) {
        moodDetailMemory[cacheKey] = sections
        withContext(Dispatchers.IO) {
            try {
                cacheFile(context, moodDetailKey(cacheKey)).writeText(gson.toJson(sections))
            } catch (e: Exception) {
                Timber.w(e, "Failed to write mood detail cache")
            }
        }
    }

    private class YTItemTypeAdapter : JsonSerializer<YTItem>, JsonDeserializer<YTItem> {
        override fun serialize(src: YTItem, typeOfSrc: Type, context: JsonSerializationContext): JsonElement {
            val obj = context.serialize(src).asJsonObject
            val typeTag = when (src) {
                is SongItem -> "song"
                is AlbumItem -> "album"
                is ArtistItem -> "artist"
                is PlaylistItem -> "playlist"
                else -> "unknown"
            }
            obj.addProperty("_yt_type", typeTag)
            return obj
        }

        override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): YTItem? {
            if (!json.isJsonObject) return null
            val obj: JsonObject = json.asJsonObject
            return when (obj.get("_yt_type")?.asString) {
                "song" -> context.deserialize(obj, SongItem::class.java)
                "album" -> context.deserialize(obj, AlbumItem::class.java)
                "artist" -> context.deserialize(obj, ArtistItem::class.java)
                "playlist" -> context.deserialize(obj, PlaylistItem::class.java)
                else -> null
            }
        }
    }
}

package com.saurav.pixelmusic.data.session

import android.content.Context
import com.saurav.pixelmusic.data.model.JamHistoryEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Isolated storage for songs played during PixelJam sessions.
 * Stored separately from PixelMusicDatabase, EngagementDao, PlaybackStatsRepository,
 * DailyMixManager, and AI caches so Jam playback never affects YTM history,
 * Quick Picks, Daily Mix, or AI playlist generation.
 */
@Singleton
class JamHistoryRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val PREFS_NAME = "pixeljam_isolated_history"
        private const val KEY_ENTRIES = "jam_history_json"
        private const val MAX_ENTRIES = 250
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val lock = Any()

    private val _entries = MutableStateFlow<List<JamHistoryEntry>>(emptyList())
    val entries: StateFlow<List<JamHistoryEntry>> = _entries.asStateFlow()

    init {
        scope.launch {
            _entries.value = loadFromPrefs()
        }
    }

    fun recordTrack(
        videoId: String,
        title: String,
        artist: String,
        album: String,
        artworkUrl: String,
        durationMs: Long,
        roomCode: String,
        roomName: String
    ) {
        val cleanId = videoId.removePrefix("youtube_").trim()
        if (cleanId.isBlank() || title.isBlank()) return
        scope.launch {
            synchronized(lock) {
                val current = _entries.value.toMutableList()
                val existingIdx = current.indexOfFirst { it.videoId == cleanId }
                val existingCount = if (existingIdx >= 0) current[existingIdx].playCount else 0
                if (existingIdx >= 0) {
                    current.removeAt(existingIdx)
                }
                val entry = JamHistoryEntry(
                    videoId = cleanId,
                    title = title,
                    artist = artist.ifBlank { "Unknown Artist" },
                    album = album.ifBlank { "PixelJam" },
                    artworkUrl = artworkUrl,
                    durationMs = durationMs.coerceAtLeast(0L),
                    roomCode = roomCode,
                    roomName = roomName,
                    playedAtMs = System.currentTimeMillis(),
                    playCount = existingCount + 1
                )
                current.add(0, entry)
                val trimmed = current.take(MAX_ENTRIES)
                _entries.value = trimmed
                saveToPrefs(trimmed)
            }
        }
    }

    fun remove(videoId: String) {
        val cleanId = videoId.removePrefix("youtube_").trim()
        scope.launch {
            synchronized(lock) {
                val updated = _entries.value.filterNot { it.videoId == cleanId }
                _entries.value = updated
                saveToPrefs(updated)
            }
        }
    }

    fun clear() {
        scope.launch {
            synchronized(lock) {
                _entries.value = emptyList()
                prefs.edit().remove(KEY_ENTRIES).apply()
            }
        }
    }

    private fun loadFromPrefs(): List<JamHistoryEntry> {
        return runCatching {
            val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val vid = obj.optString("videoId")
                    val title = obj.optString("title")
                    if (vid.isBlank() || title.isBlank()) continue
                    add(
                        JamHistoryEntry(
                            videoId = vid,
                            title = title,
                            artist = obj.optString("artist", "Unknown Artist"),
                            album = obj.optString("album", "PixelJam"),
                            artworkUrl = obj.optString("artworkUrl", ""),
                            durationMs = obj.optLong("durationMs", 0L),
                            roomCode = obj.optString("roomCode", ""),
                            roomName = obj.optString("roomName", ""),
                            playedAtMs = obj.optLong("playedAtMs", 0L),
                            playCount = obj.optInt("playCount", 1).coerceAtLeast(1)
                        )
                    )
                }
            }
        }.onFailure {
            Timber.w(it, "Failed to load JamHistoryRepository")
        }.getOrDefault(emptyList())
    }

    private fun saveToPrefs(list: List<JamHistoryEntry>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { item ->
                arr.put(JSONObject().apply {
                    put("videoId", item.videoId)
                    put("title", item.title)
                    put("artist", item.artist)
                    put("album", item.album)
                    put("artworkUrl", item.artworkUrl)
                    put("durationMs", item.durationMs)
                    put("roomCode", item.roomCode)
                    put("roomName", item.roomName)
                    put("playedAtMs", item.playedAtMs)
                    put("playCount", item.playCount)
                })
            }
            prefs.edit().putString(KEY_ENTRIES, arr.toString()).apply()
        }.onFailure {
            Timber.w(it, "Failed to save JamHistoryRepository")
        }
    }
}

package com.saurav.pixelmusic.utils

import android.content.Context
import com.saurav.pixelmusic.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object SongDownloader {
    val activeDownloadProgress: StateFlow<Map<Int, Float>> = MutableStateFlow(emptyMap())
    @Volatile var isCancelled: Boolean = false
    @Volatile var isPaused: Boolean = false

    suspend fun downloadAndTagSong(
        context: Context,
        song: Song,
        lyricsText: String? = null,
        playlistProgress: String? = null
    ): Boolean = false
}

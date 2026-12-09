package com.saurav.pixelmusic.data.model

import androidx.compose.runtime.Immutable
import kotlin.math.abs

@Immutable
data class JamHistoryEntry(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "PixelJam",
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val roomCode: String = "",
    val roomName: String = "",
    val playedAtMs: Long = System.currentTimeMillis(),
    val playCount: Int = 1
) {
    fun toSong(): Song {
        val cleanId = videoId.removePrefix("youtube_")
        val artistId = -(17_000_000_000_000L + abs(artist.lowercase().hashCode().toLong()))
        val albumId = -(16_000_000_000_000L + abs(album.lowercase().hashCode().toLong()))
        return Song(
            id = "youtube_$cleanId",
            title = title,
            artist = artist,
            artistId = artistId,
            album = album.ifBlank { "YouTube Music" },
            albumId = albumId,
            albumArtist = artist,
            path = "",
            contentUriString = "youtube://$cleanId",
            albumArtUriString = artworkUrl.takeIf { it.isNotBlank() },
            duration = durationMs,
            genre = "YouTube",
            mimeType = "audio/opus",
            bitrate = 128000,
            sampleRate = 44100,
            youtubeId = cleanId
        )
    }
}

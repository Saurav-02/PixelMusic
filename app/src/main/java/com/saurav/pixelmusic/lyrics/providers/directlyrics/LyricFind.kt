package com.saurav.pixelmusic.lyrics.providers.directlyrics

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

object LyricFind {

    private const val SearchApiUrl = "https://lyrics.lyricfind.com/api/v1/search"
    private const val LyricsPageBase = "https://lyrics.lyricfind.com/lyrics/"
    private val NextDataRegex = Regex(
        """<script\s+id="__NEXT_DATA__"\s+type="application/json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    suspend fun getLyrics(title: String, artist: String, duration: Int): Result<String> = runCatching {
        val slug = findBestSlug(title, artist, duration)
            ?: buildFallbackSlug(artist, title)

        val html = lyricsHttp.get("$LyricsPageBase$slug") {
            header("Referer", "https://lyrics.lyricfind.com/")
        }.bodyAsText()

        extractLyricsFromHtml(html)
            ?: throw IllegalStateException("LyricFind has no lyrics for this track")
    }

    private suspend fun findBestSlug(title: String, artist: String, duration: Int): String? {
        val response = runCatching {
            lyricsHttp.get(SearchApiUrl) {
                header("Referer", "https://lyrics.lyricfind.com/")
                parameter("q", "$title $artist".trim())
                parameter("limit", 10)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val root = runCatching { LyricsJson.parseToJsonElement(response).jsonObject }.getOrNull()
            ?: return null
        val tracks = (root["tracks"] as? JsonArray)
            ?: (root["results"] as? JsonArray)
            ?: (root["data"] as? JsonArray)
            ?: return null

        val candidates = tracks.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val trackTitle = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val slug = obj["slug"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val artists = buildList {
                obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.let(::add)
                obj["artistName"]?.jsonPrimitive?.contentOrNull?.let(::add)
                (obj["artists"] as? JsonArray)?.forEach { a ->
                    (a as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.let(::add)
                }
            }
            val durSec = obj["duration"]?.jsonPrimitive?.intOrNull
                ?: ((obj["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L) / 1000L).toInt()
            TrackCandidate(
                titles = listOf(trackTitle),
                artists = artists,
                durationSec = durSec,
                ref = slug,
            )
        }
        return candidates.bestMatch(title, artist, duration)
    }

    private fun extractLyricsFromHtml(html: String): String? {
        val nextDataJson = NextDataRegex.find(html)?.groupValues?.getOrNull(1) ?: return null
        val root = runCatching { LyricsJson.parseToJsonElement(nextDataJson).jsonObject }.getOrNull()
            ?: return null
        val pageProps = root["props"]?.jsonObject?.get("pageProps")?.jsonObject ?: return null
        val songData = pageProps["songData"]?.jsonObject
            ?: pageProps["track"]?.jsonObject
            ?: pageProps

        val lrcArray = (songData["lrc"] as? JsonArray)
            ?: (songData["syncedLyrics"] as? JsonArray)
        if (!lrcArray.isNullOrEmpty()) {
            val timedLines = lrcArray.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val text = obj["line"]?.jsonPrimitive?.contentOrNull
                    ?: obj["text"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val startMs = obj["startMs"]?.jsonPrimitive?.longOrNull
                    ?: obj["time"]?.jsonPrimitive?.longOrNull
                    ?: return@mapNotNull null
                TimedLine(startMs = startMs.coerceAtLeast(0L), text = text.trim())
            }
            if (timedLines.hasLyrics()) return timedLines.toLrc()
        }

        val lrcString = songData["lrc"]?.jsonPrimitive?.contentOrNull
            ?: songData["syncedLyrics"]?.jsonPrimitive?.contentOrNull
        if (!lrcString.isNullOrBlank() && parseLrc(lrcString).hasLyrics()) {
            return lrcString.trim()
        }

        return songData["lyrics"]?.jsonPrimitive?.contentOrNull
            ?.replace("\r\n", "\n")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun buildFallbackSlug(artist: String, title: String): String {
        fun slugify(input: String): String = input
            .lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), "-")
            .trim('-')
        return listOf(slugify(artist), slugify(title))
            .filter { it.isNotEmpty() }
            .joinToString("-")
    }
}

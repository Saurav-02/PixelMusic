package com.saurav.pixelmusic.lyrics.providers.directlyrics

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

object Musixmatch {

    private const val BaseUrl = "https://apic-desktop.musixmatch.com/ws/1.1"
    private const val AppId = "web-desktop-app-v1.0"
    private const val TokenLifetimeMs = 10 * 60_000L

    private val tokenLock = Mutex()
    private var cachedToken: String? = null
    private var tokenExpiresAt: Long = 0L
    private val guid: String = UUID.randomUUID().toString()

    suspend fun getLyrics(
        title: String,
        artist: String,
        duration: Int,
        album: String? = null,
    ): Result<String> = runCatching {
        val token = getToken()
        val macroBody = lyricsHttp.get("$BaseUrl/macro.subtitles.get") {
            header("Cookie", "x-mxm-token-guid=$guid; x-mxm-user-id=")
            header("Origin", "https://musixmatch.com")
            header("Referer", "https://musixmatch.com/")
            parameter("format", "json")
            parameter("namespace", "lyrics_richsynched")
            parameter("subtitle_format", "lrc")
            parameter("app_id", AppId)
            parameter("usertoken", token)
            parameter("q_track", title)
            parameter("q_artist", artist)
            if (!album.isNullOrBlank()) parameter("q_album", album)
            if (duration > 0) parameter("q_duration", duration)
        }.bodyAsText()

        val root = LyricsJson.parseToJsonElement(macroBody).jsonObject
        val statusCode = root["message"]?.jsonObject
            ?.get("header")?.jsonObject
            ?.get("status_code")?.jsonPrimitive?.intOrNull
        if (statusCode == 401 || statusCode == 403) {
            tokenLock.withLock { cachedToken = null }
            throw IllegalStateException("Musixmatch token expired ($statusCode)")
        }

        val calls = root["message"]?.jsonObject
            ?.get("body")?.jsonObject
            ?.get("macro_calls")?.jsonObject
            ?: throw IllegalStateException("Musixmatch macro_calls missing")

        parseRichSync(calls)
            ?: parseSubtitleLrc(calls)
            ?: parsePlainLyrics(calls)
            ?: throw IllegalStateException("Musixmatch has no lyrics for this track")
    }

    private fun parseRichSync(calls: JsonObject): String? {
        val richSyncBody = calls["track.richsync.get"]?.jsonObject
            ?.get("message")?.jsonObject
            ?.get("body")?.jsonObject
            ?.get("richsync")?.jsonObject
            ?.get("richsync_body")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val array = runCatching { LyricsJson.parseToJsonElement(richSyncBody).jsonArray }.getOrNull()
            ?: return null

        val lines = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val tsSec = obj["ts"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val teSec = obj["te"]?.jsonPrimitive?.doubleOrNull ?: tsSec
            val text = obj["x"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null

            val startMs = (tsSec * 1000.0).toLong().coerceAtLeast(0L)
            val lineEndMs = (teSec * 1000.0).toLong().coerceAtLeast(startMs)
            val wordEntries = (obj["l"] as? JsonArray).orEmpty().mapNotNull { w ->
                val wObj = w as? JsonObject ?: return@mapNotNull null
                val c = wObj["c"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val offsetSec = wObj["o"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                if (c.isEmpty()) null else ((tsSec + offsetSec) * 1000.0).toLong().coerceAtLeast(startMs) to c
            }
            val words = wordEntries.mapIndexed { idx, (wStart, wText) ->
                val wEnd = wordEntries.getOrNull(idx + 1)?.first?.coerceAtLeast(wStart)
                    ?: lineEndMs.coerceAtLeast(wStart)
                TimedWord(text = wText, startMs = wStart, endMs = wEnd)
            }
            TimedLine(startMs = startMs, text = text, words = words)
        }
        return lines.takeIf { it.hasLyrics() }?.toLrc()
    }

    private fun parseSubtitleLrc(calls: JsonObject): String? {
        val subtitleBody = calls["track.subtitles.get"]?.jsonObject
            ?.get("message")?.jsonObject
            ?.get("body")?.jsonObject
            ?.get("subtitle_list")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("subtitle")?.jsonObject
            ?.get("subtitle_body")?.jsonPrimitive?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val parsed = parseLrc(subtitleBody)
        return if (parsed.hasLyrics()) subtitleBody else null
    }

    private fun parsePlainLyrics(calls: JsonObject): String? {
        val lyricsBody = calls["track.lyrics.get"]?.jsonObject
            ?.get("message")?.jsonObject
            ?.get("body")?.jsonObject
            ?.get("lyrics")?.jsonObject
            ?.get("lyrics_body")?.jsonPrimitive?.contentOrNull
            ?.replace("\r\n", "\n")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null

        // Strip Musixmatch commercial disclaimer footer if present
        val cleaned = lyricsBody
            .substringBefore("******* This Lyrics is NOT for Commercial use *******")
            .trim()
        return cleaned.takeIf { it.isNotBlank() }
    }

    private suspend fun getToken(): String = tokenLock.withLock {
        cachedToken?.takeIf { System.currentTimeMillis() < tokenExpiresAt }?.let { return it }
        val body = lyricsHttp.get("$BaseUrl/token.get") {
            header("Cookie", "x-mxm-token-guid=$guid; x-mxm-user-id=")
            header("Origin", "https://musixmatch.com")
            header("Referer", "https://musixmatch.com/")
            parameter("app_id", AppId)
            parameter("format", "json")
        }.bodyAsText()

        val root = LyricsJson.parseToJsonElement(body).jsonObject
        val token = root["message"]?.jsonObject
            ?.get("body")?.jsonObject
            ?.get("user_token")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() && it != "UpgradeOnlyUpgradeOnlyUpgradeOnlyUpgradeOnly" }
            ?: throw IllegalStateException("Failed to obtain Musixmatch token")

        cachedToken = token
        tokenExpiresAt = System.currentTimeMillis() + TokenLifetimeMs
        token
    }
}

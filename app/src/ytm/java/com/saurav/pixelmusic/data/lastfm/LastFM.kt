package com.saurav.pixelmusic.data.lastfm

import com.saurav.pixelmusic.data.lastfm.models.Authentication
import com.saurav.pixelmusic.data.lastfm.models.LastFmError
import com.saurav.pixelmusic.data.lastfm.models.TokenResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.*
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Last.fm Scrobble & Now Playing API client.
 * Kept strictly for track.scrobble, track.updateNowPlaying, auth.getToken, and auth.getSession.
 * All read operations use [LastFmWebClient] via the logged-in user's Last.fm web session.
 */
object LastFM {
    var sessionKey: String? = null

    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    private val client by lazy {
        HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(json)
            }
            defaultRequest { url("https://ws.audioscrobbler.com/2.0/") }
            expectSuccess = false
        }
    }

    private fun Map<String, String>.apiSig(secret: String): String {
        val sorted = toSortedMap()
        val toHash = sorted.entries.joinToString("") { it.key + it.value } + secret
        val digest = MessageDigest.getInstance("MD5").digest(toHash.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun HttpRequestBuilder.lastfmParams(
        method: String,
        apiKey: String,
        secret: String,
        sessionKey: String? = null,
        extra: Map<String, String> = emptyMap(),
        format: String = "json"
    ) {
        userAgent("PixelMusic (https://github.com/Saurav-02/PixelMusic)")
        val paramsForSig = mutableMapOf(
            "method" to method,
            "api_key" to apiKey
        ).apply {
            sessionKey?.let { put("sk", it) }
            putAll(extra)
        }
        val apiSig = paramsForSig.apiSig(secret)

        setBody(FormDataContent(Parameters.build {
            paramsForSig.forEach { (k, v) -> append(k, v) }
            append("api_sig", apiSig)
            append("format", format)
        }))
    }

    private fun HttpRequestBuilder.lastfmQueryParams(
        method: String,
        apiKey: String,
        secret: String,
        extra: Map<String, String> = emptyMap(),
        format: String = "json"
    ) {
        userAgent("PixelMusic (https://github.com/Saurav-02/PixelMusic)")
        val paramsForSig = mutableMapOf(
            "method" to method,
            "api_key" to apiKey
        ).apply {
            putAll(extra)
        }
        val apiSig = paramsForSig.apiSig(secret)
        url {
            paramsForSig.forEach { (k, v) -> parameters.append(k, v) }
            parameters.append("api_sig", apiSig)
            parameters.append("format", format)
        }
    }

    suspend fun getToken() = runCatching {
        if (!isInitialized()) throw IllegalStateException("Last.fm scrobbling key not configured.")
        val response = client.get {
            lastfmQueryParams(
                method = "auth.getToken",
                apiKey = API_KEY,
                secret = SECRET
            )
        }
        val responseText = response.bodyAsText()
        if (responseText.contains("\"error\"")) {
            val error = json.decodeFromString<LastFmError>(responseText)
            throw LastFmException(error.error, error.message)
        }
        json.decodeFromString<TokenResponse>(responseText)
    }

    suspend fun getSession(token: String) = runCatching {
        if (!isInitialized()) throw IllegalStateException("Last.fm scrobbling key not configured.")
        val response = client.get {
            lastfmQueryParams(
                method = "auth.getSession",
                apiKey = API_KEY,
                secret = SECRET,
                extra = mapOf("token" to token)
            )
        }
        val responseText = response.bodyAsText()
        if (responseText.contains("\"error\"")) {
            val error = json.decodeFromString<LastFmError>(responseText)
            throw LastFmException(error.error, error.message)
        }
        json.decodeFromString<Authentication>(responseText)
    }

    fun getAuthUrl(token: String): String {
        return "https://www.last.fm/api/auth/?api_key=$API_KEY&token=$token"
    }

    class LastFmException(val code: Int, val rawMessage: String) : Exception("[Error $code] $rawMessage") {
        override fun toString(): String = "LastFmException(code=$code, message=$rawMessage)"
    }

    suspend fun updateNowPlaying(
        artist: String, track: String,
        album: String? = null, trackNumber: Int? = null, duration: Int? = null
    ) = runCatching {
        if (!isInitialized()) return@runCatching
        val sk = sessionKey?.takeIf { it.isNotBlank() } ?: return@runCatching
        val response = client.post {
            lastfmParams(
                method = "track.updateNowPlaying",
                apiKey = API_KEY,
                secret = SECRET,
                sessionKey = sk,
                extra = buildMap {
                    put("artist", artist)
                    put("track", track)
                    album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
                    trackNumber?.takeIf { it > 0 }?.let { put("trackNumber", it.toString()) }
                    duration?.takeIf { it > 0 }?.let { put("duration", it.toString()) }
                }
            )
        }
        val responseText = response.bodyAsText()
        if (responseText.contains("\"error\"")) {
            val error = json.decodeFromString<LastFmError>(responseText)
            throw LastFmException(error.error, error.message)
        }
    }

    suspend fun scrobble(
        artist: String, track: String, timestamp: Long,
        album: String? = null, trackNumber: Int? = null, duration: Int? = null
    ) = runCatching {
        if (!isInitialized()) return@runCatching
        val sk = sessionKey?.takeIf { it.isNotBlank() } ?: return@runCatching
        val response = client.post {
            lastfmParams(
                method = "track.scrobble",
                apiKey = API_KEY,
                secret = SECRET,
                sessionKey = sk,
                extra = buildMap {
                    put("artist[0]", artist)
                    put("track[0]", track)
                    put("timestamp[0]", timestamp.toString())
                    album?.takeIf { it.isNotBlank() }?.let { put("album[0]", it) }
                    trackNumber?.takeIf { it > 0 }?.let { put("trackNumber[0]", it.toString()) }
                    duration?.takeIf { it > 0 }?.let { put("duration[0]", it.toString()) }
                }
            )
        }
        val responseText = response.bodyAsText()
        if (responseText.contains("\"error\"")) {
            val error = json.decodeFromString<LastFmError>(responseText)
            throw LastFmException(error.error, error.message)
        }
    }

    private var API_KEY: String = ""
    private var SECRET: String = ""

    fun initialize(apiKey: String, secret: String) {
        API_KEY = apiKey.trim()
        SECRET = secret.trim()
    }

    fun isInitialized(): Boolean = API_KEY.isNotEmpty() && SECRET.isNotEmpty()

    const val DEFAULT_SCROBBLE_DELAY_PERCENT = 0.5f
    const val DEFAULT_SCROBBLE_MIN_SONG_DURATION = 30
    const val DEFAULT_SCROBBLE_DELAY_SECONDS = 180
}

/*
 * ArchiveTune (2026)
 * © Chartreux Westia — github.com/ianshulyadav
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */





package saurav.shru.pixelmusic.innertube

import saurav.shru.pixelmusic.innertube.models.Context
import saurav.shru.pixelmusic.innertube.models.MediaInfo
import saurav.shru.pixelmusic.innertube.models.ReturnYouTubeDislikeResponse
import saurav.shru.pixelmusic.innertube.models.YouTubeClient
import saurav.shru.pixelmusic.innertube.models.YouTubeLocale
import saurav.shru.pixelmusic.innertube.models.body.*
import saurav.shru.pixelmusic.innertube.models.response.NextResponse
import saurav.shru.pixelmusic.innertube.utils.parseCookieString
import saurav.shru.pixelmusic.innertube.utils.sha1
import io.ktor.client.*
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.compression.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import java.net.Proxy
import java.io.IOException
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import kotlinx.coroutines.delay
import java.util.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Provide access to InnerTube endpoints.
 * For making HTTP requests, not parsing response.
 */
@OptIn(ExperimentalEncodingApi::class)
class InnerTube {
    private var httpClient = createClient()

    // Do not force gl from Locale.getDefault().country (most Android phones use en-US even outside the US,
    // which forces US recommendations and overrides real IP/account geolocation). Leave gl = null by default
    // so YouTube Music uses the user's real IP + Google Account region, matching the official YTM app.
    var locale = YouTubeLocale(
        gl = null,
        hl = Locale.getDefault().language.ifBlank { "en" }
    )
    @Volatile
    private var authState: PlaybackAuthState = PlaybackAuthState.EMPTY

    var visitorData: String?
        get() = authState.visitorData
        set(value) {
            authState = authState.copy(visitorData = value).normalized()
        }
    var dataSyncId: String?
        get() = authState.dataSyncId
        set(value) {
            authState = authState.copy(dataSyncId = value).normalized()
        }
    var poToken: String?
        get() = authState.poToken
        set(value) {
            authState = authState.copy(poToken = value).normalized()
        }
    var cookie: String?
        get() = authState.cookie
        set(value) {
            authState = authState.copy(cookie = value).normalized()
        }

    var proxy: Proxy? = null
        set(value) {
            field = value
            httpClient.close()
            httpClient = createClient()
        }

    var proxyUsername: String? = null
        set(value) {
            field = value
            httpClient.close()
            httpClient = createClient()
        }

    var proxyPassword: String? = null
        set(value) {
            field = value
            httpClient.close()
            httpClient = createClient()
        }

    private fun safelyGetInetAddress(host: String): InetAddress? {
        return try {
            InetAddress.getByName(host)
        } catch (e: Exception) {
            null
        }
    }

    private val cloudflareDns by lazy {
        val bootstrapClient = OkHttpClient.Builder().build()
        val dnsIps = listOfNotNull(
            safelyGetInetAddress("1.1.1.1"),
            safelyGetInetAddress("1.0.0.1"),
            safelyGetInetAddress("2606:4700:4700::1111"),
            safelyGetInetAddress("2606:4700:4700::1001")
        )
        DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
            .bootstrapDnsHosts(dnsIps)
            .build()
    }

    private val googleDns by lazy {
        val bootstrapClient = OkHttpClient.Builder().build()
        val dnsIps = listOfNotNull(
            safelyGetInetAddress("8.8.8.8"),
            safelyGetInetAddress("8.8.4.4"),
            safelyGetInetAddress("2001:4860:4860::8888"),
            safelyGetInetAddress("2001:4860:4860::8844")
        )
        DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url("https://dns.google/dns-query".toHttpUrl())
            .bootstrapDnsHosts(dnsIps)
            .build()
    }

    var dns: Dns = Dns { hostname ->
        try {
            cloudflareDns.lookup(hostname)
        } catch (e: Exception) {
            try {
                googleDns.lookup(hostname)
            } catch (ex: Exception) {
                try {
                    Dns.SYSTEM.lookup(hostname)
                } catch (ey: Exception) {
                    throw ex
                }
            }
        }
    }
        set(value) {
            field = value
            httpClient.close()
            httpClient = createClient()
        }

    var useLoginForBrowse: Boolean = false

    fun currentAuthState(): PlaybackAuthState = authState

    fun applyAuthState(value: PlaybackAuthState) {
        authState = value.normalized()
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun createClient() = HttpClient(OkHttp) {
        expectSuccess = true

        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                explicitNulls = false
                encodeDefaults = true
            })
        }

        install(ContentEncoding) {
            gzip(0.9F)
            deflate(0.8F)
        }

        install(HttpTimeout) {
            requestTimeoutMillis = 35_000
            connectTimeoutMillis = 20_000
            socketTimeoutMillis = 30_000
        }

        engine {
            config {
                dns(this@InnerTube.dns)
                if (this@InnerTube.proxy != null && !proxyUsername.isNullOrBlank() && !proxyPassword.isNullOrBlank()) {
                    proxyAuthenticator { _, response ->
                        val credential = okhttp3.Credentials.basic(proxyUsername!!, proxyPassword!!)
                        response.request.newBuilder()
                            .header("Proxy-Authorization", credential)
                            .build()
                    }
                }
            }
            if (this@InnerTube.proxy != null) {
                proxy = this@InnerTube.proxy
            }
        }

        defaultRequest {
            url(YouTubeClient.API_URL_YOUTUBE_MUSIC)
        }
    }

    private fun buildSapisidAuthorizationHeader(
        cookieMap: Map<String, String>,
        origin: String,
    ): String? {
        val currentTime = System.currentTimeMillis() / 1000
        val parts = buildList {
            cookieMap["SAPISID"]?.takeIf { it.isNotBlank() }?.let { sid ->
                add("SAPISIDHASH ${currentTime}_${sha1("$currentTime $sid $origin")}")
            }
            cookieMap["__Secure-1PAPISID"]?.takeIf { it.isNotBlank() }?.let { sid1p ->
                add("SAPISID1PHASH ${currentTime}_${sha1("$currentTime $sid1p $origin")}")
            }
            cookieMap["__Secure-3PAPISID"]?.takeIf { it.isNotBlank() }?.let { sid3p ->
                add("SAPISID3PHASH ${currentTime}_${sha1("$currentTime $sid3p $origin")}")
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private fun HttpRequestBuilder.ytClient(
        client: YouTubeClient,
        setLogin: Boolean = false,
        authState: PlaybackAuthState = currentAuthState(),
        forceAnonymous: Boolean = false,
        includePrettyPrint: Boolean = true,
        isJsonApiRequest: Boolean = true,
    ) {
        val requestOrigin = client.requestOrigin()
        val requestReferer = client.requestReferer()
        val cookieMap = authState.cookie?.let(::parseCookieString).orEmpty()
        if (isJsonApiRequest) {
            contentType(ContentType.Application.Json)
        }
        headers {
            if (isJsonApiRequest) {
                append("X-Goog-Api-Format-Version", "1")
            }
            append("X-YouTube-Client-Name", client.clientId)
            append("X-YouTube-Client-Version", client.clientVersion)
            append("Origin", requestOrigin)
            append("X-Origin", requestOrigin)
            append("Referer", requestReferer)
            if (!forceAnonymous) {
                authState.visitorData?.let { append("X-Goog-Visitor-Id", it) }
            }
            if (setLogin && client.loginSupported) {
                append("X-Goog-AuthUser", "0")
                authState.delegatedPageId?.let { pageId ->
                    append("X-Goog-PageId", pageId)
                }
                authState.cookie?.let { cookie ->
                    append("Cookie", cookie)
                    buildSapisidAuthorizationHeader(cookieMap, requestOrigin)?.let { authHeader ->
                        append("Authorization", authHeader)
                    }
                }
            }
        }
        userAgent(client.userAgent)
        if (includePrettyPrint) {
            parameter("prettyPrint", false)
        }
    }

    /**
     * Simple retry wrapper for transient network errors (socket aborts, timeouts, DNS failures).
     * Retries the given block up to [maxAttempts] times with exponential backoff.
     * Handles IOException, SocketTimeoutException, and ConnectException which are common on mobile data.
     * Cancellation is respected since [delay] will throw if the coroutine is cancelled.
     */
    private suspend fun <T> withRetry(
        maxAttempts: Int = 4,
        initialDelay: Long = 800L,
        factor: Double = 2.0,
        block: suspend () -> T,
    ): T {
        var currentDelay = initialDelay
        var attempt = 0
        var lastException: Exception? = null
        while (attempt < maxAttempts) {
            try {
                return block()
            } catch (e: io.ktor.client.plugins.HttpRequestTimeoutException) {
                lastException = e
                attempt++
                if (attempt >= maxAttempts) throw e
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong()
            } catch (e: java.net.SocketTimeoutException) {
                lastException = e
                attempt++
                if (attempt >= maxAttempts) throw e
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong()
            } catch (e: java.net.ConnectException) {
                lastException = e
                attempt++
                if (attempt >= maxAttempts) throw e
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong()
            } catch (e: IOException) {
                lastException = e
                attempt++
                if (attempt >= maxAttempts) throw e
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong()
            }
        }
        throw lastException ?: IOException("withRetry exhausted all $maxAttempts attempts")
    }

    suspend fun search(
        client: YouTubeClient,
        query: String? = null,
        params: String? = null,
        continuation: String? = null,
        setLogin: Boolean = useLoginForBrowse,
    ) = withRetry {
        val finalSetLogin = setLogin || useLoginForBrowse
        httpClient.post("search") {
            ytClient(client, setLogin = finalSetLogin)
            setBody(
                SearchBody(
                    context = client.toContext(
                        locale,
                        visitorData,
                        if (finalSetLogin) authState.onBehalfOfUserId else null
                    ),
                    query = query,
                    params = params
                )
            )
            parameter("continuation", continuation)
            parameter("ctoken", continuation)
        }
    }

    suspend fun player(
        client: YouTubeClient,
        videoId: String,
        playlistId: String?,
        signatureTimestamp: Int?,
        poToken: String? = null,
        cpn: String? = null,
        setLogin: Boolean = true,
        authState: PlaybackAuthState = currentAuthState(),
    ) = withRetry {
        val onBehalfOfUserId = if (setLogin && client.loginSupported) authState.onBehalfOfUserId else null
        try {
            executePlayerRequest(
                client = client,
                videoId = videoId,
                playlistId = playlistId,
                signatureTimestamp = signatureTimestamp,
                poToken = poToken,
                cpn = cpn,
                setLogin = setLogin,
                authState = authState,
                onBehalfOfUserId = onBehalfOfUserId,
            )
        } catch (failure: Throwable) {
            if (!shouldRetryPlayerRequestWithoutDataSyncId(failure, !onBehalfOfUserId.isNullOrBlank())) throw failure
            executePlayerRequest(
                client = client,
                videoId = videoId,
                playlistId = playlistId,
                signatureTimestamp = signatureTimestamp,
                poToken = poToken,
                cpn = cpn,
                setLogin = setLogin,
                authState = authState,
                onBehalfOfUserId = null,
            )
        }
    }

    private suspend fun executePlayerRequest(
        client: YouTubeClient,
        videoId: String,
        playlistId: String?,
        signatureTimestamp: Int?,
        poToken: String?,
        cpn: String? = null,
        setLogin: Boolean,
        authState: PlaybackAuthState,
        onBehalfOfUserId: String?,
    ) = httpClient.post("player") {
        ytClient(client, setLogin = setLogin, authState = authState)
        if (!cpn.isNullOrBlank()) {
            parameter("cpn", cpn)
        }
        setBody(
            PlayerBody(
                context = client.toContext(
                    locale = locale,
                    visitorData = authState.visitorData,
                    dataSyncId = onBehalfOfUserId,
                ).let {
                    if (client.isEmbedded) {
                        it.copy(
                            thirdParty = Context.ThirdParty(
                                embedUrl = "https://www.youtube.com/watch?v=${videoId}"
                            )
                        )
                    } else it
                },
                videoId = videoId,
                playlistId = playlistId,
                playbackContext = if (client.useSignatureTimestamp && signatureTimestamp != null) {
                    PlayerBody.PlaybackContext(
                        PlayerBody.PlaybackContext.ContentPlaybackContext(
                            signatureTimestamp
                        )
                    )
                } else null,
                serviceIntegrityDimensions = poToken?.let {
                    PlayerBody.ServiceIntegrityDimensions(poToken = it)
                },
                cpn = cpn,
            )
        )
    }

    private fun shouldRetryPlayerRequestWithoutDataSyncId(
        failure: Throwable,
        includeDataSyncId: Boolean,
    ): Boolean {
        if (!includeDataSyncId) return false
        val clientError = failure as? ClientRequestException ?: return false
        if (clientError.response.status != HttpStatusCode.BadRequest) return false
        val message = clientError.message.orEmpty()
        if (!message.contains("/youtubei/v1/player", ignoreCase = true)) return false
        return message.contains("INVALID_ARGUMENT", ignoreCase = true) ||
            message.contains("invalid argument", ignoreCase = true)
    }

    private fun urlHasParam(url: String, name: String): Boolean =
        url.contains("?$name=") || url.contains("&$name=")

    suspend fun registerPlayback(
        url: String,
        cpn: String? = null,
        playlistId: String?,
        poToken: String? = null,
        client: YouTubeClient = YouTubeClient.WEB_REMIX,
        authState: PlaybackAuthState = currentAuthState(),
    ) = withRetry {
        httpClient.get(url) {
            ytClient(
                client = client,
                setLogin = true,
                authState = authState,
                includePrettyPrint = false,
                isJsonApiRequest = false,
            )
            if (!urlHasParam(url, "ver")) {
                parameter("ver", "2")
            }
            if (!urlHasParam(url, "c")) {
                parameter("c", client.clientName)
            }
            if (!cpn.isNullOrBlank() && !urlHasParam(url, "cpn")) {
                parameter("cpn", cpn)
            }

            if (!poToken.isNullOrBlank() && !urlHasParam(url, "pot")) {
                parameter("pot", poToken)
            }

            if (playlistId != null && !urlHasParam(url, "list")) {
                parameter("list", playlistId)
                parameter("referrer", "https://music.youtube.com/playlist?list=$playlistId")
            }
        }
    }

    suspend fun registerWatchtime(
        url: String,
        cpn: String? = null,
        playlistId: String?,
        st: String,
        et: String,
        cmt: String = "",
        durationSec: Float = 0f,
        state: String = "playing",
        isFinal: Boolean = false,
        poToken: String? = null,
        client: YouTubeClient = YouTubeClient.WEB_REMIX,
        authState: PlaybackAuthState = currentAuthState(),
    ) = withRetry {
        httpClient.get(url) {
            ytClient(
                client = client,
                setLogin = true,
                authState = authState,
                includePrettyPrint = false,
                isJsonApiRequest = false,
            )
            if (!urlHasParam(url, "ver")) {
                parameter("ver", "2")
            }
            if (!urlHasParam(url, "c")) {
                parameter("c", client.clientName)
            }
            if (!cpn.isNullOrBlank() && !urlHasParam(url, "cpn")) {
                parameter("cpn", cpn)
            }
            parameter("st", st)
            parameter("et", et)
            if (!poToken.isNullOrBlank() && !urlHasParam(url, "pot")) {
                parameter("pot", poToken)
            }
            if (!playlistId.isNullOrBlank() && !urlHasParam(url, "list")) {
                parameter("list", playlistId)
                parameter("referrer", "https://music.youtube.com/playlist?list=$playlistId")
            }
        }
    }

    suspend fun reportWatchtime(
        url: String,
        cpn: String? = null,
        customParams: Map<String, String>,
        poToken: String? = null,
        client: YouTubeClient = YouTubeClient.WEB_REMIX,
        authState: PlaybackAuthState = currentAuthState(),
    ) = withRetry {
        httpClient.get(url) {
            ytClient(
                client = client,
                setLogin = true,
                authState = authState,
                includePrettyPrint = false,
                isJsonApiRequest = false,
            )
            if (!urlHasParam(url, "ver")) {
                parameter("ver", "2")
            }
            if (!urlHasParam(url, "c")) {
                parameter("c", client.clientName)
            }
            if (!cpn.isNullOrBlank() && !urlHasParam(url, "cpn")) {
                parameter("cpn", cpn)
            }
            customParams.forEach { (key, value) ->
                if (!urlHasParam(url, key)) {
                    parameter(key, value)
                }
            }
            if (!poToken.isNullOrBlank() && !urlHasParam(url, "pot")) {
                parameter("pot", poToken)
            }
        }
    }

    suspend fun atr(
        url: String,
        cpn: String? = null,
        playlistId: String? = null,
        poToken: String? = null,
        client: YouTubeClient = YouTubeClient.WEB_REMIX,
        authState: PlaybackAuthState = currentAuthState(),
    ) = withRetry {
        httpClient.post(url) {
            ytClient(client, true, authState = authState, includePrettyPrint = false)
            val nowMs = System.currentTimeMillis().toString()
            headers {
                append("X-Goog-Event-Time", nowMs)
                append("X-Goog-Request-Time", nowMs)
            }
            if (!cpn.isNullOrBlank() && !urlHasParam(url, "cpn")) {
                parameter("cpn", cpn)
            }
            if (!playlistId.isNullOrBlank() && !urlHasParam(url, "list")) {
                parameter("list", playlistId)
                parameter("referrer", "https://music.youtube.com/playlist?list=$playlistId")
            }
            if (!poToken.isNullOrBlank() && !urlHasParam(url, "pot")) {
                parameter("pot", poToken)
            }
        }
    }

    suspend fun browse(
        client: YouTubeClient,
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        formData: BrowseBody.FormData? = null,
        setLogin: Boolean = false,
        forceAnonymous: Boolean = false,
        localeOverride: YouTubeLocale? = null,
    ) = withRetry {
        httpClient.post("browse") {
            val finalSetLogin = if (forceAnonymous) false else (setLogin || useLoginForBrowse)
            ytClient(client, setLogin = finalSetLogin, forceAnonymous = forceAnonymous)
            setBody(
                BrowseBody(
                    context = client.toContext(
                        localeOverride ?: locale,
                        if (forceAnonymous) null else visitorData,
                        if (finalSetLogin) authState.onBehalfOfUserId else null
                    ),
                    browseId = browseId,
                    params = params,
                    continuation = continuation,
                    formData = formData
                )
            )
        }
    }

    suspend fun next(
        client: YouTubeClient,
        videoId: String?,
        playlistId: String?,
        playlistSetVideoId: String?,
        index: Int?,
        params: String?,
        continuation: String? = null,
    ) = withRetry {
        httpClient.post("next") {
            ytClient(client, setLogin = true)
            setBody(
                NextBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    videoId = videoId,
                    playlistId = playlistId,
                    playlistSetVideoId = playlistSetVideoId,
                    index = index,
                    params = params,
                    continuation = continuation
                )
            )
        }
    }

    suspend fun getSearchSuggestions(
        client: YouTubeClient,
        input: String,
    ) = withRetry {
        httpClient.post("music/get_search_suggestions") {
            ytClient(client)
            setBody(
                GetSearchSuggestionsBody(
                    context = client.toContext(locale, visitorData, null),
                    input = input
                )
            )
        }
    }

    suspend fun getQueue(
        client: YouTubeClient,
        videoIds: List<String>?,
        playlistId: String?,
    ) = withRetry {
        httpClient.post("music/get_queue") {
            ytClient(client)
            setBody(
                GetQueueBody(
                    context = client.toContext(locale, visitorData, null),
                    videoIds = videoIds,
                    playlistId = playlistId
                )
            )
        }
    }

    suspend fun getTranscript(
        client: YouTubeClient,
        videoId: String,
    ) = withRetry {
        httpClient.post("https://music.youtube.com/youtubei/v1/get_transcript") {
            parameter("key", "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX3")
            headers {
                append("Content-Type", "application/json")
            }
            setBody(
                GetTranscriptBody(
                    context = client.toContext(locale, null, null),
                    params = Base64.Default.encode(
                        "\n${11.toChar()}$videoId".encodeToByteArray()
                    )
                )
            )
        }
    }

    suspend fun getSwJsData() = withRetry { httpClient.get("https://music.youtube.com/sw.js_data") }

    suspend fun getEmbedPageHtml(videoId: String) = withRetry {
        httpClient.get("https://www.youtube.com/embed/$videoId") {
            userAgent(YouTubeClient.USER_AGENT_WEB)
        }
    }

    suspend fun getPlayerConfigsJson() = withRetry {
        httpClient.get("https://raw.githubusercontent.com/ZemerTeam/zemer-cipher/master/library/src/main/assets/player_configs.json")
    }

    suspend fun getPlainText(url: String) = withRetry {
        httpClient.get(url) {
            userAgent(YouTubeClient.USER_AGENT_WEB)
        }
    }


    suspend fun accountMenu(client: YouTubeClient) = withRetry {
        httpClient.post("account/account_menu") {
            ytClient(client, setLogin = true)
            setBody(AccountMenuBody(client.toContext(locale, visitorData, dataSyncId)))
        }
    }

    suspend fun likeVideo(
        client: YouTubeClient,
        videoId: String,
    ) = withRetry {
        httpClient.post("like/like") {
            ytClient(client, setLogin = true)
            setBody(
                LikeBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    target = LikeBody.Target(videoId = videoId)
                )
            )
        }
    }

    suspend fun unlikeVideo(
        client: YouTubeClient,
        videoId: String,
    ) = withRetry {
        httpClient.post("like/removelike") {
            ytClient(client, setLogin = true)
            setBody(
                LikeBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    target = LikeBody.Target(videoId = videoId)
                )
            )
        }
    }

    suspend fun subscribeChannel(
        client: YouTubeClient,
        channelId: String,
    ) = withRetry {
        httpClient.post("subscription/subscribe") {
            ytClient(client, setLogin = true)
            setBody(
                SubscribeBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    channelIds = listOf(channelId)
                )
            )
        }
    }

    suspend fun unsubscribeChannel(
        client: YouTubeClient,
        channelId: String,
    ) = withRetry {
        httpClient.post("subscription/unsubscribe") {
            ytClient(client, setLogin = true)
            setBody(
                SubscribeBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    channelIds = listOf(channelId)
                )
            )
        }
    }

    suspend fun likePlaylist(
        client: YouTubeClient,
        playlistId: String,
    ) = withRetry {
        httpClient.post("like/like") {
            ytClient(client, setLogin = true)
            setBody(
                LikeBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    target = LikeBody.Target(playlistId = playlistId)
                )
            )
        }
    }

    suspend fun unlikePlaylist(
        client: YouTubeClient,
        playlistId: String,
    ) = withRetry {
        httpClient.post("like/removelike") {
            ytClient(client, setLogin = true)
            setBody(
                LikeBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    target = LikeBody.Target(playlistId = playlistId)
                )
            )
        }
    }

    suspend fun addToPlaylist(
        client: YouTubeClient,
        playlistId: String,
        videoId: String,
    ) = withRetry {
        httpClient.post("browse/edit_playlist") {
            ytClient(client, setLogin = true)
            setBody(
                EditPlaylistBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    playlistId = playlistId.removePrefix("VL"),
                    actions = listOf(
                        Action(action = "ACTION_ADD_VIDEO", addedVideoId = videoId)
                    )
                )
            )
        }
    }

    suspend fun addPlaylistToPlaylist(
        client: YouTubeClient,
        playlistId: String,
        addPlaylistId: String,
    ) = withRetry {
        httpClient.post("browse/edit_playlist") {
            ytClient(client, setLogin = true)
            setBody(
                EditPlaylistBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    playlistId = playlistId.removePrefix("VL"),
                    actions = listOf(
                        Action(action = "ACTION_ADD_PLAYLIST", addedFullListId = addPlaylistId)
                    )
                )
            )
        }
    }

    suspend fun removeFromPlaylist(
        client: YouTubeClient,
        playlistId: String,
        videoId: String,
        setVideoId: String,
    ) = withRetry {
        httpClient.post("browse/edit_playlist") {
            ytClient(client, setLogin = true)
            setBody(
                EditPlaylistBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    playlistId = playlistId.removePrefix("VL"),
                    actions = listOf(
                        Action(
                            action = "ACTION_REMOVE_VIDEO",
                            removedVideoId = videoId,
                            setVideoId = setVideoId,
                        )
                    )
                )
            )
        }
    }

    suspend fun moveSongPlaylist(
        client: YouTubeClient,
        playlistId: String,
        setVideoId: String,
        successorSetVideoId: String? = null,
        predecessorSetVideoId: String? = null,
    ) = withRetry {
        val action = if (successorSetVideoId != null) {
            Action(
                action = "ACTION_MOVE_VIDEO_BEFORE",
                movedSetVideoIdSuccessor = successorSetVideoId,
                setVideoId = setVideoId,
            )
        } else if (predecessorSetVideoId != null) {
            Action(
                action = "ACTION_MOVE_VIDEO_AFTER",
                movedSetVideoIdPredecessor = predecessorSetVideoId,
                setVideoId = setVideoId,
            )
        } else {
            Action(
                action = "ACTION_MOVE_VIDEO_BEFORE",
                movedSetVideoIdSuccessor = null,
                setVideoId = setVideoId,
            )
        }
        httpClient.post("browse/edit_playlist") {
            ytClient(client, setLogin = true)
            setBody(
                EditPlaylistBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    playlistId = playlistId.removePrefix("VL"),
                    actions = listOf(action)
                )
            )
        }
    }

    suspend fun createPlaylist(
        client: YouTubeClient,
        title: String,
        videoIds: List<String>? = null,
    ) = withRetry {
        httpClient.post("playlist/create") {
            ytClient(client, true)
            setBody(
                CreatePlaylistBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    title = title,
                    videoIds = videoIds
                )
            )
        }
    }

    suspend fun renamePlaylist(
        client: YouTubeClient,
        playlistId: String,
        name: String,
    ) = withRetry {
        httpClient.post("browse/edit_playlist") {
            ytClient(client, setLogin = true)
            setBody(
                EditPlaylistBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    playlistId = playlistId.removePrefix("VL"),
                    actions = listOf(
                        Action(
                            action = "ACTION_SET_PLAYLIST_NAME",
                            playlistName = name
                        )
                    )
                )
            )
        }
    }

    @kotlinx.serialization.Serializable
    private data class FeedbackBody(
        val context: Context,
        val feedbackTokens: List<String>,
        val isFeedbackTokenUnauthenticated: Boolean = false
    )

    suspend fun feedback(
        client: YouTubeClient,
        feedbackTokens: List<String>
    ) = withRetry {
        httpClient.post("feedback") {
            ytClient(client, setLogin = true)
            setBody(
                FeedbackBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    feedbackTokens = feedbackTokens,
                    isFeedbackTokenUnauthenticated = cookie == null
                )
            )
        }
    }

    suspend fun deletePlaylist(
        client: YouTubeClient,
        playlistId: String,
    ) = withRetry {
        httpClient.post("playlist/delete") {
            println("deleting $playlistId")
            ytClient(client, setLogin = true)
            setBody(
                PlaylistDeleteBody(
                    context = client.toContext(locale, visitorData, dataSyncId),
                    playlistId = playlistId.removePrefix("VL")
                )
            )
        }
    }

    private suspend fun returnYouTubeDislike(videoId: String) = withRetry {
        httpClient.get("https://returnyoutubedislikeapi.com/Votes?videoId=$videoId") {
            contentType(ContentType.Application.Json)
        }
    }


    suspend fun getMediaInfo(videoId: String): Result<MediaInfo> =
        runCatching {
            val response = next(client = YouTubeClient.WEB, videoId, null, null, null, null, null).body<NextResponse>()

            val baseForInfo =
                response.contents?.twoColumnWatchNextResults
                    ?.results
                    ?.results
                    ?.content
                    ?.find {
                        it?.videoSecondaryInfoRenderer != null
                    }?.videoSecondaryInfoRenderer

            val baseForTitle =
                response.contents?.twoColumnWatchNextResults
                    ?.results
                    ?.results
                    ?.content
                    ?.find {
                        it?.videoPrimaryInfoRenderer != null
                    }?.videoPrimaryInfoRenderer

            val returnYouTubeDislikeResponse =
                runCatching { returnYouTubeDislike(videoId).body<ReturnYouTubeDislikeResponse>() }.getOrNull()

            return@runCatching MediaInfo(
                videoId = videoId,
                title = baseForTitle
                    ?.title
                    ?.runs
                    ?.firstOrNull()
                    ?.text,
                author = baseForInfo
                    ?.owner
                    ?.videoOwnerRenderer
                    ?.title
                    ?.runs
                    ?.firstOrNull()
                    ?.text,
                authorId =
                    baseForInfo
                        ?.owner
                        ?.videoOwnerRenderer
                        ?.navigationEndpoint
                        ?.browseEndpoint
                        ?.browseId,
                authorThumbnail =
                    baseForInfo
                        ?.owner
                        ?.videoOwnerRenderer
                        ?.thumbnail
                        ?.thumbnails
                        ?.find {
                            it.height == 48
                        }?.url
                        ?.replace("s48", "s960"),
                description = baseForInfo?.attributedDescription?.content,
                subscribers =
                    baseForInfo
                        ?.owner
                        ?.videoOwnerRenderer
                        ?.subscriberCountText
                        ?.simpleText?.split(" ")?.firstOrNull(),
                uploadDate = baseForTitle?.dateText?.simpleText,
                viewCount = returnYouTubeDislikeResponse?.viewCount,
                like = returnYouTubeDislikeResponse?.likes,
                dislike = returnYouTubeDislikeResponse?.dislikes,
            )

        }


}

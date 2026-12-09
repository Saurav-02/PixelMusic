package com.saurav.pixelmusic.utils

import android.content.Context
import android.net.ConnectivityManager
import com.metrolist.innertubex.InnerTubeLogLevel
import com.metrolist.innertubex.InnerTubeLogger
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality as InnerTubeXAudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.PoTokenResult as InnerTubeXPoTokenResult
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.YtConfigParser
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.generateClientPlaybackNonce
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import com.saurav.pixelmusic.data.preferences.StreamingAudioQuality
import com.saurav.pixelmusic.utils.potoken.PoTokenGenerator
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.Thumbnail
import saurav.shru.pixelmusic.innertube.models.Thumbnails
import saurav.shru.pixelmusic.innertube.models.response.PlayerResponse
import timber.log.Timber
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

/** The primary stream extraction entry point for PixelMusic powered by InnerTubeX & Zemer Cipher. */
object InnerTubeXPlayer {
    private const val TAG = "InnerTubeXPlayer"
    private const val STREAM_CLIENT_FAILURE_TTL_MS = 5 * 60 * 1000L
    private const val DEFAULT_STREAM_TTL_SECONDS = 5 * 60
    private const val SESSION_REFRESH_COOLDOWN_MS = 15_000L

    @Volatile
    private var applicationContext: Context? = null

    @Volatile
    private var currentBundle: ExtractionBundle? = null

    @Volatile
    private var scopedVisitorData: String? = null

    private val bundleMutex = Mutex()
    private val streamClientFailures = java.util.concurrent.ConcurrentHashMap<String, FailedStreamClients>()
    private val lastSessionRefreshElapsedMs = java.util.concurrent.atomic.AtomicLong(0L)

    private var httpClient = createHttpClient()
    private var innerTubeX = com.metrolist.innertubex.InnerTube(httpClient)
    private var transportGeneration = 0L

    @Synchronized
    fun initialize(context: Context) {
        if (applicationContext == null) applicationContext = context.applicationContext
    }

    suspend fun getFreshVisitorData(): String? = runCatching {
        innerTubeX.fetchFreshVisitorData()
    }.getOrNull()

    private val playerConfigStsRegex = Regex(""""sts"\s*:\s*(\d+)""")

    /**
     * Returns true when InnerTubeXPlayer is using the active account's visitorData rather than
     * an isolated anonymous visitor token, so its authenticated tracking URLs match the account.
     */
    fun isUsingAccountVisitorData(): Boolean {
        val scoped = scopedVisitorData
        val accountVisitor = YouTube.accountAuthSnapshot.visitorData ?: YouTube.visitorData
        return scoped.isNullOrBlank() || scoped == accountVisitor
    }

    /**
     * Reads the latest signatureTimestamp (`sts`) from InnerTubeX's cached player_configs.json.
     */
    fun getCachedSignatureTimestamp(): Int? {
        if (applicationContext == null) return null
        val json = runCatching { configRepository.cachedJson }.getOrNull().orEmpty()
        if (json.isBlank()) return null
        return playerConfigStsRegex.findAll(json)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .maxOrNull()
    }

    /**
     * Mints a genuine WebView BotGuard player PoToken for authenticated WEB_REMIX /player calls
     * (such as watch-history tracking URL resolution). Returns null if uninitialized or unavailable.
     */
    suspend fun getWebPlayerPoToken(
        videoId: String,
        sessionId: String?,
    ): String? {
        if (applicationContext == null) return null
        val effectiveSession = sessionId?.takeIf { it.isNotBlank() }
            ?: YouTube.accountAuthSnapshot.visitorData?.takeIf { it.isNotBlank() }
            ?: YouTube.visitorData?.takeIf { it.isNotBlank() }
            ?: return null
        return runCatching {
            poTokenGenerator.getWebClientPoToken(videoId, effectiveSession)?.playerRequestPoToken
        }.getOrNull()
    }

    private fun createHttpClient() =
        HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        explicitNulls = false
                        encodeDefaults = true
                    }
                )
            }
            install(ContentEncoding) {
                gzip(0.9F)
                deflate(0.8F)
            }
            engine {
                config {
                    connectionPool(okhttp3.ConnectionPool(10, 5, TimeUnit.MINUTES))
                    connectTimeout(30, TimeUnit.SECONDS)
                    readTimeout(60, TimeUnit.SECONDS)
                    writeTimeout(60, TimeUnit.SECONDS)
                    protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
                    retryOnConnectionFailure(true)
                }
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 60_000
                connectTimeoutMillis = 30_000
                socketTimeoutMillis = 60_000
            }
            defaultRequest {
                url("https://music.youtube.com/youtubei/v1/")
                header("Accept", "application/json")
                header("Cache-Control", "no-cache")
            }
        }

    suspend fun prewarm() = bundle().extractor.prewarm()

    suspend fun playerResponseForPlayback(
        videoId: String,
        playlistId: String? = null,
        audioQuality: StreamingAudioQuality = StreamingAudioQuality.AUTO,
        connectivityManager: ConnectivityManager? = null,
        contentHints: ContentHints = ContentHints(),
        allowBoundedRange: Boolean = true,
    ): Result<PlaybackData> =
        try {
            val hints =
                contentHints.copy(
                    isUploaded =
                        contentHints.isUploaded == true ||
                            playlistId == "MLPT" ||
                            playlistId?.contains("MLPT") == true,
                ).withStreamCapabilities(
                    allowHls = false,
                    allowSabr = false,
                    allowBoundedRange = allowBoundedRange,
                )
            val excludedClients = failedStreamClients(videoId)
            val cm = connectivityManager ?: applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val streamQuality = if (cm != null) audioQuality.toInnerTubeX(cm) else InnerTubeXAudioQuality.AUTO
            var usedCpn = generateClientPlaybackNonce()
            val stream = try {
                requireNotNull(
                    bundle().extractor.extract(
                        videoId = videoId,
                        hints = hints,
                        excludedClients = excludedClients,
                        audioQuality = streamQuality,
                        clientPlaybackNonce = usedCpn,
                    ),
                ) { "InnerTubeX returned no playable stream" }
            } catch (firstError: Exception) {
                if (firstError is CancellationException) throw firstError
                Timber.tag(TAG).w(firstError, "Primary InnerTubeX extraction failed for $videoId; rebuilding extraction bundle & retrying")
                invalidateAndRefreshSession(videoId)
                val retryHints = hints.withStreamCapabilities(
                    allowHls = false,
                    allowSabr = false,
                    allowBoundedRange = false,
                )
                usedCpn = generateClientPlaybackNonce()
                requireNotNull(
                    bundle().extractor.extract(
                        videoId = videoId,
                        hints = retryHints,
                        excludedClients = emptySet(),
                        audioQuality = streamQuality,
                        clientPlaybackNonce = usedCpn,
                    ),
                ) { "InnerTubeX returned no playable stream after bundle refresh" }
            }
            check(stream.sabrBootstrap == null) { "SABR is not supported by this playback engine" }
            Result.success(stream.toPlaybackData(usedCpn))
        } catch (error: CancellationException) {
            throw error
        } catch (error: StreamResolveException) {
            val cause = error.cause
            Result.failure(
                if (error.reason == StreamResolveException.Reason.NETWORK && cause != null) {
                    cause
                } else {
                    error
                },
            )
        } catch (error: Exception) {
            Result.failure(error)
        }

    internal fun markStreamClientFailed(
        videoId: String,
        clientName: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        streamClientFailures.compute(videoId) { _, failures ->
            FailedStreamClients(failures?.clientNames.orEmpty() + clientName, nowMs)
        }
    }

    fun clearStreamClientFailures() {
        streamClientFailures.clear()
    }

    fun onAccountSessionChanged() {
        scopedVisitorData = null
        streamClientFailures.clear()
        lastSessionRefreshElapsedMs.set(0L)
        transportGeneration += 1L
    }

    suspend fun refreshAfterStreamRejection(): Boolean = bundle().cipherService.refreshAfterStreamRejection()

    /**
     * Rebuilds the in-memory InnerTubeExtractor, PlayerClientDirector cooldown state,
     * cipher cache, and PoToken WebView generator when YouTube rejects streams (HTTP 403)
     * or when all clients enter cooldown ("no playable clients").
     */
    suspend fun invalidateAndRefreshSession(videoId: String? = null) {
        if (videoId != null) {
            streamClientFailures.remove(videoId)
        } else {
            streamClientFailures.clear()
        }
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val prevMs = lastSessionRefreshElapsedMs.get()
        if (prevMs != 0L && nowMs - prevMs < SESSION_REFRESH_COOLDOWN_MS) {
            Timber.tag(TAG).d("Skipping duplicate session refresh within cooldown")
            return
        }
        if (!lastSessionRefreshElapsedMs.compareAndSet(prevMs, nowMs)) {
            return
        }
        runCatching { poTokenGenerator.reset() }
        runCatching { currentBundle?.cipherService?.refreshAfterStreamRejection() }
        runCatching {
            val freshVisitor = getFreshVisitorData()
            if (!freshVisitor.isNullOrBlank()) {
                scopedVisitorData = freshVisitor
            }
        }
        YouTube.restoreAccountAuthSnapshotIfNeeded()
        bundleMutex.withLock {
            transportGeneration += 1L
            runCatching { currentBundle?.cipherService?.dispose() }
            currentBundle = null
        }
    }

    internal fun failedStreamClients(
        videoId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Set<String> {
        val failures = streamClientFailures[videoId] ?: return emptySet()
        if ((nowMs - failures.failedAtMs) !in 0 until STREAM_CLIENT_FAILURE_TTL_MS) {
            streamClientFailures.remove(videoId, failures)
            return emptySet()
        }
        return failures.clientNames
    }

    private suspend fun bundle(): ExtractionBundle {
        val currentGen = transportGeneration
        currentBundle?.takeIf { it.transportGeneration == currentGen }?.let { return it }
        return bundleMutex.withLock {
            if (currentBundle != null && currentBundle!!.transportGeneration == transportGeneration) {
                return@withLock currentBundle!!
            }
            try {
                currentBundle?.cipherService?.dispose()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                logger.log(
                    com.metrolist.innertubex.InnerTubeLogEvent(
                        level = InnerTubeLogLevel.WARN,
                        tag = TAG,
                        message = "old cipher disposal failed",
                        details = mapOf("exceptionType" to (error::class.simpleName ?: "unknown")),
                    ),
                )
            }

            // Sync session cookies from immutable account snapshot (with extractor-scoped visitorData)
            val snapshot = YouTube.accountAuthSnapshot
            val cookie = snapshot.cookie ?: YouTube.cookie
            val visitorData = scopedVisitorData ?: snapshot.visitorData ?: YouTube.visitorData
            val dataSyncId = snapshot.dataSyncId ?: YouTube.dataSyncId
            val delegatedSessionId = snapshot.delegatedPageId ?: YouTube.currentPlaybackAuthState().delegatedPageId
            innerTubeX.replaceSession(
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                delegatedSessionId = delegatedSessionId,
                authUser = if (!cookie.isNullOrBlank()) "0" else "",
                useLoginForBrowse = true,
            )

            val remoteStore = RemotePlayerConfigStore(httpClient, configRepository, logger)
            val cipherService = YouTubeCipherService(httpClient, remoteStore, logger)
            val extractor =
                InnerTubeExtractor(
                    configParser =
                        YtConfigParserImpl(
                            httpClient,
                            innerTubeX,
                            remoteStore,
                            logger,
                        ).withEmbeddedConfigFallback(),
                    cipherService = cipherService,
                    innerTube = innerTubeX,
                    tokenProvider = tokenProvider,
                    logger = logger,
                )
            ExtractionBundle(transportGeneration, cipherService, extractor).also { currentBundle = it }
        }
    }

    private val configRepository: PlayerConfigRepository by lazy {
        AndroidPlayerConfigRepository(requireNotNull(applicationContext) { "InnerTubeXPlayer is not initialized" })
    }

    private val poTokenGenerator: PoTokenGenerator by lazy {
        PoTokenGenerator(requireNotNull(applicationContext) { "InnerTubeXPlayer is not initialized" })
    }

    private val tokenProvider =
        object : TokenProvider {
            override val capabilities =
                TokenProviderCapabilities(
                    providers = setOf(PoTokenProviderKind.WEB_BOTGUARD),
                    usesWebView = true,
                )

            override suspend fun getPoToken(
                videoId: String,
                visitorData: String,
                cookie: String?,
            ): InnerTubeXPoTokenResult? {
                val effectiveVisitor = visitorData.takeIf { it.isNotBlank() }
                    ?: scopedVisitorData.takeIf { !it.isNullOrBlank() }
                    ?: YouTube.accountAuthSnapshot.visitorData.takeIf { !it.isNullOrBlank() }
                    ?: YouTube.visitorData.takeIf { !it.isNullOrBlank() }
                    ?: getFreshVisitorData().orEmpty()

                return poTokenGenerator.getWebClientPoToken(videoId, effectiveVisitor)?.let { token ->
                    InnerTubeXPoTokenResult(
                        playerRequestToken = token.playerRequestPoToken,
                        streamingDataToken = token.streamingDataPoToken,
                        visitorData = effectiveVisitor,
                    )
                }
            }

            override suspend fun close() {
                poTokenGenerator.close()
            }
        }

    private val logger =
        InnerTubeLogger { event ->
            val details = event.details.entries.joinToString(prefix = " [", postfix = "]") { "${it.key}=${it.value}" }
            val message = event.message + details.takeUnless { event.details.isEmpty() }.orEmpty()
            when (event.level) {
                InnerTubeLogLevel.DEBUG -> Timber.tag(event.tag).d(message)
                InnerTubeLogLevel.INFO -> Timber.tag(event.tag).i(message)
                InnerTubeLogLevel.WARN -> Timber.tag(event.tag).w(message)
                InnerTubeLogLevel.ERROR -> Timber.tag(event.tag).e(message)
            }
        }

    class PlaybackData(
        val audioConfig: PlayerResponse.PlayerConfig.AudioConfig?,
        val videoDetails: PlayerResponse.VideoDetails?,
        val playbackTracking: PlayerResponse.PlaybackTracking?,
        val format: PlayerResponse.StreamingData.Format,
        val streamUrl: String,
        val streamExpiresInSeconds: Int,
        val streamClient: String,
        val streamHeaders: Map<String, String>,
        val requireBoundedRange: Boolean,
        val rangeChunkSizeBytes: Long,
        val useRangeChunks: Boolean,
        val clientPlaybackNonce: String? = null,
    )

    private data class ExtractionBundle(
        val transportGeneration: Long,
        val cipherService: YouTubeCipherService,
        val extractor: InnerTubeExtractor,
    )

    private data class FailedStreamClients(
        val clientNames: Set<String>,
        val failedAtMs: Long,
    )

    private class AndroidPlayerConfigRepository(context: Context) : PlayerConfigRepository {
        private val preferences = context.getSharedPreferences("innertubex_player_config", Context.MODE_PRIVATE)

        override val enabled: Boolean = true
        override val sourceUrl: String = PLAYER_CONFIG_URL
        override val defaultSourceUrl: String = PLAYER_CONFIG_URL
        override var cachedJson: String
            get() = preferences.getString("json", "").orEmpty()
            set(value) = preferences.edit().putString("json", value).apply()
        override var cachedAtMs: Long
            get() = preferences.getLong("cached_at_ms", 0L)
            set(value) = preferences.edit().putLong("cached_at_ms", value).apply()
        override var cachedSourceUrl: String
            get() = preferences.getString("source_url", "").orEmpty()
            set(value) = preferences.edit().putString("source_url", value).apply()
        override var cachedEtag: String
            get() = preferences.getString("etag", "").orEmpty()
            set(value) = preferences.edit().putString("etag", value).apply()

        private companion object {
            const val PLAYER_CONFIG_URL =
                "https://raw.githubusercontent.com/ZemerTeam/zemer-cipher/master/library/src/main/assets/player_configs.json"
        }
    }

    internal fun YtConfigParser.withEmbeddedConfigFallback(): YtConfigParser =
        object : YtConfigParser by this {
            override suspend fun fetchConfig(
                videoId: String,
                useLoginCookies: Boolean,
            ) =
                try {
                    this@withEmbeddedConfigFallback.fetchConfig(videoId, useLoginCookies)
                } catch (_: IllegalStateException) {
                    this@withEmbeddedConfigFallback.fetchEmbeddedConfig(videoId, useLoginCookies = false)
                }
        }

    private fun StreamingAudioQuality.toInnerTubeX(connectivityManager: ConnectivityManager): InnerTubeXAudioQuality =
        when (this) {
            StreamingAudioQuality.HIGH -> InnerTubeXAudioQuality.HIGH
            StreamingAudioQuality.LOW -> InnerTubeXAudioQuality.LOW
            StreamingAudioQuality.MEDIUM -> InnerTubeXAudioQuality.AUTO
            StreamingAudioQuality.AUTO ->
                if (connectivityManager.isActiveNetworkMetered) {
                    InnerTubeXAudioQuality.LOW
                } else {
                    InnerTubeXAudioQuality.AUTO
                }
        }

    private fun ExtractedStream.toPlaybackData(cpn: String? = null): PlaybackData {
        val metadata = mediaMetadata
        val tracking = playbackTracking
        val fullMimeType =
            if (codecs.isNullOrBlank()) {
                mimeType.orEmpty()
            } else {
                "${mimeType.orEmpty()}; codecs=\"$codecs\""
            }
        return PlaybackData(
            audioConfig =
                if (loudnessDb != null || perceptualLoudnessDb != null) {
                    PlayerResponse.PlayerConfig.AudioConfig(loudnessDb, perceptualLoudnessDb)
                } else {
                    null
                },
            videoDetails =
                metadata?.let {
                    PlayerResponse.VideoDetails(
                        videoId = videoId,
                        title = it.title.orEmpty(),
                        author = it.author.orEmpty(),
                        channelId = it.channelId.orEmpty(),
                        lengthSeconds = it.durationSeconds?.toString().orEmpty(),
                        musicVideoType = it.musicVideoType,
                        viewCount = it.viewCount.orEmpty(),
                        thumbnail =
                            Thumbnails(
                                it.thumbnails.map { thumbnail ->
                                    Thumbnail(thumbnail.url, thumbnail.width, thumbnail.height)
                                },
                            ),
                    )
                },
            playbackTracking =
                tracking?.let {
                    PlayerResponse.PlaybackTracking(
                        videostatsPlaybackUrl =
                            it.playbackUrl?.let(PlayerResponse.PlaybackTracking::VideostatsPlaybackUrl),
                        videostatsWatchtimeUrl =
                            it.watchtimeUrl?.let(PlayerResponse.PlaybackTracking::VideostatsWatchtimeUrl),
                        atrUrl = null,
                    )
                },
            format =
                PlayerResponse.StreamingData.Format(
                    itag = itag,
                    url = audioUrl,
                    mimeType = fullMimeType,
                    bitrate = bitrate ?: 0,
                    width = null,
                    height = null,
                    contentLength = contentLengthBytes,
                    quality = "",
                    fps = null,
                    qualityLabel = null,
                    averageBitrate = bitrate,
                    audioQuality = null,
                    approxDurationMs = metadata?.durationSeconds?.times(1000)?.toString(),
                    audioSampleRate = sampleRate,
                    audioChannels = null,
                    loudnessDb = loudnessDb,
                    lastModified = null,
                    signatureCipher = null,
                    cipher = null,
                ),
            streamUrl = audioUrl,
            streamExpiresInSeconds =
                expiresAt
                    ?.let { ((it.toEpochMilliseconds() - Clock.System.now().toEpochMilliseconds()) / 1000L).toInt() }
                    ?.coerceAtLeast(1)
                    ?: DEFAULT_STREAM_TTL_SECONDS,
            streamClient = clientName,
            streamHeaders = headers,
            requireBoundedRange = this.requireBoundedRange,
            rangeChunkSizeBytes = this.rangeChunkSizeBytes,
            useRangeChunks = this.useRangeChunks,
            clientPlaybackNonce = cpn,
        )
    }
}

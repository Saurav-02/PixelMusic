package com.saurav.pixelmusic.edition

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import com.saurav.pixelmusic.data.database.EngagementDao
import com.saurav.pixelmusic.data.database.FavoritesDao
import com.saurav.pixelmusic.data.database.MusicDao
import com.saurav.pixelmusic.data.database.youtube.AppDatabase
import com.saurav.pixelmusic.BuildConfig
import com.saurav.pixelmusic.data.lastfm.LastFM
import com.saurav.pixelmusic.data.lastfm.LastFmWebClient
import com.saurav.pixelmusic.data.lastfm.LastFmWebSessionStore
import com.saurav.pixelmusic.data.model.Album
import com.saurav.pixelmusic.data.model.Artist
import com.saurav.pixelmusic.data.model.ArtistRef
import com.saurav.pixelmusic.data.model.JamHistoryEntry
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.SearchFilterType
import com.saurav.pixelmusic.data.model.SearchResultItem
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.presentation.components.SourceSyncBeacon
import com.saurav.pixelmusic.presentation.components.SyncSourceType
import com.saurav.pixelmusic.data.model.youtube.Cookies
import com.saurav.pixelmusic.data.model.youtube.UmihiSettings
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.remote.jiosaavn.JioSaavnHelper
import com.saurav.pixelmusic.data.remote.spotify.SpotifyPlaylistClient
import com.saurav.pixelmusic.data.remote.youtube.AutoQueueManager
import com.saurav.pixelmusic.data.remote.youtube.DatastoreRepository
import com.saurav.pixelmusic.data.remote.youtube.ExoCache
import com.saurav.pixelmusic.data.remote.youtube.QueuePreloadManager
import com.saurav.pixelmusic.data.remote.youtube.UmihiHelper
import com.saurav.pixelmusic.data.remote.youtube.YoutubeHelper
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.data.remote.youtube.upgradeThumbnailUrlToHighQuality
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.data.session.JamHistoryRepository
import com.saurav.pixelmusic.data.session.PixelJamConnectionState
import com.saurav.pixelmusic.data.session.PixelJamManager
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.session.PixelJamPlaybackState
import com.saurav.pixelmusic.data.session.PixelJamPublicRoom
import com.saurav.pixelmusic.data.session.PixelJamRoomMode
import com.saurav.pixelmusic.data.session.PixelJamServerRestartEvent
import com.saurav.pixelmusic.data.session.PixelJamSuggestion
import com.saurav.pixelmusic.data.session.PixelJamTrack
import com.saurav.pixelmusic.data.session.PixelJamUiState
import com.saurav.pixelmusic.data.session.PixelJamChatMessage
import com.saurav.pixelmusic.data.worker.YouTubeLibrarySyncManager
import com.saurav.pixelmusic.utils.InnerTubeXPlayer
import com.saurav.pixelmusic.utils.SongDownloader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import saurav.shru.pixelmusic.innertube.PlaybackAuthState
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.YouTubeClient
import saurav.shru.pixelmusic.innertube.models.AlbumItem
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.BrowseEndpoint
import saurav.shru.pixelmusic.innertube.models.PlaylistItem
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.WatchEndpoint
import saurav.shru.pixelmusic.innertube.models.filterExplicit
import saurav.shru.pixelmusic.innertube.models.filterVideo
import saurav.shru.pixelmusic.innertube.models.isLikelyPodcast
import timber.log.Timber
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
@UnstableApi
class YtmEditionHooks @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val exoCache: ExoCache,
    private val datastoreRepository: DatastoreRepository,
    private val pixelJamManager: PixelJamManager,
    private val jamHistoryRepository: JamHistoryRepository,
    private val youtubeLibrarySyncManager: dagger.Lazy<YouTubeLibrarySyncManager>,
    private val musicDao: MusicDao,
    private val favoritesDao: FavoritesDao,
    private val engagementDao: EngagementDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val lastFmWebClient: LastFmWebClient,
    private val lastFmWebSessionStore: LastFmWebSessionStore
) : EditionHooks {

    companion object {
        private const val PIXELJAM_DRIFT_THRESHOLD_MS = 2_500L
        private const val PIXELJAM_SEEK_COOLDOWN_MS = 6_000L
        private const val PIXELJAM_START_GRACE_MS = 3_000L
        private const val PIXELJAM_OUTRO_GUARD_MS = 4_000L
    }

    private val hooksScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var scrobbleManager: com.saurav.pixelmusic.data.lastfm.ScrobbleManager? = null
    private var lastfmPrefsJob: Job? = null
    private var youtubeAuthObserverJob: Job? = null
    private var negativeIdLookupJob: Job? = null
    private var servicePlayer: Player? = null
    private var serviceCoroutineScope: CoroutineScope = hooksScope
    private var playReporterListener: Player.Listener? = null
    @Volatile
    private var lastTrackedMediaId: String? = null
    @Volatile
    private var lastTrackedPositionMs: Long = 0L
    private val playReporter: YouTubePlayReporter by lazy {
        YouTubePlayReporter(
            scope = { serviceCoroutineScope },
            positionMs = { servicePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L },
            authStateProvider = { resolveAccountHistoryAuthState() },
            onReportStatus = { step, outcome, videoId, heardMs, usedAuthState ->
                recordHistoryStatus(step, "webremix", videoId, outcome, heardMs, usedAuthState)
            }
        )
    }
    private var playerBridge: PlayerPixelJamBridge? = null
    private var pixelJamSyncJob: Job? = null
    private var pixelJamRestartJob: Job? = null
    private var searchContinuation: String? = null

    @Volatile
    private var sessionSyncBypass = false
    private var lastSyncedRemoteVideoId: String? = null
    private var lastPublishedVideoId: String? = null
    private var lastPublishedIsPlaying: Boolean? = null
    private var lastPublishedQueueIds: List<String> = emptyList()
    private var lastPixelJamSeekAtMs: Long = 0L
    private var lastPixelJamTrackStartAtMs: Long = 0L

    private val _quickPicksRefreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val quickPicksRefreshRequests = _quickPicksRefreshRequests.asSharedFlow()

    private val _showPixelJamSheet = MutableStateFlow(false)
    override val showPixelJamSheet: StateFlow<Boolean> = _showPixelJamSheet.asStateFlow()

    private val _pendingPixelJamCode = MutableStateFlow<String?>(null)
    val pendingPixelJamCode: StateFlow<String?> = _pendingPixelJamCode.asStateFlow()

    val pixelJamUiState: StateFlow<PixelJamUiState> = pixelJamManager.uiState
    val pixelJamConnectionState: StateFlow<PixelJamConnectionState> = pixelJamManager.connectionState
    val pixelJamPlaybackState: StateFlow<PixelJamPlaybackState?> = pixelJamManager.playbackState
    val pixelJamSharedQueue: StateFlow<List<PixelJamTrack>> = pixelJamManager.sharedQueue
    val pixelJamChatMessages: StateFlow<List<PixelJamChatMessage>> = pixelJamManager.chatMessages
    val pixelJamSuggestions: StateFlow<List<PixelJamSuggestion>> = pixelJamManager.suggestions
    val pixelJamPublicRooms: StateFlow<List<PixelJamPublicRoom>> = pixelJamManager.publicRooms
    val pixelJamCooldownUntilMs: StateFlow<Long> = pixelJamManager.cooldownUntilMs
    val pixelJamRttMs: StateFlow<Long> = pixelJamManager.rttMs
    private val _pixelJamSyncDriftMs = MutableStateFlow(0L)
    val pixelJamSyncDriftMs: StateFlow<Long> = _pixelJamSyncDriftMs.asStateFlow()
    val pixelJamSavedDisplayName: StateFlow<String> = pixelJamManager.savedDisplayName

    override val isPixelJamInRoom: StateFlow<Boolean> = pixelJamManager.uiState
        .map { it is PixelJamUiState.InRoom }
        .stateIn(hooksScope, SharingStarted.Eagerly, pixelJamManager.uiState.value is PixelJamUiState.InRoom)

    override val isPixelJamPlaybackLocked: StateFlow<Boolean> = pixelJamManager.uiState
        .map { it is PixelJamUiState.InRoom && !it.isHost && it.roomMode != PixelJamRoomMode.COLLABORATIVE }
        .stateIn(
            hooksScope,
            SharingStarted.Eagerly,
            pixelJamManager.uiState.value.let {
                it is PixelJamUiState.InRoom && !it.isHost && it.roomMode != PixelJamRoomMode.COLLABORATIVE
            }
        )

    override fun onAppCreate(
        app: Application,
        startupScope: CoroutineScope,
        userPreferencesRepository: UserPreferencesRepository
    ) {
        InnerTubeXPlayer.initialize(app)
        startupScope.launch(Dispatchers.IO) {
            userPreferencesRepository.explicitContentCountryFlow.collect { explicitCountry ->
                val resolvedGl = explicitCountry?.uppercase()?.takeIf { it.isNotBlank() && it != "AUTO" }
                    ?: com.saurav.pixelmusic.data.remote.youtube.ContentCountryDetector.detectDeviceCountryCode(app)
                YouTube.locale = YouTube.locale.copy(gl = resolvedGl)
            }
        }
        startupScope.launch(Dispatchers.IO) {
            runCatching {
                val explicit = userPreferencesRepository.explicitContentCountryFlow.first()
                if (explicit.isNullOrBlank()) {
                    val rawCookie = runCatching { datastoreRepository.settings.first().cookies.toRawCookie() }.getOrNull()
                    val detected = com.saurav.pixelmusic.data.remote.youtube.ContentCountryDetector.detectCountryCode(app, rawCookie)
                    if (!detected.isNullOrBlank()) {
                        userPreferencesRepository.setContentCountryIfUnset(detected)
                        YouTube.locale = YouTube.locale.copy(gl = detected)
                    }
                }
            }
        }
        startupScope.launch(Dispatchers.IO) {
            runCatching {
                val settings = datastoreRepository.settings.first()
                val rawCookie = settings.cookies.toRawCookie()
                if (rawCookie.isNotBlank()) {
                    YouTube.cookie = rawCookie
                    YouTube.useLoginForBrowse = true
                } else {
                    YouTube.useLoginForBrowse = false
                }
                if (settings.dataSyncId.isNotBlank()) {
                    YouTube.dataSyncId = settings.dataSyncId
                }
                // Backfill blank profile on existing installs without requiring re-login
                if (rawCookie.isNotBlank() && datastoreRepository.ytUsername.first().isBlank()) {
                    runCatching {
                        val info = YouTube.accountInfo().getOrNull()
                        if (info != null && info.name.isNotBlank()) {
                            datastoreRepository.updateYtAccountProfile(
                                name = info.name,
                                handle = info.channelHandle.orEmpty(),
                                avatarUrl = info.thumbnailUrl.orEmpty()
                            )
                        }
                    }
                }
                val savedVisitor = datastoreRepository.visitorDataFlow.first()
                if (savedVisitor.isNotBlank()) {
                    YouTube.visitorData = savedVisitor
                }
                if (rawCookie.isNotBlank()) {
                    // Recover authenticated visitorData / datasyncId from account_menu on existing installs
                    // instead of poisoning the logged-in session with an anonymous sw.js_data visitor token.
                    if (YouTube.visitorData.isNullOrBlank() || settings.dataSyncId.isBlank()) {
                        val (authVisitor, authDatasync) = YouTube.fetchAuthenticatedSessionMetadata()
                        if (!authDatasync.isNullOrBlank() && settings.dataSyncId.isBlank()) {
                            YouTube.dataSyncId = authDatasync
                            datastoreRepository.saveDataSyncId(authDatasync)
                        }
                        if (!authVisitor.isNullOrBlank() && YouTube.visitorData.isNullOrBlank()) {
                            YouTube.visitorData = authVisitor
                            datastoreRepository.saveVisitorData(authVisitor)
                        }
                    }
                    YouTube.snapshotAccountAuth(
                        cookie = rawCookie,
                        visitorData = YouTube.visitorData,
                        dataSyncId = YouTube.dataSyncId
                    )
                } else {
                    if (YouTube.visitorData.isNullOrBlank()) {
                        YouTube.visitorData().getOrNull()?.let { fresh ->
                            if (fresh.isNotBlank()) {
                                YouTube.visitorData = fresh
                                datastoreRepository.saveVisitorData(fresh)
                            }
                        }
                    }
                    YouTube.clearAccountAuthSnapshot()
                }
            }
            runCatching {
                LastFM.initialize(BuildConfig.LASTFM_API_KEY, BuildConfig.LASTFM_SECRET)
                val sk = userPreferencesRepository.lastfmSessionFlow.first()
                if (sk.isNotBlank()) LastFM.sessionKey = sk
            }
        }
        // Defer WebView/BotGuard prewarming past initial cold-start rendering so libwebviewchromium
        // does not contend with first-frame composition.
        startupScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(3_500L)
            runCatching { InnerTubeXPlayer.prewarm() }
        }
    }

    private fun buildPlayReporterListener(): Player.Listener = object : Player.Listener {
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            val fromMs = oldPosition.positionMs.coerceAtLeast(0L)
            val toMs = newPosition.positionMs.coerceAtLeast(0L)
            when (reason) {
                Player.DISCONTINUITY_REASON_SEEK,
                Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> {
                    lastTrackedPositionMs = toMs
                    playReporter.onJump(
                        fromMs = fromMs,
                        toMs = toMs,
                        sameSong = oldPosition.mediaItemIndex == newPosition.mediaItemIndex
                    )
                }
                Player.DISCONTINUITY_REASON_AUTO_TRANSITION,
                Player.DISCONTINUITY_REASON_REMOVE,
                Player.DISCONTINUITY_REASON_SKIP -> {
                    if (fromMs > 0L) {
                        lastTrackedPositionMs = fromMs
                    }
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                val endPos = servicePlayer?.currentPosition?.takeIf { it > 0L } ?: lastTrackedPositionMs
                playReporter.onSongStop(endPos)
                lastTrackedMediaId = null
                lastTrackedPositionMs = 0L
            }
        }
    }

    override fun onServiceCreate(
        player: Player,
        context: Context,
        serviceScope: CoroutineScope
    ) {
        playReporterListener?.let { servicePlayer?.removeListener(it) }
        servicePlayer = player
        serviceCoroutineScope = serviceScope
        val listener = buildPlayReporterListener()
        playReporterListener = listener
        player.addListener(listener)
        youtubeAuthObserverJob?.cancel()
        youtubeAuthObserverJob = serviceScope.launch(Dispatchers.Main) {
            YouTube.authStateFlow.collect { state ->
                val loggedIn = !state.cookie.isNullOrBlank()
                playReporter.isEnabled = loggedIn
                val activePlayer = servicePlayer ?: return@collect
                if (loggedIn && activePlayer.isPlaying) {
                    val item = activePlayer.currentMediaItem
                    val durationMs = activePlayer.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0L }
                        ?: item?.mediaMetadata?.extras?.getLong(com.saurav.pixelmusic.utils.MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
                        ?: 0L
                    handleYoutubeWatchtimeStateChange(true, item, durationMs)
                }
            }
        }
        AutoQueueManager.attach(
            player = player,
            context = context,
            datastoreRepo = datastoreRepository,
            coroutineScope = serviceScope,
            musicDao = musicDao,
            engagementDao = engagementDao,
            userPreferencesRepository = userPreferencesRepository
        )
        QueuePreloadManager.attach(
            player = player,
            context = context,
            datastoreRepo = datastoreRepository,
            coroutineScope = serviceScope,
            exoCacheInstance = exoCache
        )
        scrobbleManager?.destroy()
        val manager = com.saurav.pixelmusic.data.lastfm.ScrobbleManager(scope = serviceScope)
        scrobbleManager = manager
        lastfmPrefsJob?.cancel()
        lastfmPrefsJob = serviceScope.launch(Dispatchers.IO) {
            launch {
                userPreferencesRepository.lastfmSessionFlow.collect { sk ->
                    LastFM.sessionKey = sk.takeIf { it.isNotBlank() }
                }
            }
            LastFM.initialize(BuildConfig.LASTFM_API_KEY, BuildConfig.LASTFM_SECRET)
            launch {
                userPreferencesRepository.lastfmScrobblingEnabledFlow.collect { enabled ->
                    manager.scrobblingEnabled = enabled
                }
            }
            launch {
                userPreferencesRepository.lastfmUseNowPlayingFlow.collect { enabled ->
                    manager.useNowPlaying = enabled
                }
            }
            launch {
                userPreferencesRepository.scrobbleDelayPercentFlow.collect { pct ->
                    manager.scrobbleDelayPercent = pct
                }
            }
            launch {
                userPreferencesRepository.scrobbleMinSongDurationFlow.collect { minSec ->
                    manager.minSongDuration = minSec
                }
            }
            launch {
                userPreferencesRepository.scrobbleDelaySecondsFlow.collect { delaySec ->
                    manager.scrobbleDelaySeconds = delaySec
                }
            }
        }
    }

    override fun onServicePlayerStateChanged(
        isPlaying: Boolean,
        mediaItem: MediaItem?,
        durationMs: Long
    ) {
        if (!pixelJamManager.isActive()) {
            scrobbleManager?.onPlayerStateChanged(isPlaying, mediaItem, durationMs)
            handleYoutubeWatchtimeStateChange(isPlaying, mediaItem, durationMs)
        }
    }

    private suspend fun resolveYoutubeVideoId(mediaItem: MediaItem?): String? {
        if (mediaItem == null) return null
        val extraYtId = mediaItem.mediaMetadata.extras
            ?.getString(com.saurav.pixelmusic.utils.MediaItemBuilder.EXTERNAL_EXTRA_YOUTUBE_ID)
            ?.takeIf { it.isNotBlank() }
        if (extraYtId != null) return extraYtId

        val mediaId = mediaItem.mediaId
        if (mediaId.startsWith("youtube_")) {
            return mediaId.removePrefix("youtube_")
        }
        val uri = mediaItem.localConfiguration?.uri
        if (uri?.scheme == "youtube") {
            return (uri.host ?: uri.toString().removePrefix("youtube://")).takeIf { it.isNotBlank() }
        }
        val cacheKey = mediaItem.localConfiguration?.customCacheKey
        if (!cacheKey.isNullOrBlank() && cacheKey.toLongOrNull() == null && !cacheKey.startsWith("youtube_")) {
            return cacheKey
        }
        val numericId = mediaId.toLongOrNull()
        if (numericId != null && numericId < 0L) {
            val contentUri = runCatching {
                musicDao.getSongsByIdsListSimple(listOf(numericId)).firstOrNull()?.contentUriString
            }.getOrNull()
            if (contentUri != null && contentUri.startsWith("youtube://")) {
                return contentUri.removePrefix("youtube://").takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun resolveYoutubeVideoIdFast(mediaItem: MediaItem?): String? {
        if (mediaItem == null) return null
        val extraYtId = mediaItem.mediaMetadata.extras
            ?.getString(com.saurav.pixelmusic.utils.MediaItemBuilder.EXTERNAL_EXTRA_YOUTUBE_ID)
            ?.takeIf { it.isNotBlank() }
        if (extraYtId != null) return extraYtId

        val mediaId = mediaItem.mediaId
        if (mediaId.startsWith("youtube_")) {
            return mediaId.removePrefix("youtube_")
        }
        val uri = mediaItem.localConfiguration?.uri
        if (uri?.scheme == "youtube") {
            return (uri.host ?: uri.toString().removePrefix("youtube://")).takeIf { it.isNotBlank() }
        }
        val cacheKey = mediaItem.localConfiguration?.customCacheKey
        if (!cacheKey.isNullOrBlank() && cacheKey.toLongOrNull() == null && !cacheKey.startsWith("youtube_")) {
            return cacheKey
        }
        return null
    }

    private fun handleYoutubeWatchtimeStateChange(
        isPlaying: Boolean,
        mediaItem: MediaItem?,
        durationMs: Long
    ) {
        val currentMediaId = mediaItem?.mediaId
        val playerPos = servicePlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val outgoingPos = if (lastTrackedMediaId != null && lastTrackedMediaId != currentMediaId) {
            lastTrackedPositionMs.takeIf { it > 0L }
        } else {
            null
        }
        if (currentMediaId != null) {
            lastTrackedMediaId = currentMediaId
            if (playerPos > 0L) {
                lastTrackedPositionMs = playerPos
            }
        }

        val loggedIn = !YouTube.cookie.isNullOrBlank()
        playReporter.isEnabled = loggedIn
        if (!loggedIn) return
        val fastId = resolveYoutubeVideoIdFast(mediaItem)
        if (fastId != null || mediaItem == null) {
            negativeIdLookupJob?.cancel()
            playReporter.onPlayingChanged(
                isPlaying = isPlaying,
                videoId = fastId,
                durationMs = durationMs,
                isLocal = mediaItem == null,
                outgoingPositionMs = outgoingPos,
            )
            return
        }
        val numericId = mediaItem.mediaId.toLongOrNull()
        if (numericId != null && numericId < 0L) {
            negativeIdLookupJob?.cancel()
            negativeIdLookupJob = hooksScope.launch(Dispatchers.IO) {
                val resolvedId = resolveYoutubeVideoId(mediaItem)
                withContext(Dispatchers.Main) {
                    if (servicePlayer?.currentMediaItem?.mediaId != currentMediaId) return@withContext
                    playReporter.onPlayingChanged(
                        isPlaying = isPlaying,
                        videoId = resolvedId,
                        durationMs = durationMs,
                        isLocal = resolvedId == null,
                        outgoingPositionMs = outgoingPos,
                    )
                }
            }
        } else {
            negativeIdLookupJob?.cancel()
            playReporter.onPlayingChanged(
                isPlaying = isPlaying,
                videoId = null,
                durationMs = durationMs,
                isLocal = true,
                outgoingPositionMs = outgoingPos,
            )
        }
    }

    private fun resolveAccountHistoryAuthState(): PlaybackAuthState {
        val snapshot = YouTube.accountAuthSnapshot
        return if (!snapshot.cookie.isNullOrBlank()) {
            snapshot
        } else {
            YouTube.currentPlaybackAuthState()
        }
    }

    private fun recordHistoryStatus(
        step: String,
        source: String,
        videoId: String,
        outcome: String,
        heardMs: Long,
        usedAuthState: PlaybackAuthState
    ) {
        val snapshotVisitor = YouTube.accountAuthSnapshot.visitorData
        val globalVisitor = YouTube.visitorData
        val visitorStatus = when {
            snapshotVisitor.isNullOrBlank() && globalVisitor.isNullOrBlank() -> "visitor empty"
            usedAuthState.visitorData == snapshotVisitor && globalVisitor == snapshotVisitor -> "visitor match"
            else -> "visitor mismatch"
        }
        val heardSec = String.format(java.util.Locale.US, "%.1fs", heardMs / 1000.0)
        val timeStr = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        YoutubeHelper.lastHistoryReportStatus.value = "$step $outcome ($source • heard $heardSec • $visitorStatus • $videoId @ $timeStr)"
        if (outcome.startsWith("HTTP 2") && (step == "playback" || step.startsWith("watchtime"))) {
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Playback History Synced",
                subtitle = "$heardSec · $videoId",
                isUpload = true
            )
        }
    }

    override fun onServiceDestroy(player: Player) {
        playReporter.onSongStop()
        youtubeAuthObserverJob?.cancel()
        youtubeAuthObserverJob = null
        negativeIdLookupJob?.cancel()
        negativeIdLookupJob = null
        playReporterListener?.let { servicePlayer?.removeListener(it) }
        playReporterListener = null
        servicePlayer = null
        lastTrackedMediaId = null
        lastTrackedPositionMs = 0L
        lastfmPrefsJob?.cancel()
        lastfmPrefsJob = null
        scrobbleManager?.destroy()
        scrobbleManager = null
        AutoQueueManager.detach(player)
        QueuePreloadManager.detach(player)
    }

    override fun leavePixelJamIfActive() {
        PixelJamManager.leaveIfActive()
    }

    override fun getExoCacheOrNull(): Cache = exoCache.cache

    override fun getYoutubeStreamHeaders(url: String): Map<String, String> = emptyMap()

    override fun getStreamCacheKeySuffix(url: String): String =
        if (url.contains("saavncdn.com", ignoreCase = true) || url.contains("jiosaavn.com", ignoreCase = true)) {
            "_saavn"
        } else {
            ""
        }

    override fun evictExoCacheSpans(cleanYtId: String) {
        hooksScope.launch(Dispatchers.IO) {
            runCatching {
                exoCache.cache.getCachedSpans(cleanYtId).forEach { span ->
                    exoCache.cache.removeSpan(span)
                }
            }
        }
    }

    override fun clearAllYoutubeStreamCaches() {
        YoutubeHelper.clearAllStreamCaches()
        exoCache.clearAllCache()
    }

    override fun invalidateYoutubeStreamCache(ytId: String) {
        YoutubeHelper.invalidateStreamCache(ytId)
    }

    override fun invalidateAndRefreshYoutubeSession(ytId: String) {
        hooksScope.launch(Dispatchers.IO) {
            runCatching { InnerTubeXPlayer.invalidateAndRefreshSession(ytId) }
        }
    }

    override suspend fun resolveYoutubePlayerUrl(
        context: Context,
        youtubeId: String,
        title: String,
        artist: String,
        allowLocal: Boolean
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val ytSong = com.saurav.pixelmusic.data.model.youtube.Song(
                youtubeId = youtubeId,
                title = title,
                artist = artist
            )
            YoutubeHelper.getSongPlayerUrl(context, ytSong, allowLocal = allowLocal)
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    override suspend fun resolveJioSaavnFallbackUrl(
        youtubeId: String,
        title: String,
        artist: String,
        durationMs: Long,
        preferKbps: Int
    ): String? = JioSaavnHelper.getFallbackStreamUrl(
        youtubeId = youtubeId,
        title = title,
        artist = artist,
        durationMs = durationMs,
        preferKbps = preferKbps
    )

    override suspend fun resolveShareStreamCandidates(
        context: Context,
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        tryCandidate: suspend (label: String, url: String, headers: Map<String, String>) -> File?
    ): File? {
        val ytUrl = resolveYoutubePlayerUrl(context, videoId, title, artist, allowLocal = false)
        if (!ytUrl.isNullOrBlank()) {
            val file = tryCandidate("YouTube", ytUrl, getYoutubeStreamHeaders(ytUrl))
            if (file != null) return file
        }
        val saavnUrl = resolveJioSaavnFallbackUrl(videoId, title, artist, durationMs)
        if (!saavnUrl.isNullOrBlank()) {
            val file = tryCandidate("JioSaavn", saavnUrl, emptyMap())
            if (file != null) return file
        }
        return null
    }

    override fun registerLocalFilePath(youtubeId: String, path: String) {
        YoutubeHelper.registerLocalFilePath(youtubeId, path)
    }

    override fun getCachedStreamMimeType(videoId: String): String? =
        YoutubeHelper.getMimeTypeForCachedUrl(videoId)

    override fun getHighResThumbnailUrl(url: String?): String? =
        YoutubeHelper.getHighResThumbnailUrl(url)

    override suspend fun fetchYoutubeSongs(context: Context): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            AppDatabase.getInstance(context).songRepository().getDownloadedSongs().map { it.toNativeSong() }
        }.getOrDefault(emptyList())
    }

    override suspend fun getSongByYoutubeId(context: Context, youtubeId: String): Song? = withContext(Dispatchers.IO) {
        runCatching {
            AppDatabase.getInstance(context).songRepository().getSong(youtubeId)?.toNativeSong()
        }.getOrNull()
    }

    override suspend fun likeYoutubeVideo(youtubeId: String, isFavorite: Boolean) {
        withContext(Dispatchers.IO) {
            val result = runCatching { YouTube.likeVideo(youtubeId, isFavorite) }.getOrNull()
            if (result?.isSuccess == true) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = if (isFavorite) "Liked on YouTube" else "Unliked on YouTube",
                    isUpload = true
                )
            }
        }
    }

    override suspend fun updateYoutubePlaylist(
        context: Context,
        playlistId: String,
        name: String,
        songIds: List<String>,
        coverImageUri: String?,
        coverColorArgb: Int?,
        coverIconName: String?,
        coverShapeType: String?,
        coverShapeDetail1: Float?,
        coverShapeDetail2: Float?,
        coverShapeDetail3: Float?,
        coverShapeDetail4: Float?
    ) {
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanPlId = playlistId.removePrefix("yt_").removePrefix("youtube_")
                val repo = AppDatabase.getInstance(context).playlistRepository()
                val existing = repo.getPlaylistById(cleanPlId) ?: repo.getPlaylistById(playlistId)
                if (existing != null && existing.info.title != name && name.isNotBlank()) {
                    val renamed = runCatching { YouTube.renamePlaylist(cleanPlId, name) }.getOrNull()
                    if (renamed?.isSuccess == true) {
                        SourceSyncBeacon.emit(
                            source = SyncSourceType.YOUTUBE,
                            title = "Renamed YouTube Playlist",
                            subtitle = name,
                            isUpload = true
                        )
                    }
                }
                if (existing != null) {
                    repo.insertPlaylist(
                        existing.info.copy(
                            title = name,
                            coverHref = coverImageUri ?: existing.info.coverHref
                        )
                    )
                }
            }
        }
    }

    override suspend fun addSongsToYoutubePlaylist(
        context: Context,
        playlistId: String,
        songIdsToAdd: List<String>,
        musicDao: MusicDao
    ): Boolean = withContext(Dispatchers.IO) {
        val isYt = playlistId.startsWith("yt_") || playlistId.startsWith("youtube_") ||
            playlistId.startsWith("PL") || playlistId.startsWith("VL")
        if (!isYt) return@withContext false
        runCatching {
            val cleanPlId = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val repo = AppDatabase.getInstance(context).playlistRepository()
            var addedCount = 0
            songIdsToAdd.forEach { rawId ->
                val cleanVid = rawId.removePrefix("youtube_")
                if (cleanVid.isNotBlank()) {
                    YouTube.addToPlaylist(cleanPlId, cleanVid)
                    repo.insertCrossRef(
                        com.saurav.pixelmusic.data.model.youtube.PlaylistSongCrossRef(
                            playlistId = cleanPlId,
                            songId = cleanVid,
                            position = Int.MAX_VALUE
                        )
                    )
                    addedCount++
                }
            }
            if (addedCount > 0) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Added to YouTube Playlist",
                    subtitle = "$addedCount track${if (addedCount == 1) "" else "s"}",
                    isUpload = true
                )
            }
            true
        }.getOrDefault(false)
    }

    override suspend fun syncYoutubeLibrary(force: Boolean) {
        youtubeLibrarySyncManager.get().syncNow(force = force)
    }

    override suspend fun syncYoutubeLikedSongs() {
        youtubeLibrarySyncManager.get().syncSongsAndLikes()
    }

    override suspend fun syncYoutubeSavedAlbums() {
        youtubeLibrarySyncManager.get().syncSavedAlbums()
    }

    override suspend fun syncYoutubePlaylists() {
        youtubeLibrarySyncManager.get().syncPlaylistsAndPodcasts()
    }

    override suspend fun syncYoutubeSubscribedArtists() {
        youtubeLibrarySyncManager.get().syncSubscribedArtists()
    }

    override suspend fun syncYoutubeFullWorker(
        context: Context,
        musicDao: MusicDao,
        favoritesDao: FavoritesDao,
        playlistPreferencesRepository: PlaylistPreferencesRepository,
        userPreferencesRepository: UserPreferencesRepository
    ) {
        youtubeLibrarySyncManager.get().syncNow()
    }

    override suspend fun resolveOnlineTrackForAi(query: String): Song? = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                ?.items?.filterIsInstance<SongItem>()?.firstOrNull()?.toNativeSong()
        }.getOrNull()
    }

    override suspend fun fetchRemotePlaylist(
        url: String,
        onProgress: (Int, Int) -> Unit
    ): Pair<String, List<Song>>? = withContext(Dispatchers.IO) {
        runCatching {
            val listId = url.substringAfter("list=").substringBefore("&").trim()
            if (listId.isBlank()) return@withContext null
            val page = YouTube.playlist(listId).getOrNull() ?: return@withContext null
            val songs = page.songs.map { it.toNativeSong() }
            onProgress(songs.size, songs.size)
            page.playlist.title.ifBlank { "Imported Playlist" } to songs
        }.getOrNull()
    }

    override suspend fun saveInnerTubeTokens(cookieString: String, dataSyncId: String) {
        val parsed = com.saurav.pixelmusic.presentation.screens.youtube.InnerTubeTokenParser.parse(cookieString)
        val cleanCookie = parsed.cookie
        val cleanDataSync = parsed.dataSyncId.ifBlank { dataSyncId.trim() }.ifBlank { null }
        val cleanVisitorData = parsed.visitorData.ifBlank { null }

        if (cleanCookie.isNotBlank() && !com.saurav.pixelmusic.presentation.screens.youtube.InnerTubeTokenParser.isLikelyValidCookie(cleanCookie)) {
            return
        }

        YouTube.cookie = cleanCookie.ifBlank { null }
        YouTube.useLoginForBrowse = cleanCookie.isNotBlank()
        YouTube.dataSyncId = cleanDataSync
        YouTube.visitorData = cleanVisitorData

        val activeSlot = datastoreRepository.activeYtAccount.first()
        val targetSlot = if (activeSlot in 1..com.saurav.pixelmusic.data.remote.youtube.MAX_YT_ACCOUNTS) activeSlot else 1

        if (cleanCookie.isNotBlank()) {
            datastoreRepository.saveYtAccountSession(
                slot = targetSlot,
                cookies = Cookies(cleanCookie),
                dataSyncId = cleanDataSync,
                name = parsed.accountName,
                handle = parsed.accountHandle,
                avatarUrl = ""
            )
            if (cleanVisitorData != null) {
                datastoreRepository.saveVisitorData(cleanVisitorData, slot = targetSlot)
            } else {
                datastoreRepository.clearVisitorData(slot = targetSlot)
            }
            YouTube.snapshotAccountAuth(
                cookie = cleanCookie,
                visitorData = cleanVisitorData,
                dataSyncId = cleanDataSync,
            )
        } else {
            datastoreRepository.clearVisitorData(slot = targetSlot)
            datastoreRepository.saveCookies(Cookies(""))
            datastoreRepository.saveDataSyncId("")
            YouTube.clearAccountAuthSnapshot()
        }
        com.saurav.pixelmusic.utils.InnerTubeXPlayer.onAccountSessionChanged()

        if (cleanCookie.isNotBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (cleanDataSync == null || cleanVisitorData == null) {
                        val (visitor, datasync) = YouTube.fetchAuthenticatedSessionMetadata()
                        if (!datasync.isNullOrBlank() && YouTube.dataSyncId.isNullOrBlank()) {
                            datastoreRepository.saveDataSyncId(datasync, slot = targetSlot)
                            YouTube.dataSyncId = datasync
                        }
                        if (!visitor.isNullOrBlank() && YouTube.visitorData.isNullOrBlank()) {
                            datastoreRepository.saveVisitorData(visitor, slot = targetSlot)
                            YouTube.visitorData = visitor
                        }
                        if (!YouTube.cookie.isNullOrBlank()) {
                            YouTube.snapshotAccountAuth()
                        }
                    }
                    val info = YouTube.accountInfo().getOrNull()
                    if (info != null && info.name.isNotBlank()) {
                        datastoreRepository.updateYtAccountProfile(
                            slot = targetSlot,
                            name = info.name,
                            handle = info.channelHandle.orEmpty(),
                            avatarUrl = info.thumbnailUrl.orEmpty()
                        )
                    }
                }
                runCatching { youtubeLibrarySyncManager.get().syncNow(force = false) }
            }
        }
    }

    override fun hasYoutubeLoginCookie(): Boolean = !YouTube.cookie.isNullOrBlank()

    override suspend fun fetchYoutubeHistory(): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val historySongs = YouTube.musicHistory().getOrNull()
                ?.sections
                ?.flatMap { it.songs }
                .orEmpty()
                .map { it.toNativeSong() }
            if (historySongs.isNotEmpty()) {
                historySongs
            } else {
                val page = YouTube.library("FEmusic_history").getOrNull() ?: return@withContext emptyList()
                page.items.filterIsInstance<SongItem>().map { it.toNativeSong() }
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun updateYoutubeProfile(name: String, handle: String) {
        withContext(Dispatchers.IO) {
            datastoreRepository.updateYtAccountProfile(
                name = name.trim(),
                handle = handle.trim(),
                avatarUrl = ""
            )
        }
    }

    override suspend fun fetchYoutubePlaylistSongs(playlistId: String): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val page = YouTube.playlist(cleanId).getOrNull() ?: return@withContext emptyList()
            page.songs.map { it.toNativeSong() }
        }.getOrDefault(emptyList())
    }

    override suspend fun fetchYoutubeAlbumSongs(browseId: String): Pair<Album?, List<Song>>? = withContext(Dispatchers.IO) {
        runCatching {
            val page = YouTube.album(browseId).getOrNull() ?: return@withContext null
            val songs = page.songs.map { it.toNativeSong() }
            val albumItem = page.album
            val albumId = -(16_000_000_000_000L + abs(albumItem.title.lowercase().hashCode().toLong()))
            val artistName = albumItem.artists?.joinToString(", ") { it.name }.orEmpty()
            val album = Album(
                id = albumId,
                title = albumItem.title,
                artist = artistName,
                year = albumItem.year ?: 0,
                albumArtUriString = upgradeThumbnailUrlToHighQuality(albumItem.thumbnail),
                songCount = songs.size,
                dateAdded = System.currentTimeMillis()
            )
            com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumIdMap[albumId] = browseId
            albumItem.playlistId.takeIf { it.isNotBlank() }?.let { plId ->
                com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumPlaylistIdMap[albumId] = plId
            }
            page.isSaved?.let { saved ->
                com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumSavedStateMap[albumId] = saved
                runCatching { musicDao.setAlbumInLibrary(albumId, saved) }
            }
            com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumFeedbackTokenMap[albumId] =
                page.saveFeedbackToken to page.removeFeedbackToken
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Loaded from YouTube",
                subtitle = albumItem.title
            )
            album to songs
        }.getOrNull()
    }

    override suspend fun fetchYoutubeAlbumDetails(browseId: String): YoutubeAlbumDetailsResult? = withContext(Dispatchers.IO) {
        runCatching {
            val page = YouTube.album(browseId).getOrNull() ?: return@withContext null
            val songs = page.songs.map { it.toNativeSong() }
            val albumItem = page.album
            val albumId = -(16_000_000_000_000L + abs(albumItem.title.lowercase().hashCode().toLong()))
            val artistName = albumItem.artists?.joinToString(", ") { it.name }.orEmpty()
            val album = Album(
                id = albumId,
                title = albumItem.title,
                artist = artistName,
                year = albumItem.year ?: 0,
                albumArtUriString = upgradeThumbnailUrlToHighQuality(albumItem.thumbnail),
                songCount = songs.size,
                dateAdded = System.currentTimeMillis()
            )
            com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumIdMap[albumId] = browseId
            albumItem.playlistId.takeIf { it.isNotBlank() }?.let { plId ->
                com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumPlaylistIdMap[albumId] = plId
            }
            page.isSaved?.let { saved ->
                com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumSavedStateMap[albumId] = saved
                runCatching { musicDao.setAlbumInLibrary(albumId, saved) }
            }
            com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumFeedbackTokenMap[albumId] =
                page.saveFeedbackToken to page.removeFeedbackToken

            val otherVersions = page.otherVersions.map { item ->
                val verId = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong()))
                com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumIdMap[verId] = item.browseId
                Album(
                    id = verId,
                    title = item.title,
                    artist = item.artists?.joinToString(", ") { it.name }.orEmpty(),
                    year = item.year ?: 0,
                    albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                    songCount = 0,
                    dateAdded = System.currentTimeMillis()
                )
            }

            val albumArtists = albumItem.artists.orEmpty().mapNotNull { art ->
                val cleanName = art.name.trim()
                if (cleanName.isBlank()) return@mapNotNull null
                val artId = -(17_000_000_000_000L + abs(cleanName.lowercase().hashCode().toLong()))
                art.id?.takeIf { it.isNotBlank() }?.let { artBrowseId ->
                    com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.artistIdMap[artId] = artBrowseId
                }
                Artist(
                    id = artId,
                    name = cleanName,
                    songCount = 0,
                    imageUrl = null
                )
            }

            val primaryArtistBrowseId = albumItem.artists?.firstOrNull()?.id?.takeIf { it.isNotBlank() }
            val artistDetails = primaryArtistBrowseId?.let { fetchYoutubeArtistDetails(it) }
            val albumSongIds = songs.map { it.id }.toSet()
            val relatedSongs = artistDetails?.songs
                ?.filterNot { it.id in albumSongIds }
                ?.distinctBy { it.id }
                ?.take(10)
                .orEmpty()
            val relatedAlbums = (otherVersions + artistDetails?.albums.orEmpty() + artistDetails?.singles.orEmpty())
                .filter { it.id != albumId }
                .distinctBy { it.id }
                .take(12)
            val enrichedAlbumArtists = albumArtists.mapIndexed { idx, art ->
                if (idx == 0 && artistDetails != null && !artistDetails.artist.imageUrl.isNullOrBlank()) {
                    art.copy(imageUrl = artistDetails.artist.imageUrl)
                } else {
                    art
                }
            }
            val relatedArtists = (enrichedAlbumArtists + artistDetails?.relatedArtists.orEmpty())
                .distinctBy { it.id }
                .take(12)

            YoutubeAlbumDetailsResult(
                album = album,
                songs = songs,
                otherVersions = otherVersions,
                artists = enrichedAlbumArtists,
                relatedSongs = relatedSongs,
                relatedAlbums = relatedAlbums,
                relatedArtists = relatedArtists
            )
        }.getOrNull()
    }

    override suspend fun fetchYoutubeArtistDetails(browseId: String): YoutubeArtistDetailsResult? = withContext(Dispatchers.IO) {
        runCatching {
            val page = YouTube.artist(browseId).getOrNull() ?: return@withContext null
            val artistId = -(17_000_000_000_000L + abs(page.artist.title.lowercase().hashCode().toLong()))
            val artist = Artist(
                id = artistId,
                name = page.artist.title,
                songCount = 0,
                imageUrl = upgradeThumbnailUrlToHighQuality(page.artist.thumbnail)
            )
            val songs = mutableListOf<Song>()
            val albums = mutableListOf<Album>()
            val singles = mutableListOf<Album>()
            val related = mutableListOf<Artist>()
            page.sections.forEach { section ->
                section.items.forEach { item ->
                    when (item) {
                        is SongItem -> songs.add(item.toNativeSong())
                        is AlbumItem -> {
                            val albId = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong()))
                            com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumIdMap[albId] = item.browseId
                            val alb = Album(
                                id = albId,
                                title = item.title,
                                artist = item.artists?.joinToString(", ") { it.name }.orEmpty(),
                                year = item.year ?: 0,
                                albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                                songCount = 0,
                                dateAdded = System.currentTimeMillis()
                            )
                            if (section.title.contains("Single", ignoreCase = true)) singles.add(alb) else albums.add(alb)
                        }
                        is ArtistItem -> {
                            val relId = -(17_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong()))
                            com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.artistIdMap[relId] = item.id
                            related.add(
                                Artist(
                                    id = relId,
                                    name = item.title,
                                    songCount = 0,
                                    imageUrl = upgradeThumbnailUrlToHighQuality(item.thumbnail)
                                )
                            )
                        }
                        else -> Unit
                    }
                }
            }
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Loaded from YouTube",
                subtitle = artist.name
            )
            YoutubeArtistDetailsResult(artist, songs, albums, singles, related)
        }.getOrNull()
    }

    override suspend fun fetchDailyMixYoutubeSupplement(
        seedSong: Song,
        existingIds: Set<String>,
        limit: Int,
        hideExplicit: Boolean,
        hideVideo: Boolean
    ): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val videoId = seedSong.youtubeId ?: resolveYoutubeVideoIdByQuery("${seedSong.title} ${seedSong.artist}")
                ?: return@withContext emptyList()
            val next = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull() ?: return@withContext emptyList()
            var items = next.items
            if (hideExplicit) items = items.filterExplicit()
            if (hideVideo) items = items.filterVideo()
            items.map { it.toNativeSong() }
                .filter { it.id !in existingIds }
                .take(limit)
        }.getOrDefault(emptyList())
    }

    override suspend fun searchYoutube(
        query: String,
        filter: SearchFilterType,
        limit: Int
    ): List<SearchResultItem> = withContext(Dispatchers.IO) {
        runCatching {
            if (filter == SearchFilterType.ALL) {
                searchContinuation = null
                val summary = YouTube.searchSummary(query).getOrNull() ?: return@withContext emptyList()
                val items = summary.summaries.flatMap { it.items }.distinctBy { it.id }
                return@withContext mapYtItemsToSearchResults(items)
            }
            val ytFilter = when (filter) {
                SearchFilterType.SONGS -> YouTube.SearchFilter.FILTER_SONG
                SearchFilterType.VIDEOS -> YouTube.SearchFilter.FILTER_VIDEO
                SearchFilterType.ALBUMS -> YouTube.SearchFilter.FILTER_ALBUM
                SearchFilterType.ARTISTS -> YouTube.SearchFilter.FILTER_ARTIST
                SearchFilterType.PLAYLISTS -> YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST
                SearchFilterType.FEATURED_PLAYLISTS -> YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST
                SearchFilterType.PODCASTS -> YouTube.SearchFilter.FILTER_PODCAST
                SearchFilterType.EPISODES -> YouTube.SearchFilter.FILTER_EPISODE
                SearchFilterType.ALL -> YouTube.SearchFilter.FILTER_SONG
            }
            val result = YouTube.search(query, ytFilter).getOrNull() ?: return@withContext emptyList()
            searchContinuation = result.continuation
            mapYtItemsToSearchResults(result.items).take(limit)
        }.getOrDefault(emptyList())
    }

    override suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.searchSuggestions(query).getOrNull()?.queries.orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun loadMoreSearch(
        query: String,
        filter: SearchFilterType
    ): List<SearchResultItem> = withContext(Dispatchers.IO) {
        val token = searchContinuation ?: return@withContext emptyList()
        runCatching {
            val result = YouTube.searchContinuation(token).getOrNull() ?: return@withContext emptyList()
            searchContinuation = result.continuation
            mapYtItemsToSearchResults(result.items)
        }.getOrDefault(emptyList())
    }

    private fun mapYtItemsToSearchResults(items: List<saurav.shru.pixelmusic.innertube.models.YTItem>): List<SearchResultItem> {
        return items.mapNotNull { item ->
            when (item) {
                is SongItem -> SearchResultItem.SongItem(item.toNativeSong())
                is AlbumItem -> {
                    val artistName = item.artists?.joinToString(", ") { it.name }.orEmpty()
                    val alb = Album(
                        id = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                        title = item.title,
                        artist = artistName,
                        year = item.year ?: 0,
                        albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                        songCount = 0,
                        dateAdded = System.currentTimeMillis()
                    )
                    com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumIdMap[alb.id] = item.browseId
                    com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.albumNameMap[alb.id] = item.title to artistName
                    SearchResultItem.AlbumItem(alb)
                }
                is ArtistItem -> {
                    val art = Artist(
                        id = -(17_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                        name = item.title,
                        songCount = 0,
                        imageUrl = upgradeThumbnailUrlToHighQuality(item.thumbnail)
                    )
                    com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.artistIdMap[art.id] = item.id
                    com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder.artistNameMap[art.id] = item.title
                    SearchResultItem.ArtistItem(art)
                }
                is PlaylistItem -> {
                    val pl = Playlist(
                        id = "yt_${item.id}",
                        name = item.title,
                        songIds = emptyList(),
                        coverImageUri = upgradeThumbnailUrlToHighQuality(item.thumbnail)
                    )
                    SearchResultItem.PlaylistItem(pl)
                }
            }
        }
    }

    override suspend fun prefetchTopYoutubeSong(context: Context, song: Song) {
        val ytId = song.youtubeId ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                resolveYoutubePlayerUrl(context, ytId, song.title, song.artist, allowLocal = true)
            }
        }
    }

    override suspend fun getYoutubePlayableSong(videoId: String): Song? = withContext(Dispatchers.IO) {
        runCatching {
            val next = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()
            next?.items?.firstOrNull { it.id == videoId }?.toNativeSong()
                ?: next?.items?.firstOrNull()?.toNativeSong()
        }.getOrNull()
    }

    override suspend fun getRadioQueueSongs(videoId: String?, playlistId: String?): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.next(WatchEndpoint(videoId = videoId, playlistId = playlistId)).getOrNull()
                ?.items?.map { it.toNativeSong() }.orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun getRelatedSongs(videoId: String): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()
                ?.items?.map { it.toNativeSong() }.orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun clearYoutubeDownloads(context: Context) {
        withContext(Dispatchers.IO) {
            runCatching { AppDatabase.clearDownloads(context) }
        }
    }

    override suspend fun getYoutubeUsername(): String =
        runCatching { datastoreRepository.ytUsername.first() }.getOrDefault("")

    override suspend fun getYoutubeAvatarUrl(): String =
        runCatching { datastoreRepository.ytAvatarUrl.first() }.getOrDefault("")

    override fun setPendingPixelJamCode(code: String) {
        _pendingPixelJamCode.value = code.takeIf { it.isNotBlank() }
    }

    fun setPendingPixelJamCodeOrNull(code: String?) {
        _pendingPixelJamCode.value = code?.takeIf { it.isNotBlank() }
    }

    override fun openPixelJamSheet() {
        _showPixelJamSheet.value = true
    }

    override fun closePixelJamSheet() {
        _showPixelJamSheet.value = false
    }

    fun refreshPixelJamPublicRooms() = pixelJamManager.refreshPublicRooms()
    fun getPixelJamInviteUrl(): String? = pixelJamManager.inviteUrlForCurrentRoom()
    fun changePixelJamRoomMode(mode: PixelJamRoomMode) = pixelJamManager.changeRoomMode(mode)
    fun grantPixelJamCoHost(uid: String) = pixelJamManager.grantCoHost(uid)
    fun revokePixelJamCoHost(uid: String) = pixelJamManager.revokeCoHost(uid)
    fun sendPixelJamChat(text: String, replyId: String?) = pixelJamManager.sendChat(text, replyId)
    fun approvePixelJamSuggestion(id: String) {
        val sug = pixelJamManager.suggestions.value.firstOrNull { it.suggestionId == id }
        pixelJamManager.approveSuggestion(id)
        val bridge = playerBridge ?: return
        if (sug != null) {
            bridge.scope.launch {
                val nativeSong = com.saurav.pixelmusic.data.model.youtube.Song(
                    youtubeId = sug.track.id,
                    title = sug.track.title,
                    artist = sug.track.artist,
                    thumbnailHref = sug.track.artworkUrl
                ).toNativeSong()
                bridge.addSongNextToQueue(nativeSong)
                bridge.sendToast("Approved & queued \"${sug.track.title}\"")
            }
        }
    }

    fun rejectPixelJamSuggestion(id: String) = pixelJamManager.rejectSuggestion(id)

    fun leavePixelJamRoom() {
        val bridge = playerBridge
        val currentSong = bridge?.currentSong()
        val queueSize = bridge?.currentQueue()?.size ?: 0
        stopPixelJamSyncLoop()
        pixelJamManager.leaveRoom()
        closePixelJamSheet()
        refillAutoQueueAfterPixelJamExit(currentSong, queueSize)
    }

    fun dismissPixelJamError() = pixelJamManager.dismissError()

    fun createPixelJamRoom(name: String, mode: PixelJamRoomMode) {
        startPixelJamSyncLoop()
        val avatar = playerBridge?.currentUserAvatarUrl().orEmpty()
        pixelJamManager.createRoom(name, mode, avatar)
    }

    fun joinPixelJamRoom(code: String, name: String) {
        startPixelJamSyncLoop()
        val avatar = playerBridge?.currentUserAvatarUrl().orEmpty()
        pixelJamManager.joinRoom(code, name, avatar)
    }

    fun suggestPixelJamTrack(query: String) {
        val bridge = playerBridge
        hooksScope.launch(Dispatchers.IO) {
            try {
                val song = resolveOnlineTrackForAi(query)
                if (song != null && !song.youtubeId.isNullOrBlank()) {
                    pixelJamManager.suggestTrack(song.toPixelJamTrack())
                    bridge?.sendToast("Suggested \"${song.title}\"")
                } else {
                    bridge?.sendToast("Could not find \"$query\"")
                }
            } catch (t: Throwable) {
                Timber.w(t, "PixelJam: suggestTrack search failed")
                bridge?.sendToast("Could not suggest \"$query\"")
            }
        }
    }

    fun syncPixelJamNow() {
        val bridge = playerBridge ?: return
        val snap = pixelJamManager.playbackState.value ?: return
        lastSyncedRemoteVideoId = null
        bridge.scope.launch { applyPixelJamPlayback(snap, force = true) }
    }

    private fun Song.toPixelJamTrack(): PixelJamTrack = PixelJamTrack(
        id = youtubeId?.ifBlank { id } ?: id,
        title = title,
        artist = artist,
        album = album,
        artworkUrl = albumArtUriString.orEmpty(),
        durationMs = duration,
        source = "youtube"
    )

    private fun handlePixelJamServerRestart(event: PixelJamServerRestartEvent) {
        val bridge = playerBridge
        val currentSong = bridge?.currentSong()
        val queueSize = bridge?.currentQueue()?.size ?: 0
        stopPixelJamSyncLoop()
        _pixelJamSyncDriftMs.value = 0L
        bridge?.sendToast(event.message, long = true)
        refillAutoQueueAfterPixelJamExit(currentSong, queueSize)
    }

    private fun refillAutoQueueAfterPixelJamExit(currentSong: Song?, queueSize: Int) {
        val bridge = playerBridge ?: return
        if (pixelJamManager.autoQueueOnLeave.value && currentSong != null && queueSize <= 1) {
            val videoId = currentSong.youtubeId?.takeIf { it.isNotBlank() }
                ?: currentSong.id.substringAfter("youtube_", "").takeIf { it.isNotBlank() }
            if (videoId != null) {
                bridge.scope.launch {
                    AutoQueueManager.isPaused = false
                    AutoQueueManager.reset()
                    AutoQueueManager.seed(
                        endpoint = WatchEndpoint(
                            videoId = videoId,
                            playlistId = "RDAMVM$videoId"
                        ),
                        continuation = null,
                        videoId = videoId
                    )
                    AutoQueueManager.forceRefill(forceRefresh = true)
                }
            }
        }
    }

    private fun startPixelJamSyncLoop() {
        val bridge = playerBridge ?: return
        if (pixelJamSyncJob?.isActive == true) return
        pixelJamSyncJob = bridge.scope.launch(Dispatchers.Main) {
            launch {
                pixelJamManager.events.collect { msg -> bridge.sendToast(msg) }
            }
            launch {
                pixelJamManager.uiState.collect { state ->
                    when (state) {
                        is PixelJamUiState.InRoom -> {
                            AutoQueueManager.isPaused = !state.isHost
                            if (state.isMainHost) {
                                publishCurrentTrackIfHost()
                            } else {
                                pixelJamManager.playbackState.value?.let { snap ->
                                    applyPixelJamPlayback(snap, force = false)
                                }
                            }
                        }
                        is PixelJamUiState.Idle -> {
                            AutoQueueManager.isPaused = false
                        }
                        else -> Unit
                    }
                }
            }
            launch {
                pixelJamManager.playbackState.collect { snap ->
                    if (snap != null) {
                        applyPixelJamPlayback(snap, force = false)
                    }
                }
            }
            var tick = 0
            while (isActive) {
                delay(1_200L)
                tick++
                if (pixelJamManager.isActive()) {
                    if (pixelJamManager.canControlPlayback()) {
                        publishCurrentTrackIfHost()
                    } else if (tick % 3 == 0) {
                        pixelJamManager.playbackState.value?.let { snap ->
                            convergeToPixelJamSnapshot(snap)
                        }
                    }
                }
            }
        }
    }

    private fun publishCurrentTrackIfHost() {
        val bridge = playerBridge ?: return
        if (!pixelJamManager.canControlPlayback() || sessionSyncBypass) return
        val song = bridge.currentSong() ?: return
        val videoId = song.youtubeId?.ifBlank { null } ?: return
        val pos = bridge.currentPositionMs()
        val isPlaying = bridge.isPlaying()

        if (videoId != lastPublishedVideoId) {
            lastPublishedVideoId = videoId
            lastPublishedIsPlaying = isPlaying
            val room = pixelJamManager.uiState.value as? PixelJamUiState.InRoom
            jamHistoryRepository.recordTrack(
                videoId = videoId,
                title = song.title,
                artist = song.artist,
                album = song.album,
                artworkUrl = song.albumArtUriString.orEmpty(),
                durationMs = song.duration,
                roomCode = room?.roomCode.orEmpty(),
                roomName = room?.roomName.orEmpty()
            )
            pixelJamManager.sendPlaybackAction(
                action = "change_track",
                track = song.toPixelJamTrack(),
                positionMs = pos,
                isPlaying = isPlaying
            )
        } else if (lastPublishedIsPlaying != isPlaying) {
            lastPublishedIsPlaying = isPlaying
            pixelJamManager.sendPlaybackAction(
                action = if (isPlaying) "play" else "pause",
                track = song.toPixelJamTrack(),
                positionMs = pos,
                isPlaying = isPlaying
            )
        }

        if (pixelJamManager.isMainHost()) {
            val queue = bridge.currentQueue()
            val curIdx = queue.indexOfFirst { it.id == song.id }
            val upcoming = if (curIdx >= 0) {
                queue.drop(curIdx + 1).filter { !it.youtubeId.isNullOrBlank() }.take(5)
            } else {
                emptyList()
            }
            val ids = upcoming.map { it.youtubeId.orEmpty() }
            if (ids != lastPublishedQueueIds) {
                lastPublishedQueueIds = ids
                pixelJamManager.publishQueue(upcoming.map { it.toPixelJamTrack() })
            }
        }
    }

    private suspend fun applyPixelJamPlayback(snap: PixelJamPlaybackState, force: Boolean) {
        val bridge = playerBridge ?: return
        if (!pixelJamManager.isActive()) return
        val myId = pixelJamManager.myUserId()
        if (!force && snap.fromUserId.isNotBlank() && snap.fromUserId == myId) return
        val remoteTrack = snap.currentTrack ?: return
        val localVideoId = bridge.currentSong()?.youtubeId

        if (remoteTrack.id != localVideoId && (force || remoteTrack.id != lastSyncedRemoteVideoId)) {
            lastSyncedRemoteVideoId = remoteTrack.id
            lastPublishedVideoId = remoteTrack.id
            lastPublishedIsPlaying = snap.isPlaying
            lastPixelJamTrackStartAtMs = System.currentTimeMillis()
            _pixelJamSyncDriftMs.value = 0L
            val room = pixelJamManager.uiState.value as? PixelJamUiState.InRoom
            jamHistoryRepository.recordTrack(
                videoId = remoteTrack.id,
                title = remoteTrack.title.ifBlank { "Unknown title" },
                artist = remoteTrack.artist,
                album = remoteTrack.album,
                artworkUrl = remoteTrack.artworkUrl,
                durationMs = remoteTrack.durationMs,
                roomCode = room?.roomCode.orEmpty(),
                roomName = room?.roomName.orEmpty()
            )
            val song = com.saurav.pixelmusic.data.model.youtube.Song(
                youtubeId = remoteTrack.id,
                title = remoteTrack.title.ifBlank { "Unknown title" },
                artist = remoteTrack.artist,
                thumbnailHref = remoteTrack.artworkUrl
            ).toNativeSong()
            sessionSyncBypass = true
            try {
                bridge.playSongs(listOf(song), song, "PixelJam")
            } finally {
                sessionSyncBypass = false
            }
            val livePos = if (snap.isPlaying) {
                snap.positionMs + (pixelJamManager.estimatedServerNowMs() - snap.serverTimeMs).coerceAtLeast(0L)
            } else {
                snap.positionMs
            }
            if (livePos > 4_000L || !snap.isPlaying) {
                bridge.scope.launch {
                    val deadline = System.currentTimeMillis() + 8_000L
                    while (isActive && System.currentTimeMillis() < deadline) {
                        if (bridge.currentSong()?.youtubeId == remoteTrack.id && bridge.totalDurationMs() > 0L) {
                            convergeToPixelJamSnapshot(snap)
                            break
                        }
                        delay(250L)
                    }
                }
            }
            return
        }
        convergeToPixelJamSnapshot(snap)
    }

    private fun convergeToPixelJamSnapshot(snap: PixelJamPlaybackState) {
        val bridge = playerBridge ?: return
        if (!pixelJamManager.isActive() || sessionSyncBypass) return
        val remoteTrack = snap.currentTrack ?: return
        if (bridge.currentSong()?.youtubeId != remoteTrack.id) {
            if (bridge.currentSong() == null && snap.isPlaying) {
                lastSyncedRemoteVideoId = null
                bridge.scope.launch { applyPixelJamPlayback(snap, force = true) }
            }
            return
        }

        sessionSyncBypass = true
        try {
            val rawExpected = if (snap.isPlaying) {
                val elapsed = (pixelJamManager.estimatedServerNowMs() - snap.serverTimeMs)
                    .coerceAtLeast(0L)
                snap.positionMs + elapsed
            } else {
                snap.positionMs
            }.coerceAtLeast(0L)
            val expected = if (remoteTrack.durationMs > 0L) {
                rawExpected.coerceAtMost(remoteTrack.durationMs)
            } else {
                rawExpected
            }
            val curPos = bridge.currentPositionMs()
            val totalDur = bridge.totalDurationMs()
                .takeIf { it > 0L } ?: remoteTrack.durationMs
            val drift = abs(expected - curPos)
            _pixelJamSyncDriftMs.value = drift

            val nowMs = System.currentTimeMillis()
            val inStartGrace = (nowMs - lastPixelJamTrackStartAtMs) < PIXELJAM_START_GRACE_MS && expected < 4_000L
            val inOutro = totalDur > 0L && (totalDur - curPos < PIXELJAM_OUTRO_GUARD_MS || totalDur - expected < PIXELJAM_OUTRO_GUARD_MS)
            val canSeek = !inStartGrace && !inOutro && (nowMs - lastPixelJamSeekAtMs) >= PIXELJAM_SEEK_COOLDOWN_MS

            if (bridge.isPlaying() != snap.isPlaying && (!inStartGrace || !snap.isPlaying)) {
                if (drift > PIXELJAM_DRIFT_THRESHOLD_MS && canSeek) {
                    lastPixelJamSeekAtMs = nowMs
                    bridge.seekTo(expected)
                }
                bridge.playPause()
                return
            }
            if (drift > PIXELJAM_DRIFT_THRESHOLD_MS && canSeek) {
                lastPixelJamSeekAtMs = nowMs
                bridge.seekTo(expected)
            }
        } finally {
            sessionSyncBypass = false
        }
    }

    override suspend fun insertYoutubeSongsToYtDb(context: Context, songs: List<Song>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val repo = AppDatabase.getInstance(context).songRepository()
                val ytSongs = songs.map { s ->
                    val ytId = s.youtubeId ?: s.id.removePrefix("youtube_")
                    com.saurav.pixelmusic.data.model.youtube.Song(
                        youtubeId = ytId,
                        title = s.title,
                        artist = s.artist,
                        thumbnailHref = s.albumArtUriString.orEmpty()
                    )
                }
                repo.createAll(ytSongs)
            }
        }
    }

    override fun observeYoutubePlaylists(
        context: Context,
        coverPrefs: SharedPreferences,
        getOrCreateTimestamps: (String, Long, String, List<String>) -> Pair<Long, Long>
    ): Flow<List<Playlist>> {
        val db = AppDatabase.getInstance(context)
        return db.playlistRepository().observeAll().map { playlists ->
            playlists.map { pl ->
                val info = pl.info
                val songIds = pl.songs.map { "youtube_${it.youtubeId}" }
                val (created, modified) = getOrCreateTimestamps(
                    info.id,
                    System.currentTimeMillis(),
                    info.title,
                    songIds
                )
                Playlist(
                    id = "yt_${info.id}",
                    name = info.title,
                    songIds = songIds,
                    coverImageUri = info.coverHref.takeIf { it.isNotBlank() },
                    createdAt = created,
                    lastModified = modified,
                    source = "YOUTUBE"
                )
            }
        }
    }

    override suspend fun removeSongFromYoutubePlaylist(
        context: Context,
        playlistId: String,
        rawId: String,
        songIdToRemove: String
    ) {
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanPl = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
                val cleanVid = songIdToRemove.removePrefix("youtube_")
                val setIds = YouTube.playlistEntrySetVideoIds(cleanPl, cleanVid).getOrNull().orEmpty()
                setIds.firstOrNull()?.let { setVid ->
                    val removed = YouTube.removeFromPlaylist(cleanPl, cleanVid, setVid)
                    if (removed.isSuccess) {
                        SourceSyncBeacon.emit(
                            source = SyncSourceType.YOUTUBE,
                            title = "Removed from YouTube Playlist",
                            isUpload = true
                        )
                    }
                }
                AppDatabase.getInstance(context).playlistRepository().deleteCrossRef(cleanPl, cleanVid)
            }
        }
    }

    override suspend fun fetchYoutubeSongDetailsForImport(
        youtubeId: String,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackDuration: Long,
        fallbackAlbum: String
    ): Song = withContext(Dispatchers.IO) {
        getYoutubePlayableSong(youtubeId) ?: Song.emptySong().copy(
            id = "youtube_$youtubeId",
            title = fallbackTitle,
            artist = fallbackArtist,
            album = fallbackAlbum,
            duration = fallbackDuration,
            youtubeId = youtubeId,
            contentUriString = "youtube://$youtubeId"
        )
    }

    override suspend fun searchYoutubeSongForImport(
        title: String,
        artist: String,
        fallbackDuration: Long,
        fallbackAlbum: String
    ): Song? = withContext(Dispatchers.IO) {
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        resolveOnlineTrackForAi(query)
    }

    override suspend fun fetchYouTubeLinkPlaylistForImport(
        playlistId: String,
        musicRepository: MusicRepository,
        onProgress: (Int, Int, String, String) -> Unit
    ): Triple<String, List<Song>, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val page = YouTube.playlist(playlistId).getOrNull() ?: return@withContext null
            val songs = page.songs.map { it.toNativeSong() }
            val resolvedTitle = page.playlist.title.ifBlank { "YouTube Playlist" }
            onProgress(songs.size, songs.size, resolvedTitle, "")
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Imported from YouTube",
                subtitle = "$resolvedTitle · ${songs.size} tracks"
            )
            Triple(resolvedTitle, songs, page.playlist.thumbnail.orEmpty())
        }.getOrNull()
    }

    override suspend fun fetchSpotifyLinkPlaylistForImport(
        playlistId: String,
        isAlbum: Boolean,
        isTrack: Boolean,
        musicRepository: MusicRepository,
        onProgress: (Int, Int, String, String) -> Unit
    ): Triple<String, List<Song>, Int>? = withContext(Dispatchers.IO) {
        runCatching {
            val http = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            val client = SpotifyPlaylistClient(http)
            val (name, tracks) = client.fetchPlaylist(playlistId, isAlbum = isAlbum, isTrack = isTrack)
            val resolved = mutableListOf<Song>()
            tracks.forEachIndexed { idx, track ->
                onProgress(idx + 1, tracks.size, track.title, track.artist)
                val match = searchYoutubeSongForImport(track.title, track.artist, track.durationMs)
                if (match != null) resolved.add(match)
            }
            SourceSyncBeacon.emit(
                source = SyncSourceType.SPOTIFY,
                title = "Imported from Spotify",
                subtitle = "$name · ${resolved.size} tracks"
            )
            Triple(name, resolved, tracks.size)
        }.getOrNull()
    }

    override suspend fun uploadPlaylistToYouTubeMusic(
        name: String,
        songs: List<Song>,
        onProgress: (Int, Int) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val videoIds = songs.mapNotNull { it.youtubeId?.takeIf { id -> id.isNotBlank() } }
            val plId = YouTube.createPlaylist(name, videoIds).getOrThrow()
            onProgress(videoIds.size, videoIds.size)
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Uploaded to YouTube",
                subtitle = "$name · ${videoIds.size} tracks",
                isUpload = true
            )
            plId
        }
    }

    override fun onMainViewModelInit(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            if (hasYoutubeLoginCookie()) {
                runCatching { youtubeLibrarySyncManager.get().syncNow(force = false) }
            }
        }
    }

    override suspend fun fetchYoutubeLyrics(song: Song): String? = withContext(Dispatchers.IO) {
        val videoId = song.youtubeId ?: return@withContext null
        runCatching {
            val next = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull() ?: return@withContext null
            val endpoint = next.lyricsEndpoint ?: return@withContext null
            YouTube.lyrics(endpoint).getOrNull()
        }.getOrNull()
    }

    override fun onPlaybackSkip(songId: String) {
        AutoQueueManager.registerSkip(songId)
    }

    override suspend fun resolveOnlineAlbumIdByQuery(albumTitle: String, artistName: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = listOf(albumTitle, artistName).filter { it.isNotBlank() }.joinToString(" ")
                YouTube.search(query, YouTube.SearchFilter.FILTER_ALBUM).getOrNull()
                    ?.items?.filterIsInstance<AlbumItem>()?.firstOrNull()?.browseId
            }.getOrNull()
        }

    override suspend fun subscribeYoutubeChannel(browseId: String, subscribe: Boolean) {
        subscribeYoutubeChannelResult(browseId, subscribe)
    }

    override suspend fun subscribeYoutubeChannelResult(browseId: String, subscribe: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val channelId = if (browseId.startsWith("UC")) {
                    browseId
                } else {
                    YouTube.getChannelId(browseId).takeIf { it.isNotBlank() } ?: browseId
                }
                val ok = YouTube.subscribeChannel(channelId, subscribe).isSuccess
                if (ok) {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.YOUTUBE,
                        title = if (subscribe) "Subscribed on YouTube" else "Unsubscribed on YouTube",
                        isUpload = true
                    )
                }
                ok
            }.getOrDefault(false)
        }

    override suspend fun searchYoutubeArtistBrowseId(artistName: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.search(artistName, YouTube.SearchFilter.FILTER_ARTIST).getOrNull()
                ?.items?.filterIsInstance<ArtistItem>()?.firstOrNull()?.id
        }.getOrNull()
    }

    override suspend fun loadYoutubeArtistMoreItems(browseId: String?, params: String?): List<Any> {
        if (browseId.isNullOrBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                YouTube.artistItems(BrowseEndpoint(browseId = browseId, params = params)).getOrNull()
                    ?.items?.mapNotNull { item ->
                        when (item) {
                            is SongItem -> item.toNativeSong()
                            is AlbumItem -> Album(
                                id = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                                title = item.title,
                                artist = item.artists?.joinToString(", ") { it.name }.orEmpty(),
                                year = item.year ?: 0,
                                albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                                songCount = 0,
                                dateAdded = System.currentTimeMillis()
                            )
                            else -> null
                        }
                    }.orEmpty()
            }.getOrDefault(emptyList())
        }
    }

    override suspend fun fetchFullYoutubeArtistPage(browseId: String): ArtistFullPageResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val page = YouTube.artist(browseId).getOrNull() ?: return@withContext null
                val artistId = -(17_000_000_000_000L + abs(page.artist.title.lowercase().hashCode().toLong()))
                val artist = Artist(
                    id = artistId,
                    name = page.artist.title,
                    songCount = 0,
                    imageUrl = upgradeThumbnailUrlToHighQuality(page.artist.thumbnail)
                )
                val popularSongs = mutableListOf<Song>()
                val albumSections = mutableListOf<ArtistAlbumSectionData>()
                val singlesAndEPs = mutableListOf<ArtistAlbumSectionData>()
                var albumsMoreRef: ArtistBrowseMoreRef? = null
                var singlesMoreRef: ArtistBrowseMoreRef? = null
                var songsMoreRef: ArtistBrowseMoreRef? = null

                page.sections.forEach { section ->
                    val more = section.moreEndpoint?.let { ArtistBrowseMoreRef(it.browseId, it.params) }
                    val isSingleSection = section.title.contains("Single", ignoreCase = true)
                    section.items.forEach { item ->
                        when (item) {
                            is SongItem -> {
                                popularSongs.add(item.toNativeSong())
                                if (songsMoreRef == null && more != null) songsMoreRef = more
                            }
                            is AlbumItem -> {
                                val data = ArtistAlbumSectionData(
                                    albumId = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                                    title = item.title,
                                    year = item.year,
                                    albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                                    browseId = item.browseId
                                )
                                if (isSingleSection) {
                                    singlesAndEPs.add(data)
                                    if (singlesMoreRef == null && more != null) singlesMoreRef = more
                                } else {
                                    albumSections.add(data)
                                    if (albumsMoreRef == null && more != null) albumsMoreRef = more
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                ArtistFullPageResult(
                    artist = artist,
                    popularSongs = popularSongs,
                    albumSections = albumSections,
                    singlesAndEPs = singlesAndEPs,
                    description = page.description,
                    subscriberCount = page.artist.subscriberCountText ?: page.artist.monthlyListenerCountText,
                    albumsMoreRef = albumsMoreRef,
                    singlesMoreRef = singlesMoreRef,
                    songsMoreRef = songsMoreRef,
                    radioPlaylistId = page.artist.radioEndpoint?.playlistId,
                    radioVideoId = page.artist.radioEndpoint?.videoId,
                    shufflePlaylistId = page.artist.shuffleEndpoint?.playlistId,
                    shuffleVideoId = page.artist.shuffleEndpoint?.videoId
                ).also {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.YOUTUBE,
                        title = "Loaded from YouTube",
                        subtitle = artist.name
                    )
                }
            }.getOrNull()
        }

    override suspend fun fetchYoutubeArtistItems(ref: ArtistBrowseMoreRef): ArtistItemsPageResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val page = YouTube.artistItems(BrowseEndpoint(ref.browseId, ref.params)).getOrNull()
                    ?: return@withContext null
                val albums = page.items.filterIsInstance<AlbumItem>().map { item ->
                    ArtistAlbumSectionData(
                        albumId = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                        title = item.title,
                        year = item.year,
                        albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                        browseId = item.browseId
                    )
                }
                val songs = page.items.filterIsInstance<SongItem>().map { it.toNativeSong() }
                ArtistItemsPageResult(albums = albums, songs = songs, continuation = page.continuation)
            }.getOrNull()
        }

    override suspend fun fetchYoutubeArtistItemsContinuation(continuation: String): ArtistItemsPageResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val page = YouTube.artistItemsContinuation(continuation).getOrNull() ?: return@withContext null
                val albums = page.items.filterIsInstance<AlbumItem>().map { item ->
                    ArtistAlbumSectionData(
                        albumId = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                        title = item.title,
                        year = item.year,
                        albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                        browseId = item.browseId
                    )
                }
                val songs = page.items.filterIsInstance<SongItem>().map { it.toNativeSong() }
                ArtistItemsPageResult(albums = albums, songs = songs, continuation = page.continuation)
            }.getOrNull()
        }

    override fun observeHasYoutubeLoginCookie(): Flow<Boolean> =
        datastoreRepository.settings.map { it.cookies.toRawCookie().isNotBlank() }

    override fun observeYoutubeQueueSettings(): Flow<YtQueueSettingsSummary> =
        datastoreRepository.settings.map { s ->
            YtQueueSettingsSummary(
                preloadQueueEnabled = s.preloadQueueEnabled,
                preloadQueueSize = s.preloadQueueSize,
                autoQueueEnabled = s.autoQueueEnabled,
                avoidRepetitiveSongs = s.avoidRepetitiveSongs
            )
        }

    override fun observeYoutubeProfile(): Flow<YtProfileSummary> =
        combine(
            datastoreRepository.ytUsername,
            datastoreRepository.ytHandle,
            datastoreRepository.ytAvatarUrl,
            datastoreRepository.ytIsProUser
        ) { name, handle, avatar, isPro ->
            YtProfileSummary(username = name, handle = handle, avatarUrl = avatar, isPro = isPro)
        }

    override fun observeYoutubeAccounts(): Flow<List<YtAccountSummary>> =
        datastoreRepository.ytAccounts.map { list ->
            val sorted = list.sortedByDescending { it.isActive }
            sorted.map { acc ->
                YtAccountSummary(
                    slot = acc.slot,
                    name = acc.username,
                    handle = acc.handle,
                    avatarUrl = acc.avatarUrl,
                    isPro = false
                )
            }
        }

    override suspend fun switchYtAccount(slot: Int) {
        datastoreRepository.setActiveYtAccount(slot)
        val raw = datastoreRepository.ytRawCookies(slot)
        val slotDataSync = datastoreRepository.ytDataSyncId(slot).ifBlank { null }
        val slotVisitor = datastoreRepository.ytVisitorData(slot).ifBlank { null }
        YouTube.cookie = raw.ifBlank { null }
        YouTube.useLoginForBrowse = raw.isNotBlank()
        YouTube.dataSyncId = slotDataSync
        YouTube.visitorData = slotVisitor
        if (raw.isNotBlank()) {
            YouTube.snapshotAccountAuth(
                cookie = raw,
                visitorData = slotVisitor,
                dataSyncId = slotDataSync,
            )
        } else {
            YouTube.clearAccountAuthSnapshot()
        }
        com.saurav.pixelmusic.utils.InnerTubeXPlayer.onAccountSessionChanged()
        if (raw.isNotBlank() && datastoreRepository.ytUsername.first().isBlank()) {
            hooksScope.launch(Dispatchers.IO) {
                runCatching {
                    val info = YouTube.accountInfo().getOrNull()
                    if (info != null && info.name.isNotBlank()) {
                        datastoreRepository.updateYtAccountProfile(
                            slot = slot,
                            name = info.name,
                            handle = info.channelHandle.orEmpty(),
                            avatarUrl = info.thumbnailUrl.orEmpty()
                        )
                    }
                }
            }
        }
    }

    override suspend fun removeYtAccount(slot: Int): Boolean {
        val removed = datastoreRepository.removeYtAccount(slot)
        val activeSlot = getActiveYtAccountSlot()
        val raw = datastoreRepository.ytRawCookies(activeSlot)
        val slotDataSync = datastoreRepository.ytDataSyncId(activeSlot).ifBlank { null }
        val slotVisitor = datastoreRepository.ytVisitorData(activeSlot).ifBlank { null }
        YouTube.cookie = raw.ifBlank { null }
        YouTube.useLoginForBrowse = raw.isNotBlank()
        YouTube.dataSyncId = slotDataSync
        YouTube.visitorData = slotVisitor
        if (raw.isNotBlank()) {
            YouTube.snapshotAccountAuth(
                cookie = raw,
                visitorData = slotVisitor,
                dataSyncId = slotDataSync,
            )
        } else {
            YouTube.clearAccountAuthSnapshot()
        }
        com.saurav.pixelmusic.utils.InnerTubeXPlayer.onAccountSessionChanged()
        return removed
    }

    override suspend fun getActiveYtAccountSlot(): Int =
        datastoreRepository.activeYtAccount.first()

    override suspend fun setYoutubePreloadQueueEnabled(enabled: Boolean) {
        datastoreRepository.save(DatastoreRepository.PreferenceKeys.PRELOAD_QUEUE_ENABLED, enabled)
    }

    override suspend fun setYoutubePreloadQueueSize(size: Int) {
        datastoreRepository.save(DatastoreRepository.PreferenceKeys.PRELOAD_QUEUE_SIZE, size)
    }

    override suspend fun setYoutubeAutoQueueEnabled(enabled: Boolean) {
        datastoreRepository.save(DatastoreRepository.PreferenceKeys.AUTO_QUEUE_ENABLED, enabled)
    }

    override suspend fun setYoutubeAvoidRepetitiveSongs(enabled: Boolean) {
        datastoreRepository.save(DatastoreRepository.PreferenceKeys.AVOID_REPETITIVE_SONGS, enabled)
    }

    override suspend fun createYoutubePlaylist(name: String, videoIds: List<String>?): Result<String> =
        withContext(Dispatchers.IO) {
            YouTube.createPlaylist(name, videoIds).onSuccess { newPlaylistId ->
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Created on YouTube",
                    subtitle = name,
                    isUpload = true
                )
                runCatching {
                    val cleanId = newPlaylistId.removePrefix("VL")
                    val repo = AppDatabase.getInstance(appContext).playlistRepository()
                    repo.insertPlaylist(
                        com.saurav.pixelmusic.data.model.youtube.PlaylistInfo(
                            id = cleanId,
                            title = name,
                            coverHref = ""
                        )
                    )
                    videoIds?.forEachIndexed { idx, vid ->
                        val cleanVid = vid.removePrefix("youtube_")
                        if (cleanVid.isNotBlank()) {
                            repo.insertCrossRef(
                                com.saurav.pixelmusic.data.model.youtube.PlaylistSongCrossRef(
                                    playlistId = cleanId,
                                    songId = cleanVid,
                                    position = idx
                                )
                            )
                        }
                    }
                }
            }
        }

    override suspend fun deleteYoutubePlaylist(playlistId: String) {
        withContext(Dispatchers.IO) {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val deleted = runCatching { YouTube.deletePlaylist(cleanId) }.getOrNull()
            if (deleted?.isSuccess == true) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Deleted YouTube Playlist",
                    isUpload = true
                )
            }
            runCatching { AppDatabase.getInstance(appContext).playlistRepository().deleteFullPlaylist(cleanId) }
        }
    }

    override suspend fun renameYoutubePlaylist(playlistId: String, newName: String) {
        withContext(Dispatchers.IO) {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val renamed = runCatching { YouTube.renamePlaylist(cleanId, newName) }.getOrNull()
            if (renamed?.isSuccess == true) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Renamed YouTube Playlist",
                    subtitle = newName,
                    isUpload = true
                )
            }
            runCatching {
                val repo = AppDatabase.getInstance(appContext).playlistRepository()
                val existing = repo.getPlaylistById(cleanId)
                if (existing != null) {
                    repo.insertPlaylist(existing.info.copy(title = newName))
                }
            }
        }
    }

    override suspend fun addToYoutubePlaylist(playlistId: String, videoId: String) {
        withContext(Dispatchers.IO) {
            val cleanPl = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val cleanVid = videoId.removePrefix("youtube_")
            val added = runCatching { YouTube.addToPlaylist(cleanPl, cleanVid) }.getOrNull()
            if (added?.isSuccess == true) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Added to YouTube Playlist",
                    isUpload = true
                )
            }
        }
    }

    override suspend fun removeFromYoutubePlaylistByVideoId(playlistId: String, videoId: String) {
        withContext(Dispatchers.IO) {
            val cleanPl = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val cleanVid = videoId.removePrefix("youtube_")
            runCatching {
                val setIds = YouTube.playlistEntrySetVideoIds(cleanPl, cleanVid).getOrNull().orEmpty()
                setIds.firstOrNull()?.let {
                    val removed = YouTube.removeFromPlaylist(cleanPl, cleanVid, it)
                    if (removed.isSuccess) {
                        SourceSyncBeacon.emit(
                            source = SyncSourceType.YOUTUBE,
                            title = "Removed from YouTube Playlist",
                            isUpload = true
                        )
                    }
                }
                AppDatabase.getInstance(appContext).playlistRepository().deleteCrossRef(cleanPl, cleanVid)
            }
        }
    }

    override suspend fun moveYoutubePlaylistSong(
        playlistId: String,
        setVideoId: String,
        successorSetVideoId: String?,
        predecessorSetVideoId: String?
    ) {
        withContext(Dispatchers.IO) {
            val cleanPl = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val moved = runCatching {
                YouTube.moveSongPlaylist(cleanPl, setVideoId, successorSetVideoId, predecessorSetVideoId)
            }.getOrNull()
            if (moved?.isSuccess == true) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Reordered YouTube Playlist",
                    isUpload = true
                )
            }
        }
    }

    override suspend fun fetchYoutubePlaylistPageWithSetIds(
        playlistId: String,
        onPage: suspend (title: String, thumbnail: String?, songs: List<Song>, setVideoIds: List<String>) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPl = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            val page = YouTube.playlist(cleanPl).getOrNull() ?: return@withContext false
            val allYtSongs = mutableListOf<com.saurav.pixelmusic.data.model.youtube.Song>()
            val songs = page.songs.map { it.toNativeSong() }
            allYtSongs += songs.map { s ->
                com.saurav.pixelmusic.data.model.youtube.Song(
                    youtubeId = s.youtubeId ?: s.id.removePrefix("youtube_"),
                    title = s.title,
                    artist = s.artist,
                    thumbnailHref = s.albumArtUriString.orEmpty()
                )
            }
            val setIds = page.songs.map { it.setVideoId.orEmpty() }
            val resolvedTitle = page.playlist.title.ifBlank { "Playlist" }
            val resolvedThumb = upgradeThumbnailUrlToHighQuality(page.playlist.thumbnail)
            onPage(resolvedTitle, resolvedThumb, songs, setIds)
            var continuation = page.songsContinuation ?: page.continuation
            while (continuation != null) {
                val next = YouTube.playlistContinuation(continuation).getOrNull() ?: break
                val nextSongs = next.songs.map { it.toNativeSong() }
                allYtSongs += nextSongs.map { s ->
                    com.saurav.pixelmusic.data.model.youtube.Song(
                        youtubeId = s.youtubeId ?: s.id.removePrefix("youtube_"),
                        title = s.title,
                        artist = s.artist,
                        thumbnailHref = s.albumArtUriString.orEmpty()
                    )
                }
                val nextSetIds = next.songs.map { it.setVideoId.orEmpty() }
                onPage(resolvedTitle, resolvedThumb, nextSongs, nextSetIds)
                continuation = next.continuation
            }
            // Persist hydrated tracks into AppDatabase so Library Playlists shows real song counts
            runCatching {
                val db = AppDatabase.getInstance(appContext)
                val existing = db.playlistRepository().getPlaylistById(cleanPl)
                if (existing != null) {
                    db.playlistRepository().insertPlaylistWithSongsPreserving(
                        playlist = com.saurav.pixelmusic.data.model.youtube.Playlist(
                            info = existing.info.copy(
                                title = resolvedTitle,
                                coverHref = resolvedThumb ?: existing.info.coverHref
                            ),
                            unsortedSongs = allYtSongs,
                            crossRefs = allYtSongs.mapIndexed { idx, s ->
                                com.saurav.pixelmusic.data.model.youtube.PlaylistSongCrossRef(
                                    playlistId = cleanPl,
                                    songId = s.youtubeId,
                                    position = idx
                                )
                            }
                        ),
                        songDataSource = db.songRepository()
                    )
                }
            }
            true
        }.getOrDefault(false)
    }

    override fun attachPlayerPixelJamBridge(bridge: PlayerPixelJamBridge) {
        playerBridge = bridge
        pixelJamRestartJob?.cancel()
        pixelJamRestartJob = bridge.scope.launch(Dispatchers.Main) {
            pixelJamManager.serverRestartEvents.collect { event ->
                handlePixelJamServerRestart(event)
            }
        }
        if (pixelJamManager.isActive()) {
            startPixelJamSyncLoop()
        }
    }

    override fun blockTransportForPixelJamGuest(): Boolean {
        if (pixelJamManager.isActive() && !pixelJamManager.canControlPlayback() && !sessionSyncBypass) {
            val msg = if (pixelJamManager.isRadioRoom()) {
                "24/7 Live Radio — playback is synced automatically"
            } else {
                appContext.getString(R.string.listen_together_host_only)
            }
            playerBridge?.sendToast(msg)
            return true
        }
        return false
    }

    override fun stopPixelJamSyncLoop() {
        pixelJamSyncJob?.cancel()
        pixelJamSyncJob = null
        lastSyncedRemoteVideoId = null
        lastPublishedVideoId = null
        lastPublishedIsPlaying = null
        lastPublishedQueueIds = emptyList()
        sessionSyncBypass = false
        _pixelJamSyncDriftMs.value = 0L
        AutoQueueManager.isPaused = false
    }

    override fun leavePixelJamIfActiveFromDismiss(): Boolean {
        if (!pixelJamManager.isActive()) return false
        leavePixelJamRoom()
        return true
    }

    override fun observeYoutubeAutoQueueEnabled(): Flow<Boolean> =
        datastoreRepository.settings.map { it.autoQueueEnabled }

    override suspend fun toggleYoutubeAutoQueueEnabled(current: Boolean) {
        setYoutubeAutoQueueEnabled(!current)
    }

    override suspend fun fetchAllYoutubeSongsForAi(context: Context): List<Song> =
        fetchYoutubeSongs(context)

    override suspend fun generateLastFmMix(
        song: Song,
        onToast: (String) -> Unit
    ): List<Song>? = withContext(Dispatchers.IO) {
        runCatching {
            val similar = lastFmWebClient.getSimilarTracks(
                artist = song.artist,
                track = song.title,
                limit = 15
            ).getOrElse { error ->
                onToast(error.localizedMessage ?: "Failed to load similar tracks from Last.fm")
                return@withContext null
            }
            val results = mutableListOf<Song>()
            for (item in similar) {
                if (item.name.isNotBlank()) {
                    searchYoutubeSongForImport(item.name, item.artist)?.let { results.add(it) }
                }
            }
            if (results.isEmpty()) {
                onToast("No Last.fm similar tracks found")
                null
            } else {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.LASTFM,
                    title = "Fetched from Last.fm",
                    subtitle = "${results.size} similar tracks"
                )
                listOf(song) + results
            }
        }.getOrNull()
    }

    override suspend fun fetchRadioNext(
        videoId: String?,
        playlistId: String?,
        params: String?,
        minDurationSec: Int
    ): Result<RadioNextResult> = withContext(Dispatchers.IO) {
        runCatching {
            val next = YouTube.next(WatchEndpoint(videoId = videoId, playlistId = playlistId, params = params))
                .getOrThrow()
            val songs = next.items
                .filter { item ->
                    // Keep the explicitly requested seed if the user chose it, but never auto-recommend podcasts
                    (videoId != null && item.id == videoId) || !item.isLikelyPodcast()
                }
                .map { it.toNativeSong() }
                .filter { minDurationSec <= 0 || it.duration <= 0L || it.duration >= minDurationSec * 1000L }
            RadioNextResult(
                songs = songs,
                videoId = next.endpoint.videoId,
                playlistId = next.endpoint.playlistId,
                continuation = next.continuation
            )
        }
    }

    override suspend fun fetchArtistMoreSongs(
        ref: ArtistBrowseMoreRef,
        minDurationSec: Int
    ): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.artistItems(BrowseEndpoint(ref.browseId, ref.params)).getOrNull()
                ?.items?.filterIsInstance<SongItem>()?.map { it.toNativeSong() }
                ?.filter { minDurationSec <= 0 || it.duration <= 0L || it.duration >= minDurationSec * 1000L }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun fetchArtistRadioSongs(
        artistName: String,
        seedVideoId: String?,
        minDurationSec: Int
    ): List<Song> = withContext(Dispatchers.IO) {
        val vid = seedVideoId ?: resolveYoutubeVideoIdByQuery(artistName) ?: return@withContext emptyList()
        fetchRadioNext(vid, "RDAMVM$vid", null, minDurationSec).getOrNull()?.songs.orEmpty()
    }

    override suspend fun resolveYoutubeVideoIdByQuery(query: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                ?.items?.filterIsInstance<SongItem>()?.firstOrNull()?.id
        }.getOrNull()
    }

    override fun resetAutoQueue() {
        AutoQueueManager.reset()
    }

    override fun seedAutoQueue(videoId: String, playlistId: String?, continuation: String?) {
        AutoQueueManager.seed(WatchEndpoint(videoId = videoId, playlistId = playlistId), continuation, videoId)
    }

    override fun forceRefillAutoQueue() {
        AutoQueueManager.forceRefill(true)
    }

    override fun buildMixQueue(seedSong: Song, relatedSongs: List<Song>): List<Song> =
        kotlinx.coroutines.runBlocking { AutoQueueManager.buildMixQueue(seedSong, relatedSongs) }

    override fun getCachedStreamBitrateAndMime(videoId: String, uriString: String): Pair<Int?, String?> =
        YoutubeHelper.getBitrateForCachedUrl(videoId) to YoutubeHelper.getMimeTypeForCachedUrl(videoId)

    override suspend fun registerYoutubePlayback(videoId: String, playlistId: String?) {
        // Handled by YouTubePlayReporter after 30s of accumulated playing time via onServicePlayerStateChanged
    }

    override suspend fun resolvePlayerErrorFallbackUrl(
        context: Context,
        song: Song,
        mediaId: String,
        currentUriStr: String
    ): String? {
        val ytId = song.youtubeId ?: mediaId.removePrefix("youtube_")
        if (ytId.isBlank()) return null
        invalidateYoutubeStreamCache(ytId)
        val saavn = resolveJioSaavnFallbackUrl(ytId, song.title, song.artist, song.duration)
        if (!saavn.isNullOrBlank()) return saavn
        return resolveYoutubePlayerUrl(context, ytId, song.title, song.artist, allowLocal = false)
    }

    override suspend fun markYoutubeSongDownloaded(context: Context, videoId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                AppDatabase.getInstance(context).songRepository().markAsPermanentlyDownloaded(videoId)
            }
        }
    }

    override suspend fun syncYoutubeLikedSongsIfLoggedIn() {
        if (hasYoutubeLoginCookie()) {
            youtubeLibrarySyncManager.get().syncSongsAndLikes()
        }
    }

    override suspend fun loginLastFm(
        usernameOrEmail: String,
        password: String,
        saveForAutoRelogin: Boolean
    ): Result<String> =
        withContext(Dispatchers.IO) {
            val loginResult = lastFmWebClient.login(
                usernameOrEmail = usernameOrEmail,
                password = password,
                saveCredentialsForAutoRelogin = saveForAutoRelogin
            )
            val canonicalUsername = loginResult.getOrElse { return@withContext Result.failure(it) }
            userPreferencesRepository.setLastfmUsername(canonicalUsername)

            // Best-effort silent scrobble session key authorization using the logged-in web session.
            // Scrobbling & Now Playing are the only paths that use the API key.
            runCatching {
                LastFM.initialize(BuildConfig.LASTFM_API_KEY, BuildConfig.LASTFM_SECRET)
                if (LastFM.isInitialized()) {
                    val token = LastFM.getToken().getOrThrow().token
                    lastFmWebClient.authorizeScrobbleToken(LastFM.getAuthUrl(token)).getOrThrow()
                    val auth = LastFM.getSession(token).getOrThrow()
                    LastFM.sessionKey = auth.session.key
                    userPreferencesRepository.setLastfmSession(auth.session.key)
                }
            }.onFailure { err ->
                Timber.w(err, "Silent Last.fm scrobble token authorization did not complete; web reads still active")
            }

            Result.success(canonicalUsername)
        }

    override fun isLastFmWebLoggedIn(): Boolean = lastFmWebSessionStore.hasSession()

    override fun isLastFmSessionExpired(): Boolean = lastFmWebSessionStore.isSessionExpired()

    override fun isLastFmAutoReloginEnabled(): Boolean = lastFmWebSessionStore.isAutoReloginEnabled()

    override fun hasLastFmSavedCredentials(): Boolean = lastFmWebSessionStore.hasSavedCredentials()

    override fun setLastFmAutoReloginEnabled(enabled: Boolean) {
        lastFmWebSessionStore.setAutoReloginEnabled(enabled)
    }

    override suspend fun tryLastFmAutoRelogin(): Result<String> = withContext(Dispatchers.IO) {
        val result = lastFmWebClient.tryAutoRelogin(force = true)
        result.onSuccess { canonicalUsername ->
            userPreferencesRepository.setLastfmUsername(canonicalUsername)
        }
        result
    }

    override fun clearLastFmSession() {
        lastFmWebClient.logout()
        LastFM.sessionKey = null
    }

    override fun refreshQuickPicks() {
        _quickPicksRefreshRequests.tryEmit(Unit)
    }

    override fun savePixelJamDisplayName(name: String) {
        pixelJamManager.saveDisplayName(name)
    }

    override suspend fun likeYoutubeVideoResult(youtubeId: String, isFavorite: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val ok = YouTube.likeVideo(youtubeId, isFavorite).isSuccess
            if (ok) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = if (isFavorite) "Liked on YouTube" else "Unliked on YouTube",
                    isUpload = true
                )
            }
            ok
        }

    override suspend fun likeYoutubePlaylist(playlistId: String, like: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_")
            val ok = YouTube.likePlaylist(cleanId, like).isSuccess
            if (ok) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = if (like) "Playlist Saved to YouTube" else "Playlist Removed from YouTube",
                    isUpload = true
                )
            }
            ok
        }

    override suspend fun sendYoutubeFeedback(feedbackTokens: List<String>): Boolean =
        withContext(Dispatchers.IO) {
            val ok = YouTube.feedback(feedbackTokens).isSuccess
            if (ok) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Sent Feedback to YouTube",
                    isUpload = true
                )
            }
            ok
        }

    override suspend fun addToYoutubePlaylistResult(playlistId: String, videoId: String): String? =
        withContext(Dispatchers.IO) {
            val setId = YouTube.addToPlaylist(playlistId, videoId).getOrNull()
            if (setId != null) {
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "Added to YouTube Playlist",
                    isUpload = true
                )
            }
            setId
        }

    override suspend fun deleteYoutubeLocalPlaylist(context: Context, playlistId: String) {
        withContext(Dispatchers.IO) {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            runCatching {
                val ytPlaylistRepo = AppDatabase.getInstance(context).playlistRepository()
                ytPlaylistRepo.deleteFullPlaylist(cleanId)
            }
        }
    }

    override suspend fun renameYoutubeLocalPlaylist(context: Context, playlistId: String, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_").removePrefix("VL")
            runCatching {
                val repo = AppDatabase.getInstance(context).playlistRepository()
                val ytPlaylist = repo.getPlaylistById(cleanId) ?: return@withContext false
                val renamed = runCatching { YouTube.renamePlaylist(cleanId, newName) }.getOrNull()
                if (renamed?.isSuccess == true) {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.YOUTUBE,
                        title = "Renamed YouTube Playlist",
                        subtitle = newName,
                        isUpload = true
                    )
                }
                repo.insertPlaylist(ytPlaylist.info.copy(title = newName))
                true
            }.getOrDefault(false)
        }

    override fun onServicePlayerChanged(player: Player) {
        val previousPlayer = servicePlayer
        if (previousPlayer !== player) {
            val outgoingPos = previousPlayer?.currentPosition?.coerceAtLeast(0L)
                ?: lastTrackedPositionMs.takeIf { it > 0L }
            playReporterListener?.let { previousPlayer?.removeListener(it) }
            servicePlayer = player
            val listener = playReporterListener ?: buildPlayReporterListener().also { playReporterListener = it }
            player.addListener(listener)

            val item = player.currentMediaItem
            val durationMs = item?.mediaMetadata?.extras
                ?.getLong(com.saurav.pixelmusic.utils.MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
                ?.takeIf { it > 0L }
                ?: player.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0L }
                ?: 0L
            val loggedIn = !YouTube.cookie.isNullOrBlank()
            playReporter.isEnabled = loggedIn
            if (loggedIn) {
                val fastId = resolveYoutubeVideoIdFast(item)
                if (fastId != null) {
                    lastTrackedMediaId = item?.mediaId
                    lastTrackedPositionMs = player.currentPosition.coerceAtLeast(0L)
                    playReporter.onPlayingChanged(
                        isPlaying = player.isPlaying,
                        videoId = fastId,
                        durationMs = durationMs,
                        isLocal = false,
                        outgoingPositionMs = outgoingPos,
                    )
                } else {
                    handleYoutubeWatchtimeStateChange(player.isPlaying, item, durationMs)
                }
            }
        }
        AutoQueueManager.updatePlayer(player)
        QueuePreloadManager.updatePlayer(player)
    }

    override fun resetAndReseedAutoQueue() {
        AutoQueueManager.resetAndReseedFromCurrentSong()
    }

    override fun onPlayerSeekTo(song: Song?, positionMs: Long, isPlaying: Boolean) {
        if (!sessionSyncBypass && pixelJamManager.canControlPlayback()) {
            val track = song?.let {
                val ytId = it.youtubeId ?: it.id.removePrefix("youtube_")
                PixelJamTrack(
                    id = ytId,
                    title = it.title,
                    artist = it.artist,
                    album = it.album,
                    artworkUrl = it.albumArtUriString.orEmpty(),
                    durationMs = it.duration
                )
            }
            pixelJamManager.sendPlaybackAction(
                action = "seek",
                track = track,
                positionMs = positionMs,
                isPlaying = isPlaying
            )
        }
    }

    override fun observeJamHistory(): Flow<List<JamHistoryEntry>> = jamHistoryRepository.entries

    override suspend fun clearJamHistory() {
        jamHistoryRepository.clear()
    }

    override suspend fun removeJamHistoryItem(videoId: String) {
        jamHistoryRepository.remove(videoId)
    }

    override suspend fun fetchYoutubeWrappedData(
        localSongs: List<Song>,
        localArtists: List<Artist>,
        localEventCount: Int
    ): YoutubeWrappedDataResult = coroutineScope {
        val zoneId = java.time.ZoneId.systemDefault()
        val now = java.time.Instant.now()
        val nowMillis = now.toEpochMilli()
        val currentYear = java.time.LocalDate.now(zoneId).year
        val yearStartMillis = java.time.LocalDate.of(currentYear, 1, 1)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()

        val localByCleanId = HashMap<String, Song>(localSongs.size * 2).apply {
            localSongs.forEach { song ->
                put(song.id, song)
                song.youtubeId?.takeIf { it.isNotBlank() }?.let { put(it, song) }
                put(song.id.removePrefix("youtube_"), song)
            }
        }

        fun enrichWithLocal(song: Song): Song {
            val match = localByCleanId[song.id]
                ?: song.youtubeId?.let { localByCleanId[it] }
                ?: localByCleanId[song.id.removePrefix("youtube_")]
                ?: return song
            return song.copy(
                album = song.album.takeIf { it.isNotBlank() && !it.equals("YouTube Music", ignoreCase = true) }
                    ?: match.album,
                genre = song.genre?.takeIf { it.isNotBlank() } ?: match.genre,
                duration = song.duration.takeIf { it >= 30_000L } ?: match.duration,
                albumArtUriString = song.albumArtUriString?.takeIf { it.isNotBlank() } ?: match.albumArtUriString
            )
        }

        val historyDeferred = async {
            withTimeoutOrNull(6_000L) { runCatching { YouTube.musicHistory().getOrNull() }.getOrNull() }
        }
        val recentActivityDeferred = async {
            withTimeoutOrNull(5_500L) { runCatching { YouTube.libraryRecentActivity().getOrNull() }.getOrNull() }
        }
        val likedMusicDeferred = async {
            withTimeoutOrNull(6_000L) { runCatching { YouTube.playlist("LM").getOrNull() }.getOrNull() }
        }
        val libraryArtistsDeferred = async {
            withTimeoutOrNull(5_500L) {
                runCatching { YouTube.library("FEmusic_library_corpus_track_artists").getOrNull() }.getOrNull()
            }
        }

        val historyPage = historyDeferred.await()
        val recentActivityPage = recentActivityDeferred.await()
        val likedMusicPage = likedMusicDeferred.await()
        val libraryArtistsPage = libraryArtistsDeferred.await()

        val artistArtMap = HashMap<String, String>()
        localArtists.forEach { artist ->
            val url = artist.effectiveImageUrl?.takeIf { it.isNotBlank() } ?: return@forEach
            artistArtMap[artist.name.trim().lowercase()] = url
        }
        libraryArtistsPage?.items
            ?.filterIsInstance<ArtistItem>()
            ?.forEach { artistItem ->
                val thumb = artistItem.thumbnail?.takeIf { it.isNotBlank() } ?: return@forEach
                artistArtMap.putIfAbsent(artistItem.title.trim().lowercase(), thumb)
            }

        val songs = mutableListOf<Song>()
        val events = mutableListOf<com.saurav.pixelmusic.data.stats.PlaybackStatsRepository.PlaybackEvent>()
        val seenHistorySongIds = HashSet<String>()

        val sections = historyPage?.sections.orEmpty()
        if (sections.isNotEmpty()) {
            sections.forEachIndexed { sectionIndex, section ->
                val baseInstant = resolveWrappedHistorySectionBaseInstant(
                    sectionTitle = section.title,
                    sectionIndex = sectionIndex,
                    now = now,
                    zoneId = zoneId
                )
                section.songs.forEachIndexed { itemIndex, songItem ->
                    val native = enrichWithLocal(songItem.toNativeSong())
                    songs.add(native)
                    seenHistorySongIds.add(native.id)
                    val durMs = native.duration.takeIf { it >= 30_000L } ?: 195_000L
                    val rawEndMs = baseInstant.minus(itemIndex * 4L, java.time.temporal.ChronoUnit.MINUTES).toEpochMilli()
                    val endMs = rawEndMs.coerceIn(yearStartMillis.coerceAtMost(nowMillis), nowMillis)
                    val startMs = (endMs - durMs).coerceAtLeast(0L)
                    events.add(
                        com.saurav.pixelmusic.data.stats.PlaybackStatsRepository.PlaybackEvent(
                            songId = native.id,
                            timestamp = endMs,
                            durationMs = durMs,
                            startTimestamp = startMs,
                            endTimestamp = endMs,
                            title = native.title,
                            artist = native.artist,
                            thumbnail = native.albumArtUriString,
                            genre = native.genre,
                            album = native.album
                        )
                    )
                }
            }
        } else {
            val fallbackSongs = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                runCatching { fetchYoutubeHistory() }.getOrDefault(emptyList())
            }.orEmpty()
            fallbackSongs.forEachIndexed { idx, rawNative ->
                val native = enrichWithLocal(rawNative)
                songs.add(native)
                seenHistorySongIds.add(native.id)
                val durMs = native.duration.takeIf { it >= 30_000L } ?: 195_000L
                val rawEndMs = now.minus(idx * 3L, java.time.temporal.ChronoUnit.HOURS).toEpochMilli()
                val endMs = rawEndMs.coerceIn(yearStartMillis.coerceAtMost(nowMillis), nowMillis)
                val startMs = (endMs - durMs).coerceAtLeast(0L)
                events.add(
                    com.saurav.pixelmusic.data.stats.PlaybackStatsRepository.PlaybackEvent(
                        songId = native.id,
                        timestamp = endMs,
                        durationMs = durMs,
                        startTimestamp = startMs,
                        endTimestamp = endMs,
                        title = native.title,
                        artist = native.artist,
                        thumbnail = native.albumArtUriString,
                        genre = native.genre,
                        album = native.album
                    )
                )
            }
        }

        // Merge recent YouTube Music activity items not already captured in musicHistory
        recentActivityPage?.items
            ?.filterIsInstance<SongItem>()
            ?.forEachIndexed { idx, songItem ->
                val native = enrichWithLocal(songItem.toNativeSong())
                songs.add(native)
                if (seenHistorySongIds.add(native.id)) {
                    val durMs = native.duration.takeIf { it >= 30_000L } ?: 195_000L
                    val rawEndMs = now.minus((idx + 1) * 6L, java.time.temporal.ChronoUnit.HOURS).toEpochMilli()
                    val endMs = rawEndMs.coerceIn(yearStartMillis.coerceAtMost(nowMillis), nowMillis)
                    val startMs = (endMs - durMs).coerceAtLeast(0L)
                    events.add(
                        com.saurav.pixelmusic.data.stats.PlaybackStatsRepository.PlaybackEvent(
                            songId = native.id,
                            timestamp = endMs,
                            durationMs = durMs,
                            startTimestamp = startMs,
                            endTimestamp = endMs,
                            title = native.title,
                            artist = native.artist,
                            thumbnail = native.albumArtUriString,
                            genre = native.genre,
                            album = native.album
                        )
                    )
                }
            }

        // Supplement with Liked Music ("LM") only when combined local + YouTube history is sparse
        if (localEventCount + events.size < 20) {
            likedMusicPage?.songs
                ?.take(40)
                ?.forEachIndexed { idx, songItem ->
                    val native = enrichWithLocal(songItem.toNativeSong())
                    songs.add(native)
                    if (seenHistorySongIds.add(native.id)) {
                        val durMs = native.duration.takeIf { it >= 30_000L } ?: 195_000L
                        val rawEndMs = now.minus((idx + 1) * 18L, java.time.temporal.ChronoUnit.HOURS).toEpochMilli()
                        val endMs = rawEndMs.coerceIn(yearStartMillis.coerceAtMost(nowMillis), nowMillis)
                        val startMs = (endMs - durMs).coerceAtLeast(0L)
                        events.add(
                            com.saurav.pixelmusic.data.stats.PlaybackStatsRepository.PlaybackEvent(
                                songId = native.id,
                                timestamp = endMs,
                                durationMs = durMs,
                                startTimestamp = startMs,
                                endTimestamp = endMs,
                                title = native.title,
                                artist = native.artist,
                                thumbnail = native.albumArtUriString,
                                genre = native.genre,
                                album = native.album
                            )
                        )
                    }
                }
        }

        YoutubeWrappedDataResult(
            songs = songs.distinctBy { it.id },
            events = events,
            artistArtUrls = artistArtMap
        )
    }

    private fun resolveWrappedHistorySectionBaseInstant(
        sectionTitle: String,
        sectionIndex: Int,
        now: java.time.Instant,
        zoneId: java.time.ZoneId
    ): java.time.Instant {
        val lower = sectionTitle.trim().lowercase()
        val today = java.time.LocalDate.now(zoneId)
        return when {
            lower.contains("today") -> now
            lower.contains("yesterday") -> now.minus(1, java.time.temporal.ChronoUnit.DAYS)
            lower.contains("this week") -> now.minus(3, java.time.temporal.ChronoUnit.DAYS)
            lower.contains("last week") -> now.minus(9, java.time.temporal.ChronoUnit.DAYS)
            lower.contains("this month") -> now.minus(16, java.time.temporal.ChronoUnit.DAYS)
            lower.contains("last month") -> now.minus(35, java.time.temporal.ChronoUnit.DAYS)
            else -> {
                val matchedMonth = java.time.Month.entries.firstOrNull { month ->
                    val full = month.name.lowercase()
                    lower.contains(full) || lower.contains(full.take(3))
                }
                if (matchedMonth != null) {
                    val year = if (matchedMonth.value <= today.monthValue) today.year else today.year - 1
                    java.time.LocalDate.of(year, matchedMonth, 15).atTime(18, 0).atZone(zoneId).toInstant()
                } else {
                    val yearMatch = Regex("(20\\d{2})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (yearMatch != null) {
                        java.time.LocalDate.of(yearMatch, 6, 15).atTime(18, 0).atZone(zoneId).toInstant()
                    } else {
                        now.minus((sectionIndex * 5L).coerceAtLeast(0L), java.time.temporal.ChronoUnit.DAYS)
                    }
                }
            }
        }
    }
}

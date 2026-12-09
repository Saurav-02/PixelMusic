package com.saurav.pixelmusic.data.service.auto

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.media.session.MediaSession
import android.os.Build
import android.os.Bundle
import android.support.v4.media.session.MediaSessionCompat
import android.util.LruCache
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.media.MediaPlaybackManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.validation.HostValidator
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.common.util.concurrent.ListenableFuture
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.database.EngagementDao
import com.saurav.pixelmusic.data.model.Lyrics
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.data.service.MusicNotificationProvider
import com.saurav.pixelmusic.data.service.MusicService
import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.utils.MediaItemBuilder
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class PixelMusicCarAppService : CarAppService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface CarAppEntryPoint {
        fun musicRepository(): MusicRepository
        fun playlistPreferencesRepository(): PlaylistPreferencesRepository
        fun engagementDao(): EngagementDao
        fun editionHooks(): EditionHooks
    }

    override fun createHostValidator(): HostValidator {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    }

    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            CarAppEntryPoint::class.java
        )
        return PixelMusicCarSession(applicationContext, entryPoint)
    }
}

class PixelMusicCarSession(
    private val appContext: Context,
    private val entryPoint: PixelMusicCarAppService.CarAppEntryPoint
) : Session() {

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var mediaBrowser: MediaBrowser? = null

    lateinit var state: AutoCarSessionState
        private set

    override fun onCreateScreen(intent: Intent): Screen {
        state = AutoCarSessionState(
            carContext = carContext,
            appContext = appContext,
            sessionScope = sessionScope,
            musicRepository = entryPoint.musicRepository(),
            playlistPreferencesRepository = entryPoint.playlistPreferencesRepository(),
            engagementDao = entryPoint.engagementDao(),
            editionHooks = entryPoint.editionHooks(),
            browserProvider = { mediaBrowser }
        )

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                connectMediaBrowser()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                state.setLyricsOnPlayerEnabled(false)
                state.stopLyricSyncLoop()
                state.clearCaches()
                browserFuture?.let { MediaBrowser.releaseFuture(it) }
                browserFuture = null
                mediaBrowser = null
                sessionScope.cancel()
            }
        })

        val rootScreen = AutoHomeTabScreen(carContext, state)
        if (intent.action == SHOW_MEDIA_PLAYBACK_ACTION) {
            carContext.getCarService(ScreenManager::class.java).push(rootScreen)
            return AutoNowPlayingScreen(carContext, state)
        }
        return rootScreen
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == SHOW_MEDIA_PLAYBACK_ACTION) {
            val screenManager = carContext.getCarService(ScreenManager::class.java)
            state.openNowPlaying(screenManager)
        }
    }

    private fun connectMediaBrowser() {
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, MusicService::class.java)
        )
        val future = MediaBrowser.Builder(carContext, sessionToken).buildAsync()
        browserFuture = future
        future.addListener(
            {
                runCatching {
                    val browser = future.get()
                    mediaBrowser = browser
                    registerPlatformToken(browser)
                    browser.addListener(object : Player.Listener {
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            state.onTrackOrPlaybackChanged()
                        }

                        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                            state.onTrackOrPlaybackChanged()
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            state.onTrackOrPlaybackChanged()
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            state.onTrackOrPlaybackChanged()
                        }
                    })
                    state.onBrowserConnected()
                    state.onTrackOrPlaybackChanged()
                }.onFailure { error ->
                    Timber.tag("PixelMusicCar").e(error, "Failed to connect MediaBrowser")
                }
            },
            ContextCompat.getMainExecutor(carContext)
        )
    }

    private fun registerPlatformToken(browser: MediaBrowser) {
        val tokenFuture = browser.sendCustomCommand(
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_GET_PLATFORM_TOKEN, Bundle.EMPTY),
            Bundle.EMPTY
        )
        tokenFuture.addListener(
            {
                runCatching {
                    val result = tokenFuture.get()
                    val platformToken = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        result.extras.getParcelable(
                            MusicNotificationProvider.EXTRA_PLATFORM_TOKEN,
                            MediaSession.Token::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        result.extras.getParcelable(MusicNotificationProvider.EXTRA_PLATFORM_TOKEN)
                    }
                    if (platformToken != null) {
                        @Suppress("DEPRECATION")
                        val compatToken = MediaSessionCompat.Token.fromToken(platformToken)
                        val playbackManager =
                            carContext.getCarService(CarContext.MEDIA_PLAYBACK_SERVICE) as MediaPlaybackManager
                        playbackManager.registerMediaPlaybackToken(compatToken)
                        state.onPlaybackTokenRegistered()
                    }
                }.onFailure { error ->
                    Timber.tag("PixelMusicCar").e(error, "Failed to register MediaPlaybackToken")
                }
            },
            ContextCompat.getMainExecutor(carContext)
        )
    }

    companion object {
        private const val SHOW_MEDIA_PLAYBACK_ACTION = "androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK"
    }
}

class AutoCarSessionState(
    val carContext: CarContext,
    val appContext: Context,
    val sessionScope: CoroutineScope,
    val musicRepository: MusicRepository,
    val playlistPreferencesRepository: PlaylistPreferencesRepository,
    val engagementDao: EngagementDao,
    val editionHooks: EditionHooks,
    private val browserProvider: () -> MediaBrowser?
) {
    var lyricsOnPlayerEnabled: Boolean = false
        private set

    var isPlaybackTokenRegistered: Boolean = false
        private set

    private var cachedLyricsSongId: String? = null
    private var cachedLyrics: Lyrics? = null
    private var lastSentLyricLine: String? = null
    private var lyricSyncJob: Job? = null
    private var pendingPlayRequest: Pair<List<Song>, Int>? = null
    private val listeners = mutableSetOf<() -> Unit>()
    private val artworkCache = LruCache<String, CarIcon>(80)

    fun addStateListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeStateListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun currentBrowser(): MediaBrowser? = browserProvider()

    fun currentMediaItem(): MediaItem? = currentBrowser()?.currentMediaItem

    fun onBrowserConnected() {
        val pending = pendingPlayRequest ?: return
        pendingPlayRequest = null
        playSongs(pending.first, pending.second)
    }

    fun onPlaybackTokenRegistered() {
        isPlaybackTokenRegistered = true
        notifyListeners()
    }

    fun onTrackOrPlaybackChanged() {
        val currentId = currentMediaItem()?.mediaId
        if (currentId != cachedLyricsSongId) {
            cachedLyricsSongId = null
            cachedLyrics = null
            lastSentLyricLine = null
            if (lyricsOnPlayerEnabled) {
                sendLyricLineToService(null)
            }
        }
        notifyListeners()
    }

    private fun notifyListeners() {
        listeners.toList().forEach { it.invoke() }
    }

    fun setLyricsOnPlayerEnabled(enabled: Boolean) {
        lyricsOnPlayerEnabled = enabled
        if (enabled) {
            startLyricSyncLoop()
        } else {
            stopLyricSyncLoop()
            sendLyricLineToService(null)
        }
        notifyListeners()
    }

    fun startLyricSyncLoop() {
        if (lyricSyncJob?.isActive == true) return
        lyricSyncJob = sessionScope.launch {
            while (isActive) {
                if (lyricsOnPlayerEnabled) {
                    val browser = currentBrowser()
                    val item = browser?.currentMediaItem
                    if (browser != null && item != null) {
                        val lyrics = loadLyricsForMediaId(item.mediaId)
                        val synced = lyrics?.synced
                        val lineText = if (!synced.isNullOrEmpty()) {
                            val posMs = browser.currentPosition.toInt()
                            synced.lastOrNull { it.time <= posMs }?.line
                        } else {
                            null
                        }
                        if (lineText != lastSentLyricLine) {
                            lastSentLyricLine = lineText
                            sendLyricLineToService(lineText)
                        }
                    }
                    delay(if (browser?.isPlaying == true) 400L else 1200L)
                } else {
                    delay(1000L)
                }
            }
        }
    }

    fun stopLyricSyncLoop() {
        lyricSyncJob?.cancel()
        lyricSyncJob = null
    }

    fun clearCaches() {
        artworkCache.evictAll()
    }

    suspend fun loadLyricsForMediaId(mediaId: String): Lyrics? {
        if (cachedLyricsSongId == mediaId) {
            return cachedLyrics
        }
        val song = musicRepository.getSong(mediaId).first() ?: run {
            val meta = currentMediaItem()?.takeIf { it.mediaId == mediaId }?.mediaMetadata
            val title = meta?.title?.toString().orEmpty()
            if (title.isBlank()) {
                cachedLyricsSongId = mediaId
                cachedLyrics = null
                return null
            }
            Song(
                id = mediaId,
                title = title,
                artist = meta?.artist?.toString().orEmpty(),
                artistId = -1L,
                album = meta?.albumTitle?.toString().orEmpty(),
                albumId = -1L,
                path = "",
                contentUriString = "",
                albumArtUriString = meta?.artworkUri?.toString(),
                duration = currentBrowser()?.duration?.coerceAtLeast(0L) ?: 0L,
                dateAdded = 0L,
                mimeType = null,
                bitrate = null,
                sampleRate = null
            )
        }
        val lyrics = runCatching { musicRepository.getLyrics(song) }.getOrNull()
        cachedLyricsSongId = mediaId
        cachedLyrics = lyrics
        return lyrics
    }

    private fun sendLyricLineToService(line: String?) {
        val browser = currentBrowser() ?: return
        val args = Bundle().apply {
            if (!line.isNullOrBlank()) {
                putString(MusicNotificationProvider.EXTRA_LYRIC_LINE, line)
            }
        }
        browser.sendCustomCommand(
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_AUTO_LYRIC_LINE, Bundle.EMPTY),
            args
        )
    }

    fun playSongs(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val browser = currentBrowser()
        if (browser == null) {
            pendingPlayRequest = songs to startIndex
            return
        }
        val mediaItems = songs.map { MediaItemBuilder.buildForExternalController(appContext, it) }
        val safeIndex = startIndex.coerceIn(0, mediaItems.lastIndex)
        browser.setMediaItems(mediaItems, safeIndex, 0L)
        browser.prepare()
        browser.play()
    }

    fun togglePlayPause() {
        val browser = currentBrowser() ?: return
        if (browser.isPlaying) {
            browser.pause()
        } else {
            if (browser.playbackState == Player.STATE_IDLE) {
                browser.prepare()
            }
            browser.play()
        }
    }

    fun skipToNext() {
        currentBrowser()?.seekToNext()
    }

    fun skipToPrevious() {
        currentBrowser()?.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        currentBrowser()?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun playQueueIndex(index: Int) {
        val browser = currentBrowser() ?: return
        if (index < 0 || index >= browser.mediaItemCount) return
        browser.seekToDefaultPosition(index)
        if (browser.playbackState == Player.STATE_IDLE) {
            browser.prepare()
        }
        browser.play()
    }

    fun openNowPlaying(screenManager: ScreenManager) {
        if (screenManager.top is AutoNowPlayingScreen) return
        pushScreenSafely(screenManager, AutoNowPlayingScreen(carContext, this))
    }

    fun pushScreenSafely(screenManager: ScreenManager, screen: Screen) {
        // Car App Library enforces a maximum stack depth of 5 screens.
        if (screenManager.stackSize >= MAX_SCREEN_STACK_DEPTH) {
            screenManager.pop()
        }
        screenManager.push(screen)
    }

    fun nowPlayingFab(screenManager: ScreenManager): Action? {
        if (currentMediaItem() == null) return null
        val icon = CarIcon.Builder(
            IconCompat.createWithResource(carContext, R.drawable.outline_graph_1_24)
        ).build()
        return Action.Builder()
            .setIcon(icon)
            .setBackgroundColor(CarColor.PRIMARY)
            .setOnClickListener { openNowPlaying(screenManager) }
            .build()
    }

    suspend fun loadArtworkCarIcon(rawUri: String?, fallbackResId: Int): CarIcon {
        val cacheKey = rawUri?.takeIf { it.isNotBlank() }
        if (cacheKey != null) {
            artworkCache.get(cacheKey)?.let { return it }
        }
        val fallback = CarIcon.Builder(IconCompat.createWithResource(carContext, fallbackResId)).build()
        val uri = MediaItemBuilder.externalControllerArtworkUri(appContext, rawUri) ?: return fallback
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(appContext)
                    .data(uri)
                    .size(320)
                    .allowHardware(false)
                    .build()
                val result = appContext.imageLoader.execute(request)
                val bitmap = (result as? SuccessResult)?.drawable?.let {
                    (it as? BitmapDrawable)?.bitmap
                }
                if (bitmap != null) {
                    CarIcon.Builder(IconCompat.createWithBitmap(toRoundedSquareBitmap(bitmap, 288))).build()
                } else {
                    null
                }
            }.getOrNull()
        }
        if (loaded != null && cacheKey != null) {
            artworkCache.put(cacheKey, loaded)
        }
        return loaded ?: fallback
    }

    private fun toRoundedSquareBitmap(source: Bitmap, targetSize: Int): Bitmap {
        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val radius = targetSize * 0.14f
        val path = Path().apply {
            addRoundRect(
                RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat()),
                radius,
                radius,
                Path.Direction.CW
            )
        }
        canvas.clipPath(path)

        val srcSize = minOf(source.width, source.height)
        val srcLeft = (source.width - srcSize) / 2
        val srcTop = (source.height - srcSize) / 2
        val srcRect = Rect(srcLeft, srcTop, srcLeft + srcSize, srcTop + srcSize)
        val dstRect = Rect(0, 0, targetSize, targetSize)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return output
    }

    companion object {
        private const val MAX_SCREEN_STACK_DEPTH = 5
    }
}

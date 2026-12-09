package com.saurav.pixelmusic.data.service

import android.app.AlarmManager
import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.android.gms.cast.MediaMetadata as CastMediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.saurav.pixelmusic.PixelMusicApplication
import com.saurav.pixelmusic.MainActivity
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.model.PlayerInfo
import com.saurav.pixelmusic.data.model.PlaybackQueueItemSnapshot
import com.saurav.pixelmusic.data.model.PlaybackQueueSnapshot
import com.saurav.pixelmusic.data.preferences.ThemePreferencesRepository
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.data.service.player.DualPlayerEngine
import com.saurav.pixelmusic.data.service.player.TransitionController
import com.saurav.pixelmusic.ui.glancewidget.ControlWidget4x2
import com.saurav.pixelmusic.ui.glancewidget.PixelMusicGlanceWidget
import com.saurav.pixelmusic.ui.glancewidget.PlayerActions
import com.saurav.pixelmusic.ui.glancewidget.PlayerInfoStateDefinition
import com.saurav.pixelmusic.utils.AlbumArtUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import timber.log.Timber
import com.saurav.pixelmusic.data.model.WidgetThemeColors
import com.saurav.pixelmusic.data.preferences.AlbumArtColorAccuracy
import com.saurav.pixelmusic.data.preferences.AlbumArtPaletteStyle
import com.saurav.pixelmusic.presentation.viewmodel.ColorSchemeProcessor
import androidx.compose.ui.graphics.toArgb
import com.saurav.pixelmusic.ui.glancewidget.BarWidget4x1
import com.saurav.pixelmusic.ui.glancewidget.BlurSquareWidget2x2
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import com.saurav.pixelmusic.data.preferences.ThemePreference
import com.saurav.pixelmusic.data.service.auto.AutoMediaBrowseTree
import com.saurav.pixelmusic.presentation.viewmodel.ColorSchemePair
import com.saurav.pixelmusic.utils.ArtworkTransportSanitizer
import com.saurav.pixelmusic.utils.MediaItemBuilder
import com.saurav.pixelmusic.di.AppScope
import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.presentation.viewmodel.ListeningStatsTracker
import kotlin.math.abs
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision

import javax.inject.Inject
import androidx.core.net.toUri

// Acciones personalizadas para compatibilidad con el widget existente


@UnstableApi
@AndroidEntryPoint
class MusicService : MediaLibraryService() {

    @Inject
    lateinit var engine: DualPlayerEngine
    @Inject
    lateinit var controller: TransitionController
    @Inject
    lateinit var musicRepository: MusicRepository
    @Inject
    lateinit var musicDao: com.saurav.pixelmusic.data.database.MusicDao
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository
    @Inject
    lateinit var colorSchemeProcessor: ColorSchemeProcessor
    @Inject
    lateinit var autoMediaBrowseTree: AutoMediaBrowseTree
    @Inject
    lateinit var replayGainManager: com.saurav.pixelmusic.data.media.ReplayGainManager
    @Inject
    lateinit var listeningStatsTracker: ListeningStatsTracker
    @Inject
    @AppScope
    lateinit var appScope: CoroutineScope
    @Inject
    lateinit var editionHooks: EditionHooks
    @Inject
    lateinit var engagementDao: com.saurav.pixelmusic.data.database.EngagementDao
    @Inject
    lateinit var externalAudioEffectSession: com.saurav.pixelmusic.data.equalizer.ExternalAudioEffectSession

    private var replayGainEnabled = false
    private var replayGainUseAlbumGain = false
    private var replayGainJob: Job? = null
    private var replayGainRequestToken = 0L
    private var userSelectedVolume = 1f
    private var expectedReplayGainVolume: Float? = null
    private var pendingReplayGainVolume: Float? = null
    // Last successfully applied RG volume — used to avoid a full-volume spike
    // during the IO read for the next track (Repeat/Shuffle/Queue changes).
    private var lastAppliedReplayGainVolume: Float? = null
    // MediaId for which lastAppliedReplayGainVolume was computed.
    private var lastReplayGainMediaId: String? = null
    private var isDynamicIslandEnabled = com.saurav.pixelmusic.utils.AndroidVersionCompat.supportsLiveNotificationOrIsland()
    private var dynamicIslandStyle = "ANIMATED_NOTES"
    

    private var favoriteSongIds = emptySet<String>()
    private var mediaSession: MediaLibrarySession? = null
    private val controllerLastBrowsedParent = mutableMapOf<String, String>()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var keepPlayingInBackground = true
    private var isManualShuffleEnabled = false
    private var persistentShuffleEnabled = false
    // Holds the previous main-thread UncaughtExceptionHandler so we can restore it in onDestroy.
    private var previousMainThreadExceptionHandler: Thread.UncaughtExceptionHandler? = null
    // --- Counted Play State ---
    private var countedPlayActive = false
    private var countedPlayTarget = 0
    private var countedPlayCount = 0
    private var countedOriginalId: String? = null
    private var countedPlayListener: Player.Listener? = null
    private val alarmManager by lazy {
        getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }
    private var endOfTrackTimerSongId: String? = null
    private var castSessionManager: SessionManager? = null
    private var castSessionManagerListener: SessionManagerListener<CastSession>? = null
    private var castRemoteClientCallback: RemoteMediaClient.Callback? = null
    private var observedCastSession: CastSession? = null
    private var activeCastStatsOccurrenceId: String? = null
    private var playbackSnapshotPersistJob: Job? = null
    private var isRestoringPlaybackSnapshot = false
    private var isPlaybackUnloadInProgress = false
    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var headsetReconnectCallback: AudioDeviceCallback? = null
    private var shouldResumeAfterHeadsetReconnect = false
    private var lastNoisyPauseRealtimeMs = 0L
    private var resumeOnHeadsetReconnectEnabled = false
    private var temporaryForegroundStartedInOnCreate = false

    companion object {
        private const val TAG = "MusicService_PixelMusic"
        // Must match DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID (1001) so Media3's
        // playback notification atomically replaces the temporary foreground command notification.
        const val NOTIFICATION_ID = 1001
        const val ACTION_SLEEP_TIMER_EXPIRED = "com.saurav.pixelmusic.ACTION_SLEEP_TIMER_EXPIRED"
        const val EXTRA_FORCE_FOREGROUND_ON_START =
            "com.saurav.pixelmusic.extra.FORCE_FOREGROUND_ON_START"
        // Queue/index/flags snapshot is only used for restore on process death. A full-queue
        // JSON+DataStore rewrite on every Media3 event (track transition fires 3-4 listeners
        // within ~200ms) is unnecessary work. 1500ms coalesces those without harming restore.
        private const val PLAYBACK_SNAPSHOT_DEBOUNCE_MS = 1500L
        private const val PLAYBACK_SNAPSHOT_PERIODIC_PERSIST_MS = 15_000L
        private const val FORCED_WIDGET_STATE_DEBOUNCE_MS = 0L
        private const val MEDIA_SESSION_BUTTON_DEBOUNCE_MS = 250L
        private val pendingMediaButtonForegroundStarts = AtomicInteger(0)

        private const val APP_PACKAGE_PREFIX = "com.saurav.pixelmusic"
        private const val AUTO_CONTEXT_RECENT = "recent"
        private const val AUTO_CONTEXT_FAVORITES = "favorites"
        private const val AUTO_CONTEXT_ALL_SONGS = "all_songs"
        private const val AUTO_CONTEXT_ALBUM = "album"
        private const val AUTO_CONTEXT_ARTIST = "artist"
        private const val AUTO_CONTEXT_PLAYLIST = "playlist"
        private const val DEFAULT_STREAM_BUFFER_SIZE = 8 * 1024
        private const val WIDGET_ART_FAILURE_RETRY_MS = 30_000L
        private const val WIDGET_QUEUE_PREVIEW_LIMIT = 4
        private const val HEADSET_RECONNECT_RESUME_WINDOW_MS = 15_000L

        fun markPendingMediaButtonForegroundStart() {
            pendingMediaButtonForegroundStarts.incrementAndGet()
        }

        fun unmarkPendingMediaButtonForegroundStart() {
            while (true) {
                val currentCount = pendingMediaButtonForegroundStarts.get()
                if (currentCount <= 0) return
                if (pendingMediaButtonForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return
                }
            }
        }

        private fun consumePendingMediaButtonForegroundStart(): Boolean {
            while (true) {
                val currentCount = pendingMediaButtonForegroundStarts.get()
                if (currentCount <= 0) return false
                if (pendingMediaButtonForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return true
                }
            }
        }
    }

    private val playerSwapListener: (Player) -> Unit = { newPlayer ->
        publishMediaSessionPlayer(newPlayer, "Swapped MediaSession player to new instance.")
        prepareReplayGainForTransitionPlayer(newPlayer)
    }

    private val transitionDisplayPlayerListener: (Player) -> Unit = { displayPlayer ->
        publishMediaSessionPlayer(
            displayPlayer,
            "Published incoming crossfade player to MediaSession."
        )
        prepareReplayGainForTransitionPlayer(displayPlayer)
    }

    private val transitionFinishedListener: () -> Unit = {
        onTransitionFinished()
    }

    private fun publishMediaSessionPlayer(player: Player, logMessage: String) {
        val session = mediaSession ?: return
        val oldPlayer = session.player
        if (oldPlayer !== player) {
            oldPlayer.removeListener(playerListener)
            session.player = player
            player.addListener(playerListener)
            editionHooks.onServicePlayerChanged(player)
        }

        Timber.tag("MusicService").d(logMessage)
        syncLocalListeningStatsFromPlayer(player)
        if (isDynamicIslandEnabled && player.isPlaying) {
            startLiveProgressTracker()
        }
        requestWidgetFullUpdate(force = true)
        refreshMediaSessionUi(session)
    }

    private fun prepareReplayGainForTransitionPlayer(player: Player) {
        // Pre-compute ReplayGain for the incoming track while the crossfade is still running.
        // isTransitionRunning() is true here, so applyReplayGain stores the result as
        // pendingReplayGainVolume. onTransitionFinished() applies it cleanly once the fade
        // loop ends, avoiding any volume jump on the incoming track.
        //
        // Also try to set incomingTrackReplayGainVolume immediately from cache so the
        // fade loop can use the correct final volume even before the IO coroutine finishes.
        val incomingItem = player.currentMediaItem
        val cachedVolume = getCachedReplayGainVolume(incomingItem)
        if (cachedVolume != null) {
            engine.incomingTrackReplayGainVolume = cachedVolume
        }
        applyReplayGain(incomingItem)
    }

    private fun syncLocalListeningStatsFromPlayer(
        player: Player = engine.masterPlayer,
        forceNewSession: Boolean = false
    ) {
        val mediaItem = player.currentMediaItem
        val songId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        if (songId == null) {
            if (
                player.mediaItemCount == 0 ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            ) {
                listeningStatsTracker.onPlaybackStopped()
            }
            return
        }

        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val durationMs = player.duration
        val fallbackDurationMs = mediaItem.mediaMetadata.extras
            ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
            ?: 0L

        val title = mediaItem.mediaMetadata.title?.toString()
        val artist = mediaItem.mediaMetadata.artist?.toString()
        val thumbnail = mediaItem.mediaMetadata.artworkUri?.toString()
            ?: mediaItem.mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)

        if (forceNewSession) {
            listeningStatsTracker.onTrackChanged(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying,
                title = title,
                artist = artist,
                thumbnail = thumbnail
            )
        } else {
            listeningStatsTracker.ensureSession(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying,
                title = title,
                artist = artist,
                thumbnail = thumbnail
            )
        }
    }

    override fun onCreate() {
        // --- CRITICAL LIFECYCLE FIX ---
        // Self-start the service to decouple it from MainActivity's bound lifecycle.
        // This guarantees the OS won't instantly destroy it when the app is swiped from recents.
        try {
            startService(Intent(this, MusicService::class.java))
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to self-start service")
        }

        // Media3's Cast SDK callback path (MediaSessionImpl$$ExternalSyntheticLambda →
        // Util.postOrRun → MediaNotificationManager.updateNotificationInternal) calls
        // Service.startForeground() directly, bypassing onUpdateNotification() entirely.
        val existingHandler = Thread.currentThread().uncaughtExceptionHandler
        previousMainThreadExceptionHandler = existingHandler
        Thread.currentThread().setUncaughtExceptionHandler { thread, throwable ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                throwable is ForegroundServiceStartNotAllowedException
            ) {
                Timber.tag(TAG).w(throwable, "Suppressed ForegroundServiceStartNotAllowedException from Media3/Cast internal path")
            } else {
                existingHandler?.uncaughtException(thread, throwable)
            }
        }

        // A MEDIA_BUTTON broadcast starts the 5-second foreground-service timeout
        // BEFORE MusicService is created. Promote to foreground before super.onCreate()
        // — Hilt injection plus MediaLibraryService.onCreate() can otherwise consume
        // most of the budget on a slow cold-start. The temporary notification only uses
        // Context/resources, no injected fields, so it is safe before super.onCreate().
        temporaryForegroundStartedInOnCreate = consumePendingMediaButtonForegroundStart()
        if (temporaryForegroundStartedInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        super.onCreate()
        listeningStatsTracker.initialize(appScope)
        // Ensure engine is ready (re-initialize if service was restarted)
        engine.initialize()
        engine.setOnPlayerAboutToBeReleasedListener { oldPlayer ->
            oldPlayer.removeListener(playerListener)
        }
        userSelectedVolume = engine.masterPlayer.volume.coerceIn(0f, 1f)
        AodScreenOffTrigger.register(this, serviceScope, userPreferencesRepository) { engine.masterPlayer.isPlaying }
        syncLocalListeningStatsFromPlayer(engine.masterPlayer)

        engine.masterPlayer.addListener(playerListener)

        // ArchiveTune Strategy: Force a PARTIAL_WAKE_LOCK so Funtouch OS doesn't sleep the CPU on swipe
        (engine.masterPlayer as? androidx.media3.exoplayer.ExoPlayer)?.setWakeMode(C.WAKE_MODE_LOCAL)

        // Handle player swaps (crossfade) to keep MediaSession in sync
        engine.addPlayerSwapListener(playerSwapListener)
        engine.addTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.addTransitionFinishedListener(transitionFinishedListener)

        editionHooks.onServiceCreate(engine.masterPlayer, this, serviceScope)

        controller.initialize()
        initializeCastWearSync()
        registerHeadsetReconnectMonitor()

        // Restore equalizer state from preferences and only attach audio effects when
        // the user actually has at least one effect enabled for the current session.
        // Audio Lab DSP is managed directly in-process by DualPlayerEngine via AudioLabStore.

        serviceScope.launch {
            userPreferencesRepository.keepPlayingInBackgroundFlow.collect { enabled ->
                keepPlayingInBackground = enabled
            }
        }



        serviceScope.launch {
            userPreferencesRepository.hiFiModeEnabledFlow.collect { enabled ->
                engine.setHiFiMode(enabled)
            }
        }

        serviceScope.launch {
            engine.activeAudioSessionId.collect { sessionId ->
                notifySystemEqualizer(sessionId)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.resumeOnHeadsetReconnectFlow.collect { enabled ->
                resumeOnHeadsetReconnectEnabled = enabled
                if (!enabled) {
                    clearHeadsetReconnectResume()
                }
            }
        }

        serviceScope.launch {
            userPreferencesRepository.persistentShuffleEnabledFlow.collect { enabled ->
                persistentShuffleEnabled = enabled
            }
        }

        // ReplayGain preference collectors
        serviceScope.launch {
            userPreferencesRepository.replayGainEnabledFlow.collect { enabled ->
                replayGainEnabled = enabled
                // Re-apply to current track when toggled
                applyReplayGain(mediaSession?.player?.currentMediaItem)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.replayGainUseAlbumGainFlow.collect { useAlbum ->
                replayGainUseAlbumGain = useAlbum
                // Re-apply to current track when mode changes
                applyReplayGain(mediaSession?.player?.currentMediaItem)
            }
        }

        // Initialize shuffle state from preferences
        serviceScope.launch {
            val persistent = userPreferencesRepository.persistentShuffleEnabledFlow.first()
            if (persistent) {
                isManualShuffleEnabled = userPreferencesRepository.isShuffleOnFlow.first()
                mediaSession?.let { refreshMediaSessionUi(it) }
            }
        }

        serviceScope.launch {
    userPreferencesRepository.dynamicIslandStyleFlow.collect { style ->
        dynamicIslandStyle = style.name
    }
        }

        serviceScope.launch {
            userPreferencesRepository.dynamicIslandEnabledFlow.collect { enabled ->
                isDynamicIslandEnabled = enabled && com.saurav.pixelmusic.utils.AndroidVersionCompat.supportsLiveNotificationOrIsland()
                if (!isDynamicIslandEnabled) {
                    stopLiveProgressTracker()
                } else if (engine.masterPlayer.isPlaying) {
                    startLiveProgressTracker()
                }
            }
        }

        val callback = object : MediaLibrarySession.Callback {

            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                
                val defaultResult = super.onConnect(session, controller)
                val customCommands = listOf(
                    MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER,
                    MusicNotificationProvider.CUSTOM_COMMAND_LIKE,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE,
                    MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE,
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON,
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE,
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
                    MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK,
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER,
                    MusicNotificationProvider.CUSTOM_COMMAND_SKIP_NEXT,
                    MusicNotificationProvider.CUSTOM_COMMAND_SKIP_PREVIOUS,
                    MusicNotificationProvider.CUSTOM_COMMAND_PLAY_PAUSE,
                    MusicNotificationProvider.CUSTOM_COMMAND_GET_PLATFORM_TOKEN,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_AUTO_LYRIC_LINE,
                ).map { SessionCommand(it, Bundle.EMPTY) }

                val sessionCommandsBuilder = SessionCommands.Builder()
                    .addSessionCommands(defaultResult.availableSessionCommands.commands)
                customCommands.forEach { sessionCommandsBuilder.add(it) }
                grantArtworkUriPermissions(
                    controller.packageName,
                    listOfNotNull(session.player.currentMediaItem)
                )

                return MediaSession.ConnectionResult.accept(
                    sessionCommandsBuilder.build(),
                    defaultResult.availablePlayerCommands
                )
            }

            override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
                clearLastBrowsedParent(controller)
                super.onDisconnected(session, controller)
            }

            @Deprecated("Deprecated in Java", ReplaceWith("onPlayerCommandRequest"))
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onPlayerCommandRequest(
                session: MediaSession,
                controllerInfo: MediaSession.ControllerInfo,
                playerCommand: Int
            ): Int {
                when (playerCommand) {
                    Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                        if (this@MusicService.controller.skipToNext()) {
                            return SessionResult.RESULT_INFO_SKIPPED
                        }
                    }
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                        if (this@MusicService.controller.skipToPrevious()) {
                            return SessionResult.RESULT_INFO_SKIPPED
                        }
                    }
                }
                return super.onPlayerCommandRequest(session, controllerInfo, playerCommand)
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                Timber.tag("MusicService")
                    .d("onCustomCommand received: ${customCommand.customAction}")
                when (customCommand.customAction) {
                    MusicNotificationProvider.CUSTOM_COMMAND_SKIP_NEXT -> {
                        if (!this@MusicService.controller.skipToNext()) {
                            session.player.seekToNext()
                        }
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SKIP_PREVIOUS -> {
                        if (!this@MusicService.controller.skipToPrevious()) {
                            session.player.seekToPrevious()
                        }
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_PLAY_PAUSE -> {
                        val activePlayer = session.player
                        if (!activePlayer.isPlaying && !activePlayer.playWhenReady) {
                            engine.ensureFreshStreamIfStaleForPlay(activePlayer)
                            if (activePlayer.playbackState == Player.STATE_IDLE) {
                                activePlayer.prepare()
                            }
                        }
                        if (!this@MusicService.controller.handlePlayPause(activePlayer)) {
                            if (activePlayer.isPlaying) activePlayer.pause() else activePlayer.play()
                        }
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER -> {
                        closeNotificationPlayer()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY -> {
                        val count = args.getInt("count", 1)
                        startCountedPlay(count)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY -> {
                        stopCountedPlay()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION -> {
                        val minutes = args.getInt(
                            MusicNotificationProvider.EXTRA_SLEEP_TIMER_MINUTES,
                            0
                        )
                        setDurationSleepTimer(minutes)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_END_OF_TRACK_ENABLED,
                            true
                        )
                        setEndOfTrackSleepTimer(enabled)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER -> {
                        cancelSleepTimers()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE -> {
                        val enabled = !isManualShuffleEnabled
                        updateManualShuffleState(session, enabled = enabled, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_ON. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = true, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_OFF. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = false, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED,
                            false
                        )
                        updateManualShuffleState(session, enabled = enabled, broadcast = false)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE -> {
                        val currentMode = session.player.repeatMode
                        val newMode = when (currentMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        session.player.repeatMode = newMode
                        refreshMediaSessionUi(session)
                        requestWidgetFullUpdate(force = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_LIKE -> {
                        val songId = session.player.currentMediaItem?.mediaId
                            ?: return@onCustomCommand Futures.immediateFuture(
                                SessionResult(SessionError.ERROR_UNKNOWN)
                            )
                        val targetFavoriteState = !favoriteSongIds.contains(songId)
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = targetFavoriteState
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_FAVORITE_ENABLED,
                            false
                        )
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = enabled
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_GET_PLATFORM_TOKEN -> {
                        val extras = Bundle().apply {
                            putParcelable(
                                MusicNotificationProvider.EXTRA_PLATFORM_TOKEN,
                                session.platformToken
                            )
                        }
                        return Futures.immediateFuture(
                            SessionResult(SessionResult.RESULT_SUCCESS, extras)
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_AUTO_LYRIC_LINE -> {
                        val lyricLine = args.getString(MusicNotificationProvider.EXTRA_LYRIC_LINE)
                        applyAutoLyricLineToCurrentItem(session.player, lyricLine)
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            // --- Android Auto: Media Library Browsing ---

            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val rootExtras = Bundle().apply {
                    putInt(
                        androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                        androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                    putInt(
                        androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                        androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                }
                val rootItem = MediaItem.Builder()
                    .setMediaId(AutoMediaBrowseTree.ROOT_ID)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle("PixelMusic")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(androidx.media3.common.MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .setExtras(rootExtras)
                            .build()
                    )
                    .build()
                return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> {
                return serviceScope.future {
                    try {
                        rememberLastBrowsedParent(browser, parentId)
                        val children = autoMediaBrowseTree.getChildren(parentId, page, pageSize)
                        grantArtworkUriPermissions(browser.packageName, children)
                        LibraryResult.ofItemList(children, params)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetChildren failed for parentId=$parentId")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onGetItem(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                mediaId: String
            ): ListenableFuture<LibraryResult<MediaItem>> {
                return serviceScope.future {
                    try {
                        val item = autoMediaBrowseTree.getItem(mediaId)
                        if (item != null) {
                            grantArtworkUriPermissions(browser.packageName, listOf(item))
                            LibraryResult.ofItem(item, null)
                        } else {
                            LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                        }
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetItem failed for mediaId=$mediaId")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onSearch(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                // Signal that search is supported; results delivered via onGetSearchResult
                return Futures.immediateFuture(LibraryResult.ofVoid())
            }

            override fun onGetSearchResult(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                page: Int,
                pageSize: Int,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> {
                return serviceScope.future {
                    try {
                        val allResults = autoMediaBrowseTree.search(query)
                        val effectivePage = page.coerceAtLeast(0)
                        val effectivePageSize = if (pageSize > 0) pageSize else Int.MAX_VALUE
                        val offset = (effectivePage.toLong() * effectivePageSize.toLong())
                            .coerceAtMost(Int.MAX_VALUE.toLong())
                            .toInt()
                        val pagedResults = allResults
                            .drop(offset)
                            .take(effectivePageSize)

                        grantArtworkUriPermissions(browser.packageName, pagedResults)
                        LibraryResult.ofItemList(pagedResults, params)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetSearchResult failed for query=$query")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                return serviceScope.future {
                    if (mediaItems.size == 1) {
                        resolveShuffledQueueForRequestedItem(mediaItems.first())?.let { queue ->
                            grantArtworkUriPermissions(controller.packageName, queue.mediaItems)
                            return@future queue.mediaItems
                        }
                        resolveContextQueueForRequestedItem(mediaItems.first(), controller)?.let { queue ->
                            grantArtworkUriPermissions(controller.packageName, queue.mediaItems)
                            return@future queue.mediaItems
                        }
                    }
                    resolveMediaItemsByIds(mediaItems).also { resolvedItems ->
                        grantArtworkUriPermissions(
                            controller.packageName,
                            resolvedItems.trustedArtworkGrantItems
                        )
                    }.mediaItems
                }
            }

            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                return serviceScope.future {
                    val snapshot = runCatching {
                        userPreferencesRepository.getPlaybackQueueSnapshotOnce()
                    }.getOrNull()

                    val restoredItems = snapshot?.items
                        ?.mapNotNull(::buildMediaItemFromSnapshot)
                        .orEmpty()

                    if (restoredItems.isNotEmpty()) {
                        val resolvedIndex = when {
                            snapshot!!.currentIndex in restoredItems.indices -> snapshot.currentIndex
                            !snapshot.currentMediaId.isNullOrBlank() -> {
                                restoredItems.indexOfFirst { it.mediaId == snapshot.currentMediaId }
                                    .takeIf { it >= 0 } ?: 0
                            }
                            else -> 0
                        }
                        grantArtworkUriPermissions(controller.packageName, restoredItems)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            restoredItems.toMutableList(),
                            resolvedIndex,
                            snapshot.currentPositionMs.coerceAtLeast(0L)
                        )
                    }

                    val fallbackSongs = runCatching { musicRepository.getRandomSongs(25) }
                        .getOrDefault(emptyList())
                        .map { MediaItemBuilder.buildForExternalController(this@MusicService, it) }
                    grantArtworkUriPermissions(controller.packageName, fallbackSongs)
                    MediaSession.MediaItemsWithStartPosition(fallbackSongs.toMutableList(), 0, 0L)
                }
            }

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                return serviceScope.future {

                    // --- GEMINI / VOICE SEARCH INTERCEPTION ---
                    // Media3 translates voice commands into a dummy MediaItem containing the search query
                    val firstItem = mediaItems.firstOrNull()
                    val searchQuery = firstItem?.requestMetadata?.searchQuery

                    if (searchQuery != null) {
                        Timber.tag(TAG).d("Voice search received: '$searchQuery'")
                        val matchedSongs = autoMediaBrowseTree.searchPlayableForVoice(
                            query = searchQuery,
                            extras = firstItem.requestMetadata.extras
                        )
                        val queueItems = matchedSongs.map { song ->
                            MediaItemBuilder.buildForExternalController(this@MusicService, song)
                        }

                        if (queueItems.isNotEmpty()) {
                            grantArtworkUriPermissions(controller.packageName, queueItems)
                            return@future MediaSession.MediaItemsWithStartPosition(
                                queueItems.toMutableList(),
                                0,
                                startPositionMs
                            )
                        }
                    }
                    // --- END VOICE INTERCEPTION ---

                    val requestedIndex = startIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0))
                    val requestedItem = mediaItems.getOrNull(requestedIndex)

                    val shuffledQueue = requestedItem?.let {
                        resolveShuffledQueueForRequestedItem(it)
                    }
                    if (shuffledQueue != null) {
                        grantArtworkUriPermissions(controller.packageName, shuffledQueue.mediaItems)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            shuffledQueue.mediaItems,
                            shuffledQueue.startIndex,
                            startPositionMs
                        )
                    }

                    val contextQueue = requestedItem?.let {
                        resolveContextQueueForRequestedItem(it, controller)
                    }
                    if (contextQueue != null) {
                        grantArtworkUriPermissions(controller.packageName, contextQueue.mediaItems)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            contextQueue.mediaItems,
                            contextQueue.startIndex,
                            startPositionMs
                        )
                    }

                    val resolvedItems = resolveMediaItemsByIds(mediaItems)
                    grantArtworkUriPermissions(
                        controller.packageName,
                        resolvedItems.trustedArtworkGrantItems
                    )
                    val safeStartIndex = requestedIndex.coerceIn(
                        0,
                        (resolvedItems.mediaItems.size - 1).coerceAtLeast(0)
                    )
                    MediaSession.MediaItemsWithStartPosition(
                        resolvedItems.mediaItems,
                        safeStartIndex,
                        startPositionMs
                    )
                }
            }
        }

        mediaSession = MediaLibrarySession.Builder(this, engine.masterPlayer, callback)
            .setSessionActivity(getOpenAppPendingIntent())
            .setBitmapLoader(CoilBitmapLoader(this, serviceScope))
            .build()

        var lastAutoQueueEnabled: Boolean? = null
        serviceScope.launch {
            editionHooks.observeYoutubeAutoQueueEnabled()
                .distinctUntilChanged()
                .collect { enabled ->
                    val wasDisabled = lastAutoQueueEnabled == false
                    lastAutoQueueEnabled = enabled
                    if (enabled && wasDisabled) {
                        withContext(Dispatchers.Main) {
                            val player = mediaSession?.player
                            if (player != null && player.mediaItemCount > 0) {
                                val currentIndex = player.currentMediaItemIndex
                                val totalCount = player.mediaItemCount
                                if (totalCount > currentIndex + 1) {
                                    player.removeMediaItems(currentIndex + 1, totalCount)
                                }
                            }
                        }
                        editionHooks.resetAndReseedAutoQueue()
                    }
                }
        }

        val localOnlyProvider = LocalOnlyMediaNotificationProvider(this).also {
            it.setSmallIcon(R.drawable.monochrome_player)
        }
        setMediaNotificationProvider(localOnlyProvider)
        snapshotRestoreJob = serviceScope.launch {
            // Restore the last saved queue & position (paused) on cold start without wiping it,
            // so opening the app brings back the last song and widget taps can resume immediately.
            restorePlaybackQueueSnapshotIfNeeded()
            mediaSession?.let { refreshMediaSessionUi(it) }
        }

        serviceScope.launch {
            musicRepository.getFavoriteSongIdsFlow().collect { ids ->
                Timber.tag("MusicService")
                    .d("favoriteSongIdsFlow(Room) collected. New ids size: ${ids.size}")
                val oldIds = favoriteSongIds
                favoriteSongIds = ids
                val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
                if (currentSongId != null) {
                    val wasFavorite = oldIds.contains(currentSongId)
                    val isFavorite = ids.contains(currentSongId)
                    if (wasFavorite != isFavorite) {
                        Timber.tag("MusicService")
                            .d("Favorite status changed for current song. Updating notification.")
                        mediaSession?.let { refreshMediaSessionUi(it) }
                        requestWidgetFullUpdate(force = true)
                    }
                }
            }
        }
    }

    private fun createSleepTimerPendingIntent(): PendingIntent {
        val intent = Intent(this, SleepTimerReceiver::class.java).apply {
            action = ACTION_SLEEP_TIMER_EXPIRED
            setPackage(packageName)
        }
        return PendingIntent.getBroadcast(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelDurationSleepTimerInternal() {
        alarmManager.cancel(createSleepTimerPendingIntent())
    }

    private fun setDurationSleepTimer(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimers()
            return
        }
        endOfTrackTimerSongId = null
        val triggerAtMillis = System.currentTimeMillis() + (minutes * 60_000L)
        val pendingIntent = createSleepTimerPendingIntent()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent,
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent,
                    )
                }
            } else
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
            Timber.tag(TAG).d("Sleep timer set from Wear for %d minutes", minutes)
        } catch (e: SecurityException) {
            Timber.tag(TAG).w(e, "Exact alarm denied; using inexact sleep timer")
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun setEndOfTrackSleepTimer(enabled: Boolean) {
        if (!enabled) {
            endOfTrackTimerSongId = null
            Timber.tag(TAG).d("End-of-track timer disabled from Wear")
            return
        }
        cancelDurationSleepTimerInternal()
        val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
        if (currentSongId.isNullOrBlank()) {
            endOfTrackTimerSongId = null
            Timber.tag(TAG).d("End-of-track timer ignored: no active song")
            return
        }
        endOfTrackTimerSongId = currentSongId
        Timber.tag(TAG).d("End-of-track timer set from Wear for mediaId=%s", currentSongId)
    }

    private fun cancelSleepTimers() {
        cancelDurationSleepTimerInternal()
        endOfTrackTimerSongId = null
        Timber.tag(TAG).d("Sleep timers cancelled from Wear")
    }

    private fun startTemporaryForegroundForCommand() {
        val notification = NotificationCompat.Builder(
            this,
            PixelMusicApplication.NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_processing_action))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(getOpenAppPendingIntent())
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
        // Pass mediaPlayback explicitly. On API 34+ a missing/mismatched type can throw
        // MissingForegroundServiceTypeException; ServiceCompat picks the right overload
        // per API level and matches the manifest-declared foregroundServiceType.
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to promote service to foreground for external command")
        }
    }

    private fun isServiceAlreadyForeground(): Boolean {
        val player = mediaSession?.player ?: return false
        return player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val startedTemporaryForegroundInOnCreate = temporaryForegroundStartedInOnCreate
    temporaryForegroundStartedInOnCreate = false
    val pendingMediaButtonForegroundStart = consumePendingMediaButtonForegroundStart()
    val forcedForegroundStart =
        intent?.getBooleanExtra(EXTRA_FORCE_FOREGROUND_ON_START, false) == true
    val isMediaButtonIntent = intent?.action == Intent.ACTION_MEDIA_BUTTON

    val isAlreadyFg = isServiceAlreadyForeground() // Evaluate once to prevent hijacking

    val needsTemporaryForeground = !isAlreadyFg && (
        forcedForegroundStart ||
            pendingMediaButtonForegroundStart ||
            (isMediaButtonIntent && !startedTemporaryForegroundInOnCreate) ||
            when (intent?.action) {
                PlayerActions.PLAY_PAUSE,
                PlayerActions.NEXT,
                PlayerActions.PREVIOUS,
                PlayerActions.FAVORITE,
                PlayerActions.PLAY_FROM_QUEUE,
                PlayerActions.SHUFFLE,
                PlayerActions.REPEAT,
                ACTION_SLEEP_TIMER_EXPIRED -> true
                else -> false
            }
        )

    if (needsTemporaryForeground && !startedTemporaryForegroundInOnCreate) {
        startTemporaryForegroundForCommand()
    }

    var isRestoringForWidgetAction = false
    intent?.action?.let { action ->
        Timber.tag(TAG).d("onStartCommand widget action: %s", action)
        isPlaybackUnloadInProgress = false

            val player = mediaSession?.player ?: engine.masterPlayer
            when (action) {
                PlayerActions.PLAY_PAUSE -> {
                    if (player.mediaItemCount == 0) {
                        isRestoringForWidgetAction = true
                        pushOptimisticWidgetState { it.copy(isPlaying = true) }
                        restoreAndPlayLastQueueFromWidget(action)
                    } else {
                        val targetPlay = !player.playWhenReady
                        if (targetPlay) {
                            engine.ensureFreshStreamIfStaleForPlay(player)
                            if (player.playbackState == Player.STATE_IDLE) {
                                player.prepare()
                            }
                        }
                        player.playWhenReady = targetPlay
                        pushOptimisticWidgetState { it.copy(isPlaying = targetPlay) }
                        requestWidgetFullUpdate(force = true)
                    }
                }
                PlayerActions.NEXT -> {
                    if (player.mediaItemCount == 0) {
                        isRestoringForWidgetAction = true
                        restoreAndPlayLastQueueFromWidget(action)
                    } else {
                        player.seekToNext()
                        requestWidgetFullUpdate(force = true)
                    }
                }
                PlayerActions.PREVIOUS -> {
                    if (player.mediaItemCount == 0) {
                        isRestoringForWidgetAction = true
                        restoreAndPlayLastQueueFromWidget(action)
                    } else {
                        player.seekToPrevious()
                        requestWidgetFullUpdate(force = true)
                    }
                }
                PlayerActions.FAVORITE -> {
                    val songId = player.currentMediaItem?.mediaId
                    if (songId.isNullOrBlank()) {
                        isRestoringForWidgetAction = true
                        pushOptimisticWidgetState { it.copy(isFavorite = !it.isFavorite) }
                        restoreAndPlayLastQueueFromWidget(action)
                    } else {
                        val optimisticFavorite = !favoriteSongIds.contains(songId)
                        pushOptimisticWidgetState { it.copy(isFavorite = optimisticFavorite) }
                        isRestoringForWidgetAction = true
                        serviceScope.launch {
                            val updatedFavorite = musicRepository.toggleFavoriteStatus(songId)
                            favoriteSongIds = if (updatedFavorite) {
                                favoriteSongIds + songId
                            } else {
                                favoriteSongIds - songId
                            }
                            mediaSession?.let { refreshMediaSessionUi(it) }
                            requestWidgetFullUpdate(force = true)
                        }
                    }
                }
                PlayerActions.PLAY_FROM_QUEUE -> {
                    val songId = intent.getLongExtra("song_id", -1L)
                    if (songId != -1L) {
                        if (player.mediaItemCount == 0) {
                            isRestoringForWidgetAction = true
                            restoreAndPlayLastQueueFromWidget(action, targetSongId = songId)
                        } else {
                            val timeline = player.currentTimeline
                            if (!timeline.isEmpty) {
                                val window = Timeline.Window()
                                for (i in 0 until timeline.windowCount) {
                                    timeline.getWindow(i, window)
                                    if (window.mediaItem.mediaId.toLongOrNull() == songId) {
                                        player.seekTo(i, C.TIME_UNSET)
                                        player.prepare()
                                        player.play()
                                        requestWidgetFullUpdate(force = true)
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
                PlayerActions.SHUFFLE -> {
                    if (player.mediaItemCount == 0) {
                        isRestoringForWidgetAction = true
                        pushOptimisticWidgetState { it.copy(isShuffleEnabled = !it.isShuffleEnabled) }
                        restoreAndPlayLastQueueFromWidget(action)
                    } else {
                        val newState = !isManualShuffleEnabled
                        pushOptimisticWidgetState { it.copy(isShuffleEnabled = newState) }
                        mediaSession?.let { session ->
                            updateManualShuffleState(session, enabled = newState, broadcast = true)
                        } ?: run {
                            isManualShuffleEnabled = newState
                            requestWidgetFullUpdate(force = true)
                        }
                    }
                }
                PlayerActions.REPEAT -> {
                    if (player.mediaItemCount == 0) {
                        isRestoringForWidgetAction = true
                        pushOptimisticWidgetState { current ->
                            val nextMode = when (current.repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                                Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                                else -> Player.REPEAT_MODE_OFF
                            }
                            current.copy(repeatMode = nextMode)
                        }
                        restoreAndPlayLastQueueFromWidget(action)
                    } else {
                        val newMode = when (player.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        player.repeatMode = newMode
                        pushOptimisticWidgetState { it.copy(repeatMode = newMode) }
                        requestWidgetFullUpdate(force = true)
                    }
                }
                ACTION_SLEEP_TIMER_EXPIRED -> {
                    Timber.tag(TAG).d("Sleep timer expired action received. Pausing player.")
                    cancelDurationSleepTimerInternal()
                    player.pause()
                }
            }
        }
        val startCommandResult = super.onStartCommand(intent, flags, startId)
        if (needsTemporaryForeground || startedTemporaryForegroundInOnCreate) {
            val player = mediaSession?.player
            val hasQueueItems = (player?.mediaItemCount ?: 0) > 0
            val isActivelyPlaying = player?.let {
                it.playWhenReady &&
                    it.playbackState != Player.STATE_IDLE &&
                    it.playbackState != Player.STATE_ENDED
            } == true
            // If playback isn't starting and no async widget restore is pending, clear the
            // temporary "Processing playback action..." foreground notification so it never sticks.
            if (!isActivelyPlaying && !isRestoringForWidgetAction) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (!hasQueueItems) {
                    stopSelfResult(startId)
                }
            }
        }
        return startCommandResult
    }



    private val playerListener = object : Player.Listener {
        override fun onVolumeChanged(volume: Float) {
            if (engine.isTransitionRunning() || controller.isFadeRunning()) return
            val expectedVolume = expectedReplayGainVolume
            if (expectedVolume != null && abs(expectedVolume - volume) < 0.001f) {
                expectedReplayGainVolume = null
                return
            }
            expectedReplayGainVolume = null
            if (volume > 0.01f) {
                userSelectedVolume = volume.coerceIn(0f, 1f)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = mediaSession?.player ?: engine.masterPlayer
            Timber.tag(TAG).d("onIsPlayingChanged: $isPlaying. Duration: ${player.duration}, Seekable: ${player.isCurrentMediaItemSeekable}")
            syncLocalListeningStatsFromPlayer(player)
            
            val durationMs = if (player.duration != androidx.media3.common.C.TIME_UNSET && player.duration > 0) {
                player.duration
            } else {
                player.currentMediaItem?.mediaMetadata?.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L) ?: 0L
            }
            editionHooks.onServicePlayerStateChanged(isPlaying, player.currentMediaItem, durationMs)
            
            if (isPlaying) {
                // Start Island progress bar if enabled
                if (isDynamicIslandEnabled) {
                    startLiveProgressTracker()
                }
            } else {
                // Instantly dismiss Island pill on pause
                stopLiveProgressTracker()
            }

            // Re-apply the last known RG volume immediately when resuming playback.
            // After a pause, ExoPlayer may reset the audio track volume internally,
            // causing a brief full-volume spike before the IO coroutine finishes.
            if (isPlaying && !engine.isTransitionRunning()) {
                lastAppliedReplayGainVolume?.let { setPlayerVolume(player, it) }
            }
            // Push state immediately so the watch can foreground PixelMusic before
            // system media surfaces take over.
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            when {
                playWhenReady -> clearHeadsetReconnectResume()
                !resumeOnHeadsetReconnectEnabled -> clearHeadsetReconnectResume()
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                    shouldResumeAfterHeadsetReconnect = true
                    lastNoisyPauseRealtimeMs = SystemClock.elapsedRealtime()
                    Timber.tag(TAG).d("Marked playback for headset reconnect resume")
                }
                else -> clearHeadsetReconnectResume()
            }
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val canSeek = availableCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            val player = engine.masterPlayer
            Timber.tag(TAG).w("onAvailableCommandsChanged. Can Seek Command? $canSeek. IsSeekable? ${player.isCurrentMediaItemSeekable}. Duration: ${player.duration}")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            Timber.tag(TAG).d("Playback state changed: $playbackState")
            val player = mediaSession?.player ?: engine.masterPlayer
            if (playbackState == Player.STATE_ENDED) {
                listeningStatsTracker.finalizeCurrentSession()
                val mediaItem = player.currentMediaItem

                endOfTrackTimerSongId = null
                stopLiveProgressTracker()
                
                editionHooks.onServicePlayerStateChanged(false, mediaItem, 0)
            } else {
                syncLocalListeningStatsFromPlayer(player)
                
                val durationMs = if (player.duration != androidx.media3.common.C.TIME_UNSET && player.duration > 0) {
                    player.duration
                } else {
                    player.currentMediaItem?.mediaMetadata?.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L) ?: 0L
                }
                editionHooks.onServicePlayerStateChanged(player.isPlaying, player.currentMediaItem, durationMs)
            }
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist(immediate = playbackState == Player.STATE_IDLE)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            requestWidgetFullUpdate(force = true)
            schedulePlaybackSnapshotPersist(immediate = timeline.isEmpty)
            // Pre-fetch RG for the next track so the cache is warm before playback starts
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { prefetchReplayGain(player.getMediaItemAt(nextIndex)) }
            }
            val activePlayer = mediaSession?.player ?: engine.masterPlayer
            if (activePlayer.shuffleModeEnabled && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                applyCurrentFirstShuffleOrder()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                // Instantly update progress bar when user seeks
                if (engine.masterPlayer.isPlaying && isDynamicIslandEnabled) {
                    triggerLiveProgressTrackerUpdate()
                }
            }

            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                reason == Player.DISCONTINUITY_REASON_SEEK
            ) {
                val currentItem = mediaSession?.player?.currentMediaItem
                val oldMediaId = oldPosition.mediaItem?.mediaId
                val newMediaId = newPosition.mediaItem?.mediaId
                if (oldMediaId != null && oldMediaId == newMediaId) {
                    // Same track (e.g. repeat, seek) — no IO needed, apply last known RG volume
                    // immediately to avoid a spike while the coroutine reads tags again.
                    lastAppliedReplayGainVolume?.let {
                        if (!engine.isTransitionRunning()) setPlayerVolume(engine.masterPlayer, it)
                    }
                } else {
                    // Different track — full recompute needed
                    applyReplayGain(currentItem)
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = mediaSession?.player ?: engine.masterPlayer
            syncLocalListeningStatsFromPlayer(player, forceNewSession = true)
            grantArtworkPermissionsForCurrentSong(mediaItem)

            val currentSessionId = engine.activeAudioSessionId.value
            notifySystemEqualizer(currentSessionId)
            
            val durationMs = if (player.duration != androidx.media3.common.C.TIME_UNSET && player.duration > 0) {
                player.duration
            } else {
                mediaItem?.mediaMetadata?.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L) ?: 0L
            }
            editionHooks.onServicePlayerStateChanged(player.isPlaying, mediaItem, durationMs)
            
            // Immediately update Island with new song title/art
            if (player.isPlaying && isDynamicIslandEnabled) {
                triggerLiveProgressTrackerUpdate()
            }

            val eotTargetSongId = endOfTrackTimerSongId
            if (!eotTargetSongId.isNullOrBlank()) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    val previousSongId = engine.masterPlayer.run {
                        if (previousMediaItemIndex != C.INDEX_UNSET) {
                            runCatching { getMediaItemAt(previousMediaItemIndex).mediaId }.getOrNull()
                        } else {
                            null
                        }
                    }
                    if (previousSongId == eotTargetSongId) {
                        endOfTrackTimerSongId = null
                        engine.masterPlayer.seekTo(0L)
                        engine.masterPlayer.pause()
                        Timber.tag(TAG).d("Paused playback at end of track from Wear timer")
                    }
                } else if (mediaItem?.mediaId != eotTargetSongId) {
                    endOfTrackTimerSongId = null
                    Timber.tag(TAG).d("Cleared end-of-track timer after manual track change")
                }
            }
            applyReplayGain(mediaSession?.player?.currentMediaItem)
            // Pre-fetch RG for the track after this one so it's cached when needed
            val nextIndex = engine.masterPlayer.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { prefetchReplayGain(engine.masterPlayer.getMediaItemAt(nextIndex)) }
            }
            // BUG 3 FIX: Force an immediate widget update (not debounced) on track transition
            // so album art and song info appear without the 300-800ms blank period.
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            // Some devices/apps deliver title/artist/art after transition callback.
            // Force an immediate publish for real-time watch metadata.
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUiWithFollowUp(it) }
            grantArtworkPermissionsForCurrentSong()
            // Only recompute RG if the track actually changed — onMediaMetadataChanged
            // also fires on queue edits (add/remove) without a track change, which would
            // launch a redundant IO coroutine and cause a brief volume spike.
            val currentMediaId = mediaSession?.player?.currentMediaItem?.mediaId
            if (currentMediaId != null && currentMediaId != lastReplayGainMediaId) {
                applyReplayGain(mediaSession?.player?.currentMediaItem)
            } else if (currentMediaId != null) {
                lastAppliedReplayGainVolume?.let {
                    if (!engine.isTransitionRunning()) setPlayerVolume(engine.masterPlayer, it)
                }
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            Timber.tag("MusicService")
                .d("playerListener.onShuffleModeEnabledChanged: $shuffleModeEnabled")
            clearLastShuffleTimelineCache()
            if (shuffleModeEnabled) {
                applyCurrentFirstShuffleOrder()
            }
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }



        override fun onRepeatModeChanged(repeatMode: Int) {
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayerError(error: PlaybackException) {
            Timber.tag(TAG).e(error, "Error en el reproductor: ")
        }
    }

    /**
     * Applies ReplayGain volume normalization to the current track.
     * Reads RG tags from the file and adjusts player.volume accordingly.
     */
    private fun applyReplayGain(mediaItem: MediaItem?) {
        replayGainJob?.cancel()
        replayGainRequestToken += 1
        val requestToken = replayGainRequestToken

        if (mediaItem == null) {
            return
        }

        if (!replayGainEnabled) {
            pendingReplayGainVolume = null
            if (!engine.isTransitionRunning()) {
                val vol = if (userSelectedVolume > 0.01f) userSelectedVolume else 1f
                setPlayerVolume(engine.masterPlayer, vol)
            }
            return
        }

        val mediaId = mediaItem.mediaId
        val filePath = mediaItem.mediaMetadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH)

        if (filePath.isNullOrBlank()) {
            Timber.tag(TAG).d("ReplayGain: No file path for track, keeping user-selected volume")
            if (!engine.isTransitionRunning()) {
                val vol = if (userSelectedVolume > 0.01f) userSelectedVolume else 1f
                setPlayerVolume(engine.masterPlayer, vol)
            }
            return
        }

        val useAlbumGain = replayGainUseAlbumGain

        // Apply the last known RG volume immediately so there is no full-volume spike
        // while the IO coroutine reads the tags for the new track.
        if (!engine.isTransitionRunning()) {
            lastAppliedReplayGainVolume?.let { setPlayerVolume(engine.masterPlayer, it) }
        }

        // Read ReplayGain tags on IO thread to avoid blocking main
        replayGainJob = serviceScope.launch {
            val rgValues = withContext(Dispatchers.IO) {
                replayGainManager.readReplayGain(filePath)
            }

            if (requestToken != replayGainRequestToken) {
                return@launch
            }

            val currentMediaId = mediaSession?.player?.currentMediaItem?.mediaId
            if (currentMediaId != mediaId) {
                Timber.tag(TAG).d("ReplayGain: Ignoring stale result for mediaId=%s", mediaId)
                return@launch
            }

            val volume = replayGainManager.getVolumeMultiplier(
                rgValues,
                useAlbumGain = useAlbumGain
            )

            if (engine.isTransitionRunning()) {
                // Store for application after transition completes.
                // Also pass to engine so the crossfade loop ends at the correct RG
                // volume instead of hard-coding 1f, preventing the audible jump.
                pendingReplayGainVolume = volume
                engine.incomingTrackReplayGainVolume = volume
                Timber.tag(TAG).d("ReplayGain: Stored pending volume=%.2f for %s (transition running)",
                    volume, mediaItem.mediaMetadata.title
                )
            } else {
                pendingReplayGainVolume = null
                engine.incomingTrackReplayGainVolume = null
                lastAppliedReplayGainVolume = volume
                lastReplayGainMediaId = mediaId
                setPlayerVolume(engine.masterPlayer, volume)
                Timber.tag(TAG).d("ReplayGain: Applied volume=%.2f for %s",
                    volume, mediaItem.mediaMetadata.title
                )
            }
        }
    }

    /**
     * Returns the cached ReplayGain volume for a media item if already computed, or null.
     * Does NOT trigger an IO read — only reads from the in-memory cache.
     */
    private fun getCachedReplayGainVolume(mediaItem: MediaItem?): Float? {
        if (!replayGainEnabled || mediaItem == null) return null
        val filePath = mediaItem.mediaMetadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH) ?: return null
        if (filePath.isBlank()) return null
        val cached = replayGainManager.getCachedReplayGain(filePath) ?: return null
        return replayGainManager.getVolumeMultiplier(cached, useAlbumGain = replayGainUseAlbumGain)
    }

    /**
     * Pre-fetches ReplayGain tags for a media item into the cache without applying the volume.
     * Called on queue changes and track transitions so the cache is warm by the time
     * applyReplayGain() runs, avoiding the 1-2s JNI read delay on playback start.
     */
    private fun prefetchReplayGain(mediaItem: MediaItem?) {
        if (!replayGainEnabled || mediaItem == null) return
        val filePath = mediaItem.mediaMetadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH) ?: return
        if (filePath.isBlank()) return
        serviceScope.launch(Dispatchers.IO) {
            replayGainManager.readReplayGain(filePath)
        }
    }

    private fun setPlayerVolume(player: Player, volume: Float) {
        val clampedVolume = volume.coerceIn(0f, 1f)
        expectedReplayGainVolume = clampedVolume
        player.volume = clampedVolume
    }

    private fun onTransitionFinished() {
        val player = engine.masterPlayer
        val pending = pendingReplayGainVolume
        pendingReplayGainVolume = null

        if (!replayGainEnabled) {
            setPlayerVolume(player, userSelectedVolume)
            Timber.tag(TAG).d("ReplayGain: Transition finished, RG disabled — restored userSelectedVolume=%.2f", userSelectedVolume)
            return
        }

        if (pending != null) {
            // The crossfade loop ramps to this value; apply it now as the stable post-fade volume.
            // Also update lastAppliedReplayGainVolume so any subsequent onPositionDiscontinuity
            // (REASON_AUTO_TRANSITION fires right after crossfade ends) uses this value
            // immediately instead of launching a new IO coroutine and causing a spike.
            lastAppliedReplayGainVolume = pending
            setPlayerVolume(player, pending)
            Timber.tag(TAG).d("ReplayGain: Transition finished, applied pending volume=%.2f", pending)
        } else {
            // No pending volume was computed during transition, trigger full computation
            applyReplayGain(mediaSession?.player?.currentMediaItem)
            Timber.tag(TAG).d("ReplayGain: Transition finished, no pending volume — triggering full recomputation")
        }
    }

    private fun initializeCastWearSync() {
        val sessionManager = runCatching {
            CastContext.getSharedInstance(this).sessionManager
        }.getOrElse { error ->
            Timber.tag(TAG).w(error, "CastContext unavailable; skipping cast wear sync setup")
            return
        }
        castSessionManager = sessionManager

        val remoteCallback = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                syncCastListeningStatsFromRemote()
                requestWidgetFullUpdate(force = false)
                (mediaSession?.player as? CastMediaSessionPlayer)?.notifyStateChanged()
            }

            override fun onMetadataUpdated() {
                syncCastListeningStatsFromRemote()
                requestWidgetFullUpdate(force = false)
                (mediaSession?.player as? CastMediaSessionPlayer)?.notifyStateChanged()
            }

            override fun onQueueStatusUpdated() {
                syncCastListeningStatsFromRemote()
                requestWidgetFullUpdate(force = false)
                (mediaSession?.player as? CastMediaSessionPlayer)?.notifyStateChanged()
            }

            override fun onPreloadStatusUpdated() {
                requestWidgetFullUpdate(force = false)
                (mediaSession?.player as? CastMediaSessionPlayer)?.notifyStateChanged()
            }
        }
        castRemoteClientCallback = remoteCallback

        val sessionListener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, sessionId: String) {
                attachCastRemoteClient(session)
            }

            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
                attachCastRemoteClient(session)
            }

            override fun onSessionEnded(session: CastSession, error: Int) {
                if (observedCastSession === session) {
                    attachCastRemoteClient(null)
                } else {
                    requestWidgetFullUpdate(force = true)
                }
            }

            override fun onSessionStarting(session: CastSession) = Unit
            override fun onSessionStartFailed(session: CastSession, error: Int) = requestWidgetFullUpdate(force = true)
            override fun onSessionEnding(session: CastSession) = Unit
            override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
            override fun onSessionResumeFailed(session: CastSession, error: Int) = requestWidgetFullUpdate(force = true)
            override fun onSessionSuspended(session: CastSession, reason: Int) = requestWidgetFullUpdate(force = true)
        }
        castSessionManagerListener = sessionListener
        runCatching {
            sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to register Cast session listener")
        }

        attachCastRemoteClient(sessionManager.currentCastSession)
    }

    private fun attachCastRemoteClient(session: CastSession?) {
        if (observedCastSession === session) return

        observedCastSession?.remoteMediaClient?.let { oldClient ->
            castRemoteClientCallback?.let { callback ->
                runCatching { oldClient.unregisterCallback(callback) }
            }
        }

        observedCastSession = session
        if (session != null) {
            val castPlayer = CastMediaSessionPlayer(engine.masterPlayer)
            publishMediaSessionPlayer(castPlayer, "Casting active")

            session.remoteMediaClient?.let { remoteClient ->
                castRemoteClientCallback?.let { callback ->
                    runCatching { remoteClient.registerCallback(callback) }
                }
                remoteClient.requestStatus()
                syncCastListeningStatsFromRemote()
            } ?: run {
                activeCastStatsOccurrenceId = null
                listeningStatsTracker.onPlaybackStopped()
            }
        } else {
            publishMediaSessionPlayer(engine.masterPlayer, "Casting stopped")
            activeCastStatsOccurrenceId = null
            listeningStatsTracker.onPlaybackStopped()
        }
        requestWidgetFullUpdate(force = true)
    }

    private inner class CastMediaSessionPlayer(
        localPlayer: Player
    ) : ForwardingPlayer(localPlayer) {

        // Stable singleton sentinels so that getIndexOfPeriod/getUidOfPeriod work
        // correctly across repeated Timeline instances. Using `Any()` per-call breaks
        // equality checks inside Media3 because each construction yields a new object.
        private val windowUid = Any()
        private val periodUid = Any()

        private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()

        // Track last-notified state to avoid firing expensive transition callbacks on every
        // Cast status poll (every ~1 s) when only position changed.
        private var lastNotifiedMediaId: String? = null
        private var lastNotifiedIsPlaying: Boolean? = null

        override fun addListener(listener: Player.Listener) {
            super.addListener(listener)
            listeners.add(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            super.removeListener(listener)
            listeners.remove(listener)
        }

        fun notifyStateChanged() {
            val currentItem = getCurrentMediaItem()
            val isPlaying = isPlaying()
            val playbackState = getPlaybackState()

            val mediaIdChanged = currentItem?.mediaId != lastNotifiedMediaId
            val playingChanged = isPlaying != lastNotifiedIsPlaying

            if (!mediaIdChanged && !playingChanged) {
                // Only position/buffering changed — nothing worth re-notifying listeners about.
                return
            }

            lastNotifiedMediaId = currentItem?.mediaId
            lastNotifiedIsPlaying = isPlaying

            val timeline = getCurrentTimeline()
            listeners.forEach { listener ->
                runCatching {
                    if (mediaIdChanged) {
                        listener.onMediaItemTransition(
                            currentItem,
                            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
                        )
                        listener.onTimelineChanged(
                            timeline,
                            Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED
                        )
                    }
                    if (playingChanged) {
                        listener.onIsPlayingChanged(isPlaying)
                        listener.onPlaybackStateChanged(playbackState)
                    }
                }
            }
        }

        override fun getCurrentMediaItem(): MediaItem? {
            val remote = resolveCastRemoteSnapshot() ?: return null
            val metadata = MediaMetadata.Builder()
                .setTitle(remote.title)
                .setArtist(remote.artist)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setArtworkUri(remote.artworkUri)
                .build()
            return MediaItem.Builder()
                .setMediaId(remote.songId ?: "")
                .setMediaMetadata(metadata)
                .build()
        }

        override fun getPlayWhenReady(): Boolean {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return remoteSnapshot?.isPlaying ?: false
        }

        override fun isPlaying(): Boolean {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return remoteSnapshot?.isPlaying ?: false
        }

        override fun getPlaybackState(): Int {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return if (remoteSnapshot != null) Player.STATE_READY else Player.STATE_IDLE
        }

        override fun getCurrentPosition(): Long {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return remoteSnapshot?.currentPositionMs ?: 0L
        }

        override fun getDuration(): Long {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return remoteSnapshot?.totalDurationMs ?: 0L
        }

        override fun getBufferedPosition(): Long {
            return getCurrentPosition()
        }

        override fun getBufferedPercentage(): Int {
            return 100
        }

        override fun getRepeatMode(): Int {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return remoteSnapshot?.repeatMode ?: Player.REPEAT_MODE_OFF
        }

        override fun getShuffleModeEnabled(): Boolean {
            val remoteSnapshot = resolveCastRemoteSnapshot()
            return remoteSnapshot?.isShuffleEnabled ?: false
        }

        override fun getCurrentTimeline(): Timeline {
            val item = getCurrentMediaItem() ?: return Timeline.EMPTY
            val durationUs = getDuration() * 1000L
            // Stable uid references are captured from the instance fields above.
            val capturedWindowUid = windowUid
            val capturedPeriodUid = periodUid
            return object : Timeline() {
                override fun getWindowCount(): Int = 1
                override fun getPeriodCount(): Int = 1
                override fun getWindow(
                    windowIndex: Int,
                    window: Window,
                    defaultPositionProjectionUs: Long
                ): Window {
                    window.set(
                        capturedWindowUid,
                        item,
                        null,
                        C.TIME_UNSET,
                        C.TIME_UNSET,
                        C.TIME_UNSET,
                        true,
                        false,
                        null,
                        0,
                        durationUs,
                        0,
                        0,
                        0
                    )
                    return window
                }
                override fun getPeriod(
                    periodIndex: Int,
                    period: Period,
                    setIds: Boolean
                ): Period {
                    period.set(
                        if (setIds) capturedPeriodUid else null,
                        if (setIds) capturedWindowUid else null,
                        0,
                        durationUs,
                        0
                    )
                    return period
                }
                override fun getIndexOfPeriod(uid: Any): Int =
                    if (uid === capturedPeriodUid) 0 else C.INDEX_UNSET
                override fun getUidOfPeriod(periodIndex: Int): Any = capturedPeriodUid
            }
        }

        override fun pause() {
            observedCastSession?.remoteMediaClient?.pause()
        }

        override fun play() {
            observedCastSession?.remoteMediaClient?.play()
        }

        @Suppress("DEPRECATION")
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            observedCastSession?.remoteMediaClient?.seek(positionMs)
        }

        @Suppress("DEPRECATION")
        override fun seekTo(positionMs: Long) {
            observedCastSession?.remoteMediaClient?.seek(positionMs)
        }

        override fun stop() {
            observedCastSession?.remoteMediaClient?.stop()
        }

        override fun seekToNext() {
            observedCastSession?.remoteMediaClient?.queueNext(null)
        }

        override fun seekToPrevious() {
            observedCastSession?.remoteMediaClient?.queuePrev(null)
        }
    }

    private fun stopCastWearSync() {
        observedCastSession?.remoteMediaClient?.let { remoteClient ->
            castRemoteClientCallback?.let { callback ->
                runCatching { remoteClient.unregisterCallback(callback) }
            }
        }
        observedCastSession = null

        val listener = castSessionManagerListener
        val manager = castSessionManager
        if (listener != null && manager != null) {
            runCatching { manager.removeSessionManagerListener(listener, CastSession::class.java) }
                .onFailure { e ->
                    Timber.tag(TAG).w(e, "Failed to remove Cast session listener")
                }
        }
        castSessionManagerListener = null
        castRemoteClientCallback = null
        castSessionManager = null
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val allowBackground = keepPlayingInBackground
        
        // Universal check for intent to play
        val isIntentionalPlayback = player?.playWhenReady == true && 
                                    player.playbackState != Player.STATE_IDLE && 
                                    player.playbackState != Player.STATE_ENDED

        if (!allowBackground || !isIntentionalPlayback) {
            // Player is genuinely paused, empty, or user disabled background play: shut it down,
            // but preserve the last queue/position snapshot so a widget tap can resume it later.
            stopPlaybackAndUnload(
                reason = if (!allowBackground) "task_removed_background_disabled" else "task_removed_not_playing",
                preservePlaybackSnapshot = true
            )
        } else {
            // Safety measure: Immediately save the queue and position to disk
            schedulePlaybackSnapshotPersist(immediate = true)
        }
        
        // CRITICAL FIX: We MUST unconditionally pass this to the superclass. 
        // Swallowing this call causes fatal OS desynchronization with Media3.
        super.onTaskRemoved(rootIntent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onDestroy() {
        com.saurav.pixelmusic.data.service.wallpaper.MusicLiveWallpaperStateHolder.markPlaybackStopped(this)
        AodScreenOffTrigger.unregister(this)
        listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)
        stopLiveProgressTracker()
        playbackSnapshotPersistJob?.cancel()
        if (!isPlaybackUnloadInProgress && engine.masterPlayer.mediaItemCount > 0) {
            persistPlaybackSnapshotBlocking()
        }
        mediaSessionButtonRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob?.cancel()
        followUpWidgetUpdateJob?.cancel()
        debouncedWidgetUpdateJob?.cancel()
        stopCastWearSync()
        unregisterHeadsetReconnectMonitor()
        replayGainJob?.cancel()
        editionHooks.onServiceDestroy(engine.masterPlayer)

        engine.removePlayerSwapListener(playerSwapListener)
        engine.removeTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.removeTransitionFinishedListener(transitionFinishedListener)
        mediaSession?.player?.removeListener(playerListener)
        engine.masterPlayer.removeListener(playerListener)

        mediaSession?.run {
            release()
            mediaSession = null
        }
        externalAudioEffectSession.close()
        engine.setOnPlayerAboutToBeReleasedListener {}
        engine.release()
        controller.release()
        serviceScope.cancel()
        Thread.currentThread().setUncaughtExceptionHandler(previousMainThreadExceptionHandler)
        previousMainThreadExceptionHandler = null
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Release in-process bitmap caches when the system signals memory pressure.
        // MusicService holds up to ~220 KB in cachedWidgetArtBytes and another copy
        // inside lastWidgetPlayerInfo.albumArtBitmapData. Under moderate-to-critical
        // pressure these are safe to drop — the next widget update cycle will reload them.
        //
        // Raw int value used instead of deprecated ComponentCallbacks2 constant:
        //   TRIM_MEMORY_RUNNING_LOW = 10
        // This single threshold covers all higher-severity levels too
        // (TRIM_MEMORY_BACKGROUND = 40, TRIM_MEMORY_COMPLETE = 80, etc.).
        if (level >= 10 /* TRIM_MEMORY_RUNNING_LOW */) {
            Timber.tag(TAG).d("onTrimMemory(level=%d): releasing widget bitmap caches", level)
            invalidateCachedWidgetArtwork()
            // Drop the stale PlayerInfo copy so its embedded ByteArray is GC-eligible.
            // The next processWidgetUpdateInternal() call will rebuild it from scratch.
            lastWidgetPlayerInfo = null
        }
    }

    private fun registerHeadsetReconnectMonitor() {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!addedDevices.any(::isReconnectableHeadsetOutput)) return
                maybeResumeAfterHeadsetReconnect()
            }
        }

        audioManager.registerAudioDeviceCallback(callback, null)
        headsetReconnectCallback = callback
    }

    private fun unregisterHeadsetReconnectMonitor() {
        headsetReconnectCallback?.let { callback ->
            runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        }
        headsetReconnectCallback = null
        clearHeadsetReconnectResume()
    }

    private fun maybeResumeAfterHeadsetReconnect() {
        if (!resumeOnHeadsetReconnectEnabled || !shouldResumeAfterHeadsetReconnect) return

        val elapsedSinceNoisyPause = SystemClock.elapsedRealtime() - lastNoisyPauseRealtimeMs
        if (elapsedSinceNoisyPause > HEADSET_RECONNECT_RESUME_WINDOW_MS) {
            clearHeadsetReconnectResume()
            return
        }

        if (!hasReconnectableHeadsetOutput()) {
            return
        }

        val player = engine.masterPlayer
        if (
            player.currentMediaItem == null ||
            player.playWhenReady ||
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED
        ) {
            clearHeadsetReconnectResume()
            return
        }

        Timber.tag(TAG).d("Resuming playback after headset reconnect")
        clearHeadsetReconnectResume()
        player.play()
    }

    private fun hasReconnectableHeadsetOutput(): Boolean {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any(::isReconnectableHeadsetOutput)
    }

    private fun isReconnectableHeadsetOutput(device: AudioDeviceInfo): Boolean {
        return when (device.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
            else -> false
        }
    }

    private fun clearHeadsetReconnectResume() {
        shouldResumeAfterHeadsetReconnect = false
        lastNoisyPauseRealtimeMs = 0L
    }

    private fun schedulePlaybackSnapshotPersist(immediate: Boolean = false) {
        if (isPlaybackUnloadInProgress) {
            return
        }
        playbackSnapshotPersistJob?.cancel()
        playbackSnapshotPersistJob = serviceScope.launch {
            if (!immediate) {
                delay(PLAYBACK_SNAPSHOT_DEBOUNCE_MS)
            }
            persistPlaybackSnapshot()
        }
    }

    private suspend fun persistPlaybackSnapshot(playWhenReadyOverride: Boolean? = null) {
        if (isRestoringPlaybackSnapshot) return
        val snapshot = capturePlaybackSnapshot(playWhenReadyOverride) ?: return
        runCatching {
            userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
        }.onFailure { e ->
            if (e !is kotlinx.coroutines.CancellationException) {
                Timber.tag(TAG).w(e, "Failed to persist playback snapshot")
            }
        }
    }

    private suspend fun capturePlaybackSnapshot(playWhenReadyOverride: Boolean? = null): PlaybackQueueSnapshot? =
        withContext(Dispatchers.Main.immediate) {
            capturePlaybackSnapshotFromPlayer(playWhenReadyOverride)
        }

    private fun capturePlaybackSnapshotFromPlayer(
        playWhenReadyOverride: Boolean? = null
    ): PlaybackQueueSnapshot? {
        val player = engine.masterPlayer
        val mediaItemCount = player.mediaItemCount
        if (mediaItemCount <= 0) {
            return null
        }

        val snapshotItems = ArrayList<PlaybackQueueItemSnapshot>(mediaItemCount)
        for (index in 0 until mediaItemCount) {
            val mediaItem = player.getMediaItemAt(index)
            val metadata = mediaItem.mediaMetadata
            val uri = canonicalizeSnapshotUri(mediaItem)

            if (mediaItem.mediaId.isBlank() || uri.isNullOrBlank()) {
                continue
            }

            val durationMs = metadata.extras
                ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
                ?.takeIf { it > 0L }

            snapshotItems.add(
                PlaybackQueueItemSnapshot(
                    mediaId = mediaItem.mediaId,
                    uri = uri,
                    title = metadata.title?.toString(),
                    artist = metadata.artist?.toString(),
                    albumTitle = metadata.albumTitle?.toString(),
                    artworkUri = resolveStoredArtworkUriString(metadata),
                    durationMs = durationMs,
                )
            )
        }

        if (snapshotItems.isEmpty()) {
            return null
        }

        val currentMediaId = player.currentMediaItem?.mediaId
        val indexFromMediaId = currentMediaId
            ?.let { id -> snapshotItems.indexOfFirst { it.mediaId == id } }
            ?.takeIf { it >= 0 }

        val safeCurrentIndex = when {
            indexFromMediaId != null -> indexFromMediaId
            player.currentMediaItemIndex in snapshotItems.indices -> player.currentMediaItemIndex
            else -> 0
        }

        val safeRepeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF,
            Player.REPEAT_MODE_ONE,
            Player.REPEAT_MODE_ALL -> player.repeatMode
            else -> Player.REPEAT_MODE_OFF
        }

        return PlaybackQueueSnapshot(
            items = snapshotItems,
            currentMediaId = currentMediaId,
            currentIndex = safeCurrentIndex,
            currentPositionMs = player.currentPosition.coerceAtLeast(0L),
            playWhenReady = playWhenReadyOverride ?: player.playWhenReady,
            repeatMode = safeRepeatMode,
            shuffleEnabled = isManualShuffleEnabled,
            savedAtEpochMs = System.currentTimeMillis(),
        )
    }

    /**
     * Always persists canonical logical URIs (such as youtube://<videoId>, content://, file://)
     * instead of ephemeral resolved HTTP/HTTPS googlevideo CDN URLs that expire after ~6 hours.
     */
    private fun canonicalizeSnapshotUri(mediaItem: MediaItem): String? {
        val metadata = mediaItem.mediaMetadata
        val extraContentUri = metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
            ?.takeIf { it.isNotBlank() }
        if (extraContentUri != null &&
            !extraContentUri.startsWith("http://", ignoreCase = true) &&
            !extraContentUri.startsWith("https://", ignoreCase = true)
        ) {
            return extraContentUri
        }

        val localUri = mediaItem.localConfiguration?.uri?.toString()?.takeIf { it.isNotBlank() }
        if (localUri != null &&
            !localUri.startsWith("http://", ignoreCase = true) &&
            !localUri.startsWith("https://", ignoreCase = true)
        ) {
            return localUri
        }

        val ytId = when {
            mediaItem.mediaId.startsWith("youtube://") ->
                mediaItem.mediaId.removePrefix("youtube://").removePrefix("youtube_")
            mediaItem.mediaId.startsWith("youtube_") ->
                mediaItem.mediaId.removePrefix("youtube_")
            mediaItem.localConfiguration?.customCacheKey?.matches(Regex("^[a-zA-Z0-9_-]{11}$")) == true ->
                mediaItem.localConfiguration?.customCacheKey
            mediaItem.mediaId.matches(Regex("^[a-zA-Z0-9_-]{11}$")) ->
                mediaItem.mediaId
            else -> null
        }?.takeIf { it.isNotBlank() && !it.startsWith("-15") }

        if (ytId != null) {
            return "youtube://$ytId"
        }

        return extraContentUri ?: localUri
    }

    private var snapshotRestoreJob: Job? = null
    private var widgetRestoreJob: Job? = null

    private fun restoreAndPlayLastQueueFromWidget(action: String, targetSongId: Long = -1L) {
        snapshotRestoreJob?.cancel()
        widgetRestoreJob?.cancel()
        widgetRestoreJob = serviceScope.launch(Dispatchers.IO) {
            val snapshot = runCatching {
                userPreferencesRepository.getPlaybackQueueSnapshotOnce()
            }.getOrNull()

            val restoredItems = snapshot?.items?.mapNotNull(::buildMediaItemFromSnapshot).orEmpty()
            if (restoredItems.isEmpty()) {
                withContext(Dispatchers.Main.immediate) {
                    pushOptimisticWidgetState { it.copy(isPlaying = false) }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return@launch
            }

            val resolvedIndex = when {
                action == PlayerActions.PLAY_FROM_QUEUE && targetSongId != -1L -> {
                    restoredItems.indexOfFirst { it.mediaId.toLongOrNull() == targetSongId }
                        .takeIf { it >= 0 } ?: 0
                }
                snapshot!!.currentIndex in restoredItems.indices -> snapshot.currentIndex
                !snapshot.currentMediaId.isNullOrBlank() -> {
                    restoredItems.indexOfFirst { it.mediaId == snapshot.currentMediaId }
                        .takeIf { it >= 0 } ?: 0
                }
                else -> 0
            }

            val startPositionMs = if (action == PlayerActions.PLAY_FROM_QUEUE && targetSongId != -1L) {
                0L
            } else {
                snapshot!!.currentPositionMs.coerceAtLeast(0L)
            }

            // Always evict stale cached stream URLs (especially after the 6-hour YouTube limit)
            // so playback resolves a fresh stream URL from the cached track metadata.
            engine.invalidateStreamCachesForFreshResume(
                items = restoredItems,
                snapshotSavedAtEpochMs = snapshot!!.savedAtEpochMs,
                activeIndex = resolvedIndex
            )

            withContext(Dispatchers.Main.immediate) {
                val player = mediaSession?.player ?: engine.masterPlayer
                if (player.mediaItemCount == 0) {
                    val safeRepeatMode = when (snapshot.repeatMode) {
                        Player.REPEAT_MODE_OFF,
                        Player.REPEAT_MODE_ONE,
                        Player.REPEAT_MODE_ALL -> snapshot.repeatMode
                        else -> Player.REPEAT_MODE_OFF
                    }
                    isRestoringPlaybackSnapshot = true
                    try {
                        player.setMediaItems(
                            restoredItems,
                            resolvedIndex,
                            startPositionMs
                        )
                        player.repeatMode = safeRepeatMode
                        player.shuffleModeEnabled = false
                        isManualShuffleEnabled = snapshot.shuffleEnabled
                        engine.forceRefreshQueueSnapshot()
                    } finally {
                        isRestoringPlaybackSnapshot = false
                    }
                } else {
                    engine.ensureFreshStreamIfStaleForPlay(player)
                }

                when (action) {
                    PlayerActions.PLAY_PAUSE -> {
                        player.prepare()
                        player.play()
                    }
                    PlayerActions.NEXT -> {
                        if (player.hasNextMediaItem()) player.seekToNext()
                        player.prepare()
                        player.play()
                    }
                    PlayerActions.PREVIOUS -> {
                        if (player.hasPreviousMediaItem()) player.seekToPrevious()
                        player.prepare()
                        player.play()
                    }
                    PlayerActions.PLAY_FROM_QUEUE -> {
                        player.prepare()
                        player.play()
                    }
                    PlayerActions.FAVORITE -> {
                        val songId = player.currentMediaItem?.mediaId
                        if (!songId.isNullOrBlank()) {
                            serviceScope.launch {
                                val updatedFavorite = musicRepository.toggleFavoriteStatus(songId)
                                favoriteSongIds = if (updatedFavorite) favoriteSongIds + songId else favoriteSongIds - songId
                                mediaSession?.let { refreshMediaSessionUi(it) }
                                requestWidgetFullUpdate(force = true)
                            }
                        }
                        if (!player.playWhenReady) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                        }
                    }
                    PlayerActions.SHUFFLE -> {
                        val newState = !isManualShuffleEnabled
                        mediaSession?.let { session ->
                            updateManualShuffleState(session, enabled = newState, broadcast = true)
                        } ?: run {
                            isManualShuffleEnabled = newState
                        }
                        if (!player.playWhenReady) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                        }
                    }
                    PlayerActions.REPEAT -> {
                        val newMode = when (player.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        player.repeatMode = newMode
                        if (!player.playWhenReady) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                        }
                    }
                }
                schedulePlaybackSnapshotPersist(immediate = true)
                mediaSession?.let { refreshMediaSessionUi(it) }
                requestWidgetFullUpdate(force = true)
            }
        }
    }

    private suspend fun restorePlaybackQueueSnapshotIfNeeded() {
        val snapshot = runCatching {
            userPreferencesRepository.getPlaybackQueueSnapshotOnce()
        }.getOrNull() ?: return

        if (snapshot.items.isEmpty()) {
            return
        }

        val restoredItems = snapshot.items.mapNotNull(::buildMediaItemFromSnapshot)
        if (restoredItems.isEmpty()) {
            return
        }

        val resolvedIndex = when {
            snapshot.currentIndex in restoredItems.indices -> snapshot.currentIndex
            !snapshot.currentMediaId.isNullOrBlank() -> {
                restoredItems.indexOfFirst { it.mediaId == snapshot.currentMediaId }
                    .takeIf { it >= 0 } ?: 0
            }
            else -> 0
        }

        // Evict stale cached stream URLs (especially if saved > 5h ago near YouTube's 6h limit)
        // so when the user presses Play, a fresh stream URL is resolved from the cached song info.
        engine.invalidateStreamCachesForFreshResume(
            items = restoredItems,
            snapshotSavedAtEpochMs = snapshot.savedAtEpochMs,
            activeIndex = resolvedIndex
        )

        val currentUriStr = restoredItems.getOrNull(resolvedIndex)
            ?.localConfiguration?.uri?.toString().orEmpty()
        val isRemoteStream = currentUriStr.startsWith("youtube://", ignoreCase = true) ||
            currentUriStr.startsWith("http://", ignoreCase = true) ||
            currentUriStr.startsWith("https://", ignoreCase = true)

        withContext(Dispatchers.Main.immediate) {
            val player = engine.masterPlayer
            if (player.mediaItemCount > 0) {
                return@withContext
            }

            val safeRepeatMode = when (snapshot.repeatMode) {
                Player.REPEAT_MODE_OFF,
                Player.REPEAT_MODE_ONE,
                Player.REPEAT_MODE_ALL -> snapshot.repeatMode
                else -> Player.REPEAT_MODE_OFF
            }

            isRestoringPlaybackSnapshot = true
            try {
                player.setMediaItems(
                    restoredItems,
                    resolvedIndex,
                    snapshot.currentPositionMs.coerceAtLeast(0L)
                )
                player.repeatMode = safeRepeatMode
                player.shuffleModeEnabled = false
                isManualShuffleEnabled = snapshot.shuffleEnabled
                player.playWhenReady = false
                // Prepare local files immediately for instant timeline/duration.
                // Keep remote streaming tracks in STATE_IDLE until Play is pressed so we never
                // burn an expiring YouTube URL before the user actually resumes playback.
                if (!isRemoteStream) {
                    player.prepare()
                }
                engine.forceRefreshQueueSnapshot()
            } finally {
                isRestoringPlaybackSnapshot = false
            }
        }

        Timber.tag(TAG).i(
            "Restored playback snapshot: items=%d index=%d posMs=%d ageMs=%d",
            restoredItems.size,
            resolvedIndex,
            snapshot.currentPositionMs,
            (System.currentTimeMillis() - snapshot.savedAtEpochMs).coerceAtLeast(0L)
        )
        requestWidgetFullUpdate(force = true)
    }

    private fun buildMediaItemFromSnapshot(snapshotItem: PlaybackQueueItemSnapshot): MediaItem? {
        if (snapshotItem.mediaId.isBlank() || snapshotItem.uri.isBlank()) {
            return null
        }

        // Normalize any legacy snapshot that accidentally persisted an expiring HTTP/HTTPS URL
        // for a YouTube track back to its canonical youtube://<videoId> URI.
        val normalizedUri = if (
            snapshotItem.uri.startsWith("http://", ignoreCase = true) ||
            snapshotItem.uri.startsWith("https://", ignoreCase = true)
        ) {
            val ytId = when {
                snapshotItem.mediaId.startsWith("youtube://") ->
                    snapshotItem.mediaId.removePrefix("youtube://").removePrefix("youtube_")
                snapshotItem.mediaId.startsWith("youtube_") ->
                    snapshotItem.mediaId.removePrefix("youtube_")
                snapshotItem.mediaId.matches(Regex("^[a-zA-Z0-9_-]{11}$")) ->
                    snapshotItem.mediaId
                else -> null
            }?.takeIf { it.isNotBlank() && !it.startsWith("-15") }
            if (ytId != null) "youtube://$ytId" else snapshotItem.uri
        } else {
            snapshotItem.uri
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        snapshotItem.title?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setTitle(it) }
        snapshotItem.artist?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setArtist(it) }
        snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setAlbumTitle(it) }
        MediaItemBuilder.externalControllerArtworkUri(this, snapshotItem.artworkUri)
            ?.let { metadataBuilder.setArtworkUri(it) }

        val extras = Bundle().apply {
            putBoolean(
                MediaItemBuilder.EXTERNAL_EXTRA_FLAG,
                snapshotItem.mediaId.startsWith("external:")
            )
            putString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI, normalizedUri)
            snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM, it)
            }
            snapshotItem.artworkUri?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART, it)
            }
            snapshotItem.durationMs?.takeIf { it > 0L }?.let {
                putLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, it)
            }
        }
        metadataBuilder.setExtras(extras)

        val itemBuilder = MediaItem.Builder()
            .setMediaId(snapshotItem.mediaId)
            .setUri(MediaItemBuilder.playbackUri(normalizedUri))
            .setMediaMetadata(metadataBuilder.build())

        if (normalizedUri.startsWith("youtube://", ignoreCase = true)) {
            val ytId = normalizedUri.removePrefix("youtube://").removePrefix("youtube_")
            if (ytId.isNotBlank() && !ytId.startsWith("-15")) {
                itemBuilder.setCustomCacheKey(ytId)
            }
        }

        return itemBuilder.build()
    }

    private fun getOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            setPackage(packageName)
            addCategory(Intent.CATEGORY_DEFAULT)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("ACTION_SHOW_PLAYER", true) // Signal to MainActivity to show the player
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // --- LÓGICA PARA ACTUALIZACIÓN DE WIDGETS Y DATOS ---
    private var debouncedWidgetUpdateJob: Job? = null
    private var followUpWidgetUpdateJob: Job? = null
    private var followUpMediaSessionUiRefreshJob: Job? = null
    private var mediaSessionButtonRefreshJob: Job? = null
    private var lastAppliedMediaButtonSignature: String? = null
    private val widgetStateDebounceMs = 300L

    private fun requestWidgetFullUpdate(force: Boolean = false) {
        debouncedWidgetUpdateJob?.cancel()
        debouncedWidgetUpdateJob = serviceScope.launch {
            val debounceMs = if (force) {
                FORCED_WIDGET_STATE_DEBOUNCE_MS
            } else {
                widgetStateDebounceMs
            }
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            processWidgetUpdateInternal()
        }
    }

    private fun requestWidgetAndWearRefreshWithFollowUp() {
        requestWidgetFullUpdate(force = true)
        followUpWidgetUpdateJob?.cancel()
        followUpWidgetUpdateJob = serviceScope.launch {
            delay(250L)
            requestWidgetFullUpdate(force = true)
        }
    }

    private data class RemotePlaybackSnapshot(
        val occurrenceId: String,
        val songId: String?,
        val title: String,
        val artist: String,
        val artworkUri: Uri?,
        val isPlaying: Boolean,
        val currentPositionMs: Long,
        val totalDurationMs: Long,
        val repeatMode: Int,
        val isShuffleEnabled: Boolean,
    )

    private fun syncCastListeningStatsFromRemote() {
        val snapshot = resolveCastRemoteSnapshot() ?: return
        val songId = snapshot.songId?.takeIf { it.isNotBlank() }
        if (songId == null) {
            activeCastStatsOccurrenceId = null
            listeningStatsTracker.onPlaybackStopped()
            return
        }

        if (activeCastStatsOccurrenceId != snapshot.occurrenceId) {
            activeCastStatsOccurrenceId = snapshot.occurrenceId
            listeningStatsTracker.onTrackChanged(
                songId = songId,
                positionMs = snapshot.currentPositionMs,
                durationMs = snapshot.totalDurationMs,
                isPlaying = snapshot.isPlaying
            )
            return
        }

        listeningStatsTracker.ensureSession(
            songId = songId,
            positionMs = snapshot.currentPositionMs,
            durationMs = snapshot.totalDurationMs,
            isPlaying = snapshot.isPlaying
        )
    }

    private fun resolveCastRemoteSnapshot(): RemotePlaybackSnapshot? {
        val remoteClient = observedCastSession?.remoteMediaClient
            ?: castSessionManager?.currentCastSession?.remoteMediaClient
            ?: return null

        val mediaStatus = remoteClient.mediaStatus ?: return null
        if (mediaStatus.playerState == MediaStatus.PLAYER_STATE_UNKNOWN) {
            return null
        }

        val currentItem = mediaStatus.getQueueItemById(mediaStatus.currentItemId)
        val mediaInfo = currentItem?.media ?: remoteClient.mediaInfo
        val metadata = mediaInfo?.metadata
        if (metadata == null && currentItem == null) {
            return null
        }

        val songId = currentItem
            ?.customData
            ?.optString("songId")
            ?.takeIf { it.isNotBlank() }
        val occurrenceId = currentItem
            ?.itemId
            ?.takeIf { it > 0 }
            ?.toString()
            ?: songId
            ?: mediaInfo?.contentId
            ?: return null

        val durationHintMs = currentItem
            ?.customData
            ?.optLong("durationHintMs", -1L)
            ?.takeIf { it > 0L }

        val streamDurationMs = remoteClient.streamDuration.takeIf { it > 0L }
        val effectiveDurationMs = (streamDurationMs ?: durationHintMs ?: 0L).coerceAtLeast(0L)
        val imageUri = metadata
                ?.images
                ?.firstOrNull()
                ?.url
                ?.toString()
                ?.takeIf { it.isNotBlank() }?.toUri()

        val mappedRepeatMode = when (mediaStatus.queueRepeatMode) {
            MediaStatus.REPEAT_MODE_REPEAT_SINGLE -> Player.REPEAT_MODE_ONE
            MediaStatus.REPEAT_MODE_REPEAT_ALL,
            MediaStatus.REPEAT_MODE_REPEAT_ALL_AND_SHUFFLE -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }

        return RemotePlaybackSnapshot(
            occurrenceId = occurrenceId,
            songId = songId,
            title = metadata?.getString(CastMediaMetadata.KEY_TITLE).orEmpty(),
            artist = metadata?.getString(CastMediaMetadata.KEY_ARTIST).orEmpty(),
            artworkUri = imageUri,
            isPlaying = mediaStatus.playerState == MediaStatus.PLAYER_STATE_PLAYING,
            currentPositionMs = remoteClient.approximateStreamPosition.coerceAtLeast(0L),
            totalDurationMs = effectiveDurationMs,
            repeatMode = mappedRepeatMode,
            isShuffleEnabled = mediaStatus.queueRepeatMode == MediaStatus.REPEAT_MODE_REPEAT_ALL_AND_SHUFFLE,
        )
    }

    private var lastWidgetPlayerInfo: PlayerInfo? = null
    private var lastPeriodicSnapshotPersistAtMs: Long = 0L

    private fun pushOptimisticWidgetState(transform: (PlayerInfo) -> PlayerInfo) {
        val base = lastWidgetPlayerInfo
        if (base != null) {
            val optimistic = transform(base)
            if (optimistic == base) return
            lastWidgetPlayerInfo = optimistic
            serviceScope.launch {
                updateGlanceWidgets(optimistic)
            }
            return
        }

        // Cold start: lastWidgetPlayerInfo is null because the service just started.
        // Update the persisted Glance state directly so the tapped button flips immediately.
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                val glanceManager = GlanceAppWidgetManager(applicationContext)
                val glanceIds = glanceManager.getGlanceIds(PixelMusicGlanceWidget::class.java)
                val barGlanceIds = glanceManager.getGlanceIds(BarWidget4x1::class.java)
                val controlGlanceIds = glanceManager.getGlanceIds(ControlWidget4x2::class.java)
                val blurSquareGlanceIds = glanceManager.getGlanceIds(BlurSquareWidget2x2::class.java)
                val firstGlanceId = glanceIds.firstOrNull()
                    ?: barGlanceIds.firstOrNull()
                    ?: controlGlanceIds.firstOrNull()
                    ?: blurSquareGlanceIds.firstOrNull()
                    ?: return@launch

                var updatedInfo: PlayerInfo? = null
                updateAppWidgetState(applicationContext, PlayerInfoStateDefinition, firstGlanceId) { current ->
                    val next = transform(current)
                    updatedInfo = next
                    next
                }
                val info = updatedInfo ?: return@launch
                lastWidgetPlayerInfo = info
                glanceIds.forEach { id -> PixelMusicGlanceWidget().update(applicationContext, id) }
                barGlanceIds.forEach { id -> BarWidget4x1().update(applicationContext, id) }
                controlGlanceIds.forEach { id -> ControlWidget4x2().update(applicationContext, id) }
                blurSquareGlanceIds.forEach { id -> BlurSquareWidget2x2().update(applicationContext, id) }
            }.onFailure { e ->
                Timber.tag(TAG).w(e, "Failed to push cold-start optimistic widget state")
            }
        }
    }

    private fun shouldUpdateWidget(old: PlayerInfo, new: PlayerInfo): Boolean {
        if (old.songTitle != new.songTitle) return true
        if (old.artistName != new.artistName) return true
        if (old.isPlaying != new.isPlaying) return true
        if (old.albumArtUri != new.albumArtUri) return true
        // Detect when artwork bytes arrive (null → non-null) or are cleared
        if ((old.albumArtBitmapData == null) != (new.albumArtBitmapData == null)) return true
        if (old.isFavorite != new.isFavorite) return true
        if (old.queue != new.queue) return true
        if (old.themeColors != new.themeColors) return true
        if (old.isShuffleEnabled != new.isShuffleEnabled) return true
        if (old.repeatMode != new.repeatMode) return true
        if (old.totalDurationMs != new.totalDurationMs) return true

        val drift = kotlin.math.abs(old.currentPositionMs - new.currentPositionMs)
        return drift > 3000L
    }

    private suspend fun processWidgetUpdateInternal() {
        val playerInfo = buildPlayerInfo()
        com.saurav.pixelmusic.data.service.wallpaper.MusicLiveWallpaperStateHolder.updateFromPlayerInfo(playerInfo)
        val oldInfo = lastWidgetPlayerInfo

        val shouldUpdateWidgets = oldInfo == null || shouldUpdateWidget(oldInfo, playerInfo)

        if (shouldUpdateWidgets) {
            lastWidgetPlayerInfo = playerInfo
            updateGlanceWidgets(playerInfo)
            triggerLiveProgressTrackerUpdate()
        }

        // Periodically checkpoint playback position while playing so cold-start restore after
        // force-stop or reboot resumes near the exact position.
        if (playerInfo.isPlaying) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastPeriodicSnapshotPersistAtMs >= PLAYBACK_SNAPSHOT_PERIODIC_PERSIST_MS) {
                lastPeriodicSnapshotPersistAtMs = now
                schedulePlaybackSnapshotPersist(immediate = false)
            }
        }
    }

    private suspend fun buildPlayerInfo(): PlayerInfo {
        val player = engine.masterPlayer
        // Batch all main-thread reads into a single context switch (was 7 separate hops → 1)
        var currentItem: MediaItem? = null
        var isPlaying = false
        var repeatMode = Player.REPEAT_MODE_OFF
        var currentPosition = 0L
        var totalDuration = 0L
        var snapshotWindowIndex = 0
        var snapshotTimeline: Timeline = Timeline.EMPTY

        withContext(Dispatchers.Main) {
            currentItem = player.currentMediaItem
            isPlaying = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
            repeatMode = player.repeatMode
            currentPosition = player.currentPosition
            totalDuration = player.duration.coerceAtLeast(0)
            snapshotWindowIndex = player.currentMediaItemIndex
            snapshotTimeline = player.currentTimeline
        }

        var shuffleEnabled = isManualShuffleEnabled // Manual shuffle for sync with PlayerViewModel

        var title = currentItem?.mediaMetadata?.title?.toString().orEmpty()
        var artist = currentItem?.mediaMetadata?.artist?.toString().orEmpty()
        var mediaId = currentItem?.mediaId
        var artworkUri = resolveWidgetArtworkUriCandidates(currentItem?.mediaMetadata).firstOrNull()
        var artworkData = currentItem?.mediaMetadata?.artworkData

        resolveCastRemoteSnapshot()?.let { remote ->
            if (remote.title.isNotBlank()) {
                title = remote.title
            }
            if (remote.artist.isNotBlank()) {
                artist = remote.artist
            }
            if (!remote.songId.isNullOrBlank()) {
                mediaId = remote.songId
            }
            if (remote.artworkUri != null) {
                artworkUri = remote.artworkUri
                artworkData = null
            }
            isPlaying = remote.isPlaying
            currentPosition = remote.currentPositionMs
            if (remote.totalDurationMs > 0L) {
                totalDuration = remote.totalDurationMs
            }
            repeatMode = remote.repeatMode
            shuffleEnabled = remote.isShuffleEnabled
        }

        val artworkCandidates = resolveWidgetArtworkUriCandidates(
            metadata = currentItem?.mediaMetadata,
            preferredArtworkUri = artworkUri,
        )
        val (artBytes, artUriString) = getAlbumArtForWidget(
            mediaId = mediaId,
            embeddedArt = artworkData,
            artUris = artworkCandidates,
        )

        // Merge theme preference reads into a single context switch
        val (playerTheme, paletteStyle, colorAccuracyLevel) = withContext(Dispatchers.IO) {
            Triple(
                themePreferencesRepository.playerThemePreferenceFlow.first(),
                AlbumArtPaletteStyle.fromStorageKey(themePreferencesRepository.albumArtPaletteStyleFlow.first().storageKey),
                AlbumArtColorAccuracy.clamp(themePreferencesRepository.albumArtColorAccuracyFlow.first())
            )
        }

        val schemePair: ColorSchemePair? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && playerTheme == ThemePreference.DYNAMIC ->
                ColorSchemePair(
                    light = dynamicLightColorScheme(applicationContext),
                    dark = dynamicDarkColorScheme(applicationContext)
                )
            artUriString != null ->
                // Skip heavy palette recomputation when art, style, and accuracy haven't changed
                if (
                    artUriString == cachedSchemeArtUri &&
                    paletteStyle == cachedSchemePaletteStyle &&
                    colorAccuracyLevel == cachedSchemeColorAccuracy
                ) {
                    cachedColorSchemePair
                } else {
                    colorSchemeProcessor.getOrGenerateColorScheme(
                        albumArtUri = artUriString,
                        paletteStyle = paletteStyle,
                        colorAccuracyLevel = colorAccuracyLevel
                    ).also {
                        cachedSchemeArtUri = artUriString
                        cachedSchemePaletteStyle = paletteStyle
                        cachedSchemeColorAccuracy = colorAccuracyLevel
                        cachedColorSchemePair = it
                    }
                }
            else -> null
        }

        val widgetColors = schemePair?.let {
            WidgetThemeColors(
                lightSurfaceContainer = it.light.surfaceContainer.toArgb(),
                lightSurfaceContainerLowest = it.light.surfaceContainerLowest.toArgb(),
                lightSurfaceContainerLow = it.light.surfaceContainerLow.toArgb(),
                lightSurfaceContainerHigh = it.light.surfaceContainerHigh.toArgb(),
                lightSurfaceContainerHighest = it.light.surfaceContainerHighest.toArgb(),
                lightTitle = it.light.onSurface.toArgb(),
                lightArtist = it.light.onSurfaceVariant.toArgb(),
                lightPlayPauseBackground = it.light.primary.toArgb(),
                lightPlayPauseIcon = it.light.onPrimary.toArgb(),
                lightPrevNextBackground = it.light.onPrimary.toArgb(),
                lightPrevNextIcon = it.light.primary.toArgb(),
                
                darkSurfaceContainer = it.dark.surfaceContainer.toArgb(),
                darkSurfaceContainerLowest = it.dark.surfaceContainerLowest.toArgb(),
                darkSurfaceContainerLow = it.dark.surfaceContainerLow.toArgb(),
                darkSurfaceContainerHigh = it.dark.surfaceContainerHigh.toArgb(),
                darkSurfaceContainerHighest = it.dark.surfaceContainerHighest.toArgb(),
                darkTitle = it.dark.onSurface.toArgb(),
                darkArtist = it.dark.onSurfaceVariant.toArgb(),
                darkPlayPauseBackground = it.dark.primary.toArgb(),
                darkPlayPauseIcon = it.dark.onPrimary.toArgb(),
                darkPrevNextBackground = it.dark.onPrimary.toArgb(),
                darkPrevNextIcon = it.dark.primary.toArgb()
            )
        }
        val isFavorite = isSongFavorite(mediaId)

        val queueItems = mutableListOf<com.saurav.pixelmusic.data.model.QueueItem>()
        // Reuse snapshotTimeline / snapshotWindowIndex captured at the top — no extra main-thread hop
        if (!snapshotTimeline.isEmpty) {
            val window = Timeline.Window()

            // Empezar desde la siguiente canción en la cola
            val startIndex = if (snapshotWindowIndex + 1 < snapshotTimeline.windowCount) snapshotWindowIndex + 1 else 0

            // Limitar el número de elementos de la cola a 4
            val endIndex = (startIndex + 4).coerceAtMost(snapshotTimeline.windowCount)
            for (i in startIndex until endIndex) {
                snapshotTimeline.getWindow(i, window)
                val mediaItem = window.mediaItem
                val songId = mediaItem.mediaId.toLongOrNull()
                if (songId != null) {
                    val initialQueueArtworkUri = resolveWidgetArtworkUriCandidates(mediaItem.mediaMetadata)
                        .firstOrNull()
                    val queueArtworkUri = when {
                        initialQueueArtworkUri == null -> resolveRepositoryArtworkUri(mediaItem.mediaId)
                        initialQueueArtworkUri.scheme?.lowercase() == "content" &&
                            initialQueueArtworkUri.authority == "$packageName.provider" ->
                            resolveRepositoryArtworkUri(mediaItem.mediaId) ?: initialQueueArtworkUri
                        else -> initialQueueArtworkUri
                    }
                    queueItems.add(
                        com.saurav.pixelmusic.data.model.QueueItem(
                            id = songId,
                            albumArtUri = queueArtworkUri?.toString()
                        )
                    )
                }
            }
        }

        return PlayerInfo(
            songTitle = title,
            artistName = artist,
            isPlaying = isPlaying,
            albumArtUri = artUriString,
            albumArtBitmapData = artBytes,
            currentPositionMs = currentPosition,
            totalDurationMs = totalDuration,
            isFavorite = isFavorite,
            queue = queueItems,
            themeColors = widgetColors,
            isShuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
        )
    }

    // Color scheme cache: skip recomputation when art URI, palette style, and accuracy haven't changed
    private var cachedSchemeArtUri: String? = null
    private var cachedSchemePaletteStyle: AlbumArtPaletteStyle? = null
    private var cachedSchemeColorAccuracy: Int = AlbumArtColorAccuracy.DEFAULT
    private var cachedColorSchemePair: ColorSchemePair? = null
    private var cachedWidgetArtSourceKey: String? = null
    private var cachedWidgetArtResolvedUri: String? = null
    private var cachedWidgetArtBytes: ByteArray? = null
    private var cachedWidgetArtLoadFailureKey: String? = null
    private var cachedWidgetArtLoadFailureAtMs: Long = 0L

    private fun invalidateCachedWidgetArtwork() {
        cachedWidgetArtSourceKey = null
        cachedWidgetArtResolvedUri = null
        cachedWidgetArtBytes = null
        cachedWidgetArtLoadFailureKey = null
        cachedWidgetArtLoadFailureAtMs = 0L
    }

    private fun isCurrentWidgetArtworkBackedByTelegram(): Boolean {
        val currentItem = engine.masterPlayer.currentMediaItem ?: return false
        val metadata = currentItem.mediaMetadata
        val contentUriString = currentItem.localConfiguration?.uri?.toString()
            ?: metadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
        val artworkUriString = resolveStoredArtworkUriString(metadata)
        return contentUriString?.startsWith("telegram://") == true ||
            artworkUriString?.startsWith("telegram_art://") == true
    }

    private suspend fun getAlbumArtForWidget(
        mediaId: String?,
        embeddedArt: ByteArray?,
        artUris: List<Uri>,
    ): Pair<ByteArray?, String?> = withContext(Dispatchers.IO) {
        // Try embedded art first — but fall through to URI loading if sanitization fails
        val sanitizedFromEmbedded = embeddedArt?.takeIf { it.isNotEmpty() }?.let { bytes ->
            runCatching {
                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                    data = bytes,
                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                )
            }.getOrNull()
        }
        val candidateUriStrings = LinkedHashSet<String>().apply {
            artUris.forEach { candidate ->
                candidate.toString()
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }.toList()
        val preferredUriString = candidateUriStrings.firstOrNull()
        val sourceKey = buildWidgetArtworkSourceKey(
            mediaId = mediaId,
            candidateUriStrings = candidateUriStrings,
        )

        if (sanitizedFromEmbedded != null) {
            cachedWidgetArtSourceKey = sourceKey
            cachedWidgetArtResolvedUri = preferredUriString
            cachedWidgetArtBytes = sanitizedFromEmbedded
            cachedWidgetArtLoadFailureKey = null
            cachedWidgetArtLoadFailureAtMs = 0L
            return@withContext sanitizedFromEmbedded to preferredUriString
        }

        if (sourceKey != null && sourceKey == cachedWidgetArtSourceKey && cachedWidgetArtBytes != null) {
            return@withContext cachedWidgetArtBytes to (cachedWidgetArtResolvedUri ?: preferredUriString)
        }
        if (sourceKey != null && sourceKey == cachedWidgetArtLoadFailureKey) {
            val failureAgeMs = SystemClock.elapsedRealtime() - cachedWidgetArtLoadFailureAtMs
            if (failureAgeMs < WIDGET_ART_FAILURE_RETRY_MS) {
                return@withContext null to preferredUriString
            }
        }

        val repositoryArtUriString = if (mediaId.isNullOrBlank()) {
            null
        } else {
            resolveRepositoryArtworkUri(mediaId)?.toString()
        }
        val resolvedUriStrings = LinkedHashSet<String>().apply {
            addAll(candidateUriStrings)
            repositoryArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let(::add)
        }

        for (candidateUriString in resolvedUriStrings) {
            val candidateUri = parseArtworkUriString(candidateUriString) ?: continue
            val loadedBytes = loadArtworkBytesForWidget(candidateUri)
            if (loadedBytes != null) {
                cachedWidgetArtSourceKey = sourceKey
                cachedWidgetArtResolvedUri = candidateUriString
                cachedWidgetArtBytes = loadedBytes
                cachedWidgetArtLoadFailureKey = null
                cachedWidgetArtLoadFailureAtMs = 0L
                return@withContext loadedBytes to candidateUriString
            }
        }

        cachedWidgetArtLoadFailureKey = sourceKey
        cachedWidgetArtLoadFailureAtMs = SystemClock.elapsedRealtime()
        return@withContext null to (repositoryArtUriString ?: preferredUriString)
    }

    private fun resolveStoredArtworkUriString(metadata: MediaMetadata?): String? {
        metadata ?: return null
        return metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.artworkUri
                ?.toString()
                ?.takeIf { it.isNotBlank() }
    }

    private fun resolveWidgetArtworkUriCandidates(
        metadata: MediaMetadata?,
        preferredArtworkUri: Uri? = null,
    ): List<Uri> {
        val candidates = LinkedHashSet<String>()
        preferredArtworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        resolveStoredArtworkUriString(metadata)?.let(candidates::add)
        metadata?.artworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        return candidates.mapNotNull(::parseArtworkUriString)
    }

    private fun parseArtworkUriString(rawArtworkUri: String?): Uri? {
        if (rawArtworkUri.isNullOrBlank()) {
            return null
        }

        return MediaItemBuilder.artworkUri(rawArtworkUri)
            ?: if (rawArtworkUri.startsWith("/")) {
                Uri.fromFile(java.io.File(rawArtworkUri))
            } else {
                runCatching { rawArtworkUri.toUri() }.getOrNull()
            }
    }

    private fun buildWidgetArtworkSourceKey(
        mediaId: String?,
        candidateUriStrings: List<String>,
    ): String? {
        val normalizedMediaId = mediaId?.takeIf { it.isNotBlank() }
        if (normalizedMediaId == null && candidateUriStrings.isEmpty()) {
            return null
        }
        return buildString {
            normalizedMediaId?.let {
                append("mediaId=")
                append(it)
            }
            if (candidateUriStrings.isNotEmpty()) {
                if (isNotEmpty()) append('|')
                append(candidateUriStrings.joinToString(separator = ","))
            }
        }
    }

    private fun resolveArtworkUri(metadata: MediaMetadata?): Uri? {
        metadata ?: return null
        metadata.artworkUri?.let { return it }
        val extrasUri = metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return parseArtworkUriString(extrasUri)
    }

    private suspend fun resolveRepositoryArtworkUri(mediaId: String?): Uri? {
        val songId = mediaId?.takeIf { it.isNotBlank() } ?: return null
        val song = withContext(Dispatchers.IO) {
            musicRepository.getSong(songId).first()
        } ?: return null

        return MediaItemBuilder.artworkUri(song.albumArtUriString)
            ?: song.albumArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    if (raw.startsWith("/")) Uri.fromFile(java.io.File(raw))
                    else runCatching { Uri.parse(raw) }.getOrNull()
                }
    }

    private suspend fun loadArtworkBytesForWidget(uri: Uri): ByteArray? {
        val uriString = uri.toString()
        val scheme = uri.scheme?.lowercase()
        val isLocalArtworkUri = com.saurav.pixelmusic.utils.LocalArtworkUri.isLocalArtworkUri(uriString)
        return when {
            isLocalArtworkUri || scheme == "content" || scheme == "file" || scheme == "android.resource" -> {
                runCatching {
                    AlbumArtUtils.openArtworkInputStream(applicationContext, uri)?.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                }.getOrElse { error ->
                    Timber.tag(TAG).w(error, "Widget artwork read failed for local uri=%s", uri)
                    null
                }
            }
            scheme == "http" || scheme == "https" -> {
                val effectiveQuality = com.saurav.pixelmusic.presentation.components.SmartImageCache.getEffectiveQuality()
                val optimizedUrl = com.saurav.pixelmusic.utils.ThumbnailUrlUtils.optimizeArtworkUrl(uriString, effectiveQuality) ?: uriString
                val canonicalDiskKey = com.saurav.pixelmusic.utils.ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(optimizedUrl, effectiveQuality) ?: optimizedUrl
                val altQuality = if (effectiveQuality == com.saurav.pixelmusic.data.preferences.AlbumArtQuality.HIGH) {
                    com.saurav.pixelmusic.data.preferences.AlbumArtQuality.LOW
                } else {
                    com.saurav.pixelmusic.data.preferences.AlbumArtQuality.HIGH
                }
                val altCanonicalKey = com.saurav.pixelmusic.utils.ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(uriString, altQuality)

                val cachedBytes = runCatching {
                    val loader = coil.Coil.imageLoader(applicationContext)
                    loader.diskCache?.openSnapshot(canonicalDiskKey)?.use { snapshot ->
                        snapshot.data.toFile().readBytes()
                    } ?: altCanonicalKey?.let { key ->
                        loader.diskCache?.openSnapshot(key)?.use { snapshot ->
                            snapshot.data.toFile().readBytes()
                        }
                    } ?: loader.diskCache?.openSnapshot(optimizedUrl)?.use { snapshot ->
                        snapshot.data.toFile().readBytes()
                    } ?: loader.diskCache?.openSnapshot(uriString)?.use { snapshot ->
                        snapshot.data.toFile().readBytes()
                    }
                }.getOrNull()

                if (cachedBytes != null) {
                    return ArtworkTransportSanitizer.sanitizeEncodedBytes(
                        data = cachedBytes,
                        config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                    )
                }

                loadArtworkBytesViaCoil(Uri.parse(optimizedUrl))
            }
            else -> loadArtworkBytesViaCoil(uri)
        }
    }

    private suspend fun loadArtworkBytesViaCoil(uri: Uri): ByteArray? {
        val uriStr = uri.toString()
        val effectiveQuality = com.saurav.pixelmusic.presentation.components.SmartImageCache.getEffectiveQuality()
        val optimizedUrl = com.saurav.pixelmusic.utils.ThumbnailUrlUtils.optimizeArtworkUrl(uriStr, effectiveQuality) ?: uriStr
        val canonicalDiskKey = com.saurav.pixelmusic.utils.ThumbnailUrlUtils.getCanonicalArtworkDiskCacheKey(optimizedUrl, effectiveQuality) ?: optimizedUrl
        val request = ImageRequest.Builder(applicationContext)
            .data(optimizedUrl)
            .diskCacheKey(canonicalDiskKey)
            .size(
                ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
                ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
            )
            .precision(Precision.INEXACT)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .build()

        return runCatching {
            val drawable = applicationContext.imageLoader.execute(request).drawable ?: return@runCatching null
            val fallbackSizePx = ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx
            val bitmap = drawable.toBitmap(
                width = drawable.intrinsicWidth.takeIf { it > 0 } ?: fallbackSizePx,
                height = drawable.intrinsicHeight.takeIf { it > 0 } ?: fallbackSizePx,
                config = Bitmap.Config.ARGB_8888,
            )
            val encodedBytes = ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
                output.toByteArray()
            }
            ArtworkTransportSanitizer.sanitizeEncodedBytes(
                data = encodedBytes,
                config = ArtworkTransportSanitizer.WIDGET_CONFIG,
            )
        }.getOrElse { error ->
            Timber.tag(TAG).w(error, "Widget artwork read failed via Coil for uri=%s", uri)
            null
        }
    }

    private fun readBytesCapped(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_STREAM_BUFFER_SIZE)
        var totalRead = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            totalRead += read
            if (totalRead > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
    }

    private data class BarWidgetDigest(
        val songTitle: String,
        val artistName: String,
        val isPlaying: Boolean,
        val albumArtUri: String?,
        val themeColors: WidgetThemeColors?,
    )

    private data class ControlWidgetDigest(
        val songTitle: String,
        val artistName: String,
        val isPlaying: Boolean,
        val albumArtUri: String?,
        val themeColors: WidgetThemeColors?,
        val isShuffleEnabled: Boolean,
        val repeatMode: Int,
    )

    private data class MainWidgetDigest(
        val songTitle: String,
        val artistName: String,
        val isPlaying: Boolean,
        val albumArtUri: String?,
        val themeColors: WidgetThemeColors?,
        val isFavorite: Boolean,
        val queue: List<com.saurav.pixelmusic.data.model.QueueItem>,
        val totalDurationMs: Long,
        val positionBucket: Long,
    )

    private var lastPersistedWidgetArtKey: String? = null
    private var lastPersistedWidgetArtFileUri: String? = null
    private var lastPushedBarDigest: BarWidgetDigest? = null
    private var lastPushedBlurSquareDigest: BarWidgetDigest? = null
    private var lastPushedControlDigest: ControlWidgetDigest? = null
    private var lastPushedMainDigest: MainWidgetDigest? = null

    private fun resolveWidgetArtFileUri(playerInfo: PlayerInfo): String? {
        val bytes = playerInfo.albumArtBitmapData
        if (bytes == null || bytes.isEmpty()) {
            return playerInfo.albumArtUri
        }
        val artKey = "${playerInfo.songTitle}|${playerInfo.artistName}|${playerInfo.albumArtUri}|${bytes.size}"
        if (artKey == lastPersistedWidgetArtKey && lastPersistedWidgetArtFileUri != null) {
            return lastPersistedWidgetArtFileUri
        }
        return runCatching {
            val hash = artKey.hashCode().toUInt().toString(16)
            val targetFile = java.io.File(applicationContext.filesDir, "widget_art_$hash.jpg")
            if (!targetFile.exists() || targetFile.length() != bytes.size.toLong()) {
                applicationContext.filesDir.listFiles { f ->
                    f.name.startsWith("widget_art_") && f.name.endsWith(".jpg") && f.name != targetFile.name
                }?.forEach { runCatching { it.delete() } }
                targetFile.writeBytes(bytes)
            }
            val fileUri = Uri.fromFile(targetFile).toString()
            lastPersistedWidgetArtKey = artKey
            lastPersistedWidgetArtFileUri = fileUri
            fileUri
        }.getOrElse {
            playerInfo.albumArtUri
        }
    }

    private suspend fun updateGlanceWidgets(playerInfo: PlayerInfo) = withContext(Dispatchers.IO) {
        try {
            val glanceManager = GlanceAppWidgetManager(applicationContext)
            val glanceIds = glanceManager.getGlanceIds(PixelMusicGlanceWidget::class.java)
            val barGlanceIds = glanceManager.getGlanceIds(BarWidget4x1::class.java)
            val controlGlanceIds = glanceManager.getGlanceIds(ControlWidget4x2::class.java)
            val blurSquareGlanceIds = glanceManager.getGlanceIds(BlurSquareWidget2x2::class.java)

            val firstGlanceId = glanceIds.firstOrNull()
                ?: barGlanceIds.firstOrNull()
                ?: controlGlanceIds.firstOrNull()
                ?: blurSquareGlanceIds.firstOrNull()
                ?: return@withContext

            val artUri = resolveWidgetArtFileUri(playerInfo)
            val widgetPlayerInfo = playerInfo.toWidgetTransportState(resolvedArtFileUri = artUri)

            val mainDigest = MainWidgetDigest(
                songTitle = widgetPlayerInfo.songTitle,
                artistName = widgetPlayerInfo.artistName,
                isPlaying = widgetPlayerInfo.isPlaying,
                albumArtUri = widgetPlayerInfo.albumArtUri,
                themeColors = widgetPlayerInfo.themeColors,
                isFavorite = widgetPlayerInfo.isFavorite,
                queue = widgetPlayerInfo.queue,
                totalDurationMs = widgetPlayerInfo.totalDurationMs,
                positionBucket = widgetPlayerInfo.currentPositionMs / 3000L,
            )
            val barDigest = BarWidgetDigest(
                songTitle = widgetPlayerInfo.songTitle,
                artistName = widgetPlayerInfo.artistName,
                isPlaying = widgetPlayerInfo.isPlaying,
                albumArtUri = widgetPlayerInfo.albumArtUri,
                themeColors = widgetPlayerInfo.themeColors,
            )
            val controlDigest = ControlWidgetDigest(
                songTitle = widgetPlayerInfo.songTitle,
                artistName = widgetPlayerInfo.artistName,
                isPlaying = widgetPlayerInfo.isPlaying,
                albumArtUri = widgetPlayerInfo.albumArtUri,
                themeColors = widgetPlayerInfo.themeColors,
                isShuffleEnabled = widgetPlayerInfo.isShuffleEnabled,
                repeatMode = widgetPlayerInfo.repeatMode,
            )

            val mainChanged = glanceIds.isNotEmpty() && mainDigest != lastPushedMainDigest
            val barChanged = barGlanceIds.isNotEmpty() && barDigest != lastPushedBarDigest
            val blurSquareChanged = blurSquareGlanceIds.isNotEmpty() && barDigest != lastPushedBlurSquareDigest
            val controlChanged = controlGlanceIds.isNotEmpty() && controlDigest != lastPushedControlDigest

            if (!mainChanged && !barChanged && !blurSquareChanged && !controlChanged) {
                return@withContext
            }

            // All widgets share PlayerInfoStateDefinition's single DataStore: write state once
            // (with albumArtBitmapData omitted once persisted to file) and only redraw changed widgets.
            updateAppWidgetState(applicationContext, PlayerInfoStateDefinition, firstGlanceId) { widgetPlayerInfo }

            if (mainChanged) {
                lastPushedMainDigest = mainDigest
                glanceIds.forEach { id -> PixelMusicGlanceWidget().update(applicationContext, id) }
            }
            if (barChanged) {
                lastPushedBarDigest = barDigest
                barGlanceIds.forEach { id -> BarWidget4x1().update(applicationContext, id) }
            }
            if (blurSquareChanged) {
                lastPushedBlurSquareDigest = barDigest
                blurSquareGlanceIds.forEach { id -> BlurSquareWidget2x2().update(applicationContext, id) }
            }
            if (controlChanged) {
                lastPushedControlDigest = controlDigest
                controlGlanceIds.forEach { id -> ControlWidget4x2().update(applicationContext, id) }
            }

            Timber.tag(TAG).d(
                "Widgets updated: %s (main=%b/%d, bar=%b/%d, blur=%b/%d, control=%b/%d)",
                playerInfo.songTitle,
                mainChanged, glanceIds.size,
                barChanged, barGlanceIds.size,
                blurSquareChanged, blurSquareGlanceIds.size,
                controlChanged, controlGlanceIds.size,
            )
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Error updating Glance widgets")
        }
    }

    private fun PlayerInfo.toWidgetTransportState(resolvedArtFileUri: String?): PlayerInfo {
        val useFileArt = !resolvedArtFileUri.isNullOrBlank() && resolvedArtFileUri.startsWith("file://")
        return copy(
            albumArtUri = resolvedArtFileUri ?: albumArtUri,
            albumArtBitmapData = if (useFileArt) null else albumArtBitmapData,
            lyrics = null,
            isLoadingLyrics = false,
            queue = queue.take(WIDGET_QUEUE_PREVIEW_LIMIT),
        )
    }

    fun isSongFavorite(songId: String?): Boolean {
        return songId != null && favoriteSongIds.contains(songId)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val playWhenReady = session.player.playWhenReady
        val playbackState = session.player.playbackState

        val shouldStartInForeground = startInForegroundRequired || (
            playWhenReady &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED
        )

        try {
            super.onUpdateNotification(session, shouldStartInForeground)
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "onUpdateNotification suppressed: ${e.message}")
        }
    }

    override fun startForegroundService(serviceIntent: Intent?): ComponentName? {
        // Android 12+ (API 31+): Media3 calls startForegroundService asynchronously
        // (e.g. after bitmap loading or Cast SDK callbacks). By that time the app may
        // already be in the background, causing ForegroundServiceStartNotAllowedException.
        // Do not fall back to startService(): on Android 12+ that turns the original
        // foreground-service exception into BackgroundServiceStartNotAllowedException,
        // which Media3 does not handle and crashes the process. If the service is
        // already foreground, Media3's subsequent startForeground() call will simply
        // update the notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                super.startForegroundService(serviceIntent)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService not allowed; ignoring redundant self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            } catch (e: BackgroundServiceStartNotAllowedException) {
                // Thrown when startForegroundService() itself is called while the app is in a
                // background-cached state (distinct from ForegroundServiceStartNotAllowedException).
                // Safe to swallow: the service is either already running or Media3 will retry.
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService blocked (app in background); ignoring self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            }
        }
        return super.startForegroundService(serviceIntent)
    }

    private fun refreshMediaSessionUi(session: MediaSession, force: Boolean = false) {
        val pendingSignature = buildMediaButtonPreferencesSignature(session)
        if (!force && pendingSignature == lastAppliedMediaButtonSignature) {
            return
        }

        mediaSessionButtonRefreshJob?.cancel()
        mediaSessionButtonRefreshJob = serviceScope.launch {
            if (!force) {
                delay(MEDIA_SESSION_BUTTON_DEBOUNCE_MS)
            }
            if (mediaSession !== session) {
                return@launch
            }

            val latestSignature = buildMediaButtonPreferencesSignature(session)
            if (latestSignature == lastAppliedMediaButtonSignature) {
                return@launch
            }

            val buttons = buildMediaButtonPreferences(session)
            // setMediaButtonPreferences triggers a notification update internally via
            // MediaControllerListener.onMediaButtonPreferencesChanged → onUpdateNotificationInternal,
            // which correctly determines if the service should run in foreground.
            // Do NOT manually call onUpdateNotification(session, false) here — that bypasses
            // Media3's shouldRunInForeground logic and can remove foreground status, leading to
            // ForegroundServiceStartNotAllowedException when async callbacks fire later.
            session.setMediaButtonPreferences(buttons)
            lastAppliedMediaButtonSignature = latestSignature
        }
    }

    private fun closeNotificationPlayer() {
        stopPlaybackAndUnload(
            reason = "notification_close_button",
            preservePlaybackSnapshot = true
        )
    }

    private fun stopPlaybackAndUnload(
        reason: String,
        preservePlaybackSnapshot: Boolean = true,
    ) {
        Timber.tag(TAG).d(
            "Stopping playback and unloading service. reason=%s",
            reason
        )
        isPlaybackUnloadInProgress = true
        followUpMediaSessionUiRefreshJob?.cancel()
        mediaSessionButtonRefreshJob?.cancel()
        followUpWidgetUpdateJob?.cancel()
        debouncedWidgetUpdateJob?.cancel()
        playbackSnapshotPersistJob?.cancel()

        val sessionToRelease = mediaSession
        val player = sessionToRelease?.player ?: engine.masterPlayer

        clearHeadsetReconnectResume()
        cancelDurationSleepTimerInternal()
        endOfTrackTimerSongId = null
        stopLiveProgressTracker()

        // Capture immutable unload state synchronously in memory before stopping the player,
        // then immediately release playback & foreground notification so UI controls stay instant.
        val snapshotToPersist = if (preservePlaybackSnapshot) {
            capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false)
        } else {
            null
        }
        val pausedInfo = lastWidgetPlayerInfo?.let { current ->
            current.copy(isPlaying = false).also { lastWidgetPlayerInfo = it }
        }

        if (reason == "notification_close_button") {
            editionHooks.leavePixelJamIfActive()
        }
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
        com.saurav.pixelmusic.data.service.wallpaper.MusicLiveWallpaperStateHolder.markPlaybackStopped(this)
        stopForeground(STOP_FOREGROUND_REMOVE)

        serviceScope.launch(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            try {
                kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                    runCatching {
                        if (preservePlaybackSnapshot) {
                            if (snapshotToPersist != null) {
                                userPreferencesRepository.setPlaybackQueueSnapshot(snapshotToPersist)
                            }
                        } else {
                            userPreferencesRepository.setPlaybackQueueSnapshot(null)
                        }
                    }.onFailure { e ->
                        Timber.tag(TAG).w(e, "Failed to persist playback snapshot during unload")
                    }

                    runCatching {
                        listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)
                    }

                    // Keep the last song visible in a paused state on widgets rather than blanking them
                    // so the user can tap Play from the widget to resume immediately.
                    if (pausedInfo != null) {
                        runCatching { updateGlanceWidgets(pausedInfo) }
                    }
                }
            } finally {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    stopSelf()
                }
            }
        }
    }

    private fun persistPlaybackSnapshotBlocking() {
        val snapshot = capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false) ?: return
        writePlaybackSnapshotBlocking(snapshot)
    }

    private fun clearPlaybackSnapshotBlocking() {
        writePlaybackSnapshotBlocking(null)
    }

    private fun writePlaybackSnapshotBlocking(snapshot: PlaybackQueueSnapshot?) {
        runCatching {
            runBlocking(Dispatchers.IO) {
                userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
            }
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to persist playback snapshot during unload")
        }
    }

    private fun refreshMediaSessionUiWithFollowUp(
        session: MediaSession,
        delayMs: Long = 250L
    ) {
        refreshMediaSessionUi(session, force = true)
        followUpMediaSessionUiRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob = serviceScope.launch {
            delay(delayMs)
            if (mediaSession === session) {
                refreshMediaSessionUi(session)
            }
        }
    }

    private fun updateManualShuffleState(
        session: MediaSession,
        enabled: Boolean,
        broadcast: Boolean
    ) {
        val changed = isManualShuffleEnabled != enabled
        isManualShuffleEnabled = enabled
        session.player.shuffleModeEnabled = enabled
        
        if (persistentShuffleEnabled) {
            serviceScope.launch {
                userPreferencesRepository.setShuffleOn(enabled)
            }
        }

        if (broadcast && changed) {
            val args = Bundle().apply {
                putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, enabled)
            }
            session.broadcastCustomCommand(
                SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE, Bundle.EMPTY),
                args
            )
        }
        refreshMediaSessionUi(session)
        requestWidgetFullUpdate(force = true)
    }

    private var isApplyingShuffleOrder = false
    private var lastShuffleTimelineSize = -1
    private var lastShuffleFirstItemId: String? = null
    private var lastShuffleMediaItemIds: List<String>? = null

    private fun clearLastShuffleTimelineCache() {
        lastShuffleTimelineSize = -1
        lastShuffleFirstItemId = null
        lastShuffleMediaItemIds = null
    }

    private fun getMediaItemIds(player: Player): List<String> {
        val count = player.mediaItemCount
        return List(count) { idx -> player.getMediaItemAt(idx).mediaId }
    }

    private fun applyCurrentFirstShuffleOrder() {
        if (isApplyingShuffleOrder) return
        val player = mediaSession?.player ?: engine.masterPlayer
        val count = player.mediaItemCount
        if (count <= 1) return

        isApplyingShuffleOrder = true
        try {
            val shuffledIndices = IntArray(count) { it }
            (player as? androidx.media3.exoplayer.ExoPlayer)?.setShuffleOrder(
                androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(shuffledIndices, System.currentTimeMillis())
            )
        } finally {
            isApplyingShuffleOrder = false
        }
    }

    private fun setCurrentSongFavoriteState(
        session: MediaSession,
        targetFavoriteState: Boolean
    ): ListenableFuture<SessionResult> {
        val songId = session.player.currentMediaItem?.mediaId
            ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN))

        val isCurrentlyFavorite = favoriteSongIds.contains(songId)
        if (isCurrentlyFavorite == targetFavoriteState) {
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate(force = true)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        favoriteSongIds = if (targetFavoriteState) {
            favoriteSongIds + songId
        } else {
            favoriteSongIds - songId
        }

        refreshMediaSessionUi(session)
        requestWidgetFullUpdate(force = true)

        serviceScope.launch {
            Timber.tag("MusicService")
                .d("Applying favorite=$targetFavoriteState for songId: $songId")
            musicRepository.setFavoriteStatus(songId, targetFavoriteState)
            
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate(force = true)
        }

        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    private data class ContextQueueResolution(
        val mediaItems: MutableList<MediaItem>,
        val startIndex: Int
    )

    private fun controllerKey(controller: MediaSession.ControllerInfo): String {
        return "${controller.packageName}:${controller.uid}"
    }

    private fun rememberLastBrowsedParent(controller: MediaSession.ControllerInfo, parentId: String) {
        synchronized(controllerLastBrowsedParent) {
            controllerLastBrowsedParent[controllerKey(controller)] = parentId
        }
    }

    private fun getLastBrowsedParent(controller: MediaSession.ControllerInfo): String? {
        return synchronized(controllerLastBrowsedParent) {
            controllerLastBrowsedParent[controllerKey(controller)]
        }
    }

    private fun clearLastBrowsedParent(controller: MediaSession.ControllerInfo) {
        synchronized(controllerLastBrowsedParent) {
            controllerLastBrowsedParent.remove(controllerKey(controller))
        }
    }

    private suspend fun resolveContextQueueForRequestedItem(
        requestedItem: MediaItem,
        controller: MediaSession.ControllerInfo
    ): ContextQueueResolution? {
        var contextType = requestedItem.mediaMetadata.extras
            ?.getString(AutoMediaBrowseTree.CONTEXT_TYPE_EXTRA)
        var contextId = requestedItem.mediaMetadata.extras
            ?.getString(AutoMediaBrowseTree.CONTEXT_ID_EXTRA)

        if (contextType.isNullOrBlank()) {
            val parentId = requestedItem.mediaMetadata.extras
                ?.getString(AutoMediaBrowseTree.CONTEXT_PARENT_ID_EXTRA)
                ?: getLastBrowsedParent(controller)
            val parentContext = parentId?.let { resolveAutoContextFromParentId(it) }
            contextType = parentContext?.first
            contextId = parentContext?.second
        }

        if (contextType.isNullOrBlank()) {
            return null
        }

        val queueSongs = autoMediaBrowseTree.getSongsForContext(contextType, contextId)
        if (queueSongs.isEmpty()) {
            return null
        }

        val startIndex = queueSongs.indexOfFirst { it.id == requestedItem.mediaId }
        if (startIndex < 0) {
            return null
        }

        val queueMediaItems = queueSongs.map { song ->
            MediaItemBuilder.buildForExternalController(this, song)
        }.toMutableList()

        return ContextQueueResolution(
            mediaItems = queueMediaItems,
            startIndex = startIndex
        )
    }

    private var autoLyricBaseMediaId: String? = null
    private var autoLyricBaseSubtitle: CharSequence? = null
    private var autoLyricBaseAlbumTitle: CharSequence? = null

    private fun applyAutoLyricLineToCurrentItem(player: Player, lyricLine: String?) {
        val currentIndex = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem ?: return
        if (currentIndex < 0 || currentIndex >= player.mediaItemCount) return

        if (autoLyricBaseMediaId != currentItem.mediaId) {
            autoLyricBaseMediaId = currentItem.mediaId
            autoLyricBaseSubtitle = currentItem.mediaMetadata.subtitle
            autoLyricBaseAlbumTitle = currentItem.mediaMetadata.albumTitle
        }

        val activeLyric = lyricLine?.takeIf { it.isNotBlank() }
        val targetSubtitle = activeLyric ?: autoLyricBaseSubtitle
        val targetAlbumTitle = activeLyric ?: autoLyricBaseAlbumTitle
        if (
            currentItem.mediaMetadata.subtitle == targetSubtitle &&
            currentItem.mediaMetadata.albumTitle == targetAlbumTitle
        ) {
            return
        }

        val updatedMetadata = currentItem.mediaMetadata.buildUpon()
            .setSubtitle(targetSubtitle)
            .setAlbumTitle(targetAlbumTitle)
            .build()
        val updatedItem = currentItem.buildUpon()
            .setMediaMetadata(updatedMetadata)
            .build()
        player.replaceMediaItem(currentIndex, updatedItem)
    }

    private suspend fun resolveShuffledQueueForRequestedItem(
        requestedItem: MediaItem
    ): ContextQueueResolution? {
        if (!requestedItem.mediaId.startsWith(AutoMediaBrowseTree.SHUFFLE_ALL_PREFIX)) {
            return null
        }
        val targetParentId = requestedItem.mediaId.removePrefix(AutoMediaBrowseTree.SHUFFLE_ALL_PREFIX)
        val context = autoMediaBrowseTree.resolveContextFromParent(targetParentId) ?: return null
        val songs = autoMediaBrowseTree.getSongsForContext(context.first, context.second)
        if (songs.isEmpty()) return null

        val shuffledItems = songs.shuffled()
            .map { song -> MediaItemBuilder.buildForExternalController(this, song) }
            .toMutableList()
        return ContextQueueResolution(mediaItems = shuffledItems, startIndex = 0)
    }

    private suspend fun resolveMediaItemsByIds(
        requestedItems: List<MediaItem>
    ): TrustedMediaItemsResolution {
        val songIds = requestedItems.map { it.mediaId }
        val songs = musicRepository.getSongsByIdsOnce(songIds)
        val songMap = songs.associateBy { it.id }

        return resolveMediaItemsWithTrustedArtworkGrants(requestedItems) { mediaId ->
            val resolvedSong = songMap[mediaId] ?: autoMediaBrowseTree.findCachedOnlineSong(mediaId)
            resolvedSong?.let { song ->
                MediaItemBuilder.buildForExternalController(this, song)
            }
        }
    }

    private fun grantArtworkUriPermissions(
        targetPackage: String,
        mediaItems: List<MediaItem>
    ) {
        if (targetPackage.isBlank()) return

        val providerAuthority = "$packageName.provider"
        val artworkAuthority = "$packageName.artwork"
        mediaItems.forEach { mediaItem ->
            val artworkUri = resolveArtworkUri(mediaItem.mediaMetadata) ?: return@forEach
            val authority = artworkUri.authority
            if (artworkUri.scheme?.lowercase() != "content" || 
                (authority != providerAuthority && authority != artworkAuthority)
            ) {
                return@forEach
            }

            runCatching {
                grantUriPermission(targetPackage, artworkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onFailure { error ->
                Timber.tag(TAG).w(
                    error,
                    "Failed to grant artwork URI permission to package=%s uri=%s",
                    targetPackage,
                    artworkUri
                )
            }
        }
    }

    private fun grantArtworkPermissionsForCurrentSong(mediaItem: MediaItem? = null) {
        val currentItem = mediaItem ?: mediaSession?.player?.currentMediaItem ?: return
        val targetPackages = LinkedHashSet<String>().apply {
            add("com.android.systemui")
            add("com.miui.systemui")
            add("com.miui.miwallpaper")
            add("com.miui.aod")
            add("com.miui.player")
            add("com.xiaomi.xmsf")
            add("com.miui.notification")
            add("com.miui.home")
            add("com.miui.personalassistant")
            add("com.android.settings")
            // Other vendor system UIs for general robustness:
            add("com.huawei.systemui")
            add("com.huawei.aod")
            add("com.huawei.android.totemweather")
            add("com.samsung.android.app.aodservice")
            add("com.sec.android.systemui")
            add("com.oneplus.aod")
            add("com.oppo.aod")
            mediaSession?.connectedControllers?.forEach { controller ->
                if (controller.packageName.isNotBlank()) {
                    add(controller.packageName)
                }
            }
        }
        targetPackages.forEach { pkg ->
            grantArtworkUriPermissions(pkg, listOf(currentItem))
        }
    }

    private fun resolveAutoContextFromParentId(parentId: String): Pair<String, String?>? {
        return autoMediaBrowseTree.resolveContextFromParent(parentId)
    }

    private fun buildMediaButtonPreferencesSignature(session: MediaSession): String {
        val player = session.player
        return buildString {
            append(player.currentMediaItem?.mediaId.orEmpty())
            append('|')
            append(isSongFavorite(player.currentMediaItem?.mediaId))
            append('|')
            append(isManualShuffleEnabled)
            append('|')
            append(player.repeatMode)
        }
    }

    private fun buildMediaButtonPreferences(session: MediaSession): List<CommandButton> {
        val player = session.player
        val songId = player.currentMediaItem?.mediaId
        val isFavorite = isSongFavorite(songId)
        val likeButton = CommandButton.Builder(
            if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName("Like")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_LIKE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val shuffleOn = isManualShuffleEnabled
        val shuffleCommandAction = if (shuffleOn) {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF
        } else {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON
        }
        val shuffleButton = CommandButton.Builder(
            if (shuffleOn) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
        )
            .setDisplayName("Shuffle")
            .setSessionCommand(SessionCommand(shuffleCommandAction, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val repeatButton = CommandButton.Builder(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                else -> CommandButton.ICON_REPEAT_OFF
            }
        )
            .setDisplayName("Repeat")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.rounded_close_24)
            .setDisplayName(getString(R.string.close_notification_player))
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        // Let Media3 provide the primary previous/play-next transport buttons from player
        // commands instead of advertising custom back/forward slots here. When custom
        // SLOT_BACK/SLOT_FORWARD buttons are present, Media3 strips the legacy
        // ACTION_SKIP_TO_PREVIOUS/NEXT flags from PlaybackStateCompat, which causes some
        // OEM compact system players (including ColorOS Control Center) to gray out skip.
        return listOf(likeButton, closeButton, shuffleButton, repeatButton)
    }

    // ------------------------
    // Counted Play Controls
    // ------------------------
    fun startCountedPlay(count: Int) {
        val player = engine.masterPlayer
        val currentItem = player.currentMediaItem ?: return

        stopCountedPlay()  // reset previous

        countedPlayTarget = count
        countedPlayCount = 1
        countedOriginalId = currentItem.mediaId
        countedPlayActive = true

        // Force repeat-one
        player.repeatMode = Player.REPEAT_MODE_ONE

        val listener = object : Player.Listener {

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (!countedPlayActive) return

                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    countedPlayCount++

                    if (countedPlayCount > countedPlayTarget) {
                        player.pause()
                        stopCountedPlay()
                        return
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!countedPlayActive) return

                // If user manually changes the song -> cancel
                if (mediaItem?.mediaId != countedOriginalId) {
                    stopCountedPlay()
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                // User explicitly changed repeat mode while counted play is active:
                // cancel counted play and accept the new mode instead of fighting back.
                if (countedPlayActive && repeatMode != Player.REPEAT_MODE_ONE) {
                    stopCountedPlay(restoreRepeatMode = false)
                }
            }
        }

        countedPlayListener = listener
        player.addListener(listener)
    }

    fun stopCountedPlay(restoreRepeatMode: Boolean = true) {
        if (!countedPlayActive) return

        countedPlayActive = false
        countedPlayTarget = 0
        countedPlayCount = 0
        countedOriginalId = null

        countedPlayListener?.let {
            engine.masterPlayer.removeListener(it)
        }
        countedPlayListener = null

        // Restore normal repeat mode (OFF) only when not triggered by a user repeat-mode change
        if (restoreRepeatMode) {
            engine.masterPlayer.repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    /**
     * Bridges a suspend block into a [ListenableFuture] for Media3 callback methods.
     */
    private fun <T> CoroutineScope.future(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        launch(Dispatchers.IO) {
            try {
                future.set(block())
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }

    /**
     * Forces OEM Equalizers (DeepField, Dolby Atmos, Dirac) to stay attached
     * to our active audio session across track changes and crossfades.
     */
    private fun notifySystemEqualizer(audioSessionId: Int) {
        if (audioSessionId == 0 || audioSessionId == androidx.media3.common.C.AUDIO_SESSION_ID_UNSET) return
        externalAudioEffectSession.open(audioSessionId)
    }

// --- LIVE PROGRESS TRACKER FOR DYNAMIC ISLAND ---

    private var liveProgressTickerJob: Job? = null

    private fun startLiveProgressTracker() {
        if (!isDynamicIslandEnabled) return
        if (liveProgressTickerJob?.isActive == true) {
            triggerLiveProgressTrackerUpdate()
            return
        }
        liveProgressTickerJob = serviceScope.launch {
            while (true) {
                try {
                    triggerLiveProgressTrackerUpdate()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Timber.tag(TAG).w(e, "Failed to update live progress notification")
                }
                delay(1000L)
            }
        }
    }

    private fun stopLiveProgressTracker() {
        liveProgressTickerJob?.cancel()
        liveProgressTickerJob = null
        LiveNotificationHelper.dismissLiveNotification(this)
    }

    private fun triggerLiveProgressTrackerUpdate() {
        if (!isDynamicIslandEnabled) {
            stopLiveProgressTracker()
            return
        }

        val player = mediaSession?.player ?: engine.masterPlayer

        if (player.isPlaying) {
            LiveNotificationHelper.createNotificationChannel(this)

            val positionMs = player.currentPosition.coerceAtLeast(0L)
            val durationMs = if (player.duration != androidx.media3.common.C.TIME_UNSET && player.duration > 0) {
                player.duration
            } else {
                player.currentMediaItem?.mediaMetadata?.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L) ?: 0L
            }

            val title = player.currentMediaItem?.mediaMetadata?.title?.toString() ?: "PixelMusic"
            val artist = player.currentMediaItem?.mediaMetadata?.artist?.toString() ?: "Playing"
            val artworkData = lastWidgetPlayerInfo?.albumArtBitmapData

            LiveNotificationHelper.updateLiveNotification(
                context = this@MusicService,
                title = title,
                artist = artist,
                positionMs = positionMs,
                durationMs = durationMs,
                artworkData = artworkData,
                style = dynamicIslandStyle
            )
        } else if (!player.playWhenReady || player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
            stopLiveProgressTracker()
        }
    }
}

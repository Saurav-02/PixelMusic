package com.saurav.pixelmusic

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.ImageLoader
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import coil.ImageLoaderFactory
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.repository.ArtistImageRepository
import com.saurav.pixelmusic.presentation.viewmodel.LibraryStateHolder
import com.saurav.pixelmusic.presentation.viewmodel.ThemeStateHolder
import com.saurav.pixelmusic.utils.AlbumArtCacheManager
import com.saurav.pixelmusic.utils.AlbumArtUtils
import com.saurav.pixelmusic.utils.CrashHandler
import com.saurav.pixelmusic.utils.AppLocaleManager
import com.saurav.pixelmusic.utils.PixelLogger
import com.saurav.pixelmusic.utils.PixelHttpLoggingInterceptor
import com.saurav.pixelmusic.utils.MediaItemBuilder
import com.saurav.pixelmusic.utils.MediaMetadataRetrieverPool
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.utils.UpdateWorker




@HiltAndroidApp
class PixelMusicApplication : Application(), ImageLoaderFactory, Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var imageLoader: dagger.Lazy<ImageLoader>

    @Inject
    lateinit var localArtworkCoilFetcherFactory: dagger.Lazy<com.saurav.pixelmusic.data.image.LocalArtworkCoilFetcher.Factory>

    @Inject
    lateinit var themeStateHolder: dagger.Lazy<ThemeStateHolder>

    @Inject
    lateinit var artistImageRepository: dagger.Lazy<ArtistImageRepository>

    @Inject
    lateinit var libraryStateHolder: dagger.Lazy<LibraryStateHolder>

    @Inject
    lateinit var userPreferencesRepository: dagger.Lazy<UserPreferencesRepository>

    @Inject
    lateinit var editionHooks: dagger.Lazy<EditionHooks>

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // AÑADE EL COMPANION OBJECT
    companion object {
        const val NOTIFICATION_CHANNEL_ID = "pixelmusic_music_channel"
    }

    private val appLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            libraryStateHolder.get().restoreAfterTrimIfNeeded()
            
            // 1. Get the current day (Days since epoch)
            val currentDay = java.lang.System.currentTimeMillis() / (1000 * 60 * 60 * 24)
            
            // 2. Access a simple SharedPreferences file just for updates
            val prefs = getSharedPreferences("PixelMusicUpdatePrefs", Context.MODE_PRIVATE)
            val lastCheckDay = prefs.getLong("last_check_day", 0)

            // 3. If the app hasn't checked today, run it and save the new day
            if (currentDay != lastCheckDay) {
                prefs.edit().putLong("last_check_day", currentDay).apply()

                val oneTimeCheck = OneTimeWorkRequestBuilder<UpdateWorker>().build()
                WorkManager.getInstance(this@PixelMusicApplication).enqueueUniqueWork(
                    "AppOpenUpdateCheck",
                    ExistingWorkPolicy.REPLACE,
                    oneTimeCheck
                )
            }
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(base))
    }

override fun onCreate() {
    super.onCreate()

    // Unconditional — prints even if PixelLogger.init somehow fails.
    android.util.Log.e("PM-BOOT", "Application.onCreate entered")

    // 1. Init the logger sink FIRST (before anything else may log)
    PixelLogger.init(this)

// 2. Observe the verbose-logging toggle and drive PixelLogger
startupScope.launch {
    try {
        userPreferencesRepository.get().verboseLoggingEnabledFlow.collect { enabled ->
            PixelLogger.setEnabled(enabled)
        }
    } catch (t: Throwable) {
        android.util.Log.e("PM-BOOT", "verboseLogging collector crashed", t)
    }
}

    MediaItemBuilder.initialize(this)

    com.saurav.pixelmusic.data.service.wallpaper.MusicLiveWallpaperStateHolder.initialize(this)
    // Music Live Wallpaper needs Android 12+; defer PackageManager IPC off the main startup thread.
    startupScope.launch {
        runCatching {
            packageManager.setComponentEnabledSetting(
                android.content.ComponentName(
                    this@PixelMusicApplication,
                    com.saurav.pixelmusic.data.service.wallpaper.MusicLiveWallpaperService::class.java
                ),
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                } else {
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                android.content.pm.PackageManager.DONT_KILL_APP
            )
        }
    }

    val smartImageEntryPoint = dagger.hilt.android.EntryPointAccessors.fromApplication(
        this,
        com.saurav.pixelmusic.presentation.components.SmartImageEntryPoint::class.java
    )
    smartImageEntryPoint.connectivityStateHolder().initialize()
    com.saurav.pixelmusic.presentation.components.SmartImageCache.initialize(
        smartImageEntryPoint.connectivityStateHolder(),
        smartImageEntryPoint.userPreferencesRepository()
    )

        val hooks = editionHooks.get()
        com.saurav.pixelmusic.edition.EditionHooksRegistry.instance = hooks
        hooks.onAppCreate(this, startupScope, userPreferencesRepository.get())

        // Benchmark variant intentionally restarts/kills app process during tests.
        // Avoid persisting those events as user-facing crash reports.
        if (BuildConfig.BUILD_TYPE != "benchmark") {
            CrashHandler.install(this)
        }

        Timber.uprootAll()
        Timber.plant(ReleaseTree())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "PixelMusic Music Playback",
                NotificationManager.IMPORTANCE_LOW
            )
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)

        // DNS pre-warming
        startupScope.launch {
            try {
                java.net.InetAddress.getAllByName("music.youtube.com")
                java.net.InetAddress.getAllByName("googlevideo.com")
            } catch (e: Exception) {
                Timber.w(e, "DNS pre-warming failed")
            }
        }

        startupScope.launch {
            AlbumArtUtils.migrateLegacyCacheLocation(this@PixelMusicApplication)
            val savedLimit = runCatching {
                userPreferencesRepository.get().albumArtCacheLimitMbFlow.first()
            }.getOrNull()
            if (savedLimit != null) {
                AlbumArtCacheManager.configuredCacheLimitMb = savedLimit.toLong()
            }
        }

        // Schedule the daily update checker off the main thread to avoid WorkManager SQLite init on cold start
        startupScope.launch {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val updateRequest = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
                    .setConstraints(constraints)
                    .build()

                WorkManager.getInstance(this@PixelMusicApplication).enqueueUniquePeriodicWork(
                    "PixelMusicUpdateCheck",
                    ExistingPeriodicWorkPolicy.KEEP,
                    updateRequest
                )
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return imageLoader.get()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        trimUiMemory(level)
    }

    /**
     * Central UI-only memory cleanup invoked when the app UI hides or system memory is low.
     * Clears blur caches, glass backdrops, image memory cache, and idle UI buffers without
     * ever touching audio playback or DSP output.
     */
    @Suppress("DEPRECATION")
    private fun trimUiMemory(level: Int) {
        val isUiHidden = level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        // Always trim Coil's RAM cache when the UI goes to the background so LMKD doesn't kill playback.
        imageLoader.get().memoryCache?.trimMemory(level)
        val isModerateOrHigher = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            isUiHidden
        val isLowOrHidden = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            isUiHidden

        if (isModerateOrHigher) {
            themeStateHolder.get().trimMemory(level)
        }

        if (isLowOrHidden) {
            com.saurav.pixelmusic.ui.blur.GlassBackdropRegistry.discardAll()
            com.saurav.pixelmusic.ui.blur.BlurEffectCache.clear()
            if (!isUiHidden && (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
            ) {
                imageLoader.get().memoryCache?.clear()
            }
            artistImageRepository.get().clearCache()
            MediaMetadataRetrieverPool.clear()
        }

        libraryStateHolder.get().trimMemory(level)
    }

    // 3. Sobrescribe el método para proveer la configuración de WorkManager
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

}

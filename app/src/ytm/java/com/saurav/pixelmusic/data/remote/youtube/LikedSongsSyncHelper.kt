package com.saurav.pixelmusic.data.remote.youtube

import android.content.Context
import com.saurav.pixelmusic.data.worker.YouTubeLibrarySyncManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LikedSongsSyncHelperEntryPoint {
    fun pixelMusicDatabase(): com.saurav.pixelmusic.data.database.PixelMusicDatabase
    fun musicDao(): com.saurav.pixelmusic.data.database.MusicDao
    fun favoritesDao(): com.saurav.pixelmusic.data.database.FavoritesDao
    fun youtubeLibrarySyncManager(): YouTubeLibrarySyncManager
}

object LikedSongsSyncHelper {
    fun syncLikedSongsIfNeeded(context: Context, scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val entryPoint = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    LikedSongsSyncHelperEntryPoint::class.java
                )
                entryPoint.youtubeLibrarySyncManager().syncSongsAndLikes()
            }
        }
    }
}

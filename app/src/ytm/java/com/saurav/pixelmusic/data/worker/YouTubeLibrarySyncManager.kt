package com.saurav.pixelmusic.data.worker

import android.content.Context
import androidx.room.withTransaction
import com.saurav.pixelmusic.data.database.AlbumEntity
import com.saurav.pixelmusic.data.database.ArtistEntity
import com.saurav.pixelmusic.data.database.FavoritesDao
import com.saurav.pixelmusic.data.database.FavoritesEntity
import com.saurav.pixelmusic.data.database.MusicDao
import com.saurav.pixelmusic.data.database.PixelMusicDatabase
import com.saurav.pixelmusic.data.database.youtube.AppDatabase
import com.saurav.pixelmusic.data.model.youtube.PlaylistInfo
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.data.remote.youtube.upgradeThumbnailUrlToHighQuality
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.presentation.components.SourceSyncBeacon
import com.saurav.pixelmusic.presentation.components.SyncSourceType
import com.saurav.pixelmusic.presentation.viewmodel.SearchStateHolder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.AlbumItem
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.PlaylistItem
import saurav.shru.pixelmusic.innertube.models.SongItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue

/**
 * Bidirectional mirror sync of the signed-in YouTube Music account's library into the local Room DB.
 *
 * The YouTube account is the single source of truth: items removed/unliked/unsubscribed on the
 * account are dropped from library membership on sync. Cached songs from search/browse/playback
 * stay in the DB as cache rows with in_library = 0 and never leak into Library tabs.
 */
@Singleton
class YouTubeLibrarySyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pixelMusicDatabase: PixelMusicDatabase,
    private val musicDao: MusicDao,
    private val favoritesDao: FavoritesDao,
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
) {

    private val syncMutex = Mutex()
    private val syncPrefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    companion object {
        private const val TAG = "YTLibSync"
        private const val PREFS_NAME = "yt_lib_sync_prefs"
        private const val KEY_INITIAL_SYNC_DONE = "initial_sync_done"
        private const val LIKED_SONGS_PLAYLIST = "LM"
        private const val BROWSE_SUBSCRIPTIONS = "FEmusic_library_corpus_artists"
        private const val BROWSE_LIBRARY_ARTISTS = "FEmusic_library_corpus_track_artists"
        private const val BROWSE_LIBRARY_SONGS = "FEmusic_liked_videos"
        private const val BROWSE_LIBRARY_ALBUMS = "FEmusic_liked_albums"
        private const val BROWSE_LIBRARY_PLAYLISTS = "FEmusic_liked_playlists"
        private const val BROWSE_SAVED_PODCASTS = "FEmusic_library_non_music_audio_list"
        private const val SQL_CHUNK_SIZE = 450
    }

    private suspend fun hasCompletedInitialSync(): Boolean {
        if (syncPrefs.getBoolean(KEY_INITIAL_SYNC_DONE, false)) return true
        if (musicDao.getAllYoutubeSongIds().isNotEmpty()) {
            syncPrefs.edit().putBoolean(KEY_INITIAL_SYNC_DONE, true).apply()
            return true
        }
        return false
    }

    /**
     * Performs a full bidirectional YouTube library sync.
     * When [force] is false (automatic startup checks), skips re-syncing once the initial
     * library sync has completed so opening the app does not repeatedly rewrite Room tables.
     * No-op if the user is not signed in to YouTube.
     */
    suspend fun syncNow(force: Boolean = true) = withContext(Dispatchers.IO) {
        if (YouTube.cookie.isNullOrBlank()) {
            Timber.tag(TAG).d("Skipping syncNow: no YouTube login cookie")
            return@withContext
        }
        if (!force && hasCompletedInitialSync()) {
            Timber.tag(TAG).d("Skipping startup YouTube sync (already synced; manual refresh only)")
            return@withContext
        }
        syncMutex.withLock {
            if (!force && hasCompletedInitialSync()) {
                return@withLock
            }
            var anySynced = false
            try {
                syncSubscribedArtists(emitBeacon = false)
                anySynced = true
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to sync subscribed artists")
            }
            try {
                syncSongsAndLikes(emitBeacon = false)
                anySynced = true
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to sync songs & likes")
            }
            try {
                syncSavedAlbums(emitBeacon = false)
                anySynced = true
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to sync saved albums")
            }
            try {
                syncPlaylistsAndPodcasts(emitBeacon = false)
                anySynced = true
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to sync playlists & podcasts")
            }
            if (anySynced) {
                syncPrefs.edit().putBoolean(KEY_INITIAL_SYNC_DONE, true).apply()
                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "YouTube Library Synced",
                    isUpload = false
                )
            }
        }
    }

    // ---------------------------------------------------------------------------
    // Subscribed artists (insert + update thumbnail + remove unsubscribed)
    // ---------------------------------------------------------------------------

    suspend fun syncSubscribedArtists(emitBeacon: Boolean = true) = withContext(Dispatchers.IO) {
        if (YouTube.cookie.isNullOrBlank()) return@withContext
        Timber.tag(TAG).d("Syncing subscribed & library artists from YouTube…")
        val allArtistItems = mutableListOf<ArtistItem>()
        var anySucceeded = false

        suspend fun fetchArtistCorpus(browseId: String) {
            val firstPage = YouTube.library(browseId).getOrNull() ?: return
            anySucceeded = true
            allArtistItems += firstPage.items.filterIsInstance<ArtistItem>()
            var continuation = firstPage.continuation
            var guard = 0
            while (continuation != null && guard < 40) {
                guard++
                val next = YouTube.libraryContinuation(continuation).getOrNull() ?: break
                allArtistItems += next.items.filterIsInstance<ArtistItem>()
                continuation = next.continuation
            }
        }

        fetchArtistCorpus(BROWSE_SUBSCRIPTIONS)
        fetchArtistCorpus(BROWSE_LIBRARY_ARTISTS)

        if (!anySucceeded) {
            Timber.tag(TAG).d("No artist library pages returned (user may not be logged in)")
            return@withContext
        }

        val dedupedArtists = allArtistItems.distinctBy { it.title.trim().lowercase() }
        val entities = dedupedArtists.map { item ->
            val id = ytArtistId(item.title)
            val highResThumb = upgradeThumbnailUrlToHighQuality(item.thumbnail)?.takeIf { it.isNotBlank() }
                ?: item.thumbnail?.takeIf { it.isNotBlank() }
            if (item.id.isNotBlank()) {
                SearchStateHolder.artistIdMap[id] = item.id
            }
            ArtistEntity(
                id = id,
                name = item.title,
                trackCount = 0,
                imageUrl = highResThumb,
                channelId = item.id,
                inLibrary = true
            )
        }

        val activeIds = entities.map { it.id }.distinct()
        pixelMusicDatabase.withTransaction {
            if (entities.isNotEmpty()) {
                musicDao.insertArtists(entities)
            }
            musicDao.clearAllYoutubeArtistsInLibrary()
            activeIds.chunked(SQL_CHUNK_SIZE).forEach { chunk ->
                musicDao.markArtistsInLibrary(chunk)
            }
        }

        // Batch subscribed artist IDs into a single DataStore write instead of per-artist writes
        val subscribedIds = buildSet(dedupedArtists.size * 2) {
            dedupedArtists.forEach { item ->
                add(ytArtistId(item.title).toString())
                if (item.id.isNotBlank()) {
                    add(item.id)
                }
            }
        }
        userPreferencesRepository.subscribeArtists(subscribedIds)

        Timber.tag(TAG).d("Reconciled ${activeIds.size} subscribed artists in DB")
        if (emitBeacon) {
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Synced YouTube Artists",
                subtitle = "${activeIds.size} artists",
                isUpload = false
            )
        }
    }

    // ---------------------------------------------------------------------------
    // Liked songs (LM) + Library songs (FEmusic_liked_videos)
    // ---------------------------------------------------------------------------

    suspend fun syncLikedSongs() = syncSongsAndLikes()

    suspend fun syncSongsAndLikes(emitBeacon: Boolean = true) = withContext(Dispatchers.IO) {
        if (YouTube.cookie.isNullOrBlank()) return@withContext
        Timber.tag(TAG).d("Syncing liked songs (LM) and library songs (FEmusic_liked_videos)…")

        // 1. Fetch all liked songs from playlist LM
        val likedItems = mutableListOf<SongItem>()
        val lmFirst = YouTube.playlist(LIKED_SONGS_PLAYLIST).getOrNull()
        val lmSucceeded = lmFirst != null
        if (lmFirst != null) {
            likedItems += lmFirst.songs
            var continuation = lmFirst.songsContinuation ?: lmFirst.continuation
            var guard = 0
            while (continuation != null && guard < 100) {
                guard++
                val next = YouTube.playlistContinuation(continuation).getOrNull() ?: break
                likedItems += next.songs
                continuation = next.continuation
            }
        }

        // 2. Fetch all library songs from FEmusic_liked_videos
        val libraryItems = mutableListOf<SongItem>()
        val libFirst = YouTube.library(BROWSE_LIBRARY_SONGS).getOrNull()
        val libSucceeded = libFirst != null
        if (libFirst != null) {
            libraryItems += libFirst.items.filterIsInstance<SongItem>()
            var continuation = libFirst.continuation
            var guard = 0
            while (continuation != null && guard < 100) {
                guard++
                val next = YouTube.libraryContinuation(continuation).getOrNull() ?: break
                libraryItems += next.items.filterIsInstance<SongItem>()
                continuation = next.continuation
            }
        }

        if (!lmSucceeded && !libSucceeded) {
            Timber.tag(TAG).d("Neither LM nor FEmusic_liked_videos returned data; skipping reconciliation")
            return@withContext
        }

        // Insert all fetched songs into cache table
        val combinedSongs = (likedItems + libraryItems)
            .distinctBy { it.id }
            .map { it.toNativeSong() }
        if (combinedSongs.isNotEmpty()) {
            musicRepository.insertYoutubeSongs(combinedSongs)
        }

        val likedNumericIds = likedItems.map { ytSongId(it.id) }.distinct()
        val libraryNumericIds = libraryItems.map { ytSongId(it.id) }.distinct()

        val allAccountLibrarySongIds = (likedNumericIds + libraryNumericIds).distinct()
        pixelMusicDatabase.withTransaction {
            // Reconcile favorites (only when LM succeeded)
            if (lmSucceeded) {
                val baseTimestamp = System.currentTimeMillis()
                val favoriteEntities = likedNumericIds.mapIndexed { index, numericId ->
                    FavoritesEntity(
                        songId = numericId,
                        isFavorite = true,
                        timestamp = baseTimestamp - index
                    )
                }
                favoritesDao.deleteAllYoutubeFavorites()
                if (favoriteEntities.isNotEmpty()) {
                    favoriteEntities.chunked(SQL_CHUNK_SIZE).forEach { chunk ->
                        favoritesDao.insertAll(chunk)
                    }
                }
                musicDao.clearAllYoutubeSongsFavoriteFlag()
                likedNumericIds.chunked(SQL_CHUNK_SIZE).forEach { chunk ->
                    musicDao.markSongsFavoriteFlag(chunk)
                }
            }

            // Reconcile in_library membership for songs
            if (lmSucceeded || libSucceeded) {
                musicDao.clearAllYoutubeSongsInLibrary()
            }
            allAccountLibrarySongIds.chunked(SQL_CHUNK_SIZE).forEach { chunk ->
                musicDao.markSongsInLibrary(chunk)
            }
        }
        if (lmSucceeded) {
            Timber.tag(TAG).d("Reconciled ${likedNumericIds.size} liked songs in DB")
        }
        Timber.tag(TAG).d("Reconciled ${allAccountLibrarySongIds.size} total library songs (LM=${likedNumericIds.size}, Library=${libraryNumericIds.size})")
        if (emitBeacon && (lmSucceeded || libSucceeded)) {
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Synced YouTube Liked Songs",
                subtitle = "${allAccountLibrarySongIds.size} tracks",
                isUpload = false
            )
        }
    }

    // ---------------------------------------------------------------------------
    // Saved albums (FEmusic_liked_albums)
    // ---------------------------------------------------------------------------

    suspend fun syncSavedAlbums(emitBeacon: Boolean = true) = withContext(Dispatchers.IO) {
        if (YouTube.cookie.isNullOrBlank()) return@withContext
        val firstPage = YouTube.library(BROWSE_LIBRARY_ALBUMS).getOrNull() ?: return@withContext
        val items = mutableListOf<AlbumItem>()
        items += firstPage.items.filterIsInstance<AlbumItem>()
        var continuation = firstPage.continuation
        var guard = 0
        while (continuation != null && guard < 50) {
            guard++
            val next = YouTube.libraryContinuation(continuation).getOrNull() ?: break
            items += next.items.filterIsInstance<AlbumItem>()
            continuation = next.continuation
        }

        val now = System.currentTimeMillis()
        val entities = items.map { item ->
            val albumId = ytAlbumId(item.title)
            val artistName = item.artists?.joinToString(", ") { it.name }.orEmpty().ifBlank { "Various Artists" }
            SearchStateHolder.albumIdMap[albumId] = item.browseId
            SearchStateHolder.albumNameMap[albumId] = item.title to artistName
            if (item.playlistId.isNotBlank()) {
                SearchStateHolder.albumPlaylistIdMap[albumId] = item.playlistId
            }
            AlbumEntity(
                id = albumId,
                title = item.title,
                artistName = artistName,
                artistId = ytArtistId(artistName),
                albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                songCount = 0,
                dateAdded = now,
                year = item.year ?: 0,
                inLibrary = true
            )
        }

        val activeIds = entities.map { it.id }.distinct()
        pixelMusicDatabase.withTransaction {
            if (entities.isNotEmpty()) {
                musicDao.insertAlbums(entities)
            }
            musicDao.clearAllYoutubeAlbumsInLibrary()
            activeIds.chunked(SQL_CHUNK_SIZE).forEach { chunk ->
                musicDao.markAlbumsInLibrary(chunk)
            }
        }
        Timber.tag(TAG).d("Reconciled ${activeIds.size} saved albums in DB")
        if (emitBeacon) {
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Synced YouTube Albums",
                subtitle = "${activeIds.size} albums",
                isUpload = false
            )
        }
    }

    // ---------------------------------------------------------------------------
    // Library playlists (FEmusic_liked_playlists) & Saved podcasts
    // ---------------------------------------------------------------------------

    suspend fun syncPlaylistsAndPodcasts(emitBeacon: Boolean = true) = withContext(Dispatchers.IO) {
        if (YouTube.cookie.isNullOrBlank()) return@withContext
        val playlistsPage = YouTube.library(BROWSE_LIBRARY_PLAYLISTS).getOrNull()
        val podcastsPage = YouTube.library(BROWSE_SAVED_PODCASTS).getOrNull()
        if (playlistsPage == null && podcastsPage == null) return@withContext

        val items = mutableListOf<PlaylistItem>()
        if (playlistsPage != null) {
            items += playlistsPage.items.filterIsInstance<PlaylistItem>()
            var continuation = playlistsPage.continuation
            var guard = 0
            while (continuation != null && guard < 40) {
                guard++
                val next = YouTube.libraryContinuation(continuation).getOrNull() ?: break
                items += next.items.filterIsInstance<PlaylistItem>()
                continuation = next.continuation
            }
        }
        if (podcastsPage != null) {
            items += podcastsPage.items.filterIsInstance<PlaylistItem>()
            var continuation = podcastsPage.continuation
            var guard = 0
            while (continuation != null && guard < 20) {
                guard++
                val next = YouTube.libraryContinuation(continuation).getOrNull() ?: break
                items += next.items.filterIsInstance<PlaylistItem>()
                continuation = next.continuation
            }
        }

        val repo = AppDatabase.getInstance(context).playlistRepository()
        val activeCleanIds = mutableSetOf<String>()

        items.forEach { item ->
            val cleanId = item.id.removePrefix("VL")
            if (cleanId.isNotBlank() && cleanId != "LM" && cleanId != "SE") {
                activeCleanIds.add(cleanId)
                val existing = repo.getPlaylistById(cleanId)
                val cover = upgradeThumbnailUrlToHighQuality(item.thumbnail).orEmpty()
                if (existing == null) {
                    repo.insertPlaylist(
                        PlaylistInfo(
                            id = cleanId,
                            title = item.title,
                            coverHref = cover
                        )
                    )
                } else if (existing.info.title != item.title || (cover.isNotBlank() && existing.info.coverHref != cover)) {
                    repo.insertPlaylist(
                        existing.info.copy(
                            title = item.title,
                            coverHref = cover.ifBlank { existing.info.coverHref }
                        )
                    )
                }
            }
        }

        // Remove playlists that were deleted or unliked on the account
        if (playlistsPage != null) {
            val storedPlaylists = repo.getAll()
            storedPlaylists.forEach { stored ->
                val storedId = stored.info.id
                if (storedId != "_downloaded_" && storedId !in activeCleanIds) {
                    repo.deleteFullPlaylist(storedId)
                }
            }
        }

        // Hydrate tracks for each synced playlist and batch native song inserts once at the end
        // to avoid triggering full-library Room invalidations on every playlist.
        val songDataSource = AppDatabase.getInstance(context).songRepository()
        val allPlaylistNativeSongs = mutableListOf<com.saurav.pixelmusic.data.model.Song>()
        activeCleanIds.forEach { cleanId ->
            runCatching {
                val page = YouTube.playlist(cleanId).getOrNull() ?: return@runCatching
                val allSongItems = mutableListOf<SongItem>()
                allSongItems += page.songs
                var cont = page.songsContinuation ?: page.continuation
                var guard = 0
                while (cont != null && guard < 20) {
                    guard++
                    val next = YouTube.playlistContinuation(cont).getOrNull() ?: break
                    allSongItems += next.songs
                    cont = next.continuation
                }
                val nativeSongs = allSongItems.map { it.toNativeSong() }
                if (nativeSongs.isNotEmpty()) {
                    allPlaylistNativeSongs += nativeSongs
                }
                val ytSongs = nativeSongs.map { s ->
                    com.saurav.pixelmusic.data.model.youtube.Song(
                        youtubeId = s.youtubeId ?: s.id.removePrefix("youtube_"),
                        title = s.title,
                        artist = s.artist,
                        thumbnailHref = s.albumArtUriString.orEmpty()
                    )
                }
                val existing = repo.getPlaylistById(cleanId)
                if (existing != null) {
                    repo.insertPlaylistWithSongsPreserving(
                        playlist = com.saurav.pixelmusic.data.model.youtube.Playlist(
                            info = existing.info.copy(
                                title = page.playlist.title.ifBlank { existing.info.title },
                                coverHref = upgradeThumbnailUrlToHighQuality(page.playlist.thumbnail)
                                    ?: existing.info.coverHref
                            ),
                            unsortedSongs = ytSongs,
                            crossRefs = ytSongs.mapIndexed { idx, s ->
                                com.saurav.pixelmusic.data.model.youtube.PlaylistSongCrossRef(
                                    playlistId = cleanId,
                                    songId = s.youtubeId,
                                    position = idx
                                )
                            }
                        ),
                        songDataSource = songDataSource
                    )
                }
            }
        }
        if (allPlaylistNativeSongs.isNotEmpty()) {
            musicRepository.insertYoutubeSongs(allPlaylistNativeSongs.distinctBy { it.id })
        }

        Timber.tag(TAG).d("Reconciled & hydrated ${activeCleanIds.size} library playlists & podcasts")
        if (emitBeacon) {
            SourceSyncBeacon.emit(
                source = SyncSourceType.YOUTUBE,
                title = "Synced YouTube Playlists",
                subtitle = "${activeCleanIds.size} playlists",
                isUpload = false
            )
        }
    }

    // ---------------------------------------------------------------------------
    // Stable ID helpers (must match MusicRepositoryImpl)
    // ---------------------------------------------------------------------------

    private fun ytSongId(youtubeId: String): Long =
        -(15_000_000_000_000L + youtubeId.hashCode().toLong().absoluteValue)

    private fun ytAlbumId(title: String): Long =
        -(16_000_000_000_000L + title.lowercase().hashCode().toLong().absoluteValue)

    private fun ytArtistId(name: String): Long =
        -(17_000_000_000_000L + name.lowercase().hashCode().toLong().absoluteValue)
}

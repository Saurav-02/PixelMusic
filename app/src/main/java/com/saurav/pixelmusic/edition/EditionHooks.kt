package com.saurav.pixelmusic.edition

import android.app.Application
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.cache.Cache
import com.saurav.pixelmusic.data.database.FavoritesDao
import com.saurav.pixelmusic.data.database.LocalPlaylistDao
import com.saurav.pixelmusic.data.database.MusicDao
import com.saurav.pixelmusic.data.model.Album
import com.saurav.pixelmusic.data.model.Artist
import android.content.SharedPreferences
import com.saurav.pixelmusic.data.model.JamHistoryEntry
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.SearchFilterType
import com.saurav.pixelmusic.data.model.SearchResultItem
import com.saurav.pixelmusic.data.model.Song
import kotlinx.coroutines.flow.Flow
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.repository.MusicRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import java.io.File

data class YoutubeArtistDetailsResult(
    val artist: Artist,
    val songs: List<Song>,
    val albums: List<Album>,
    val singles: List<Album>,
    val relatedArtists: List<Artist>
)

data class YoutubeAlbumDetailsResult(
    val album: Album?,
    val songs: List<Song>,
    val otherVersions: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val relatedSongs: List<Song> = emptyList(),
    val relatedAlbums: List<Album> = emptyList(),
    val relatedArtists: List<Artist> = emptyList()
)

data class ArtistBrowseMoreRef(val browseId: String, val params: String? = null)

data class ArtistAlbumSectionData(
    val albumId: Long,
    val title: String,
    val year: Int?,
    val albumArtUriString: String?,
    val browseId: String?
)

data class ArtistFullPageResult(
    val artist: Artist,
    val popularSongs: List<Song>,
    val albumSections: List<ArtistAlbumSectionData>,
    val singlesAndEPs: List<ArtistAlbumSectionData>,
    val description: String?,
    val subscriberCount: String?,
    val albumsMoreRef: ArtistBrowseMoreRef?,
    val singlesMoreRef: ArtistBrowseMoreRef?,
    val songsMoreRef: ArtistBrowseMoreRef?,
    val radioPlaylistId: String? = null,
    val radioVideoId: String? = null,
    val shufflePlaylistId: String? = null,
    val shuffleVideoId: String? = null
)

data class ArtistItemsPageResult(
    val albums: List<ArtistAlbumSectionData> = emptyList(),
    val songs: List<Song> = emptyList(),
    val continuation: String? = null
)

data class YtAccountSummary(
    val slot: Int,
    val name: String,
    val handle: String,
    val avatarUrl: String,
    val isPro: Boolean
)

data class YtQueueSettingsSummary(
    val preloadQueueEnabled: Boolean = false,
    val preloadQueueSize: Int = 3,
    val autoQueueEnabled: Boolean = true,
    val avoidRepetitiveSongs: Boolean = true
)

data class YtProfileSummary(
    val username: String = "",
    val handle: String = "",
    val avatarUrl: String = "",
    val isPro: Boolean = false
)

interface PlayerPixelJamBridge {
    val scope: CoroutineScope
    fun currentSong(): Song?
    fun currentQueue(): List<Song>
    fun currentPositionMs(): Long
    fun totalDurationMs(): Long
    fun isPlaying(): Boolean
    fun currentUserAvatarUrl(): String
    fun playSongs(songs: List<Song>, startSong: Song, queueName: String)
    fun addSongNextToQueue(song: Song)
    fun seekTo(positionMs: Long)
    fun playPause()
    fun sendToast(message: String, long: Boolean = false)
}

data class RadioNextResult(
    val songs: List<Song>,
    val videoId: String?,
    val playlistId: String?,
    val continuation: String?
)

interface EditionHooks {
    fun onAppCreate(
        app: Application,
        startupScope: CoroutineScope,
        userPreferencesRepository: UserPreferencesRepository
    )

    fun onServiceCreate(
        player: Player,
        context: Context,
        serviceScope: CoroutineScope
    )

    fun onServicePlayerStateChanged(
        isPlaying: Boolean,
        mediaItem: MediaItem?,
        durationMs: Long
    )

    fun onServiceDestroy(player: Player)

    fun leavePixelJamIfActive()

    fun getExoCacheOrNull(): Cache?

    fun getYoutubeStreamHeaders(url: String): Map<String, String>

    fun getStreamCacheKeySuffix(url: String): String

    fun evictExoCacheSpans(cleanYtId: String)

    fun clearAllYoutubeStreamCaches()

    fun invalidateYoutubeStreamCache(ytId: String)

    fun invalidateAndRefreshYoutubeSession(ytId: String)

    suspend fun resolveYoutubePlayerUrl(
        context: Context,
        youtubeId: String,
        title: String,
        artist: String,
        allowLocal: Boolean = true
    ): String?

    suspend fun resolveJioSaavnFallbackUrl(
        youtubeId: String,
        title: String,
        artist: String,
        durationMs: Long,
        preferKbps: Int = 160
    ): String?

    suspend fun resolveShareStreamCandidates(
        context: Context,
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        tryCandidate: suspend (label: String, url: String, headers: Map<String, String>) -> File?
    ): File?

    fun registerLocalFilePath(youtubeId: String, path: String)

    fun getCachedStreamMimeType(videoId: String): String?

    fun getHighResThumbnailUrl(url: String?): String?

    suspend fun fetchYoutubeSongs(context: Context): List<Song>

    suspend fun getSongByYoutubeId(context: Context, youtubeId: String): Song?

    suspend fun likeYoutubeVideo(youtubeId: String, isFavorite: Boolean)

    suspend fun updateYoutubePlaylist(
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
    )

    suspend fun addSongsToYoutubePlaylist(
        context: Context,
        playlistId: String,
        songIdsToAdd: List<String>,
        musicDao: MusicDao
    ): Boolean

    suspend fun syncYoutubeLibrary(force: Boolean = false)

    suspend fun syncYoutubeLikedSongs()

    suspend fun syncYoutubeFullWorker(
        context: Context,
        musicDao: MusicDao,
        favoritesDao: FavoritesDao,
        playlistPreferencesRepository: PlaylistPreferencesRepository,
        userPreferencesRepository: UserPreferencesRepository
    )

    suspend fun resolveOnlineTrackForAi(query: String): Song?

    suspend fun fetchRemotePlaylist(
        url: String,
        onProgress: (Int, Int) -> Unit
    ): Pair<String, List<Song>>?

    suspend fun saveInnerTubeTokens(cookieString: String, dataSyncId: String)

    fun hasYoutubeLoginCookie(): Boolean

    suspend fun fetchYoutubeHistory(): List<Song>

    suspend fun fetchYoutubePlaylistSongs(playlistId: String): List<Song>

    suspend fun fetchYoutubeAlbumSongs(browseId: String): Pair<Album?, List<Song>>?

    suspend fun fetchYoutubeAlbumDetails(browseId: String): YoutubeAlbumDetailsResult? =
        fetchYoutubeAlbumSongs(browseId)?.let { (album, songs) ->
            YoutubeAlbumDetailsResult(album = album, songs = songs)
        }

    suspend fun fetchYoutubeArtistDetails(browseId: String): YoutubeArtistDetailsResult?

    suspend fun fetchDailyMixYoutubeSupplement(
        seedSong: Song,
        existingIds: Set<String>,
        limit: Int,
        hideExplicit: Boolean,
        hideVideo: Boolean
    ): List<Song>

    suspend fun searchYoutube(
        query: String,
        filter: SearchFilterType,
        limit: Int = 20
    ): List<SearchResultItem>

    suspend fun getSearchSuggestions(query: String): List<String>

    suspend fun loadMoreSearch(
        query: String,
        filter: SearchFilterType
    ): List<SearchResultItem>

    suspend fun prefetchTopYoutubeSong(context: Context, song: Song)

    suspend fun getYoutubePlayableSong(videoId: String): Song?

    suspend fun getRadioQueueSongs(videoId: String?, playlistId: String?): List<Song>

    suspend fun getRelatedSongs(videoId: String): List<Song>

    suspend fun clearYoutubeDownloads(context: Context)

    suspend fun getYoutubeUsername(): String

    suspend fun getYoutubeAvatarUrl(): String

    val isPixelJamInRoom: StateFlow<Boolean>
    val isPixelJamPlaybackLocked: StateFlow<Boolean>

    fun setPendingPixelJamCode(code: String)

    fun openPixelJamSheet()

    fun closePixelJamSheet()

    suspend fun insertYoutubeSongsToYtDb(context: Context, songs: List<Song>)

    fun observeYoutubePlaylists(
        context: Context,
        coverPrefs: SharedPreferences,
        getOrCreateTimestamps: (String, Long, String, List<String>) -> Pair<Long, Long>
    ): Flow<List<Playlist>>

    suspend fun removeSongFromYoutubePlaylist(
        context: Context,
        playlistId: String,
        rawId: String,
        songIdToRemove: String
    )

    suspend fun fetchYoutubeSongDetailsForImport(
        youtubeId: String,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackDuration: Long = 0L,
        fallbackAlbum: String = "YouTube Music"
    ): Song

    suspend fun searchYoutubeSongForImport(
        title: String,
        artist: String,
        fallbackDuration: Long = 0L,
        fallbackAlbum: String = "YouTube Music"
    ): Song?

    suspend fun fetchYouTubeLinkPlaylistForImport(
        playlistId: String,
        musicRepository: MusicRepository,
        onProgress: (Int, Int, String, String) -> Unit
    ): Triple<String, List<Song>, String>?

    suspend fun fetchSpotifyLinkPlaylistForImport(
        playlistId: String,
        isAlbum: Boolean,
        isTrack: Boolean,
        musicRepository: MusicRepository,
        onProgress: (Int, Int, String, String) -> Unit
    ): Triple<String, List<Song>, Int>?

    suspend fun uploadPlaylistToYouTubeMusic(
        name: String,
        songs: List<Song>,
        onProgress: (Int, Int) -> Unit
    ): Result<String>

    fun onMainViewModelInit(scope: CoroutineScope)

    suspend fun fetchYoutubeLyrics(song: Song): String?

    fun onPlaybackSkip(songId: String)

    suspend fun resolveOnlineAlbumIdByQuery(albumTitle: String, artistName: String): String?

    suspend fun subscribeYoutubeChannel(browseId: String, subscribe: Boolean)

    suspend fun searchYoutubeArtistBrowseId(artistName: String): String?

    suspend fun loadYoutubeArtistMoreItems(browseId: String?, params: String?): List<Any>

    suspend fun fetchFullYoutubeArtistPage(browseId: String): ArtistFullPageResult?

    suspend fun fetchYoutubeArtistItems(ref: ArtistBrowseMoreRef): ArtistItemsPageResult?

    suspend fun fetchYoutubeArtistItemsContinuation(continuation: String): ArtistItemsPageResult?

    fun observeHasYoutubeLoginCookie(): Flow<Boolean>

    fun observeYoutubeQueueSettings(): Flow<YtQueueSettingsSummary>

    fun observeYoutubeProfile(): Flow<YtProfileSummary>

    fun observeYoutubeAccounts(): Flow<List<YtAccountSummary>>

    suspend fun switchYtAccount(slot: Int)

    suspend fun removeYtAccount(slot: Int): Boolean

    suspend fun getActiveYtAccountSlot(): Int

    suspend fun setYoutubePreloadQueueEnabled(enabled: Boolean)

    suspend fun setYoutubePreloadQueueSize(size: Int)

    suspend fun setYoutubeAutoQueueEnabled(enabled: Boolean)

    suspend fun setYoutubeAvoidRepetitiveSongs(enabled: Boolean)

    suspend fun createYoutubePlaylist(name: String, videoIds: List<String>? = null): Result<String>

    suspend fun deleteYoutubePlaylist(playlistId: String)

    suspend fun renameYoutubePlaylist(playlistId: String, newName: String)

    suspend fun addToYoutubePlaylist(playlistId: String, videoId: String)

    suspend fun removeFromYoutubePlaylistByVideoId(playlistId: String, videoId: String)

    suspend fun moveYoutubePlaylistSong(
        playlistId: String,
        setVideoId: String,
        successorSetVideoId: String?,
        predecessorSetVideoId: String?
    )

    suspend fun fetchYoutubePlaylistPageWithSetIds(
        playlistId: String,
        onPage: suspend (title: String, thumbnail: String?, songs: List<Song>, setVideoIds: List<String>) -> Unit
    ): Boolean

    val showPixelJamSheet: StateFlow<Boolean>

    fun attachPlayerPixelJamBridge(bridge: PlayerPixelJamBridge)

    fun blockTransportForPixelJamGuest(): Boolean

    fun stopPixelJamSyncLoop()

    fun leavePixelJamIfActiveFromDismiss(): Boolean

    fun observeYoutubeAutoQueueEnabled(): Flow<Boolean>

    suspend fun toggleYoutubeAutoQueueEnabled(current: Boolean)

    suspend fun fetchAllYoutubeSongsForAi(context: Context): List<Song>

    suspend fun generateLastFmMix(
        song: Song,
        onToast: (String) -> Unit
    ): List<Song>?

    suspend fun fetchRadioNext(
        videoId: String?,
        playlistId: String?,
        params: String?,
        minDurationSec: Int
    ): Result<RadioNextResult>

    suspend fun fetchArtistMoreSongs(
        ref: ArtistBrowseMoreRef,
        minDurationSec: Int
    ): List<Song>

    suspend fun fetchArtistRadioSongs(
        artistName: String,
        seedVideoId: String?,
        minDurationSec: Int
    ): List<Song>

    suspend fun resolveYoutubeVideoIdByQuery(query: String): String?

    fun resetAutoQueue()

    fun seedAutoQueue(videoId: String, playlistId: String?, continuation: String?)

    fun forceRefillAutoQueue()

    fun buildMixQueue(seedSong: Song, relatedSongs: List<Song>): List<Song>

    fun getCachedStreamBitrateAndMime(videoId: String, uriString: String): Pair<Int?, String?>

    suspend fun registerYoutubePlayback(videoId: String, playlistId: String?)

    suspend fun resolvePlayerErrorFallbackUrl(
        context: Context,
        song: Song,
        mediaId: String,
        currentUriStr: String
    ): String?

    suspend fun markYoutubeSongDownloaded(context: Context, videoId: String)

    suspend fun syncYoutubeLikedSongsIfLoggedIn()

    suspend fun syncYoutubeSavedAlbums() {}

    suspend fun syncYoutubePlaylists() {}

    suspend fun syncYoutubeSubscribedArtists() {}

    suspend fun subscribeYoutubeChannelResult(browseId: String, subscribe: Boolean): Boolean = false

    suspend fun updateYoutubeProfile(name: String, handle: String) {}

    suspend fun loginLastFm(
        usernameOrEmail: String,
        password: String,
        saveForAutoRelogin: Boolean = false
    ): Result<String>

    fun isLastFmWebLoggedIn(): Boolean = false

    fun isLastFmSessionExpired(): Boolean = false

    fun isLastFmAutoReloginEnabled(): Boolean = false

    fun hasLastFmSavedCredentials(): Boolean = false

    fun setLastFmAutoReloginEnabled(enabled: Boolean) {}

    suspend fun tryLastFmAutoRelogin(): Result<String> =
        Result.failure(UnsupportedOperationException("Not available in offline edition"))

    fun clearLastFmSession()

    fun refreshQuickPicks()

    fun savePixelJamDisplayName(name: String)

    suspend fun likeYoutubeVideoResult(youtubeId: String, isFavorite: Boolean): Boolean

    suspend fun likeYoutubePlaylist(playlistId: String, like: Boolean): Boolean = false

    suspend fun sendYoutubeFeedback(feedbackTokens: List<String>): Boolean = false

    suspend fun addToYoutubePlaylistResult(playlistId: String, videoId: String): String?

    suspend fun deleteYoutubeLocalPlaylist(context: Context, playlistId: String)

    suspend fun renameYoutubeLocalPlaylist(context: Context, playlistId: String, newName: String): Boolean

    fun onServicePlayerChanged(player: Player)

    fun resetAndReseedAutoQueue()

    fun onPlayerSeekTo(song: Song?, positionMs: Long, isPlaying: Boolean)

    fun observeJamHistory(): Flow<List<JamHistoryEntry>> = kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun clearJamHistory() {}

    suspend fun removeJamHistoryItem(videoId: String) {}

    suspend fun fetchYoutubeWrappedData(
        localSongs: List<Song>,
        localArtists: List<Artist>,
        localEventCount: Int
    ): YoutubeWrappedDataResult = YoutubeWrappedDataResult()
}

data class YoutubeWrappedDataResult(
    val songs: List<Song> = emptyList(),
    val events: List<com.saurav.pixelmusic.data.stats.PlaybackStatsRepository.PlaybackEvent> = emptyList(),
    val artistArtUrls: Map<String, String> = emptyMap()
)

object EditionHooksRegistry {
    @Volatile
    var instance: EditionHooks? = null
}

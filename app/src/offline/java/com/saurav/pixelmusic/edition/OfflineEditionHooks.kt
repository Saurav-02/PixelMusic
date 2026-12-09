package com.saurav.pixelmusic.edition

import android.app.Application
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.cache.Cache
import com.saurav.pixelmusic.data.database.FavoritesDao
import com.saurav.pixelmusic.data.database.LocalPlaylistDao
import com.saurav.pixelmusic.data.database.MusicDao
import android.content.SharedPreferences
import com.saurav.pixelmusic.data.model.Album
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.SearchFilterType
import com.saurav.pixelmusic.data.model.SearchResultItem
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.repository.MusicRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineEditionHooks @Inject constructor() : EditionHooks {
    override fun onAppCreate(
        app: Application,
        startupScope: CoroutineScope,
        userPreferencesRepository: UserPreferencesRepository
    ) = Unit

    override fun onServiceCreate(
        player: Player,
        context: Context,
        serviceScope: CoroutineScope
    ) = Unit

    override fun onServicePlayerStateChanged(
        isPlaying: Boolean,
        mediaItem: MediaItem?,
        durationMs: Long
    ) = Unit

    override fun onServiceDestroy(player: Player) = Unit

    override fun leavePixelJamIfActive() = Unit

    override fun getExoCacheOrNull(): Cache? = null

    override fun getYoutubeStreamHeaders(url: String): Map<String, String> = emptyMap()

    override fun getStreamCacheKeySuffix(url: String): String = ""

    override fun evictExoCacheSpans(cleanYtId: String) = Unit

    override fun clearAllYoutubeStreamCaches() = Unit

    override fun invalidateYoutubeStreamCache(ytId: String) = Unit

    override fun invalidateAndRefreshYoutubeSession(ytId: String) = Unit

    override suspend fun resolveYoutubePlayerUrl(
        context: Context,
        youtubeId: String,
        title: String,
        artist: String,
        allowLocal: Boolean
    ): String? = null

    override suspend fun resolveJioSaavnFallbackUrl(
        youtubeId: String,
        title: String,
        artist: String,
        durationMs: Long,
        preferKbps: Int
    ): String? = null

    override suspend fun resolveShareStreamCandidates(
        context: Context,
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        tryCandidate: suspend (label: String, url: String, headers: Map<String, String>) -> File?
    ): File? = null

    override fun registerLocalFilePath(youtubeId: String, path: String) = Unit

    override fun getCachedStreamMimeType(videoId: String): String? = null

    override fun getHighResThumbnailUrl(url: String?): String? = url

    override suspend fun fetchYoutubeSongs(context: Context): List<Song> = emptyList()

    override suspend fun getSongByYoutubeId(context: Context, youtubeId: String): Song? = null

    override suspend fun likeYoutubeVideo(youtubeId: String, isFavorite: Boolean) = Unit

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
    ) = Unit

    override suspend fun addSongsToYoutubePlaylist(
        context: Context,
        playlistId: String,
        songIdsToAdd: List<String>,
        musicDao: MusicDao
    ): Boolean = false

    override suspend fun syncYoutubeLibrary(force: Boolean) = Unit

    override suspend fun syncYoutubeLikedSongs() = Unit

    override suspend fun syncYoutubeFullWorker(
        context: Context,
        musicDao: MusicDao,
        favoritesDao: FavoritesDao,
        playlistPreferencesRepository: PlaylistPreferencesRepository,
        userPreferencesRepository: UserPreferencesRepository
    ) = Unit

    override suspend fun resolveOnlineTrackForAi(query: String): Song? = null

    override suspend fun fetchRemotePlaylist(
        url: String,
        onProgress: (Int, Int) -> Unit
    ): Pair<String, List<Song>>? = null

    override suspend fun saveInnerTubeTokens(cookieString: String, dataSyncId: String) = Unit

    override fun hasYoutubeLoginCookie(): Boolean = false

    override suspend fun fetchYoutubeHistory(): List<Song> = emptyList()

    override suspend fun fetchYoutubePlaylistSongs(playlistId: String): List<Song> = emptyList()

    override suspend fun fetchYoutubeAlbumSongs(browseId: String): Pair<Album?, List<Song>>? = null

    override suspend fun fetchYoutubeAlbumDetails(browseId: String): YoutubeAlbumDetailsResult? = null

    override suspend fun fetchYoutubeArtistDetails(browseId: String): YoutubeArtistDetailsResult? = null

    override suspend fun fetchDailyMixYoutubeSupplement(
        seedSong: Song,
        existingIds: Set<String>,
        limit: Int,
        hideExplicit: Boolean,
        hideVideo: Boolean
    ): List<Song> = emptyList()

    override suspend fun searchYoutube(
        query: String,
        filter: SearchFilterType,
        limit: Int
    ): List<SearchResultItem> = emptyList()

    override suspend fun getSearchSuggestions(query: String): List<String> = emptyList()

    override suspend fun loadMoreSearch(
        query: String,
        filter: SearchFilterType
    ): List<SearchResultItem> = emptyList()

    override suspend fun prefetchTopYoutubeSong(context: Context, song: Song) = Unit

    override suspend fun getYoutubePlayableSong(videoId: String): Song? = null

    override suspend fun getRadioQueueSongs(videoId: String?, playlistId: String?): List<Song> = emptyList()

    override suspend fun getRelatedSongs(videoId: String): List<Song> = emptyList()

    override suspend fun clearYoutubeDownloads(context: Context) = Unit

    override suspend fun getYoutubeUsername(): String = ""

    override suspend fun getYoutubeAvatarUrl(): String = ""

    override val isPixelJamInRoom: StateFlow<Boolean> = MutableStateFlow(false)
    override val isPixelJamPlaybackLocked: StateFlow<Boolean> = MutableStateFlow(false)

    override fun setPendingPixelJamCode(code: String) = Unit

    override fun openPixelJamSheet() = Unit

    override fun closePixelJamSheet() = Unit

    override suspend fun insertYoutubeSongsToYtDb(context: Context, songs: List<Song>) = Unit

    override fun observeYoutubePlaylists(
        context: Context,
        coverPrefs: SharedPreferences,
        getOrCreateTimestamps: (String, Long, String, List<String>) -> Pair<Long, Long>
    ): Flow<List<Playlist>> = flowOf(emptyList())

    override suspend fun removeSongFromYoutubePlaylist(
        context: Context,
        playlistId: String,
        rawId: String,
        songIdToRemove: String
    ) = Unit

    override suspend fun fetchYoutubeSongDetailsForImport(
        youtubeId: String,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackDuration: Long,
        fallbackAlbum: String
    ): Song = Song.emptySong().copy(
        id = "youtube_$youtubeId",
        title = fallbackTitle,
        artist = fallbackArtist,
        album = fallbackAlbum,
        duration = fallbackDuration,
        youtubeId = youtubeId
    )

    override suspend fun searchYoutubeSongForImport(
        title: String,
        artist: String,
        fallbackDuration: Long,
        fallbackAlbum: String
    ): Song? = null

    override suspend fun fetchYouTubeLinkPlaylistForImport(
        playlistId: String,
        musicRepository: MusicRepository,
        onProgress: (Int, Int, String, String) -> Unit
    ): Triple<String, List<Song>, String>? = null

    override suspend fun fetchSpotifyLinkPlaylistForImport(
        playlistId: String,
        isAlbum: Boolean,
        isTrack: Boolean,
        musicRepository: MusicRepository,
        onProgress: (Int, Int, String, String) -> Unit
    ): Triple<String, List<Song>, Int>? = null

    override suspend fun uploadPlaylistToYouTubeMusic(
        name: String,
        songs: List<Song>,
        onProgress: (Int, Int) -> Unit
    ): Result<String> = Result.failure(UnsupportedOperationException("Not available in offline edition"))

    override fun onMainViewModelInit(scope: CoroutineScope) = Unit

    override suspend fun fetchYoutubeLyrics(song: Song): String? = null

    override fun onPlaybackSkip(songId: String) = Unit

    override suspend fun resolveOnlineAlbumIdByQuery(albumTitle: String, artistName: String): String? = null

    override suspend fun subscribeYoutubeChannel(browseId: String, subscribe: Boolean) = Unit

    override suspend fun searchYoutubeArtistBrowseId(artistName: String): String? = null

    override suspend fun loadYoutubeArtistMoreItems(browseId: String?, params: String?): List<Any> = emptyList()

    override suspend fun fetchFullYoutubeArtistPage(browseId: String): ArtistFullPageResult? = null

    override suspend fun fetchYoutubeArtistItems(ref: ArtistBrowseMoreRef): ArtistItemsPageResult? = null

    override suspend fun fetchYoutubeArtistItemsContinuation(continuation: String): ArtistItemsPageResult? = null

    override fun observeHasYoutubeLoginCookie(): Flow<Boolean> = flowOf(false)

    override fun observeYoutubeQueueSettings(): Flow<YtQueueSettingsSummary> = flowOf(YtQueueSettingsSummary())

    override fun observeYoutubeProfile(): Flow<YtProfileSummary> = flowOf(YtProfileSummary())

    override fun observeYoutubeAccounts(): Flow<List<YtAccountSummary>> = flowOf(emptyList())

    override suspend fun switchYtAccount(slot: Int) = Unit

    override suspend fun removeYtAccount(slot: Int): Boolean = false

    override suspend fun getActiveYtAccountSlot(): Int = 0

    override suspend fun setYoutubePreloadQueueEnabled(enabled: Boolean) = Unit

    override suspend fun setYoutubePreloadQueueSize(size: Int) = Unit

    override suspend fun setYoutubeAutoQueueEnabled(enabled: Boolean) = Unit

    override suspend fun setYoutubeAvoidRepetitiveSongs(enabled: Boolean) = Unit

    override suspend fun createYoutubePlaylist(name: String, videoIds: List<String>?): Result<String> =
        Result.failure(UnsupportedOperationException("Not available in offline edition"))

    override suspend fun deleteYoutubePlaylist(playlistId: String) = Unit

    override suspend fun renameYoutubePlaylist(playlistId: String, newName: String) = Unit

    override suspend fun addToYoutubePlaylist(playlistId: String, videoId: String) = Unit

    override suspend fun removeFromYoutubePlaylistByVideoId(playlistId: String, videoId: String) = Unit

    override suspend fun moveYoutubePlaylistSong(
        playlistId: String,
        setVideoId: String,
        successorSetVideoId: String?,
        predecessorSetVideoId: String?
    ) = Unit

    override suspend fun fetchYoutubePlaylistPageWithSetIds(
        playlistId: String,
        onPage: suspend (title: String, thumbnail: String?, songs: List<Song>, setVideoIds: List<String>) -> Unit
    ): Boolean = false

    override val showPixelJamSheet: StateFlow<Boolean> = MutableStateFlow(false)

    override fun attachPlayerPixelJamBridge(bridge: PlayerPixelJamBridge) = Unit

    override fun blockTransportForPixelJamGuest(): Boolean = false

    override fun stopPixelJamSyncLoop() = Unit

    override fun leavePixelJamIfActiveFromDismiss(): Boolean = false

    override fun observeYoutubeAutoQueueEnabled(): Flow<Boolean> = flowOf(false)

    override suspend fun toggleYoutubeAutoQueueEnabled(current: Boolean) = Unit

    override suspend fun fetchAllYoutubeSongsForAi(context: Context): List<Song> = emptyList()

    override suspend fun generateLastFmMix(
        song: Song,
        onToast: (String) -> Unit
    ): List<Song>? = null

    override suspend fun fetchRadioNext(
        videoId: String?,
        playlistId: String?,
        params: String?,
        minDurationSec: Int
    ): Result<RadioNextResult> = Result.failure(UnsupportedOperationException("Not available in offline edition"))

    override suspend fun fetchArtistMoreSongs(
        ref: ArtistBrowseMoreRef,
        minDurationSec: Int
    ): List<Song> = emptyList()

    override suspend fun fetchArtistRadioSongs(
        artistName: String,
        seedVideoId: String?,
        minDurationSec: Int
    ): List<Song> = emptyList()

    override suspend fun resolveYoutubeVideoIdByQuery(query: String): String? = null

    override fun resetAutoQueue() = Unit

    override fun seedAutoQueue(videoId: String, playlistId: String?, continuation: String?) = Unit

    override fun forceRefillAutoQueue() = Unit

    override fun buildMixQueue(seedSong: Song, relatedSongs: List<Song>): List<Song> = listOf(seedSong) + relatedSongs

    override fun getCachedStreamBitrateAndMime(videoId: String, uriString: String): Pair<Int?, String?> = null to null

    override suspend fun registerYoutubePlayback(videoId: String, playlistId: String?) = Unit

    override suspend fun resolvePlayerErrorFallbackUrl(
        context: Context,
        song: Song,
        mediaId: String,
        currentUriStr: String
    ): String? = null

    override suspend fun markYoutubeSongDownloaded(context: Context, videoId: String) = Unit

    override suspend fun syncYoutubeLikedSongsIfLoggedIn() = Unit

    override suspend fun loginLastFm(
        usernameOrEmail: String,
        password: String,
        saveForAutoRelogin: Boolean
    ): Result<String> =
        Result.failure(UnsupportedOperationException("Not available in offline edition"))

    override fun clearLastFmSession() = Unit

    override fun refreshQuickPicks() = Unit

    override fun savePixelJamDisplayName(name: String) = Unit

    override suspend fun likeYoutubeVideoResult(youtubeId: String, isFavorite: Boolean): Boolean = false

    override suspend fun addToYoutubePlaylistResult(playlistId: String, videoId: String): String? = null

    override suspend fun deleteYoutubeLocalPlaylist(context: Context, playlistId: String) = Unit

    override suspend fun renameYoutubeLocalPlaylist(context: Context, playlistId: String, newName: String): Boolean = false

    override fun onServicePlayerChanged(player: Player) = Unit

    override fun resetAndReseedAutoQueue() = Unit

    override fun onPlayerSeekTo(song: Song?, positionMs: Long, isPlaying: Boolean) = Unit
}

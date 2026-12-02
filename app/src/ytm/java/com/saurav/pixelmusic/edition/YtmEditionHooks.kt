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
import com.saurav.pixelmusic.data.lastfm.LastFM
import com.saurav.pixelmusic.data.model.Album
import com.saurav.pixelmusic.data.model.Artist
import com.saurav.pixelmusic.data.model.ArtistRef
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.SearchFilterType
import com.saurav.pixelmusic.data.model.SearchResultItem
import com.saurav.pixelmusic.data.model.Song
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
import com.saurav.pixelmusic.data.remote.youtube.YoutubeHelper
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.data.remote.youtube.upgradeThumbnailUrlToHighQuality
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.data.session.PixelJamConnectionState
import com.saurav.pixelmusic.data.session.PixelJamManager
import com.saurav.pixelmusic.data.session.PixelJamPlaybackState
import com.saurav.pixelmusic.data.session.PixelJamPublicRoom
import com.saurav.pixelmusic.data.session.PixelJamRoomMode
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
import kotlinx.coroutines.flow.Flow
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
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
    private val youtubeLibrarySyncManager: dagger.Lazy<YouTubeLibrarySyncManager>,
    private val musicDao: MusicDao,
    private val favoritesDao: FavoritesDao,
    private val engagementDao: EngagementDao,
    private val userPreferencesRepository: UserPreferencesRepository
) : EditionHooks {

    private val hooksScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playerBridge: PlayerPixelJamBridge? = null
    private var pixelJamSyncJob: Job? = null
    private var searchContinuation: String? = null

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
    val pixelJamSyncDriftMs: StateFlow<Long> = MutableStateFlow(0L).asStateFlow()
    val pixelJamSavedDisplayName: StateFlow<String> = pixelJamManager.savedDisplayName

    override val isPixelJamInRoom: StateFlow<Boolean> = pixelJamManager.uiState
        .map { it is PixelJamUiState.InRoom }
        .stateIn(hooksScope, SharingStarted.Eagerly, pixelJamManager.uiState.value is PixelJamUiState.InRoom)

    override fun onAppCreate(
        app: Application,
        startupScope: CoroutineScope,
        userPreferencesRepository: UserPreferencesRepository
    ) {
        InnerTubeXPlayer.initialize(app)
        startupScope.launch(Dispatchers.IO) {
            runCatching {
                val settings = datastoreRepository.settings.first()
                val rawCookie = settings.cookies.toRawCookie()
                if (rawCookie.isNotBlank()) {
                    YouTube.cookie = rawCookie
                }
                if (settings.dataSyncId.isNotBlank()) {
                    YouTube.dataSyncId = settings.dataSyncId
                }
            }
            runCatching {
                val key = userPreferencesRepository.lastfmApiKeyFlow.first()
                val secret = userPreferencesRepository.lastfmApiSecretFlow.first()
                LastFM.initialize(key, secret)
                val sk = userPreferencesRepository.lastfmSessionFlow.first()
                if (sk.isNotBlank()) LastFM.sessionKey = sk
            }
            runCatching { InnerTubeXPlayer.prewarm() }
        }
    }

    override fun onServiceCreate(
        player: Player,
        context: Context,
        serviceScope: CoroutineScope
    ) {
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
    }

    override fun onServicePlayerStateChanged(
        isPlaying: Boolean,
        mediaItem: MediaItem?,
        durationMs: Long
    ) {
        if (!isPlaying || mediaItem == null) return
        val title = mediaItem.mediaMetadata.title?.toString().orEmpty()
        val artist = mediaItem.mediaMetadata.artist?.toString().orEmpty()
        if (title.isBlank() || artist.isBlank() || LastFM.sessionKey.isNullOrBlank()) return
        val durationSec = (durationMs / 1000L).toInt().takeIf { it > 0 }
        hooksScope.launch(Dispatchers.IO) {
            runCatching {
                LastFM.updateNowPlaying(
                    artist = artist,
                    track = title,
                    album = mediaItem.mediaMetadata.albumTitle?.toString(),
                    duration = durationSec
                )
            }
        }
    }

    override fun onServiceDestroy(player: Player) {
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
            runCatching { YouTube.likeVideo(youtubeId, isFavorite) }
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
                val repo = AppDatabase.getInstance(context).playlistRepository()
                val existing = repo.getPlaylistById(playlistId)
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
        runCatching {
            val cleanPlId = playlistId.removePrefix("yt_").removePrefix("youtube_")
            songIdsToAdd.forEach { rawId ->
                val cleanVid = rawId.removePrefix("youtube_")
                YouTube.addToPlaylist(cleanPlId, cleanVid)
            }
            true
        }.getOrDefault(false)
    }

    override suspend fun syncYoutubeLibrary(force: Boolean) {
        youtubeLibrarySyncManager.get().syncNow()
    }

    override suspend fun syncYoutubeLikedSongs() {
        youtubeLibrarySyncManager.get().syncNow()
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
        YouTube.cookie = cookieString
        YouTube.dataSyncId = dataSyncId
        datastoreRepository.saveCookies(Cookies(cookieString))
        datastoreRepository.saveDataSyncId(dataSyncId)
    }

    override fun hasYoutubeLoginCookie(): Boolean = !YouTube.cookie.isNullOrBlank()

    override suspend fun fetchYoutubeHistory(): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val page = YouTube.library("FEmusic_history").getOrNull() ?: return@withContext emptyList()
            page.items.filterIsInstance<SongItem>().map { it.toNativeSong() }
        }.getOrDefault(emptyList())
    }

    override suspend fun fetchYoutubePlaylistSongs(playlistId: String): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = playlistId.removePrefix("yt_").removePrefix("youtube_")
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
            album to songs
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
                            val alb = Album(
                                id = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                                title = item.title,
                                artist = item.artists?.joinToString(", ") { it.name }.orEmpty(),
                                year = item.year ?: 0,
                                albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                                songCount = 0,
                                dateAdded = System.currentTimeMillis()
                            )
                            if (section.title.contains("Single", ignoreCase = true)) singles.add(alb) else albums.add(alb)
                        }
                        is ArtistItem -> related.add(
                            Artist(
                                id = -(17_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                                name = item.title,
                                songCount = 0,
                                imageUrl = upgradeThumbnailUrlToHighQuality(item.thumbnail)
                            )
                        )
                        else -> Unit
                    }
                }
            }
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
            val ytFilter = when (filter) {
                SearchFilterType.SONGS -> YouTube.SearchFilter.FILTER_SONG
                SearchFilterType.ALBUMS -> YouTube.SearchFilter.FILTER_ALBUM
                SearchFilterType.ARTISTS -> YouTube.SearchFilter.FILTER_ARTIST
                SearchFilterType.PLAYLISTS -> YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST
                else -> YouTube.SearchFilter.FILTER_SONG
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
                    val alb = Album(
                        id = -(16_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                        title = item.title,
                        artist = item.artists?.joinToString(", ") { it.name }.orEmpty(),
                        year = item.year ?: 0,
                        albumArtUriString = upgradeThumbnailUrlToHighQuality(item.thumbnail),
                        songCount = 0,
                        dateAdded = System.currentTimeMillis()
                    )
                    SearchResultItem.AlbumItem(alb)
                }
                is ArtistItem -> {
                    val art = Artist(
                        id = -(17_000_000_000_000L + abs(item.title.lowercase().hashCode().toLong())),
                        name = item.title,
                        songCount = 0,
                        imageUrl = upgradeThumbnailUrlToHighQuality(item.thumbnail)
                    )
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
    fun approvePixelJamSuggestion(id: String) = pixelJamManager.approveSuggestion(id)
    fun rejectPixelJamSuggestion(id: String) = pixelJamManager.rejectSuggestion(id)
    fun leavePixelJamRoom() = pixelJamManager.leaveRoom()
    fun dismissPixelJamError() = pixelJamManager.dismissError()

    fun createPixelJamRoom(name: String, mode: PixelJamRoomMode) {
        val avatar = playerBridge?.currentUserAvatarUrl().orEmpty()
        pixelJamManager.createRoom(name, mode, avatar)
    }

    fun joinPixelJamRoom(code: String, name: String) {
        val avatar = playerBridge?.currentUserAvatarUrl().orEmpty()
        pixelJamManager.joinRoom(code, name, avatar)
    }

    fun suggestPixelJamTrack(query: String) {
        hooksScope.launch(Dispatchers.IO) {
            val song = resolveOnlineTrackForAi(query) ?: return@launch
            val ytId = song.youtubeId ?: song.id.removePrefix("youtube_")
            pixelJamManager.suggestTrack(
                PixelJamTrack(
                    id = ytId,
                    title = song.title,
                    artist = song.artist,
                    album = song.album,
                    artworkUrl = song.albumArtUriString.orEmpty(),
                    durationMs = song.duration
                )
            )
        }
    }

    fun syncPixelJamNow() {
        val bridge = playerBridge ?: return
        val pb = pixelJamManager.playbackState.value ?: return
        val track = pb.currentTrack ?: return
        val current = bridge.currentSong()
        if (current?.youtubeId != track.id && current?.id != "youtube_${track.id}") {
            hooksScope.launch(Dispatchers.Main) {
                val song = getYoutubePlayableSong(track.id) ?: Song.emptySong().copy(
                    id = "youtube_${track.id}",
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    albumArtUriString = track.artworkUrl,
                    duration = track.durationMs,
                    youtubeId = track.id,
                    contentUriString = "youtube://${track.id}"
                )
                bridge.playSongs(listOf(song), song, "PixelJam")
            }
        }
        bridge.seekTo(pb.positionMs)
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
                    lastModified = modified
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
                val cleanPl = playlistId.removePrefix("yt_").removePrefix("youtube_")
                val cleanVid = songIdToRemove.removePrefix("youtube_")
                val setIds = YouTube.playlistEntrySetVideoIds(cleanPl, cleanVid).getOrNull().orEmpty()
                setIds.firstOrNull()?.let { setVid ->
                    YouTube.removeFromPlaylist(cleanPl, cleanVid, setVid)
                }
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
            plId
        }
    }

    override fun onMainViewModelInit(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            if (hasYoutubeLoginCookie()) {
                runCatching { youtubeLibrarySyncManager.get().syncNow() }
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
        withContext(Dispatchers.IO) {
            runCatching { YouTube.subscribeChannel(browseId, subscribe) }
        }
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
                    subscriberCount = null,
                    albumsMoreRef = albumsMoreRef,
                    singlesMoreRef = singlesMoreRef,
                    songsMoreRef = songsMoreRef
                )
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
        YouTube.cookie = raw
    }

    override suspend fun removeYtAccount(slot: Int): Boolean {
        val removed = datastoreRepository.removeYtAccount(slot)
        val activeSlot = getActiveYtAccountSlot()
        YouTube.cookie = datastoreRepository.ytRawCookies(activeSlot)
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
        withContext(Dispatchers.IO) { YouTube.createPlaylist(name, videoIds) }

    override suspend fun deleteYoutubePlaylist(playlistId: String) {
        withContext(Dispatchers.IO) { runCatching { YouTube.deletePlaylist(playlistId) } }
    }

    override suspend fun renameYoutubePlaylist(playlistId: String, newName: String) {
        withContext(Dispatchers.IO) { runCatching { YouTube.renamePlaylist(playlistId, newName) } }
    }

    override suspend fun addToYoutubePlaylist(playlistId: String, videoId: String) {
        withContext(Dispatchers.IO) { runCatching { YouTube.addToPlaylist(playlistId, videoId) } }
    }

    override suspend fun removeFromYoutubePlaylistByVideoId(playlistId: String, videoId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val setIds = YouTube.playlistEntrySetVideoIds(playlistId, videoId).getOrNull().orEmpty()
                setIds.firstOrNull()?.let { YouTube.removeFromPlaylist(playlistId, videoId, it) }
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
            runCatching {
                YouTube.moveSongPlaylist(playlistId, setVideoId, successorSetVideoId, predecessorSetVideoId)
            }
        }
    }

    override suspend fun fetchYoutubePlaylistPageWithSetIds(
        playlistId: String,
        onPage: suspend (title: String, thumbnail: String?, songs: List<Song>, setVideoIds: List<String>) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val page = YouTube.playlist(playlistId).getOrNull() ?: return@withContext false
            val songs = page.songs.map { it.toNativeSong() }
            val setIds = page.songs.map { it.setVideoId.orEmpty() }
            val resolvedTitle = page.playlist.title.ifBlank { "Playlist" }
            onPage(resolvedTitle, page.playlist.thumbnail, songs, setIds)
            var continuation = page.songsContinuation
            while (continuation != null) {
                val next = YouTube.playlistContinuation(continuation).getOrNull() ?: break
                val nextSongs = next.songs.map { it.toNativeSong() }
                val nextSetIds = next.songs.map { it.setVideoId.orEmpty() }
                onPage(resolvedTitle, page.playlist.thumbnail, nextSongs, nextSetIds)
                continuation = next.continuation
            }
            true
        }.getOrDefault(false)
    }

    override fun attachPlayerPixelJamBridge(bridge: PlayerPixelJamBridge) {
        playerBridge = bridge
        pixelJamSyncJob?.cancel()
        pixelJamSyncJob = bridge.scope.launch {
            pixelJamManager.playbackState.collect { pb ->
                if (pb == null || !pixelJamManager.isActive() || pixelJamManager.canControlPlayback()) {
                    return@collect
                }
                val track = pb.currentTrack ?: return@collect
                val current = bridge.currentSong()
                val sameTrack = current != null && (current.youtubeId == track.id || current.id == "youtube_${track.id}")
                if (!sameTrack) {
                    val song = withContext(Dispatchers.IO) { getYoutubePlayableSong(track.id) }
                        ?: Song.emptySong().copy(
                            id = "youtube_${track.id}",
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            albumArtUriString = track.artworkUrl,
                            duration = track.durationMs,
                            youtubeId = track.id,
                            contentUriString = "youtube://${track.id}"
                        )
                    bridge.playSongs(listOf(song), song, "PixelJam")
                    kotlinx.coroutines.delay(900L)
                    if (pb.positionMs > 2500L) {
                        bridge.seekTo(pb.positionMs)
                    }
                    if (!pb.isPlaying && bridge.isPlaying()) {
                        bridge.playPause()
                    }
                } else {
                    if (pb.isPlaying != bridge.isPlaying()) {
                        bridge.playPause()
                    }
                    if (abs(pb.positionMs - bridge.currentPositionMs()) > 2500L) {
                        bridge.seekTo(pb.positionMs)
                    }
                }
            }
        }
    }

    override fun blockTransportForPixelJamGuest(): Boolean =
        pixelJamManager.isActive() && !pixelJamManager.canControlPlayback()

    override fun stopPixelJamSyncLoop() {
        pixelJamSyncJob?.cancel()
        pixelJamSyncJob = null
    }

    override fun leavePixelJamIfActiveFromDismiss(): Boolean {
        if (!pixelJamManager.isActive()) return false
        pixelJamManager.leaveRoom()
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
            val raw = LastFM.get(
                "track.getSimilar",
                mapOf("artist" to song.artist, "track" to song.title, "limit" to "15")
            ).getOrNull() ?: return@withContext null
            val arr = JSONObject(raw).optJSONObject("similartracks")?.optJSONArray("track") ?: JSONArray()
            val results = mutableListOf<Song>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val t = obj.optString("name")
                val a = obj.optJSONObject("artist")?.optString("name").orEmpty()
                if (t.isNotBlank()) {
                    searchYoutubeSongForImport(t, a)?.let { results.add(it) }
                }
            }
            if (results.isEmpty()) {
                onToast("No Last.fm similar tracks found")
                null
            } else {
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
        withContext(Dispatchers.IO) {
            runCatching {
                val playerResp = YouTube.player(videoId = videoId, playlistId = playlistId, client = YouTubeClient.WEB_REMIX).getOrNull()
                val playbackUrl = playerResp?.playbackTracking?.videostatsPlaybackUrl?.baseUrl
                if (!playbackUrl.isNullOrBlank()) {
                    YouTube.registerPlayback(playlistId = playlistId, playbackTracking = playbackUrl)
                }
            }
        }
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
            youtubeLibrarySyncManager.get().syncNow()
        }
    }

    override suspend fun startLastFmAuth(apiKey: String, apiSecret: String): Result<String> =
        withContext(Dispatchers.IO) {
            LastFM.initialize(apiKey, apiSecret)
            LastFM.getToken().map { it.token }
        }

    override suspend fun pollLastFmSession(
        apiKey: String,
        apiSecret: String,
        token: String
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        LastFM.initialize(apiKey, apiSecret)
        LastFM.getSession(token).map { auth ->
            LastFM.sessionKey = auth.session.key
            auth.session.name to auth.session.key
        }
    }

    override fun clearLastFmSession() {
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
            YouTube.likeVideo(youtubeId, isFavorite).isSuccess
        }

    override suspend fun addToYoutubePlaylistResult(playlistId: String, videoId: String): String? =
        withContext(Dispatchers.IO) {
            YouTube.addToPlaylist(playlistId, videoId).getOrNull()
        }

    override suspend fun deleteYoutubeLocalPlaylist(context: Context, playlistId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val ytPlaylistRepo = AppDatabase.getInstance(context).playlistRepository()
                ytPlaylistRepo.deletePlaylistById(playlistId)
                ytPlaylistRepo.deleteCrossRefsByPlaylistId(playlistId)
            }
        }
    }

    override suspend fun renameYoutubeLocalPlaylist(context: Context, playlistId: String, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val repo = AppDatabase.getInstance(context).playlistRepository()
                val ytPlaylist = repo.getPlaylistById(playlistId) ?: return@withContext false
                repo.insertPlaylist(ytPlaylist.info.copy(title = newName))
                true
            }.getOrDefault(false)
        }

    override fun onServicePlayerChanged(player: Player) {
        AutoQueueManager.updatePlayer(player)
        QueuePreloadManager.updatePlayer(player)
    }

    override fun resetAndReseedAutoQueue() {
        AutoQueueManager.resetAndReseedFromCurrentSong()
    }

    override fun onPlayerSeekTo(song: Song?, positionMs: Long, isPlaying: Boolean) {
        if (pixelJamManager.canControlPlayback()) {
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
}

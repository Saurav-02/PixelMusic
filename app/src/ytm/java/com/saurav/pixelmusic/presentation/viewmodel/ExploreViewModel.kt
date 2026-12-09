package com.saurav.pixelmusic.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saurav.pixelmusic.data.database.toSong
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.remote.spotify.SpotifyPlaylistClient
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.data.remote.youtube.upgradeThumbnailUrlToHighQuality
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.AlbumItem
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.PlaylistItem
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.YTItem
import saurav.shru.pixelmusic.innertube.pages.ChartsPage
import saurav.shru.pixelmusic.innertube.pages.ExplorePage
import saurav.shru.pixelmusic.innertube.pages.HomePage
import timber.log.Timber
import javax.inject.Inject

data class ExploreUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isContinuationLoading: Boolean = false,
    val homePageSections: List<HomePage.Section> = emptyList(),
    val homePageContinuation: String? = null,
    val newReleaseAlbums: List<AlbumItem> = emptyList(),
    val chartsPage: ChartsPage? = null,
    val error: String? = null,
    val selectedFilter: String = "All",
    val recentMixes: List<Playlist> = emptyList(),

    // ── Mood chips & Moods/Genres catalog ──────────────────────────────
    val selectedMood: String? = "Feel good",
    val moodSections: List<HomePage.Section> = emptyList(),
    val isMoodLoading: Boolean = false,
    val moodsAndGenresSections: List<YouTube.MoodsAndGenresSection> = emptyList(),

    // ── Charts & Region selector ───────────────────────────────────────
    val isChartsLoading: Boolean = false,
    val selectedChartCountryName: String = "India",
    val selectedChartCountryCode: String? = "IN",

    // ── Location-aware Social Trending (Apple Music / Spotify / Instagram) ──
    val selectedTrendingPlatform: TrendingPlatform = TrendingPlatform.APPLE_MUSIC,
    val trendingTracks: List<TrendingTrackItem> = emptyList(),
    val isTrendingLoading: Boolean = false,
    val trendingRegionLabel: String = Locale.getDefault().displayCountry.ifBlank { "India" },

    // ── Extra Curated Showcase Shelves ─────────────────────────────────
    val videoSpotlightItems: List<SongItem> = emptyList(),
    val podcastPlaylists: List<PlaylistItem> = emptyList()
)

enum class TrendingPlatform(val label: String) {
    APPLE_MUSIC("Apple Music"),
    SPOTIFY("Spotify"),
    INSTAGRAM("Instagram")
}

data class TrendingTrackItem(
    val rank: Int,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val platform: TrendingPlatform,
    val regionLabel: String,
    val resolvedSong: Song? = null
)

@HiltViewModel
class ExploreViewModel @Inject constructor(
    private val playbackStatsRepository: com.saurav.pixelmusic.data.stats.PlaybackStatsRepository,
    private val userPreferencesRepository: com.saurav.pixelmusic.data.preferences.UserPreferencesRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val musicDao: com.saurav.pixelmusic.data.database.MusicDao,
    private val thumbnailPrefetcher: com.saurav.pixelmusic.data.image.ThumbnailPrefetcher,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExploreUiState())
    val uiState: StateFlow<ExploreUiState> = _uiState.asStateFlow()

    private var stage2Job: kotlinx.coroutines.Job? = null
    private var stage3Job: kotlinx.coroutines.Job? = null

    /** Simple in-memory cache so re-tapping a mood or chart region doesn't refetch. */
    private val moodCache = java.util.concurrent.ConcurrentHashMap<String, List<HomePage.Section>>()
    private val chartsCache = java.util.concurrent.ConcurrentHashMap<String, ChartsPage>()
    private val trendingCache = java.util.concurrent.ConcurrentHashMap<String, List<TrendingTrackItem>>()
    private var cachedMoodsAndGenres: List<YouTube.MoodsAndGenresSection>? = null
    private val trendingHttp by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
    private var lastCacheTimestamp: Long = 0L

    private val gson by lazy {
        com.google.gson.GsonBuilder()
            .registerTypeAdapter(YTItem::class.java, YTItemTypeAdapter())
            .create()
    }

    private val cacheFile by lazy {
        java.io.File(context.cacheDir, "explore_cache.json")
    }

    private val explorePrefs by lazy { context.getSharedPreferences("explore_guest_cache", Context.MODE_PRIVATE) }

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                restoreFromCache()
            }
            loadDataInternal(forceRefresh = false)
        }
        viewModelScope.launch {
            playlistPreferencesRepository.userPlaylistsFlow.collect { playlists ->
                val mixes = playlists.filter { it.source == "LASTFM_MIX" }
                    .sortedByDescending { it.lastModified }
                _uiState.update { it.copy(recentMixes = mixes) }
            }
        }
    }

    private fun restoreFromCache() {
        try {
            if (!cacheFile.exists()) return
            val json = cacheFile.readText()
            val cachedData = gson.fromJson(json, ExploreCacheModel::class.java) ?: return
            if (cachedData.cacheVersion != ExploreCacheModel.CURRENT_CACHE_VERSION) return

            val safeSections = cachedData.sections?.filterNotNull().orEmpty()
            val safeAlbums = cachedData.albums?.filterNotNull().orEmpty()
            lastCacheTimestamp = cachedData.timestamp

            if (cachedData.charts != null) {
                chartsCache["IN"] = cachedData.charts
            }

            _uiState.update { current ->
                current.copy(
                    homePageSections = safeSections,
                    newReleaseAlbums = safeAlbums,
                    chartsPage = cachedData.charts,
                    homePageContinuation = cachedData.continuation,
                    isLoading = false
                )
            }
            val cachedThumbUrls = buildList {
                safeSections.take(3).forEach { section ->
                    section.items.take(8).forEach { add(it.thumbnail) }
                }
                safeAlbums.take(8).forEach { add(it.thumbnail) }
            }
            thumbnailPrefetcher.prefetchUrls(cachedThumbUrls, maxCount = 28)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to restore explore data from cache")
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private fun persistToCache(state: ExploreUiState) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                lastCacheTimestamp = now
                val cache = ExploreCacheModel(
                    sections = state.homePageSections,
                    albums = state.newReleaseAlbums,
                    charts = state.chartsPage,
                    continuation = state.homePageContinuation,
                    timestamp = now,
                    cacheVersion = ExploreCacheModel.CURRENT_CACHE_VERSION
                )
                val json = gson.toJson(cache)
                cacheFile.writeText(json)
            } catch (e: Exception) {
                Timber.e(e, "Failed to persist explore data to cache")
            }
        }
    }

    fun loadData(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            loadDataInternal(forceRefresh)
        }
    }

    private fun deduplicateSections(sections: List<HomePage.Section>): List<HomePage.Section> {
        val seen = mutableSetOf<String>()
        return sections.filter { section ->
            val key = section.title.trim().lowercase()
            section.items.isNotEmpty() && key.isNotBlank() && seen.add(key)
        }
    }

    private suspend fun loadDataInternal(forceRefresh: Boolean) {
        stage2Job?.cancel()
        stage3Job?.cancel()

        val currentVal = _uiState.value
        val hasCachedData = currentVal.homePageSections.isNotEmpty() ||
                currentVal.newReleaseAlbums.isNotEmpty() ||
                currentVal.chartsPage != null

        if (forceRefresh) {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
        } else if (hasCachedData) {
            // Load once and keep cached across navigations & app restarts; refresh only on manual pull-down
            _uiState.update { it.copy(isLoading = false, error = null) }
            return
        } else {
            _uiState.update { it.copy(isLoading = true, error = null) }
        }

        try {
            val history = withContext(Dispatchers.IO) {
                playbackStatsRepository.loadPlaybackHistory(limit = 35)
            }
            val candidateArtistId = withContext(Dispatchers.IO) {
                userPreferencesRepository.subscribedArtistIdsFlow.first().firstOrNull()
            }

            val userActivityQuery = if (history.isNotEmpty()) {
                val artistCounts = history.mapNotNull { it.artist }.groupingBy { it }.eachCount()
                artistCounts.maxByOrNull { it.value }?.key ?: "Bollywood"
            } else {
                "Bollywood"
            }

            val hasLogin = YouTube.hasLoginCookie()

            var home: HomePage? = null
            var explore: ExplorePage? = null
            var charts: ChartsPage? = null
            var newReleasesResult: List<AlbumItem>? = null

            coroutineScope {
                // 1. Fetch Home Page + automatically chain up to 2 continuation pages for rich content depth
                launch(Dispatchers.IO) {
                    try {
                        val h = YouTube.home().getOrNull()
                        home = h
                        if (h != null) {
                            val combinedSections = h.sections.toMutableList()
                            var nextToken = h.continuation

                            _uiState.update { currentState ->
                                currentState.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    homePageSections = deduplicateSections(combinedSections + currentState.homePageSections),
                                    homePageContinuation = nextToken
                                )
                            }
                            thumbnailPrefetcher.prefetchUrls(
                                combinedSections.take(3).flatMap { it.items.take(8) }.map { it.thumbnail },
                                maxCount = 24
                            )

                            // Auto-preload up to 2 extra continuation pages so Explore is rich immediately
                            var preloadCount = 0
                            while (nextToken != null && preloadCount < 2) {
                                preloadCount++
                                val contPage = YouTube.home(continuation = nextToken).getOrNull() ?: break
                                if (contPage.sections.isNotEmpty()) {
                                    combinedSections.addAll(contPage.sections)
                                }
                                nextToken = contPage.continuation
                                _uiState.update { currentState ->
                                    currentState.copy(
                                        homePageSections = deduplicateSections(currentState.homePageSections + contPage.sections),
                                        homePageContinuation = nextToken
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to load home sections in Stage 1")
                    }
                }

                // 2. Fetch Charts
                launch(Dispatchers.IO) {
                    try {
                        val regionCode = _uiState.value.selectedChartCountryCode
                        val c = YouTube.getChartsPage(regionCode).getOrNull()
                        charts = c
                        if (c != null) {
                            chartsCache[regionCode ?: "GLOBAL"] = c
                            _uiState.update { currentState ->
                                currentState.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    chartsPage = c
                                )
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to load charts in Stage 1")
                    }
                }

                // 3. Fetch Official New Release Albums
                launch(Dispatchers.IO) {
                    try {
                        val r = YouTube.newReleaseAlbums().getOrNull()
                        newReleasesResult = r
                        if (!r.isNullOrEmpty()) {
                            _uiState.update { currentState ->
                                val merged = (r + currentState.newReleaseAlbums).distinctBy { it.browseId }
                                currentState.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    newReleaseAlbums = merged
                                )
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to load new release albums in Stage 1")
                    }
                }

                // 4. Fetch Explore Page (prioritizing favorite artists)
                launch(Dispatchers.IO) {
                    try {
                        val exp = YouTube.explore().getOrNull()
                        explore = exp
                        if (exp != null) {
                            val artistRows = try { musicDao.getArtistsByPlayCount() } catch (e: Exception) { emptyList() }

                            val artistsMap: MutableMap<Int, String> = mutableMapOf()
                            val favouriteArtistsMap: MutableMap<Int, String> = mutableMapOf()
                            var favIndex = 0
                            for ((index, row) in artistRows.withIndex()) {
                                artistsMap[index] = row.channelId
                                if (row.isFavourite == 1) {
                                    favouriteArtistsMap[favIndex] = row.channelId
                                    favIndex++
                                }
                            }

                            val sortedReleases = exp.newReleaseAlbums
                                .sortedBy { album ->
                                    val artistIds = album.artists.orEmpty().mapNotNull { it.id }
                                    artistIds.firstNotNullOfOrNull { artistId ->
                                        if (artistId in favouriteArtistsMap.values) {
                                            favouriteArtistsMap.entries.firstOrNull { it.value == artistId }?.key
                                        } else {
                                            artistsMap.entries.firstOrNull { it.value == artistId }?.key
                                        }
                                    } ?: Int.MAX_VALUE
                                }

                            _uiState.update { currentState ->
                                val merged = (sortedReleases + currentState.newReleaseAlbums).distinctBy { it.browseId }
                                currentState.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    newReleaseAlbums = merged
                                )
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to load explore albums in Stage 1")
                    }
                }

                // 5. Fetch Official Moods & Genres Catalog
                launch(Dispatchers.IO) {
                    try {
                        val mg = YouTube.moodsAndGenres().getOrNull()
                        if (!mg.isNullOrEmpty()) {
                            cachedMoodsAndGenres = mg
                            _uiState.update { currentState ->
                                currentState.copy(moodsAndGenresSections = mg)
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to load moods and genres in Stage 1")
                    }
                }

                // 6. Preload default inline Moods & Vibes section + location-aware Trending
                launch(Dispatchers.IO) {
                    val activeMood = _uiState.value.selectedMood ?: "Feel good"
                    if (_uiState.value.moodSections.isEmpty()) {
                        loadMoodInternal(activeMood)
                    }
                }
                launch(Dispatchers.IO) {
                    loadTrendingForPlatform(_uiState.value.selectedTrendingPlatform, force = false)
                }
            }

            if (home == null && explore == null && charts == null && newReleasesResult == null) {
                val stillHasCached = _uiState.value.homePageSections.isNotEmpty() ||
                        _uiState.value.newReleaseAlbums.isNotEmpty() ||
                        _uiState.value.chartsPage != null
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (!stillHasCached) "Failed to fetch explore data from YouTube Music. Please check your connection." else null
                    )
                }
                return
            }

            _uiState.update { it.copy(isLoading = false, isRefreshing = false) }

            // Stage 2: Deep personalized & editorial shelves
            stage2Job = viewModelScope.launch(Dispatchers.IO) {
                try {
                    coroutineScope {
                        val likedAlbumsDeferred = if (hasLogin) {
                            async { YouTube.library("FEmusic_liked_albums").getOrNull()?.items?.filterIsInstance<AlbumItem>() ?: emptyList() }
                        } else null

                        val likedArtistsDeferred = if (hasLogin) {
                            async { YouTube.library("FEmusic_liked_artists").getOrNull()?.items?.filterIsInstance<ArtistItem>() ?: emptyList() }
                        } else null

                        val recentActivityDeferred = if (hasLogin) {
                            async { YouTube.libraryRecentActivity().getOrNull()?.items ?: emptyList() }
                        } else null

                        val personalPlaylistsDeferred = if (hasLogin) {
                            async { YouTube.library("FEmusic_liked_playlists").getOrNull()?.items?.filterIsInstance<PlaylistItem>() ?: emptyList() }
                        } else null

                        val communityPlaylistsDeferred = async {
                            YouTube.search(
                                query = "$userActivityQuery playlist",
                                filter = YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST
                            ).getOrNull()
                        }

                        val videoSpotlightDeferred = async {
                            YouTube.search(
                                query = "$userActivityQuery official music video",
                                filter = YouTube.SearchFilter.FILTER_VIDEO
                            ).getOrNull()?.items?.filterIsInstance<SongItem>().orEmpty()
                        }

                        val podcastsDeferred = async {
                            val page = YouTube.podcasts().getOrNull()
                            val combined = (page?.savedShows.orEmpty() +
                                page?.browseSections.orEmpty().flatMap { it.items }.filterIsInstance<PlaylistItem>())
                                .distinctBy { it.id }
                            combined
                        }

                        val deepCutsDeferred = async {
                            YouTube.browse("FEmusic_charts").getOrNull()
                                ?.items?.flatMap { it.items }
                                ?.filterIsInstance<SongItem>()
                                .orEmpty()
                        }

                        val cachedArtistBrowseId = explorePrefs.getString("artist_id_${userActivityQuery}", null)
                        val resolvedArtistId = candidateArtistId ?: cachedArtistBrowseId

                        val similarArtistPageDeferred = if (resolvedArtistId != null) {
                            async { YouTube.artist(resolvedArtistId).getOrNull() }
                        } else null

                        val searchArtistPageDeferred = if (resolvedArtistId == null && userActivityQuery != "Bollywood") {
                            async {
                                val searchResult = YouTube.search(userActivityQuery, YouTube.SearchFilter.FILTER_ARTIST).getOrNull()
                                val artistItem = searchResult?.items?.find { it is ArtistItem } as? ArtistItem
                                val id = artistItem?.id
                                if (id != null) {
                                    explorePrefs.edit().putString("artist_id_${userActivityQuery}", id).apply()
                                    val artistPage = YouTube.artist(id).getOrNull()
                                    Pair(artistItem.title, artistPage)
                                } else null
                            }
                        } else null

                        val likedAlbums = likedAlbumsDeferred?.await() ?: emptyList()
                        val likedArtists = likedArtistsDeferred?.await() ?: emptyList()
                        val recentActivityItems = recentActivityDeferred?.await() ?: emptyList()
                        val personalPlaylists = personalPlaylistsDeferred?.await() ?: emptyList()
                        val communityPlaylistsResult = communityPlaylistsDeferred.await()
                        val videoSpotlight = videoSpotlightDeferred.await()
                        val podcasts = podcastsDeferred.await()
                        val deepCuts = deepCutsDeferred.await()

                        var similarSection: HomePage.Section? = null
                        var artistNameForSection = ""

                        if (similarArtistPageDeferred != null) {
                            val artistPage = similarArtistPageDeferred.await()
                            if (artistPage != null) {
                                artistNameForSection = artistPage.artist.title
                                val rawSimilarSection = artistPage.sections.find {
                                    it.title.contains("fans", ignoreCase = true) ||
                                            it.title.contains("similar", ignoreCase = true) ||
                                            it.title.contains("like", ignoreCase = true)
                                } ?: artistPage.sections.firstOrNull { section ->
                                    section.items.isNotEmpty() && section.items.all { it is ArtistItem }
                                }
                                if (rawSimilarSection != null && rawSimilarSection.items.isNotEmpty()) {
                                    similarSection = HomePage.Section(
                                        title = "Similar to $artistNameForSection",
                                        label = "Based on your activity",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = rawSimilarSection.items.filterIsInstance<ArtistItem>()
                                    )
                                }
                            }
                        } else if (searchArtistPageDeferred != null) {
                            val pair = searchArtistPageDeferred.await()
                            if (pair != null) {
                                artistNameForSection = pair.first
                                val artistPage = pair.second
                                if (artistPage != null) {
                                    val rawSimilarSection = artistPage.sections.find {
                                        it.title.contains("fans", ignoreCase = true) ||
                                                it.title.contains("similar", ignoreCase = true) ||
                                                it.title.contains("like", ignoreCase = true)
                                    } ?: artistPage.sections.firstOrNull { section ->
                                        section.items.isNotEmpty() && section.items.all { it is ArtistItem }
                                    }
                                    if (rawSimilarSection != null && rawSimilarSection.items.isNotEmpty()) {
                                        similarSection = HomePage.Section(
                                            title = "Similar to $artistNameForSection",
                                            label = "Based on your activity",
                                            thumbnail = null,
                                            endpoint = null,
                                            items = rawSimilarSection.items.filterIsInstance<ArtistItem>()
                                        )
                                    }
                                }
                            }
                        }

                        val communityPlaylists = communityPlaylistsResult?.items?.filterIsInstance<PlaylistItem>() ?: emptyList()

                        _uiState.update { currentState ->
                            val updatedSections = currentState.homePageSections.toMutableList()

                            if (deepCuts.isNotEmpty()) {
                                updatedSections.add(
                                    0,
                                    HomePage.Section(
                                        title = "Trending for $userActivityQuery",
                                        label = "Curated Tracks",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = deepCuts
                                    )
                                )
                            }

                            if (personalPlaylists.isNotEmpty()) {
                                updatedSections.add(
                                    0,
                                    HomePage.Section(
                                        title = "Your Playlists",
                                        label = "From your YouTube Music Account",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = personalPlaylists
                                    )
                                )
                            } else if (communityPlaylists.isNotEmpty()) {
                                updatedSections.add(
                                    HomePage.Section(
                                        title = "Community Mixes • $userActivityQuery",
                                        label = "Curated by listeners",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = communityPlaylists
                                    )
                                )
                            }

                            if (recentActivityItems.isNotEmpty()) {
                                updatedSections.add(
                                    0,
                                    HomePage.Section(
                                        title = "Recently Played (YouTube)",
                                        label = "From your YouTube Music Account",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = recentActivityItems
                                    )
                                )
                            }

                            if (similarSection != null) {
                                updatedSections.add(0, similarSection)
                            }

                            if (likedAlbums.isNotEmpty()) {
                                updatedSections.add(
                                    HomePage.Section(
                                        title = "Your Liked Albums",
                                        label = "From your YouTube Music Account",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = likedAlbums
                                    )
                                )
                            }

                            if (likedArtists.isNotEmpty()) {
                                updatedSections.add(
                                    HomePage.Section(
                                        title = "Your Favorite Artists",
                                        label = "From your YouTube Music Account",
                                        thumbnail = null,
                                        endpoint = null,
                                        items = likedArtists
                                    )
                                )
                            }

                            currentState.copy(
                                homePageSections = deduplicateSections(updatedSections),
                                videoSpotlightItems = if (videoSpotlight.isNotEmpty()) videoSpotlight else currentState.videoSpotlightItems,
                                podcastPlaylists = if (podcasts.isNotEmpty()) podcasts else currentState.podcastPlaylists
                            )
                        }
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Error loading Stage 2 Explore data")
                }
            }

            stage3Job = viewModelScope.launch(Dispatchers.IO) {
                try {
                    kotlinx.coroutines.delay(2500)
                    persistToCache(_uiState.value)
                } catch (e: Exception) {
                    Timber.e(e, "Error persisting Stage 3 Explore data")
                }
            }

        } catch (e: Exception) {
            Timber.e(e, "Error loading Explore screen data")
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = e.localizedMessage ?: "Unknown error occurred"
                )
            }
        }
    }

    fun loadMore() {
        val currentState = _uiState.value
        val continuation = currentState.homePageContinuation

        if (currentState.isContinuationLoading || continuation == null) {
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isContinuationLoading = true) }

            try {
                val result = withContext(Dispatchers.IO) {
                    YouTube.home(continuation = continuation).getOrNull()
                }

                if (result == null) {
                    _uiState.update { it.copy(isContinuationLoading = false) }
                    return@launch
                }

                if (result.sections.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isContinuationLoading = false,
                            homePageContinuation = result.continuation
                        )
                    }
                    if (result.continuation != null) {
                        loadMore()
                    }
                    return@launch
                }

                val existingTitles = currentState.homePageSections.map { it.title.trim().lowercase() }.toSet()
                val uniqueNewSections = result.sections.filter { newSection ->
                    newSection.items.isNotEmpty() && newSection.title.trim().lowercase() !in existingTitles
                }

                if (uniqueNewSections.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isContinuationLoading = false,
                            homePageContinuation = result.continuation
                        )
                    }
                    if (result.continuation != null) {
                        loadMore()
                    }
                    return@launch
                }

                _uiState.update {
                    val newState = it.copy(
                        isContinuationLoading = false,
                        homePageSections = deduplicateSections(it.homePageSections + uniqueNewSections),
                        homePageContinuation = result.continuation
                    )
                    persistToCache(newState)
                    newState
                }
            } catch (e: Exception) {
                Timber.e(e, "Error loading more Explore screen sections")
                _uiState.update { it.copy(isContinuationLoading = false) }
            }
        }
    }

    fun setSelectedFilter(filter: String) {
        _uiState.update { it.copy(selectedFilter = filter) }
        if (filter == "Charts" && _uiState.value.chartsPage?.sections.isNullOrEmpty()) {
            retryCharts()
        }
    }

    fun setChartCountry(countryName: String, countryCode: String?) {
        val cacheKey = countryCode ?: "GLOBAL"
        val cached = chartsCache[cacheKey]
        if (cached != null && cached.sections.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    selectedChartCountryName = countryName,
                    selectedChartCountryCode = countryCode,
                    chartsPage = cached,
                    isChartsLoading = false
                )
            }
            loadTrendingForPlatform(_uiState.value.selectedTrendingPlatform, force = false)
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedChartCountryName = countryName,
                    selectedChartCountryCode = countryCode,
                    isChartsLoading = true
                )
            }
            try {
                val c = withContext(Dispatchers.IO) { YouTube.getChartsPage(countryCode).getOrNull() }
                if (c != null && c.sections.isNotEmpty()) {
                    chartsCache[cacheKey] = c
                }
                _uiState.update {
                    it.copy(
                        isChartsLoading = false,
                        chartsPage = c ?: it.chartsPage
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to switch chart country to $countryName")
                _uiState.update { it.copy(isChartsLoading = false) }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    // MOODS
    // ─────────────────────────────────────────────────────────────────────

    fun setSelectedMood(mood: String?) {
        val targetMood = mood ?: "Feel good"
        val cached = moodCache[targetMood]
        if (cached != null && cached.isNotEmpty()) {
            _uiState.update { it.copy(selectedMood = targetMood, moodSections = cached, isMoodLoading = false) }
            return
        }
        loadMoodInternal(targetMood)
    }

    private fun loadMoodInternal(mood: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(selectedMood = mood, isMoodLoading = true, moodSections = emptyList()) }
            try {
                val sections = withContext(Dispatchers.IO) {
                    if (mood.equals("Podcasts", ignoreCase = true)) {
                        val page = YouTube.podcasts().getOrNull()
                        buildList {
                            if (page != null) {
                                if (page.savedShows.isNotEmpty()) {
                                    add(HomePage.Section("Your Podcast Shows", "From your YouTube Music Account", null, null, page.savedShows))
                                }
                                if (page.savedEpisodes.isNotEmpty()) {
                                    add(HomePage.Section("Episodes for Later", "From your YouTube Music Account", null, null, page.savedEpisodes))
                                }
                                if (page.channels.isNotEmpty()) {
                                    add(HomePage.Section("Podcast Channels", null, null, null, page.channels))
                                }
                                page.browseSections.forEach { sec ->
                                    if (sec.items.isNotEmpty()) {
                                        add(
                                            HomePage.Section(
                                                title = sec.title ?: "Podcasts",
                                                label = null,
                                                thumbnail = null,
                                                endpoint = null,
                                                items = sec.items
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val allMoods = cachedMoodsAndGenres ?: run {
                            val fetched = YouTube.moodsAndGenres().getOrNull()
                            if (!fetched.isNullOrEmpty()) {
                                cachedMoodsAndGenres = fetched
                            }
                            fetched
                        }

                        val normalizedTarget = mood.lowercase()
                        val matchedItem = allMoods?.flatMap { it.items }?.firstOrNull {
                            val t = it.title.lowercase()
                            t == normalizedTarget ||
                                    (normalizedTarget == "energy" && t.startsWith("energ")) ||
                                    (normalizedTarget == "relax" && (t.contains("chill") || t.contains("relax"))) ||
                                    t.contains(normalizedTarget)
                        }

                        val browseResult = if (matchedItem != null && matchedItem.browseId.isNotBlank()) {
                            YouTube.browse(matchedItem.browseId, matchedItem.params).getOrNull()
                        } else null

                        val browsedSections = browseResult?.items?.mapNotNull { shelf ->
                            if (shelf.items.isEmpty()) null
                            else HomePage.Section(
                                title = shelf.title ?: "$mood Highlights",
                                label = null,
                                thumbnail = null,
                                endpoint = null,
                                items = shelf.items
                            )
                        }.orEmpty()

                        if (browsedSections.size >= 2) {
                            browsedSections
                        } else {
                            coroutineScope {
                                val featuredDef = async {
                                    YouTube.search("$mood playlist", YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST)
                                        .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                                }
                                val songsDef = async {
                                    YouTube.search("$mood hits", YouTube.SearchFilter.FILTER_SONG)
                                        .getOrNull()?.items?.filterIsInstance<SongItem>().orEmpty()
                                }
                                val communityDef = async {
                                    YouTube.search("$mood mix", YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST)
                                        .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                                }
                                val featured = featuredDef.await()
                                val songs = songsDef.await()
                                val community = communityDef.await()
                                buildList {
                                    addAll(browsedSections)
                                    if (songs.isNotEmpty()) add(HomePage.Section("$mood Top Tracks", null, null, null, songs))
                                    if (featured.isNotEmpty()) add(HomePage.Section("$mood Featured Playlists", null, null, null, featured))
                                    if (community.isNotEmpty()) add(HomePage.Section("$mood Community Mixes", null, null, null, community))
                                }
                            }
                        }
                    }
                }
                val cleanSections = deduplicateSections(sections)
                if (cleanSections.isNotEmpty()) {
                    moodCache[mood] = cleanSections
                }
                _uiState.update { it.copy(isMoodLoading = false, moodSections = cleanSections) }
            } catch (e: Exception) {
                Timber.e(e, "Failed to load mood: $mood")
                _uiState.update { it.copy(isMoodLoading = false, moodSections = emptyList()) }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    // CHARTS RETRY
    // ─────────────────────────────────────────────────────────────────────

    fun retryCharts() {
        if (_uiState.value.isChartsLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isChartsLoading = true) }
            try {
                val code = _uiState.value.selectedChartCountryCode
                val c = withContext(Dispatchers.IO) { YouTube.getChartsPage(code).getOrNull() }
                if (c != null && c.sections.isNotEmpty()) {
                    chartsCache[code ?: "GLOBAL"] = c
                }
                _uiState.update {
                    it.copy(
                        isChartsLoading = false,
                        chartsPage = c ?: it.chartsPage
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Charts retry failed")
                _uiState.update { it.copy(isChartsLoading = false) }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    // LOCATION-AWARE TRENDING (Apple Music / Spotify / Instagram)
    // ─────────────────────────────────────────────────────────────────────

    fun setTrendingPlatform(platform: TrendingPlatform) {
        loadTrendingForPlatform(platform, force = false)
    }

    private fun resolveTrendingRegion(): Pair<String, String> {
        val selectedCode = _uiState.value.selectedChartCountryCode
        val selectedName = _uiState.value.selectedChartCountryName
        if (!selectedCode.isNullOrBlank()) {
            return selectedCode.uppercase(Locale.US) to selectedName
        }
        val deviceCode = Locale.getDefault().country.uppercase(Locale.US).ifBlank { "IN" }
        val deviceName = Locale.getDefault().displayCountry.ifBlank { "India" }
        return deviceCode to deviceName
    }

    fun loadTrendingForPlatform(platform: TrendingPlatform, force: Boolean = false) {
        val (regionCode, regionName) = resolveTrendingRegion()
        val cacheKey = "${platform.name}_$regionCode"
        val cached = trendingCache[cacheKey]
        if (!force && !cached.isNullOrEmpty()) {
            _uiState.update {
                it.copy(
                    selectedTrendingPlatform = platform,
                    trendingTracks = cached,
                    isTrendingLoading = false,
                    trendingRegionLabel = regionName
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedTrendingPlatform = platform,
                    isTrendingLoading = true,
                    trendingRegionLabel = regionName
                )
            }
            val tracks = withContext(Dispatchers.IO) {
                runCatching {
                    when (platform) {
                        TrendingPlatform.APPLE_MUSIC -> fetchAppleMusicTrending(regionCode, regionName)
                        TrendingPlatform.SPOTIFY -> fetchSpotifyTrending(regionCode, regionName)
                        TrendingPlatform.INSTAGRAM -> fetchInstagramTrending(regionName)
                    }
                }.getOrDefault(emptyList())
            }
            if (tracks.isNotEmpty()) {
                trendingCache[cacheKey] = tracks
            }
            _uiState.update {
                it.copy(
                    isTrendingLoading = false,
                    trendingTracks = if (tracks.isNotEmpty()) tracks else it.trendingTracks
                )
            }
        }
    }

    private fun fetchAppleMusicTrending(countryCode: String, regionName: String): List<TrendingTrackItem> {
        val codeLower = countryCode.lowercase(Locale.US)
        val urlsToTry = listOf(
            "https://rss.applemarketingtools.com/api/v2/$codeLower/music/most-played/15/songs.json",
            "https://rss.applemarketingtools.com/api/v2/us/music/most-played/15/songs.json"
        )
        for (url in urlsToTry) {
            val body = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .build()
                trendingHttp.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body.string() else null
                }
            }.getOrNull() ?: continue

            val results = JSONObject(body).optJSONObject("feed")?.optJSONArray("results") ?: continue
            val items = buildList {
                for (i in 0 until minOf(results.length(), 15)) {
                    val obj = results.optJSONObject(i) ?: continue
                    val title = obj.optString("name").trim()
                    val artist = obj.optString("artistName").trim()
                    val rawArt = obj.optString("artworkUrl100")
                    val hqArt = rawArt.replace("100x100bb", "600x600bb")
                    if (title.isNotBlank()) {
                        add(
                            TrendingTrackItem(
                                rank = i + 1,
                                title = title,
                                artist = artist.ifBlank { "Apple Music" },
                                artworkUrl = hqArt,
                                platform = TrendingPlatform.APPLE_MUSIC,
                                regionLabel = regionName
                            )
                        )
                    }
                }
            }
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private suspend fun fetchSpotifyTrending(countryCode: String, regionName: String): List<TrendingTrackItem> {
        val playlistId = when (countryCode.uppercase(Locale.US)) {
            "IN" -> "37i9dQZEVXbLZ52XmnySJg"
            "US" -> "37i9dQZEVXbLRQDuF5jeBp"
            "GB" -> "37i9dQZEVXbLnolsZ8PSNw"
            "KR" -> "37i9dQZEVXbNxXF4SkHj9F"
            "JP" -> "37i9dQZEVXbKXQ4mDTEBXq"
            else -> "37i9dQZEVXbMDoHDwVN2tF"
        }

        val scraped = runCatching {
            val client = SpotifyPlaylistClient(trendingHttp)
            client.fetchPlaylist(playlistId, isAlbum = false, isTrack = false).second.take(12)
        }.getOrDefault(emptyList())

        if (scraped.isNotEmpty()) {
            return coroutineScope {
                scraped.mapIndexed { idx, track ->
                    async {
                        val ytMatch = runCatching {
                            YouTube.search("${track.title} ${track.artist}", YouTube.SearchFilter.FILTER_SONG)
                                .getOrNull()?.items?.filterIsInstance<SongItem>()?.firstOrNull()
                        }.getOrNull()
                        TrendingTrackItem(
                            rank = idx + 1,
                            title = track.title,
                            artist = track.artist.ifBlank { ytMatch?.artists?.joinToString { it.name }.orEmpty() },
                            artworkUrl = ytMatch?.thumbnail?.let { upgradeThumbnailUrlToHighQuality(it) }.orEmpty(),
                            platform = TrendingPlatform.SPOTIFY,
                            regionLabel = regionName,
                            resolvedSong = ytMatch?.toNativeSong()
                        )
                    }
                }.map { it.await() }
            }
        }

        val fallback = YouTube.search("Spotify Top 50 $regionName", YouTube.SearchFilter.FILTER_SONG)
            .getOrNull()?.items?.filterIsInstance<SongItem>().orEmpty().take(12)
        return fallback.mapIndexed { idx, item ->
            TrendingTrackItem(
                rank = idx + 1,
                title = item.title,
                artist = item.artists.joinToString { it.name },
                artworkUrl = upgradeThumbnailUrlToHighQuality(item.thumbnail) ?: item.thumbnail,
                platform = TrendingPlatform.SPOTIFY,
                regionLabel = regionName,
                resolvedSong = item.toNativeSong()
            )
        }
    }

    private suspend fun fetchInstagramTrending(regionName: String): List<TrendingTrackItem> {
        val queries = listOf(
            "Instagram Reels trending songs $regionName",
            "viral reels audio $regionName"
        )
        val combined = mutableListOf<SongItem>()
        for (q in queries) {
            val results = YouTube.search(q, YouTube.SearchFilter.FILTER_SONG)
                .getOrNull()?.items?.filterIsInstance<SongItem>().orEmpty()
            combined += results
            if (combined.size >= 12) break
        }
        return combined.distinctBy { it.id }.take(12).mapIndexed { idx, item ->
            TrendingTrackItem(
                rank = idx + 1,
                title = item.title,
                artist = item.artists.joinToString { it.name },
                artworkUrl = upgradeThumbnailUrlToHighQuality(item.thumbnail) ?: item.thumbnail,
                platform = TrendingPlatform.INSTAGRAM,
                regionLabel = regionName,
                resolvedSong = item.toNativeSong()
            )
        }
    }

    fun playTrendingTrack(
        item: TrendingTrackItem,
        onResolved: (Song, List<Song>) -> Unit
    ) {
        viewModelScope.launch {
            val resolved = item.resolvedSong ?: withContext(Dispatchers.IO) {
                YouTube.search("${item.title} ${item.artist}", YouTube.SearchFilter.FILTER_SONG)
                    .getOrNull()?.items?.filterIsInstance<SongItem>()?.firstOrNull()?.toNativeSong()
            } ?: return@launch

            val queue = _uiState.value.trendingTracks.mapNotNull { t ->
                if (t.rank == item.rank && t.title == item.title) resolved else t.resolvedSong
            }.ifEmpty { listOf(resolved) }
            onResolved(resolved, queue)
        }
    }
}

@androidx.annotation.Keep
data class ExploreCacheModel(
    val sections: List<HomePage.Section>? = null,
    val albums: List<AlbumItem>? = null,
    val charts: ChartsPage? = null,
    val continuation: String? = null,
    val timestamp: Long = 0L,
    val cacheVersion: Int = 0
) {
    companion object {
        const val CURRENT_CACHE_VERSION = 2
    }
}

private class YTItemTypeAdapter : com.google.gson.JsonSerializer<YTItem>, com.google.gson.JsonDeserializer<YTItem> {
    override fun serialize(src: YTItem, typeOfSrc: java.lang.reflect.Type, context: com.google.gson.JsonSerializationContext): com.google.gson.JsonElement {
        val obj = context.serialize(src).asJsonObject
        val typeName = when (src) {
            is SongItem -> "SongItem"
            is AlbumItem -> "AlbumItem"
            is PlaylistItem -> "PlaylistItem"
            is ArtistItem -> "ArtistItem"
        }
        obj.addProperty("type", typeName)
        return obj
    }

    override fun deserialize(json: com.google.gson.JsonElement, typeOfT: java.lang.reflect.Type, context: com.google.gson.JsonDeserializationContext): YTItem {
        val obj = json.asJsonObject
        val type = obj.get("type").asString
        val clazz = when (type) {
            "SongItem" -> SongItem::class.java
            "AlbumItem" -> AlbumItem::class.java
            "PlaylistItem" -> PlaylistItem::class.java
            "ArtistItem" -> ArtistItem::class.java
            else -> throw com.google.gson.JsonParseException("Unknown type: $type")
        }
        return context.deserialize(obj, clazz)
    }
}

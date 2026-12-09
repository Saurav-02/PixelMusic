package com.saurav.pixelmusic.presentation.viewmodel

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saurav.pixelmusic.data.database.MusicDao
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.presentation.components.SourceSyncBeacon
import com.saurav.pixelmusic.presentation.components.SyncSourceType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.WatchEndpoint
import saurav.shru.pixelmusic.innertube.models.filterVideo
import timber.log.Timber
import javax.inject.Inject

enum class YtmArtistVariety(val label: String, val maxPerArtist: Int) {
    LOW("Low", 6),
    MEDIUM("Medium", 3),
    HIGH("High", 2)
}

enum class YtmMusicDiscovery(val label: String) {
    FAMILIAR("Familiar"),
    BLEND("Blend"),
    DISCOVER("Discover")
}

enum class YtmMixFilter(val label: String, val queryHint: String) {
    POPULAR("Popular", "popular top hits"),
    DEEP_CUTS("Deep cuts", "underrated deep cuts album track"),
    NEW_REASES("New releases", "new release latest 2025 2026"),
    PUMP_UP("Pump-up", "energetic workout pump up"),
    CHILL("Chill", "chill acoustic relaxing"),
    UPBEAT("Upbeat", "upbeat feel good"),
    DOWNBEAT("Downbeat", "sad slow melancholic"),
    FOCUS("Focus", "focus instrumental lo-fi")
}

@Immutable
sealed interface YtmMixSeedItem {
    val seedKey: String
    val displayTitle: String

    @Immutable
    data class ArtistSeed(
        val id: String,
        val name: String,
        val imageUrl: String?
    ) : YtmMixSeedItem {
        override val seedKey: String = "artist:$name"
        override val displayTitle: String = name
    }

    @Immutable
    data class SongSeed(
        val videoId: String,
        val title: String,
        val artist: String,
        val imageUrl: String?
    ) : YtmMixSeedItem {
        override val seedKey: String = "song:$videoId"
        override val displayTitle: String = title
    }

    @Immutable
    data class GenreSeed(
        val id: String,
        val name: String,
        val accentIndex: Int
    ) : YtmMixSeedItem {
        override val seedKey: String = "genre:$name"
        override val displayTitle: String = name
    }
}

data class YtmMixUiState(
    val step: Int = 0, // 0 = Pick music, 1 = Adjust
    val isLoadingSeeds: Boolean = true,
    val isLoadingMoreSeeds: Boolean = false,
    val seedGridItems: List<YtmMixSeedItem> = emptyList(),
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val isLoadingMoreSearch: Boolean = false,
    val searchResults: List<YtmMixSeedItem> = emptyList(),
    val selectedSeeds: List<YtmMixSeedItem> = emptyList(),
    val artistVariety: YtmArtistVariety = YtmArtistVariety.MEDIUM,
    val musicDiscovery: YtmMusicDiscovery = YtmMusicDiscovery.BLEND,
    val selectedFilters: Set<YtmMixFilter> = emptySet(),
    val isGenerating: Boolean = false,
    val isGenerationSuccess: Boolean = false,
    val generationStatus: String = "Tuning your YouTube Music Mix…",
    val errorMessage: String? = null,
    val generatedPlaylistId: String? = null
)

@HiltViewModel
class YtmMixViewModel @Inject constructor(
    private val musicDao: MusicDao,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val editionHooks: EditionHooks
) : ViewModel() {

    private val _uiState = MutableStateFlow(YtmMixUiState())
    val uiState: StateFlow<YtmMixUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var libraryArtistsContinuation: String? = null
    private var homeContinuation: String? = null
    private var searchSongContinuation: String? = null
    private var searchArtistContinuation: String? = null
    private var discoveryPageIndex = 0

    private val curatedGenres = listOf(
        "Indian film music",
        "Hindi film music",
        "Pop",
        "Lo-fi",
        "Hip-Hop",
        "Indie",
        "Punjabi",
        "Chill",
        "Rock",
        "Electronic",
        "Bengali",
        "R&B & Soul",
        "Acoustic",
        "Romantic",
        "Workout",
        "Retro Classics"
    )

    private val endlessDiscoveryQueries = listOf(
        "top artists",
        "trending songs",
        "indian pop hits",
        "bollywood romance",
        "global top hits",
        "indie chill",
        "hip hop essentials",
        "punjabi hits",
        "lofi beats",
        "acoustic favorites",
        "electronic dance hits",
        "classic rock anthems"
    )

    init {
        loadInitialSeeds()
    }

    private fun interleaveSeeds(
        artists: List<YtmMixSeedItem.ArtistSeed>,
        songs: List<YtmMixSeedItem.SongSeed>,
        genres: List<YtmMixSeedItem.GenreSeed>
    ): List<YtmMixSeedItem> {
        val combined = mutableListOf<YtmMixSeedItem>()
        var aIdx = 0
        var sIdx = 0
        var gIdx = 0
        while (aIdx < artists.size || sIdx < songs.size || gIdx < genres.size) {
            if (aIdx < artists.size) combined.add(artists[aIdx++])
            if (sIdx < songs.size) combined.add(songs[sIdx++])
            if (gIdx < genres.size && (combined.size % 3 == 2 || (aIdx >= artists.size && sIdx >= songs.size))) {
                combined.add(genres[gIdx++])
            } else if (aIdx < artists.size) {
                combined.add(artists[aIdx++])
            } else if (sIdx < songs.size) {
                combined.add(songs[sIdx++])
            }
        }
        return combined
    }

    private fun loadInitialSeeds() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSeeds = true) }
            val items = withContext(Dispatchers.IO) {
                val loggedIn = YouTube.hasLoginCookie()
                val artists = mutableListOf<YtmMixSeedItem.ArtistSeed>()
                val songs = mutableListOf<YtmMixSeedItem.SongSeed>()

                fun addArtist(seed: YtmMixSeedItem.ArtistSeed) {
                    if (seed.name.isNotBlank() &&
                        !seed.name.equals("<unknown>", ignoreCase = true) &&
                        artists.none { it.name.equals(seed.name, ignoreCase = true) }
                    ) {
                        artists.add(seed)
                    }
                }

                fun addSong(seed: YtmMixSeedItem.SongSeed) {
                    if (seed.videoId.isNotBlank() && songs.none { it.videoId == seed.videoId }) {
                        songs.add(seed)
                    }
                }

                coroutineScope {
                    // 1. Authenticated YouTube Music Radio Builder + Account Library Artists + Home + Liked Music
                    val radioBuilderDeferred = async {
                        if (loggedIn) {
                            runCatching {
                                YouTube.browse("FEmusic_radio_builder", setLogin = true).getOrNull()
                            }.getOrNull()
                        } else null
                    }
                    val libArtistsDeferred = async {
                        if (loggedIn) {
                            runCatching {
                                YouTube.library("FEmusic_library_corpus_track_artists").getOrNull()
                                    ?: YouTube.library("FEmusic_library_corpus_artists").getOrNull()
                            }.getOrNull()
                        } else null
                    }
                    val homeDeferred = async {
                        runCatching { YouTube.home().getOrNull() }.getOrNull()
                    }
                    val likedDeferred = async {
                        if (loggedIn) {
                            runCatching { YouTube.playlist("LM").getOrNull() }.getOrNull()
                        } else null
                    }
                    val localArtistsDeferred = async {
                        runCatching {
                            musicRepository.getAllArtistsOnce()
                                .asSequence()
                                .filter { it.name.isNotBlank() && !it.name.equals("<unknown>", ignoreCase = true) }
                                .sortedByDescending { it.songCount }
                                .take(24)
                                .toList()
                        }.getOrDefault(emptyList())
                    }
                    val localSongsDeferred = async {
                        runCatching {
                            musicRepository.getRandomSongs(limit = 30)
                                .filter { !it.youtubeId.isNullOrBlank() }
                        }.getOrDefault(emptyList())
                    }

                    // Consume official FEmusic_radio_builder seeds first if available
                    radioBuilderDeferred.await()?.items?.flatMap { it.items }?.forEach { item ->
                        when (item) {
                            is ArtistItem -> addArtist(YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail))
                            is SongItem -> addSong(
                                YtmMixSeedItem.SongSeed(
                                    videoId = item.id,
                                    title = item.title,
                                    artist = item.artists.joinToString(", ") { it.name },
                                    imageUrl = item.thumbnail
                                )
                            )
                            else -> Unit
                        }
                    }

                    // Consume authenticated YouTube Music library artists + save continuation for endless scrolling
                    libArtistsDeferred.await()?.let { page ->
                        libraryArtistsContinuation = page.continuation
                        page.items.filterIsInstance<ArtistItem>().forEach { item ->
                            addArtist(YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail))
                        }
                    }

                    // Consume authenticated Home personalized songs & artists + save continuation
                    homeDeferred.await()?.let { home ->
                        homeContinuation = home.continuation
                        home.sections.flatMap { it.items }.forEach { item ->
                            when (item) {
                                is ArtistItem -> addArtist(YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail))
                                is SongItem -> addSong(
                                    YtmMixSeedItem.SongSeed(
                                        videoId = item.id,
                                        title = item.title,
                                        artist = item.artists.joinToString(", ") { it.name },
                                        imageUrl = item.thumbnail
                                    )
                                )
                                else -> Unit
                            }
                        }
                    }

                    // Consume authenticated Liked Music tracks
                    likedDeferred.await()?.songs?.take(25)?.forEach { item ->
                        addSong(
                            YtmMixSeedItem.SongSeed(
                                videoId = item.id,
                                title = item.title,
                                artist = item.artists.joinToString(", ") { it.name },
                                imageUrl = item.thumbnail
                            )
                        )
                    }

                    // Supplement with local synced artists & songs
                    localArtistsDeferred.await().forEach { row ->
                        addArtist(
                            YtmMixSeedItem.ArtistSeed(
                                id = row.channelId?.takeIf { it.isNotBlank() } ?: row.name,
                                name = row.name,
                                imageUrl = row.effectiveImageUrl
                            )
                        )
                    }
                    localSongsDeferred.await().forEach { row ->
                        addSong(
                            YtmMixSeedItem.SongSeed(
                                videoId = row.youtubeId!!,
                                title = row.title,
                                artist = row.artist,
                                imageUrl = row.albumArtUriString
                            )
                        )
                    }
                }

                // Fallback authenticated search if still sparse
                if (artists.size < 12) {
                    runCatching {
                        YouTube.search("popular music artists", YouTube.SearchFilter.FILTER_ARTIST, setLogin = loggedIn)
                            .getOrNull()?.items?.filterIsInstance<ArtistItem>().orEmpty()
                    }.getOrDefault(emptyList()).forEach { item ->
                        addArtist(YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail))
                    }
                }
                if (songs.size < 12) {
                    runCatching {
                        YouTube.search("trending hits", YouTube.SearchFilter.FILTER_SONG, setLogin = loggedIn)
                            .getOrNull()?.items?.filterIsInstance<SongItem>()?.filterVideo(true).orEmpty()
                    }.getOrDefault(emptyList()).forEach { item ->
                        addSong(
                            YtmMixSeedItem.SongSeed(
                                videoId = item.id,
                                title = item.title,
                                artist = item.artists.joinToString(", ") { it.name },
                                imageUrl = item.thumbnail
                            )
                        )
                    }
                }

                val genres = curatedGenres.mapIndexed { idx, g ->
                    YtmMixSeedItem.GenreSeed(id = "genre_$idx", name = g, accentIndex = idx)
                }
                interleaveSeeds(artists, songs, genres)
            }
            _uiState.update { it.copy(seedGridItems = items, isLoadingSeeds = false) }
        }
    }

    fun loadMoreSeeds() {
        val state = _uiState.value
        if (state.isLoadingSeeds || state.isLoadingMoreSeeds || state.searchQuery.isNotBlank()) return
        if (loadMoreJob?.isActive == true) return

        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreSeeds = true) }
            val newSeeds = withContext(Dispatchers.IO) {
                val loggedIn = YouTube.hasLoginCookie()
                val existingKeys = _uiState.value.seedGridItems.map { it.seedKey }.toHashSet()
                val artists = mutableListOf<YtmMixSeedItem.ArtistSeed>()
                val songs = mutableListOf<YtmMixSeedItem.SongSeed>()

                // 1. Follow library artists continuation if available
                val libCont = libraryArtistsContinuation
                if (!libCont.isNullOrBlank()) {
                    libraryArtistsContinuation = null
                    runCatching { YouTube.libraryContinuation(libCont).getOrNull() }.getOrNull()?.let { page ->
                        libraryArtistsContinuation = page.continuation
                        page.items.filterIsInstance<ArtistItem>().forEach { item ->
                            val seed = YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail)
                            if (existingKeys.add(seed.seedKey)) artists.add(seed)
                        }
                    }
                }

                // 2. Follow personalized home continuation if available
                val hCont = homeContinuation
                if (!hCont.isNullOrBlank()) {
                    homeContinuation = null
                    runCatching { YouTube.home(continuation = hCont).getOrNull() }.getOrNull()?.let { page ->
                        homeContinuation = page.continuation
                        page.sections.flatMap { it.items }.forEach { item ->
                            when (item) {
                                is ArtistItem -> {
                                    val seed = YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail)
                                    if (existingKeys.add(seed.seedKey)) artists.add(seed)
                                }
                                is SongItem -> {
                                    val seed = YtmMixSeedItem.SongSeed(
                                        videoId = item.id,
                                        title = item.title,
                                        artist = item.artists.joinToString(", ") { it.name },
                                        imageUrl = item.thumbnail
                                    )
                                    if (existingKeys.add(seed.seedKey)) songs.add(seed)
                                }
                                else -> Unit
                            }
                        }
                    }
                }

                // 3. Endless authenticated discovery expansion so the user always gets unlimited artists & songs
                if (artists.size + songs.size < 12) {
                    val query = endlessDiscoveryQueries[discoveryPageIndex % endlessDiscoveryQueries.size]
                    discoveryPageIndex++
                    coroutineScope {
                        val aDef = async {
                            runCatching {
                                YouTube.search(query, YouTube.SearchFilter.FILTER_ARTIST, setLogin = loggedIn)
                                    .getOrNull()?.items?.filterIsInstance<ArtistItem>().orEmpty()
                            }.getOrDefault(emptyList())
                        }
                        val sDef = async {
                            runCatching {
                                YouTube.search(query, YouTube.SearchFilter.FILTER_SONG, setLogin = loggedIn)
                                    .getOrNull()?.items?.filterIsInstance<SongItem>()?.filterVideo(true).orEmpty()
                            }.getOrDefault(emptyList())
                        }
                        aDef.await().forEach { item ->
                            val seed = YtmMixSeedItem.ArtistSeed(item.id, item.title, item.thumbnail)
                            if (existingKeys.add(seed.seedKey)) artists.add(seed)
                        }
                        sDef.await().forEach { item ->
                            val seed = YtmMixSeedItem.SongSeed(
                                videoId = item.id,
                                title = item.title,
                                artist = item.artists.joinToString(", ") { it.name },
                                imageUrl = item.thumbnail
                            )
                            if (existingKeys.add(seed.seedKey)) songs.add(seed)
                        }
                    }
                }

                interleaveSeeds(artists, songs, emptyList())
            }

            _uiState.update { current ->
                current.copy(
                    seedGridItems = (current.seedGridItems + newSeeds).distinctBy { it.seedKey },
                    isLoadingMoreSeeds = false
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        searchSongContinuation = null
        searchArtistContinuation = null
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(isSearching = false, isLoadingMoreSearch = false, searchResults = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(320L)
            _uiState.update { it.copy(isSearching = true) }
            val results = withContext(Dispatchers.IO) {
                val loggedIn = YouTube.hasLoginCookie()
                coroutineScope {
                    val artistDeferred = async {
                        runCatching {
                            val res = YouTube.search(trimmed, YouTube.SearchFilter.FILTER_ARTIST, setLogin = loggedIn).getOrNull()
                            searchArtistContinuation = res?.continuation
                            res?.items?.filterIsInstance<ArtistItem>().orEmpty()
                                .map { YtmMixSeedItem.ArtistSeed(it.id, it.title, it.thumbnail) }
                        }.getOrDefault(emptyList())
                    }
                    val songDeferred = async {
                        runCatching {
                            val res = YouTube.search(trimmed, YouTube.SearchFilter.FILTER_SONG, setLogin = loggedIn).getOrNull()
                            searchSongContinuation = res?.continuation
                            res?.items?.filterIsInstance<SongItem>()?.filterVideo(true).orEmpty()
                                .map {
                                    YtmMixSeedItem.SongSeed(
                                        videoId = it.id,
                                        title = it.title,
                                        artist = it.artists.joinToString(", ") { a -> a.name },
                                        imageUrl = it.thumbnail
                                    )
                                }
                        }.getOrDefault(emptyList())
                    }
                    val matchingGenres = curatedGenres
                        .filter { it.contains(trimmed, ignoreCase = true) }
                        .mapIndexed { idx, g -> YtmMixSeedItem.GenreSeed("search_genre_$idx", g, idx) }

                    val artists = artistDeferred.await()
                    val songs = songDeferred.await()
                    val merged = mutableListOf<YtmMixSeedItem>()
                    merged.addAll(artists)
                    merged.addAll(matchingGenres)
                    merged.addAll(songs)
                    if (merged.isEmpty()) {
                        merged.add(YtmMixSeedItem.GenreSeed("custom_$trimmed", trimmed, 0))
                    }
                    merged.distinctBy { it.seedKey }
                }
            }
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    fun loadMoreSearchResults() {
        val state = _uiState.value
        if (state.isSearching || state.isLoadingMoreSearch || state.searchQuery.isBlank()) return
        val songCont = searchSongContinuation
        val artistCont = searchArtistContinuation
        if (songCont.isNullOrBlank() && artistCont.isNullOrBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreSearch = true) }
            val more = withContext(Dispatchers.IO) {
                val loggedIn = YouTube.hasLoginCookie()
                val added = mutableListOf<YtmMixSeedItem>()
                if (!artistCont.isNullOrBlank()) {
                    searchArtistContinuation = null
                    runCatching { YouTube.searchContinuation(artistCont, setLogin = loggedIn).getOrNull() }.getOrNull()?.let { res ->
                        searchArtistContinuation = res.continuation
                        res.items.filterIsInstance<ArtistItem>().forEach {
                            added.add(YtmMixSeedItem.ArtistSeed(it.id, it.title, it.thumbnail))
                        }
                    }
                }
                if (!songCont.isNullOrBlank()) {
                    searchSongContinuation = null
                    runCatching { YouTube.searchContinuation(songCont, setLogin = loggedIn).getOrNull() }.getOrNull()?.let { res ->
                        searchSongContinuation = res.continuation
                        res.items.filterIsInstance<SongItem>().filterVideo(true).forEach {
                            added.add(
                                YtmMixSeedItem.SongSeed(
                                    videoId = it.id,
                                    title = it.title,
                                    artist = it.artists.joinToString(", ") { a -> a.name },
                                    imageUrl = it.thumbnail
                                )
                            )
                        }
                    }
                }
                added
            }
            _uiState.update { current ->
                current.copy(
                    searchResults = (current.searchResults + more).distinctBy { it.seedKey },
                    isLoadingMoreSearch = false
                )
            }
        }
    }

    fun toggleSeed(item: YtmMixSeedItem) {
        _uiState.update { state ->
            val exists = state.selectedSeeds.any { it.seedKey == item.seedKey }
            val updated = if (exists) {
                state.selectedSeeds.filterNot { it.seedKey == item.seedKey }
            } else {
                state.selectedSeeds + item
            }
            state.copy(selectedSeeds = updated)
        }
    }

    fun goToAdjustStep() {
        _uiState.update { it.copy(step = 1, errorMessage = null) }
    }

    fun goToPickMusicStep() {
        _uiState.update { it.copy(step = 0, errorMessage = null) }
    }

    fun setArtistVariety(variety: YtmArtistVariety) {
        _uiState.update { it.copy(artistVariety = variety) }
    }

    fun setMusicDiscovery(discovery: YtmMusicDiscovery) {
        _uiState.update { it.copy(musicDiscovery = discovery) }
    }

    fun toggleFilter(filter: YtmMixFilter) {
        _uiState.update { state ->
            val updated = if (filter in state.selectedFilters) {
                state.selectedFilters - filter
            } else {
                state.selectedFilters + filter
            }
            state.copy(selectedFilters = updated)
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearGeneratedPlaylistId() {
        _uiState.update { it.copy(generatedPlaylistId = null) }
    }

    fun generateMix() {
        val state = _uiState.value
        if (state.isGenerating) return
        val seeds = state.selectedSeeds
        if (seeds.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Pick at least one artist, song, or genre first.") }
            return
        }

        viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    isGenerationSuccess = false,
                    errorMessage = null,
                    generationStatus = "Analyzing your selected artists & vibes…"
                )
            }
            try {
                val filterHints = state.selectedFilters.joinToString(" ") { it.queryHint }.trim()
                val loggedIn = YouTube.hasLoginCookie()
                val targetCount = 65

                val knownLibraryVideoIds: Set<String> = withContext(Dispatchers.IO) {
                    runCatching {
                        musicRepository.getAllSongsOnce()
                            .mapNotNull { it.youtubeId?.takeIf { id -> id.isNotBlank() } }
                            .toSet()
                    }.getOrDefault(emptySet())
                }

                val candidatePool = mutableListOf<Song>()
                val semaphore = Semaphore(4)

                suspend fun fetchDeepRadio(videoId: String, maxPages: Int = 2): List<Song> {
                    val collected = mutableListOf<Song>()
                    val firstEndpoint = WatchEndpoint(videoId = videoId, playlistId = "RDAMVM$videoId")
                    var nextRes = runCatching {
                        YouTube.next(firstEndpoint, followAutomixPreview = true).getOrNull()
                    }.getOrNull() ?: runCatching {
                        YouTube.next(WatchEndpoint(videoId = videoId), followAutomixPreview = true).getOrNull()
                    }.getOrNull()
                    nextRes?.items?.filterVideo(true)?.let { collected.addAll(it.map { s -> s.toNativeSong() }) }

                    var pages = 0
                    while (pages < maxPages && !nextRes?.continuation.isNullOrBlank()) {
                        val cont = nextRes.continuation ?: break
                        val ep = nextRes.endpoint ?: firstEndpoint
                        nextRes = runCatching {
                            YouTube.next(ep, continuation = cont, followAutomixPreview = false).getOrNull()
                        }.getOrNull()
                        nextRes?.items?.filterVideo(true)?.let { collected.addAll(it.map { s -> s.toNativeSong() }) }
                        pages++
                    }
                    return collected
                }

                _uiState.update { it.copy(generationStatus = "Pulling tracks & radio mixes from YouTube Music…") }

                withContext(Dispatchers.IO) {
                    val jobs = seeds.map { seed ->
                        async {
                            semaphore.withPermit {
                                val seedSongs = mutableListOf<Song>()
                                when (seed) {
                                    is YtmMixSeedItem.ArtistSeed -> {
                                        // 1. Authenticated artist page top songs when channel ID is available
                                        if (seed.id.startsWith("UC")) {
                                            runCatching { YouTube.artist(seed.id).getOrNull() }.getOrNull()?.sections
                                                ?.flatMap { it.items }
                                                ?.filterIsInstance<SongItem>()
                                                ?.filterVideo(true)
                                                ?.take(15)
                                                ?.let { artistHits -> seedSongs.addAll(artistHits.map { it.toNativeSong() }) }
                                        }
                                        // 2. Authenticated search with filter hints
                                        val q = if (filterHints.isNotEmpty()) "${seed.name} $filterHints" else seed.name
                                        val searchRes = YouTube.search(q, YouTube.SearchFilter.FILTER_SONG, setLogin = loggedIn).getOrNull()
                                        val topHits = searchRes?.items?.filterIsInstance<SongItem>()?.filterVideo(true).orEmpty()
                                        seedSongs.addAll(topHits.take(15).map { it.toNativeSong() })

                                        // 3. Deep authenticated YouTube Music radio queue (with continuations)
                                        val anchorId = topHits.firstOrNull()?.id ?: seedSongs.firstOrNull()?.youtubeId
                                        if (!anchorId.isNullOrBlank()) {
                                            seedSongs.addAll(fetchDeepRadio(anchorId, maxPages = 2))
                                        }
                                    }
                                    is YtmMixSeedItem.SongSeed -> {
                                        seedSongs.addAll(fetchDeepRadio(seed.videoId, maxPages = 2))
                                    }
                                    is YtmMixSeedItem.GenreSeed -> {
                                        val q = listOf(seed.name, filterHints, "music").filter { it.isNotBlank() }.joinToString(" ")
                                        val searchRes = YouTube.search(q, YouTube.SearchFilter.FILTER_SONG, setLogin = loggedIn).getOrNull()
                                        val genreSongs = searchRes?.items?.filterIsInstance<SongItem>()?.filterVideo(true).orEmpty()
                                        seedSongs.addAll(genreSongs.take(20).map { it.toNativeSong() })
                                        searchRes?.continuation?.let { cont ->
                                            YouTube.searchContinuation(cont, setLogin = loggedIn).getOrNull()
                                                ?.items?.filterIsInstance<SongItem>()?.filterVideo(true)
                                                ?.take(20)
                                                ?.let { more -> seedSongs.addAll(more.map { it.toNativeSong() }) }
                                        }
                                        genreSongs.firstOrNull()?.id?.let { anchorId ->
                                            seedSongs.addAll(fetchDeepRadio(anchorId, maxPages = 1))
                                        }
                                    }
                                }
                                synchronized(candidatePool) {
                                    candidatePool.addAll(seedSongs)
                                }
                            }
                        }
                    }
                    jobs.awaitAll()
                }

                // Rank & filter according to Discovery + Artist Variety
                val deduped = candidatePool
                    .filter { !it.youtubeId.isNullOrBlank() }
                    .distinctBy { it.youtubeId }

                if (deduped.isEmpty()) {
                    throw IllegalStateException("No playable tracks returned from YouTube Music. Try different seeds or filters.")
                }

                val discoverySorted = when (state.musicDiscovery) {
                    YtmMusicDiscovery.FAMILIAR -> deduped.sortedByDescending { song ->
                        val isSeedArtist = seeds.any { seed ->
                            seed is YtmMixSeedItem.ArtistSeed && song.artist.contains(seed.name, ignoreCase = true)
                        }
                        (if (song.youtubeId in knownLibraryVideoIds) 2 else 0) + (if (isSeedArtist) 2 else 0)
                    }
                    YtmMusicDiscovery.DISCOVER -> deduped.sortedBy { song ->
                        if (song.youtubeId in knownLibraryVideoIds) 1 else 0
                    }
                    YtmMusicDiscovery.BLEND -> {
                        val familiar = deduped.filter { it.youtubeId in knownLibraryVideoIds }.shuffled()
                        val fresh = deduped.filter { it.youtubeId !in knownLibraryVideoIds }.shuffled()
                        val interleaved = mutableListOf<Song>()
                        val maxLen = maxOf(familiar.size, fresh.size)
                        for (i in 0 until maxLen) {
                            if (i < familiar.size) interleaved.add(familiar[i])
                            if (i < fresh.size) interleaved.add(fresh[i])
                        }
                        interleaved
                    }
                }

                val baseMaxPerArtist = state.artistVariety.maxPerArtist
                val artistCounts = HashMap<String, Int>()
                val finalSongs = mutableListOf<Song>()
                for (song in discoverySorted) {
                    val primaryArtist = song.artist.substringBefore(",").trim().lowercase()
                    val count = artistCounts[primaryArtist] ?: 0
                    if (count < baseMaxPerArtist) {
                        finalSongs.add(song)
                        artistCounts[primaryArtist] = count + 1
                        if (finalSongs.size >= targetCount) break
                    }
                }
                // Second pass: relax per-artist cap so mixes always reach a rich 50–65 track count
                if (finalSongs.size < targetCount) {
                    for (song in discoverySorted) {
                        if (finalSongs.none { it.youtubeId == song.youtubeId }) {
                            finalSongs.add(song)
                            if (finalSongs.size >= targetCount) break
                        }
                    }
                }

                _uiState.update { it.copy(generationStatus = "Saving your YouTube Music Mix…") }
                withContext(Dispatchers.IO) {
                    musicRepository.insertYoutubeSongs(finalSongs)
                }

                val titlePrefix = seeds.take(2).joinToString(" & ") { it.displayTitle }
                val baseTitle = if (seeds.size > 2) "$titlePrefix + Mix" else "$titlePrefix Mix"
                val songIds = finalSongs.map { "youtube_${it.youtubeId}" }
                val videoIds = finalSongs.mapNotNull { it.youtubeId?.takeIf { id -> id.isNotBlank() } }
                val coverUri = finalSongs.firstOrNull { !it.albumArtUriString.isNullOrBlank() }?.albumArtUriString

                val targetPlaylistId = withContext(Dispatchers.IO) {
                    if (editionHooks.hasYoutubeLoginCookie()) {
                        val uploadedId = editionHooks.createYoutubePlaylist(baseTitle, videoIds)
                            .getOrNull()
                        if (!uploadedId.isNullOrBlank()) {
                            return@withContext "yt_${uploadedId.removePrefix("VL")}"
                        }
                    }
                    playlistPreferencesRepository.createPlaylist(
                        name = baseTitle,
                        songIds = songIds,
                        isAiGenerated = true,
                        coverImageUri = coverUri,
                        source = "YTM_MIX"
                    ).id
                }

                val remainingVisualMs = 5200L - (SystemClock.elapsedRealtime() - startedAt)
                if (remainingVisualMs > 0L) {
                    delay(remainingVisualMs)
                }

                SourceSyncBeacon.emit(
                    source = SyncSourceType.YOUTUBE,
                    title = "YouTube Music Mix Ready",
                    subtitle = "$baseTitle · ${finalSongs.size} tracks"
                )

                _uiState.update {
                    it.copy(
                        isGenerationSuccess = true,
                        generatedPlaylistId = targetPlaylistId
                    )
                }
                delay(1380L)
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isGenerationSuccess = false
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "YTM Mix generation failed")
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isGenerationSuccess = false,
                        errorMessage = e.localizedMessage ?: "Failed to generate YouTube Music Mix"
                    )
                }
            }
        }
    }
}

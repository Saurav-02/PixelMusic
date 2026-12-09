package com.saurav.pixelmusic.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saurav.pixelmusic.data.lastfm.LastFmWebClient
import com.saurav.pixelmusic.data.lastfm.LastFmWebSessionStore
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.presentation.components.SourceSyncBeacon
import com.saurav.pixelmusic.presentation.components.SyncSourceType
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.edition.EditionHooks
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.filterVideo
import timber.log.Timber
import javax.inject.Inject

data class SmartMixUiState(
    val isLastfmLoggedIn: Boolean = false,
    val username: String = "",
    val isGenerating: Boolean = false,
    val isGenerationSuccess: Boolean = false,
    val generationProgress: String = "",
    val selectedMode: String? = null,
    val trackCount: Int = 25,
    val timePeriod: String = "overall", // overall, 12month, 6month, 3month, 1month, 7day
    val seedTrackName: String = "",
    val seedArtistName: String = "",
    val seedArtistInput: String = "",
    val tagInput: String = "",
    val isSearchingSeed: Boolean = false,
    val searchTrackResults: List<LastFmTrack> = emptyList(),
    val searchArtistResults: List<String> = emptyList(),
    val topTracksForSeed: List<LastFmTrack> = emptyList(),
    val topArtistsForSeed: List<String> = emptyList(),
    val isSearchingTopSeeds: Boolean = false,
    val toastMessage: String? = null,
    val generatedPlaylistId: String? = null
)

@HiltViewModel
class SmartMixViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val dailyMixStateHolder: DailyMixStateHolder,
    private val lastFmWebClient: LastFmWebClient,
    private val lastFmWebSessionStore: LastFmWebSessionStore,
    private val editionHooks: EditionHooks,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SmartMixUiState())

    // Daily Mix Generation States for Last.fm Recommendation Generator
    private val _dailyMixGenGenerating = MutableStateFlow(false)
    val dailyMixGenGenerating: StateFlow<Boolean> = _dailyMixGenGenerating.asStateFlow()

    private val _dailyMixGenProgress = MutableStateFlow<String?>(null)
    val dailyMixGenProgress: StateFlow<String?> = _dailyMixGenProgress.asStateFlow()

    private val _dailyMixGenError = MutableStateFlow<String?>(null)
    val dailyMixGenError: StateFlow<String?> = _dailyMixGenError.asStateFlow()

    private val _dailyMixGenSuccess = MutableStateFlow(false)
    val dailyMixGenSuccess: StateFlow<Boolean> = _dailyMixGenSuccess.asStateFlow()
    val uiState: StateFlow<SmartMixUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                lastFmWebSessionStore.isLoggedInFlow,
                lastFmWebSessionStore.usernameFlow,
                userPreferencesRepository.lastfmUsernameFlow
            ) { loggedIn, storeUser, prefUser ->
                val resolvedUser = storeUser.ifBlank { prefUser }.trim()
                loggedIn to resolvedUser
            }.collect { (loggedIn, resolvedUser) ->
                _uiState.update {
                    it.copy(
                        isLastfmLoggedIn = loggedIn,
                        username = resolvedUser
                    )
                }
            }
        }
    }

    fun setSelectedMode(mode: String?) {
        _uiState.update { it.copy(selectedMode = mode) }
    }

    fun setTrackCount(count: Int) {
        _uiState.update { it.copy(trackCount = count) }
    }

    fun setTimePeriod(period: String) {
        _uiState.update { it.copy(timePeriod = period) }
    }

    fun setSeedTrackName(name: String) {
        _uiState.update { it.copy(seedTrackName = name) }
    }

    fun setSeedArtistName(name: String) {
        _uiState.update { it.copy(seedArtistName = name) }
    }

    fun setSeedArtistInput(name: String) {
        _uiState.update { it.copy(seedArtistInput = name) }
    }

    fun setTagInput(tag: String) {
        _uiState.update { it.copy(tagInput = tag) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun clearGeneratedPlaylistId() {
        _uiState.update { it.copy(generatedPlaylistId = null) }
    }

    // --- Search Seed Methods ---

    fun searchSeedTrack() {
        val track = _uiState.value.seedTrackName.trim()
        val artist = _uiState.value.seedArtistName.trim()
        if (track.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "Enter track name to search") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingSeed = true, searchTrackResults = emptyList()) }
            try {
                val tracks = lastFmWebClient.searchTracks(track = track, artist = artist, limit = 15).getOrThrow()
                if (tracks.isNotEmpty()) {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.LASTFM,
                        title = "Fetched from Last.fm",
                        subtitle = "${tracks.size} track matches"
                    )
                }
                _uiState.update { it.copy(searchTrackResults = tracks, isSearchingSeed = false) }
            } catch (e: Exception) {
                Timber.e(e, "Track search failed")
                _uiState.update {
                    it.copy(
                        isSearchingSeed = false,
                        toastMessage = "Search failed: ${e.localizedMessage ?: "Unknown error"}"
                    )
                }
            }
        }
    }

    fun searchSeedArtist() {
        val artist = _uiState.value.seedArtistInput.trim()
        if (artist.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "Enter artist name to search") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingSeed = true, searchArtistResults = emptyList()) }
            try {
                val artists = lastFmWebClient.searchArtists(artist = artist, limit = 15).getOrThrow()
                if (artists.isNotEmpty()) {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.LASTFM,
                        title = "Fetched from Last.fm",
                        subtitle = "${artists.size} artist matches"
                    )
                }
                _uiState.update { it.copy(searchArtistResults = artists, isSearchingSeed = false) }
            } catch (e: Exception) {
                Timber.e(e, "Artist search failed")
                _uiState.update {
                    it.copy(
                        isSearchingSeed = false,
                        toastMessage = "Search failed: ${e.localizedMessage ?: "Unknown error"}"
                    )
                }
            }
        }
    }

    fun loadTopTracksForSeed() {
        val user = _uiState.value.username
        if (user.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingTopSeeds = true, topTracksForSeed = emptyList()) }
            try {
                val tracks = lastFmWebClient.getTopTracks(user, period = "overall", limit = 20).getOrThrow()
                if (tracks.isNotEmpty()) {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.LASTFM,
                        title = "Fetched from Last.fm",
                        subtitle = "Top ${tracks.size} tracks"
                    )
                }
                _uiState.update { it.copy(topTracksForSeed = tracks, isSearchingTopSeeds = false) }
            } catch (e: LastFmWebClient.SessionExpiredException) {
                Timber.w(e, "Last.fm session expired while loading top tracks")
                _uiState.update {
                    it.copy(
                        isSearchingTopSeeds = false,
                        isLastfmLoggedIn = false,
                        toastMessage = e.message
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Load top tracks failed")
                _uiState.update {
                    it.copy(
                        isSearchingTopSeeds = false,
                        toastMessage = "Failed to load top tracks: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun loadTopArtistsForSeed() {
        val user = _uiState.value.username
        if (user.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingTopSeeds = true, topArtistsForSeed = emptyList()) }
            try {
                val artists = lastFmWebClient.getTopArtists(user, period = "overall", limit = 20).getOrThrow()
                if (artists.isNotEmpty()) {
                    SourceSyncBeacon.emit(
                        source = SyncSourceType.LASTFM,
                        title = "Fetched from Last.fm",
                        subtitle = "Top ${artists.size} artists"
                    )
                }
                _uiState.update { it.copy(topArtistsForSeed = artists, isSearchingTopSeeds = false) }
            } catch (e: LastFmWebClient.SessionExpiredException) {
                Timber.w(e, "Last.fm session expired while loading top artists")
                _uiState.update {
                    it.copy(
                        isSearchingTopSeeds = false,
                        isLastfmLoggedIn = false,
                        toastMessage = e.message
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Load top artists failed")
                _uiState.update {
                    it.copy(
                        isSearchingTopSeeds = false,
                        toastMessage = "Failed to load top artists: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    // --- Generation Method ---

    fun generatePlaylist() {
        val state = _uiState.value
        val mode = state.selectedMode ?: return
        val limit = state.trackCount

        viewModelScope.launch {
            if (!lastFmWebSessionStore.hasSession() && lastFmWebSessionStore.canAutoRelogin()) {
                lastFmWebClient.tryAutoRelogin().onSuccess { canonical ->
                    _uiState.update {
                        it.copy(
                            isLastfmLoggedIn = true,
                            username = it.username.ifBlank { canonical }
                        )
                    }
                }
            }
            if (!lastFmWebSessionStore.hasSession()) {
                val msg = if (lastFmWebSessionStore.isSessionExpired()) {
                    "Your Last.fm session has expired. Please log in again in Settings."
                } else {
                    "Link your Last.fm account first in Settings."
                }
                _uiState.update { it.copy(isLastfmLoggedIn = false, toastMessage = msg) }
                return@launch
            }

            val user = state.username.ifBlank {
                lastFmWebSessionStore.getUsername().ifBlank {
                    userPreferencesRepository.lastfmUsernameFlow.first()
                }
            }.trim()
            if (user.isEmpty()) {
                _uiState.update { it.copy(toastMessage = "Link your Last.fm account first in Settings.") }
                return@launch
            }

            val generationStartedAtMs = android.os.SystemClock.elapsedRealtime()
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    isGenerationSuccess = false,
                    generationProgress = "Connecting to Last.fm..."
                )
            }
            try {
                val lastFmTracks = withContext(Dispatchers.IO) {
                    when (mode) {
                        "top" -> fetchTopTracks(user, limit, state.timePeriod)
                        "library" -> fetchTopTracks(user, limit, "overall")
                        "recent" -> fetchRecentTracks(user, limit)
                        "similar-tracks" -> {
                            if (state.seedTrackName.isBlank() || state.seedArtistName.isBlank()) {
                                throw IllegalArgumentException("Enter a seed track and artist")
                            }
                            fetchSimilarTracks(state.seedTrackName, state.seedArtistName, limit)
                        }
                        "similar-artists" -> {
                            if (state.seedArtistInput.isBlank()) {
                                throw IllegalArgumentException("Enter a seed artist")
                            }
                            fetchSimilarArtistTracks(state.seedArtistInput, limit)
                        }
                        "tag" -> {
                            if (state.tagInput.isBlank()) {
                                throw IllegalArgumentException("Enter a genre/tag")
                            }
                            fetchTagTracks(state.tagInput, limit)
                        }
                        "mix" -> fetchMix(user, limit)
                        "recommendations" -> fetchRecommendations(user, limit)
                        else -> emptyList()
                    }
                }

                if (lastFmTracks.isEmpty()) {
                    throw Exception("No tracks found on Last.fm for your selections.")
                }

                val basePlaylistName = generatePlaylistName(mode, state)
                val allPlaylists = playlistPreferencesRepository.userPlaylistsFlow.first()
                var existingPlaylist = allPlaylists.find { it.name.equals(basePlaylistName, ignoreCase = true) }
                var finalPlaylistName = basePlaylistName

                if (existingPlaylist != null && !existingPlaylist.isAiGenerated) {
                    var suffixCounter = 1
                    while (allPlaylists.any { it.name.equals("$basePlaylistName ($suffixCounter)", ignoreCase = true) }) {
                        suffixCounter++
                    }
                    finalPlaylistName = "$basePlaylistName ($suffixCounter)"
                    existingPlaylist = null
                }

                val existingSongIds = existingPlaylist?.songIds?.map { it.removePrefix("youtube_") }?.toSet().orEmpty()

                _uiState.update {
                    it.copy(generationProgress = "Resolving streamable tracks on YouTube Music (0/${lastFmTracks.size})...")
                }

                val resolvedSongs = mutableListOf<Song>()
                val semaphore = Semaphore(3)
                val deferreds = lastFmTracks.map { track ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val song = resolveTrackToYoutubeSong(track)
                            if (song != null) {
                                synchronized(resolvedSongs) {
                                    val ytId = song.youtubeId
                                    if (ytId != null &&
                                        !existingSongIds.contains(ytId) &&
                                        resolvedSongs.none { it.youtubeId == ytId }
                                    ) {
                                        resolvedSongs.add(song)
                                    }
                                    _uiState.update {
                                        it.copy(
                                            generationProgress = "Resolving streamable tracks on YouTube Music (${resolvedSongs.size}/${lastFmTracks.size})..."
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                deferreds.awaitAll()

                val finalSongs = resolvedSongs.take(limit)

                if (finalSongs.isEmpty()) {
                    throw Exception("Could not find playable matches on YouTube Music for any generated tracks.")
                }

                _uiState.update { it.copy(generationProgress = "Saving tracks to local database...") }
                withContext(Dispatchers.IO) {
                    musicRepository.insertYoutubeSongs(finalSongs)
                }

                _uiState.update { it.copy(generationProgress = "Creating your mix playlist...") }
                val songIds = finalSongs.map { "youtube_${it.youtubeId}" }
                val videoIds = finalSongs.mapNotNull { it.youtubeId?.takeIf { id -> id.isNotBlank() } }
                val coverImage = lastFmTracks.firstOrNull { it.imageUrl.isNotEmpty() }?.imageUrl

                val targetPlaylistId = withContext(Dispatchers.IO) {
                    if (editionHooks.hasYoutubeLoginCookie()) {
                        val uploadedId = editionHooks.createYoutubePlaylist(finalPlaylistName, videoIds)
                            .getOrElse { err ->
                                throw Exception("Failed to save playlist to YouTube Music: ${err.localizedMessage ?: "Unknown error"}")
                            }
                        return@withContext "yt_${uploadedId.removePrefix("VL")}"
                    }
                    if (existingPlaylist != null && existingPlaylist.isAiGenerated) {
                        val updated = existingPlaylist.copy(
                            songIds = songIds,
                            coverImageUri = coverImage,
                            lastModified = System.currentTimeMillis()
                        )
                        playlistPreferencesRepository.updatePlaylist(updated)
                        updated.id
                    } else {
                        playlistPreferencesRepository.createPlaylist(
                            name = finalPlaylistName,
                            songIds = songIds,
                            isAiGenerated = true,
                            coverImageUri = coverImage,
                            source = "LASTFM_MIX"
                        ).id
                    }
                }

                val remainingVisualMs = 7000L - (android.os.SystemClock.elapsedRealtime() - generationStartedAtMs)
                if (remainingVisualMs > 0L) {
                    kotlinx.coroutines.delay(remainingVisualMs)
                }
                SourceSyncBeacon.emit(
                    source = SyncSourceType.LASTFM,
                    title = "Last.fm Mix Ready",
                    subtitle = "$finalPlaylistName · ${songIds.size} tracks"
                )
                _uiState.update {
                    it.copy(
                        isGenerationSuccess = true,
                        generatedPlaylistId = targetPlaylistId,
                        toastMessage = null
                    )
                }
                kotlinx.coroutines.delay(1380L)
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isGenerationSuccess = false
                    )
                }
            } catch (e: LastFmWebClient.SessionExpiredException) {
                Timber.w(e, "Last.fm session expired during mix generation")
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isLastfmLoggedIn = false,
                        toastMessage = e.message
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Mix generation failed")
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        toastMessage = "Generation failed: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    private suspend fun resolveTrackToYoutubeSong(track: LastFmTrack): Song? {
        return try {
            val query = "${track.name} ${track.artist}"
            val result = YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
            val songsList = result?.items?.filterIsInstance<SongItem>()?.filterVideo(true).orEmpty()

            val songItem = songsList.firstOrNull {
                val musicVideoType = it.endpoint?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
                musicVideoType == "MUSIC_VIDEO_TYPE_ATV"
            } ?: songsList.firstOrNull() ?: return null

            val native = songItem.toNativeSong()
            native.copy(
                title = if (track.name.isNotBlank()) track.name else native.title,
                artist = if (track.artist.isNotBlank()) track.artist else native.artist,
                album = native.album.takeIf { it.isNotBlank() && it != "YouTube Music" } ?: "YouTube Music"
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun generatePlaylistName(mode: String, state: SmartMixUiState): String {
        return when (mode) {
            "top" -> {
                when (state.timePeriod) {
                    "overall" -> "My Era"
                    "12month" -> "Yearly Vibe"
                    "6month" -> "6M Vibe Check"
                    "3month" -> "3M Vibe Check"
                    "1month" -> "Monthly Vibe"
                    "7day" -> "Weekly Vibe"
                    else -> "My Vibe"
                }
            }
            "library" -> "My Vault"
            "recent" -> "On Repeat"
            "similar-tracks" -> {
                val shortName = if (state.seedTrackName.length > 15) state.seedTrackName.take(15).trim() + "..." else state.seedTrackName.trim()
                "$shortName Vibes"
            }
            "similar-artists" -> {
                val shortName = if (state.seedArtistInput.length > 15) state.seedArtistInput.take(15).trim() + "..." else state.seedArtistInput.trim()
                "Like $shortName"
            }
            "tag" -> {
                val shortName = if (state.tagInput.length > 15) state.tagInput.take(15).trim() + "..." else state.tagInput.trim()
                "${shortName.replaceFirstChar { it.uppercase() }} Vibe"
            }
            "mix" -> "Algorhythm"
            "recommendations" -> "For You"
            else -> "Smart Vibe"
        }
    }

    // --- Last.fm Web Track Fetch Helpers ---

    private suspend fun fetchTopTracks(user: String, limit: Int, period: String): List<LastFmTrack> {
        val page = (1..3).random()
        val fetchLimit = (limit * 3).coerceAtMost(50)
        val tracks = lastFmWebClient.getTopTracks(user, period = period, limit = fetchLimit, page = page).getOrThrow()
        if (tracks.isEmpty() && page > 1) {
            return lastFmWebClient.getTopTracks(user, period = period, limit = fetchLimit, page = 1).getOrThrow().shuffled()
        }
        return tracks.shuffled()
    }

    private suspend fun fetchRecentTracks(user: String, limit: Int): List<LastFmTrack> {
        val fetchLimit = (limit * 3).coerceAtMost(50)
        return lastFmWebClient.getRecentTracks(user, limit = fetchLimit, page = 1).getOrThrow()
    }

    private suspend fun fetchSimilarTracks(track: String, artist: String, limit: Int): List<LastFmTrack> {
        return lastFmWebClient.getSimilarTracks(artist = artist, track = track, limit = (limit * 4).coerceAtMost(100))
            .getOrThrow()
            .shuffled()
    }

    private suspend fun fetchSimilarArtistTracks(artist: String, limit: Int): List<LastFmTrack> {
        val artists = lastFmWebClient.getSimilarArtists(artist = artist, limit = 20).getOrThrow().shuffled().take(8)
        val list = mutableListOf<LastFmTrack>()
        for (a in artists) {
            try {
                val page = (1..3).random()
                val tracks = lastFmWebClient.getArtistTopTracks(a, limit = (limit / 5).coerceAtLeast(4), page = page)
                    .getOrNull().orEmpty()
                if (tracks.isEmpty() && page > 1) {
                    list.addAll(lastFmWebClient.getArtistTopTracks(a, limit = (limit / 5).coerceAtLeast(4), page = 1).getOrNull().orEmpty())
                } else {
                    list.addAll(tracks)
                }
            } catch (e: Exception) {
                // Ignore single artist fetch errors
            }
        }
        return list.shuffled()
    }

    private suspend fun fetchTagTracks(tag: String, limit: Int): List<LastFmTrack> {
        val page = (1..5).random()
        val fetchLimit = (limit * 3).coerceAtMost(50)
        val tracks = lastFmWebClient.getTagTopTracks(tag = tag, limit = fetchLimit, page = page).getOrThrow()
        if (tracks.isEmpty() && page > 1) {
            return lastFmWebClient.getTagTopTracks(tag = tag, limit = fetchLimit, page = 1).getOrThrow().shuffled()
        }
        return tracks.shuffled()
    }

    private suspend fun fetchMix(user: String, total: Int): List<LastFmTrack> {
        val weighted = mutableListOf<Pair<LastFmTrack, Int>>()

        // Bucket A (weight 3) - Recent plays similarity
        try {
            val recent = lastFmWebClient.getRecentTracks(user, limit = 50, page = 1).getOrThrow()
            val recentSeeds = recent.shuffled().take(6)
            recentSeeds.forEach { weighted.add(it to 3) }

            for (seed in recentSeeds.take(4)) {
                try {
                    lastFmWebClient.getSimilarTracks(
                        artist = seed.artist,
                        track = seed.name,
                        limit = (total / 6).coerceAtLeast(5)
                    ).getOrNull()?.forEach { weighted.add(it to 3) }
                } catch (_: Exception) {}
            }
        } catch (e: LastFmWebClient.SessionExpiredException) {
            throw e
        } catch (_: Exception) {}

        // Bucket B (weight 2) - Top tracks period
        try {
            val period = listOf("1month", "3month", "6month", "12month").random()
            lastFmWebClient.getTopTracks(user, period = period, limit = 30, page = 1)
                .getOrThrow()
                .forEach { weighted.add(it to 2) }
        } catch (e: LastFmWebClient.SessionExpiredException) {
            throw e
        } catch (_: Exception) {}

        // Bucket B2 (weight 2) - Similar artists of top artists
        var topArtists = emptyList<String>()
        try {
            val period = listOf("overall", "12month", "6month").random()
            topArtists = lastFmWebClient.getTopArtists(user, period = period, limit = 30, page = 1).getOrThrow()
        } catch (e: LastFmWebClient.SessionExpiredException) {
            throw e
        } catch (_: Exception) {}

        for (artist in topArtists.shuffled().take(3)) {
            try {
                val simPool = lastFmWebClient.getSimilarArtists(artist = artist, limit = 12)
                    .getOrNull().orEmpty().shuffled().take(3)
                for (sa in simPool) {
                    try {
                        val page = (1..3).random()
                        val tracks = lastFmWebClient.getArtistTopTracks(
                            artist = sa,
                            limit = (total / 12).coerceAtLeast(4),
                            page = page
                        ).getOrNull().orEmpty()
                        tracks.forEach { weighted.add(it to 2) }
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
        }

        // Bucket C (weight 1) - Genre tags discovery
        try {
            val tags = lastFmWebClient.getTopTags(user, limit = 8).getOrThrow()
            if (tags.isNotEmpty()) {
                val tag = tags.take(5).random()
                val page = (1..5).random()
                lastFmWebClient.getTagTopTracks(
                    tag = tag,
                    limit = (total * 0.4).toInt().coerceAtLeast(5),
                    page = page
                ).getOrNull()?.forEach { weighted.add(it to 1) }
            }
        } catch (e: LastFmWebClient.SessionExpiredException) {
            throw e
        } catch (_: Exception) {}

        val deduped = mutableMapOf<String, Pair<LastFmTrack, Int>>()
        for ((track, weight) in weighted) {
            val k = "${track.name}|${track.artist}".lowercase()
            val existing = deduped[k]
            if (existing == null || weight > existing.second) {
                deduped[k] = track to weight
            }
        }

        val merged = listOf(3, 2, 1).flatMap { w ->
            deduped.values.filter { it.second == w }.map { it.first }.shuffled()
        }

        val artistCount = mutableMapOf<String, Int>()
        return merged.filter { track ->
            val ak = track.artist.lowercase()
            val count = artistCount[ak] ?: 0
            artistCount[ak] = count + 1
            count < 3
        }.take(total)
    }

    private suspend fun fetchRecommendations(user: String, total: Int): List<LastFmTrack> {
        val topTrackKeys = mutableSetOf<String>()
        val topTrackSeeds = mutableListOf<LastFmTrack>()
        val recentTrackKeys = mutableSetOf<String>()
        val recentTrackSeeds = mutableListOf<LastFmTrack>()
        val topArtistNames = mutableSetOf<String>()
        val recentArtists = mutableSetOf<String>()
        val topTags = mutableListOf<String>()

        var firstError: Throwable? = null
        coroutineScope {
            val d1 = async { lastFmWebClient.getTopTracks(user, period = "overall", limit = 50, page = 1) }
            val d2 = async { lastFmWebClient.getRecentTracks(user, limit = 50, page = 1) }
            val d3 = async { lastFmWebClient.getTopArtists(user, period = "overall", limit = 30, page = 1) }
            val d4 = async { lastFmWebClient.getTopTags(user, limit = 15) }
            val d5 = async { lastFmWebClient.getLovedTracks(user, limit = 30, page = 1) }

            val res1 = d1.await()
            val res2 = d2.await()
            val res3 = d3.await()
            val res4 = d4.await()
            val res5 = d5.await()

            val errors = listOf(res1, res2, res3, res4, res5).mapNotNull { it.exceptionOrNull() }
            errors.firstOrNull { it is LastFmWebClient.SessionExpiredException }?.let { throw it }
            firstError = errors.firstOrNull()

            res1.getOrNull()?.forEach { t ->
                val k = "${t.name}|${t.artist}".lowercase()
                topTrackKeys.add(k)
                topTrackSeeds.add(t)
            }
            res2.getOrNull()?.forEach { t ->
                val k = "${t.name}|${t.artist}".lowercase()
                val ak = t.artist.lowercase()
                recentTrackKeys.add(k)
                recentTrackSeeds.add(t)
                recentArtists.add(ak)
            }
            res3.getOrNull()?.forEach { a ->
                topArtistNames.add(a.lowercase())
            }
            res4.getOrNull()?.forEach { tag ->
                topTags.add(tag.lowercase())
            }
            res5.getOrNull()?.forEach { t ->
                val k = "${t.name}|${t.artist}".lowercase()
                topTrackKeys.add(k)
                topTrackSeeds.add(t)
            }
        }

        val weighted = java.util.Collections.synchronizedList(mutableListOf<Pair<LastFmTrack, Int>>())

        coroutineScope {
            // Bucket A (weight 4) - similar to recent seeds
            launch {
                val seeds = recentTrackSeeds.shuffled().take(6)
                seeds.forEach { seed ->
                    try {
                        lastFmWebClient.getSimilarTracks(seed.artist, seed.name, limit = 30)
                            .getOrNull()?.forEach { weighted.add(it to 4) }
                    } catch (_: Exception) {}
                }
            }
            // Bucket B (weight 3) - similar to top/loved seeds
            launch {
                val seeds = topTrackSeeds.shuffled().take(5)
                seeds.forEach { seed ->
                    try {
                        lastFmWebClient.getSimilarTracks(seed.artist, seed.name, limit = 25)
                            .getOrNull()?.forEach { weighted.add(it to 3) }
                    } catch (_: Exception) {}
                }
            }
            // Bucket C (weight 2) - top tracks from similar artists
            launch {
                val artists = topArtistNames.shuffled().take(6)
                artists.forEach { art ->
                    try {
                        val simList = lastFmWebClient.getSimilarArtists(art, limit = 15)
                            .getOrNull().orEmpty().shuffled().take(4)
                        simList.forEach { sa ->
                            try {
                                val page = (1..3).random()
                                lastFmWebClient.getArtistTopTracks(sa, limit = 10, page = page)
                                    .getOrNull()?.forEach { weighted.add(it to 2) }
                            } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {}
                }
            }
            // Bucket D (weight 1) - genre discoveries
            if (topTags.isNotEmpty()) {
                launch {
                    val tags = topTags.shuffled().take(4)
                    tags.forEach { tag ->
                        try {
                            val page = (1..5).random()
                            val limitVal = (total * 0.35).toInt().coerceAtLeast(5)
                            lastFmWebClient.getTagTopTracks(tag, limit = limitVal, page = page)
                                .getOrNull()?.forEach { weighted.add(it to 1) }
                        } catch (_: Exception) {}
                    }
                }
            }
        }

        if (topTrackSeeds.isEmpty() && recentTrackSeeds.isEmpty() && topArtistNames.isEmpty() && topTags.isEmpty() && firstError != null) {
            throw firstError!!
        }

        if (weighted.isEmpty()) {
            val fallbackArtists = (topArtistNames + recentArtists).distinct().shuffled().take(8)
            fallbackArtists.forEach { art ->
                runCatching {
                    lastFmWebClient.getArtistTopTracks(art, limit = 8, page = 1)
                        .getOrNull()?.forEach { weighted.add(it to 2) }
                }
            }
            if (weighted.isEmpty()) {
                topTrackSeeds.forEach { weighted.add(it to 2) }
                recentTrackSeeds.forEach { weighted.add(it to 1) }
            }
        }

        val deduped = mutableMapOf<String, Pair<LastFmTrack, Int>>()
        for ((track, weight) in weighted) {
            val k = "${track.name}|${track.artist}".lowercase()
            val existing = deduped[k]
            if (existing == null || weight > existing.second) {
                deduped[k] = track to weight
            }
        }

        val scored = deduped.values.map { (track, weight) ->
            val score = scoreTrack(track, weight, recentTrackKeys, topArtistNames, recentArtists, topTrackKeys)
            Triple(track, weight, score)
        }

        var filtered = scored.filter { it.third >= 30 }
        if (filtered.size < (total * 0.65).toInt()) {
            filtered = scored.filter { it.third >= 10 }
        }
        if (filtered.size < (total * 0.5).toInt()) {
            val filteredKeys = filtered.map { "${it.first.name}|${it.first.artist}".lowercase() }.toSet()
            val supplements = scored.filter { it.third != -1 && "${it.first.name}|${it.first.artist}".lowercase() !in filteredKeys }
                .sortedByDescending { it.third }
            filtered = filtered + supplements
        }
        if (filtered.isEmpty() && scored.isNotEmpty()) {
            filtered = scored.sortedByDescending { it.third }
        }

        filtered = filtered.sortedByDescending { it.third }

        val familiarTarget = (total * 0.60).toInt()
        val discoveryTarget = (total * 0.40).toInt()
        val familiarPool = filtered.filter { it.second >= 3 }
        val discoveryPool = filtered.filter { it.second <= 2 }

        var balanced = familiarPool.take(familiarTarget) + discoveryPool.take(discoveryTarget)
        if (balanced.size < total) {
            val balancedKeys = balanced.map { "${it.first.name}|${it.first.artist}".lowercase() }.toSet()
            val extras = filtered.filter { "${it.first.name}|${it.first.artist}".lowercase() !in balancedKeys }
            balanced = balanced + extras
        }

        val artistCount = mutableMapOf<String, Int>()
        return balanced.map { it.first }.filter { track ->
            val ak = track.artist.lowercase()
            val count = artistCount[ak] ?: 0
            artistCount[ak] = count + 1
            count < 2
        }.take(total)
    }

    private fun scoreTrack(
        track: LastFmTrack,
        bucketWeight: Int,
        recentTrackKeys: Set<String>,
        topArtistNames: Set<String>,
        recentArtists: Set<String>,
        topTrackKeys: Set<String>
    ): Int {
        val trackKey = "${track.name}|${track.artist}".lowercase()
        val artistKey = track.artist.lowercase()

        if (recentTrackKeys.contains(trackKey)) return -1

        var score = 0
        when (bucketWeight) {
            4 -> score += 40
            3 -> score += 30
            2 -> score += 20
        }

        if (topArtistNames.contains(artistKey)) score += 50
        if (recentArtists.contains(artistKey)) score += 30
        if (topTrackKeys.contains(trackKey)) score -= 15

        return score.coerceAtLeast(0)
    }

    private suspend fun <T> coroutineScope(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T {
        return kotlinx.coroutines.coroutineScope(block)
    }

    fun dismissDailyMixGenSheet() {
        _dailyMixGenError.value = null
        _dailyMixGenSuccess.value = false
        _dailyMixGenGenerating.value = false
        _dailyMixGenProgress.value = null
    }

    fun generateDailyMixLastFm(
        mode: String,
        trackCount: Int,
        timePeriod: String = "overall",
        seedTrackName: String = "",
        seedArtistName: String = "",
        seedArtistInput: String = "",
        tagInput: String = ""
    ) {
        viewModelScope.launch {
            if (!lastFmWebSessionStore.hasSession() && lastFmWebSessionStore.canAutoRelogin()) {
                lastFmWebClient.tryAutoRelogin().onSuccess { canonical ->
                    _uiState.update {
                        it.copy(
                            isLastfmLoggedIn = true,
                            username = it.username.ifBlank { canonical }
                        )
                    }
                }
            }
            if (!lastFmWebSessionStore.hasSession()) {
                _dailyMixGenError.value = if (lastFmWebSessionStore.isSessionExpired()) {
                    "Your Last.fm session has expired. Please log in again in Settings."
                } else {
                    "Link your Last.fm account first in Settings."
                }
                return@launch
            }

            val user = _uiState.value.username.ifBlank {
                lastFmWebSessionStore.getUsername().ifBlank {
                    userPreferencesRepository.lastfmUsernameFlow.first()
                }
            }.trim()
            if (user.isEmpty()) {
                _dailyMixGenError.value = "Link your Last.fm account first in Settings."
                return@launch
            }

            val generationStartedAtMs = android.os.SystemClock.elapsedRealtime()
            _dailyMixGenGenerating.value = true
            _dailyMixGenError.value = null
            _dailyMixGenSuccess.value = false
            _dailyMixGenProgress.value = "Connecting to Last.fm..."

            try {
                val lastFmTracks = withContext(Dispatchers.IO) {
                    when (mode) {
                        "top" -> fetchTopTracks(user, trackCount, timePeriod)
                        "library" -> fetchTopTracks(user, trackCount, "overall")
                        "recent" -> fetchRecentTracks(user, trackCount)
                        "similar-tracks" -> {
                            if (seedTrackName.isBlank() || seedArtistName.isBlank()) {
                                throw IllegalArgumentException("Enter a seed track and artist")
                            }
                            fetchSimilarTracks(seedTrackName, seedArtistName, trackCount)
                        }
                        "similar-artists" -> {
                            if (seedArtistInput.isBlank()) {
                                throw IllegalArgumentException("Enter a seed artist")
                            }
                            fetchSimilarArtistTracks(seedArtistInput, trackCount)
                        }
                        "tag" -> {
                            if (tagInput.isBlank()) {
                                throw IllegalArgumentException("Enter a genre/tag")
                            }
                            fetchTagTracks(tagInput, trackCount)
                        }
                        "mix" -> fetchMix(user, trackCount)
                        "recommendations" -> fetchRecommendations(user, trackCount)
                        else -> emptyList()
                    }
                }

                if (lastFmTracks.isEmpty()) {
                    throw Exception("No tracks found on Last.fm for your selections.")
                }

                _dailyMixGenProgress.value = "Resolving tracks on YouTube Music (0/${lastFmTracks.size})..."

                val resolvedSongs = mutableListOf<Song>()
                val semaphore = Semaphore(3)
                val deferreds = lastFmTracks.map { track ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val song = resolveTrackToYoutubeSong(track)
                            if (song != null) {
                                synchronized(resolvedSongs) {
                                    if (resolvedSongs.none { it.id == song.id || (song.youtubeId != null && it.youtubeId == song.youtubeId) }) {
                                        resolvedSongs.add(song)
                                    }
                                    _dailyMixGenProgress.value = "Resolving tracks on YouTube Music (${resolvedSongs.size}/${lastFmTracks.size})..."
                                }
                            }
                        }
                    }
                }
                deferreds.awaitAll()

                if (resolvedSongs.isEmpty()) {
                    throw Exception("Could not find playable matches on YouTube Music.")
                }

                _dailyMixGenProgress.value = "Saving tracks to local database..."
                withContext(Dispatchers.IO) {
                    musicRepository.insertYoutubeSongs(resolvedSongs)
                }

                val remainingVisualMs = 7000L - (android.os.SystemClock.elapsedRealtime() - generationStartedAtMs)
                if (remainingVisualMs > 0L) {
                    kotlinx.coroutines.delay(remainingVisualMs)
                }

                _dailyMixGenProgress.value = "Updating Daily Mix songs..."
                dailyMixStateHolder.setDailyMixSongs(resolvedSongs)

                _dailyMixGenSuccess.value = true
                _dailyMixGenProgress.value = "Success! Daily Mix updated."
            } catch (e: LastFmWebClient.SessionExpiredException) {
                Timber.w(e, "Last.fm session expired during Daily Mix generation")
                _uiState.update { it.copy(isLastfmLoggedIn = false) }
                _dailyMixGenError.value = e.message
            } catch (e: Exception) {
                Timber.e(e, "Daily Mix Last.fm generation failed")
                _dailyMixGenError.value = e.localizedMessage ?: "Unknown error"
            } finally {
                _dailyMixGenGenerating.value = false
            }
        }
    }
}

package com.saurav.pixelmusic.edition

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import com.saurav.pixelmusic.data.DailyMixManager
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.stats.PlaybackStatsRepository
import com.saurav.pixelmusic.presentation.components.AiPlaylistSheet
import com.saurav.pixelmusic.presentation.viewmodel.LastFmTrack
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import com.saurav.pixelmusic.presentation.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineEditionUiBridge @Inject constructor(
    private val dailyMixManager: DailyMixManager,
    private val playbackStatsRepository: PlaybackStatsRepository
) : EditionUiBridge {
    override fun registerYtmRoutes(
        builder: NavGraphBuilder,
        navController: NavHostController,
        playerViewModel: PlayerViewModel,
        paddingValues: PaddingValues
    ) = Unit

    override fun registerSetupAuthRoute(
        builder: NavGraphBuilder,
        setupNavController: NavHostController
    ) = Unit

    @Composable
    override fun PixelJamSheetHost(
        playerViewModel: PlayerViewModel,
        onDismiss: () -> Unit
    ) = Unit

    @Composable
    override fun MusicRecognitionOverlayHost(
        visible: Boolean,
        onDismiss: () -> Unit,
        onSongRecognized: (Song) -> Unit
    ) = Unit

    @Composable
    override fun ExpandableAccountCardHost(
        navController: NavController,
        settingsViewModel: SettingsViewModel
    ) = Unit

    @Composable
    override fun AdvancedTokenLoginDialogHost(
        showDialog: Boolean,
        useAuthViewModel: Boolean,
        onDismiss: () -> Unit,
        onTokenSaved: (String) -> Unit
    ) = Unit

    @Composable
    override fun HomeFavoriteArtistReleasesHost(
        navController: NavController,
        playerViewModel: PlayerViewModel
    ) = Unit

    @Composable
    override fun DailyMixGenSheetHost(
        playerViewModel: PlayerViewModel,
        showSheet: Boolean,
        onDismiss: () -> Unit
    ) {
        if (!showSheet) return
        val scope = rememberCoroutineScope()
        val allSongs by playerViewModel.allSongsFlow.collectAsStateWithLifecycle()
        val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()

        var isGenerating by remember { mutableStateOf(false) }
        var isSuccess by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf<String?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var topTracks by remember { mutableStateOf<List<LastFmTrack>>(emptyList()) }
        var topArtists by remember { mutableStateOf<List<String>>(emptyList()) }
        var searchTrackResults by remember { mutableStateOf<List<LastFmTrack>>(emptyList()) }
        var searchArtistResults by remember { mutableStateOf<List<String>>(emptyList()) }
        var isSearchingSeeds by remember { mutableStateOf(false) }
        var isSearchingTopSeeds by remember { mutableStateOf(false) }

        AiPlaylistSheet(
            onDismiss = {
                isGenerating = false
                isSuccess = false
                status = null
                error = null
                onDismiss()
            },
            onGenerateClick = { mode, count, _, seedTrackName, seedArtistName, seedArtistInput, tagInput ->
                if (isGenerating) return@AiPlaylistSheet
                isGenerating = true
                isSuccess = false
                error = null
                status = "Scanning your local library…"
                scope.launch {
                    try {
                        val generated = withContext(Dispatchers.IO) {
                            if (allSongs.isEmpty()) return@withContext emptyList()
                            val targetCount = count.coerceIn(5, 100)
                            when (mode) {
                                "recent" -> {
                                    val recent = allSongs.sortedByDescending { it.dateAdded }.take(targetCount)
                                    val diverse = dailyMixManager.generateDailyMix(allSongs, favoriteIds, targetCount, forceRefresh = true)
                                    (recent + diverse).distinctBy { it.id }.take(targetCount)
                                }
                                "top" -> {
                                    val mostPlayedIds = runCatching {
                                        playbackStatsRepository.loadMostPlayedTracks(limit = targetCount).map { it.songId }.toSet()
                                    }.getOrDefault(emptySet())
                                    val topPool = allSongs.filter { it.id in mostPlayedIds || it.id in favoriteIds }
                                    val base = if (topPool.isNotEmpty()) topPool else allSongs
                                    val mix = dailyMixManager.generateYourMix(base, favoriteIds, targetCount, forceRefresh = true)
                                    if (mix.size < targetCount) {
                                        (mix + dailyMixManager.generateDailyMix(allSongs, favoriteIds, targetCount, forceRefresh = true))
                                            .distinctBy { it.id }.take(targetCount)
                                    } else mix
                                }
                                "library", "mix" -> {
                                    dailyMixManager.generateYourMix(allSongs, favoriteIds, targetCount, forceRefresh = true)
                                }
                                "similar-tracks" -> {
                                    val seed = allSongs.firstOrNull {
                                        it.title.equals(seedTrackName.trim(), ignoreCase = true) &&
                                            (seedArtistName.isBlank() || it.displayArtist.contains(seedArtistName.trim(), ignoreCase = true))
                                    } ?: allSongs.firstOrNull {
                                        it.title.contains(seedTrackName.trim(), ignoreCase = true)
                                    }
                                    val seedGenre = seed?.genre?.trim()?.takeIf { it.isNotEmpty() }
                                    val seedArtist = seed?.displayArtist?.trim().orEmpty().ifEmpty { seedArtistName.trim() }
                                    val matched = allSongs.filter { s ->
                                        s.id != seed?.id && (
                                            (seedArtist.isNotEmpty() && s.displayArtist.contains(seedArtist, ignoreCase = true)) ||
                                                (seedGenre != null && s.genre.equals(seedGenre, ignoreCase = true)) ||
                                                (seed != null && s.album.equals(seed.album, ignoreCase = true))
                                            )
                                    }.shuffled()
                                    val filler = dailyMixManager.generateDailyMix(allSongs, favoriteIds, targetCount, forceRefresh = true)
                                    (listOfNotNull(seed) + matched + filler).distinctBy { it.id }.take(targetCount)
                                }
                                "similar-artists" -> {
                                    val artistQuery = seedArtistInput.trim()
                                    val artistGenres = allSongs
                                        .filter { it.displayArtist.contains(artistQuery, ignoreCase = true) }
                                        .mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotEmpty() } }
                                        .toSet()
                                    val artistSongs = allSongs.filter {
                                        it.displayArtist.contains(artistQuery, ignoreCase = true)
                                    }.shuffled()
                                    val genreSongs = if (artistGenres.isNotEmpty()) {
                                        allSongs.filter { s ->
                                            s.genre?.trim()?.let { g -> artistGenres.any { it.equals(g, ignoreCase = true) } } == true
                                        }.shuffled()
                                    } else emptyList()
                                    val filler = dailyMixManager.generateDailyMix(allSongs, favoriteIds, targetCount, forceRefresh = true)
                                    (artistSongs + genreSongs + filler).distinctBy { it.id }.take(targetCount)
                                }
                                "tag" -> {
                                    val q = tagInput.trim()
                                    val tagged = allSongs.filter { s ->
                                        (s.genre?.contains(q, ignoreCase = true) == true) ||
                                            s.title.contains(q, ignoreCase = true) ||
                                            s.album.contains(q, ignoreCase = true) ||
                                            s.displayArtist.contains(q, ignoreCase = true)
                                    }.shuffled()
                                    if (tagged.isEmpty()) {
                                        emptyList()
                                    } else {
                                        val filler = dailyMixManager.generateDailyMix(allSongs, favoriteIds, targetCount, forceRefresh = true)
                                        (tagged + filler).distinctBy { it.id }.take(targetCount)
                                    }
                                }
                                else -> {
                                    dailyMixManager.generateDailyMix(allSongs, favoriteIds, targetCount, forceRefresh = true)
                                }
                            }
                        }
                        if (generated.isEmpty()) {
                            error = if (mode == "tag" && tagInput.isNotBlank()) {
                                "No local songs matched \"$tagInput\""
                            } else {
                                "No songs available in your local library"
                            }
                            isGenerating = false
                        } else {
                            status = "Updating your Daily Mix…"
                            playerViewModel.setDailyMixSongs(generated)
                            isGenerating = false
                            isSuccess = true
                        }
                    } catch (e: Exception) {
                        error = e.message ?: "Failed to generate local Daily Mix"
                        isGenerating = false
                    }
                }
            },
            isGenerating = isGenerating,
            isSuccess = isSuccess,
            status = status,
            error = error,
            onRetry = {
                error = null
                isGenerating = false
                isSuccess = false
            },
            topTracks = topTracks,
            topArtists = topArtists,
            searchTrackResults = searchTrackResults,
            searchArtistResults = searchArtistResults,
            isSearchingSeeds = isSearchingSeeds,
            isSearchingTopSeeds = isSearchingTopSeeds,
            onSearchTrack = { track, artist ->
                isSearchingSeeds = true
                val tq = track.trim()
                val aq = artist.trim()
                searchTrackResults = allSongs.asSequence()
                    .filter { s ->
                        (tq.isEmpty() || s.title.contains(tq, ignoreCase = true)) &&
                            (aq.isEmpty() || s.displayArtist.contains(aq, ignoreCase = true))
                    }
                    .take(12)
                    .map { LastFmTrack(name = it.title, artist = it.displayArtist) }
                    .toList()
                isSearchingSeeds = false
            },
            onSearchArtist = { artist ->
                isSearchingSeeds = true
                val aq = artist.trim()
                searchArtistResults = allSongs.asSequence()
                    .map { it.displayArtist.trim() }
                    .filter { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) && (aq.isEmpty() || it.contains(aq, ignoreCase = true)) }
                    .distinct()
                    .take(12)
                    .toList()
                isSearchingSeeds = false
            },
            onLoadTopTracks = {
                isSearchingTopSeeds = true
                scope.launch {
                    val mostPlayedIds = withContext(Dispatchers.IO) {
                        runCatching { playbackStatsRepository.loadMostPlayedTracks(limit = 25).map { it.songId }.toSet() }.getOrDefault(emptySet())
                    }
                    topTracks = allSongs
                        .sortedByDescending { (if (it.id in mostPlayedIds) 2 else 0) + (if (it.id in favoriteIds) 1 else 0) }
                        .take(12)
                        .map { LastFmTrack(name = it.title, artist = it.displayArtist) }
                    isSearchingTopSeeds = false
                }
            },
            onLoadTopArtists = {
                isSearchingTopSeeds = true
                topArtists = allSongs.asSequence()
                    .map { it.displayArtist.trim() }
                    .filter { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
                    .groupingBy { it }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
                    .take(12)
                    .map { it.key }
                isSearchingTopSeeds = false
            },
            isLocalMode = true
        )
    }

    override fun openYtmMixScreen(navController: NavController) = Unit

    @Composable
    override fun HomeQuickPicksHost(
        navController: NavController,
        playerViewModel: PlayerViewModel,
        displayMode: com.saurav.pixelmusic.data.preferences.QuickPicksDisplayMode,
        sectionStyle: com.saurav.pixelmusic.data.preferences.QuickPicksSectionStyle,
        notInterestedSongIds: Set<String>,
        onOpenSongInfo: (Song) -> Unit
    ) = Unit
}

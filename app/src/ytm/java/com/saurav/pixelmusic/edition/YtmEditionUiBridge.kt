package com.saurav.pixelmusic.edition

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.QuickPicksDisplayMode
import com.saurav.pixelmusic.data.preferences.QuickPicksSectionStyle
import com.saurav.pixelmusic.data.remote.youtube.YtAccount
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.presentation.components.AiPlaylistSheet
import com.saurav.pixelmusic.presentation.components.ExpandableAccountCard
import com.saurav.pixelmusic.presentation.components.FavoriteArtistReleasesSection
import com.saurav.pixelmusic.presentation.components.MusicRecognitionOverlay
import com.saurav.pixelmusic.presentation.components.QuickPicksSection
import com.saurav.pixelmusic.presentation.components.player.PixelJamSheet
import com.saurav.pixelmusic.presentation.navigation.Screen
import com.saurav.pixelmusic.presentation.navigation.navigateSafely
import com.saurav.pixelmusic.presentation.screens.AccountsScreen
import com.saurav.pixelmusic.presentation.screens.AdvancedTokenLoginDialog
import com.saurav.pixelmusic.presentation.screens.youtube.AuthViewModel
import com.saurav.pixelmusic.presentation.screens.ChartsScreen
import com.saurav.pixelmusic.presentation.screens.ExploreScreen
import com.saurav.pixelmusic.presentation.screens.MoodDetailScreen
import com.saurav.pixelmusic.presentation.screens.MoodsAndGenresScreen
import com.saurav.pixelmusic.presentation.screens.NewReleasesScreen
import com.saurav.pixelmusic.presentation.screens.PixelJamSettingsScreen
import com.saurav.pixelmusic.presentation.screens.PodcastsScreen
import com.saurav.pixelmusic.presentation.screens.QuickPicksAllScreen
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.saurav.pixelmusic.presentation.screens.SmartMixScreen
import com.saurav.pixelmusic.presentation.screens.YtmMixScreen

import com.saurav.pixelmusic.presentation.screens.youtube.AuthScreen
import com.saurav.pixelmusic.presentation.viewmodel.FavoriteArtistReleasesViewModel
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import com.saurav.pixelmusic.presentation.viewmodel.QuickPicksViewModel
import com.saurav.pixelmusic.presentation.viewmodel.SettingsViewModel
import com.saurav.pixelmusic.presentation.viewmodel.SmartMixViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YtmEditionUiBridge @Inject constructor() : EditionUiBridge {
    override fun registerYtmRoutes(
        builder: NavGraphBuilder,
        navController: NavHostController,
        playerViewModel: PlayerViewModel,
        paddingValues: PaddingValues
    ) {
        with(builder) {
            composable(Screen.Explore.route) {
                ExploreScreen(
                    navController = navController,
                    playerViewModel = playerViewModel,
                    paddingValuesParent = paddingValues
                )
            }
            composable(Screen.Charts.route) {
                ChartsScreen(
                    navController = navController,
                    playerViewModel = playerViewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }
            composable(Screen.NewReleases.route) {
                NewReleasesScreen(
                    navController = navController,
                    playerViewModel = playerViewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }
            composable(Screen.MoodsAndGenres.route) {
                MoodsAndGenresScreen(
                    navController = navController,
                    onBackClick = { navController.popBackStack() }
                )
            }
            composable(
                route = Screen.MoodDetail.route,
                arguments = listOf(
                    navArgument("title") { type = NavType.StringType },
                    navArgument("browseId") {
                        type = NavType.StringType
                        defaultValue = "FEmusic_moods_and_genre_category"
                    },
                    navArgument("params") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val title = backStackEntry.arguments?.getString("title").orEmpty()
                val browseId = backStackEntry.arguments?.getString("browseId") ?: "FEmusic_moods_and_genre_category"
                val params = backStackEntry.arguments?.getString("params")?.takeIf { it.isNotBlank() }
                MoodDetailScreen(
                    title = title,
                    browseId = browseId,
                    params = params,
                    navController = navController,
                    playerViewModel = playerViewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }
            composable(
                route = Screen.Podcasts.route,
                enterTransition = {
                    slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 3 } +
                        fadeIn(tween(240, easing = FastOutSlowInEasing))
                },
                exitTransition = {
                    slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 6 } +
                        fadeOut(tween(180))
                },
                popEnterTransition = {
                    slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 6 } +
                        fadeIn(tween(240, easing = FastOutSlowInEasing))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 3 } +
                        fadeOut(tween(180))
                }
            ) {
                PodcastsScreen(
                    navController = navController,
                    playerViewModel = playerViewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }
            composable(Screen.QuickPicksAll.route) {
                QuickPicksAllScreen(
                    playerViewModel = playerViewModel,
                    navController = navController
                )
            }
            composable(Screen.Accounts.route) {
                AccountsScreen(
                    onBackClick = { navController.popBackStack() },
                    onOpenYoutubeAuth = {
                        navController.navigateSafely(Screen.YoutubeAuth.createRoute(addAccount = true))
                    },
                    onOpenLastfmSettings = {
                        navController.navigateSafely(Screen.SettingsCategory.createRoute(com.saurav.pixelmusic.presentation.model.SettingsCategory.LASTFM.id))
                    }
                )
            }
            composable(Screen.SmartMix.route) {
                SmartMixScreen(
                    navController = navController,
                    playerViewModel = playerViewModel
                )
            }
            composable(Screen.YtmMix.route) {
                YtmMixScreen(
                    navController = navController,
                    playerViewModel = playerViewModel
                )
            }
            composable(Screen.PixelJamSettings.route) {
                PixelJamSettingsScreen(navController = navController)
            }

            composable(
                route = Screen.YoutubeAuth.route,
                arguments = listOf(
                    navArgument("addAccount") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { backStackEntry ->
                val addAccount = backStackEntry.arguments?.getBoolean("addAccount") ?: false
                AuthScreen(
                    onBack = { navController.popBackStack() },
                    addAccount = addAccount
                )
            }
        }
    }

    override fun registerSetupAuthRoute(
        builder: NavGraphBuilder,
        setupNavController: NavHostController
    ) {
        with(builder) {
            composable(
                route = Screen.YoutubeAuth.route,
                arguments = listOf(
                    navArgument("addAccount") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { backStackEntry ->
                val addAccount = backStackEntry.arguments?.getBoolean("addAccount") ?: false
                AuthScreen(
                    onBack = { setupNavController.popBackStack() },
                    addAccount = addAccount
                )
            }
        }
    }

    @Composable
    override fun PixelJamSheetHost(
        playerViewModel: PlayerViewModel,
        onDismiss: () -> Unit
    ) {
        PixelJamSheet(
            viewModel = playerViewModel,
            onDismiss = onDismiss
        )
    }

    @Composable
    override fun MusicRecognitionOverlayHost(
        visible: Boolean,
        onDismiss: () -> Unit,
        onSongRecognized: (Song) -> Unit
    ) {
        if (!visible) return
        MusicRecognitionOverlay(
            isExternalWindow = false,
            onDismiss = onDismiss,
            onPlayMusic = { result ->
                val ytId = result.youtubeVideoId
                val song = Song.emptySong().copy(
                    id = if (!ytId.isNullOrBlank()) "youtube_$ytId" else "shazam_${result.trackId}",
                    title = result.title,
                    artist = result.artist,
                    album = result.album ?: "Recognized Music",
                    albumArtUriString = result.coverArtHqUrl ?: result.coverArtUrl,
                    youtubeId = ytId,
                    contentUriString = if (!ytId.isNullOrBlank()) "youtube://$ytId" else ""
                )
                onSongRecognized(song)
            }
        )
    }

    @Composable
    override fun ExpandableAccountCardHost(
        navController: NavController,
        settingsViewModel: SettingsViewModel
    ) {
        val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
        val summaries by settingsViewModel.ytAccounts.collectAsStateWithLifecycle()
        val accounts = remember(summaries) {
            summaries.mapIndexed { index, summary ->
                YtAccount(
                    slot = summary.slot,
                    username = summary.name,
                    handle = summary.handle,
                    avatarUrl = summary.avatarUrl,
                    isActive = index == 0
                )
            }
        }
        ExpandableAccountCard(
            uiState = uiState,
            accounts = accounts,
            isPro = uiState.ytIsProUser,
            onLoginNew = {
                navController.navigateSafely(Screen.YoutubeAuth.createRoute(addAccount = true))
            },
            onSwitchAccount = { slot -> settingsViewModel.switchYtAccount(slot) },
            onRemoveAccount = { slot -> settingsViewModel.removeYtAccount(slot) },
            onEditProfile = {
                navController.navigateSafely(Screen.Profile.route)
            },
            onManageAccounts = { navController.navigateSafely(Screen.Accounts.route) }
        )
    }

    @Composable
    override fun AdvancedTokenLoginDialogHost(
        showDialog: Boolean,
        useAuthViewModel: Boolean,
        onDismiss: () -> Unit,
        onTokenSaved: (String) -> Unit
    ) {
        if (!showDialog) return
        if (useAuthViewModel) {
            val context = LocalContext.current
            val authViewModel: AuthViewModel = hiltViewModel()
            val fullToken by authViewModel.getFullTokenString().collectAsStateWithLifecycle(initialValue = "")
            var lastSubmittedToken by remember { androidx.compose.runtime.mutableStateOf("") }
            LaunchedEffect(authViewModel) {
                authViewModel.eventFlow.collect { event ->
                    when (event) {
                        AuthViewModel.ScreenEvent.Out.LoginDuplicate -> {
                            com.saurav.pixelmusic.presentation.components.PixelToast.makeText(
                                context,
                                "This account is already signed in",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        }
                        AuthViewModel.ScreenEvent.Out.LoginCompleted -> {
                            onTokenSaved(lastSubmittedToken.ifBlank { fullToken })
                        }
                        is AuthViewModel.ScreenEvent.Out.LoginFailed -> {
                            com.saurav.pixelmusic.presentation.components.PixelToast.makeText(
                                context,
                                event.message,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
            AdvancedTokenLoginDialog(
                currentCookie = fullToken,
                onDismiss = onDismiss,
                onSaveToken = { token ->
                    lastSubmittedToken = token
                    authViewModel.saveManualCookie(token)
                }
            )
        } else {
            AdvancedTokenLoginDialog(
                currentCookie = "",
                onDismiss = onDismiss,
                onSaveToken = onTokenSaved
            )
        }
    }

    @Composable
    override fun HomeFavoriteArtistReleasesHost(
        navController: NavController,
        playerViewModel: PlayerViewModel
    ) {
        val viewModel: FavoriteArtistReleasesViewModel = hiltViewModel()
        val releases by viewModel.releases.collectAsStateWithLifecycle()
        FavoriteArtistReleasesSection(
            releases = releases,
            onSongClick = { songItem ->
                val song = songItem.toNativeSong()
                playerViewModel.showAndPlaySong(song, listOf(song), "New Releases")
            },
            onAlbumClick = { albumItem ->
                navController.navigateSafely(Screen.AlbumDetail.createRoute(albumItem.browseId))
            }
        )
    }

    @Composable
    override fun DailyMixGenSheetHost(
        playerViewModel: PlayerViewModel,
        showSheet: Boolean,
        onDismiss: () -> Unit
    ) {
        if (!showSheet) return
        val smartMixViewModel: SmartMixViewModel = hiltViewModel()
        val isGenerating by smartMixViewModel.dailyMixGenGenerating.collectAsStateWithLifecycle()
        val status by smartMixViewModel.dailyMixGenProgress.collectAsStateWithLifecycle()
        val error by smartMixViewModel.dailyMixGenError.collectAsStateWithLifecycle()
        val success by smartMixViewModel.dailyMixGenSuccess.collectAsStateWithLifecycle()
        val smartMixUiState by smartMixViewModel.uiState.collectAsStateWithLifecycle()
        AiPlaylistSheet(
            onDismiss = {
                smartMixViewModel.dismissDailyMixGenSheet()
                onDismiss()
            },
            onGenerateClick = { mode, count, timePeriod, seedTrack, seedArtist, seedArtistInput, tag ->
                smartMixViewModel.generateDailyMixLastFm(
                    mode = mode,
                    trackCount = count,
                    timePeriod = timePeriod,
                    seedTrackName = seedTrack,
                    seedArtistName = seedArtist,
                    seedArtistInput = seedArtistInput,
                    tagInput = tag
                )
            },
            isGenerating = isGenerating,
            isSuccess = success,
            status = status,
            error = error,
            onRetry = {
                smartMixViewModel.dismissDailyMixGenSheet()
            },
            topTracks = smartMixUiState.topTracksForSeed,
            topArtists = smartMixUiState.topArtistsForSeed,
            searchTrackResults = smartMixUiState.searchTrackResults,
            searchArtistResults = smartMixUiState.searchArtistResults,
            isSearchingSeeds = smartMixUiState.isSearchingSeed,
            isSearchingTopSeeds = smartMixUiState.isSearchingTopSeeds,
            onSearchTrack = { track, artist ->
                smartMixViewModel.setSeedTrackName(track)
                smartMixViewModel.setSeedArtistName(artist)
                smartMixViewModel.searchSeedTrack()
            },
            onSearchArtist = { artist ->
                smartMixViewModel.setSeedArtistInput(artist)
                smartMixViewModel.searchSeedArtist()
            },
            onLoadTopTracks = { smartMixViewModel.loadTopTracksForSeed() },
            onLoadTopArtists = { smartMixViewModel.loadTopArtistsForSeed() }
        )
    }

    override fun openYtmMixScreen(navController: NavController) {
        navController.navigateSafely(Screen.YtmMix.route)
    }

    @Composable
    override fun HomeQuickPicksHost(
        navController: NavController,
        playerViewModel: PlayerViewModel,
        displayMode: QuickPicksDisplayMode,
        sectionStyle: QuickPicksSectionStyle,
        notInterestedSongIds: Set<String>,
        onOpenSongInfo: (Song) -> Unit
    ) {
        val quickPicksViewModel: QuickPicksViewModel = hiltViewModel()
        val quickPicks by quickPicksViewModel.quickPicks.collectAsStateWithLifecycle()
        val filtered = remember(quickPicks, notInterestedSongIds) {
            if (notInterestedSongIds.isEmpty()) quickPicks else quickPicks.filterNot { it.id in notInterestedSongIds }
        }
        val currentSongId by remember(playerViewModel.stablePlayerState) {
            playerViewModel.stablePlayerState.map { it.currentSong?.id }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = null)
        QuickPicksSection(
            songs = filtered,
            onSongClick = { song ->
                playerViewModel.showAndPlaySong(song, filtered, "Quick Picks")
            },
            onSeeAllClick = { navController.navigateSafely(Screen.QuickPicksAll.route) },
            currentSongId = currentSongId,
            displayMode = displayMode,
            sectionStyle = sectionStyle,
            onMoreOptionsClick = onOpenSongInfo
        )
    }
}

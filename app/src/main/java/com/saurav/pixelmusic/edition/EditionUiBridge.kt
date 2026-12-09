package com.saurav.pixelmusic.edition

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import com.saurav.pixelmusic.presentation.viewmodel.SettingsViewModel

interface EditionUiBridge {
    fun registerYtmRoutes(
        builder: NavGraphBuilder,
        navController: NavHostController,
        playerViewModel: PlayerViewModel,
        paddingValues: PaddingValues
    )

    fun registerSetupAuthRoute(
        builder: NavGraphBuilder,
        setupNavController: NavHostController
    )

    @Composable
    fun PixelJamSheetHost(
        playerViewModel: PlayerViewModel,
        onDismiss: () -> Unit
    )

    @Composable
    fun MusicRecognitionOverlayHost(
        visible: Boolean,
        onDismiss: () -> Unit,
        onSongRecognized: (Song) -> Unit
    )

    @Composable
    fun ExpandableAccountCardHost(
        navController: NavController,
        settingsViewModel: SettingsViewModel
    )

    @Composable
    fun AdvancedTokenLoginDialogHost(
        showDialog: Boolean,
        useAuthViewModel: Boolean,
        onDismiss: () -> Unit,
        onTokenSaved: (String) -> Unit
    )

    @Composable
    fun HomeFavoriteArtistReleasesHost(
        navController: NavController,
        playerViewModel: PlayerViewModel
    )

    @Composable
    fun DailyMixGenSheetHost(
        playerViewModel: PlayerViewModel,
        showSheet: Boolean,
        onDismiss: () -> Unit
    )

    fun openYtmMixScreen(navController: NavController)

    @Composable
    fun HomeQuickPicksHost(
        navController: NavController,
        playerViewModel: PlayerViewModel,
        displayMode: com.saurav.pixelmusic.data.preferences.QuickPicksDisplayMode,
        sectionStyle: com.saurav.pixelmusic.data.preferences.QuickPicksSectionStyle,
        notInterestedSongIds: Set<String>,
        onOpenSongInfo: (Song) -> Unit
    )
}

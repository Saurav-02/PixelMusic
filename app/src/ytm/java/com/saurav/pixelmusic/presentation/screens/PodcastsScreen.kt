@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)
package com.saurav.pixelmusic.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.saurav.pixelmusic.data.remote.youtube.toNativeSong
import com.saurav.pixelmusic.presentation.components.MiniPlayerHeight
import com.saurav.pixelmusic.presentation.components.ProfileAvatar
import com.saurav.pixelmusic.presentation.components.SmartImage
import com.saurav.pixelmusic.presentation.components.SourceSyncBeacon
import com.saurav.pixelmusic.presentation.components.SyncSourceType
import com.saurav.pixelmusic.presentation.components.expressiveTapColorWave
import com.saurav.pixelmusic.presentation.navigation.Screen
import com.saurav.pixelmusic.presentation.navigation.navigateSafely
import com.saurav.pixelmusic.presentation.viewmodel.PlayerViewModel
import com.saurav.pixelmusic.ui.blur.ProgressiveHeaderBackdrop
import com.saurav.pixelmusic.ui.blur.glassRoot
import com.saurav.pixelmusic.ui.blur.rememberGlassState
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import com.saurav.pixelmusic.ui.theme.LocalPixelMusicDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.PlaylistItem
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.YTItem

private enum class PodcastHubTab(val label: String) {
    ALL("All"),
    YOUR_LIBRARY("Your Library"),
    CHANNELS("Channels"),
    BROWSE("Browse")
}

private data class ExpandedPodcastSectionState(
    val sectionKey: String,
    val title: String,
    val isEpisodeList: Boolean,
    val items: List<YTItem>,
    val isLoadingMore: Boolean = false
)

private fun openPodcastShow(show: PlaylistItem, navController: NavController) {
    val id = show.id.trim()
    if (id.isBlank()) return
    if (id.startsWith("UC")) {
        navController.navigateSafely(Screen.ArtistDetail.createRoute(id))
    } else {
        navController.navigateSafely(Screen.PlaylistDetail.createRoute(id))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    onBackClick: () -> Unit
) {
    val userProfile by playerViewModel.userProfile.collectAsStateWithLifecycle()
    val userLocalAvatar by playerViewModel.currentUserLocalAvatar.collectAsStateWithLifecycle()
    val ytUsername by playerViewModel.currentYtUsername.collectAsStateWithLifecycle()

    var podcastsPage by remember {
        mutableStateOf(com.saurav.pixelmusic.data.cache.BrowseScreenCache.peekPodcasts())
    }
    var isLoading by remember { mutableStateOf(podcastsPage == null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(PodcastHubTab.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchedShows by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    var searchedEpisodes by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var expandedSection by remember { mutableStateOf<ExpandedPodcastSectionState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val pullRefreshState = rememberPullToRefreshState()
    val podcastsGlassState = rememberGlassState()

    val headerAlpha by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 0f
            else (1f - (listState.firstVisibleItemScrollOffset / 180f)).coerceIn(0f, 1f)
        }
    }

    BackHandler(enabled = expandedSection != null) {
        expandedSection = null
    }

    fun openExpandedSection(
        title: String,
        initialItems: List<YTItem>,
        isEpisodeList: Boolean,
        moreBrowseId: String? = null,
        moreParams: String? = null
    ) {
        val key = "${title}_${isEpisodeList}_${moreBrowseId.orEmpty()}_${moreParams.orEmpty()}"
        expandedSection = ExpandedPodcastSectionState(
            sectionKey = key,
            title = title,
            isEpisodeList = isEpisodeList,
            items = initialItems,
            isLoadingMore = !moreBrowseId.isNullOrBlank()
        )
        if (!moreBrowseId.isNullOrBlank()) {
            scope.launch {
                val fetched = try {
                    withContext(Dispatchers.IO) {
                        YouTube.browse(
                            browseId = moreBrowseId,
                            params = moreParams,
                            setLogin = YouTube.hasLoginCookie()
                        ).getOrNull()?.items?.flatMap { it.items }.orEmpty()
                    }
                } catch (_: Exception) {
                    emptyList()
                }
                expandedSection = expandedSection?.let { current ->
                    if (current.sectionKey == key) {
                        val merged = (fetched + current.items).distinctBy { it.id }
                        current.copy(items = merged, isLoadingMore = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun loadPodcasts(refresh: Boolean = false) {
        scope.launch {
            if (!refresh) {
                val cached = com.saurav.pixelmusic.data.cache.BrowseScreenCache.getPodcasts(context)
                if (cached != null) {
                    podcastsPage = cached
                    isLoading = false
                    return@launch
                }
            }
            if (refresh) isRefreshing = true else isLoading = true
            error = null
            try {
                val page = withContext(Dispatchers.IO) {
                    YouTube.podcasts().getOrNull()
                }
                if (page != null) {
                    podcastsPage = page
                    com.saurav.pixelmusic.data.cache.BrowseScreenCache.putPodcasts(context, page)
                    com.saurav.pixelmusic.data.image.ThumbnailPrefetcher.prefetch(
                        context = context,
                        urls = buildList {
                            page.savedShows.take(10).forEach { add(it.thumbnail) }
                            page.sections.take(3).forEach { section ->
                                section.items.take(8).forEach { add(it.thumbnail) }
                            }
                        },
                        maxCount = 24
                    )
                    if (YouTube.hasLoginCookie()) {
                        SourceSyncBeacon.emit(
                            source = SyncSourceType.YOUTUBE,
                            title = "Podcasts Synced",
                            subtitle = "${page.savedShows.size} saved shows"
                        )
                    }
                } else {
                    error = "Failed to load podcasts from YouTube Music"
                }
            } catch (e: Exception) {
                error = "Failed to load podcasts"
            }
            isLoading = false
            isRefreshing = false
        }
    }

    LaunchedEffect(Unit) {
        loadPodcasts(refresh = false)
    }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            searchedShows = emptyList()
            searchedEpisodes = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        delay(320L)
        isSearching = true
        val (showsRes, episodesRes) = withContext(Dispatchers.IO) {
            coroutineScope {
                val s = async {
                    YouTube.search(q, YouTube.SearchFilter.FILTER_PODCAST, setLogin = YouTube.hasLoginCookie())
                        .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                }
                val e = async {
                    YouTube.search(q, YouTube.SearchFilter.FILTER_EPISODE, setLogin = YouTube.hasLoginCookie())
                        .getOrNull()?.items?.filterIsInstance<SongItem>().orEmpty()
                }
                s.await() to e.await()
            }
        }
        searchedShows = showsRes
        searchedEpisodes = episodesRes
        isSearching = false
    }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val colorScheme = MaterialTheme.colorScheme
    val isDarkHeaderTheme = LocalPixelMusicDarkTheme.current
    val headerPillColor = if (isDarkHeaderTheme) {
        lerp(colorScheme.surfaceContainer, colorScheme.primaryContainer, 0.22f).copy(alpha = 0.90f)
    } else {
        lerp(colorScheme.surfaceContainerLowest, colorScheme.primaryContainer, 0.22f).copy(alpha = 0.90f)
    }

    // Smooth directional page navigation between the main Podcasts hub and drill-down views
    AnimatedContent(
        targetState = expandedSection,
        transitionSpec = {
            if (targetState != null && initialState == null) {
                (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 3 } +
                    fadeIn(tween(220, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 6 } +
                            fadeOut(tween(180))
                    )
            } else if (targetState == null && initialState != null) {
                (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 6 } +
                    fadeIn(tween(220, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 3 } +
                            fadeOut(tween(180))
                    )
            } else {
                fadeIn(tween(200)).togetherWith(fadeOut(tween(160)))
            }
        },
        contentKey = { it?.sectionKey ?: "hub" },
        label = "podcasts_navigation"
    ) { currentExpanded ->
        if (currentExpanded != null) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = currentExpanded.title,
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { expandedSection = null }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = colorScheme.background
                        )
                    )
                }
            ) { innerPadding ->
                if (currentExpanded.isEpisodeList) {
                    val episodes = currentExpanded.items.filterIsInstance<SongItem>()
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentPadding = PaddingValues(
                            top = 8.dp,
                            bottom = navBarBottom + MiniPlayerHeight + 32.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        if (currentExpanded.isLoadingMore) {
                            item(key = "expanded_loading") {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                )
                            }
                        }
                        itemsIndexed(episodes, key = { idx, ep -> "exp_ep_${idx}_${ep.id}" }) { _, episode ->
                            PodcastEpisodeFullWidthCard(
                                episode = episode,
                                contextEpisodes = episodes,
                                queueName = currentExpanded.title,
                                playerViewModel = playerViewModel
                            )
                        }
                    }
                } else {
                    val shows = currentExpanded.items.filterIsInstance<PlaylistItem>()
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = navBarBottom + MiniPlayerHeight + 32.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        if (currentExpanded.isLoadingMore) {
                            item(key = "expanded_grid_loading", span = { GridItemSpan(maxLineSpan) }) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                        itemsIndexed(shows, key = { idx, show -> "exp_show_${idx}_${show.id}" }) { _, show ->
                            PodcastShowGridCard(show = show, navController = navController)
                        }
                    }
                }
            }
            return@AnimatedContent
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colorScheme.background)
                .glassRoot(podcastsGlassState)
        ) {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { loadPodcasts(refresh = true) },
                state = pullRefreshState,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullRefreshState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = statusBarTop + 56.dp)
                    )
                }
            ) {
                val page = podcastsPage
                if (isLoading && page == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator(modifier = Modifier.size(52.dp))
                    }
                } else if (error != null && page == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = error ?: "Unknown error",
                            fontFamily = GoogleSansRounded,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { loadPodcasts(refresh = false) },
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Retry", fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = statusBarTop + 74.dp,
                            bottom = navBarBottom + MiniPlayerHeight + 36.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        // Main Search Page style Search Bar + Library Navigation Pill Tabs (compact top spacing)
                        item(key = "podcasts_controls") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .height(54.dp)
                                        .expressiveTapColorWave(
                                            waveColor = colorScheme.primary.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(28.dp)
                                        ),
                                    shape = RoundedCornerShape(28.dp),
                                    color = colorScheme.surfaceContainerHigh,
                                    tonalElevation = 2.dp
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 16.dp, end = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = "Search podcasts",
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            if (searchQuery.isEmpty()) {
                                                Text(
                                                    text = "Search podcasts, shows, or episodes…",
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            BasicTextField(
                                                value = searchQuery,
                                                onValueChange = { searchQuery = it },
                                                modifier = Modifier.fillMaxWidth(),
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                    color = colorScheme.onSurface
                                                ),
                                                cursorBrush = SolidColor(colorScheme.primary),
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                                keyboardActions = KeyboardActions(
                                                    onSearch = { keyboardController?.hide() }
                                                )
                                            )
                                        }
                                        AnimatedVisibility(
                                            visible = searchQuery.isNotBlank(),
                                            enter = fadeIn(tween(150)) + scaleIn(tween(150)),
                                            exit = fadeOut(tween(150)) + scaleOut(tween(150))
                                        ) {
                                            IconButton(
                                                onClick = { searchQuery = "" },
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Clear search",
                                                    tint = colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Library-style expressive navigation pill tabs
                                AnimatedVisibility(
                                    visible = searchQuery.isBlank(),
                                    enter = fadeIn(tween(200)),
                                    exit = fadeOut(tween(150))
                                ) {
                                    val selectedTabIndex = PodcastHubTab.entries.indexOf(selectedTab).coerceAtLeast(0)
                                    PrimaryScrollableTabRow(
                                        selectedTabIndex = selectedTabIndex,
                                        containerColor = Color.Transparent,
                                        edgePadding = 12.dp,
                                        indicator = {},
                                        divider = {}
                                    ) {
                                        PodcastHubTab.entries.forEachIndexed { index, tab ->
                                            TabAnimation(
                                                index = index,
                                                title = tab.label,
                                                selectedIndex = selectedTabIndex,
                                                unselectedColor = colorScheme.surfaceContainerHigh,
                                                onClick = { selectedTab = tab }
                                            ) {
                                                Text(
                                                    text = tab.label,
                                                    fontFamily = GoogleSansRounded,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (selectedTabIndex == index) FontWeight.Bold else FontWeight.Medium
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Search Results Mode
                        if (searchQuery.isNotBlank()) {
                            if (isSearching) {
                                item(key = "search_loading") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        ContainedLoadingIndicator(modifier = Modifier.size(44.dp))
                                    }
                                }
                            } else {
                                if (searchedShows.isNotEmpty()) {
                                    item(key = "search_shows_header") {
                                        PodcastSectionHeader(
                                            title = "Shows",
                                            onSeeAllClick = { openExpandedSection("Shows", searchedShows, isEpisodeList = false) },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                    item(key = "search_shows_row") {
                                        PodcastShowsCarousel(
                                            shows = searchedShows,
                                            navController = navController,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                                if (searchedEpisodes.isNotEmpty()) {
                                    item(key = "search_episodes_header") {
                                        PodcastSectionHeader(
                                            title = "Episodes",
                                            onSeeAllClick = { openExpandedSection("Episodes", searchedEpisodes, isEpisodeList = true) },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                    itemsIndexed(searchedEpisodes, key = { idx, ep -> "search_ep_${idx}_${ep.id}" }) { _, episode ->
                                        PodcastEpisodeFullWidthCard(
                                            episode = episode,
                                            contextEpisodes = searchedEpisodes,
                                            queueName = "Podcast Search",
                                            playerViewModel = playerViewModel,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                                if (searchedShows.isEmpty() && searchedEpisodes.isEmpty()) {
                                    item(key = "search_empty") {
                                        PodcastEmptyStateCard(
                                            title = "No matching podcasts",
                                            message = "No shows or episodes found for \"${searchQuery.trim()}\".",
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }
                        } else if (page != null) {
                            val showLibrary = selectedTab == PodcastHubTab.ALL || selectedTab == PodcastHubTab.YOUR_LIBRARY
                            val showChannels = selectedTab == PodcastHubTab.CHANNELS
                            val showCategories = selectedTab == PodcastHubTab.ALL || selectedTab == PodcastHubTab.BROWSE
                            val showBrowseShelves = selectedTab == PodcastHubTab.ALL || selectedTab == PodcastHubTab.BROWSE

                            // 1. Account Saved Shows
                            if (showLibrary && page.savedShows.isNotEmpty()) {
                                item(key = "saved_shows_header") {
                                    PodcastSectionHeader(
                                        title = "Your saved shows",
                                        onSeeAllClick = { openExpandedSection("Your saved shows", page.savedShows, isEpisodeList = false) },
                                        modifier = Modifier.animateItem()
                                    )
                                }
                                item(key = "saved_shows_carousel") {
                                    PodcastShowsCarousel(
                                        shows = page.savedShows,
                                        navController = navController,
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }

                            // 2. Account Episodes for Later
                            if (showLibrary && page.savedEpisodes.isNotEmpty()) {
                                item(key = "saved_episodes_header") {
                                    PodcastSectionHeader(
                                        title = "Episodes for later",
                                        onSeeAllClick = { openExpandedSection("Episodes for later", page.savedEpisodes, isEpisodeList = true) },
                                        modifier = Modifier.animateItem()
                                    )
                                }
                                if (selectedTab == PodcastHubTab.YOUR_LIBRARY) {
                                    itemsIndexed(page.savedEpisodes.take(40), key = { idx, ep -> "saved_ep_${idx}_${ep.id}" }) { _, episode ->
                                        PodcastEpisodeFullWidthCard(
                                            episode = episode,
                                            contextEpisodes = page.savedEpisodes,
                                            queueName = "Episodes for later",
                                            playerViewModel = playerViewModel,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                } else {
                                    item(key = "saved_episodes_carousel") {
                                        PodcastEpisodesCarousel(
                                            episodes = page.savedEpisodes.take(15),
                                            queueName = "Episodes for later",
                                            playerViewModel = playerViewModel,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }

                            if (selectedTab == PodcastHubTab.YOUR_LIBRARY && page.savedShows.isEmpty() && page.savedEpisodes.isEmpty()) {
                                item(key = "empty_library_podcasts") {
                                    PodcastEmptyStateCard(
                                        title = "Your podcast library is empty",
                                        message = if (YouTube.hasLoginCookie()) {
                                            "Save shows or episodes in YouTube Music and they will appear here."
                                        } else {
                                            "Sign in with your YouTube Music account in Settings to see your personalized podcasts and saved library."
                                        },
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }

                            // 3. Personalized & Popular FEmusic_podcasts Shelves
                            if (showBrowseShelves) {
                                val activeSections = if (page.sections.isNotEmpty()) {
                                    page.sections
                                } else {
                                    page.browseSections.map {
                                        YouTube.PodcastSection(
                                            title = it.title ?: "Podcasts",
                                            items = it.items,
                                            isEpisodeShelf = it.items.any { item -> item is SongItem }
                                        )
                                    }
                                }

                                activeSections.forEachIndexed { idx, section ->
                                    val secShows = section.items.filterIsInstance<PlaylistItem>()
                                    val secEpisodes = section.items.filterIsInstance<SongItem>()
                                    val secChannels = section.items.filterIsInstance<ArtistItem>()
                                    val secTitle = section.title

                                    val isMixedShelf = secShows.isNotEmpty() && secEpisodes.isNotEmpty()
                                    if (secShows.isNotEmpty()) {
                                        val showHeaderTitle = if (isMixedShelf) "$secTitle · Shows" else secTitle
                                        item(key = "sec_shows_h_$idx") {
                                            PodcastSectionHeader(
                                                title = showHeaderTitle,
                                                onSeeAllClick = {
                                                    openExpandedSection(
                                                        title = showHeaderTitle,
                                                        initialItems = secShows,
                                                        isEpisodeList = false,
                                                        moreBrowseId = section.moreBrowseId,
                                                        moreParams = section.moreParams
                                                    )
                                                },
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                        item(key = "sec_shows_c_$idx") {
                                            PodcastShowsCarousel(
                                                shows = secShows,
                                                navController = navController,
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                    if (secEpisodes.isNotEmpty()) {
                                        val epHeaderTitle = if (isMixedShelf) "$secTitle · Episodes" else secTitle
                                        item(key = "sec_eps_h_$idx") {
                                            PodcastSectionHeader(
                                                title = epHeaderTitle,
                                                onSeeAllClick = {
                                                    openExpandedSection(
                                                        title = epHeaderTitle,
                                                        initialItems = secEpisodes,
                                                        isEpisodeList = true,
                                                        moreBrowseId = section.moreBrowseId,
                                                        moreParams = section.moreParams
                                                    )
                                                },
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                        item(key = "sec_eps_c_$idx") {
                                            PodcastEpisodesCarousel(
                                                episodes = secEpisodes,
                                                queueName = epHeaderTitle,
                                                playerViewModel = playerViewModel,
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                    if (secChannels.isNotEmpty() && selectedTab == PodcastHubTab.BROWSE) {
                                        item(key = "sec_ch_h_$idx") {
                                            PodcastSectionHeader(
                                                title = secTitle,
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                        item(key = "sec_ch_c_$idx") {
                                            PodcastChannelsCarousel(
                                                channels = secChannels,
                                                navController = navController,
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                }
                            }

                            // 4. Podcast Channels Tab
                            if (showChannels) {
                                if (page.channels.isNotEmpty()) {
                                    item(key = "channels_header") {
                                        PodcastSectionHeader(
                                            title = "Podcast channels",
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                    item(key = "channels_carousel") {
                                        PodcastChannelsCarousel(
                                            channels = page.channels,
                                            navController = navController,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                } else {
                                    item(key = "empty_channels_podcasts") {
                                        PodcastEmptyStateCard(
                                            title = "No podcast channels yet",
                                            message = "Channels from your saved and recommended shows will appear here.",
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }

                            if (selectedTab == PodcastHubTab.ALL &&
                                page.savedShows.isEmpty() &&
                                page.savedEpisodes.isEmpty() &&
                                page.sections.isEmpty() &&
                                page.browseSections.isEmpty() &&
                                page.categories.isEmpty()
                            ) {
                                item(key = "empty_all_podcasts") {
                                    PodcastEmptyStateCard(
                                        title = "Couldn't load podcasts",
                                        message = "Pull down or tap retry to refresh your YouTube Music podcasts feed.",
                                        onRetry = { loadPodcasts(refresh = true) },
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }

                            // 5. Browse Categories
                            if (showCategories && page.categories.isNotEmpty()) {
                                item(key = "categories_header") {
                                    PodcastSectionHeader(
                                        title = "Categories",
                                        modifier = Modifier.animateItem()
                                    )
                                }
                                item(key = "categories_carousel") {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.animateItem()
                                    ) {
                                        itemsIndexed(page.categories, key = { idx, cat -> "cat_${idx}_${cat.browseId}_${cat.params}" }) { _, cat ->
                                            val stripe = cat.stripeColor?.let { Color(it) } ?: colorScheme.primary
                                            val catShape = AbsoluteSmoothCornerShape(16.dp, 60)
                                            Surface(
                                                onClick = {
                                                    navController.navigateSafely(
                                                        Screen.MoodDetail.createRoute(cat.title, cat.browseId, cat.params)
                                                    )
                                                },
                                                shape = catShape,
                                                color = colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.expressiveTapColorWave(
                                                    waveColor = stripe.copy(alpha = 0.2f),
                                                    shape = catShape
                                                )
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(end = 16.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(6.dp)
                                                            .height(48.dp)
                                                            .background(stripe)
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Text(
                                                        text = cat.title,
                                                        fontFamily = GoogleSansRounded,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Home / Explore screen style floating header + progressive blur backdrop
            ProgressiveHeaderBackdrop(
                scrimColor = colorScheme.background,
                glassState = podcastsGlassState,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .height(statusBarTop + 72.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(start = 20.dp, end = 20.dp, top = statusBarTop + 12.dp)
                    .graphicsLayer { alpha = headerAlpha },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        if (headerAlpha > 0.05f) {
                            scope.launch { listState.animateScrollToItem(0) }
                        }
                    },
                    shape = CircleShape,
                    color = headerPillColor,
                    modifier = Modifier.height(48.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Podcasts",
                            fontFamily = GoogleSansRounded,
                            fontWeight = FontWeight.ExtraBold,
                            color = colorScheme.primary,
                            fontSize = 28.sp,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                val avatarName = userProfile.effectiveDisplayName(ytUsername, "Guest")
                Surface(
                    onClick = {
                        if (headerAlpha > 0.05f) {
                            navController.navigateSafely(Screen.Settings.route)
                        }
                    },
                    shape = CircleShape,
                    color = headerPillColor,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ProfileAvatar(
                            avatarSpec = userLocalAvatar,
                            displayName = avatarName,
                            size = 40.dp,
                            cacheKey = userProfile.updatedAt,
                            fallbackInitial = "G"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PodcastEmptyStateCard(
    title: String,
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = AbsoluteSmoothCornerShape(22.dp, 60),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                fontFamily = GoogleSansRounded,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onRetry != null) {
                Spacer(modifier = Modifier.height(6.dp))
                FilledTonalButton(onClick = onRetry, shape = CircleShape) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Retry", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PodcastSectionHeader(
    title: String,
    onSeeAllClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            fontFamily = GoogleSansRounded,
            fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onSeeAllClick != null) {
            Surface(
                onClick = onSeeAllClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.expressiveTapColorWave(
                    waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    shape = CircleShape
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                ) {
                    Text(
                        text = "See all",
                        fontFamily = GoogleSansRounded,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "See all $title",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PodcastShowsCarousel(
    shows: List<PlaylistItem>,
    navController: NavController,
    modifier: Modifier = Modifier
) {
    val cardShape = remember { AbsoluteSmoothCornerShape(18.dp, 60) }
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        itemsIndexed(shows, key = { idx, show -> "show_${idx}_${show.id}" }) { _, show ->
            Column(
                modifier = Modifier
                    .width(158.dp)
                    .clip(cardShape)
                    .expressiveTapColorWave(
                        waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                        shape = cardShape
                    )
                    .clickable { openPodcastShow(show, navController) }
            ) {
                SmartImage(
                    model = show.thumbnail,
                    contentDescription = show.title,
                    contentScale = ContentScale.Crop,
                    shape = cardShape,
                    modifier = Modifier.size(158.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = show.title,
                    fontFamily = GoogleSansRounded,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = show.author?.name ?: show.songCountText ?: "Podcast",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun PodcastShowGridCard(
    show: PlaylistItem,
    navController: NavController
) {
    val cardShape = remember { AbsoluteSmoothCornerShape(18.dp, 60) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .expressiveTapColorWave(
                waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                shape = cardShape
            )
            .clickable { openPodcastShow(show, navController) }
    ) {
        SmartImage(
            model = show.thumbnail,
            contentDescription = show.title,
            contentScale = ContentScale.Crop,
            shape = cardShape,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = show.title,
            fontFamily = GoogleSansRounded,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = show.author?.name ?: show.songCountText ?: "Podcast",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun PodcastEpisodesCarousel(
    episodes: List<SongItem>,
    queueName: String,
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier
) {
    val cardShape = remember { AbsoluteSmoothCornerShape(18.dp, 60) }
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        itemsIndexed(episodes, key = { idx, ep -> "ep_row_${idx}_${ep.id}" }) { _, episode ->
            Column(
                modifier = Modifier
                    .width(292.dp)
                    .clip(cardShape)
                    .expressiveTapColorWave(
                        waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = cardShape
                    )
                    .clickable {
                        val songNative = episode.toNativeSong()
                        playerViewModel.showAndPlaySong(
                            song = songNative,
                            contextSongs = episodes.map { it.toNativeSong() },
                            queueName = queueName
                        )
                    }
            ) {
                PodcastEpisodeThumbnail(episode = episode)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = episode.title,
                    fontFamily = GoogleSansRounded,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = episode.artists.joinToString(" · ") { it.name }.ifBlank { "Podcast Episode" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun PodcastEpisodeFullWidthCard(
    episode: SongItem,
    contextEpisodes: List<SongItem>,
    queueName: String,
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier
) {
    val cardShape = remember { AbsoluteSmoothCornerShape(18.dp, 60) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(cardShape)
            .expressiveTapColorWave(
                waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                shape = cardShape
            )
            .clickable {
                val songNative = episode.toNativeSong()
                playerViewModel.showAndPlaySong(
                    song = songNative,
                    contextSongs = contextEpisodes.map { it.toNativeSong() },
                    queueName = queueName
                )
            }
    ) {
        PodcastEpisodeThumbnail(episode = episode)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = episode.title,
            fontFamily = GoogleSansRounded,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = episode.artists.joinToString(" · ") { it.name }.ifBlank { "Podcast Episode" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun PodcastEpisodeThumbnail(episode: SongItem) {
    val thumbShape = remember { AbsoluteSmoothCornerShape(18.dp, 60) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(thumbShape)
    ) {
        SmartImage(
            model = episode.thumbnail,
            contentDescription = episode.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // Subtle bottom gradient scrim so play badge & duration chip pop cleanly
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                    )
                )
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
                .size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play episode",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (episode.duration != null && episode.duration > 0) {
            val minutes = episode.duration / 60
            val seconds = episode.duration % 60
            val timeText = if (minutes >= 60) {
                val hours = minutes / 60
                val remMinutes = minutes % 60
                String.format("%d:%02d:%02d", hours, remMinutes, seconds)
            } else {
                String.format("%d:%02d", minutes, seconds)
            }
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.78f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
            ) {
                Text(
                    text = timeText,
                    fontFamily = GoogleSansRounded,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun PodcastChannelsCarousel(
    channels: List<ArtistItem>,
    navController: NavController,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        itemsIndexed(channels, key = { idx, ch -> "channel_${idx}_${ch.id}" }) { _, channel ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(106.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .expressiveTapColorWave(
                        waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable {
                        if (channel.id.isNotBlank()) {
                            navController.navigateSafely(Screen.ArtistDetail.createRoute(channel.id))
                        }
                    }
                    .padding(vertical = 4.dp)
            ) {
                SmartImage(
                    model = channel.thumbnail,
                    contentDescription = channel.title,
                    contentScale = ContentScale.Crop,
                    shape = CircleShape,
                    modifier = Modifier.size(96.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = channel.title,
                    fontFamily = GoogleSansRounded,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

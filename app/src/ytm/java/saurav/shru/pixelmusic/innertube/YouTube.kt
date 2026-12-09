/*
 * ArchiveTune (2026)
 * © Chartreux Westia — github.com/ianshulyadav
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */





package saurav.shru.pixelmusic.innertube

import saurav.shru.pixelmusic.innertube.models.AccountInfo
import saurav.shru.pixelmusic.innertube.models.YTItem
import saurav.shru.pixelmusic.innertube.models.AlbumItem
import saurav.shru.pixelmusic.innertube.models.Artist
import saurav.shru.pixelmusic.innertube.models.ArtistItem
import saurav.shru.pixelmusic.innertube.models.BrowseEndpoint
import saurav.shru.pixelmusic.innertube.models.GridRenderer
import saurav.shru.pixelmusic.innertube.models.MediaInfo
import saurav.shru.pixelmusic.innertube.models.MusicMultiRowListItemRenderer
import saurav.shru.pixelmusic.innertube.models.MusicResponsiveListItemRenderer
import saurav.shru.pixelmusic.innertube.models.MusicTwoRowItemRenderer
import saurav.shru.pixelmusic.innertube.models.MusicCarouselShelfRenderer
import saurav.shru.pixelmusic.innertube.models.MusicPlaylistShelfRenderer
import saurav.shru.pixelmusic.innertube.models.MusicShelfRenderer
import saurav.shru.pixelmusic.innertube.models.PlaylistItem
import saurav.shru.pixelmusic.innertube.models.SearchSuggestions
import saurav.shru.pixelmusic.innertube.models.SectionListRenderer
import saurav.shru.pixelmusic.innertube.models.Run
import saurav.shru.pixelmusic.innertube.models.Runs
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.WatchEndpoint
import saurav.shru.pixelmusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import saurav.shru.pixelmusic.innertube.models.YouTubeClient
import saurav.shru.pixelmusic.innertube.models.YouTubeClient.Companion.WEB
import saurav.shru.pixelmusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import saurav.shru.pixelmusic.innertube.models.YouTubeLocale
import saurav.shru.pixelmusic.innertube.models.getContinuation
import saurav.shru.pixelmusic.innertube.models.getItems
import saurav.shru.pixelmusic.innertube.models.oddElements
import saurav.shru.pixelmusic.innertube.models.splitBySeparator
import saurav.shru.pixelmusic.innertube.models.response.AccountMenuResponse
import saurav.shru.pixelmusic.innertube.models.response.AddItemYouTubePlaylistResponse
import saurav.shru.pixelmusic.innertube.models.response.BrowseResponse
import saurav.shru.pixelmusic.innertube.models.response.CreatePlaylistResponse
import saurav.shru.pixelmusic.innertube.models.response.GetQueueResponse
import saurav.shru.pixelmusic.innertube.models.response.GetSearchSuggestionsResponse
import saurav.shru.pixelmusic.innertube.models.response.GetTranscriptResponse
import saurav.shru.pixelmusic.innertube.models.response.NextResponse
import saurav.shru.pixelmusic.innertube.models.response.PlaybackTrackingPlayerResponse
import saurav.shru.pixelmusic.innertube.models.response.PlayerResponse
import saurav.shru.pixelmusic.innertube.models.response.SearchResponse
import saurav.shru.pixelmusic.innertube.pages.AlbumPage
import saurav.shru.pixelmusic.innertube.pages.ArtistItemsContinuationPage
import saurav.shru.pixelmusic.innertube.pages.ArtistItemsPage
import saurav.shru.pixelmusic.innertube.pages.ArtistPage
import saurav.shru.pixelmusic.innertube.pages.ChartsPage
import saurav.shru.pixelmusic.innertube.pages.BrowseResult
import saurav.shru.pixelmusic.innertube.pages.ExplorePage
import saurav.shru.pixelmusic.innertube.pages.HistoryPage
import saurav.shru.pixelmusic.innertube.pages.HomePage
import saurav.shru.pixelmusic.innertube.pages.LibraryContinuationPage
import saurav.shru.pixelmusic.innertube.pages.LibraryPage
import saurav.shru.pixelmusic.innertube.pages.NewReleaseAlbumPage
import saurav.shru.pixelmusic.innertube.pages.NextPage
import saurav.shru.pixelmusic.innertube.pages.NextResult
import saurav.shru.pixelmusic.innertube.pages.PlaylistContinuationPage
import saurav.shru.pixelmusic.innertube.pages.PlaylistPage
import saurav.shru.pixelmusic.innertube.pages.RelatedPage
import saurav.shru.pixelmusic.innertube.pages.SearchPage
import saurav.shru.pixelmusic.innertube.pages.SearchResult
import saurav.shru.pixelmusic.innertube.pages.SearchSuggestionPage
import saurav.shru.pixelmusic.innertube.pages.SearchSummary
import saurav.shru.pixelmusic.innertube.pages.SearchSummaryPage
import saurav.shru.pixelmusic.innertube.utils.PoTokenGenerator
import io.ktor.client.call.body
import io.ktor.client.statement.bodyAsText

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.Proxy
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import kotlin.random.Random

/**
 * Parse useful data with [InnerTube] sending requests.
 * Modified from [ViMusic](https://github.com/vfsfitvnm/ViMusic)
 */
object YouTube {
    private val innerTube = InnerTube()
    private val mutableAuthState = MutableStateFlow(PlaybackAuthState.EMPTY)

    val authStateFlow: StateFlow<PlaybackAuthState> = mutableAuthState.asStateFlow()

    private val mutableAccountAuthSnapshot = MutableStateFlow(PlaybackAuthState.EMPTY)
    val accountAuthSnapshotFlow: StateFlow<PlaybackAuthState> = mutableAccountAuthSnapshot.asStateFlow()
    val accountAuthSnapshot: PlaybackAuthState
        get() = mutableAccountAuthSnapshot.value

    fun snapshotAccountAuth(
        cookie: String? = authState.cookie,
        visitorData: String? = authState.visitorData,
        dataSyncId: String? = authState.dataSyncId,
    ) {
        mutableAccountAuthSnapshot.value = PlaybackAuthState(
            cookie = cookie,
            visitorData = visitorData,
            dataSyncId = dataSyncId,
        ).normalized()
    }

    fun clearAccountAuthSnapshot() {
        mutableAccountAuthSnapshot.value = PlaybackAuthState.EMPTY
    }

    fun restoreAccountAuthSnapshotIfNeeded() {
        val snapshot = mutableAccountAuthSnapshot.value
        if (snapshot.cookie.isNullOrBlank()) return
        val current = authState
        if (current.cookie != snapshot.cookie ||
            current.visitorData != snapshot.visitorData ||
            current.dataSyncId != snapshot.dataSyncId
        ) {
            authState = current.copy(
                cookie = snapshot.cookie,
                visitorData = snapshot.visitorData,
                dataSyncId = snapshot.dataSyncId,
            )
        }
    }

    var authState: PlaybackAuthState
        get() = mutableAuthState.value
        set(value) {
            val normalized = value.normalized()
            mutableAuthState.value = normalized
            innerTube.applyAuthState(normalized)
        }

    var locale: YouTubeLocale
        get() = innerTube.locale
        set(value) {
            innerTube.locale = value
        }
    var visitorData: String?
        get() = authState.visitorData
        set(value) {
            authState = authState.copy(visitorData = value)
        }
    var dataSyncId: String?
        get() = authState.dataSyncId
        set(value) {
            authState = authState.copy(dataSyncId = value)
        }
    var cookie: String?
        get() = authState.cookie
        set(value) {
            authState = authState.copy(cookie = value)
        }
    var poToken: String?
        get() = authState.poToken
        set(value) {
            authState = authState.copy(poToken = value)
        }
    var webClientPoTokenEnabled: Boolean
        get() = authState.webClientPoTokenEnabled
        set(value) {
            authState = authState.copy(webClientPoTokenEnabled = value)
        }
    var poTokenGvs: String?
        get() = authState.poTokenGvs
        set(value) {
            authState = authState.copy(poTokenGvs = value)
        }
    var poTokenPlayer: String?
        get() = authState.poTokenPlayer
        set(value) {
            authState = authState.copy(poTokenPlayer = value)
        }
    var proxy: Proxy?
        get() = innerTube.proxy
        set(value) {
            innerTube.proxy = value
        }
    var proxyUsername: String?
        get() = innerTube.proxyUsername
        set(value) {
            innerTube.proxyUsername = value
        }
    var proxyPassword: String?
        get() = innerTube.proxyPassword
        set(value) {
            innerTube.proxyPassword = value
        }
    var dns: Dns
        get() = innerTube.dns
        set(value) {
            innerTube.dns = value
        }
    var streamBypassProxy: Boolean = false
    val streamProxy: Proxy?
        get() = if (streamBypassProxy) null else proxy
    var useLoginForBrowse: Boolean
        get() = innerTube.useLoginForBrowse
        set(value) {
            innerTube.useLoginForBrowse = value
        }

    fun currentPlaybackAuthState(): PlaybackAuthState = authState

    fun createDnsOverHttps(url: String): Dns {
        val bootstrapClient = OkHttpClient.Builder().build()
        return DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url(url.toHttpUrl())
            .build()
    }

    private fun resolvePlayerPoToken(
        client: YouTubeClient,
        explicitPoToken: String?,
        authState: PlaybackAuthState,
    ): String? {
        return authState.resolvePlayerPoToken(
            client = client,
            explicitPoToken = explicitPoToken,
        )
    }

    fun hasLoginCookie(): Boolean {
        return authState.hasLoginCookie
    }

    fun hasPlaybackLoginContext(): Boolean {
        return authState.hasPlaybackLoginContext
    }

    internal fun resolveGvsPoToken(authState: PlaybackAuthState = currentPlaybackAuthState()): String? {
        return authState.resolveGvsPoToken()
    }

    internal fun appendGvsPoToken(
        url: String,
        client: YouTubeClient? = null,
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ): String {
        val token = authState.resolveGvsPoToken(client) ?: return url
        if (url.contains("pot=")) return url

        val separator = if (url.contains("?")) "&" else "?"
        return "$url${separator}pot=$token"
    }

    suspend fun searchSuggestions(query: String): Result<SearchSuggestions> = runCatching {
        val response = innerTube.getSearchSuggestions(WEB_REMIX, query).body<GetSearchSuggestionsResponse>()
        SearchSuggestions(
            queries = response.contents?.getOrNull(0)?.searchSuggestionsSectionRenderer?.contents?.mapNotNull { content ->
                content.searchSuggestionRenderer?.suggestion?.runs?.joinToString(separator = "") { it.text }
            }.orEmpty(),
            recommendedItems = response.contents?.getOrNull(1)?.searchSuggestionsSectionRenderer?.contents?.mapNotNull {
                it.musicResponsiveListItemRenderer?.let { renderer ->
                    SearchSuggestionPage.fromMusicResponsiveListItemRenderer(renderer)
                }
            }.orEmpty()
        )
    }

    suspend fun searchSummary(query: String): Result<SearchSummaryPage> = runCatching {
        val response = innerTube.search(WEB_REMIX, query).body<SearchResponse>()
        val contents =
            response.contents
                ?.tabbedSearchResultsRenderer
                ?.tabs
                ?.firstOrNull()
                ?.tabRenderer
                ?.content
                ?.sectionListRenderer
                ?.contents
                ?: response.contents?.sectionListRenderer?.contents
                .orEmpty()
        val topItems = mutableListOf<YTItem>()
        val summaries = mutableListOf<SearchSummary>()

        contents.forEach { content ->
            content.musicCardShelfRenderer?.let { renderer ->
                topItems +=
                    listOfNotNull(SearchSummaryPage.fromMusicCardShelfRenderer(renderer))
                        .plus(
                            renderer.contents
                                ?.mapNotNull { it.musicResponsiveListItemRenderer }
                                ?.mapNotNull { SearchSummaryPage.fromMusicResponsiveListItemRenderer(it) }
                                .orEmpty()
                        )
                return@forEach
            }

            content.itemSectionRenderer?.contents?.let { sectionContents ->
                topItems +=
                    sectionContents.mapNotNull {
                        it.musicResponsiveListItemRenderer?.let { renderer ->
                            SearchSummaryPage.fromMusicResponsiveListItemRenderer(renderer)
                        }
                    }
                summaries +=
                    sectionContents.mapNotNull { it.musicShelfRenderer?.toSearchSummary() }
                return@forEach
            }

            content.musicShelfRenderer?.toSearchSummary()?.let(summaries::add)
        }

        SearchSummaryPage(
            summaries =
                buildList {
                    topItems
                        .distinctBy { it.id }
                        .takeIf { it.isNotEmpty() }
                        ?.let { add(SearchSummary(title = "Top results", items = it)) }
                    addAll(summaries)
                }
        )
    }

    suspend fun search(
        query: String,
        filter: SearchFilter,
        setLogin: Boolean = hasLoginCookie()
    ): Result<SearchResult> = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val effectiveLogin = setLogin || hasLoginCookie()
        val response = innerTube.search(WEB_REMIX, query, filter.value, setLogin = effectiveLogin).body<SearchResponse>()
        val contents =
            response.contents
                ?.tabbedSearchResultsRenderer
                ?.tabs
                ?.firstOrNull()
                ?.tabRenderer
                ?.content
                ?.sectionListRenderer
                ?.contents
                ?: response.contents?.sectionListRenderer?.contents
                .orEmpty()
        val shelves =
            contents.flatMap { content ->
                buildList {
                    content.musicShelfRenderer?.let { add(it) }
                    content.itemSectionRenderer?.contents
                        ?.mapNotNull { it.musicShelfRenderer }
                        ?.let { addAll(it) }
                }
            }
        val shelfItems =
            shelves.flatMap { shelf ->
                shelf.contents.orEmpty().mapNotNull { item ->
                    item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                        ?: item.musicResponsiveListItemRenderer?.let { SearchPage.toYTItem(it) }
                }
            }
        val inlineItems =
            contents.flatMap { content ->
                content.itemSectionRenderer?.contents
                    ?.mapNotNull { it.musicResponsiveListItemRenderer }
                    ?.mapNotNull { SearchPage.toYTItem(it) }
                    .orEmpty()
            }
        SearchResult(
            items = (shelfItems + inlineItems).distinctBy { it.id },
            continuation =
                shelves
                    .asSequence()
                    .mapNotNull { it.continuations?.getContinuation() ?: it.contents?.getContinuation() }
                    .firstOrNull()
        )
    }

    suspend fun searchContinuation(
        continuation: String,
        setLogin: Boolean = hasLoginCookie()
    ): Result<SearchResult> = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val effectiveLogin = setLogin || hasLoginCookie()
        val response = innerTube.search(WEB_REMIX, continuation = continuation, setLogin = effectiveLogin).body<SearchResponse>()
        val continuationPage = response.continuationContents?.musicShelfContinuation
        val items =
            continuationPage
                ?.contents
                ?.mapNotNull {
                    it.musicMultiRowListItemRenderer?.let { renderer -> convertMultiRowPodcastItem(renderer) }
                        ?: it.musicResponsiveListItemRenderer?.let { renderer -> SearchPage.toYTItem(renderer) }
                }
                ?: emptyList()
        SearchResult(
            items = items,
            continuation =
                if (items.isEmpty()) {
                    null
                } else {
                    continuationPage?.continuations?.getContinuation()
                        ?: continuationPage?.contents
                            ?.firstOrNull { it.continuationItemRenderer != null }
                            ?.continuationItemRenderer
                            ?.continuationEndpoint
                            ?.continuationCommand
                            ?.token
                }
        )
    }

    private fun MusicShelfRenderer.toSearchSummary(): SearchSummary? {
        val items =
            contents
                ?.getItems()
                ?.mapNotNull { SearchSummaryPage.fromMusicResponsiveListItemRenderer(it) }
                ?.distinctBy { it.id }
                .orEmpty()
        if (items.isEmpty()) return null

        val title =
            title
                ?.runs
                ?.joinToString(separator = "") { it.text }
                ?.takeIf { it.isNotBlank() }
                ?: "Other"

        return SearchSummary(title = title, items = items)
    }

    suspend fun album(browseId: String, withSongs: Boolean = true): Result<AlbumPage> = runCatching {
        val normalizedBrowseId = if (browseId.startsWith("OLAK5uy_")) "VL$browseId" else browseId
        val response = innerTube.browse(WEB_REMIX, normalizedBrowseId, setLogin = true).body<BrowseResponse>()
        val saveInfo = AlbumPage.getLibrarySaveInfo(response)
        val playlistId = AlbumPage.getPlaylistId(response)
            ?: browseId.removePrefix("VL").removePrefix("MPREb_").let {
                if (it.startsWith("OLAK5uy_")) it else "OLAK5uy_$it"
            }
        val albumTitle = AlbumPage.getTitle(response)
            ?: throw IllegalStateException("Missing album title for $browseId")
        val albumArtists = AlbumPage.getArtists(response).takeIf { it.isNotEmpty() }
        val albumYear = AlbumPage.getYear(response)
        val albumThumbnail = AlbumPage.getThumbnail(response)
            ?: AlbumPage.getSongRenderers(response).firstNotNullOfOrNull {
                it.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
            }
            ?: throw IllegalStateException("Missing album thumbnail url for $browseId")
        val albumItem = AlbumItem(
            browseId = browseId,
            playlistId = playlistId,
            title = albumTitle,
            artists = albumArtists,
            year = albumYear,
            thumbnail = albumThumbnail,
            explicit = false, // TODO: Extract explicit badge for albums from YouTube response
        )
        val inlineSongs = if (withSongs) AlbumPage.getSongs(response, albumItem) else emptyList()
        val hasInlineContinuation = AlbumPage.getSongContinuation(response) != null
        val songs = if (withSongs) {
            if (inlineSongs.isNotEmpty() && !hasInlineContinuation) {
                inlineSongs
            } else {
                val fetchedSongs = runCatching {
                    albumSongs(playlistId.removePrefix("VL"), albumItem).getOrThrow()
                }.getOrElse { error ->
                    if (inlineSongs.isNotEmpty()) {
                        inlineSongs
                    } else {
                        throw error
                    }
                }

                if (fetchedSongs.isEmpty() && inlineSongs.isNotEmpty()) {
                    inlineSongs
                } else {
                    fetchedSongs
                }
            }
        } else {
            emptyList()
        }

        AlbumPage(
            album = albumItem,
            songs = songs,
            otherVersions = response.contents?.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer?.contents
                ?.mapNotNull { it.musicCarouselShelfRenderer }
                ?.flatMap { it.contents }
                ?.mapNotNull { it.musicTwoRowItemRenderer }
                ?.mapNotNull(NewReleaseAlbumPage::fromMusicTwoRowItemRenderer)
                ?.distinctBy { it.id }
                .orEmpty(),
            isSaved = saveInfo.isSaved,
            saveFeedbackToken = saveInfo.saveFeedbackToken,
            removeFeedbackToken = saveInfo.removeFeedbackToken,
        )
    }

    suspend fun albumSongs(playlistId: String, album: AlbumItem? = null): Result<List<SongItem>> = runCatching {
        var response = innerTube.browse(WEB_REMIX, "VL$playlistId").body<BrowseResponse>()
        val songs = linkedMapOf<String, SongItem>()

        fun appendSongs(
            candidates: List<MusicResponsiveListItemRenderer>,
            parsedSongs: List<SongItem>,
            source: String,
        ): Boolean {
            if (candidates.isNotEmpty() && parsedSongs.isEmpty()) {
                throw IllegalStateException("Unable to parse album songs from $source for playlist $playlistId")
            }

            val previousSize = songs.size
            parsedSongs.forEach { songs.putIfAbsent(it.id, it) }
            return songs.size > previousSize
        }

        appendSongs(
            candidates = AlbumPage.getSongRenderers(response),
            parsedSongs = AlbumPage.getSongs(response, album),
            source = "initial response",
        )

        var continuation = AlbumPage.getSongContinuation(response)
        val seenContinuations = mutableSetOf<String>()
        var requestCount = 0
        val maxRequests = 50 // Prevent excessive API calls

        var consecutiveEmptyResponses = 0
        while (continuation != null && requestCount < maxRequests) {
            if (continuation in seenContinuations) {
                break
            }
            seenContinuations.add(continuation)
            requestCount++
            
            response = innerTube.browse(
                client = WEB_REMIX,
                continuation = continuation,
            ).body<BrowseResponse>()

            val newSongCandidates = AlbumPage.getContinuationSongRenderers(response)
            val newSongs = AlbumPage.getContinuationSongs(response, album)
            val hasNewSongs = if (newSongCandidates.isNotEmpty() || newSongs.isNotEmpty()) {
                appendSongs(
                    candidates = newSongCandidates,
                    parsedSongs = newSongs,
                    source = "continuation response",
                )
            } else {
                false
            }

            if (!hasNewSongs) {
                consecutiveEmptyResponses++
                if (consecutiveEmptyResponses >= 2) break
            } else {
                consecutiveEmptyResponses = 0
            }

            continuation = AlbumPage.getNextSongContinuation(response)
        }
        songs.values.toList()
    }

suspend fun artist(browseId: String): Result<ArtistPage> = runCatching {
    val response = innerTube.browse(WEB_REMIX, browseId).body<BrowseResponse>()
    val immersiveHeader = response.header?.musicImmersiveHeaderRenderer
    val subscribeButtonRenderer = immersiveHeader?.subscriptionButton?.subscribeButtonRenderer

    // Resolution order matches YouTube Music's own fallback chain:
    //  1. musicImmersiveHeaderRenderer.title        (artist page with hero image)
    //  2. musicVisualHeaderRenderer.title           (newer layout)
    //  3. musicHeaderRenderer.title                 (legacy layout)
    //  4. musicDetailHeaderRenderer.title           (rare layout)
    //  5. "" as a safe fallback so the response never fails to parse.
    val resolvedTitle: String =
        immersiveHeader?.title?.runs?.firstOrNull()?.text
            ?: response.header?.musicVisualHeaderRenderer?.title?.runs?.firstOrNull()?.text
            ?: response.header?.musicHeaderRenderer?.title?.runs?.firstOrNull()?.text
            ?: response.header?.musicDetailHeaderRenderer?.title?.runs?.firstOrNull()?.text
            ?: ""

    ArtistPage(
        artist = ArtistItem(
            id = browseId,
            title = resolvedTitle,
            thumbnail = immersiveHeader?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: response.header?.musicVisualHeaderRenderer?.foregroundThumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: response.header?.musicDetailHeaderRenderer?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl(),
            channelId = subscribeButtonRenderer?.channelId,
            playEndpoint = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
                ?.tabRenderer?.content?.sectionListRenderer?.contents?.firstOrNull()?.musicShelfRenderer
                ?.contents?.firstOrNull()?.musicResponsiveListItemRenderer?.overlay?.musicItemThumbnailOverlayRenderer
                ?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint,
            shuffleEndpoint = immersiveHeader?.playButton?.buttonRenderer?.navigationEndpoint?.watchEndpoint
                ?: response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer
                    ?.contents?.firstOrNull()?.musicShelfRenderer?.contents?.firstOrNull()?.musicResponsiveListItemRenderer?.navigationEndpoint?.watchPlaylistEndpoint,
            radioEndpoint = immersiveHeader?.startRadioButton?.buttonRenderer?.navigationEndpoint?.watchEndpoint,
            subscriberCountText = subscribeButtonRenderer?.subscriberCountText?.runs?.firstOrNull()?.text
                ?: subscribeButtonRenderer?.subscriberCountWithSubscribeText?.runs?.firstOrNull()?.text,
            monthlyListenerCountText = immersiveHeader?.monthlyListenerCount?.runs?.firstOrNull()?.text,
        ),
        sections = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
            ?.tabRenderer?.content?.sectionListRenderer?.contents
            ?.mapNotNull(ArtistPage::fromSectionListRendererContent)
            ?.map { section ->
                if (resolvedTitle.isBlank()) {
                    section
                } else {
                    section.copy(
                        items = section.items.map { item ->
                            if (item is SongItem && item.artists.isEmpty()) {
                                item.copy(artists = listOf(Artist(name = resolvedTitle, id = browseId)))
                            } else {
                                item
                            }
                        }
                    )
                }
            }
            .orEmpty(),
        description = immersiveHeader?.description?.runs?.firstOrNull()?.text
    )
}

    suspend fun artistItems(endpoint: BrowseEndpoint): Result<ArtistItemsPage> = runCatching {
        val response = innerTube.browse(WEB_REMIX, endpoint.browseId, endpoint.params).body<BrowseResponse>()
        val sectionContents = response.artistItemsSectionContents()
        val gridRenderer = sectionContents.firstNotNullOfOrNull { it.findGridRenderer() }
        if (gridRenderer != null) {
            ArtistItemsPage(
                title = gridRenderer.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text.orEmpty(),
                items = gridRenderer.items.mapNotNull {
                    it.musicTwoRowItemRenderer?.let { renderer ->
                        ArtistItemsPage.fromMusicTwoRowItemRenderer(renderer)
                    }
                },
                continuation = gridRenderer.continuations?.getContinuation()
            )
        } else {
            val musicPlaylistShelfRenderer = sectionContents.firstNotNullOfOrNull { it.findMusicPlaylistShelfRenderer() }
            val musicShelfRenderer = sectionContents.firstNotNullOfOrNull { it.findMusicShelfRenderer() }
            val shelfContents = musicPlaylistShelfRenderer?.contents ?: musicShelfRenderer?.contents.orEmpty()
            ArtistItemsPage(
                title = response.header?.musicHeaderRenderer?.title?.runs?.firstOrNull()?.text
                    ?: musicShelfRenderer?.title?.runs?.firstOrNull()?.text
                    ?: "",
                items = shelfContents.getItems().mapNotNull {
                        ArtistItemsPage.fromMusicResponsiveListItemRenderer(it)
                    },
                continuation = shelfContents.getContinuation()
                    ?: musicPlaylistShelfRenderer?.continuations?.getContinuation()
                    ?: musicShelfRenderer?.continuations?.getContinuation()
            )
        }
    }

    private fun BrowseResponse.artistItemsSectionContents(): List<SectionListRenderer.Content> =
        contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
            ?.tabRenderer?.content?.sectionListRenderer?.contents.orEmpty()

    private fun SectionListRenderer.Content.findGridRenderer(): GridRenderer? =
        gridRenderer ?: itemSectionRenderer?.contents?.firstNotNullOfOrNull { it.gridRenderer }

    private fun SectionListRenderer.Content.findMusicPlaylistShelfRenderer(): MusicPlaylistShelfRenderer? =
        musicPlaylistShelfRenderer

    private fun SectionListRenderer.Content.findMusicShelfRenderer(): MusicShelfRenderer? =
        musicShelfRenderer ?: itemSectionRenderer?.contents?.firstNotNullOfOrNull { it.musicShelfRenderer }

    suspend fun artistItemsContinuation(continuation: String): Result<ArtistItemsContinuationPage> = runCatching {
        val response = innerTube.browse(WEB_REMIX, continuation = continuation).body<BrowseResponse>()

        when {
            response.continuationContents?.gridContinuation != null -> {
                val gridContinuation = response.continuationContents.gridContinuation
                val items = gridContinuation.items.mapNotNull {
                    it.musicTwoRowItemRenderer?.let { renderer ->
                        ArtistItemsPage.fromMusicTwoRowItemRenderer(renderer)
                    }
                }
                ArtistItemsContinuationPage(
                    items = items,
                    continuation = if (items.isEmpty()) null else gridContinuation.continuations?.getContinuation()
                )
            }

            response.continuationContents?.musicPlaylistShelfContinuation != null -> {
                val musicPlaylistShelfContinuation = response.continuationContents.musicPlaylistShelfContinuation
                val items = musicPlaylistShelfContinuation.contents.getItems().mapNotNull {
                    ArtistItemsPage.fromMusicResponsiveListItemRenderer(it)
                }
                ArtistItemsContinuationPage(
                    items = items,
                    continuation = if (items.isEmpty()) null else musicPlaylistShelfContinuation.continuations?.getContinuation()
                )
            }

            else -> {
                val continuationItems = response.onResponseReceivedActions?.firstOrNull()
                    ?.appendContinuationItemsAction?.continuationItems
                val items = continuationItems?.getItems()?.mapNotNull {
                    ArtistItemsPage.fromMusicResponsiveListItemRenderer(it)
                } ?: emptyList()
                ArtistItemsContinuationPage(
                    items = items,
                    continuation = if (items.isEmpty()) null else continuationItems?.getContinuation()
                )
            }
        }
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val playlistLenientJson = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
        coerceInputValues = true
    }

    suspend fun playlist(playlistId: String): Result<PlaylistPage> = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val primaryBrowseId = if (playlistId.startsWith("VL") || playlistId.startsWith("MPSP")) {
            playlistId
        } else {
            "VL$playlistId"
        }
        val primaryResult = runCatching { fetchPlaylistByBrowseId(playlistId, primaryBrowseId, setLogin = true) }
        val primaryPage = primaryResult.getOrNull()
        if (primaryPage != null && primaryPage.songs.isNotEmpty()) {
            return@runCatching primaryPage
        }

        // Podcast shows use MPSPPL... browse IDs whose underlying YouTube playlist is VLPL...
        // Retry with VL-prefixed playlist ID and logged-out fallback if needed.
        if (playlistId.startsWith("MPSP")) {
            val underlyingId = playlistId.removePrefix("MPSP").removePrefix("VL")
            val candidates = buildList {
                if (underlyingId.isNotBlank()) {
                    add("VL$underlyingId" to true)
                }
                add(primaryBrowseId to false)
                if (underlyingId.isNotBlank()) {
                    add("VL$underlyingId" to false)
                }
            }
            for ((candidateBrowseId, useLogin) in candidates) {
                val fallbackPage = runCatching {
                    fetchPlaylistByBrowseId(playlistId, candidateBrowseId, setLogin = useLogin)
                }.getOrNull()
                if (fallbackPage != null && fallbackPage.songs.isNotEmpty()) {
                    return@runCatching fallbackPage
                }
                if (fallbackPage != null && primaryPage == null) {
                    return@runCatching fallbackPage
                }
            }
        }

        primaryPage ?: throw (primaryResult.exceptionOrNull() ?: IllegalStateException("PLAYLIST_PRIVATE"))
    }

    private suspend fun fetchPlaylistByBrowseId(
        playlistId: String,
        browseId: String,
        setLogin: Boolean = true
    ): PlaylistPage {
        val rawText = innerTube.browse(
            client = WEB_REMIX,
            browseId = browseId,
            setLogin = setLogin
        ).bodyAsText()

        val decodedResult = runCatching {
            playlistLenientJson.decodeFromString<BrowseResponse>(rawText)
        }
        val response = decodedResult.getOrNull()
        if (response == null) {
            android.util.Log.w(
                "YouTube",
                "BrowseResponse decode failed for $browseId; falling back to raw JSON parser",
                decodedResult.exceptionOrNull()
            )
            return parsePlaylistPageFromRawJson(playlistId, rawText)
                ?: throw (decodedResult.exceptionOrNull() ?: IllegalStateException("PLAYLIST_PRIVATE"))
        }

        fun extractSongsFromSectionContents(
            sectionContents: List<SectionListRenderer.Content>?
        ): List<SongItem> {
            if (sectionContents.isNullOrEmpty()) return emptyList()
            val collected = mutableListOf<SongItem>()
            fun collectContent(content: SectionListRenderer.Content) {
                content.musicPlaylistShelfRenderer?.contents?.forEach { item ->
                    val song = item.musicResponsiveListItemRenderer?.let {
                        PlaylistPage.fromMusicResponsiveListItemRenderer(it)
                    } ?: item.musicMultiRowListItemRenderer?.let {
                        convertMultiRowPodcastItem(it)
                    }
                    if (song != null) collected.add(song)
                }
                content.musicShelfRenderer?.contents?.forEach { item ->
                    val song = item.musicResponsiveListItemRenderer?.let {
                        PlaylistPage.fromMusicResponsiveListItemRenderer(it)
                    } ?: item.musicMultiRowListItemRenderer?.let {
                        convertMultiRowPodcastItem(it)
                    }
                    if (song != null) collected.add(song)
                }
                content.musicCarouselShelfRenderer?.contents?.forEach { item ->
                    val song = item.musicMultiRowListItemRenderer?.let {
                        convertMultiRowPodcastItem(it)
                    } ?: item.musicResponsiveListItemRenderer?.let {
                        PlaylistPage.fromMusicResponsiveListItemRenderer(it)
                    } ?: item.musicTwoRowItemRenderer?.let {
                        convertMusicTwoRowItem(it) as? SongItem
                    }
                    if (song != null) collected.add(song)
                }
                content.itemSectionRenderer?.contents?.forEach { inner ->
                    inner.musicShelfRenderer?.contents?.forEach { item ->
                        val song = item.musicResponsiveListItemRenderer?.let {
                            PlaylistPage.fromMusicResponsiveListItemRenderer(it)
                        } ?: item.musicMultiRowListItemRenderer?.let {
                            convertMultiRowPodcastItem(it)
                        }
                        if (song != null) collected.add(song)
                    }
                    inner.gridRenderer?.items?.forEach { item ->
                        val song = item.musicTwoRowItemRenderer?.let {
                            convertMusicTwoRowItem(it) as? SongItem
                        }
                        if (song != null) collected.add(song)
                    }
                }
            }
            sectionContents.forEach { collectContent(it) }
            return collected.distinctBy { it.id }
        }

        val firstColContents = response.contents?.twoColumnBrowseResultsRenderer?.tabs
            ?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer?.contents.orEmpty()
        val singleColContents = response.contents?.singleColumnBrowseResultsRenderer?.tabs
            ?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer?.contents.orEmpty()
        val secondaryContents = response.contents?.twoColumnBrowseResultsRenderer?.secondaryContents
            ?.sectionListRenderer?.contents.orEmpty()

        val base = firstColContents.firstOrNull {
            it.musicResponsiveHeaderRenderer != null || it.musicEditablePlaylistDetailHeaderRenderer != null
        } ?: singleColContents.firstOrNull {
            it.musicResponsiveHeaderRenderer != null || it.musicEditablePlaylistDetailHeaderRenderer != null
        } ?: firstColContents.firstOrNull()

        val header = base?.musicResponsiveHeaderRenderer
            ?: base?.musicEditablePlaylistDetailHeaderRenderer?.header?.musicResponsiveHeaderRenderer

        if (header == null) {
            val detailHeader = response.header?.musicDetailHeaderRenderer
                ?: response.header?.musicEditablePlaylistDetailHeaderRenderer?.header?.musicDetailHeaderRenderer
            val visualHeader = response.header?.musicVisualHeaderRenderer
            val immersiveHeader = response.header?.musicImmersiveHeaderRenderer

            val title = detailHeader?.title?.runs?.firstOrNull()?.text
                ?: visualHeader?.title?.runs?.firstOrNull()?.text
                ?: immersiveHeader?.title?.runs?.firstOrNull()?.text
                ?: throw IllegalStateException("PLAYLIST_PRIVATE")
            val thumbnail = detailHeader?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: visualHeader?.foregroundThumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: visualHeader?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: immersiveHeader?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: ""

            val allSongs = extractSongsFromSectionContents(singleColContents)
                .ifEmpty { extractSongsFromSectionContents(secondaryContents) }
                .ifEmpty { extractSongsFromSectionContents(response.contents?.sectionListRenderer?.contents) }

            val continuation = singleColContents
                .firstNotNullOfOrNull { it.musicPlaylistShelfRenderer?.continuations?.getContinuation() }
                ?: singleColContents.firstNotNullOfOrNull { it.musicShelfRenderer?.continuations?.getContinuation() }
                ?: secondaryContents.firstNotNullOfOrNull { it.musicPlaylistShelfRenderer?.continuations?.getContinuation() }
                ?: secondaryContents.firstNotNullOfOrNull { it.musicShelfRenderer?.continuations?.getContinuation() }

            return PlaylistPage(
                playlist = PlaylistItem(
                    id = playlistId,
                    title = title,
                    author = null,
                    songCountText = detailHeader?.secondSubtitle?.runs?.firstOrNull()?.text,
                    thumbnail = thumbnail,
                    description = detailHeader?.description?.runs?.joinToString("") { it.text }
                        ?: immersiveHeader?.description?.runs?.joinToString("") { it.text },
                    playEndpoint = null,
                    shuffleEndpoint = null,
                    radioEndpoint = null,
                    isEditable = false
                ),
                songs = allSongs,
                songsContinuation = continuation,
                continuation = continuation
            )
        }

        val title = header.title?.runs?.firstOrNull()?.text
            ?: return (parsePlaylistPageFromRawJson(playlistId, rawText)
                ?: throw IllegalStateException("PLAYLIST_PRIVATE"))
        val thumbnail = header.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails?.lastOrNull()?.normalizedUrl
            ?: header.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails?.firstOrNull()?.normalizedUrl
            ?: ""

        val editable = base?.musicEditablePlaylistDetailHeaderRenderer != null
        val headerMenuItems =
            header.buttons.firstOrNull { it.menuRenderer != null }?.menuRenderer?.items.orEmpty()

        val description = base?.musicEditablePlaylistDetailHeaderRenderer?.header
            ?.musicDetailHeaderRenderer?.description?.runs?.joinToString("") { it.text }
            ?: firstColContents.firstNotNullOfOrNull {
                it.musicDescriptionShelfRenderer?.description?.runs?.joinToString("") { run -> run.text }
            }

        val songs = extractSongsFromSectionContents(secondaryContents)
            .ifEmpty { extractSongsFromSectionContents(singleColContents) }
            .ifEmpty { extractSongsFromSectionContents(firstColContents) }

        val songsContinuation = secondaryContents
            .firstNotNullOfOrNull { it.musicPlaylistShelfRenderer }?.let { shelf ->
                shelf.contents.getContinuation() ?: shelf.continuations?.getContinuation()
            }
            ?: secondaryContents.firstNotNullOfOrNull { it.musicShelfRenderer }?.let { shelf ->
                shelf.contents?.getContinuation() ?: shelf.continuations?.getContinuation()
            }
            ?: singleColContents.firstNotNullOfOrNull { it.musicShelfRenderer }?.let { shelf ->
                shelf.contents?.getContinuation() ?: shelf.continuations?.getContinuation()
            }

        if (songs.isEmpty()) {
            val rawFallback = parsePlaylistPageFromRawJson(playlistId, rawText)
            if (rawFallback != null && rawFallback.songs.isNotEmpty()) {
                return rawFallback.copy(
                    playlist = rawFallback.playlist.copy(
                        title = title.ifBlank { rawFallback.playlist.title },
                        thumbnail = thumbnail.ifBlank { rawFallback.playlist.thumbnail.orEmpty() }
                    )
                )
            }
        }

        return PlaylistPage(
            playlist = PlaylistItem(
                id = playlistId,
                title = title,
                author = header.straplineTextOne?.runs?.firstOrNull()?.let {
                    Artist(
                        name = it.text,
                        id = it.navigationEndpoint?.browseEndpoint?.browseId
                    )
                },
                songCountText = header.secondSubtitle?.runs?.firstOrNull()?.text,
                thumbnail = thumbnail,
                description = description,
                playEndpoint = header.buttons.firstOrNull()?.musicPlayButtonRenderer?.playNavigationEndpoint?.anyWatchEndpoint,
                shuffleEndpoint = headerMenuItems.firstOrNull()?.menuNavigationItemRenderer?.navigationEndpoint?.watchPlaylistEndpoint,
                radioEndpoint = headerMenuItems.find {
                    it.menuNavigationItemRenderer?.icon?.iconType == "MIX"
                }?.menuNavigationItemRenderer?.navigationEndpoint?.watchPlaylistEndpoint,
                isEditable = editable
            ),
            songs = songs,
            songsContinuation = songsContinuation,
            continuation = response.contents?.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer
                ?.continuations?.getContinuation()
        )
    }

    /**
     * Schema-tolerant raw JSON fallback for podcast show detail pages (MPSP...) and playlists
     * whose InnerTube response omits fields or introduces new wrapper renderers.
     */
    private fun parsePlaylistPageFromRawJson(playlistId: String, rawText: String): PlaylistPage? {
        return runCatching {
            val root = playlistLenientJson.parseToJsonElement(rawText) as? JsonObject ?: return null

            fun runsText(obj: JsonObject?): String? {
                val runs = obj?.get("runs") as? JsonArray ?: return null
                val text = runs.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                    .joinToString("")
                    .trim()
                return text.takeIf { it.isNotBlank() }
            }

            fun bestThumbnailUrl(obj: JsonElement?): String? {
                var best: String? = null
                fun walk(el: JsonElement?) {
                    when (el) {
                        is JsonObject -> {
                            val thumbnails = el["thumbnails"] as? JsonArray
                            if (thumbnails != null && thumbnails.isNotEmpty()) {
                                val lastUrl = (thumbnails.lastOrNull() as? JsonObject)
                                    ?.get("url")?.jsonPrimitive?.contentOrNull
                                if (!lastUrl.isNullOrBlank()) {
                                    best = if (lastUrl.startsWith("//")) "https:$lastUrl" else lastUrl
                                }
                            }
                            el.values.forEach { walk(it) }
                        }
                        is JsonArray -> el.forEach { walk(it) }
                        else -> Unit
                    }
                }
                walk(obj)
                return best
            }

            fun findVideoId(el: JsonElement?): String? {
                when (el) {
                    is JsonObject -> {
                        val watchVid = (el["watchEndpoint"] as? JsonObject)
                            ?.get("videoId")?.jsonPrimitive?.contentOrNull
                        if (!watchVid.isNullOrBlank()) return watchVid
                        val directVid = el["videoId"]?.jsonPrimitive?.contentOrNull
                        if (!directVid.isNullOrBlank()) return directVid
                        val browseId = (el["browseEndpoint"] as? JsonObject)
                            ?.get("browseId")?.jsonPrimitive?.contentOrNull
                        if (browseId != null && browseId.startsWith("MPED") && browseId.length > 4) {
                            return browseId.removePrefix("MPED")
                        }
                        for (v in el.values) {
                            val found = findVideoId(v)
                            if (found != null) return found
                        }
                    }
                    is JsonArray -> {
                        for (v in el) {
                            val found = findVideoId(v)
                            if (found != null) return found
                        }
                    }
                    else -> Unit
                }
                return null
            }

            var headerTitle: String? = null
            var headerThumb: String? = null
            var headerAuthor: Artist? = null
            var headerDescription: String? = null
            var continuationToken: String? = null
            val songs = mutableListOf<SongItem>()
            val seenVideoIds = mutableSetOf<String>()

            fun walk(el: JsonElement?) {
                when (el) {
                    is JsonObject -> {
                        // Extract header metadata from any known header renderer
                        for (headerKey in listOf(
                            "musicResponsiveHeaderRenderer",
                            "musicDetailHeaderRenderer",
                            "musicVisualHeaderRenderer",
                            "musicImmersiveHeaderRenderer"
                        )) {
                            val hdr = el[headerKey] as? JsonObject ?: continue
                            if (headerTitle.isNullOrBlank()) {
                                headerTitle = runsText(hdr["title"] as? JsonObject)
                            }
                            if (headerThumb.isNullOrBlank()) {
                                headerThumb = bestThumbnailUrl(hdr["thumbnail"] ?: hdr["foregroundThumbnail"])
                            }
                            if (headerAuthor == null) {
                                val strapRuns = (hdr["straplineTextOne"] as? JsonObject)?.get("runs") as? JsonArray
                                val firstRun = strapRuns?.firstOrNull() as? JsonObject
                                val authorName = firstRun?.get("text")?.jsonPrimitive?.contentOrNull?.trim()
                                val authorId = (firstRun?.get("navigationEndpoint") as? JsonObject)
                                    ?.get("browseEndpoint")?.let { it as? JsonObject }
                                    ?.get("browseId")?.jsonPrimitive?.contentOrNull
                                if (!authorName.isNullOrBlank()) {
                                    headerAuthor = Artist(name = authorName, id = authorId)
                                }
                            }
                            if (headerDescription.isNullOrBlank()) {
                                headerDescription = runsText(hdr["description"] as? JsonObject)
                                    ?: runsText(
                                        (hdr["description"] as? JsonObject)
                                            ?.get("musicDescriptionShelfRenderer")?.let { it as? JsonObject }
                                            ?.get("description") as? JsonObject
                                    )
                            }
                        }

                        // Extract podcast episode from musicMultiRowListItemRenderer
                        val multiRow = el["musicMultiRowListItemRenderer"] as? JsonObject
                        if (multiRow != null) {
                            val vid = findVideoId(multiRow["onTap"])
                                ?: findVideoId(multiRow["overlay"])
                                ?: findVideoId(multiRow["title"])
                                ?: findVideoId(multiRow["menu"])
                            val epTitle = runsText(multiRow["title"] as? JsonObject)
                            if (!vid.isNullOrBlank() && !epTitle.isNullOrBlank() && seenVideoIds.add(vid)) {
                                val sub = runsText(multiRow["subtitle"] as? JsonObject).orEmpty()
                                val durText = runsText(
                                    (multiRow["playbackProgress"] as? JsonObject)
                                        ?.get("musicPlaybackProgressRenderer")?.let { it as? JsonObject }
                                        ?.get("durationText") as? JsonObject
                                ) ?: sub
                                val thumb = bestThumbnailUrl(multiRow["thumbnail"]).orEmpty()
                                val artists = when {
                                    headerAuthor != null -> listOf(headerAuthor!!)
                                    sub.isNotBlank() -> listOf(Artist(name = sub, id = null))
                                    else -> emptyList()
                                }
                                songs.add(
                                    SongItem(
                                        id = vid,
                                        title = epTitle,
                                        artists = artists,
                                        duration = parsePodcastDurationToSeconds(durText),
                                        thumbnail = thumb,
                                        explicit = false
                                    )
                                )
                            }
                        }

                        // Extract track/episode from musicResponsiveListItemRenderer
                        val respItem = el["musicResponsiveListItemRenderer"] as? JsonObject
                        if (respItem != null) {
                            val vid = findVideoId(respItem["playlistItemData"])
                                ?: findVideoId(respItem["overlay"])
                                ?: findVideoId(respItem["flexColumns"])
                            val flexCols = respItem["flexColumns"] as? JsonArray
                            val itemTitle = (flexCols?.getOrNull(0) as? JsonObject)
                                ?.get("musicResponsiveListItemFlexColumnRenderer")?.let { it as? JsonObject }
                                ?.get("text")?.let { it as? JsonObject }
                                ?.let { runsText(it) }
                            if (!vid.isNullOrBlank() && !itemTitle.isNullOrBlank() && seenVideoIds.add(vid)) {
                                val sub = (flexCols?.getOrNull(1) as? JsonObject)
                                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.let { it as? JsonObject }
                                    ?.get("text")?.let { it as? JsonObject }
                                    ?.let { runsText(it) }
                                    .orEmpty()
                                val fixedCols = respItem["fixedColumns"] as? JsonArray
                                val durText = (fixedCols?.getOrNull(0) as? JsonObject)
                                    ?.get("musicResponsiveListItemFixedColumnRenderer")?.let { it as? JsonObject }
                                    ?.get("text")?.let { it as? JsonObject }
                                    ?.let { runsText(it) }
                                val thumb = bestThumbnailUrl(respItem["thumbnail"]).orEmpty()
                                val artists = when {
                                    sub.isNotBlank() -> listOf(Artist(name = sub, id = null))
                                    headerAuthor != null -> listOf(headerAuthor!!)
                                    else -> emptyList()
                                }
                                songs.add(
                                    SongItem(
                                        id = vid,
                                        title = itemTitle,
                                        artists = artists,
                                        duration = parsePodcastDurationToSeconds(durText),
                                        thumbnail = thumb,
                                        explicit = false
                                    )
                                )
                            }
                        }

                        // Extract continuation token
                        if (continuationToken == null) {
                            val nextCont = (el["nextContinuationData"] as? JsonObject)
                                ?.get("continuation")?.jsonPrimitive?.contentOrNull
                            val cmdCont = (el["continuationCommand"] as? JsonObject)
                                ?.get("token")?.jsonPrimitive?.contentOrNull
                            continuationToken = nextCont?.takeIf { it.isNotBlank() }
                                ?: cmdCont?.takeIf { it.isNotBlank() }
                        }

                        el.values.forEach { walk(it) }
                    }
                    is JsonArray -> el.forEach { walk(it) }
                    else -> Unit
                }
            }

            walk(root)

            val microformat = (root["microformat"] as? JsonObject)
                ?.get("microformatDataRenderer") as? JsonObject
            val resolvedTitle = headerTitle
                ?: microformat?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: if (songs.isNotEmpty()) "Podcast" else return null
            val resolvedThumb = headerThumb
                ?: bestThumbnailUrl(microformat?.get("thumbnail"))
                ?: songs.firstOrNull()?.thumbnail
                ?: ""

            if (songs.isEmpty() && headerTitle.isNullOrBlank()) return null

            PlaylistPage(
                playlist = PlaylistItem(
                    id = playlistId,
                    title = resolvedTitle,
                    author = headerAuthor,
                    songCountText = if (songs.isNotEmpty()) "${songs.size} episodes" else null,
                    thumbnail = resolvedThumb,
                    description = headerDescription,
                    playEndpoint = null,
                    shuffleEndpoint = null,
                    radioEndpoint = null,
                    isEditable = false
                ),
                songs = songs,
                songsContinuation = continuationToken,
                continuation = continuationToken
            )
        }.getOrNull()
    }

    suspend fun playlistContinuation(continuation: String): Result<PlaylistContinuationPage> = runCatching {
        val response = innerTube.browse(
            client = WEB_REMIX,
            continuation = continuation,
            browseId = null,
            setLogin = true
        ).body<BrowseResponse>()

        playlistContinuationPageFromResponse(response)
    }

    suspend fun home(continuation: String? = null, params: String? = null): Result<HomePage> = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        if (continuation != null) {
            return@runCatching homeContinuation(continuation).getOrThrow()
        }

        val response = innerTube.browse(WEB_REMIX, browseId = "FEmusic_home", params = params, setLogin = true).body<BrowseResponse>()
        val continuation = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
            ?.tabRenderer?.content?.sectionListRenderer?.continuations?.getContinuation()
        val sectionListRender = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
            ?.tabRenderer?.content?.sectionListRenderer
        val sections = sectionListRender?.contents
            ?.mapNotNull { it.musicCarouselShelfRenderer }
            ?.mapNotNull {
                HomePage.Section.fromMusicCarouselShelfRenderer(it)
            }?.toMutableList() ?: mutableListOf()
        val chips = sectionListRender?.header?.chipCloudRenderer?.chips?.mapNotNull { HomePage.Chip.fromChipCloudChipRenderer(it) }
        HomePage(chips, sections, continuation)
    }

    private suspend fun homeContinuation(continuation: String): Result<HomePage> = runCatching {
        val response =
            innerTube.browse(WEB_REMIX, continuation = continuation, setLogin = true).body<BrowseResponse>()
        val sections = response.continuationContents?.sectionListContinuation?.contents
            ?.mapNotNull { it.musicCarouselShelfRenderer }
            ?.mapNotNull {
                HomePage.Section.fromMusicCarouselShelfRenderer(it)
            }.orEmpty()
        val nextContinuation = response.continuationContents?.sectionListContinuation?.continuations?.getContinuation()
        HomePage(
            chips = null,
            sections = sections,
            continuation = nextContinuation
        )
    }

    suspend fun explore(): Result<ExplorePage> = runCatching {
        val response = innerTube.browse(WEB_REMIX, browseId = "FEmusic_explore").body<BrowseResponse>()
        ExplorePage(
            newReleaseAlbums = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer?.contents?.find {
                it.musicCarouselShelfRenderer?.header?.musicCarouselShelfBasicHeaderRenderer?.moreContentButton?.buttonRenderer?.navigationEndpoint?.browseEndpoint?.browseId == "FEmusic_new_releases_albums"
            }?.musicCarouselShelfRenderer?.contents
                ?.mapNotNull { it.musicTwoRowItemRenderer }
                ?.mapNotNull(NewReleaseAlbumPage::fromMusicTwoRowItemRenderer).orEmpty()
        )
    }

    suspend fun newReleaseAlbums(): Result<List<AlbumItem>> = runCatching {
        val response = innerTube.browse(WEB_REMIX, browseId = "FEmusic_new_releases_albums").body<BrowseResponse>()
        val contents =
            response.contents
                ?.singleColumnBrowseResultsRenderer
                ?.tabs
                ?.firstOrNull()
                ?.tabRenderer
                ?.content
                ?.sectionListRenderer
                ?.contents
                .orEmpty()

        contents
            .asSequence()
            .flatMap { content ->
                when {
                    content.gridRenderer?.items != null -> {
                        content.gridRenderer.items
                            .asSequence()
                            .mapNotNull { it.musicTwoRowItemRenderer }
                            .mapNotNull(NewReleaseAlbumPage::fromMusicTwoRowItemRenderer)
                    }

                    content.musicCarouselShelfRenderer?.contents != null -> {
                        content.musicCarouselShelfRenderer.contents
                            .asSequence()
                            .mapNotNull { it.musicTwoRowItemRenderer }
                            .mapNotNull(NewReleaseAlbumPage::fromMusicTwoRowItemRenderer)
                    }

                    else -> emptySequence()
                }
            }
            .toList()
    }


    data class PodcastSection(
        val title: String,
        val items: List<YTItem>,
        val moreBrowseId: String? = null,
        val moreParams: String? = null,
        val isEpisodeShelf: Boolean = false,
    )

    data class PodcastsPage(
        val savedShows: List<PlaylistItem>,
        val savedEpisodes: List<SongItem>,
        val channels: List<ArtistItem>,
        val browseSections: List<BrowseResult.Item>,
        val categories: List<MoodCategoryItem>,
        val sections: List<PodcastSection> = emptyList(),
    )

    private fun parsePodcastDurationToSeconds(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val cleaned = text.trim()
        // Format: HH:MM:SS or MM:SS
        if (cleaned.contains(":")) {
            val parts = cleaned.split(":").mapNotNull { it.trim().toIntOrNull() }
            return when (parts.size) {
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                2 -> parts[0] * 60 + parts[1]
                else -> null
            }
        }
        // Format: "1 hr 58 min", "45 min", "32 sec"
        var total = 0
        val hrMatch = Regex("(\\d+)\\s*(?:hr|hour|h)\\b", RegexOption.IGNORE_CASE).find(cleaned)
        val minMatch = Regex("(\\d+)\\s*(?:min|minute|m)\\b", RegexOption.IGNORE_CASE).find(cleaned)
        val secMatch = Regex("(\\d+)\\s*(?:sec|second|s)\\b", RegexOption.IGNORE_CASE).find(cleaned)
        hrMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { total += it * 3600 }
        minMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { total += it * 60 }
        secMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { total += it }
        return total.takeIf { it > 0 }
    }

    internal fun convertMultiRowPodcastItem(renderer: MusicMultiRowListItemRenderer): SongItem? {
        return try {
            val title = renderer.title?.runs?.joinToString("") { it.text }?.trim()?.takeIf { it.isNotBlank() }
                ?: return null
            val videoId = renderer.onTap?.watchEndpoint?.videoId
                ?: renderer.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint?.videoId
                ?: renderer.onTap?.browseEndpoint?.browseId?.takeIf { it.startsWith("MPED") }?.removePrefix("MPED")?.takeIf { it.isNotBlank() }
                ?: renderer.title.runs?.firstNotNullOfOrNull {
                    it.navigationEndpoint?.watchEndpoint?.videoId
                        ?: it.navigationEndpoint?.browseEndpoint?.browseId?.takeIf { id -> id.startsWith("MPED") }?.removePrefix("MPED")?.takeIf { id -> id.isNotBlank() }
                }
                ?: renderer.menu?.menuRenderer?.items?.firstNotNullOfOrNull {
                    it.menuNavigationItemRenderer?.navigationEndpoint?.watchEndpoint?.videoId
                }
                ?: return null
            val thumbnail = renderer.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl().orEmpty()
            val subtitleText = renderer.subtitle?.runs?.joinToString("") { it.text }?.trim().orEmpty()
            val durationText = renderer.playbackProgress?.musicPlaybackProgressRenderer?.durationText?.runs
                ?.joinToString("") { it.text }?.trim()
                ?: renderer.subtitle?.runs?.lastOrNull()?.text
            val durationSec = parsePodcastDurationToSeconds(durationText)
            val artistId = renderer.subtitle?.runs?.firstNotNullOfOrNull { it.navigationEndpoint?.browseEndpoint?.browseId }
            val artists = if (subtitleText.isNotBlank()) {
                listOf(Artist(name = subtitleText, id = artistId))
            } else {
                emptyList()
            }
            SongItem(
                id = videoId,
                title = title,
                artists = artists,
                duration = durationSec,
                thumbnail = thumbnail,
                explicit = false
            )
        } catch (e: Exception) {
            android.util.Log.e("YouTube", "Error converting multi-row podcast item", e)
            null
        }
    }

    suspend fun podcasts(): Result<PodcastsPage> = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val loggedIn = hasLoginCookie()

        val browseSections = mutableListOf<BrowseResult.Item>()
        val podcastSections = mutableListOf<PodcastSection>()
        val seenSectionKeys = mutableSetOf<String>()
        val categories = mutableListOf<MoodCategoryItem>()
        val channels = mutableListOf<ArtistItem>()

        fun addSection(
            title: String?,
            items: List<YTItem>,
            moreBrowseId: String? = null,
            moreParams: String? = null,
            isEpisodeShelf: Boolean = false
        ) {
            val distinctItems = items.distinctBy { it.id }
            if (distinctItems.isEmpty()) return
            val resolvedTitle = title?.trim().takeUnless { it.isNullOrBlank() } ?: "Podcasts"
            val dedupKey = "${resolvedTitle.lowercase()}|${distinctItems.take(3).joinToString(",") { it.id }}"
            if (!seenSectionKeys.add(dedupKey)) return
            browseSections.add(BrowseResult.Item(title = resolvedTitle, items = distinctItems))
            podcastSections.add(
                PodcastSection(
                    title = resolvedTitle,
                    items = distinctItems,
                    moreBrowseId = moreBrowseId,
                    moreParams = moreParams,
                    isEpisodeShelf = isEpisodeShelf
                )
            )
        }

        fun extractBrowseResponse(resp: BrowseResponse?) {
            val sectionContents = resp?.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
                ?.tabRenderer?.content?.sectionListRenderer?.contents
                ?: resp?.contents?.sectionListRenderer?.contents
                ?: emptyList()

            fun parseGrid(grid: GridRenderer) {
                val title = grid.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text
                grid.items.mapNotNull { it.musicNavigationButtonRenderer }.forEach { navBtn ->
                    val catTitle = navBtn.buttonText.runs?.firstOrNull()?.text?.trim() ?: return@forEach
                    val endpoint = navBtn.clickCommand.browseEndpoint ?: return@forEach
                    categories.add(
                        MoodCategoryItem(
                            title = catTitle,
                            stripeColor = navBtn.solid?.leftStripeColor,
                            browseId = endpoint.browseId,
                            params = endpoint.params
                        )
                    )
                }
                val items = grid.items.mapNotNull { it.musicTwoRowItemRenderer?.let { r -> convertMusicTwoRowItem(r) } }
                addSection(
                    title = title,
                    items = items,
                    isEpisodeShelf = items.count { it is SongItem } > items.count { it is PlaylistItem }
                )
            }

            fun parseShelf(shelf: MusicShelfRenderer) {
                val title = shelf.title?.runs?.firstOrNull()?.text
                val moreEndpoint = shelf.moreContentButton?.buttonRenderer?.navigationEndpoint?.browseEndpoint
                    ?: shelf.bottomEndpoint?.browseEndpoint
                val items = shelf.contents?.mapNotNull { item ->
                    item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                        ?: item.musicResponsiveListItemRenderer?.let { convertToChartItem(it) }
                }.orEmpty()
                addSection(
                    title = title,
                    items = items,
                    moreBrowseId = moreEndpoint?.browseId,
                    moreParams = moreEndpoint?.params,
                    isEpisodeShelf = items.any { it is SongItem }
                )
            }

            sectionContents.forEach { content ->
                content.gridRenderer?.let { parseGrid(it) }
                content.musicCarouselShelfRenderer?.let { shelf ->
                    val header = shelf.header?.musicCarouselShelfBasicHeaderRenderer
                    val title = header?.title?.runs?.firstOrNull()?.text
                    val moreEndpoint = header?.moreContentButton?.buttonRenderer?.navigationEndpoint?.browseEndpoint
                        ?: header?.moreContentButton?.buttonRenderer?.command?.browseEndpoint
                        ?: header?.title?.runs?.firstOrNull()?.navigationEndpoint?.browseEndpoint
                    shelf.contents.mapNotNull { it.musicNavigationButtonRenderer }.forEach { navBtn ->
                        val catTitle = navBtn.buttonText.runs?.firstOrNull()?.text?.trim() ?: return@forEach
                        val endpoint = navBtn.clickCommand.browseEndpoint ?: return@forEach
                        categories.add(
                            MoodCategoryItem(
                                title = catTitle,
                                stripeColor = navBtn.solid?.leftStripeColor,
                                browseId = endpoint.browseId,
                                params = endpoint.params
                            )
                        )
                    }
                    val items = shelf.contents.mapNotNull { item ->
                        item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                            ?: item.musicTwoRowItemRenderer?.let { convertMusicTwoRowItem(it) }
                            ?: item.musicResponsiveListItemRenderer?.let { convertToChartItem(it) }
                    }
                    addSection(
                        title = title,
                        items = items,
                        moreBrowseId = moreEndpoint?.browseId,
                        moreParams = moreEndpoint?.params,
                        isEpisodeShelf = items.count { it is SongItem } >= items.count { it is PlaylistItem } && items.any { it is SongItem }
                    )
                }
                content.musicShelfRenderer?.let { parseShelf(it) }
                content.itemSectionRenderer?.contents?.forEach { inner ->
                    inner.gridRenderer?.let { parseGrid(it) }
                    inner.musicShelfRenderer?.let { parseShelf(it) }
                }
            }
        }

        // Fetch personalized Home -> Podcasts chip feed (exact YTM personalized recommendations),
        // FEmusic_podcasts browse directory, and user's saved podcast library concurrently.
        val (personalizedResp, podcastsDirResp, libListItems, libAudioItems, episodesForLater) = coroutineScope {
            val personalizedDeferred = async {
                runCatching {
                    val homeResp = innerTube.browse(
                        client = WEB_REMIX,
                        browseId = "FEmusic_home",
                        setLogin = loggedIn,
                        forceAnonymous = !loggedIn
                    ).body<BrowseResponse>()
                    val chips = homeResp.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
                        ?.tabRenderer?.content?.sectionListRenderer?.header?.chipCloudRenderer?.chips
                        ?.mapNotNull { HomePage.Chip.fromChipCloudChipRenderer(it) }
                        .orEmpty()
                    val podcastChip = chips.firstOrNull {
                        it.title.equals("Podcasts", ignoreCase = true) ||
                            it.title.contains("podcast", ignoreCase = true)
                    }
                    val chipEndpoint = podcastChip?.endpoint
                    if (chipEndpoint != null && !chipEndpoint.params.isNullOrBlank()) {
                        innerTube.browse(
                            client = WEB_REMIX,
                            browseId = chipEndpoint.browseId.ifBlank { "FEmusic_home" },
                            params = chipEndpoint.params,
                            setLogin = loggedIn,
                            forceAnonymous = !loggedIn
                        ).body<BrowseResponse>()
                    } else {
                        null
                    }
                }.getOrNull()
            }
            val podcastsDirDeferred = async {
                runCatching {
                    innerTube.browse(
                        client = WEB_REMIX,
                        browseId = "FEmusic_podcasts",
                        setLogin = loggedIn,
                        forceAnonymous = !loggedIn
                    ).body<BrowseResponse>()
                }.getOrNull()
            }
            val libListDeferred = async {
                if (loggedIn) {
                    runCatching {
                        library("FEmusic_library_non_music_audio_list").getOrNull()?.items.orEmpty()
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            val libAudioDeferred = async {
                if (loggedIn) {
                    runCatching {
                        library("FEmusic_library_non_music_audio").getOrNull()?.items.orEmpty()
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            val episodesDeferred = async {
                if (loggedIn) {
                    runCatching {
                        playlist("SE").getOrNull()?.songs.orEmpty()
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            PodcastFetchBundle(
                personalized = personalizedDeferred.await(),
                directory = podcastsDirDeferred.await(),
                libList = libListDeferred.await(),
                libAudio = libAudioDeferred.await(),
                episodesLater = episodesDeferred.await()
            )
        }

        // Personalized Home Podcasts shelves come first, then FEmusic_podcasts directory & categories
        extractBrowseResponse(personalizedResp)
        extractBrowseResponse(podcastsDirResp)

        // Extract any channels present in browse sections
        browseSections.flatMap { it.items }.filterIsInstance<ArtistItem>().forEach { artist ->
            if (channels.none { it.id == artist.id }) channels.add(artist)
        }

        val savedShows = mutableListOf<PlaylistItem>()
        val savedEpisodes = mutableListOf<SongItem>()
        (libListItems + libAudioItems).forEach { item ->
            when (item) {
                is PlaylistItem -> if (savedShows.none { it.id == item.id }) savedShows.add(item)
                is ArtistItem -> if (channels.none { it.id == item.id }) channels.add(item)
                is SongItem -> if (savedEpisodes.none { it.id == item.id }) savedEpisodes.add(item)
                else -> Unit
            }
        }
        episodesForLater.forEach { ep ->
            if (savedEpisodes.none { it.id == ep.id }) savedEpisodes.add(ep)
        }

        // Also surface podcast channel links from show authors if they have UC browseIds
        (savedShows + browseSections.flatMap { it.items }.filterIsInstance<PlaylistItem>()).forEach { show ->
            val author = show.author
            if (author != null && !author.id.isNullOrBlank() && author.id.startsWith("UC")) {
                if (channels.none { it.id == author.id }) {
                    channels.add(
                        ArtistItem(
                            id = author.id,
                            title = author.name,
                            thumbnail = show.thumbnail,
                            shuffleEndpoint = null,
                            radioEndpoint = null
                        )
                    )
                }
            }
        }

        // Fallback to authenticated FILTER_PODCAST / FILTER_EPISODE only if both personalized & directory returned empty
        if (browseSections.isEmpty() && savedShows.isEmpty()) {
            val showsFallback = search("podcast", SearchFilter.FILTER_PODCAST, setLogin = loggedIn).getOrNull()
                ?.items?.filterIsInstance<PlaylistItem>().orEmpty()
            val episodesFallback = search("podcast", SearchFilter.FILTER_EPISODE, setLogin = loggedIn).getOrNull()
                ?.items?.filterIsInstance<SongItem>().orEmpty()
            addSection("Popular shows", showsFallback, isEpisodeShelf = false)
            addSection("Popular episodes", episodesFallback, isEpisodeShelf = true)
        }

        PodcastsPage(
            savedShows = savedShows,
            savedEpisodes = savedEpisodes,
            channels = channels.distinctBy { it.id },
            browseSections = browseSections,
            categories = categories.distinctBy { "${it.browseId}_${it.params}" },
            sections = podcastSections,
        )
    }

    private data class PodcastFetchBundle(
        val personalized: BrowseResponse?,
        val directory: BrowseResponse?,
        val libList: List<YTItem>,
        val libAudio: List<YTItem>,
        val episodesLater: List<SongItem>,
    )

    suspend fun browse(browseId: String, params: String? = null, setLogin: Boolean = hasLoginCookie()): Result<BrowseResult> = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val effectiveLogin = setLogin || hasLoginCookie()
        val response = innerTube.browse(
            WEB_REMIX,
            browseId = browseId,
            params = params,
            setLogin = effectiveLogin,
            forceAnonymous = !effectiveLogin
        ).body<BrowseResponse>()
        val rawContents = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer?.contents
            ?: response.contents?.sectionListRenderer?.contents
            ?: emptyList()
        val browseItems = rawContents.flatMap { content ->
            buildList {
                content.gridRenderer?.let { grid ->
                    add(
                        BrowseResult.Item(
                            title = grid.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text,
                            items = grid.items.mapNotNull { item ->
                                item.musicTwoRowItemRenderer?.let { convertMusicTwoRowItem(it) }
                            }
                        )
                    )
                }
                content.musicCarouselShelfRenderer?.let { shelf ->
                    add(
                        BrowseResult.Item(
                            title = shelf.header?.musicCarouselShelfBasicHeaderRenderer?.title?.runs?.firstOrNull()?.text,
                            items = shelf.contents.mapNotNull { item ->
                                item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                                    ?: item.musicTwoRowItemRenderer?.let { convertMusicTwoRowItem(it) }
                                    ?: item.musicResponsiveListItemRenderer?.let { convertToChartItem(it) }
                            }
                        )
                    )
                }
                content.musicShelfRenderer?.let { shelf ->
                    add(
                        BrowseResult.Item(
                            title = shelf.title?.runs?.firstOrNull()?.text,
                            items = shelf.contents?.mapNotNull { item ->
                                item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                                    ?: item.musicResponsiveListItemRenderer?.let { convertToChartItem(it) }
                            }.orEmpty()
                        )
                    )
                }
                content.itemSectionRenderer?.contents?.forEach { inner ->
                    inner.gridRenderer?.let { grid ->
                        add(
                            BrowseResult.Item(
                                title = grid.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text,
                                items = grid.items.mapNotNull { item ->
                                    item.musicTwoRowItemRenderer?.let { convertMusicTwoRowItem(it) }
                                }
                            )
                        )
                    }
                    inner.musicShelfRenderer?.let { shelf ->
                        add(
                            BrowseResult.Item(
                                title = shelf.title?.runs?.firstOrNull()?.text,
                                items = shelf.contents?.mapNotNull { item ->
                                    item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                                        ?: item.musicResponsiveListItemRenderer?.let { convertToChartItem(it) }
                                }.orEmpty()
                            )
                        )
                    }
                }
            }
        }.filter { it.items.isNotEmpty() }
        val immersiveHeader = response.header?.musicImmersiveHeaderRenderer
        val headerRenderer = response.header?.musicHeaderRenderer
        val detailHeader = response.header?.musicDetailHeaderRenderer

        val headerMenuItems = headerRenderer?.buttons?.firstOrNull()?.menuRenderer?.items.orEmpty() +
            detailHeader?.menu?.menuRenderer?.items.orEmpty()

        val parsedPlayEndpoint = immersiveHeader?.playButton?.buttonRenderer?.navigationEndpoint?.watchEndpoint
            ?: headerRenderer?.buttons?.firstOrNull()?.menuRenderer?.topLevelButtons?.firstOrNull()?.buttonRenderer?.navigationEndpoint?.watchEndpoint
            ?: detailHeader?.menu?.menuRenderer?.topLevelButtons?.firstOrNull()?.buttonRenderer?.navigationEndpoint?.watchEndpoint

        val parsedShuffleEndpoint = immersiveHeader?.playButton?.buttonRenderer?.navigationEndpoint?.watchEndpoint
            ?: headerMenuItems.find {
                it.menuNavigationItemRenderer?.icon?.iconType == "MUSIC_SHUFFLE"
            }?.menuNavigationItemRenderer?.navigationEndpoint?.watchPlaylistEndpoint
            ?: headerMenuItems.find {
                it.menuNavigationItemRenderer?.icon?.iconType == "MUSIC_SHUFFLE"
            }?.menuNavigationItemRenderer?.navigationEndpoint?.watchEndpoint

        val parsedRadioEndpoint = immersiveHeader?.startRadioButton?.buttonRenderer?.navigationEndpoint?.watchEndpoint
            ?: headerMenuItems.find {
                it.menuNavigationItemRenderer?.icon?.iconType == "MIX"
            }?.menuNavigationItemRenderer?.navigationEndpoint?.watchPlaylistEndpoint
            ?: headerMenuItems.find {
                it.menuNavigationItemRenderer?.icon?.iconType == "MIX"
            }?.menuNavigationItemRenderer?.navigationEndpoint?.watchEndpoint

        val coverThumbnail = response.header?.musicImmersiveHeaderRenderer?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
            ?: response.header?.musicVisualHeaderRenderer?.foregroundThumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
            ?: response.header?.musicDetailHeaderRenderer?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
            ?: response.header?.musicEditablePlaylistDetailHeaderRenderer?.header?.musicDetailHeaderRenderer?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
            ?: response.header?.musicEditablePlaylistDetailHeaderRenderer?.header?.musicResponsiveHeaderRenderer?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
            ?: response.header?.musicHeaderRenderer?.thumbnail?.thumbnails?.lastOrNull()?.normalizedUrl
            ?: response.header?.musicHeaderRenderer?.straplineThumbnail?.thumbnails?.lastOrNull()?.normalizedUrl
            ?: browseItems.asSequence()
                .filter { section ->
                    val sTitle = section.title?.lowercase() ?: ""
                    !sTitle.contains("listen again") &&
                    !sTitle.contains("recently played") &&
                    !sTitle.contains("your mix") &&
                    !sTitle.contains("mixed for you") &&
                    !sTitle.contains("favorites") &&
                    !sTitle.contains("from your history")
                }
                .flatMap { it.items.asSequence() }
                .mapNotNull { it.thumbnail }
                .firstOrNull()
            ?: browseItems.asSequence().flatMap { it.items.asSequence() }.mapNotNull { it.thumbnail }.firstOrNull()

        BrowseResult(
            title = response.header?.musicHeaderRenderer?.title?.runs?.firstOrNull()?.text
                ?: immersiveHeader?.title?.runs?.firstOrNull()?.text
                ?: detailHeader?.title?.runs?.firstOrNull()?.text,
            thumbnail = coverThumbnail,
            items = browseItems,
            playEndpoint = parsedPlayEndpoint,
            shuffleEndpoint = parsedShuffleEndpoint,
            radioEndpoint = parsedRadioEndpoint,
        )
    }

    data class MoodsAndGenresSection(
        val title: String,
        val items: List<MoodCategoryItem>
    )

    data class MoodCategoryItem(
        val title: String,
        val stripeColor: Long?,
        val browseId: String,
        val params: String?
    )

    suspend fun moodsAndGenres(): Result<List<MoodsAndGenresSection>> = runCatching {
        val response = innerTube.browse(
            client = WEB_REMIX,
            browseId = "FEmusic_moods_and_genres",
            forceAnonymous = true
        ).body<BrowseResponse>()

        val sections = mutableListOf<MoodsAndGenresSection>()
        val contents = response.contents
            ?.singleColumnBrowseResultsRenderer
            ?.tabs
            ?.firstOrNull()
            ?.tabRenderer
            ?.content
            ?.sectionListRenderer
            ?.contents
            .orEmpty()

        contents.forEach { content ->
            content.gridRenderer?.let { grid ->
                val title = grid.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text ?: return@let
                val items = grid.items.mapNotNull { it.musicNavigationButtonRenderer }.mapNotNull { navBtn ->
                    val itemTitle = navBtn.buttonText.runs?.firstOrNull()?.text?.trim() ?: return@mapNotNull null
                    val endpoint = navBtn.clickCommand.browseEndpoint ?: return@mapNotNull null
                    MoodCategoryItem(
                        title = itemTitle,
                        stripeColor = navBtn.solid?.leftStripeColor,
                        browseId = endpoint.browseId,
                        params = endpoint.params
                    )
                }
                if (items.isNotEmpty()) {
                    sections.add(MoodsAndGenresSection(title, items))
                }
            }
        }
        sections
    }

    suspend fun library(browseId: String, tabIndex: Int = 0) = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val response = innerTube.browse(
            client = WEB_REMIX,
            browseId = browseId,
            setLogin = true
        ).body<BrowseResponse>()

        val tabs = response.contents?.singleColumnBrowseResultsRenderer?.tabs

        val sectionContents = if (tabs != null && tabIndex >= 0 && tabIndex < tabs.size) {
            tabs[tabIndex].tabRenderer.content?.sectionListRenderer?.contents.orEmpty()
        } else {
            emptyList()
        }

        val grid = sectionContents.firstNotNullOfOrNull { it.gridRenderer }
        val shelf = sectionContents.firstNotNullOfOrNull { it.musicShelfRenderer }

        when {
            grid != null -> {
                LibraryPage(
                    items = grid.items.orEmpty()
                        .mapNotNull(GridRenderer.Item::musicTwoRowItemRenderer)
                        .mapNotNull { LibraryPage.fromMusicTwoRowItemRenderer(it) },
                    continuation = grid.continuations?.getContinuation()
                )
            }

            shelf?.contents != null -> {
                LibraryPage(
                    items = shelf.contents.mapNotNull { item ->
                        item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                            ?: item.musicResponsiveListItemRenderer?.let { LibraryPage.fromMusicResponsiveListItemRenderer(it) }
                    },
                    continuation = shelf.continuations?.getContinuation() ?: shelf.contents.getContinuation()
                )
            }

            else -> {
                LibraryPage(
                    items = emptyList(),
                    continuation = null
                )
            }
        }
    }

    suspend fun libraryContinuation(continuation: String) = runCatching {
        restoreAccountAuthSnapshotIfNeeded()
        val response = innerTube.browse(
            client = WEB_REMIX,
            continuation = continuation,
            setLogin = true
        ).body<BrowseResponse>()

        val contents = response.continuationContents

        when {
            contents?.gridContinuation != null -> {
                val items = contents.gridContinuation.items
                    .mapNotNull(GridRenderer.Item::musicTwoRowItemRenderer)
                    .mapNotNull { LibraryPage.fromMusicTwoRowItemRenderer(it) }
                LibraryContinuationPage(
                    items = items,
                    continuation = if (items.isEmpty()) null else contents.gridContinuation.continuations?.getContinuation()
                )
            }

            contents?.musicShelfContinuation?.contents != null -> {
                val items = contents.musicShelfContinuation.contents.mapNotNull { item ->
                    item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                        ?: item.musicResponsiveListItemRenderer?.let { LibraryPage.fromMusicResponsiveListItemRenderer(it) }
                }
                LibraryContinuationPage(
                    items = items,
                    continuation = if (items.isEmpty()) null else (
                        contents.musicShelfContinuation.continuations?.getContinuation()
                            ?: contents.musicShelfContinuation.contents.getContinuation()
                        )
                )
            }

            contents?.sectionListContinuation != null -> {
                val items = contents.sectionListContinuation.contents
                    .flatMap { sec ->
                        sec.gridRenderer?.items?.mapNotNull(GridRenderer.Item::musicTwoRowItemRenderer)
                            ?.mapNotNull { LibraryPage.fromMusicTwoRowItemRenderer(it) }
                            ?: sec.musicShelfRenderer?.contents?.mapNotNull { item ->
                                item.musicMultiRowListItemRenderer?.let { convertMultiRowPodcastItem(it) }
                                    ?: item.musicResponsiveListItemRenderer?.let { LibraryPage.fromMusicResponsiveListItemRenderer(it) }
                            }
                            ?: emptyList()
                    }
                LibraryContinuationPage(
                    items = items,
                    continuation = if (items.isEmpty()) null else contents.sectionListContinuation.continuations?.getContinuation()
                )
            }

            else -> {
                LibraryContinuationPage(
                    items = emptyList(),
                    continuation = null
                )
            }
        }
    }

    suspend fun libraryRecentActivity(): Result<LibraryPage> = runCatching {
        val continuation = LibraryFilter.FILTER_RECENT_ACTIVITY.value

        val response = innerTube.browse(
            client = WEB_REMIX,
            continuation = continuation,
            setLogin = true
        ).body<BrowseResponse>()

        val gridItems = response.continuationContents?.sectionListContinuation?.contents?.firstOrNull()
            ?.gridRenderer?.items
        
        if (gridItems == null) {
            return@runCatching LibraryPage(
                items = emptyList(),
                continuation = null
            )
        }
        
        val items = gridItems.mapNotNull {
            it.musicTwoRowItemRenderer?.let { renderer ->
                LibraryPage.fromMusicTwoRowItemRenderer(renderer)
            }
        }.toMutableList()

        /*
         * We need to fetch the artist page when accessing the library because it allows to have
         * a proper playEndpoint, which is needed to correctly report the playing indicator in
         * the home page.
         *
         * Despite this, we need to use the old thumbnail because it's the proper format for a
         * square picture, which is what we need.
         */
        items.forEachIndexed { index, item ->
            if (item is ArtistItem) {
                artist(item.id).getOrNull()?.artist?.let { fetchedArtist ->
                    items[index] = fetchedArtist.copy(thumbnail = item.thumbnail)
                }
            }
        }

        LibraryPage(
            items = items,
            continuation = null
        )
    }

    suspend fun getChartsPage(countryCode: String? = null, continuation: String? = null): Result<ChartsPage> = runCatching {
        val effectiveRegion = countryCode?.takeIf { it.isNotBlank() } ?: "ZZ"
        val chartLocale = innerTube.locale.copy(gl = countryCode?.takeIf { it.isNotBlank() })
        try {
            val chartFormData = saurav.shru.pixelmusic.innertube.models.body.BrowseBody.FormData(
                selectedValues = listOf(effectiveRegion)
            )
            var response = innerTube.browse(
                client = WEB_REMIX,
                browseId = "FEmusic_charts",
                params = null,
                continuation = continuation,
                formData = chartFormData,
                forceAnonymous = true,
                localeOverride = chartLocale
            ).body<BrowseResponse>()

            var sections = parseChartsSections(response).toMutableList()
            if (sections.isEmpty() && continuation == null) {
                response = innerTube.browse(
                    client = WEB_REMIX,
                    browseId = "FEmusic_charts",
                    params = "ggMGCgQIgAQ=",
                    continuation = null,
                    formData = chartFormData,
                    forceAnonymous = true,
                    localeOverride = chartLocale
                ).body<BrowseResponse>()
                sections = parseChartsSections(response).toMutableList()
            }

            // YouTube Music FEmusic_charts often groups Top 100 / Daily Top songs inside a chart playlist shelf
            // rather than returning inline SongItems. Hydrate the primary chart playlist so Top Songs always appear!
            val hasSongSection = sections.any { sec -> sec.items.any { it is SongItem } }
            if (!hasSongSection && continuation == null) {
                val allPlaylists = sections.flatMap { it.items }.filterIsInstance<PlaylistItem>()
                val primaryChartPlaylist = allPlaylists.firstOrNull {
                    it.title.contains("Top 100", ignoreCase = true) && !it.title.contains("Video", ignoreCase = true)
                } ?: allPlaylists.firstOrNull {
                    it.title.contains("Top", ignoreCase = true) || it.title.contains("Trending", ignoreCase = true)
                } ?: allPlaylists.firstOrNull()

                if (primaryChartPlaylist != null) {
                    val chartPlaylistPage = runCatching { playlist(primaryChartPlaylist.id).getOrNull() }.getOrNull()
                    val chartSongs = chartPlaylistPage?.songs.orEmpty()
                    if (chartSongs.isNotEmpty()) {
                        sections.add(
                            0,
                            ChartsPage.ChartSection(
                                title = primaryChartPlaylist.title.ifBlank { "Top Songs" },
                                items = chartSongs.take(30),
                                chartType = ChartsPage.ChartType.TOP
                            )
                        )
                    }
                }
            }

            ChartsPage(
                sections = sections,
                continuation = response.continuationContents?.sectionListContinuation?.continuations?.getContinuation()
            )
        } catch (e: Exception) {
            android.util.Log.e("YouTube", "Error fetching charts page", e)
            throw e
        }
    }

    private fun parseChartsSections(response: BrowseResponse): List<ChartsPage.ChartSection> {
        val sections = mutableListOf<ChartsPage.ChartSection>()
        val contents = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
            ?.tabRenderer?.content?.sectionListRenderer?.contents
            .orEmpty()

        contents.forEach { content ->
            content.musicCarouselShelfRenderer?.let { renderer ->
                val title = renderer.header?.musicCarouselShelfBasicHeaderRenderer?.title?.runs?.firstOrNull()?.text
                    ?: return@forEach
                val items = renderer.contents.mapNotNull { item ->
                    when {
                        item.musicResponsiveListItemRenderer != null -> 
                            convertToChartItem(item.musicResponsiveListItemRenderer)
                        item.musicTwoRowItemRenderer != null -> 
                            convertMusicTwoRowItem(item.musicTwoRowItemRenderer)
                        else -> null
                    }
                }
                if (items.isNotEmpty()) {
                    sections.add(
                        ChartsPage.ChartSection(
                            title = title,
                            items = items,
                            chartType = determineChartType(title)
                        )
                    )
                }
            }
            content.gridRenderer?.let { renderer ->
                val title = renderer.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text
                    ?: return@let
                val items = renderer.items.mapNotNull { item ->
                    item.musicTwoRowItemRenderer?.let { renderer ->
                        convertMusicTwoRowItem(renderer)
                    }
                }
                if (items.isNotEmpty()) {
                    sections.add(
                        ChartsPage.ChartSection(
                            title = title,
                            items = items,
                            chartType = ChartsPage.ChartType.NEW_RELEASES
                        )
                    )
                }
            }
            content.musicShelfRenderer?.let { renderer ->
                val title = renderer.title?.runs?.firstOrNull()?.text ?: "Top Songs"
                val items = renderer.contents?.mapNotNull { item ->
                    item.musicResponsiveListItemRenderer?.let { convertToChartItem(it) }
                }.orEmpty()
                if (items.isNotEmpty()) {
                    sections.add(
                        ChartsPage.ChartSection(
                            title = title,
                            items = items,
                            chartType = ChartsPage.ChartType.TOP
                        )
                    )
                }
            }
        }
        return sections
    }

    private fun determineChartType(title: String): ChartsPage.ChartType {
        return when {
            title.contains("Trending", ignoreCase = true) -> ChartsPage.ChartType.TRENDING
            title.contains("Top", ignoreCase = true) -> ChartsPage.ChartType.TOP
            else -> ChartsPage.ChartType.GENRE
        }
    }

    private fun convertToChartItem(renderer: MusicResponsiveListItemRenderer): YTItem? {
        return try {
            val flexSize = renderer.flexColumns.size
            if (flexSize < 1) return null

            val firstColumn = renderer.flexColumns.getOrNull(0)
                ?.musicResponsiveListItemFlexColumnRenderer
                ?.text ?: return null

            val secondColumn = renderer.flexColumns.getOrNull(1)
                ?.musicResponsiveListItemFlexColumnRenderer
                ?.text

            val titleRun = firstColumn.runs?.firstOrNull() ?: return null
            val title = titleRun.text.takeIf { it.isNotBlank() } ?: return null
            val thumbnailUrl = renderer.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl() ?: ""

            // Handle Top Artists shelf in FEmusic_charts (where items have a channel browseId instead of videoId)
            val browseId = renderer.navigationEndpoint?.browseEndpoint?.browseId
                ?: titleRun.navigationEndpoint?.browseEndpoint?.browseId
            if (browseId != null && (renderer.isArtist || browseId.startsWith("UC"))) {
                return ArtistItem(
                    id = browseId,
                    title = title,
                    thumbnail = thumbnailUrl,
                    shuffleEndpoint = null,
                    radioEndpoint = null
                )
            }

            // Try primary videoId, fall back to navigationEndpoint on the title run or overlay
            val videoId = renderer.playlistItemData?.videoId
                ?: renderer.navigationEndpoint?.watchEndpoint?.videoId
                ?: renderer.flexColumns.getOrNull(0)
                    ?.musicResponsiveListItemFlexColumnRenderer
                    ?.text?.runs?.firstOrNull()
                    ?.navigationEndpoint?.watchEndpoint?.videoId
                ?: renderer.overlay?.musicItemThumbnailOverlayRenderer
                    ?.content?.musicPlayButtonRenderer
                    ?.playNavigationEndpoint?.watchEndpoint?.videoId
            if (videoId.isNullOrBlank()) return null

            val artistRuns = secondColumn?.runs?.splitBySeparator()?.firstOrNull() ?: secondColumn?.runs.orEmpty()
            val artists = artistRuns.filter { it.text.trim() !in listOf(",", "&", "•", "·", "") }.mapNotNull { run ->
                run.text.trim().takeIf { it.isNotBlank() }?.let { name ->
                    Artist(
                        name = name,
                        id = run.navigationEndpoint?.browseEndpoint?.browseId
                    )
                }
            }

            val thirdColumn = if (flexSize >= 3) {
                renderer.flexColumns.getOrNull(2)
                    ?.musicResponsiveListItemFlexColumnRenderer
                    ?.text
            } else null

            SongItem(
                id = videoId,
                title = title,
                artists = artists,
                thumbnail = renderer.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl() ?: "",
                explicit = renderer.badges?.any {
                    it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE"
                } == true,
                chartPosition = thirdColumn?.runs?.firstOrNull()?.text?.toIntOrNull(),
                chartChange = thirdColumn?.runs?.getOrNull(1)?.text
            )
        } catch (e: Exception) {
            android.util.Log.e("YouTube", "Error converting chart item", e)
            null
        }
    }

    private fun convertMusicTwoRowItem(renderer: MusicTwoRowItemRenderer): YTItem? {
        return try {
            val title = renderer.title.runs?.firstOrNull()?.text ?: return null
            val thumbnail = renderer.thumbnailRenderer.musicThumbnailRenderer?.getThumbnailUrl() ?: ""
            when {
                renderer.isSong || renderer.navigationEndpoint.browseEndpoint?.browseId?.startsWith("MPED") == true -> {
                    val videoId = renderer.navigationEndpoint.watchEndpoint?.videoId
                        ?: renderer.thumbnailOverlay?.musicItemThumbnailOverlayRenderer?.content
                            ?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint?.videoId
                        ?: renderer.navigationEndpoint.browseEndpoint?.browseId?.removePrefix("MPED")?.takeIf { it.isNotBlank() }
                        ?: return null
                    val subtitleRuns = renderer.subtitle?.runs
                    val linkedArtists = subtitleRuns?.mapNotNull {
                        it.navigationEndpoint?.browseEndpoint?.browseId?.let { id ->
                            Artist(name = it.text, id = id)
                        }
                    }.orEmpty()
                    val fullSubtitle = subtitleRuns?.joinToString("") { it.text }?.trim().orEmpty()
                    val artists = when {
                        linkedArtists.isNotEmpty() -> linkedArtists
                        fullSubtitle.isNotBlank() -> listOf(Artist(name = fullSubtitle, id = null))
                        else -> emptyList()
                    }
                    SongItem(
                        id = videoId,
                        title = title,
                        artists = artists,
                        thumbnail = thumbnail,
                        explicit = renderer.subtitleBadges?.any {
                            it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE"
                        } == true
                    )
                }
                renderer.isAlbum -> {
                    val browseId = renderer.navigationEndpoint.browseEndpoint?.browseId ?: return null
                    val playlistId = renderer.thumbnailOverlay?.musicItemThumbnailOverlayRenderer?.content
                        ?.musicPlayButtonRenderer?.playNavigationEndpoint
                        ?.watchPlaylistEndpoint?.playlistId ?: ""
                    val subtitleRuns = renderer.subtitle?.runs
                    val artists = subtitleRuns?.oddElements()?.drop(1)?.mapNotNull {
                        it.navigationEndpoint?.browseEndpoint?.browseId?.let { id ->
                            Artist(name = it.text, id = id)
                        }
                    }
                    val year = subtitleRuns?.lastOrNull()?.text?.toIntOrNull()
                    AlbumItem(
                        browseId = browseId,
                        playlistId = playlistId,
                        title = title,
                        artists = artists,
                        year = year,
                        thumbnail = thumbnail,
                        explicit = renderer.subtitleBadges?.any {
                            it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE"
                        } == true
                    )
                }
                renderer.isPlaylist || renderer.navigationEndpoint.browseEndpoint?.browseId?.let {
                    it.startsWith("VL") || it.startsWith("PL") || it.startsWith("RD") || it.startsWith("MPSP")
                } == true -> {
                    val rawId = renderer.navigationEndpoint.browseEndpoint?.browseId ?: return null
                    val playlistId = if (rawId.startsWith("VL")) rawId.removePrefix("VL") else rawId
                    val authorRun = renderer.subtitle?.runs?.firstOrNull()
                    val authorName = authorRun?.text
                    val authorId = authorRun?.navigationEndpoint?.browseEndpoint?.browseId
                    val playEndpoint = renderer.thumbnailOverlay?.musicItemThumbnailOverlayRenderer?.content
                        ?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchPlaylistEndpoint
                    PlaylistItem(
                        id = playlistId,
                        title = title,
                        author = authorName?.let { Artist(name = it, id = authorId) },
                        songCountText = renderer.subtitle?.runs?.lastOrNull()?.text,
                        thumbnail = thumbnail,
                        playEndpoint = playEndpoint,
                        shuffleEndpoint = null,
                        radioEndpoint = null
                    )
                }
                renderer.isArtist || renderer.navigationEndpoint.browseEndpoint?.browseId?.startsWith("UC") == true -> {
                    val browseId = renderer.navigationEndpoint.browseEndpoint?.browseId ?: return null
                    ArtistItem(
                        id = browseId,
                        title = title,
                        thumbnail = thumbnail,
                        shuffleEndpoint = null,
                        radioEndpoint = null
                    )
                }
                else -> RelatedPage.fromMusicTwoRowItemRenderer(renderer)
            }
        } catch (e: Exception) {
            android.util.Log.e("YouTube", "Error converting music two row item", e)
            null
        }
    }

    suspend fun musicHistory() = runCatching {
        val response = innerTube.browse(
            client = WEB_REMIX,
            browseId = "FEmusic_history",
            setLogin = true
        ).body<BrowseResponse>()

        HistoryPage(
            sections = response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()
                ?.tabRenderer?.content?.sectionListRenderer?.contents
                ?.mapNotNull {
                    it.musicShelfRenderer?.let { musicShelfRenderer ->
                        HistoryPage.fromMusicShelfRenderer(musicShelfRenderer)
                    }
                }
        )
    }

    suspend fun likeVideo(videoId: String, like: Boolean) = runCatching {
        if (like)
            innerTube.likeVideo(WEB_REMIX, videoId)
        else
            innerTube.unlikeVideo(WEB_REMIX, videoId)
    }

    suspend fun feedback(feedbackTokens: List<String>): Result<Unit> = runCatching {
        if (feedbackTokens.isNotEmpty()) {
            innerTube.feedback(WEB_REMIX, feedbackTokens)
        }
    }

    suspend fun likePlaylist(playlistId: String, like: Boolean) = runCatching {
        if (like)
            innerTube.likePlaylist(WEB_REMIX, playlistId)
        else
            innerTube.unlikePlaylist(WEB_REMIX, playlistId)
    }

    suspend fun subscribeChannel(channelId: String, subscribe: Boolean): Result<Unit> = runCatching {
        if (subscribe) {
            innerTube.subscribeChannel(WEB_REMIX, channelId)
        } else {
            innerTube.unsubscribeChannel(WEB_REMIX, channelId)
        }
        return@runCatching
    }

    suspend fun getChannelId(browseId: String): String {
        artist(browseId).onSuccess {
            return it.artist.channelId ?: ""
        }
        return ""
    }

    suspend fun addToPlaylist(playlistId: String, videoId: String) = runCatching {
        innerTube
            .addToPlaylist(WEB_REMIX, playlistId, videoId)
            .body<AddItemYouTubePlaylistResponse>()
            .playlistEditResults
            .firstOrNull()
            ?.playlistEditVideoAddedResultData
            ?.setVideoId
    }

    suspend fun addPlaylistToPlaylist(playlistId: String, addPlaylistId: String) = runCatching {
        innerTube.addPlaylistToPlaylist(WEB_REMIX, playlistId, addPlaylistId)
    }

    suspend fun playlistEntrySetVideoIds(playlistId: String, videoId: String) = runCatching {
        val setVideoIds = mutableListOf<String>()

        fun collectSetVideoIds(songs: List<SongItem>) {
            setVideoIds += songs
                .asSequence()
                .filter { song -> song.id == videoId }
                .mapNotNull(SongItem::setVideoId)
                .toList()
        }

        val playlistPage = playlist(playlistId).getOrThrow()
        collectSetVideoIds(playlistPage.songs)

        var continuation = playlistPage.songsContinuation?.takeUnless(String::isBlank)
            ?: playlistPage.continuation?.takeUnless(String::isBlank)
        while (continuation != null) {
            val continuationPage = playlistContinuation(continuation).getOrThrow()
            collectSetVideoIds(continuationPage.songs)
            continuation = continuationPage.continuation?.takeUnless(String::isBlank)
        }

        setVideoIds.distinct()
    }

    suspend fun removeFromPlaylist(playlistId: String, videoId: String, setVideoId: String) = runCatching {
        innerTube.removeFromPlaylist(WEB_REMIX, playlistId, videoId, setVideoId)
    }

    suspend fun moveSongPlaylist(
        playlistId: String,
        setVideoId: String,
        successorSetVideoId: String? = null,
        predecessorSetVideoId: String? = null,
    ) = runCatching {
        innerTube.moveSongPlaylist(WEB_REMIX, playlistId, setVideoId, successorSetVideoId, predecessorSetVideoId)
    }

    suspend fun createPlaylist(title: String, videoIds: List<String>? = null) = runCatching {
        innerTube.createPlaylist(WEB_REMIX, title, videoIds).body<CreatePlaylistResponse>().playlistId
    }

    suspend fun renamePlaylist(playlistId: String, name: String) = runCatching {
        innerTube.renamePlaylist(WEB_REMIX, playlistId, name)
    }

    suspend fun deletePlaylist(playlistId: String) = runCatching {
        innerTube.deletePlaylist(WEB_REMIX, playlistId)
    }

    suspend fun player(
        videoId: String,
        playlistId: String? = null,
        client: YouTubeClient,
        signatureTimestamp: Int? = null,
        poToken: String? = null,
        cpn: String? = null,
        setLogin: Boolean = true,
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ): Result<PlayerResponse> = runCatching {
        val resolvedPoToken = resolvePlayerPoToken(client, poToken, authState)
        innerTube.player(
            client = client,
            videoId = videoId,
            playlistId = playlistId,
            signatureTimestamp = signatureTimestamp,
            poToken = resolvedPoToken,
            cpn = cpn,
            setLogin = setLogin,
            authState = authState,
        ).body<PlayerResponse>()
    }

    fun generateCpn(): String = (1..16).map {
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"[Random.Default.nextInt(0, 64)]
    }.joinToString("")

    fun newPlaybackNonce(): String = generateCpn()

    @Volatile
    private var cachedSignatureTimestamp: Int? = null
    @Volatile
    private var cachedSignatureTimestampAtMs: Long = 0L
    private const val SIGNATURE_TIMESTAMP_TTL_MS = 6L * 60L * 60L * 1000L
    private const val OFFERED_TRACKING_TTL_MS = 15L * 60L * 1000L
    private val STS_JSON_REGEX = Regex(""""(?:STS|sts)"\s*:\s*(\d+)""")
    private val JS_URL_REGEX = Regex(""""jsUrl"\s*:\s*"([^"]+)"""")
    private val BASE_JS_STS_REGEX = Regex("""signatureTimestamp\s*:\s*(\d+)""")
    private val offeredPlaybackTracking =
        java.util.concurrent.ConcurrentHashMap<String, Pair<PlayerResponse.PlaybackTracking, Long>>()

    fun offerPlaybackTracking(videoId: String, tracking: PlayerResponse.PlaybackTracking?) {
        if (videoId.isBlank() || tracking == null) return
        if (tracking.videostatsPlaybackUrl?.baseUrl == null && tracking.videostatsWatchtimeUrl?.baseUrl == null) return
        val now = System.currentTimeMillis()
        offeredPlaybackTracking.entries.removeIf { now - it.value.second > OFFERED_TRACKING_TTL_MS }
        offeredPlaybackTracking[videoId] = tracking to now
    }

    private suspend fun getSignatureTimestamp(videoId: String): Int? {
        val now = System.currentTimeMillis()
        val cached = cachedSignatureTimestamp
        if (cached != null && now - cachedSignatureTimestampAtMs < SIGNATURE_TIMESTAMP_TTL_MS) {
            return cached
        }
        // 1. Fast path: read latest sts from InnerTubeXPlayer's local player_configs.json cache
        com.saurav.pixelmusic.utils.InnerTubeXPlayer.getCachedSignatureTimestamp()?.let { sts ->
            cachedSignatureTimestamp = sts
            cachedSignatureTimestampAtMs = now
            return sts
        }
        // 2. Remote player_configs.json (maintained by Zemer/InnerTubeX)
        runCatching {
            val json = innerTube.getPlayerConfigsJson().bodyAsText()
            STS_JSON_REGEX.findAll(json)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .maxOrNull()
        }.getOrNull()?.let { sts ->
            cachedSignatureTimestamp = sts
            cachedSignatureTimestampAtMs = now
            return sts
        }
        // 3. Fallback: follow jsUrl from embed page to base.js and parse signatureTimestamp
        return runCatching {
            val html = innerTube.getEmbedPageHtml(videoId).bodyAsText()
            val direct = STS_JSON_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (direct != null) {
                cachedSignatureTimestamp = direct
                cachedSignatureTimestampAtMs = now
                return@runCatching direct
            }
            val jsPath = JS_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?.replace("\\/", "/")
                ?: return@runCatching null
            val jsUrl = if (jsPath.startsWith("http")) jsPath else "https://www.youtube.com$jsPath"
            val js = innerTube.getPlainText(jsUrl).bodyAsText()
            BASE_JS_STS_REGEX.find(js)?.groupValues?.getOrNull(1)?.toIntOrNull()?.also { sts ->
                cachedSignatureTimestamp = sts
                cachedSignatureTimestampAtMs = now
            }
        }.getOrNull()
    }

    suspend fun playbackTrackingFor(
        videoId: String,
        playlistId: String? = null,
        authState: PlaybackAuthState = accountAuthSnapshot.takeIf { !it.cookie.isNullOrBlank() } ?: currentPlaybackAuthState(),
    ): PlayerResponse.PlaybackTracking? {
        if (authState.cookie.isNullOrBlank()) {
            com.saurav.pixelmusic.data.remote.youtube.UmihiHelper.printe("YtHistory: trackingFor($videoId) skipped — empty login cookie")
            return null
        }
        val offered = offeredPlaybackTracking.remove(videoId)
        if (offered != null && System.currentTimeMillis() - offered.second <= OFFERED_TRACKING_TTL_MS) {
            com.saurav.pixelmusic.data.remote.youtube.UmihiHelper.printd(
                "YtHistory: using offered authenticated playbackTracking for $videoId"
            )
            return offered.first
        }
        val cleanAuthState = authState.normalized().copy(webClientPoTokenEnabled = false)
        val realPoToken = com.saurav.pixelmusic.utils.InnerTubeXPlayer.getWebPlayerPoToken(
            videoId = videoId,
            sessionId = cleanAuthState.visitorData,
        )
        val sts = getSignatureTimestamp(videoId)

        val candidates: List<Triple<YouTubeClient, String?, Int?>> = listOf(
            Triple(WEB_REMIX, realPoToken, sts),
            Triple(YouTubeClient.WEB_CREATOR, realPoToken, sts),
            Triple(YouTubeClient.TVHTML5, realPoToken, sts),
        )

        for ((client, candidatePoToken, candidateSts) in candidates) {
            val tracking = runCatching {
                val response = innerTube.player(
                    client = client,
                    videoId = videoId,
                    playlistId = playlistId,
                    signatureTimestamp = candidateSts,
                    poToken = candidatePoToken,
                    cpn = null,
                    setLogin = true,
                    authState = cleanAuthState,
                ).body<PlaybackTrackingPlayerResponse>()

                val ytLi = response.responseContext?.serviceTrackingParams
                    ?.flatMap { it.params }
                    ?.firstOrNull { it.key == "yt_li" }
                    ?.value
                val status = response.playabilityStatus?.status
                val reason = response.playabilityStatus?.reason
                val candidateTracking = response.playbackTracking
                val hasPlay = candidateTracking?.videostatsPlaybackUrl?.baseUrl != null
                val hasWatch = candidateTracking?.videostatsWatchtimeUrl?.baseUrl != null
                com.saurav.pixelmusic.data.remote.youtube.UmihiHelper.printd(
                    "YtHistory: player($videoId, client=${client.clientName}, pot=${candidatePoToken != null}, sts=$candidateSts) " +
                        "status=$status yt_li=${ytLi ?: "?"} pageId=${cleanAuthState.delegatedPageId ?: "none"} " +
                        "hasPlay=$hasPlay hasWatch=$hasWatch"
                )
                if (ytLi == "0") {
                    com.saurav.pixelmusic.data.remote.youtube.UmihiHelper.printe(
                        "YtHistory: player($videoId, client=${client.clientName}) returned yt_li=0 (unauthenticated session)"
                    )
                    return@runCatching null
                }
                if (!hasPlay && !hasWatch) {
                    com.saurav.pixelmusic.data.remote.youtube.UmihiHelper.printe(
                        "YtHistory: player($videoId, client=${client.clientName}) returned null tracking URLs (status=$status, reason=$reason)"
                    )
                    if (reason?.contains("reloaded", ignoreCase = true) == true) {
                        cachedSignatureTimestamp = null
                    }
                    return@runCatching null
                }
                candidateTracking
            }.onFailure { err ->
                com.saurav.pixelmusic.data.remote.youtube.UmihiHelper.printe(
                    "YtHistory: player($videoId, client=${client.clientName}) failed (${err::class.simpleName}): ${err.message}"
                )
            }.getOrNull()

            if (tracking != null) {
                return tracking
            }
        }
        return null
    }

    /**
     * Fetches the authenticated `responseContext.visitorData` and `datasyncId` (if exposed)
     * from `account/account_menu` so existing signed-in installs recover valid session metadata
     * without requiring a fresh WebView login.
     */
    private val accountMenuJson = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    suspend fun fetchAuthenticatedSessionMetadata(
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ): Pair<String?, String?> = runCatching {
        if (authState.cookie.isNullOrBlank()) return@runCatching null to null
        val prev = currentPlaybackAuthState()
        val switched = prev != authState
        if (switched) {
            this.authState = authState
        }
        try {
            val raw = innerTube.accountMenu(WEB_REMIX).bodyAsText()
            val response = accountMenuJson.decodeFromString<AccountMenuResponse>(raw)
            val visitor = response.responseContext?.visitorData?.takeIf { it.isNotBlank() }
            val datasyncMatch = Regex("\"datasyncId\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.getOrNull(1)
            visitor to datasyncMatch?.takeIf { it.isNotBlank() }
        } finally {
            if (switched) {
                this.authState = prev
            }
        }
    }.getOrDefault(null to null)

    suspend fun registerPlayback(
        playlistId: String? = null,
        playbackTracking: String,
        cpn: String? = generateCpn(),
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ) = runCatching {
        val playbackUrl = playbackTracking.replace(
            "https://s.youtube.com",
            "https://music.youtube.com",
        )
        innerTube.registerPlayback(
            url = playbackUrl,
            playlistId = playlistId,
            cpn = cpn,
            poToken = null,
            authState = authState,
        )
    }

    suspend fun reportWatchtime(
        watchtimeTracking: String,
        cpn: String? = null,
        customParams: Map<String, String>,
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ) = runCatching {
        val watchtimeUrl = watchtimeTracking.replace(
            "https://s.youtube.com",
            "https://music.youtube.com",
        )
        innerTube.reportWatchtime(
            url = watchtimeUrl,
            cpn = cpn,
            customParams = customParams,
            poToken = null,
            authState = authState,
        )
    }

    suspend fun registerWatchtime(
        playlistId: String? = null,
        watchtimeTracking: String,
        cpn: String? = generateCpn(),
        st: String,
        et: String,
        cmt: String,
        durationSec: Float,
        state: String = "playing",
        isFinal: Boolean = false,
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ) = runCatching {
        val watchtimeUrl = watchtimeTracking.replace(
            "https://s.youtube.com",
            "https://music.youtube.com",
        )
        innerTube.registerWatchtime(
            url = watchtimeUrl,
            cpn = cpn,
            playlistId = playlistId,
            st = st,
            et = et,
            cmt = cmt,
            durationSec = durationSec,
            state = state,
            isFinal = isFinal,
            poToken = null,
            authState = authState,
        )
    }

    suspend fun atr(
        atrTracking: String,
        cpn: String? = null,
        playlistId: String? = null,
        authState: PlaybackAuthState = currentPlaybackAuthState(),
    ) = runCatching {
        innerTube.atr(
            url = atrTracking,
            cpn = cpn,
            playlistId = playlistId,
            poToken = null,
            authState = authState,
        )
    }

    suspend fun next(
        endpoint: WatchEndpoint,
        continuation: String? = null,
        followAutomixPreview: Boolean = true,
    ): Result<NextResult> = runCatching {
        val response = innerTube.next(
            WEB_REMIX,
            endpoint.videoId,
            endpoint.playlistId,
            endpoint.playlistSetVideoId,
            endpoint.index,
            endpoint.params,
            continuation).body<NextResponse>()
        val playlistPanelRenderer = response.continuationContents?.playlistPanelContinuation
            ?: response.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer
                ?.watchNextTabbedResultsRenderer?.tabs?.getOrNull(0)?.tabRenderer?.content?.musicQueueRenderer
                ?.content?.playlistPanelRenderer!!
        val title = response.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer
            ?.watchNextTabbedResultsRenderer?.tabs?.getOrNull(0)?.tabRenderer?.content?.musicQueueRenderer
            ?.header?.musicQueueHeaderRenderer?.subtitle?.runs?.firstOrNull()?.text
        val items = playlistPanelRenderer.contents.mapNotNull { content ->
            content.playlistPanelVideoRenderer
                ?.let(NextPage::fromPlaylistPanelVideoRenderer)
                ?.let { it to content.playlistPanelVideoRenderer.selected }
        }
        val songs = items.map { it.first }
        val currentIndex = items.indexOfFirst { it.second }.takeIf { it != -1 }

        if (followAutomixPreview) {
            // Keep automix opt-in so ordered playlist queues can page through their own continuation first.
            playlistPanelRenderer.contents.lastOrNull()?.automixPreviewVideoRenderer?.content?.automixPlaylistVideoRenderer?.navigationEndpoint?.watchPlaylistEndpoint?.let { watchPlaylistEndpoint ->
                val watchTabs = response.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer?.watchNextTabbedResultsRenderer?.tabs.orEmpty()
                val lyricsEp = watchTabs.find {
                    val tabTitle = it.tabRenderer.title?.lowercase().orEmpty()
                    val tabBrowseId = it.tabRenderer.endpoint?.browseEndpoint?.browseId.orEmpty()
                    tabTitle.contains("lyric") || tabBrowseId.startsWith("FEmusic_lyrics")
                }?.tabRenderer?.endpoint?.browseEndpoint ?: watchTabs.getOrNull(1)?.tabRenderer?.endpoint?.browseEndpoint

                val relatedEp = watchTabs.find {
                    val tabTitle = it.tabRenderer.title?.lowercase().orEmpty()
                    val tabBrowseId = it.tabRenderer.endpoint?.browseEndpoint?.browseId.orEmpty()
                    tabTitle.contains("related") || tabBrowseId.startsWith("FEmusic_related")
                }?.tabRenderer?.endpoint?.browseEndpoint ?: watchTabs.getOrNull(2)?.tabRenderer?.endpoint?.browseEndpoint

                return@runCatching next(watchPlaylistEndpoint).getOrThrow().let { result ->
                    result.copy(
                        title = title,
                        items = songs + result.items,
                        lyricsEndpoint = lyricsEp,
                        relatedEndpoint = relatedEp,
                        currentIndex = currentIndex,
                        endpoint = watchPlaylistEndpoint
                    )
                }
            }
        }
        val watchTabs = response.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer?.watchNextTabbedResultsRenderer?.tabs.orEmpty()
        val lyricsEp = watchTabs.find {
            val tabTitle = it.tabRenderer.title?.lowercase().orEmpty()
            val tabBrowseId = it.tabRenderer.endpoint?.browseEndpoint?.browseId.orEmpty()
            tabTitle.contains("lyric") || tabBrowseId.startsWith("FEmusic_lyrics")
        }?.tabRenderer?.endpoint?.browseEndpoint ?: watchTabs.getOrNull(1)?.tabRenderer?.endpoint?.browseEndpoint

        val relatedEp = watchTabs.find {
            val tabTitle = it.tabRenderer.title?.lowercase().orEmpty()
            val tabBrowseId = it.tabRenderer.endpoint?.browseEndpoint?.browseId.orEmpty()
            tabTitle.contains("related") || tabBrowseId.startsWith("FEmusic_related")
        }?.tabRenderer?.endpoint?.browseEndpoint ?: watchTabs.getOrNull(2)?.tabRenderer?.endpoint?.browseEndpoint

        NextResult(
            title = title,
            items = songs,
            currentIndex = currentIndex,
            lyricsEndpoint = lyricsEp,
            relatedEndpoint = relatedEp,
            continuation = playlistPanelRenderer.continuations?.getContinuation(),
            endpoint = endpoint
        )
    }

    suspend fun lyrics(endpoint: BrowseEndpoint): Result<String?> = runCatching {
        val response = innerTube.browse(WEB_REMIX, endpoint.browseId, endpoint.params).body<BrowseResponse>()
        val sectionList = response.contents?.sectionListRenderer
            ?: response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer
            ?: response.contents?.twoColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer

        sectionList?.contents?.firstNotNullOfOrNull {
            it.musicDescriptionShelfRenderer?.description?.runs?.joinToString("") { run -> run.text }
        }
    }

    suspend fun related(endpoint: BrowseEndpoint): Result<RelatedPage> = runCatching {
        val response = innerTube.browse(WEB_REMIX, endpoint.browseId).body<BrowseResponse>()
        val songs = mutableListOf<SongItem>()
        val albums = mutableListOf<AlbumItem>()
        val artists = mutableListOf<ArtistItem>()
        val playlists = mutableListOf<PlaylistItem>()
        val sectionList = response.contents?.sectionListRenderer
            ?: response.contents?.singleColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer
            ?: response.contents?.twoColumnBrowseResultsRenderer?.tabs?.firstOrNull()?.tabRenderer?.content?.sectionListRenderer

        sectionList?.contents?.forEach { sectionContent ->
            sectionContent.musicCarouselShelfRenderer?.contents?.forEach { content ->
                when (val item = content.musicResponsiveListItemRenderer?.let(RelatedPage.Companion::fromMusicResponsiveListItemRenderer)
                    ?: content.musicTwoRowItemRenderer?.let(RelatedPage.Companion::fromMusicTwoRowItemRenderer)) {
                    is SongItem -> songs.add(item)
                    is AlbumItem -> albums.add(item)
                    is ArtistItem -> artists.add(item)
                    is PlaylistItem -> playlists.add(item)
                    null -> {}
                }
            }
        }
        RelatedPage(songs, albums, artists, playlists)
    }
    suspend fun queue(videoIds: List<String>? = null, playlistId: String? = null): Result<List<SongItem>> = runCatching {
        if (videoIds != null) {
            assert(videoIds.size <= MAX_GET_QUEUE_SIZE) // Max video limit
        }
        innerTube.getQueue(WEB_REMIX, videoIds, playlistId).body<GetQueueResponse>().queueDatas
            .mapNotNull {
                it.content?.playlistPanelVideoRenderer?.let { renderer ->
                    NextPage.fromPlaylistPanelVideoRenderer(renderer)
                }
            }
    }

    suspend fun transcript(videoId: String): Result<String> = runCatching {
        val response = innerTube.getTranscript(WEB, videoId).body<GetTranscriptResponse>()
        response.actions?.firstOrNull()?.updateEngagementPanelAction?.content?.transcriptRenderer?.body?.transcriptBodyRenderer?.cueGroups?.joinToString(separator = "\n") { group ->
            val time = group.transcriptCueGroupRenderer.cues[0].transcriptCueRenderer.startOffsetMs
            val text = group.transcriptCueGroupRenderer.cues[0].transcriptCueRenderer.cue.simpleText
                .trim('♪')
                .trim(' ')
            "[%02d:%02d.%03d]$text".format(time / 60000, (time / 1000) % 60, time % 1000)
        }!!
    }

    suspend fun visitorData(): Result<String> = runCatching {
        com.saurav.pixelmusic.utils.InnerTubeXPlayer.getFreshVisitorData()
            ?: Json.parseToJsonElement(innerTube.getSwJsData().bodyAsText().substring(5))
                .jsonArray[0]
                .jsonArray[2]
                .jsonArray.first {
                    (it as? JsonPrimitive)?.contentOrNull?.let { candidate ->
                        VISITOR_DATA_REGEX.containsMatchIn(candidate)
                    } ?: false
                }
                .jsonPrimitive.content
    }

    suspend fun accountInfo(): Result<AccountInfo> = runCatching {
        val response = innerTube.accountMenu(WEB_REMIX).body<AccountMenuResponse>()
        val accountInfo = response.actions.firstOrNull()
            ?.openPopupAction?.popup?.multiPageMenuRenderer
            ?.header?.activeAccountHeaderRenderer
            ?.toAccountInfo()
        accountInfo ?: throw IllegalStateException("Failed to get account info - user may not be logged in")
    }

    suspend fun getMediaInfo(videoId: String): Result<MediaInfo> = runCatching {
        return innerTube.getMediaInfo(videoId)
    }

    @JvmInline
    value class SearchFilter(val value: String) {
        companion object {
            val FILTER_SONG = SearchFilter("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D")
            val FILTER_VIDEO = SearchFilter("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D")
            val FILTER_ALBUM = SearchFilter("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D")
            val FILTER_ARTIST = SearchFilter("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D")
            val FILTER_FEATURED_PLAYLIST = SearchFilter("EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D")
            val FILTER_COMMUNITY_PLAYLIST = SearchFilter("EgeKAQQoAEABagoQAxAEEAoQCRAF")
            val FILTER_PODCAST = SearchFilter("EgWKAQJYAWoKEAkQChAFEAMQBA%3D%3D")
            val FILTER_EPISODE = SearchFilter("EgWKAQJIAWoKEAkQChAFEAMQBA%3D%3D")
        }
    }

    @JvmInline
    value class LibraryFilter(val value: String) {
        companion object {
            val FILTER_RECENT_ACTIVITY = LibraryFilter("4qmFsgIrEhdGRW11c2ljX2xpYnJhcnlfbGFuZGluZxoQZ2dNR0tnUUlCaEFCb0FZQg%3D%3D")
            val FILTER_RECENTLY_PLAYED = LibraryFilter("4qmFsgIrEhdGRW11c2ljX2xpYnJhcnlfbGFuZGluZxoQZ2dNR0tnUUlCUkFCb0FZQg%3D%3D")
            val FILTER_PLAYLISTS_ALPHABETICAL = LibraryFilter("4qmFsgIrEhdGRW11c2ljX2xpa2VkX3BsYXlsaXN0cxoQZ2dNR0tnUUlBUkFBb0FZQg%3D%3D")
            val FILTER_PLAYLISTS_RECENTLY_SAVED = LibraryFilter("4qmFsgIrEhdGRW11c2ljX2xpa2VkX3BsYXlsaXN0cxoQZ2dNR0tnUUlBQkFCb0FZQg%3D%3D")
        }
    }

    const val MAX_GET_QUEUE_SIZE = 1000

    private val VISITOR_DATA_REGEX = Regex("^Cg[t|s]")
}

internal fun playlistContinuationPageFromResponse(response: BrowseResponse): PlaylistContinuationPage {
    val appendedContents = response.onResponseReceivedActions
        ?.firstOrNull()
        ?.appendContinuationItemsAction
        ?.continuationItems
        .orEmpty()

    val candidates = listOf(
        PlaylistContinuationCandidate(
            contents = buildList {
                response.continuationContents?.sectionListContinuation?.contents
                    .orEmpty()
                    .forEach { sectionContent ->
                        addAll(sectionContent.musicPlaylistShelfRenderer?.contents.orEmpty())
                    }
                addAll(appendedContents)
            },
            continuation = response.continuationContents
                ?.sectionListContinuation
                ?.continuations
                ?.getContinuation()
                ?: appendedContents.getContinuation()
        ),
        PlaylistContinuationCandidate(
            contents = response.continuationContents
                ?.musicPlaylistShelfContinuation
                ?.contents
                .orEmpty(),
            continuation = response.continuationContents
                ?.musicPlaylistShelfContinuation
                ?.continuations
                ?.getContinuation()
        ),
        PlaylistContinuationCandidate(
            contents = response.continuationContents
                ?.musicShelfContinuation
                ?.contents
                .orEmpty(),
            continuation = response.continuationContents
                ?.musicShelfContinuation
                ?.continuations
                ?.getContinuation()
        ),
        PlaylistContinuationCandidate(
            contents = appendedContents,
            continuation = appendedContents.getContinuation()
        )
    ).map { candidate ->
        candidate.copy(
            songs = candidate.contents.mapNotNull { item ->
                item.musicMultiRowListItemRenderer?.let { YouTube.convertMultiRowPodcastItem(it) }
                    ?: item.musicResponsiveListItemRenderer?.let { PlaylistPage.fromMusicResponsiveListItemRenderer(it) }
            }
        )
    }

    val selectedCandidate = candidates.firstOrNull { it.songs.isNotEmpty() }
        ?: candidates.firstOrNull { it.contents.isNotEmpty() }

    return PlaylistContinuationPage(
        songs = selectedCandidate?.songs.orEmpty(),
        continuation = selectedCandidate?.continuation?.takeUnless(String::isBlank)
    )
}

private data class PlaylistContinuationCandidate(
    val contents: List<MusicShelfRenderer.Content>,
    val continuation: String?,
    val songs: List<SongItem> = emptyList(),
)

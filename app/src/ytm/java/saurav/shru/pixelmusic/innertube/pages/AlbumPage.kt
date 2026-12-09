/*
 * ArchiveTune (2026)
 * © Chartreux Westia — github.com/ianshulyadav
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */





package saurav.shru.pixelmusic.innertube.pages

import saurav.shru.pixelmusic.innertube.models.Album
import saurav.shru.pixelmusic.innertube.models.AlbumItem
import saurav.shru.pixelmusic.innertube.models.Artist
import saurav.shru.pixelmusic.innertube.models.MusicResponsiveHeaderRenderer
import saurav.shru.pixelmusic.innertube.models.MusicResponsiveListItemRenderer
import saurav.shru.pixelmusic.innertube.models.SectionListRenderer
import saurav.shru.pixelmusic.innertube.models.getContinuation
import saurav.shru.pixelmusic.innertube.models.SongItem
import saurav.shru.pixelmusic.innertube.models.getItems
import saurav.shru.pixelmusic.innertube.models.oddElements
import saurav.shru.pixelmusic.innertube.models.response.BrowseResponse
import saurav.shru.pixelmusic.innertube.models.splitBySeparator
import saurav.shru.pixelmusic.innertube.utils.parseTime

data class AlbumPage(
    val album: AlbumItem,
    val songs: List<SongItem>,
    val otherVersions: List<AlbumItem>,
    val isSaved: Boolean? = null,
    val saveFeedbackToken: String? = null,
    val removeFeedbackToken: String? = null,
) {
    companion object {
        fun getPlaylistId(response: BrowseResponse): String? {
            response.microformat?.microformatDataRenderer?.urlCanonical
                ?.substringAfter("list=", missingDelimiterValue = "")
                ?.substringBefore('&')
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }

            getHeader(response)?.buttons?.forEach { button ->
                button.musicPlayButtonRenderer
                    ?.playNavigationEndpoint
                    ?.anyWatchEndpoint
                    ?.playlistId
                    ?.let { return it }
                button.menuRenderer?.items?.forEach { item ->
                    item.menuNavigationItemRenderer?.navigationEndpoint?.anyWatchEndpoint?.playlistId?.let { return it }
                }
            }

            response.header?.musicDetailHeaderRenderer?.menu?.menuRenderer?.topLevelButtons?.forEach { button ->
                button.buttonRenderer?.navigationEndpoint?.anyWatchEndpoint?.playlistId?.let { return it }
            }
            response.header?.musicDetailHeaderRenderer?.menu?.menuRenderer?.items?.forEach { item ->
                item.menuNavigationItemRenderer?.navigationEndpoint?.anyWatchEndpoint?.playlistId?.let { return it }
            }

            getSongRenderers(response).firstNotNullOfOrNull { renderer ->
                renderer.overlay?.musicItemThumbnailOverlayRenderer?.content
                    ?.musicPlayButtonRenderer?.playNavigationEndpoint?.anyWatchEndpoint?.playlistId
                    ?: renderer.navigationEndpoint?.anyWatchEndpoint?.playlistId
            }?.let { return it }

            return null
        }

        fun getTitle(response: BrowseResponse): String? {
            val title = getHeader(response)?.title
                ?: response.header?.musicDetailHeaderRenderer?.title
                ?: response.header?.musicHeaderRenderer?.title
            return title?.runs?.firstOrNull()?.text
        }

        fun getYear(response: BrowseResponse): Int? {
            val subtitle = getHeader(response)?.subtitle
                ?: response.header?.musicDetailHeaderRenderer?.subtitle
                ?: response.header?.musicHeaderRenderer?.subtitle
            return subtitle?.runs?.asReversed()?.firstNotNullOfOrNull { it.text.trim().toIntOrNull() }
        }

        fun getThumbnail(response: BrowseResponse): String? {
            return response.background?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: getHeader(response)?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: response.header?.musicDetailHeaderRenderer?.thumbnail?.croppedSquareThumbnailRenderer?.getThumbnailUrl()
                ?: response.header?.musicVisualHeaderRenderer?.foregroundThumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: response.header?.musicVisualHeaderRenderer?.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
        }

        fun getArtists(response: BrowseResponse): List<Artist> {
            val artists = getHeader(response)?.straplineTextOne?.runs?.oddElements()?.map {
                Artist(
                    name = it.text,
                    id = it.navigationEndpoint?.browseEndpoint?.browseId
                )
            } ?: response.header?.musicDetailHeaderRenderer?.subtitle?.runs?.splitBySeparator()?.getOrNull(1)?.oddElements()?.map {
                Artist(
                    name = it.text,
                    id = it.navigationEndpoint?.browseEndpoint?.browseId
                )
            } ?: response.header?.musicHeaderRenderer?.straplineTextOne?.runs?.oddElements()?.map {
                Artist(
                    name = it.text,
                    id = it.navigationEndpoint?.browseEndpoint?.browseId
                )
            } ?: emptyList()

            return artists
        }

        data class LibrarySaveInfo(
            val isSaved: Boolean?,
            val saveFeedbackToken: String?,
            val removeFeedbackToken: String?,
        )

        fun getLibrarySaveInfo(response: BrowseResponse): LibrarySaveInfo {
            val header = getHeader(response) ?: return LibrarySaveInfo(null, null, null)
            val saveButton = header.buttons.firstNotNullOfOrNull { btn ->
                val tb = btn.toggleButtonRenderer ?: return@firstNotNullOfOrNull null
                val iconType = tb.defaultIcon?.iconType.orEmpty()
                val toggledType = tb.toggledIcon?.iconType.orEmpty()
                val isLibraryBtn = iconType.contains("BOOKMARK", ignoreCase = true) ||
                    iconType.contains("LIBRARY", ignoreCase = true) ||
                    toggledType.contains("BOOKMARK", ignoreCase = true) ||
                    toggledType.contains("LIBRARY", ignoreCase = true) ||
                    tb.defaultServiceEndpoint?.likeEndpoint != null ||
                    tb.defaultServiceEndpoint?.feedbackEndpoint != null
                if (isLibraryBtn) tb else null
            }
            if (saveButton != null) {
                return LibrarySaveInfo(
                    isSaved = saveButton.isToggled,
                    saveFeedbackToken = saveButton.defaultServiceEndpoint?.feedbackEndpoint?.feedbackToken,
                    removeFeedbackToken = saveButton.toggledServiceEndpoint?.feedbackEndpoint?.feedbackToken,
                )
            }
            return LibrarySaveInfo(null, null, null)
        }

        private fun getHeader(response: BrowseResponse): MusicResponsiveHeaderRenderer? {
            for (section in getSectionContents(response)) {
                section.musicResponsiveHeaderRenderer?.let { return it }
                section.musicEditablePlaylistDetailHeaderRenderer?.header?.musicResponsiveHeaderRenderer?.let { return it }
            }
            return null
        }

        fun getSongRenderers(response: BrowseResponse): List<MusicResponsiveListItemRenderer> {
            for (section in getSectionContents(response)) {
                section.musicShelfRenderer?.contents?.getItems()?.takeIf(::hasTrackCandidates)?.let { return it }
                section.musicPlaylistShelfRenderer?.contents?.getItems()?.takeIf(::hasTrackCandidates)?.let { return it }
                section.itemSectionRenderer?.contents?.forEach { content ->
                    content.musicShelfRenderer?.contents?.getItems()?.takeIf(::hasTrackCandidates)?.let { return it }
                }
            }
            return emptyList()
        }

        fun getSongs(response: BrowseResponse, album: AlbumItem? = null): List<SongItem> =
            getSongRenderers(response).mapNotNull { getSong(it, album) }

        fun getSongContinuation(response: BrowseResponse): String? {
            for (section in getSectionContents(response)) {
                section.musicShelfRenderer?.let { shelf ->
                    shelf.contents?.getItems()?.takeIf(::hasTrackCandidates)?.let {
                        shelf.contents.getContinuation()?.let { continuation -> return continuation }
                        shelf.continuations?.getContinuation()?.let { continuation -> return continuation }
                    }
                }
                section.musicPlaylistShelfRenderer?.let { shelf ->
                    shelf.contents.getItems().takeIf(::hasTrackCandidates)?.let {
                        shelf.contents.getContinuation()?.let { continuation -> return continuation }
                        shelf.continuations?.getContinuation()?.let { continuation -> return continuation }
                    }
                }
                section.itemSectionRenderer?.contents?.forEach { content ->
                    content.musicShelfRenderer?.let { shelf ->
                        shelf.contents?.getItems()?.takeIf(::hasTrackCandidates)?.let {
                            shelf.contents.getContinuation()?.let { continuation -> return continuation }
                            shelf.continuations?.getContinuation()?.let { continuation -> return continuation }
                        }
                    }
                }
            }
            return null
        }

        fun getContinuationSongRenderers(response: BrowseResponse): List<MusicResponsiveListItemRenderer> {
            response.onResponseReceivedActions
                ?.flatMap { it.appendContinuationItemsAction?.continuationItems.orEmpty() }
                ?.getItems()
                ?.takeIf(::hasTrackCandidates)
                ?.let { return it }

            response.continuationContents?.musicPlaylistShelfContinuation?.contents
                ?.getItems()
                ?.takeIf(::hasTrackCandidates)
                ?.let { return it }

            response.continuationContents?.musicShelfContinuation?.contents
                ?.getItems()
                ?.takeIf(::hasTrackCandidates)
                ?.let { return it }

            return emptyList()
        }

        fun getContinuationSongs(response: BrowseResponse, album: AlbumItem? = null): List<SongItem> =
            getContinuationSongRenderers(response).mapNotNull { getSong(it, album) }

        fun getNextSongContinuation(response: BrowseResponse): String? {
            response.onResponseReceivedActions
                ?.flatMap { it.appendContinuationItemsAction?.continuationItems.orEmpty() }
                ?.getContinuation()
                ?.let { return it }

            response.continuationContents?.musicPlaylistShelfContinuation?.contents?.getContinuation()?.let { return it }
            response.continuationContents?.musicPlaylistShelfContinuation?.continuations?.getContinuation()?.let { return it }
            response.continuationContents?.musicShelfContinuation?.contents?.getContinuation()?.let { return it }
            response.continuationContents?.musicShelfContinuation?.continuations?.getContinuation()?.let { return it }

            return null
        }

        fun getSong(renderer: MusicResponsiveListItemRenderer, album: AlbumItem? = null): SongItem? {
            val title = renderer.flexColumns.firstOrNull()
                ?.musicResponsiveListItemFlexColumnRenderer
                ?.text
                ?.runs
                ?.firstOrNull()
                ?.text
                ?: PageHelper.extractRuns(renderer.flexColumns, "MUSIC_VIDEO").firstOrNull()?.text
                ?: return null

            val duration = findDuration(renderer)
            val videoId = renderer.playlistItemData?.videoId
                ?: renderer.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.anyWatchEndpoint?.videoId
                ?: renderer.navigationEndpoint?.anyWatchEndpoint?.videoId
                ?: renderer.flexColumns.asSequence()
                    .flatMap { it.musicResponsiveListItemFlexColumnRenderer.text?.runs.orEmpty().asSequence() }
                    .firstNotNullOfOrNull { it.navigationEndpoint?.anyWatchEndpoint?.videoId }
                ?: return null
            val thumbnail = renderer.thumbnail?.musicThumbnailRenderer?.getThumbnailUrl()
                ?: renderer.thumbnail?.musicAnimatedThumbnailRenderer?.backupRenderer?.getThumbnailUrl()
                ?: album?.thumbnail
                ?: return null
            val songAlbum = album?.let {
                Album(it.title, it.browseId)
            } ?: findAlbumRun(renderer)?.let { run ->
                run.navigationEndpoint?.browseEndpoint?.browseId?.let { browseId ->
                    Album(
                        name = run.text,
                        id = browseId
                    )
                }
            }

            return SongItem(
                id = videoId,
                title = title,
                artists = PageHelper.extractRuns(renderer.flexColumns, "MUSIC_PAGE_TYPE_ARTIST").map{
                    Artist(
                        name = it.text,
                        id = it.navigationEndpoint?.browseEndpoint?.browseId
                    )
                }.ifEmpty {
                    // Fallback to album artists if no artists found in song data
                    album?.artists ?: emptyList()
                },
                album = songAlbum,
                duration = duration,
                thumbnail = thumbnail,
                explicit = renderer.badges?.find {
                    it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE"
                } != null,
                endpoint = renderer.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint
                    ?: renderer.navigationEndpoint?.watchEndpoint
            )
        }

        private fun getSectionContents(response: BrowseResponse): List<SectionListRenderer.Content> {
            val contents = mutableListOf<SectionListRenderer.Content>()

            response.contents?.sectionListRenderer?.contents?.let(contents::addAll)
            response.contents?.singleColumnBrowseResultsRenderer?.tabs
                ?.firstOrNull()
                ?.tabRenderer
                ?.content
                ?.sectionListRenderer
                ?.contents
                ?.let(contents::addAll)
            response.contents?.twoColumnBrowseResultsRenderer?.tabs
                ?.firstOrNull()
                ?.tabRenderer
                ?.content
                ?.sectionListRenderer
                ?.contents
                ?.let(contents::addAll)
            response.contents?.twoColumnBrowseResultsRenderer?.secondaryContents
                ?.sectionListRenderer
                ?.contents
                ?.let(contents::addAll)

            return contents
        }

        private fun findDuration(renderer: MusicResponsiveListItemRenderer): Int? {
            renderer.fixedColumns?.forEach { column ->
                column.musicResponsiveListItemFlexColumnRenderer.text?.runs?.forEach { run ->
                    run.text.parseTime()?.let { return it }
                }
            }

            renderer.flexColumns.forEach { column ->
                column.musicResponsiveListItemFlexColumnRenderer.text?.runs?.forEach { run ->
                    run.text.parseTime()?.let { return it }
                }
            }

            return null
        }

        private fun findAlbumRun(renderer: MusicResponsiveListItemRenderer) =
            renderer.flexColumns
                .asSequence()
                .flatMap { column ->
                    column.musicResponsiveListItemFlexColumnRenderer.text?.runs.orEmpty().asSequence()
                }.firstOrNull { run ->
                    run.navigationEndpoint
                        ?.browseEndpoint
                        ?.browseEndpointContextSupportedConfigs
                        ?.browseEndpointContextMusicConfig
                        ?.pageType
                        ?.contains("ALBUM") == true
                }

        private fun hasTrackCandidates(items: List<MusicResponsiveListItemRenderer>) =
            items.any(::isTrackCandidate)

        private fun isTrackCandidate(renderer: MusicResponsiveListItemRenderer): Boolean {
            if (renderer.playlistItemData?.videoId != null) return true
            if (renderer.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint?.videoId != null) {
                return true
            }
            if (renderer.navigationEndpoint?.watchEndpoint?.videoId != null) return true
            return findDuration(renderer) != null
        }
    }
}

package saurav.shru.pixelmusic.innertube.models

import kotlinx.serialization.Serializable

/**
 * Multi-row list item renderer used by YouTube Music for podcast episodes
 * in FEmusic_podcasts, MPSP podcast show detail pages, and library audio lists.
 */
@Serializable
data class MusicMultiRowListItemRenderer(
    val title: Runs? = null,
    val subtitle: Runs? = null,
    val description: Runs? = null,
    val thumbnail: ThumbnailRenderer? = null,
    val onTap: NavigationEndpoint? = null,
    val overlay: MusicResponsiveListItemRenderer.Overlay? = null,
    val playbackProgress: PlaybackProgress? = null,
    val menu: Menu? = null,
) {
    @Serializable
    data class PlaybackProgress(
        val musicPlaybackProgressRenderer: MusicPlaybackProgressRenderer? = null,
    ) {
        @Serializable
        data class MusicPlaybackProgressRenderer(
            val durationText: Runs? = null,
            val playbackProgressPercentage: Float? = null,
        )
    }
}

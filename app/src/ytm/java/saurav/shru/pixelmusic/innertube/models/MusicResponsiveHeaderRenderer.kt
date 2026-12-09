/*
 * ArchiveTune (2026)
 * © Chartreux Westia — github.com/ianshulyadav
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */





package saurav.shru.pixelmusic.innertube.models

import kotlinx.serialization.Serializable

@Serializable
data class MusicResponsiveHeaderRenderer(
    val thumbnail: ThumbnailRenderer? = null,
    val buttons: List<Button> = emptyList(),
    val title: Runs? = null,
    val subtitle: Runs? = null,
    val secondSubtitle: Runs? = null,
    val straplineTextOne: Runs? = null
) {
    @Serializable
    data class Button(
        val musicPlayButtonRenderer: MusicPlayButtonRenderer? = null,
        val toggleButtonRenderer: ToggleButtonRenderer? = null,
        val menuRenderer: Menu.MenuRenderer? = null
    ) {
        @Serializable
        data class MusicPlayButtonRenderer(
            val playNavigationEndpoint: NavigationEndpoint?,
        )

        @Serializable
        data class ToggleButtonRenderer(
            val isToggled: Boolean? = null,
            val defaultIcon: Icon? = null,
            val toggledIcon: Icon? = null,
            val defaultServiceEndpoint: ServiceEndpoint? = null,
            val toggledServiceEndpoint: ServiceEndpoint? = null,
        ) {
            @Serializable
            data class ServiceEndpoint(
                val feedbackEndpoint: FeedbackEndpoint? = null,
                val likeEndpoint: LikeEndpoint? = null,
            ) {
                @Serializable
                data class FeedbackEndpoint(
                    val feedbackToken: String? = null,
                )

                @Serializable
                data class LikeEndpoint(
                    val status: String? = null,
                    val target: Target? = null,
                ) {
                    @Serializable
                    data class Target(
                        val playlistId: String? = null,
                    )
                }
            }
        }
    }
}

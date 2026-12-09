package com.saurav.pixelmusic.presentation.navigation

import android.net.Uri
import androidx.compose.runtime.Immutable


@Immutable
sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Search : Screen("search")
    object Library : Screen("library")
    object Explore : Screen("explore")
    object Settings : Screen("settings")
    object SettingsSearch : Screen("settings_search")
    object Accounts : Screen("settings_accounts")
    object PixelJamSettings : Screen("pixeljam_settings")
    object Profile : Screen("user_profile")
    object Equalizer : Screen("equalizer") {
        const val ROUTE_PATTERN = "equalizer?highlight={highlight}"
        fun createRouteWithHighlight(highlightTitle: String) =
            "equalizer?highlight=${Uri.encode(highlightTitle)}"
    }
    object AudioLabEq : Screen("audiolab_eq") {
        const val ROUTE_PATTERN = "audiolab_eq?highlight={highlight}"
        fun createRouteWithHighlight(highlightTitle: String) =
            "audiolab_eq?highlight=${Uri.encode(highlightTitle)}"
    }
    object AudioLabFx : Screen("audiolab_fx") {
        const val ROUTE_PATTERN = "audiolab_fx?highlight={highlight}"
        fun createRouteWithHighlight(highlightTitle: String) =
            "audiolab_fx?highlight=${Uri.encode(highlightTitle)}"
    }
    object AudioLabStage : Screen("audiolab_stage") {
        const val ROUTE_PATTERN = "audiolab_stage?highlight={highlight}"
        fun createRouteWithHighlight(highlightTitle: String) =
            "audiolab_stage?highlight=${Uri.encode(highlightTitle)}"
    }

    object SettingsCategory : Screen("settings_category/{categoryId}?highlight={highlight}") {
        fun createRoute(categoryId: String) = "settings_category/$categoryId"
        fun createRouteWithHighlight(categoryId: String, highlightTitle: String) =
            "settings_category/$categoryId?highlight=${Uri.encode(highlightTitle)}"
    }

    object PaletteStyle : Screen("palette_style_settings")
    object Experimental : Screen("experimental_settings")
    object MusicLiveWallpaper : Screen("music_live_wallpaper")
    object NavBarCrRad : Screen("nav_bar_corner_radius")
    object PlaylistDetail : Screen("playlist_detail/{playlistId}") {
        fun createRoute(playlistId: String) = "playlist_detail/$playlistId"
    }

    object SmartMix : Screen("smart_mix")
    object YtmMix : Screen("ytm_mix")

    object DailyMixScreen : Screen("daily_mix")
    object RecentlyPlayed : Screen("recently_played")
    object QuickPicksAll : Screen("quick_picks_all")
    object Stats : Screen("stats")
    object Wrapped : Screen("wrapped?year={year}") {
        fun createRoute(year: Int? = null) =
            if (year != null) "wrapped?year=$year" else "wrapped"
    }
    object DJSpace : Screen("dj_space")

    object AlbumDetail : Screen("album_detail/{albumId}") {
        fun createRoute(albumId: Long) = "album_detail/$albumId"
        fun createRoute(albumId: String) = "album_detail/$albumId"
    }

    object ArtistDetail : Screen("artist_detail/{artistId}") {
        fun createRoute(artistId: Long) = "artist_detail/$artistId"
        fun createRoute(artistId: String) = "artist_detail/$artistId"
    }

    object ArtistAlbumsAll : Screen("artist_albums_all/{artistId}/{type}") {
        fun createRoute(artistId: String, type: String) = "artist_albums_all/$artistId/$type"
    }

    object ArtistSongsAll : Screen("artist_songs_all/{artistId}") {
        fun createRoute(artistId: String) = "artist_songs_all/$artistId"
    }

    object EditTransition : Screen("edit_transition?playlistId={playlistId}") {
        fun createRoute(playlistId: String?) =
            if (playlistId != null) "edit_transition?playlistId=$playlistId" else "edit_transition"
    }

    object About : Screen("about")
    object EasterEgg : Screen("easter_egg")

    object NewReleases : Screen("new_releases")
    object Charts : Screen("charts")
    object MoodsAndGenres : Screen("moods_and_genres")
    object MoodDetail : Screen("mood_detail/{title}?browseId={browseId}&params={params}") {
        fun createRoute(title: String, browseId: String = "FEmusic_moods_and_genre_category", params: String? = null): String {
            val encTitle = Uri.encode(title)
            val encBrowseId = Uri.encode(browseId)
            val encParams = if (!params.isNullOrEmpty()) Uri.encode(params) else ""
            return "mood_detail/$encTitle?browseId=$encBrowseId&params=$encParams"
        }
    }
    object Podcasts : Screen("podcasts")

    object ArtistSettings : Screen("artist_settings")
    object DelimiterConfig : Screen("delimiter_config")
    object WordDelimiterConfig : Screen("word_delimiter_config")
    object DeviceCapabilities : Screen("device_capabilities")
    object FeatureCompatibility : Screen("feature_compatibility")
    object YoutubeAuth : Screen("youtube_auth?addAccount={addAccount}") {
        fun createRoute(addAccount: Boolean = false) = "youtube_auth?addAccount=$addAccount"
    }
}

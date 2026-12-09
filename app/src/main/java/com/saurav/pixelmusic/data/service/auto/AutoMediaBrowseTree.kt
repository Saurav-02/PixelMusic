package com.saurav.pixelmusic.data.service.auto

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import com.saurav.pixelmusic.data.database.EngagementDao
import com.saurav.pixelmusic.data.model.Album
import com.saurav.pixelmusic.data.model.Artist
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.SearchFilterType
import com.saurav.pixelmusic.data.model.SearchResultItem
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.PlaylistPreferencesRepository
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutoMediaBrowseTree @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val engagementDao: EngagementDao,
    private val editionHooks: EditionHooks
) {

    private val onlineSongCache = LruCache<String, Song>(120)
    @Volatile
    private var cachedYtHistorySongs: List<Song> = emptyList()

    companion object {
        const val ROOT_ID = "ROOT"
        const val RECENT_ID = "RECENT"
        const val FAVORITES_ID = "FAVORITES"
        const val PLAYLISTS_ID = "PLAYLISTS"
        const val LIBRARY_ID = "LIBRARY"
        const val ALBUMS_ID = "ALBUMS"
        const val ARTISTS_ID = "ARTISTS"
        const val SONGS_ID = "SONGS"
        const val YT_HISTORY_ID = "YT_HISTORY"

        const val ALBUM_PREFIX = "ALBUM_"
        const val ARTIST_PREFIX = "ARTIST_"
        const val PLAYLIST_PREFIX = "PLAYLIST_"
        const val SHUFFLE_ALL_PREFIX = "SHUFFLE_"

        const val CONTEXT_TYPE_EXTRA = "com.saurav.pixelmusic.auto.extra.CONTEXT_TYPE"
        const val CONTEXT_ID_EXTRA = "com.saurav.pixelmusic.auto.extra.CONTEXT_ID"
        const val CONTEXT_PARENT_ID_EXTRA = "com.saurav.pixelmusic.auto.extra.CONTEXT_PARENT_ID"

        private const val CONTEXT_TYPE_RECENT = "recent"
        private const val CONTEXT_TYPE_FAVORITES = "favorites"
        private const val CONTEXT_TYPE_ALL_SONGS = "all_songs"
        private const val CONTEXT_TYPE_ALBUM = "album"
        private const val CONTEXT_TYPE_ARTIST = "artist"
        private const val CONTEXT_TYPE_PLAYLIST = "playlist"
        private const val CONTEXT_TYPE_YT_HISTORY = "yt_history"

        private const val MAX_RECENT_SONGS = 50
        private const val MAX_SEARCH_RESULTS = 30
    }

    fun getRootItems(): List<MediaItem> {
        return listOf(
            buildBrowsableItem(
                mediaId = RECENT_ID,
                title = "Recently Played",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildBrowsableItem(
                mediaId = FAVORITES_ID,
                title = "Favorites",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildBrowsableItem(
                mediaId = PLAYLISTS_ID,
                title = "Playlists",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildBrowsableItem(
                mediaId = LIBRARY_ID,
                title = "Library",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        )
    }

    private fun getLibraryItems(): List<MediaItem> {
        val items = mutableListOf(
            buildBrowsableItem(
                mediaId = ALBUMS_ID,
                title = "Albums",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildBrowsableItem(
                mediaId = ARTISTS_ID,
                title = "Artists",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildBrowsableItem(
                mediaId = SONGS_ID,
                title = "All Songs",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        )

        return items
    }

    suspend fun getChildren(parentId: String, page: Int, pageSize: Int): List<MediaItem> {
        val effectivePage = page.coerceAtLeast(0)
        val effectivePageSize = if (pageSize > 0) pageSize else Int.MAX_VALUE
        val offset = (effectivePage.toLong() * effectivePageSize.toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

        return when (parentId) {
            ROOT_ID -> getRootItems()
            LIBRARY_ID -> getLibraryItems()
            RECENT_ID -> getRecentSongs(offset, effectivePageSize)
            FAVORITES_ID -> getFavoriteSongs(offset, effectivePageSize)
            PLAYLISTS_ID -> getPlaylists(offset, effectivePageSize)
            ALBUMS_ID -> getAlbums(offset, effectivePageSize)
            ARTISTS_ID -> getArtists(offset, effectivePageSize)
            SONGS_ID -> getAllSongs(offset, effectivePageSize)
            YT_HISTORY_ID -> getYoutubeHistorySongs(offset, effectivePageSize)
            else -> getChildrenForPrefix(parentId, offset, effectivePageSize)
        }
    }

    suspend fun getItem(mediaId: String): MediaItem? {
        return when {
            mediaId == ROOT_ID -> buildBrowsableItem(
                mediaId = ROOT_ID,
                title = "PixelMusic",
                artworkUri = null,
                mediaType = MediaMetadata.MEDIA_TYPE_MUSIC,
                browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            mediaId == RECENT_ID || mediaId == FAVORITES_ID || mediaId == PLAYLISTS_ID ||
                    mediaId == LIBRARY_ID -> {
                getRootItems().find { it.mediaId == mediaId }
            }
            mediaId == ALBUMS_ID || mediaId == ARTISTS_ID || mediaId == SONGS_ID ||
                    mediaId == YT_HISTORY_ID -> {
                getLibraryItems().find { it.mediaId == mediaId }
            }
            mediaId.startsWith(SHUFFLE_ALL_PREFIX) -> {
                buildShuffleAllItem(mediaId.removePrefix(SHUFFLE_ALL_PREFIX))
            }
            mediaId.startsWith(ALBUM_PREFIX) -> {
                val albumId = mediaId.removePrefix(ALBUM_PREFIX).toLongOrNull() ?: return null
                val album = musicRepository.getAlbumById(albumId).first() ?: return null
                buildBrowsableAlbumItem(album)
            }
            mediaId.startsWith(ARTIST_PREFIX) -> {
                val artistId = mediaId.removePrefix(ARTIST_PREFIX).toLongOrNull() ?: return null
                val artist = musicRepository.getArtistById(artistId).first() ?: return null
                buildBrowsableArtistItem(artist)
            }
            mediaId.startsWith(PLAYLIST_PREFIX) -> {
                val playlistId = mediaId.removePrefix(PLAYLIST_PREFIX)
                val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                    .find { it.id == playlistId } ?: return null
                buildBrowsablePlaylistItem(playlist)
            }
            else -> {
                val song = musicRepository.getSong(mediaId).first()
                    ?: findCachedOnlineSong(mediaId)
                    ?: return null
                buildPlayableSongItem(song)
            }
        }
    }

    suspend fun search(query: String): List<MediaItem> {
        if (query.isBlank()) return emptyList()

        val results = mutableListOf<MediaItem>()
        val seenSongIds = HashSet<String>()
        val trimmedQuery = query.trim()

        // Local songs
        val localSongs = musicRepository.searchSongs(trimmedQuery).first()
        localSongs.take(MAX_SEARCH_RESULTS).forEach { song ->
            if (seenSongIds.add(song.id)) {
                results.add(buildPlayableSongItem(song))
            }
        }

        // Local albums, artists, and playlists
        val albums = musicRepository.searchAlbums(trimmedQuery).first()
        results.addAll(albums.take(10).map { buildBrowsableAlbumItem(it) })

        val artists = musicRepository.searchArtists(trimmedQuery).first()
        results.addAll(artists.take(10).map { buildBrowsableArtistItem(it) })

        val playlists = playlistPreferencesRepository.userPlaylistsFlow.first()
            .filter { it.name.contains(trimmedQuery, ignoreCase = true) }
        results.addAll(playlists.take(10).map { buildBrowsablePlaylistItem(it) })

        // Online YouTube Music songs (returns emptyList() on offline edition)
        val onlineSongs = runCatching {
            editionHooks.searchYoutube(trimmedQuery, SearchFilterType.SONGS, limit = 15)
        }.getOrDefault(emptyList())
            .filterIsInstance<SearchResultItem.SongItem>()
            .map { it.song }

        onlineSongs.forEach { song ->
            cacheOnlineSong(song)
            if (seenSongIds.add(song.id)) {
                results.add(buildPlayableSongItem(song))
            }
        }

        return results.take(MAX_SEARCH_RESULTS)
    }

    suspend fun searchPlayableForVoice(query: String, extras: Bundle? = null): List<Song> {
        val trimmedQuery = query.trim()
        val mediaFocus = extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS)
        val extraArtist = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)?.trim()
        val extraAlbum = extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM)?.trim()
        @Suppress("DEPRECATION")
        val extraPlaylist = extras?.getString(MediaStore.EXTRA_MEDIA_PLAYLIST)?.trim()
        val extraTitle = extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)?.trim()

        if (trimmedQuery.isBlank() && mediaFocus.isNullOrBlank()) {
            return getRandomMixSongs(50)
        }

        // 1. Structured focus handling for album, artist, or playlist voice requests
        when (mediaFocus) {
            MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> {
                val albumQuery = extraAlbum?.takeIf { it.isNotBlank() } ?: trimmedQuery
                val album = musicRepository.searchAlbums(albumQuery).first().firstOrNull()
                if (album != null) {
                    val albumSongs = musicRepository.getSongsForAlbum(album.id).first()
                    if (albumSongs.isNotEmpty()) return albumSongs
                }
            }
            MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> {
                val artistQuery = extraArtist?.takeIf { it.isNotBlank() } ?: trimmedQuery
                val artist = musicRepository.searchArtists(artistQuery).first().firstOrNull()
                if (artist != null) {
                    val artistSongs = musicRepository.getSongsForArtist(artist.id).first()
                    if (artistSongs.isNotEmpty()) return artistSongs
                }
            }
            @Suppress("DEPRECATION")
            MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE -> {
                val playlistQuery = extraPlaylist?.takeIf { it.isNotBlank() } ?: trimmedQuery
                val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                    .firstOrNull { it.name.contains(playlistQuery, ignoreCase = true) }
                if (playlist != null) {
                    val playlistSongs = getSongsForContext(CONTEXT_TYPE_PLAYLIST, playlist.id)
                    if (playlistSongs.isNotEmpty()) return playlistSongs
                }
            }
        }

        // 2. General voice query: collect playable songs across local songs, matching playlists/albums/artists, and online YTM
        val effectiveQuery = extraTitle?.takeIf { it.isNotBlank() } ?: trimmedQuery
        val results = mutableListOf<Song>()
        val seenIds = HashSet<String>()

        fun addUnique(songs: List<Song>) {
            for (song in songs) {
                if (seenIds.add(song.id)) {
                    results.add(song)
                }
            }
        }

        if (effectiveQuery.isNotBlank()) {
            addUnique(musicRepository.searchSongs(effectiveQuery).first())

            if (results.isEmpty()) {
                val artist = musicRepository.searchArtists(effectiveQuery).first().firstOrNull()
                if (artist != null) {
                    addUnique(musicRepository.getSongsForArtist(artist.id).first())
                }
            }

            if (results.isEmpty()) {
                val album = musicRepository.searchAlbums(effectiveQuery).first().firstOrNull()
                if (album != null) {
                    addUnique(musicRepository.getSongsForAlbum(album.id).first())
                }
            }

            if (results.isEmpty()) {
                val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                    .firstOrNull { it.name.contains(effectiveQuery, ignoreCase = true) }
                if (playlist != null) {
                    addUnique(getSongsForContext(CONTEXT_TYPE_PLAYLIST, playlist.id))
                }
            }

            val onlineSongs = runCatching {
                editionHooks.searchYoutube(effectiveQuery, SearchFilterType.SONGS, limit = 15)
            }.getOrDefault(emptyList())
                .filterIsInstance<SearchResultItem.SongItem>()
                .map { it.song }
            onlineSongs.forEach(::cacheOnlineSong)
            addUnique(onlineSongs)
        }

        return if (results.isNotEmpty()) {
            results.take(50)
        } else {
            getRandomMixSongs(50)
        }
    }

    private suspend fun getRandomMixSongs(limit: Int): List<Song> {
        val randomSongs = runCatching { musicRepository.getRandomSongs(limit) }.getOrDefault(emptyList())
        if (randomSongs.isNotEmpty()) return randomSongs.shuffled()
        return musicRepository.getSongsPage(limit = limit, offset = 0).shuffled()
    }

    fun findCachedOnlineSong(mediaId: String): Song? = onlineSongCache.get(mediaId)

    private fun cacheOnlineSong(song: Song) {
        onlineSongCache.put(song.id, song)
    }

    // --- Private helpers ---

    private suspend fun getRecentSongs(offset: Int, limit: Int): List<MediaItem> {
        return getRecentSongList()
            .drop(offset)
            .take(limit)
            .map { buildPlayableSongItem(it, CONTEXT_TYPE_RECENT, null, RECENT_ID) }
    }

    private suspend fun getFavoriteSongs(offset: Int, limit: Int): List<MediaItem> {
        val songs = musicRepository.getFavoriteSongsPage(limit = limit, offset = offset)
        val items = songs.map { buildPlayableSongItem(it, CONTEXT_TYPE_FAVORITES, null, FAVORITES_ID) }
        return if (offset == 0 && items.size >= 2) {
            listOf(buildShuffleAllItem(FAVORITES_ID)) + items
        } else {
            items
        }
    }

    private suspend fun getPlaylists(offset: Int, limit: Int): List<MediaItem> {
        val playlists = playlistPreferencesRepository.userPlaylistsFlow.first()
        return playlists
            .drop(offset)
            .take(limit)
            .map { buildBrowsablePlaylistItem(it) }
    }

    private suspend fun getAlbums(offset: Int, limit: Int): List<MediaItem> {
        val albums = musicRepository.getAlbumsPage(limit = limit, offset = offset, minTracks = 1)
        return albums
            .map { buildBrowsableAlbumItem(it) }
    }

    private suspend fun getArtists(offset: Int, limit: Int): List<MediaItem> {
        val artists = musicRepository.getArtistsPage(limit = limit, offset = offset)
        return artists
            .map { buildBrowsableArtistItem(it) }
    }

    private suspend fun getAllSongs(offset: Int, limit: Int): List<MediaItem> {
        val songs = musicRepository.getSongsPage(limit = limit, offset = offset)
        val items = songs.map { buildPlayableSongItem(it, CONTEXT_TYPE_ALL_SONGS, null, SONGS_ID) }
        return if (offset == 0 && items.size >= 2) {
            listOf(buildShuffleAllItem(SONGS_ID)) + items
        } else {
            items
        }
    }

    private suspend fun getYoutubeHistorySongs(offset: Int, limit: Int): List<MediaItem> {
        val historySongs = runCatching { editionHooks.fetchYoutubeHistory() }.getOrDefault(emptyList())
        if (historySongs.isNotEmpty()) {
            cachedYtHistorySongs = historySongs
            historySongs.forEach(::cacheOnlineSong)
        }
        return historySongs
            .drop(offset)
            .take(limit)
            .map { buildPlayableSongItem(it, CONTEXT_TYPE_YT_HISTORY, null, YT_HISTORY_ID) }
    }

    private suspend fun getChildrenForPrefix(parentId: String, offset: Int, limit: Int): List<MediaItem> {
        val context = resolveContextFromParent(parentId) ?: return emptyList()
        val songs = getSongsForContext(context.first, context.second)
        val items = songs.drop(offset)
            .take(limit)
            .map { song ->
                buildPlayableSongItem(
                    song = song,
                    contextType = context.first,
                    contextId = context.second,
                    parentId = parentId
                )
            }
        return if (offset == 0 && songs.size >= 2) {
            listOf(buildShuffleAllItem(parentId)) + items
        } else {
            items
        }
    }

    suspend fun getSongsForContext(contextType: String, contextId: String?): List<Song> {
        return when (contextType) {
            CONTEXT_TYPE_RECENT -> getRecentSongList()
            CONTEXT_TYPE_FAVORITES -> musicRepository.getFavoriteSongsOnce()
            CONTEXT_TYPE_ALL_SONGS -> musicRepository.getAllSongsOnce()
            CONTEXT_TYPE_ALBUM -> {
                val albumId = contextId?.toLongOrNull() ?: return emptyList()
                musicRepository.getSongsForAlbum(albumId).first()
            }
            CONTEXT_TYPE_ARTIST -> {
                val artistId = contextId?.toLongOrNull() ?: return emptyList()
                musicRepository.getSongsForArtist(artistId).first()
            }
            CONTEXT_TYPE_PLAYLIST -> {
                val playlistId = contextId ?: return emptyList()
                val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                    .find { it.id == playlistId }
                val localSongs = if (playlist != null && playlist.songIds.isNotEmpty()) {
                    val songs = musicRepository.getSongsByIdsOnce(playlist.songIds)
                    val songsById = songs.associateBy { it.id }
                    playlist.songIds.mapNotNull { id -> songsById[id] }
                } else {
                    emptyList()
                }
                val isCloudPlaylist = playlist?.source == "YOUTUBE" ||
                    playlistId.startsWith("yt_") ||
                    playlistId.startsWith("youtube_")
                if (isCloudPlaylist && (localSongs.isEmpty() || (playlist != null && localSongs.size < playlist.songIds.size))) {
                    val fetched = runCatching { editionHooks.fetchYoutubePlaylistSongs(playlistId) }
                        .getOrDefault(emptyList())
                    if (fetched.isNotEmpty()) {
                        fetched.forEach(::cacheOnlineSong)
                        runCatching { musicRepository.insertYoutubeSongs(fetched) }
                        return fetched
                    }
                }
                localSongs
            }
            CONTEXT_TYPE_YT_HISTORY -> {
                cachedYtHistorySongs.ifEmpty {
                    runCatching { editionHooks.fetchYoutubeHistory() }
                        .getOrDefault(emptyList())
                        .also { fetched ->
                            cachedYtHistorySongs = fetched
                            fetched.forEach(::cacheOnlineSong)
                        }
                }
            }
            else -> emptyList()
        }
    }

    fun resolveContextFromParent(parentId: String): Pair<String, String?>? {
        return when {
            parentId == RECENT_ID -> CONTEXT_TYPE_RECENT to null
            parentId == FAVORITES_ID -> CONTEXT_TYPE_FAVORITES to null
            parentId == SONGS_ID -> CONTEXT_TYPE_ALL_SONGS to null
            parentId == YT_HISTORY_ID -> CONTEXT_TYPE_YT_HISTORY to null
            parentId.startsWith(ALBUM_PREFIX) -> {
                CONTEXT_TYPE_ALBUM to parentId.removePrefix(ALBUM_PREFIX)
            }
            parentId.startsWith(ARTIST_PREFIX) -> {
                CONTEXT_TYPE_ARTIST to parentId.removePrefix(ARTIST_PREFIX)
            }
            parentId.startsWith(PLAYLIST_PREFIX) -> {
                CONTEXT_TYPE_PLAYLIST to parentId.removePrefix(PLAYLIST_PREFIX)
            }
            else -> null
        }
    }

    private suspend fun getRecentSongList(): List<Song> {
        val engagements = engagementDao.getRecentlyPlayedSongs(MAX_RECENT_SONGS)
        if (engagements.isEmpty()) return emptyList()

        val songIds = engagements.map { it.songId }
        val songs = musicRepository.getSongsByIdsOnce(songIds)
        val songsById = songs.associateBy { it.id }
        return songIds.mapNotNull { id -> songsById[id] }
    }

    // --- MediaItem builders ---

    private fun buildShuffleAllItem(targetParentId: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle("Shuffle All")
            .setSubtitle("Play tracks in random order")
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()

        return MediaItem.Builder()
            .setMediaId(SHUFFLE_ALL_PREFIX + targetParentId)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildBrowsableItem(
        mediaId: String,
        title: String,
        artworkUri: Uri?,
        mediaType: Int,
        browsableStyle: Int? = null,
        playableStyle: Int? = null
    ): MediaItem {
        val extras = Bundle().apply {
            browsableStyle?.let { putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, it) }
            playableStyle?.let { putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
        if (!extras.isEmpty) {
            metadata.setExtras(extras)
        }
        artworkUri?.let { metadata.setArtworkUri(it) }

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildPlayableSongItem(
        song: Song,
        contextType: String? = null,
        contextId: String? = null,
        parentId: String? = null
    ): MediaItem {
        val contextExtras = Bundle().apply {
            contextType?.let { putString(CONTEXT_TYPE_EXTRA, it) }
            contextId?.let { putString(CONTEXT_ID_EXTRA, it) }
            parentId?.let { putString(CONTEXT_PARENT_ID_EXTRA, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.displayArtist)
            .setAlbumTitle(song.album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        if (!contextExtras.isEmpty) {
            metadata.setExtras(contextExtras)
        }
        MediaItemBuilder.externalControllerArtworkUri(context, song.albumArtUriString)
            ?.let { metadata.setArtworkUri(it) }

        return MediaItem.Builder()
            .setMediaId(song.id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildBrowsableAlbumItem(album: Album): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(album.title)
            .setArtist(album.artist)
            .setSubtitle(album.artist)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
        MediaItemBuilder.externalControllerArtworkUri(context, album.albumArtUriString)
            ?.let { metadata.setArtworkUri(it) }

        return MediaItem.Builder()
            .setMediaId(ALBUM_PREFIX + album.id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildBrowsableArtistItem(artist: Artist): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(artist.name)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS)
        MediaItemBuilder.externalControllerArtworkUri(context, artist.effectiveImageUrl)
            ?.let { metadata.setArtworkUri(it) }

        return MediaItem.Builder()
            .setMediaId(ARTIST_PREFIX + artist.id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildBrowsablePlaylistItem(playlist: Playlist): MediaItem {
        val count = playlist.songIds.size
        val metadata = MediaMetadata.Builder()
            .setTitle(playlist.name)
            .setSubtitle(if (count == 1) "1 song" else "$count songs")
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
        MediaItemBuilder.externalControllerArtworkUri(context, playlist.coverImageUri)
            ?.let { metadata.setArtworkUri(it) }

        return MediaItem.Builder()
            .setMediaId(PLAYLIST_PREFIX + playlist.id)
            .setMediaMetadata(metadata.build())
            .build()
    }
}

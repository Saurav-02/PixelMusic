package com.saurav.pixelmusic.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saurav.pixelmusic.data.model.Album
import com.saurav.pixelmusic.data.model.Artist
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import com.saurav.pixelmusic.data.repository.MusicRepository // Importar MusicRepository
import com.saurav.pixelmusic.edition.EditionHooks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.saurav.pixelmusic.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumDetailUiState(
    val album: Album? = null,
    val songs: List<Song> = emptyList(),
    val relatedSongs: List<Song> = emptyList(),
    val relatedAlbums: List<Album> = emptyList(),
    val relatedArtists: List<Artist> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val onlinePlaylistId: String? = null,
    val isSavedToYtmLibrary: Boolean = false
)

@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val musicDao: com.saurav.pixelmusic.data.database.MusicDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val editionHooks: EditionHooks,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumDetailUiState())
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    init {
        val albumIdString: String? = savedStateHandle.get("albumId")
        if (albumIdString != null) {
            val albumId = albumIdString.toLongOrNull()
            val mappedBrowseId = albumId?.let { SearchStateHolder.albumIdMap[it] }
            if (mappedBrowseId != null) {
                loadOnlineAlbumData(mappedBrowseId)
            } else if (albumId != null) {
                loadAlbumData(albumId)
            } else {
                loadOnlineAlbumData(albumIdString)
            }
        } else {
            _uiState.update { it.copy(error = context.getString(R.string.album_id_not_found), isLoading = false) }
        }
    }

    private fun loadAlbumData(id: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val localAlbum = musicRepository.getAlbumById(id).first()
                val localSongs = musicRepository.getSongsForAlbum(id).first()
                // Check if any song in this album already carries a YouTube album browseId
                val songBrowseId = localSongs.firstNotNullOfOrNull { it.albumBrowseId?.takeIf { b -> b.isNotBlank() } }
                    ?: SearchStateHolder.albumIdMap[id]
                if (songBrowseId != null && (id < 0 || localSongs.all { it.contentUriString.startsWith("youtube://") })) {
                    SearchStateHolder.albumIdMap[id] = songBrowseId
                    loadOnlineAlbumData(songBrowseId, fallbackAlbum = localAlbum, fallbackSongs = localSongs)
                    return@launch
                }

                // For online/skeleton albums (id < 0) or missing local albums, try resolving on YouTube Music
                val isOnlineSkeletonAlbum = id < 0 || localSongs.isEmpty() || localSongs.all { it.contentUriString.startsWith("youtube://") }
                if (isOnlineSkeletonAlbum) {
                    val nameAndArtist = localAlbum?.let { it.title to it.artist } ?: SearchStateHolder.albumNameMap[id]
                    val albumTitle = nameAndArtist?.first?.trim()
                    val artistName = nameAndArtist?.second?.trim().orEmpty()
                    if (!albumTitle.isNullOrBlank() && !albumTitle.equals("YouTube Music", ignoreCase = true)) {
                        val matchedBrowseId = withContext(Dispatchers.IO) {
                            editionHooks.resolveOnlineAlbumIdByQuery(albumTitle, artistName)
                        }
                        if (matchedBrowseId != null) {
                            SearchStateHolder.albumIdMap[id] = matchedBrowseId
                            loadOnlineAlbumData(matchedBrowseId, fallbackAlbum = localAlbum, fallbackSongs = localSongs)
                            return@launch
                        }
                    }
                }
                val albumDetailsFlow = musicRepository.getAlbumById(id)
                val albumSongsFlow = musicRepository.getSongsForAlbum(id)

                combine(albumDetailsFlow, albumSongsFlow) { album, songs ->
                    val visibleSongs = songs
                    val resolvedAlbum = album ?: visibleSongs.firstOrNull()?.let { first ->
                        Album(
                            id = id,
                            title = first.album.ifBlank { "Unknown Album" },
                            artist = first.albumArtist?.takeIf { it.isNotBlank() } ?: first.artist,
                            songCount = visibleSongs.size,
                            albumArtUriString = first.albumArtUriString,
                            year = first.year,
                            dateAdded = first.dateAdded
                        )
                    }
                    if (resolvedAlbum != null) {
                        AlbumDetailUiState(
                            album = resolvedAlbum,
                            songs = visibleSongs.sortedWith(
                                compareBy<Song> { it.discNumber ?: 1 }
                                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                                    .thenBy { it.title.lowercase() }
                            ),
                            isLoading = false
                        )
                    } else {
                        AlbumDetailUiState(
                            error = context.getString(R.string.album_not_found),
                            isLoading = false
                        )
                    }
                }
                    .catch { e ->
                        emit(
                            AlbumDetailUiState(
                                error = context.getString(R.string.error_loading_album, e.localizedMessage ?: ""),
                                isLoading = false
                            )
                        )
                    }
                    .collect { newState ->
                        _uiState.value = newState
                    }

            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = context.getString(R.string.error_loading_album, e.localizedMessage ?: ""),
                        isLoading = false
                    )
                }
            }
        }
    }

    fun update(songs: List<Song>) {
        _uiState.update {
            it.copy(
                isLoading = false,
                songs = songs
            )
        }
    }

    private fun loadOnlineAlbumData(
        browseId: String,
        fallbackAlbum: Album? = null,
        fallbackSongs: List<Song> = emptyList()
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val result = withContext(Dispatchers.IO) {
                    editionHooks.fetchYoutubeAlbumDetails(browseId)
                }
                if (result != null) {
                    val albumModel = result.album
                    val songsModels = result.songs
                    val effectiveSongs = songsModels.ifEmpty { fallbackSongs }
                    val resolvedAlbum = albumModel ?: fallbackAlbum
                    if (songsModels.isNotEmpty()) {
                        musicRepository.insertYoutubeSongs(songsModels)
                    }
                    if (resolvedAlbum != null) {
                        val playlistId = SearchStateHolder.albumPlaylistIdMap[resolvedAlbum.id]
                        val liveSaved = SearchStateHolder.albumSavedStateMap[resolvedAlbum.id]
                        val savedInDb = liveSaved ?: withContext(Dispatchers.IO) {
                            musicDao.isAlbumInLibrary(resolvedAlbum.id) == true
                        }
                        _uiState.value = AlbumDetailUiState(
                            album = resolvedAlbum,
                            songs = effectiveSongs,
                            relatedSongs = result.relatedSongs,
                            relatedAlbums = result.relatedAlbums,
                            relatedArtists = result.relatedArtists,
                            isLoading = false,
                            error = null,
                            onlinePlaylistId = playlistId,
                            isSavedToYtmLibrary = savedInDb
                        )
                    } else {
                        _uiState.update { it.copy(error = "Failed to load online album", isLoading = false) }
                    }
                } else if (fallbackAlbum != null && fallbackSongs.isNotEmpty()) {
                    _uiState.value = AlbumDetailUiState(
                        album = fallbackAlbum,
                        songs = fallbackSongs,
                        isLoading = false,
                        error = null
                    )
                } else {
                    _uiState.update { it.copy(error = "Failed to load online album", isLoading = false) }
                }
            } catch (e: Exception) {
                if (fallbackAlbum != null && fallbackSongs.isNotEmpty()) {
                    _uiState.value = AlbumDetailUiState(
                        album = fallbackAlbum,
                        songs = fallbackSongs,
                        isLoading = false,
                        error = null
                    )
                } else {
                    _uiState.update { it.copy(error = e.localizedMessage, isLoading = false) }
                }
            }
        }
    }

    fun toggleSaveToYtmLibrary() {
        val playlistId = _uiState.value.onlinePlaylistId
        val albumId = _uiState.value.album?.id
        val tokens = albumId?.let { SearchStateHolder.albumFeedbackTokenMap[it] }
        val feedbackToken = if (!_uiState.value.isSavedToYtmLibrary) tokens?.first else tokens?.second
        if (playlistId == null && feedbackToken.isNullOrBlank()) return

        val nextSaved = !_uiState.value.isSavedToYtmLibrary
        _uiState.update { it.copy(isSavedToYtmLibrary = nextSaved) }
        viewModelScope.launch(Dispatchers.IO) {
            val ok = if (!feedbackToken.isNullOrBlank()) {
                editionHooks.sendYoutubeFeedback(listOf(feedbackToken))
            } else if (playlistId != null) {
                editionHooks.likeYoutubePlaylist(playlistId, nextSaved)
            } else {
                false
            }
            if (!ok) {
                _uiState.update { it.copy(isSavedToYtmLibrary = !nextSaved) }
            } else {
                if (albumId != null) {
                    SearchStateHolder.albumSavedStateMap[albumId] = nextSaved
                    runCatching { musicDao.setAlbumInLibrary(albumId, nextSaved) }
                }
                runCatching { editionHooks.syncYoutubeSavedAlbums() }
            }
        }
    }
}

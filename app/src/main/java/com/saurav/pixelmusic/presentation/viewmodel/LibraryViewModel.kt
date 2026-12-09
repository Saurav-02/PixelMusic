package com.saurav.pixelmusic.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

import com.saurav.pixelmusic.edition.EditionHooks
import kotlinx.coroutines.launch

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryStateHolder: LibraryStateHolder,
    private val editionHooks: EditionHooks
) : ViewModel() {

    val songsPagingFlow = libraryStateHolder.songsPagingFlow.cachedIn(viewModelScope)

    val onDeviceSongsPagingFlow = libraryStateHolder.onDeviceSongsPagingFlow.cachedIn(viewModelScope)

    val jamHistoryFlow = editionHooks.observeJamHistory()

    fun clearJamHistory() {
        viewModelScope.launch { editionHooks.clearJamHistory() }
    }

    fun removeJamHistoryItem(videoId: String) {
        viewModelScope.launch { editionHooks.removeJamHistoryItem(videoId) }
    }

    val albumsPagingFlow = libraryStateHolder.albumsPagingFlow.cachedIn(viewModelScope)

    val artistsPagingFlow = libraryStateHolder.artistsPagingFlow.cachedIn(viewModelScope)

    val favoritesPagingFlow = libraryStateHolder.favoritesPagingFlow.cachedIn(viewModelScope)

    val favoriteSongCountFlow = libraryStateHolder.favoriteSongCountFlow

    val isLoadingLibrary = libraryStateHolder.isLoadingLibrary
}

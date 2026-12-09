package com.saurav.pixelmusic.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saurav.pixelmusic.data.repository.MusicRepository
import com.saurav.pixelmusic.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.stateIn

enum class ExternalServiceAccount {
    YOUTUBE,
    LASTFM
}

data class ExternalAccountUiModel(
    val service: ExternalServiceAccount,
    val title: String,
    val accountLabel: String,
    val syncedContentLabel: String,
    val isLoggingOut: Boolean
)

data class AccountsUiState(
    val connectedAccounts: List<ExternalAccountUiModel> = emptyList(),
    val disconnectedServices: List<ExternalServiceAccount> = emptyList(),
    val userName: String? = null,
    val lastHistoryReport: String? = null
)

@HiltViewModel
class AccountsViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val datastoreRepository: com.saurav.pixelmusic.data.remote.youtube.DatastoreRepository,
    private val syncManager: com.saurav.pixelmusic.data.worker.SyncManager,
    private val youtubeLibrarySyncManager: com.saurav.pixelmusic.data.worker.YouTubeLibrarySyncManager,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val lastFmWebSessionStore: com.saurav.pixelmusic.data.lastfm.LastFmWebSessionStore,
    @ApplicationContext private val context: Context
) : ViewModel() {

    val isSyncing = syncManager.isSyncing

    fun syncLibrary() {
        viewModelScope.launch {
            launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { youtubeLibrarySyncManager.syncNow() }
            }
            syncManager.fullSync()
        }
    }

    private val loggingOutServices = MutableStateFlow<Set<ExternalServiceAccount>>(emptySet())

    private val youtubeStateFlow = combine(
        datastoreRepository.cookies.map { it.toRawCookie().isNotEmpty() }.distinctUntilChanged(),
        com.saurav.pixelmusic.data.database.youtube.AppDatabase.getInstance(context).playlistRepository().observeAll().map { it.size }
    ) { connected, playlistCount ->
        connected to playlistCount
    }

    private val lastfmStateFlow = combine(
        lastFmWebSessionStore.isLoggedInFlow,
        userPreferencesRepository.lastfmUsernameFlow,
        userPreferencesRepository.lastfmScrobblingEnabledFlow
    ) { loggedIn, username, enabled ->
        Triple(loggedIn, username, enabled)
    }

    val uiState: StateFlow<AccountsUiState> = combine(
        youtubeStateFlow,
        lastfmStateFlow,
        loggingOutServices,
        datastoreRepository.ytUsername,
        com.saurav.pixelmusic.data.remote.youtube.YoutubeHelper.lastHistoryReportStatus
    ) { (youtubeConnected, youtubePlaylistCount), (lastfmConnected, lastfmUsername, lastfmScrobbleEnabled), activeLogouts, ytName, lastHistoryReport ->

        val calculatedUserName = when {
            youtubeConnected && ytName.isNotBlank() -> ytName
            else -> null
        }

        val connectedAccounts = buildList {
            if (youtubeConnected) {
                add(
                    ExternalAccountUiModel(
                        service = ExternalServiceAccount.YOUTUBE,
                        title = "YouTube Client",
                        accountLabel = if (ytName.isNotBlank()) ytName else "YouTube session connected",
                        syncedContentLabel = formatCount(
                            count = youtubePlaylistCount,
                            singular = "synced playlist",
                            plural = "synced playlists"
                        ),
                        isLoggingOut = ExternalServiceAccount.YOUTUBE in activeLogouts
                    )
                )
            }
            if (lastfmConnected) {
                add(
                    ExternalAccountUiModel(
                        service = ExternalServiceAccount.LASTFM,
                        title = "Last.fm",
                        accountLabel = if (lastfmUsername.isNotBlank()) lastfmUsername else "Last.fm session connected",
                        syncedContentLabel = if (lastfmScrobbleEnabled) "Scrobbling enabled" else "Scrobbling disabled",
                        isLoggingOut = ExternalServiceAccount.LASTFM in activeLogouts
                    )
                )
            }
        }

        val disconnectedServices = buildList {
            if (!youtubeConnected) add(ExternalServiceAccount.YOUTUBE)
            if (!lastfmConnected) add(ExternalServiceAccount.LASTFM)
        }

        AccountsUiState(
            connectedAccounts = connectedAccounts,
            disconnectedServices = disconnectedServices,
            userName = calculatedUserName,
            lastHistoryReport = lastHistoryReport
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState())

    fun logout(service: ExternalServiceAccount) {
        if (service in loggingOutServices.value) return

        viewModelScope.launch {
            loggingOutServices.update { it + service }
            try {
                runCatching {
                    when (service) {
                        ExternalServiceAccount.YOUTUBE -> {
                            // Removes the active YouTube account; if another
                            // account remains it is promoted and becomes active.
                            val active = datastoreRepository.activeYtAccount.first()
                            val remaining = datastoreRepository.removeYtAccount(active)
                            if (remaining) {
                                val nextSlot = datastoreRepository.activeYtAccount.first()
                                val nextCookie = datastoreRepository.ytRawCookies(nextSlot)
                                val nextDataSync = datastoreRepository.ytDataSyncId(nextSlot)
                                val nextVisitor = datastoreRepository.ytVisitorData(nextSlot)
                                saurav.shru.pixelmusic.innertube.YouTube.cookie = nextCookie.ifBlank { null }
                                saurav.shru.pixelmusic.innertube.YouTube.dataSyncId = nextDataSync.ifBlank { null }
                                saurav.shru.pixelmusic.innertube.YouTube.visitorData = nextVisitor.ifBlank { null }
                                if (nextCookie.isNotBlank()) {
                                    saurav.shru.pixelmusic.innertube.YouTube.snapshotAccountAuth(
                                        cookie = nextCookie,
                                        visitorData = nextVisitor.ifBlank { null },
                                        dataSyncId = nextDataSync.ifBlank { null },
                                    )
                                } else {
                                    saurav.shru.pixelmusic.innertube.YouTube.clearAccountAuthSnapshot()
                                }
                            } else {
                                saurav.shru.pixelmusic.innertube.YouTube.cookie = null
                                saurav.shru.pixelmusic.innertube.YouTube.dataSyncId = null
                                saurav.shru.pixelmusic.innertube.YouTube.visitorData = null
                                saurav.shru.pixelmusic.innertube.YouTube.clearAccountAuthSnapshot()
                                com.saurav.pixelmusic.data.database.youtube.AppDatabase.clearDownloads(context)
                            }
                            com.saurav.pixelmusic.utils.InnerTubeXPlayer.onAccountSessionChanged()
                        }
                        ExternalServiceAccount.LASTFM -> {
                            lastFmWebSessionStore.clear()
                            userPreferencesRepository.setLastfmSession("")
                            userPreferencesRepository.setLastfmUsername("")
                            com.saurav.pixelmusic.data.lastfm.LastFM.sessionKey = null
                        }
                    }
                }
            } finally {
                loggingOutServices.update { it - service }
            }
        }
    }

    private fun formatCount(count: Int, singular: String, plural: String): String {
        return if (count == 1) {
            "1 $singular"
        } else {
            "$count $plural"
        }
    }
}


package com.saurav.pixelmusic.data.service.auto

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.model.Lyrics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AutoLyricsScreen(
    carContext: CarContext,
    private val state: AutoCarSessionState
) : Screen(carContext) {

    private var isLoading: Boolean = true
    private var loadedMediaId: String? = null
    private var lyrics: Lyrics? = null
    private var activeSyncedIndex: Int = -1
    private var loadLyricsJob: Job? = null
    private var tickerJob: Job? = null

    private val stateListener: () -> Unit = {
        val currentId = state.currentMediaItem()?.mediaId
        if (currentId != loadedMediaId) {
            loadCurrentLyrics()
        } else {
            updateActiveSyncedIndex()
            invalidate()
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                state.addStateListener(stateListener)
                loadCurrentLyrics()
                startActiveLineTicker()
            }

            override fun onStop(owner: LifecycleOwner) {
                state.removeStateListener(stateListener)
                loadLyricsJob?.cancel()
                loadLyricsJob = null
                tickerJob?.cancel()
                tickerJob = null
            }
        })
    }

    private fun loadCurrentLyrics() {
        loadLyricsJob?.cancel()
        val mediaId = state.currentMediaItem()?.mediaId
        loadedMediaId = mediaId
        if (mediaId.isNullOrBlank()) {
            lyrics = null
            activeSyncedIndex = -1
            isLoading = false
            invalidate()
            return
        }

        isLoading = true
        invalidate()
        loadLyricsJob = state.sessionScope.launch {
            val loaded = state.loadLyricsForMediaId(mediaId)
            if (loadedMediaId != mediaId) return@launch
            lyrics = loaded
            updateActiveSyncedIndex()
            isLoading = false
            invalidate()
        }
    }

    private fun startActiveLineTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = state.sessionScope.launch {
            while (isActive) {
                val browser = state.currentBrowser()
                if (browser?.isPlaying == true) {
                    val previous = activeSyncedIndex
                    updateActiveSyncedIndex()
                    if (activeSyncedIndex != previous) {
                        invalidate()
                    }
                    delay(500L)
                } else {
                    delay(1200L)
                }
            }
        }
    }

    private fun updateActiveSyncedIndex() {
        val synced = lyrics?.synced
        val posMs = state.currentBrowser()?.currentPosition?.toInt() ?: return
        activeSyncedIndex = if (!synced.isNullOrEmpty()) {
            synced.indexOfLast { it.time <= posMs }
        } else {
            -1
        }
    }

    override fun onGetTemplate(): Template {
        val songTitle = state.currentMediaItem()?.mediaMetadata?.title?.toString()
            ?.takeIf { it.isNotBlank() } ?: "Lyrics"

        val onPlayerIcon = CarIcon.Builder(
            IconCompat.createWithResource(carContext, R.drawable.ic_aod_lyrics)
        ).build()

        val toggleTitle = if (state.lyricsOnPlayerEnabled) "Player: ON" else "Player: OFF"
        val toggleOnPlayerAction = Action.Builder()
            .setTitle(toggleTitle)
            .setIcon(onPlayerIcon)
            .setOnClickListener {
                val nextState = !state.lyricsOnPlayerEnabled
                state.setLyricsOnPlayerEnabled(nextState)
                CarToast.makeText(
                    carContext,
                    if (nextState) "Lyrics on the player are on." else "Lyrics on the player are off.",
                    CarToast.LENGTH_SHORT
                ).show()
                invalidate()
            }
            .build()

        @Suppress("DEPRECATION")
        val builder = ListTemplate.Builder()
            .setHeaderAction(Action.BACK)
            .setTitle(songTitle)
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(toggleOnPlayerAction)
                    .build()
            )
            .setLoading(isLoading)

        if (!isLoading) {
            val listLimit = runCatching {
                carContext.getCarService(ConstraintManager::class.java)
                    .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
            }.getOrDefault(50).coerceIn(1, 80)

            val listBuilder = ItemList.Builder()
                .setNoItemsMessage("No lyrics available for this track")

            val synced = lyrics?.synced
            val plain = lyrics?.plain

            if (!synced.isNullOrEmpty()) {
                val windowStart = (activeSyncedIndex - 3).coerceAtLeast(0)
                val visibleLines = synced.drop(windowStart).take(listLimit)
                val activeWaveIcon = CarIcon.Builder(
                    IconCompat.createWithResource(carContext, R.drawable.outline_graph_1_24)
                ).build()

                visibleLines.forEachIndexed { offset, line ->
                    val actualIndex = windowStart + offset
                    val rowBuilder = Row.Builder()
                        .setTitle(line.line.ifBlank { "♪" })
                        .setOnClickListener {
                            state.seekTo(line.time.toLong())
                            activeSyncedIndex = actualIndex
                            invalidate()
                        }
                    if (actualIndex == activeSyncedIndex) {
                        rowBuilder.setImage(activeWaveIcon, Row.IMAGE_TYPE_ICON)
                    }
                    listBuilder.addItem(rowBuilder.build())
                }
            } else if (!plain.isNullOrEmpty()) {
                plain.filter { it.isNotBlank() }
                    .take(listLimit)
                    .forEach { line ->
                        listBuilder.addItem(
                            Row.Builder()
                                .setTitle(line)
                                .build()
                        )
                    }
            }

            builder.setSingleList(listBuilder.build())
        }

        return builder.build()
    }
}

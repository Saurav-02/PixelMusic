package com.saurav.pixelmusic.data.service.auto

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.media.model.MediaPlaybackTemplate
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.saurav.pixelmusic.R

class AutoNowPlayingScreen(
    carContext: CarContext,
    private val state: AutoCarSessionState
) : Screen(carContext) {

    private val stateListener: () -> Unit = { invalidate() }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                state.addStateListener(stateListener)
            }

            override fun onStop(owner: LifecycleOwner) {
                state.removeStateListener(stateListener)
            }
        })
    }

    override fun onGetTemplate(): Template {
        val lyricsIcon = CarIcon.Builder(
            IconCompat.createWithResource(carContext, R.drawable.ic_aod_lyrics)
        ).build()

        val lyricsAction = Action.Builder()
            .setTitle("Lyrics")
            .setIcon(lyricsIcon)
            .setOnClickListener {
                if (screenManager.top !is AutoLyricsScreen) {
                    state.pushScreenSafely(screenManager, AutoLyricsScreen(carContext, state))
                }
            }
            .build()

        val meta = state.currentMediaItem()?.mediaMetadata
        val title = meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: "Now Playing"

        // MediaPlaybackTemplate requires Car App API 8+; provide a clean fallback for older hosts.
        if (carContext.carAppApiLevel < 8) {
            val artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown artist"
            val isPlaying = state.currentBrowser()?.isPlaying == true
            val paneBuilder = Pane.Builder()
                .addRow(
                    Row.Builder()
                        .setTitle(title)
                        .addText(artist)
                        .build()
                )
                .addAction(
                    Action.Builder()
                        .setTitle(if (isPlaying) "Pause" else "Play")
                        .setBackgroundColor(CarColor.PRIMARY)
                        .setOnClickListener {
                            state.togglePlayPause()
                            invalidate()
                        }
                        .build()
                )
                .addAction(
                    Action.Builder()
                        .setTitle("Next")
                        .setOnClickListener {
                            state.skipToNext()
                            invalidate()
                        }
                        .build()
                )

            @Suppress("DEPRECATION")
            return PaneTemplate.Builder(paneBuilder.build())
                .setHeaderAction(Action.BACK)
                .setTitle("Now Playing")
                .setActionStrip(ActionStrip.Builder().addAction(lyricsAction).build())
                .build()
        }

        val header = Header.Builder()
            .setStartHeaderAction(Action.BACK)
            .addEndHeaderAction(lyricsAction)
            .setTitle(title)
            .build()

        return MediaPlaybackTemplate.Builder()
            .setHeader(header)
            .build()
    }
}

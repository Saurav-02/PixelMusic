package com.saurav.pixelmusic.edition

import android.os.SystemClock
import com.saurav.pixelmusic.data.remote.youtube.UmihiHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import saurav.shru.pixelmusic.innertube.PlaybackAuthState
import saurav.shru.pixelmusic.innertube.YouTube
import saurav.shru.pixelmusic.innertube.models.response.PlayerResponse.PlaybackTracking
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class YouTubePlayReporter(
    private val scope: () -> CoroutineScope,
    private val positionMs: () -> Long,
    private val authStateProvider: () -> PlaybackAuthState,
    private val onReportStatus: (step: String, outcome: String, videoId: String, heardMs: Long, authState: PlaybackAuthState) -> Unit,
) {
    var isEnabled = true
        set(value) {
            field = value
            if (!value) drop()
        }

    var countAfterMs = DEFAULT_COUNT_AFTER_MS

    private val network = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val offeredTracking = ConcurrentHashMap<String, OfferedTracking>()
    private var listen: Listen? = null

    fun offerTracking(videoId: String, tracking: PlaybackTracking?) {
        tracking ?: return
        val now = SystemClock.elapsedRealtime()
        offeredTracking.values.removeIf { now - it.offeredAt > TRACKING_FRESH_MS }
        offeredTracking[videoId] = OfferedTracking(tracking, now)
    }

    fun onSongStart(videoId: String?, durationMs: Long, isLocal: Boolean = false, atMs: Long = positionMs()) {
        onSongStop()
        if (!isEnabled || videoId.isNullOrBlank() || isLocal) return
        val lengthMs = durationMs.coerceAtLeast(0L)
        listen = Listen(videoId, lengthMs, trackingFor(videoId, authStateProvider()))
        resume(atMs)
    }

    fun onPlayingChanged(
        isPlaying: Boolean,
        videoId: String?,
        durationMs: Long,
        isLocal: Boolean = false,
        outgoingPositionMs: Long? = null,
    ) {
        if (listen != null && (isLocal || videoId.isNullOrBlank() || videoId != listen?.videoId)) {
            onSongStop(outgoingPositionMs ?: positionMs())
        }
        when {
            !isPlaying -> pause()
            listen == null -> onSongStart(videoId, durationMs, isLocal)
            else -> {
                if (durationMs > 0L && (listen?.lengthMs ?: 0L) <= 0L) {
                    listen?.lengthMs = durationMs
                }
                resume()
            }
        }
    }

    fun onJump(fromMs: Long, toMs: Long, sameSong: Boolean) {
        val listen = listen ?: return
        if (listen.runningSince == 0L) return
        listen.timer?.cancel()
        endStretch(listen, fromMs)
        if (sameSong) startStretch(listen, toMs)
    }

    fun onSongStop(endPositionMs: Long = positionMs()) {
        val listen = listen ?: return
        this.listen = null
        listen.timer?.cancel()
        endStretch(listen, endPositionMs)
        if (listen.counted) report(listen, final = true) else listen.tracking.cancel()
    }

    private fun drop() {
        val listen = listen ?: return
        this.listen = null
        listen.timer?.cancel()
        listen.tracking.cancel()
    }

    private fun resume(atMs: Long = positionMs()) {
        val listen = listen ?: return
        if (listen.runningSince == 0L) startStretch(listen, atMs)
    }

    private fun pause() {
        val listen = listen ?: return
        listen.timer?.cancel()
        endStretch(listen, positionMs())
    }

    private fun startStretch(listen: Listen, atMs: Long) {
        listen.runningSince = SystemClock.elapsedRealtime()
        listen.stretchStartMs = atMs
        val dueAtHeardMs = if (listen.counted) listen.reportedAtHeardMs + WATCHTIME_EVERY_MS else countAfterMs
        listen.timer = scope().launch {
            delay((dueAtHeardMs - listen.heardMs).coerceAtLeast(0))
            val nowMs = positionMs()
            endStretch(listen, nowMs)
            report(listen, final = false)
            startStretch(listen, nowMs)
        }
    }

    private fun endStretch(listen: Listen, atMs: Long) {
        if (listen.runningSince == 0L) return
        listen.heardMs += SystemClock.elapsedRealtime() - listen.runningSince
        listen.runningSince = 0
        if (atMs > listen.stretchStartMs) listen.unsent += Stretch(listen.stretchStartMs, atMs)
    }

    private fun report(listen: Listen, final: Boolean) {
        val sendsPlay = !listen.counted
        listen.counted = true
        listen.reportedAtHeardMs = listen.heardMs
        val heardMsSnapshot = listen.heardMs
        val heardSecStr = seconds(heardMsSnapshot)
        val watchtime = listen.unsent.takeIf { it.isNotEmpty() }?.let { watchtimeParams(listen, it, final) }
        listen.unsent.clear()
        val previous = listen.sending
        val sessionAuthState = authStateProvider()
        listen.sending = network.launch {
            previous?.join()
            val tracking = listen.tracking.await()
            if (tracking == null) {
                UmihiHelper.printe("YtHistory: aborting report — playbackTracking resolved to null for ${listen.videoId}")
                onReportStatus("tracking", "null (player failed)", listen.videoId, heardMsSnapshot, sessionAuthState)
                return@launch
            }
            val playUrl = tracking.videostatsPlaybackUrl?.baseUrl
            val watchtimeUrl = tracking.videostatsWatchtimeUrl?.baseUrl
            if (sendsPlay) {
                UmihiHelper.printd("YtHistory: session videoId=${listen.videoId} source=webremix cpn=${listen.cpn} heard=${heardSecStr}s")
                UmihiHelper.printd("YtHistory: raw playbackUrl=${playUrl ?: "<null>"}")
                UmihiHelper.printd("YtHistory: raw watchtimeUrl=${watchtimeUrl ?: "<null>"}")
            }
            if (sendsPlay && playUrl != null) {
                YouTube.registerPlayback(
                    playbackTracking = playUrl,
                    cpn = listen.cpn,
                    authState = sessionAuthState,
                ).onFailure {
                    UmihiHelper.printe("YtHistory: playback (webremix) failed for ${listen.videoId} heard=${heardSecStr}s: ${it.message}")
                    onReportStatus("playback", "err: ${it.message}", listen.videoId, heardMsSnapshot, sessionAuthState)
                }.onSuccess { resp ->
                    val finalUrl = resp.call.request.url.toString()
                    UmihiHelper.printd("YtHistory: playback (webremix) HTTP ${resp.status.value} heard=${heardSecStr}s finalUrl=$finalUrl")
                    onReportStatus("playback", "HTTP ${resp.status.value}", listen.videoId, heardMsSnapshot, sessionAuthState)
                }
            }
            if (watchtime != null && watchtimeUrl != null) {
                val step = if (final) "watchtime(final)" else "watchtime"
                YouTube.reportWatchtime(
                    watchtimeTracking = watchtimeUrl,
                    cpn = listen.cpn,
                    customParams = watchtime,
                    authState = sessionAuthState,
                ).onFailure {
                    UmihiHelper.printe("YtHistory: $step (webremix) failed for ${listen.videoId} heard=${heardSecStr}s: ${it.message}")
                    onReportStatus(step, "err: ${it.message}", listen.videoId, heardMsSnapshot, sessionAuthState)
                }.onSuccess { resp ->
                    val finalUrl = resp.call.request.url.toString()
                    UmihiHelper.printd("YtHistory: $step (webremix) HTTP ${resp.status.value} heard=${heardSecStr}s finalUrl=$finalUrl")
                    onReportStatus(step, "HTTP ${resp.status.value}", listen.videoId, heardMsSnapshot, sessionAuthState)
                }
            }
        }
    }

    private fun trackingFor(videoId: String, authState: PlaybackAuthState): Deferred<PlaybackTracking?> {
        val offered = offeredTracking.remove(videoId)
        if (offered != null && SystemClock.elapsedRealtime() - offered.offeredAt <= TRACKING_FRESH_MS) {
            return CompletableDeferred(offered.tracking)
        }
        return network.async {
            repeat(TRACKING_TRIES) { attempt ->
                if (attempt > 0) delay(TRACKING_RETRY_MS * attempt)
                YouTube.playbackTrackingFor(videoId = videoId, authState = authState)?.let { return@async it }
            }
            null
        }
    }

    private fun watchtimeParams(listen: Listen, stretches: List<Stretch>, final: Boolean) = buildMap {
        put("st", stretches.joinToString(",") { seconds(it.fromMs) })
        put("et", stretches.joinToString(",") { seconds(it.toMs) })
        put("cmt", seconds(stretches.last().toMs))
        put("rt", seconds(SystemClock.elapsedRealtime() - listen.startedAt))
        put("state", if (final) "paused" else "playing")
        if (listen.lengthMs > 0) put("len", seconds(listen.lengthMs))
        if (final) put("final", "1")
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)

    companion object {
        const val DEFAULT_COUNT_AFTER_MS = 30_000L
        private const val WATCHTIME_EVERY_MS = 40_000L
        private const val TRACKING_FRESH_MS = 15 * 60_000L
        private const val TRACKING_TRIES = 3
        private const val TRACKING_RETRY_MS = 5_000L
    }
}

private class Listen(
    val videoId: String,
    var lengthMs: Long,
    val tracking: Deferred<PlaybackTracking?>,
) {
    val cpn = YouTube.newPlaybackNonce()
    val startedAt = SystemClock.elapsedRealtime()
    var heardMs = 0L
    var runningSince = 0L
    var stretchStartMs = 0L
    val unsent = mutableListOf<Stretch>()
    var counted = false
    var reportedAtHeardMs = 0L
    var timer: Job? = null
    var sending: Job? = null
}

private class Stretch(val fromMs: Long, val toMs: Long)

private class OfferedTracking(val tracking: PlaybackTracking, val offeredAt: Long)

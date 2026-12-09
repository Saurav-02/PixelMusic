package com.saurav.pixelmusic.presentation.components

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurav.pixelmusic.R
import com.saurav.pixelmusic.data.media.RingtoneTrimmer
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.ui.theme.GoogleSansRounded
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import java.io.File
import java.util.Locale

private const val MIN_RINGTONE_DURATION_MS = 5_000L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RingtoneTrimmerSheet(
    visible: Boolean,
    song: Song,
    onPauseMainPlayer: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    val totalDurationMs = remember(song) { song.duration.coerceAtLeast(10_000L) }
    val minRangeFraction = remember(totalDurationMs) {
        (MIN_RINGTONE_DURATION_MS.toFloat() / totalDurationMs.toFloat()).coerceIn(0.02f, 0.5f)
    }

    var startMs by remember(song.id) {
        val defaultStart = if (totalDurationMs > 60_000L) (totalDurationMs * 0.25f).toLong() else 0L
        mutableLongStateOf(defaultStart)
    }
    var endMs by remember(song.id) {
        val defaultStart = if (totalDurationMs > 60_000L) (totalDurationMs * 0.25f).toLong() else 0L
        mutableLongStateOf((defaultStart + 30_000L).coerceAtMost(totalDurationMs))
    }

    var waveform by remember(song.id) { mutableStateOf<List<Float>>(emptyList()) }
    var isLoadingWaveform by remember(song.id) { mutableStateOf(true) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewPositionMs by remember { mutableLongStateOf(startMs) }
    var isSaving by remember { mutableStateOf(false) }
    var saveProgress by remember { mutableFloatStateOf(0f) }
    var showWriteSettingsDialog by remember { mutableStateOf(false) }

    val mediaPlayer = remember(song.id) { MediaPlayer() }
    var mediaPlayerPrepared by remember(song.id) { mutableStateOf(false) }

    LaunchedEffect(song.id) {
        isLoadingWaveform = true
        waveform = RingtoneTrimmer.extractWaveform(context, song, barCount = 84)
        isLoadingWaveform = false
    }

    DisposableEffect(song.id) {
        val prepared = runCatching {
            val file = song.path.takeIf { it.isNotBlank() }?.let(::File)
            if (file != null && file.exists()) {
                mediaPlayer.setDataSource(file.absolutePath)
            } else {
                mediaPlayer.setDataSource(context, Uri.parse(song.contentUriString))
            }
            mediaPlayer.prepare()
            true
        }.getOrDefault(false)
        mediaPlayerPrepared = prepared

        onDispose {
            runCatching {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
                mediaPlayer.release()
            }
        }
    }

    LaunchedEffect(isPreviewPlaying, startMs, endMs, mediaPlayerPrepared) {
        if (!isPreviewPlaying || !mediaPlayerPrepared) return@LaunchedEffect
        onPauseMainPlayer()
        runCatching {
            mediaPlayer.seekTo(startMs.toInt())
            mediaPlayer.start()
        }
        while (isPreviewPlaying) {
            val pos = runCatching { mediaPlayer.currentPosition.toLong() }.getOrDefault(startMs)
            previewPositionMs = pos.coerceIn(startMs, endMs)
            if (pos >= endMs) {
                runCatching { mediaPlayer.seekTo(startMs.toInt()) }
                previewPositionMs = startMs
            }
            delay(50)
        }
    }

    fun stopPreview() {
        isPreviewPlaying = false
        runCatching {
            if (mediaPlayerPrepared && mediaPlayer.isPlaying) {
                mediaPlayer.pause()
            }
        }
    }

    fun applyDurationPreset(durationMs: Long) {
        val clampedDuration = durationMs.coerceAtMost(totalDurationMs)
        val newStart = if (startMs + clampedDuration <= totalDurationMs) {
            startMs
        } else {
            (totalDurationMs - clampedDuration).coerceAtLeast(0L)
        }
        startMs = newStart
        endMs = (newStart + clampedDuration).coerceAtMost(totalDurationMs)
        previewPositionMs = startMs
        if (isPreviewPlaying && mediaPlayerPrepared) {
            runCatching { mediaPlayer.seekTo(startMs.toInt()) }
        }
    }

    fun startTrimAndApply() {
        if (isSaving) return
        if (!Settings.System.canWrite(context)) {
            showWriteSettingsDialog = true
            return
        }
        stopPreview()
        scope.launch {
            isSaving = true
            saveProgress = 0f
            val result = RingtoneTrimmer.trimAndSetRingtone(
                context = context,
                song = song,
                startMs = startMs,
                endMs = endMs,
                onProgress = { saveProgress = it }
            )
            isSaving = false
            result.onSuccess {
                PixelToast.show(
                    context,
                    context.getString(
                        R.string.ringtone_set_success,
                        formatRingtoneTime(startMs),
                        formatRingtoneTime(endMs)
                    ),
                    type = PixelToastType.SUCCESS
                )
                onDismiss()
            }.onFailure {
                PixelToast.show(
                    context,
                    context.getString(R.string.ringtone_set_failed),
                    type = PixelToastType.ERROR
                )
            }
        }
    }

    if (showWriteSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showWriteSettingsDialog = false },
            icon = { Icon(Icons.Rounded.Notifications, contentDescription = null) },
            title = { Text(stringResource(R.string.ringtone_permission_title)) },
            text = { Text(stringResource(R.string.ringtone_permission_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showWriteSettingsDialog = false
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }
                ) {
                    Text(stringResource(R.string.ringtone_permission_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showWriteSettingsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val cardShape = AbsoluteSmoothCornerShape(
        cornerRadiusTL = 22.dp,
        smoothnessAsPercentTL = 60,
        cornerRadiusTR = 22.dp,
        smoothnessAsPercentTR = 60,
        cornerRadiusBL = 22.dp,
        smoothnessAsPercentBL = 60,
        cornerRadiusBR = 22.dp,
        smoothnessAsPercentBR = 60
    )

    SmoothModalBottomSheet(
        onDismissRequest = {
            if (!isSaving) {
                stopPreview()
                onDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        val smoothDismiss = LocalSmoothDismiss.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Song Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SmartImage(
                    model = song.albumArtUriString,
                    contentDescription = song.title,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop,
                    placeholderResId = R.drawable.rounded_music_note_24
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ringtone_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = GoogleSansRounded,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${song.title} • ${song.displayArtist}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(
                        text = formatRingtoneTime(endMs - startMs),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = GoogleSansRounded,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Waveform + Range Selection Card
            Surface(
                shape = cardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val activeBarColor = MaterialTheme.colorScheme.primary
                    val inactiveBarColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                    val playheadColor = MaterialTheme.colorScheme.tertiary

                    val startFraction = (startMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                    val endFraction = (endMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                    val playheadFraction = (previewPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isLoadingWaveform) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        } else {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val bars = waveform.ifEmpty { List(84) { 0.4f } }
                                val count = bars.size
                                val slotWidth = size.width / count
                                val barWidth = (slotWidth * 0.56f).coerceAtLeast(2.dp.toPx())
                                val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

                                bars.forEachIndexed { index, amp ->
                                    val barFrac = index.toFloat() / (count - 1).coerceAtLeast(1)
                                    val inRange = barFrac in startFraction..endFraction
                                    val barHeight = (size.height * amp).coerceAtLeast(8.dp.toPx())
                                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                                    val top = (size.height - barHeight) / 2f

                                    drawRoundRect(
                                        color = if (inRange) activeBarColor else inactiveBarColor,
                                        topLeft = Offset(left, top),
                                        size = Size(barWidth, barHeight),
                                        cornerRadius = corner
                                    )
                                }

                                if (isPreviewPlaying) {
                                    val x = playheadFraction * size.width
                                    drawLine(
                                        color = playheadColor,
                                        start = Offset(x, 0f),
                                        end = Offset(x, size.height),
                                        strokeWidth = 3.dp.toPx()
                                    )
                                }
                            }
                        }
                    }

                    RangeSlider(
                        value = startFraction..endFraction,
                        onValueChange = { range ->
                            val newStartFrac = range.start.coerceIn(0f, 1f - minRangeFraction)
                            val newEndFrac = range.endInclusive.coerceAtLeast(newStartFrac + minRangeFraction).coerceAtMost(1f)
                            startMs = (newStartFrac * totalDurationMs).toLong()
                            endMs = (newEndFrac * totalDurationMs).toLong()
                            if (previewPositionMs !in startMs..endMs) {
                                previewPositionMs = startMs
                            }
                        },
                        valueRange = 0f..1f,
                        enabled = !isSaving
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = formatRingtoneTime(startMs),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Text(
                            text = stringResource(
                                R.string.ringtone_clip_length_format,
                                ((endMs - startMs) / 1000L).toInt()
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = formatRingtoneTime(endMs),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Quick Duration Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val selectedSeconds = ((endMs - startMs) / 1000L).toInt()
                listOf(15, 30, 45, 60).forEach { seconds ->
                    val isSelected = selectedSeconds == seconds
                    FilterChip(
                        selected = isSelected,
                        enabled = !isSaving && totalDurationMs >= seconds * 1000L,
                        onClick = { applyDurationPreset(seconds * 1000L) },
                        label = {
                            Text(
                                text = "${seconds}s",
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Preview + Set Ringtone Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    enabled = mediaPlayerPrepared && !isSaving,
                    onClick = {
                        if (isPreviewPlaying) stopPreview() else isPreviewPlaying = true
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(0.42f)
                        .height(54.dp)
                ) {
                    Icon(
                        painter = painterResource(
                            if (isPreviewPlaying) R.drawable.rounded_pause_filled_24 else R.drawable.rounded_play_arrow_filled_24
                        ),
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (isPreviewPlaying) R.string.ringtone_stop_preview else R.string.ringtone_preview
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    enabled = !isSaving,
                    onClick = { startTrimAndApply() },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(0.58f)
                        .height(54.dp)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            progress = { saveProgress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ringtone_setting_progress))
                    } else {
                        Icon(Icons.Rounded.Notifications, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.ringtone_set_action),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun formatRingtoneTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

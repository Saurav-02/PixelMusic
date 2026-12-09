package com.saurav.pixelmusic.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.saurav.pixelmusic.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object RingtoneTrimmer {

    suspend fun extractWaveform(
        context: Context,
        song: Song,
        barCount: Int = 84
    ): List<Float> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (!setDataSource(context, extractor, song)) {
                return@withContext fallbackWaveform(barCount)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                return@withContext fallbackWaveform(barCount)
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                song.duration * 1000L
            }
            if (durationUs <= 0L) {
                return@withContext fallbackWaveform(barCount)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val amplitudes = FloatArray(barCount)
            val stepUs = durationUs / barCount

            for (bar in 0 until barCount) {
                val targetUs = bar * stepUs
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()

                var peak = 0f
                var decodedFrames = 0
                var sawInputEos = false
                var attempts = 0

                while (decodedFrames < 4 && attempts < 18) {
                    attempts++
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(4_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 4_000)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.asShortBuffer()
                            var sumAbs = 0L
                            val count = shortBuf.remaining()
                            val stride = max(1, count / 64)
                            var sampled = 0
                            var pos = 0
                            while (pos < count) {
                                sumAbs += abs(shortBuf.get(pos).toInt()).toLong()
                                sampled++
                                pos += stride
                            }
                            if (sampled > 0) {
                                val avg = (sumAbs.toFloat() / sampled) / 32768f
                                if (avg > peak) peak = avg
                            }
                            decodedFrames++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
                amplitudes[bar] = peak
            }

            val maxAmp = amplitudes.maxOrNull()?.takeIf { it > 0.01f } ?: 1f
            amplitudes.map { (it / maxAmp).coerceIn(0.12f, 1f) }
        } catch (e: Exception) {
            Timber.w(e, "Waveform extraction failed, using fallback")
            fallbackWaveform(barCount)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun trimAndSetRingtone(
        context: Context,
        song: Song,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit
    ): Result<Uri> = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        try {
            val safeStartMs = startMs.coerceAtLeast(0L)
            val safeEndMs = endMs.coerceAtLeast(safeStartMs + 1_000L)
            tempFile = File(context.cacheDir, "ringtone_trim_${System.currentTimeMillis()}.m4a")

            val trimmed = trimAudioToM4a(
                context = context,
                song = song,
                outputFile = tempFile,
                startUs = safeStartMs * 1000L,
                endUs = safeEndMs * 1000L,
                onProgress = onProgress
            )

            if (!trimmed || !tempFile.exists() || tempFile.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("Failed to trim audio file"))
            }

            onProgress(0.92f)
            val ringtoneUri = insertRingtoneIntoMediaStore(
                context = context,
                song = song,
                trimmedFile = tempFile,
                durationMs = safeEndMs - safeStartMs
            ) ?: return@withContext Result.failure(IllegalStateException("Failed to save ringtone to MediaStore"))

            RingtoneManager.setActualDefaultRingtoneUri(
                context,
                RingtoneManager.TYPE_RINGTONE,
                ringtoneUri
            )
            onProgress(1f)
            Result.success(ringtoneUri)
        } catch (e: Exception) {
            Timber.e(e, "Failed to set ringtone")
            Result.failure(e)
        } finally {
            runCatching { tempFile?.delete() }
        }
    }

    private fun trimAudioToM4a(
        context: Context,
        song: Song,
        outputFile: File,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        val extractor = MediaExtractor()
        return try {
            if (!setDataSource(context, extractor, song)) return false

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) return false

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val isAlreadyAacMp4 = mime == MediaFormat.MIMETYPE_AUDIO_AAC &&
                (song.path.endsWith(".m4a", ignoreCase = true) ||
                    song.path.endsWith(".mp4", ignoreCase = true) ||
                    song.path.endsWith(".aac", ignoreCase = true))

            if (isAlreadyAacMp4) {
                val fastCopied = runCatching {
                    fastMuxAacRange(extractor, inputFormat, outputFile, startUs, endUs, onProgress)
                }.getOrDefault(false)
                if (fastCopied) return true
            }

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            transcodeRangeToM4a(extractor, inputFormat, outputFile, startUs, endUs, onProgress)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun fastMuxAacRange(
        extractor: MediaExtractor,
        inputFormat: MediaFormat,
        outputFile: File,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        return try {
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val trackIdx = muxer.addTrack(inputFormat)
            muxer.start()
            muxerStarted = true

            val maxBufSize = if (inputFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                max(64 * 1024, inputFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            } else {
                256 * 1024
            }
            val buffer = ByteBuffer.allocate(maxBufSize)
            val bufferInfo = MediaCodec.BufferInfo()
            val totalRangeUs = max(1L, endUs - startUs)
            var basePtsUs = -1L

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTime = extractor.sampleTime
                if (sampleTime > endUs) break

                if (sampleTime >= startUs) {
                    if (basePtsUs < 0L) basePtsUs = sampleTime
                    bufferInfo.presentationTimeUs = sampleTime - basePtsUs
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(trackIdx, buffer, bufferInfo)
                    val progress = ((sampleTime - startUs).toFloat() / totalRangeUs).coerceIn(0f, 0.9f)
                    onProgress(progress)
                }
                extractor.advance()
            }
            basePtsUs >= 0L
        } finally {
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun transcodeRangeToM4a(
        extractor: MediaExtractor,
        inputFormat: MediaFormat,
        outputFile: File,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        val inputMime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
        var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44100
        var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
        } else 2

        val decoder = MediaCodec.createDecoderByType(inputMime)
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val decodedFormat = decoder.outputFormat
            if (decodedFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                sampleRate = decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            }
            if (decodedFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                channelCount = decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            }

            val encodeFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channelCount
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrackIndex = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawDecoderEos = false
            var sawEncoderEos = false
            val totalRangeUs = max(1L, endUs - startUs)
            var encodedBasePtsUs = -1L

            while (!sawEncoderEos) {
                if (!sawInputEos) {
                    val inIdx = decoder.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        val sampleTime = extractor.sampleTime
                        if (sampleSize < 0 || sampleTime > endUs) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!sawDecoderEos) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000)
                    if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (outBuf != null && decInfo.size > 0 && decInfo.presentationTimeUs >= startUs && decInfo.presentationTimeUs <= endUs) {
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + decInfo.size)

                            if (encodedBasePtsUs < 0L) encodedBasePtsUs = decInfo.presentationTimeUs
                            val relativePtsUs = decInfo.presentationTimeUs - encodedBasePtsUs

                            var remaining = decInfo.size
                            while (remaining > 0) {
                                val encInIdx = encoder.dequeueInputBuffer(10_000)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx)
                                    if (encInBuf != null) {
                                        encInBuf.clear()
                                        val chunk = min(remaining, encInBuf.remaining())
                                        val oldLimit = outBuf.limit()
                                        outBuf.limit(outBuf.position() + chunk)
                                        encInBuf.put(outBuf)
                                        outBuf.limit(oldLimit)
                                        encoder.queueInputBuffer(encInIdx, 0, chunk, relativePtsUs, 0)
                                        remaining -= chunk
                                    } else {
                                        break
                                    }
                                }
                            }

                            val progress = ((decInfo.presentationTimeUs - startUs).toFloat() / totalRangeUs).coerceIn(0f, 0.9f)
                            onProgress(progress)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            sawDecoderEos = true
                            val encInIdx = encoder.dequeueInputBuffer(10_000)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 2_000)
                    when {
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                encInfo.size > 0 &&
                                encOutBuf != null &&
                                muxerStarted
                            ) {
                                encOutBuf.position(encInfo.offset)
                                encOutBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrackIndex, encOutBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawEncoderEos = true
                                break
                            }
                        }
                        else -> break
                    }
                }
            }
            muxerStarted
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun insertRingtoneIntoMediaStore(
        context: Context,
        song: Song,
        trimmedFile: File,
        durationMs: Long
    ): Uri? {
        val safeTitle = song.title
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "PixelMusic_Ringtone" }
            .take(40)
        val fileName = "${safeTitle}_pm_ringtone_${System.currentTimeMillis()}.m4a"
        val resolver = context.contentResolver

        // Remove any previous PixelMusic-generated ringtone so old clips don't accumulate.
        runCatching {
            resolver.delete(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.Audio.Media.IS_RINGTONE} = 1 AND (${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?)",
                arrayOf("%_pm_ringtone_%.m4a", "%_ringtone_%.m4a")
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.TITLE, "${song.title} (Ringtone)")
                put(MediaStore.Audio.Media.ARTIST, song.displayArtist)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                put(MediaStore.Audio.Media.IS_MUSIC, 0)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                trimmedFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } else {
            @Suppress("DEPRECATION")
            val ringtonesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES)
            if (!ringtonesDir.exists()) ringtonesDir.mkdirs()
            val destFile = File(ringtonesDir, fileName)
            trimmedFile.copyTo(destFile, overwrite = true)

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DATA, destFile.absolutePath)
                put(MediaStore.MediaColumns.TITLE, "${song.title} (Ringtone)")
                put(MediaStore.Audio.Media.ARTIST, song.displayArtist)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                put(MediaStore.Audio.Media.IS_MUSIC, 0)
            }
            return resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        }
    }

    private fun setDataSource(context: Context, extractor: MediaExtractor, song: Song): Boolean {
        val file = song.path.takeIf { it.isNotBlank() }?.let(::File)
        return when {
            file != null && file.exists() -> {
                extractor.setDataSource(file.absolutePath)
                true
            }
            song.contentUriString.isNotBlank() -> {
                extractor.setDataSource(context, Uri.parse(song.contentUriString), null)
                true
            }
            else -> false
        }
    }

    private fun fallbackWaveform(barCount: Int): List<Float> = List(barCount) { idx ->
        val wave = kotlin.math.sin(idx * 0.35f) * 0.25f + 0.55f
        wave.coerceIn(0.2f, 0.95f)
    }
}

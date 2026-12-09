/*
 * Ported for PixelMusic
 * GPL-3.0 License
 */

package com.saurav.pixelmusic.data.shazam

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object MusicRecognizer {

    @SuppressLint("MissingPermission")
    suspend fun recognizeCurrentAudio(): Result<RecognitionResult> = withContext(Dispatchers.IO) {
        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        
        // Use a slightly larger buffer for stability
        val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        val bufferSize = if (minBufferSize > 0) minBufferSize * 2 else 4096
        
        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelConfig,
            audioFormat,
            bufferSize
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            return@withContext Result.failure(Exception("Failed to initialize microphone. Check permissions."))
        }

        val generator = ShazamSignatureGenerator()
        val buffer = ShortArray(bufferSize)

        audioRecord.startRecording()

        try {
            val startTime = System.currentTimeMillis()

            // Listen for up to 4 seconds using non-blocking reads so cancellation and mic errors never hang
            while (currentCoroutineContext().isActive && System.currentTimeMillis() - startTime < 4000) {
                val readSize = audioRecord.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
                when {
                    readSize > 0 -> generator.feedPcm16Mono(buffer.copyOfRange(0, readSize))
                    readSize == 0 -> delay(15)
                    else -> return@withContext Result.failure(Exception("Microphone read error ($readSize)."))
                }
            }

            if (!currentCoroutineContext().isActive) {
                return@withContext Result.failure(Exception("Listening cancelled"))
            }

            // Now that we have 4 seconds of audio, generate the final fingerprint
            val signature = generator.nextSignatureOrNull()

            if (signature == null) {
                return@withContext Result.failure(Exception("Could not capture audio signature. It might be too quiet."))
            }

            // Send the complete signature to Shazam's API with a bounded timeout
            return@withContext withTimeoutOrNull(18_000L) {
                Shazam.recognize(signature.uri, signature.sampleDurationMs)
            } ?: Result.failure(Exception("Recognition timed out. Please try again."))

        } finally {
            runCatching {
                audioRecord.stop()
                audioRecord.release()
            }
            generator.reset()
        }
    }
}

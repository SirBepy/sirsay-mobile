package com.github.gafiatulin.parakeetflow.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The audio of a running capture that is not in a finished piece; [chunkIndex] pieces came before it. */
class PendingAudio(val chunkIndex: Int, val samples: FloatArray)

@Singleton
class AudioCaptureManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    companion object {
        const val SAMPLE_RATE = 16000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_FLOAT
        private const val CHUNK_SIZE_SAMPLES = 1600 // 100ms at 16kHz
        private const val CHUNK_MILLIS = CHUNK_SIZE_SAMPLES * 1000L / SAMPLE_RATE
    }

    private val _audioChunks = MutableSharedFlow<FloatArray>(extraBufferCapacity = 64)
    val audioChunks: SharedFlow<FloatArray> = _audioChunks

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val recordingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val accumulatedSamples = mutableListOf<FloatArray>()
    private val accumulationLock = Any()

    // Pieces of the running capture for live transcription. The channel is
    // created per capture and closed in stopCapture so a consumer can finish.
    // All three are guarded by accumulationLock.
    private var chunker: QuietPointChunker? = null
    private var chunkChannel: Channel<FloatArray>? = null
    private var chunkCount = 0
    val currentChunks: ReceiveChannel<FloatArray>?
        get() = synchronized(accumulationLock) { chunkChannel }

    /** While paused, the mic stays open but samples are dropped. */
    @Volatile
    private var paused = false

    val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    fun startCapture() {
        if (!hasPermission) {
            throw SecurityException("RECORD_AUDIO permission not granted")
        }

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        val bufferSize = maxOf(minBufferSize, CHUNK_SIZE_SAMPLES * Float.SIZE_BYTES * 2)

        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            CHANNEL,
            ENCODING,
            bufferSize
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord failed to initialize")
        }

        audioRecord = record
        record.startRecording()
        beginCapture()

        recordingJob = recordingScope.launch {
            val buffer = FloatArray(CHUNK_SIZE_SAMPLES)
            while (isActive) {
                val readResult = record.read(
                    buffer, 0, CHUNK_SIZE_SAMPLES, AudioRecord.READ_BLOCKING
                )
                if (readResult > 0) {
                    // Keep draining the AudioRecord while paused so the buffer
                    // does not back up, but drop the samples from the transcript.
                    if (!paused) accept(buffer.copyOf(readResult))
                } else if (readResult < 0) {
                    break
                }
            }
        }
    }

    /**
     * Plays [samples] into the capture at microphone speed instead of recording
     * (self-test). The job completes when all of it has arrived; end with [stopCapture].
     */
    fun startReplay(samples: FloatArray): Job {
        beginCapture()
        return recordingScope.launch {
            val start = SystemClock.elapsedRealtime()
            var offset = 0
            var chunkIndex = 0
            while (offset < samples.size) {
                // Paced against the start so that slow steps do not add up.
                delay(start + ++chunkIndex * CHUNK_MILLIS - SystemClock.elapsedRealtime())
                val end = minOf(offset + CHUNK_SIZE_SAMPLES, samples.size)
                accept(samples.copyOfRange(offset, end))
                offset = end
            }
        }.also { recordingJob = it }
    }

    private fun beginCapture() {
        paused = false
        synchronized(accumulationLock) {
            accumulatedSamples.clear()
            chunker = QuietPointChunker()
            chunkCount = 0
            chunkChannel = Channel(Channel.UNLIMITED)
        }
    }

    private fun accept(chunk: FloatArray) {
        synchronized(accumulationLock) {
            accumulatedSamples.add(chunk)
            chunker?.add(chunk)?.forEach {
                chunkCount++
                chunkChannel?.trySend(it)
            }
        }
        _audioChunks.tryEmit(chunk)
    }

    /** Null when nothing is being captured. */
    fun pendingAudio(): PendingAudio? = synchronized(accumulationLock) {
        chunker?.let { PendingAudio(chunkCount, it.pending()) }
    }

    /** Pauses accumulation; the microphone keeps running but samples are dropped. */
    fun pause() {
        paused = true
    }

    /** Resumes accumulation after [pause]. */
    fun resume() {
        paused = false
    }

    fun stopCapture(): FloatArray {
        paused = false
        recordingJob?.cancel()
        recordingJob = null

        audioRecord?.let { record ->
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
            record.release()
        }
        audioRecord = null

        val allSamples: FloatArray
        synchronized(accumulationLock) {
            val totalSize = accumulatedSamples.sumOf { it.size }
            allSamples = FloatArray(totalSize)
            var offset = 0
            for (chunk in accumulatedSamples) {
                chunk.copyInto(allSamples, offset)
                offset += chunk.size
            }
            accumulatedSamples.clear()

            // Same lock as the copy above, so the pieces and the full clip match.
            chunker?.flush()?.let { chunkChannel?.trySend(it) }
            chunker = null
            chunkChannel?.close()
            chunkChannel = null
        }

        return allSamples
    }
}

package com.github.gafiatulin.parakeetflow.asr

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TranscriptionEngine] implementation backed by Parakeet TDT ONNX models
 * running through sherpa-onnx [OfflineRecognizer].
 *
 * Expects the following files in the model directory:
 * - `encoder.int8.onnx`
 * - `decoder.int8.onnx`
 * - `joiner.int8.onnx`
 * - `tokens.txt`
 */
@Singleton
class ParakeetSherpaEngine @Inject constructor() : TranscriptionEngine {

    companion object {
        private const val TAG = "ParakeetSherpa"
        private val REQUIRED_FILES = listOf(
            "encoder.int8.onnx",
            "decoder.int8.onnx",
            "joiner.int8.onnx",
            "tokens.txt"
        )
    }

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    private val mutex = Mutex()

    override val isReady: Boolean
        get() = recognizer != null

    override suspend fun initialize(modelDir: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                recognizer?.release()
                recognizer = null

                val dir = File(modelDir)
                val tokens = File(dir, "tokens.txt")
                if (!tokens.exists()) {
                    Log.e(TAG, "Missing required model file: ${tokens.absolutePath}")
                    return@withContext false
                }

                val senseVoiceModel = File(dir, "model.int8.onnx")
                val config = if (senseVoiceModel.exists()) {
                    Log.i(TAG, "Using SenseVoice model: ${senseVoiceModel.name}")
                    OfflineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                        modelConfig = OfflineModelConfig(
                            senseVoice = OfflineSenseVoiceModelConfig(
                                model = senseVoiceModel.absolutePath,
                                language = "",
                                useInverseTextNormalization = true,
                            ),
                            tokens = tokens.absolutePath,
                            numThreads = 4,
                            provider = "cpu",
                        ),
                        decodingMethod = "greedy_search",
                    )
                } else {
                    // Pick encoder: prefer int4 if available, fallback to int8
                    val encoderFile = listOf("encoder.int4.onnx", "encoder.int8.onnx")
                        .map { File(dir, it) }
                        .firstOrNull { it.exists() }
                    if (encoderFile == null) {
                        Log.e(TAG, "No encoder or SenseVoice model found in $modelDir")
                        return@withContext false
                    }
                    val requiredFiles = listOf("decoder.int8.onnx", "joiner.int8.onnx")
                    for (fileName in requiredFiles) {
                        val file = File(dir, fileName)
                        if (!file.exists()) {
                            Log.e(TAG, "Missing required model file: ${file.absolutePath}")
                            return@withContext false
                        }
                    }
                    Log.i(TAG, "Using encoder: ${encoderFile.name}")
                    OfflineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                        modelConfig = OfflineModelConfig(
                            transducer = OfflineTransducerModelConfig(
                                encoder = encoderFile.absolutePath,
                                decoder = File(dir, "decoder.int8.onnx").absolutePath,
                                joiner = File(dir, "joiner.int8.onnx").absolutePath,
                            ),
                            tokens = tokens.absolutePath,
                            numThreads = 4,
                            provider = "cpu",
                        ),
                        decodingMethod = "greedy_search",
                    )
                }

                recognizer = OfflineRecognizer(config = config)
                Log.i(TAG, "Engine initialized successfully from $modelDir")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize engine", e)
                false
            }
        }
    }

    // Under the same lock as initialize and release: freeing the recognizer
    // while a decode runs crashes the app.
    override suspend fun transcribe(pcmSamples: FloatArray): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val rec = recognizer
            requireNotNull(rec) { "Recognizer not initialized, call initialize() first" }

            if (pcmSamples.isEmpty()) {
                return@withLock ""
            }

            try {
                val stream = rec.createStream()
                stream.acceptWaveform(pcmSamples, 16000)
                rec.decode(stream)
                val result = rec.getResult(stream).text
                stream.release()
                result.trim()
            } catch (e: Exception) {
                Log.e(TAG, "Transcription failed", e)
                ""
            }
        }
    }

    override fun release() {
        val rec = recognizer ?: return
        recognizer = null
        // UNDISPATCHED frees it right here when idle. During a decode it queues
        // for the lock ahead of a following initialize, without blocking the caller.
        CoroutineScope(Dispatchers.IO).launch(start = CoroutineStart.UNDISPATCHED) {
            mutex.withLock {
                try {
                    rec.release()
                    Log.i(TAG, "Engine released")
                } catch (e: Exception) {
                    Log.e(TAG, "Error releasing engine", e)
                }
            }
        }
    }
}

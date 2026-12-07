package com.github.gafiatulin.parakeetflow.orchestrator

import android.util.Log
import com.github.gafiatulin.parakeetflow.asr.ChunkTranscriptionSession
import com.github.gafiatulin.parakeetflow.asr.TranscriptionEngine
import com.github.gafiatulin.parakeetflow.audio.AudioCaptureManager
import com.github.gafiatulin.parakeetflow.audio.SileroVadSegmenter
import com.github.gafiatulin.parakeetflow.audio.SpeechActivityDetector
import com.github.gafiatulin.parakeetflow.context.ContextReader
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import com.github.gafiatulin.parakeetflow.core.util.FillerWordFilter
import com.github.gafiatulin.parakeetflow.export.TranscriptExporter
import com.github.gafiatulin.parakeetflow.feedback.FeedbackManager
import com.github.gafiatulin.parakeetflow.history.HistoryRepository
import com.github.gafiatulin.parakeetflow.insertion.TextInserter
import com.github.gafiatulin.parakeetflow.llm.PostProcessor
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import com.github.gafiatulin.parakeetflow.model.ModelManager
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Main pipeline orchestrator for the dictation flow.
 *
 * Coordinates the complete pipeline:
 * 1. Audio capture via [AudioCaptureManager]
 * 2. Speech-to-text via [TranscriptionEngine]
 * 3. Filler word filtering via [FillerWordFilter]
 * 4. Context reading via [ContextReader]
 * 5. LLM post-processing via [PostProcessor]
 * 6. Text insertion via [TextInserter]
 *
 * Phase transitions are published through [ServiceBridge] for UI observation.
 */
@Singleton
class DictationOrchestrator @Inject constructor(
    private val audioCaptureManager: AudioCaptureManager,
    private val transcriptionEngine: TranscriptionEngine,
    private val postProcessor: PostProcessor,
    private val promptBuilder: PromptBuilder,
    private val contextReader: ContextReader,
    private val textInserter: TextInserter,
    private val serviceBridge: ServiceBridge,
    private val modelManager: ModelManager,
    private val historyRepository: HistoryRepository,
    private val preferencesDataStore: com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore,
    private val feedbackManager: FeedbackManager,
    private val transcriptExporter: TranscriptExporter,
    private val vadSegmenter: SileroVadSegmenter,
    private val pipelineLog: PipelineLog
) {
    companion object {
        private const val TAG = "DictationOrchestrator"
        private const val ERROR_DISPLAY_DURATION_MS = 2000L
    }

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var isRecording = false
    private var chunkSession: ChunkTranscriptionSession? = null
    private var injectedSamples: FloatArray? = null

    // Two parallel LLM loads get the app killed for memory.
    private val llmInitLock = Mutex()

    /** Runs the whole pipeline on pre-recorded audio instead of the microphone (self-test). */
    fun processTestAudio(samples: FloatArray) {
        if (isRecording) return
        injectedSamples = samples
        isRecording = true
        scope.launch {
            // ASR before LLM, the same load order as a started service.
            initializeEngine()
            warmUpCleanup()
            stopRecordingAndProcess()
        }
    }

    /**
     * Initializes the ASR engine with models from ModelManager.
     * Must be called before the first transcription attempt.
     */
    suspend fun initializeEngine(force: Boolean = false): Boolean {
        if (!force && transcriptionEngine.isReady) return true

        if (force) {
            Log.i(TAG, "Force reinitializing engines")
            transcriptionEngine.release()
            postProcessor.release()
        }

        val modelDir = modelManager.getAsrModelDir()
        if (!modelDir.exists()) {
            Log.e(TAG, "ASR model directory does not exist: ${modelDir.absolutePath}")
            return false
        }

        Log.i(TAG, "Initializing ASR engine from ${modelDir.absolutePath}")
        val success = transcriptionEngine.initialize(modelDir.absolutePath)
        pipelineLog.add("ASR init ${modelDir.name} success=$success")
        if (success) {
            Log.i(TAG, "ASR engine initialized successfully")
        } else {
            Log.e(TAG, "ASR engine initialization failed")
        }

        // Initialize LLM in background only if enabled
        scope.launch {
            val settings = preferencesDataStore.settings.first()
            if (settings.llmEnabled) {
                initializeLlm()
            } else {
                Log.i(TAG, "LLM disabled, skipping initialization")
            }
        }

        return success
    }

    /** Loads the cleanup model while the user is still speaking. */
    private suspend fun warmUpCleanup() {
        if (preferencesDataStore.settings.first().llmEnabled) initializeLlm()
    }

    private suspend fun initializeLlm() = llmInitLock.withLock {
        if (postProcessor.isReady) return@withLock
        val llmPath = modelManager.getLlmModelPath()
        if (java.io.File(llmPath).exists()) {
            val useGpu = preferencesDataStore.settings.first().llmGpu
            Log.i(TAG, "Initializing LLM from $llmPath (gpu=$useGpu)")
            postProcessor.initialize(llmPath, useGpu)
        }
    }

    /**
     * Toggles between recording and processing states.
     * If currently recording, stops and processes. Otherwise, starts recording.
     */
    fun toggleRecording() {
        Log.d(TAG, "toggleRecording() called, isRecording=$isRecording")
        if (isRecording) {
            stopRecordingAndProcess()
        } else {
            startRecording()
        }
    }

    /**
     * Starts audio capture. No-op if already recording.
     */
    fun startRecording() {
        if (isRecording) {
            Log.w(TAG, "Already recording, ignoring startRecording()")
            return
        }

        try {
            isRecording = true
            serviceBridge.updatePhase(AppPhase.RECORDING)
            audioCaptureManager.startCapture()
            pipelineLog.add("recording started, asrReady=${transcriptionEngine.isReady} llmReady=${postProcessor.isReady}")
            if (transcriptionEngine.isReady) {
                audioCaptureManager.currentSpeechSegments?.let { segments ->
                    chunkSession = ChunkTranscriptionSession(transcriptionEngine, segments, scope)
                }
            }
            scope.launch { feedbackManager.onRecordingStart() }
            if (transcriptionEngine.isReady) scope.launch { warmUpCleanup() }
            Log.i(TAG, "Recording started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start recording", e)
            isRecording = false
            handleError()
        }
    }

    /**
     * Pauses the current recording. Audio keeps flowing from the mic but is
     * dropped until [resumeRecording]. No-op if not recording or already paused.
     */
    fun pauseRecording() {
        if (!isRecording || serviceBridge.phase.value == AppPhase.PAUSED) return
        audioCaptureManager.pause()
        serviceBridge.updatePhase(AppPhase.PAUSED)
        Log.i(TAG, "Recording paused")
    }

    /**
     * Resumes a paused recording. No-op if not recording or not paused.
     */
    fun resumeRecording() {
        if (!isRecording || serviceBridge.phase.value != AppPhase.PAUSED) return
        audioCaptureManager.resume()
        serviceBridge.updatePhase(AppPhase.RECORDING)
        Log.i(TAG, "Recording resumed")
    }

    /**
     * Stops recording and runs the full processing pipeline:
     * transcribe -> filter -> read context -> LLM cleanup -> insert.
     */
    fun stopRecordingAndProcess() {
        if (!isRecording) {
            Log.w(TAG, "Not recording, ignoring stopRecordingAndProcess()")
            return
        }
        isRecording = false

        scope.launch {
            try {
                serviceBridge.updatePhase(AppPhase.PROCESSING)
                feedbackManager.onRecordingStop()

                // 1. Stop recording, get all accumulated audio samples
                val isTest = injectedSamples != null
                val samples = injectedSamples?.also { injectedSamples = null }
                    ?: audioCaptureManager.stopCapture()
                pipelineLog.add("stopped, test=$isTest samples=${samples.size} peak=${samples.maxOfOrNull { kotlin.math.abs(it) }}")
                if (samples.isEmpty()) {
                    Log.d(TAG, "No audio samples captured")
                    chunkSession?.cancel()
                    chunkSession = null
                    serviceBridge.updatePhase(AppPhase.IDLE)
                    return@launch
                }
                Log.d(TAG, "Captured ${samples.size} samples (${samples.size / AudioCaptureManager.SAMPLE_RATE}s)")

                val onlineChunks = chunkSession?.finish()
                chunkSession = null
                val vadSegments = if (onlineChunks != null && onlineChunks.segmentCount > 1) {
                    emptyList()
                } else {
                    vadSegmenter.segments(samples)
                }
                val speechSegments = when {
                    onlineChunks != null &&
                        onlineChunks.segmentCount > 1 &&
                        onlineChunks.speechSamples >= samples.size / 2 &&
                        onlineChunks.text.isNotBlank() -> emptyList()
                    // The VAD can keep only a fraction of clear speech (seen: 0.26 s of
                    // 7.4 s), so its cuts are trusted only when they cover most of the audio.
                    vadSegments.sumOf { it.size } >= samples.size / 2 -> vadSegments
                    vadSegments.isNotEmpty() ||
                        SpeechActivityDetector.containsSpeech(samples) -> listOf(samples)
                    else -> emptyList()
                }
                if (speechSegments.isEmpty()) {
                    pipelineLog.add("end: speech gate rejected capture")
                    serviceBridge.updatePhase(AppPhase.IDLE)
                    return@launch
                }

                val audioMillis = (samples.size * 1000L) / AudioCaptureManager.SAMPLE_RATE
                val processingStart = System.currentTimeMillis()

                // 2. Transcribe audio to text
                if (!transcriptionEngine.isReady) {
                    Log.i(TAG, "Engine not ready, initializing...")
                    if (!initializeEngine()) {
                        pipelineLog.add("end: ASR engine could not initialize")
                        handleError()
                        return@launch
                    }
                }
                pipelineLog.add("segments=${speechSegments.map { it.size }} asrDir=${modelManager.getAsrModelDir().name}")
                val asrStart = System.currentTimeMillis()
                val rawText = if (onlineChunks != null &&
                    onlineChunks.segmentCount > 1 &&
                    onlineChunks.speechSamples >= samples.size / 2 &&
                    onlineChunks.text.isNotBlank()
                ) {
                    Log.d(TAG, "Using ${onlineChunks.segmentCount} online VAD segments")
                    onlineChunks.text
                } else if (speechSegments.size == 1 &&
                    speechSegments.first().size >= samples.size * 9 / 10
                ) {
                    transcriptionEngine.transcribe(samples)
                } else {
                    Log.d(TAG, "Transcribing ${speechSegments.size} VAD segment(s)")
                    speechSegments.mapNotNull { segment ->
                        transcriptionEngine.transcribe(segment).takeIf { it.isNotBlank() }
                    }.joinToString(" ")
                }
                val asrMillis = System.currentTimeMillis() - asrStart
                if (rawText.isBlank()) {
                    pipelineLog.add("end: empty transcription")
                    serviceBridge.updatePhase(AppPhase.IDLE)
                    return@launch
                }
                Log.d(TAG, "Raw transcription: $rawText")

                val settings = preferencesDataStore.settings.first()

                // 3. Filter filler words
                val filteredText = if (settings.fillerFilterEnabled) {
                    FillerWordFilter.filter(rawText)
                } else {
                    rawText
                }
                Log.d(TAG, "Filtered text: $filteredText")

                // 4. Read context from the currently focused app
                val appContext = contextReader.readCurrentContext()
                Log.d(TAG, "App context: ${appContext.appLabel} / ${appContext.activityTitle}")

                // 5. LLM post-processing (if enabled and available)
                val llmStart = System.currentTimeMillis()
                val skipCleanup = filteredText == rawText && promptBuilder.canSkipCleanup(rawText)
                var keptMine = false
                val cleanedText = if (settings.llmEnabled && !skipCleanup) {
                    // Not a child of this job: "Use mine" inserts without waiting for it.
                    val rewrite = scope.async {
                        // Waits out a model that is still loading instead of inserting raw text.
                        initializeLlm()
                        postProcessor.cleanup(filteredText, appContext)
                    }
                    val preview = RewritePreview(rawText)
                    // Password text is never put on screen.
                    if (!appContext.isPassword) serviceBridge.showRewritePreview(preview)
                    try {
                        preview.choose(rewrite).also { keptMine = preview.useMine.isCompleted }
                    } finally {
                        serviceBridge.showRewritePreview(null)
                    }
                } else {
                    filteredText
                }
                val llmMillis = System.currentTimeMillis() - llmStart
                Log.d(TAG, "Cleaned text: $cleanedText")

                pipelineLog.add("asr=${asrMillis}ms llm=${llmMillis}ms llmReady=${postProcessor.isReady} skipped=$skipCleanup keptMine=$keptMine")
                // Real dictations never reach this file; only self-test audio does.
                if (isTest) pipelineLog.add("raw=[$rawText] cleaned=[$cleanedText]")

                // 6. Insert text or copy to clipboard
                serviceBridge.updatePhase(AppPhase.INSERTING)
                val inserted = textInserter.insert(cleanedText)
                if (!inserted) {
                    Log.i(TAG, "No text field or insertion failed — text copied to clipboard")
                }

                // 7. Save to history
                val record = TranscriptionRecord(
                    id = UUID.randomUUID().toString(),
                    rawText = rawText,
                    filteredText = filteredText,
                    cleanedText = cleanedText,
                    appContext = appContext.appLabel,
                    timestampMillis = System.currentTimeMillis(),
                    durationMillis = audioMillis,
                    asrMillis = asrMillis,
                    llmMillis = llmMillis,
                    totalMillis = System.currentTimeMillis() - processingStart
                )
                // Text dictated into a password field is never stored.
                if (!appContext.isPassword) {
                    historyRepository.add(record)

                    // 8. Optional best-effort export without delaying idle.
                    scope.launch { transcriptExporter.export(record, samples, settings) }
                }

                serviceBridge.updatePhase(AppPhase.IDLE)
                pipelineLog.add("end: done, inserted=$inserted")

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Pipeline error", e)
                pipelineLog.add("end: error ${e.javaClass.simpleName}: ${e.message}")
                handleError()
            }
        }
    }

    /**
     * Cancels the current recording without processing.
     */
    fun cancelRecording() {
        if (!isRecording) return
        isRecording = false

        chunkSession?.cancel()
        chunkSession = null
        try {
            audioCaptureManager.stopCapture()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping capture during cancel", e)
        }

        serviceBridge.updatePhase(AppPhase.IDLE)
        Log.i(TAG, "Recording cancelled")
    }

    /**
     * Releases all resources. Call when the service is being destroyed.
     */
    fun release() {
        Log.i(TAG, "Releasing orchestrator resources")
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            transcriptionEngine.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing transcription engine", e)
        }
        try {
            postProcessor.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing post-processor", e)
        }
    }

    private fun handleError() {
        scope.launch {
            serviceBridge.updatePhase(AppPhase.ERROR)
            feedbackManager.onError()
            delay(ERROR_DISPLAY_DURATION_MS)
            serviceBridge.updatePhase(AppPhase.IDLE)
        }
    }
}

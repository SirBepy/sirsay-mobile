package com.github.gafiatulin.parakeetflow.orchestrator

import android.util.Log
import com.github.gafiatulin.parakeetflow.asr.ChunkTranscriptionSession
import com.github.gafiatulin.parakeetflow.asr.TranscriptionEngine
import com.github.gafiatulin.parakeetflow.audio.AudioCaptureManager
import com.github.gafiatulin.parakeetflow.audio.SileroVadSegmenter
import com.github.gafiatulin.parakeetflow.audio.SpeechActivityDetector
import com.github.gafiatulin.parakeetflow.context.ContextReader
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryStore
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetStore
import com.github.gafiatulin.parakeetflow.core.util.CommandOptions
import com.github.gafiatulin.parakeetflow.core.util.SpokenCommands
import com.github.gafiatulin.parakeetflow.core.util.TrailingAction
import com.github.gafiatulin.parakeetflow.core.util.VoiceCommands
import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import com.github.gafiatulin.parakeetflow.core.util.CustomWords
import com.github.gafiatulin.parakeetflow.core.util.DashFilter
import com.github.gafiatulin.parakeetflow.core.util.FillerWordFilter
import com.github.gafiatulin.parakeetflow.core.util.SpokenNumbers
import com.github.gafiatulin.parakeetflow.export.TranscriptExporter
import com.github.gafiatulin.parakeetflow.feedback.FeedbackManager
import com.github.gafiatulin.parakeetflow.history.HistoryRepository
import com.github.gafiatulin.parakeetflow.insertion.InsertResult
import com.github.gafiatulin.parakeetflow.insertion.Insertion
import com.github.gafiatulin.parakeetflow.insertion.TextInserter
import com.github.gafiatulin.parakeetflow.llm.PostProcessor
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import com.github.gafiatulin.parakeetflow.llm.SpelledCorrection
import com.github.gafiatulin.parakeetflow.model.ModelManager
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

internal const val NOTICE_NO_SPEECH = "No speech heard"
private const val NOTICE_NOTHING_RECORDED = "Nothing was recorded"
private const val NOTICE_NO_SPEECH_MODEL = "The speech model could not load"
private const val NOTICE_NO_RECORDING = "Could not start recording"
private const val NOTICE_ERROR = "Something went wrong with that dictation"

/** What to tell the user once insertion is over, or null when the text is in the box. */
internal fun insertNotice(text: String, result: InsertResult, sensitive: Boolean): String? = when {
    text.isBlank() -> NOTICE_NO_SPEECH
    result == InsertResult.INSERTED -> null
    result == InsertResult.COPIED -> "Could not type it there. It is copied, so you can paste it."
    sensitive -> "Could not type into the password box"
    else -> "Could not type it. It is saved in History."
}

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
    private val glossaryStore: GlossaryStore,
    private val snippetStore: SnippetStore,
    private val transcriptExporter: TranscriptExporter,
    private val vadSegmenter: SileroVadSegmenter,
    private val pipelineLog: PipelineLog
) {
    companion object {
        private const val TAG = "DictationOrchestrator"
        private const val ERROR_DISPLAY_DURATION_MS = 2000L

        // How long a spoken "press send" can still be cancelled once the text is in.
        internal const val SEND_DELAY_MS = 1500L

        // Lets the typed text reach the field before the key press does.
        private const val ENTER_DELAY_MS = 150L
    }

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var isRecording = false
    private var chunkSession: ChunkTranscriptionSession? = null
    private var settledCleanup: SettledCleanup? = null
    private var isTestRecording = false

    // A spoken "press send" or "press enter" waiting to be pressed.
    private var trailingKey: Job? = null

    // Set when a cloud model cleaned any part of the recording being worked on; History marks the take.
    private val cloudUsed = java.util.concurrent.atomic.AtomicBoolean(false)

    // The stopped dictation that is still being worked on.
    private var processing: RewritePreview? = null

    // Tells a live update of an earlier recording apart from the current one.
    @Volatile
    private var recordingNumber = 0

    // Set once the recording has seen a password field: focus can leave it before the
    // transcript exists, and that text must not be shown or stored.
    @Volatile
    private var sawPassword = false

    // The service and a recording can both ask for the speech model at once.
    private val asrInitLock = Mutex()

    // Two parallel LLM loads get the app killed for memory.
    private val llmInitLock = Mutex()

    /** Dictates pre-recorded audio, played at microphone speed (self-test). */
    fun processTestAudio(samples: FloatArray) {
        scope.launch { startRecording(testAudio = samples) }
    }

    /**
     * Self-test: cleans each line as if it had just been transcribed. No audio, so the phone
     * stays quiet. [systemPrompt] tries a prompt without a new build.
     * With [settled], the lines are the pieces of one dictation, [pieceGapMs] apart, cleaned the way
     * a recording does: settled sentences while the pieces come in, the open rest at the end.
     */
    fun processTestText(
        lines: List<String>,
        systemPrompt: String?,
        output: java.io.File,
        settled: Boolean = false,
        pieceGapMs: Long = 0,
        // Null means the names of the user's glossary.
        names: List<String>? = null
    ) {
        scope.launch {
            // A test tool must never take the dictation service down with a file error.
            runCatching {
                // Whoever waits for "done" must not read the previous run while the model loads.
                output.delete()
                initializeLlm()
                val settings = preferencesDataStore.settings.first()
                output.writeText("llmReady=${postProcessor.isReady}\n")
                if (settled) {
                    val cleanup = SettledCleanup(
                        scope = scope,
                        enabled = { true },
                        prepare = { prepareForCleanup(it, settings) },
                        clean = {
                            postProcessor.cleanup(
                                it, AppContext(), settings.allowEmDashes, systemPrompt, names, allowCloud = false,
                                lineBreaks = settings.spokenLineBreaks,
                                trailingCommands = settings.pressEnterEnabled || settings.pressSendEnabled
                            )
                        }
                    )
                    lines.forEach {
                        cleanup.onPiece(it)
                        delay(pieceGapMs)
                    }
                    val start = System.currentTimeMillis()
                    val text = cleanup.finish(lines.joinToString(" ") { it.trim() })
                    val millis = System.currentTimeMillis() - start
                    cleanup.cancel()
                    val cleaned = finalForm(text, settings)
                    output.appendText(
                        "settled=${cleanup.settledSpans} tailWords=${cleanup.tailWords} finish=${millis}ms " +
                            "${cleaned.replace("\n", "\\n")}\ndone\n"
                    )
                    return@runCatching
                }
                lines.forEachIndexed { index, line ->
                    val raw = CustomWords.apply(line, glossaryStore.current())
                    val filtered = if (settings.fillerFilterEnabled) FillerWordFilter.filter(raw) else raw
                    val corrected = SpelledCorrection.apply(filtered)
                    val start = System.currentTimeMillis()
                    val chosen = if (filtered == raw && promptBuilder.canSkipCleanup(raw)) {
                        corrected
                    } else {
                        postProcessor.cleanup(
                            corrected, AppContext(), settings.allowEmDashes, systemPrompt, names, allowCloud = false,
                            lineBreaks = settings.spokenLineBreaks,
                            trailingCommands = settings.pressEnterEnabled || settings.pressSendEnabled
                        )
                    }
                    val cleaned = finalForm(chosen, settings)
                    val millis = System.currentTimeMillis() - start
                    output.appendText("#${index + 1} ${millis}ms ${cleaned.replace("\n", "\\n")}\n")
                }
                output.appendText("done\n")
            }.onFailure {
                if (it is CancellationException) throw it
                pipelineLog.add("selftest: text run failed ${it.javaClass.simpleName}")
            }
        }
    }

    /**
     * Initializes the ASR engine with models from ModelManager.
     * Must be called before the first transcription attempt.
     */
    suspend fun initializeEngine(force: Boolean = false): Boolean = asrInitLock.withLock {
        if (!force && transcriptionEngine.isReady) return@withLock true

        if (force) {
            Log.i(TAG, "Force reinitializing engines")
            transcriptionEngine.release()
            postProcessor.release()
        }

        val modelDir = modelManager.getAsrModelDir()
        if (!modelDir.exists()) {
            Log.e(TAG, "ASR model directory does not exist: ${modelDir.absolutePath}")
            return@withLock false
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

        success
    }

    /** Cleanup rules steps 6 and 7: spoken numbers as digits, then the em dashes. */
    private fun finalForm(text: String, settings: UserSettings): String {
        val numbered = SpokenNumbers.format(text)
        return if (settings.allowEmDashes) numbered else DashFilter.filter(numbered)
    }

    /** Cleanup rules steps 1 to 4 for one piece of the transcript. */
    private suspend fun prepareForCleanup(text: String, settings: UserSettings): Prepared {
        val raw = CustomWords.apply(text, glossaryStore.current())
        val filtered = if (settings.fillerFilterEnabled) FillerWordFilter.filter(raw) else raw
        return Prepared(
            text = SpelledCorrection.apply(filtered),
            skipCleanup = filtered == raw && promptBuilder.canSkipCleanup(raw)
        )
    }

    // Only with the cleanup model on the GPU: a long dictation's cleanup then runs while the user
    // still talks. The CPU model is slower and hotter, so it keeps the single cleanup at stop.
    private fun newSettledCleanup() = SettledCleanup(
        scope = scope,
        enabled = {
            val settings = preferencesDataStore.settings.first()
            settings.llmEnabled && settings.llmGpu
        },
        prepare = { prepareForCleanup(it, preferencesDataStore.settings.first()) },
        clean = { text ->
            initializeLlm()
            // Text spoken into a password box is never sent to the cloud.
            cleanInCloudIfAllowed(text, AppContext(), preferencesDataStore.settings.first(), allowCloud = !sawPassword, lineBreaks = !sawPassword)
        }
    )

    // [lineBreaks] is off for a password box: nothing spoken into one is run as a command.
    private suspend fun cleanInCloudIfAllowed(
        text: String,
        context: AppContext,
        settings: UserSettings,
        allowCloud: Boolean,
        lineBreaks: Boolean
    ): String {
        val outcome = postProcessor.cleanupOutcome(
            text, context, settings.allowEmDashes, allowCloud = allowCloud,
            lineBreaks = lineBreaks && settings.spokenLineBreaks,
            trailingCommands = lineBreaks && (settings.pressEnterEnabled || settings.pressSendEnabled)
        )
        if (outcome.viaCloud) cloudUsed.set(true)
        return outcome.text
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
    fun startRecording() = startRecording(testAudio = null)

    private fun startRecording(testAudio: FloatArray?) {
        if (isRecording) {
            Log.w(TAG, "Already recording, ignoring startRecording()")
            return
        }
        // The bubble stays tappable while the last dictation is still being worked on.
        if (processing != null) {
            Log.w(TAG, "Still processing, ignoring startRecording()")
            return
        }

        // Recording again means the user moved on: a key press still waiting would land in the new field.
        trailingKey?.cancel()
        trailingKey = null
        try {
            isRecording = true
            serviceBridge.updatePhase(AppPhase.RECORDING)
            isTestRecording = testAudio != null
            sawPassword = contextReader.readCurrentContext().isPassword
            val replay = testAudio?.let(audioCaptureManager::startReplay)
            if (replay == null) audioCaptureManager.startCapture()
            val number = ++recordingNumber
            // Password text is never put on screen, so null keeps the live panel away.
            serviceBridge.updateLiveWords(if (sawPassword) null else "")
            pipelineLog.add("recording started, test=$isTestRecording asrReady=${transcriptionEngine.isReady} llmReady=${postProcessor.isReady}")
            cloudUsed.set(false)
            val settled = newSettledCleanup()
            settledCleanup = settled
            chunkSession = ChunkTranscriptionSession(
                engine = transcriptionEngine,
                chunks = checkNotNull(audioCaptureManager.currentChunks),
                scope = scope,
                prepare = { initializeEngine() },
                hasSpeech = { chunk ->
                    SpeechActivityDetector.containsSpeech(chunk) ||
                        vadSegmenter.segments(chunk).isNotEmpty()
                },
                pendingAudio = if (sawPassword) null else ({
                    // Focus can move into a password field in the middle of a recording.
                    sawPassword = sawPassword || contextReader.readCurrentContext().isPassword
                    if (sawPassword) {
                        serviceBridge.updateLiveWords(null)
                        null
                    } else {
                        audioCaptureManager.pendingAudio()
                    }
                }),
                onLive = { text -> showLiveWords(number, text) },
                onPiece = settled::onPiece
            )
            replay?.let { job ->
                scope.launch {
                    job.join()
                    // Cancelled means the recording was already stopped by hand.
                    if (!job.isCancelled) stopRecordingAndProcess()
                }
            }
            scope.launch { feedbackManager.onRecordingStart() }
            if (transcriptionEngine.isReady) scope.launch { warmUpCleanup() }
            Log.i(TAG, "Recording started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start recording", e)
            isRecording = false
            settledCleanup?.cancel()
            settledCleanup = null
            serviceBridge.updateLiveWords(null)
            handleError(NOTICE_NO_RECORDING)
        }
    }

    private suspend fun showLiveWords(number: Int, text: String) {
        val words = CustomWords.apply(text, glossaryStore.current())
        // Start, stop and cancel run on the main thread, so none can slip in between.
        withContext(Dispatchers.Main) {
            if (!isRecording || number != recordingNumber || words == serviceBridge.liveWords.value) {
                return@withContext
            }
            serviceBridge.updateLiveWords(words)
            // Real dictations never reach this file; only self-test audio does.
            if (isTestRecording) pipelineLog.add("live=[$words]")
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
        val isTest = isTestRecording
        // Read now: the user may be in another app by the time a slow dictation is given up.
        val stoppedIn = runCatching { contextReader.readCurrentContext() }.getOrNull()
        val spokenIntoPassword = sawPassword || stoppedIn?.isPassword == true
        // The settled cleanup's tail runs after this, and it must see a password box found only now.
        if (spokenIntoPassword) sawPassword = true
        // The card keeps showing these while the full transcript is worked on.
        val heard = if (spokenIntoPassword) "" else serviceBridge.liveWords.value.orEmpty()
        val session = chunkSession
        chunkSession = null
        val settled = settledCleanup
        settledCleanup = null
        val preview = RewritePreview(heard) { learned -> scope.launch { glossaryStore.undoLearned(learned) } }
        processing = preview

        scope.launch {
            // What History gets on cancel: the live words, then the full transcript.
            var transcribed = heard
            var secret = spokenIntoPassword
            var audioMillis = 0L
            var rewrite: Deferred<String>? = null
            try {
                val finished = preview.unlessCancelled {
                    serviceBridge.updatePhase(AppPhase.PROCESSING)
                    serviceBridge.showRewritePreview(preview)
                    // Cleared so the next recording cannot open with these words.
                    serviceBridge.updateLiveWords(null)
                    feedbackManager.onRecordingStop()

                    // 1. Stop recording, get all accumulated audio samples
                    val doneAtStop = session?.processed ?: 0
                    val samples = audioCaptureManager.stopCapture()
                    val processingStart = System.currentTimeMillis()
                    pipelineLog.add("stopped, test=$isTest samples=${samples.size} peak=${samples.maxOfOrNull { kotlin.math.abs(it) }}")
                    if (samples.isEmpty() || session == null) {
                        Log.d(TAG, "No audio samples captured")
                        session?.cancel()
                        serviceBridge.updatePhase(AppPhase.IDLE)
                        serviceBridge.showNotice(NOTICE_NOTHING_RECORDED)
                        return@unlessCancelled
                    }
                    Log.d(TAG, "Captured ${samples.size} samples (${samples.size / AudioCaptureManager.SAMPLE_RATE}s)")
                    audioMillis =(samples.size * 1000L) / AudioCaptureManager.SAMPLE_RATE

                    // 2. Transcribe: most pieces were done while recording, the rest finish here.
                    val transcript = session.finish()
                    if (transcript == null) {
                        pipelineLog.add("end: ASR engine could not initialize")
                        handleError(NOTICE_NO_SPEECH_MODEL)
                        return@unlessCancelled
                    }
                    if (transcript.speechChunks == 0) {
                        pipelineLog.add("end: speech gate rejected capture")
                        serviceBridge.updatePhase(AppPhase.IDLE)
                        serviceBridge.showNotice(NOTICE_NO_SPEECH)
                        return@unlessCancelled
                    }
                    val asrMillis = System.currentTimeMillis() - processingStart
                    pipelineLog.add("chunks=${transcript.chunkSizes} doneAtStop=$doneAtStop asrDir=${modelManager.getAsrModelDir().name}")
                    val settings = preferencesDataStore.settings.first()
                    val rawText = CustomWords.apply(transcript.text, glossaryStore.current())
                    if (rawText.isBlank()) {
                        pipelineLog.add("end: empty transcription")
                        serviceBridge.updatePhase(AppPhase.IDLE)
                        serviceBridge.showNotice(NOTICE_NO_SPEECH)
                        return@unlessCancelled
                    }
                    Log.d(TAG, "Raw transcription: $rawText")

                    // 3. Filter filler words
                    val filteredText = if (settings.fillerFilterEnabled) {
                        FillerWordFilter.filter(rawText)
                    } else {
                        rawText
                    }
                    Log.d(TAG, "Filtered text: $filteredText")
                    // A spoken spelling correction is applied with or without the cleanup model.
                    val corrected = SpelledCorrection.correct(filteredText)
                    val correctedText = corrected.text

                    // 4. Read context from the currently focused app
                    val appContext = contextReader.readCurrentContext()
                        .let { it.copy(isPassword = it.isPassword || spokenIntoPassword) }
                    Log.d(TAG, "App context: ${appContext.appLabel} / ${appContext.activityTitle}")
                    secret = appContext.isPassword
                    transcribed = rawText

                    // 5. LLM post-processing (if enabled and available)
                    val llmStart = System.currentTimeMillis()
                    val skipCleanup = filteredText == rawText && promptBuilder.canSkipCleanup(rawText)
                    var keptMine = false
                    val chosenText = if (settings.llmEnabled && !skipCleanup) {
                        // Not a child of this job: "Use mine" inserts without waiting for it.
                        val pending = scope.async {
                            // Waits out a model that is still loading instead of inserting raw text.
                            initializeLlm()
                            if (settled != null && settled.settledSpans > 0) {
                                settled.finish(transcript.text)
                            } else {
                                cleanInCloudIfAllowed(correctedText, appContext, settings, allowCloud = !appContext.isPassword, lineBreaks = !appContext.isPassword)
                            }
                        }
                        rewrite = pending
                        // Password text is never put on screen; the card stays for its Cancel.
                        if (!appContext.isPassword) preview.words.value = rawText
                        preview.choose(rawText, pending).also { keptMine = preview.useMine.isCompleted }
                    } else {
                        correctedText
                    }
                    // Text for a password box is typed exactly as heard: no number, command or snippet runs there.
                    val spoken = if (appContext.isPassword) {
                        SpokenCommands(if (settings.allowEmDashes) chosenText else DashFilter.filter(chosenText))
                    } else {
                        VoiceCommands.process(
                            finalForm(chosenText, settings),
                            CommandOptions(settings.pressSendEnabled, settings.pressEnterEnabled, settings.spokenLineBreaks),
                            snippetStore.current()
                        )
                    }
                    // Only a command was spoken: nothing to type, but the key is still pressed.
                    val commandOnly = spoken.text.isBlank() && spoken.action != TrailingAction.NONE
                    val cleanedText = spoken.text
                    val llmMillis = System.currentTimeMillis() - llmStart
                    // From here Cancel does nothing; if it came first, nothing is shown or typed.
                    if (!preview.seal()) awaitCancellation()
                    // The card shows the text for a moment after it is inserted, with Fix.
                    val recordId = UUID.randomUUID().toString()
                    if (commandOnly) {
                        preview.result.value = if (spoken.action == TrailingAction.SEND) {
                            VoiceCommands.SEND_PHRASE
                        } else {
                            VoiceCommands.ENTER_PHRASE
                        }
                    } else if (!appContext.isPassword && cleanedText.isNotBlank()) {
                        // A spoken spelling is remembered as a rule, unless the user kept their own words,
                        // and never from test audio, which must not touch the user's glossary.
                        if (!isTest && !keptMine && corrected.spellings.isNotEmpty()) {
                            preview.learned.value = glossaryStore.learnPairs(corrected.spellings)
                        }
                        preview.recordId.value = recordId
                        preview.result.value = cleanedText
                    }
                    Log.d(TAG, "Cleaned text: $cleanedText")

                    pipelineLog.add("asr=${asrMillis}ms llm=${llmMillis}ms llmReady=${postProcessor.isReady} skipped=$skipCleanup keptMine=$keptMine settled=${settled?.settledSpans ?: 0} tailWords=${settled?.tailWords ?: 0}")
                    // Real dictations never reach this file; only self-test audio does.
                    if (isTest) pipelineLog.add("raw=[$rawText] cleaned=[$cleanedText]")

                    // 6. Insert text at the cursor
                    // Set before the card lets go of the preview, so it stays up for the countdown.
                    preview.sending.value = spoken.action == TrailingAction.SEND
                    serviceBridge.hideRewritePreview(preview)
                    serviceBridge.updatePhase(AppPhase.INSERTING)
                    val insertion = if (commandOnly) {
                        Insertion(InsertResult.INSERTED)
                    } else {
                        textInserter.insert(cleanedText, sensitive = appContext.isPassword)
                    }
                    val inserted = insertion.result
                    // Fix can take it back only if it was typed, and nothing was pressed after it.
                    if (spoken.action == TrailingAction.NONE) preview.typed = insertion.typed
                    if (!commandOnly) {
                        insertNotice(cleanedText, inserted, appContext.isPassword)
                            ?.let(serviceBridge::showNotice)
                    }
                    // A key is never pressed after text that did not get in.
                    if (spoken.action != TrailingAction.NONE && inserted == InsertResult.INSERTED) {
                        pressAfterInsert(spoken.action, preview)
                    } else {
                        preview.sending.value = false
                    }

                    // 7. Save to history
                    val record = TranscriptionRecord(
                        id = recordId,
                        rawText = rawText,
                        filteredText = filteredText,
                        cleanedText = cleanedText,
                        appContext = appContext.appLabel,
                        timestampMillis = System.currentTimeMillis(),
                        durationMillis = audioMillis,
                        asrMillis = asrMillis,
                        llmMillis = llmMillis,
                        totalMillis = System.currentTimeMillis() - processingStart,
                        cloudCleaned = cloudUsed.get() && !keptMine
                    )
                    // Text dictated into a password field is never stored.
                    if (!appContext.isPassword) {
                        historyRepository.add(record)

                        // 8. Optional best-effort export without delaying idle.
                        scope.launch { transcriptExporter.export(record, samples, settings) }
                    }

                    serviceBridge.updatePhase(AppPhase.IDLE)
                    pipelineLog.add("end: done, inserted=$inserted")
                }
                if (!finished) {
                    serviceBridge.hideRewritePreview(preview)
                    serviceBridge.updatePhase(AppPhase.IDLE)
                    pipelineLog.add("end: cancelled by user")
                    if (!secret) {
                        // Pieces finished after stop can be more than the live words.
                        val pieces = CustomWords.apply(session?.textSoFar.orEmpty(), glossaryStore.current())
                        val longest = if (pieces.length > transcribed.length) pieces else transcribed
                        keepCancelled(longest, stoppedIn?.appLabel.orEmpty(), audioMillis, cloudUsed.get())
                    }
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Pipeline error", e)
                // A message can quote the dictated text, so the file gets the type only.
                pipelineLog.add("end: error ${e.javaClass.simpleName}")
                handleError(NOTICE_ERROR)
            } finally {
                // The early exits: no audio, no speech, an error.
                // A session left open by an error would keep reading the next recording.
                session?.cancel()
                settled?.cancel()
                rewrite?.cancel()
                serviceBridge.hideRewritePreview(preview)
                if (processing === preview) processing = null
            }
        }
    }

    /**
     * Presses Enter, or Send after a countdown the card can cancel, in the field the text went into.
     * The press is dropped when the keyboard has moved to another field in the meantime.
     */
    private fun pressAfterInsert(action: TrailingAction, preview: RewritePreview) {
        val send = action == TrailingAction.SEND
        val field = serviceBridge.accessibilityService?.focusedFieldKey()
        trailingKey?.cancel()
        trailingKey = scope.launch {
            try {
                if (send) {
                    if (!preview.waitToSend(SEND_DELAY_MS)) {
                        pipelineLog.add("trailing: send cancelled")
                        return@launch
                    }
                } else {
                    delay(ENTER_DELAY_MS)
                }
                val service = serviceBridge.accessibilityService
                val pressed = field != null && service != null && service.focusedFieldKey() == field &&
                    service.pressEnter(send)
                pipelineLog.add("trailing: ${if (send) "send" else "enter"} pressed=$pressed")
                if (!pressed) serviceBridge.showNotice(if (send) "Could not send it there" else "Could not press Enter there")
            } finally {
                preview.sending.value = false
            }
        }
    }

    /** A cancelled dictation is not typed anywhere, but History can still give it back. */
    private suspend fun keepCancelled(text: String, appLabel: String, audioMillis: Long, cloudCleaned: Boolean) {
        if (text.isBlank()) return
        historyRepository.add(
            TranscriptionRecord(
                id = UUID.randomUUID().toString(),
                rawText = text,
                filteredText = text,
                cleanedText = text,
                appContext = appLabel,
                timestampMillis = System.currentTimeMillis(),
                durationMillis = audioMillis,
                cloudCleaned = cloudCleaned
            )
        )
    }

    /**
     * Cancels the current recording without processing.
     */
    fun cancelRecording() {
        if (!isRecording) return
        isRecording = false
        serviceBridge.updateLiveWords(null)

        chunkSession?.cancel()
        chunkSession = null
        settledCleanup?.cancel()
        settledCleanup = null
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
        // A pipeline cancelled before it began never reaches its finally.
        processing = null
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

    private fun handleError(notice: String) {
        serviceBridge.showNotice(notice)
        scope.launch {
            serviceBridge.updatePhase(AppPhase.ERROR)
            feedbackManager.onError()
            delay(ERROR_DISPLAY_DURATION_MS)
            // A recording started while the error showed keeps its own phase.
            if (serviceBridge.phase.value == AppPhase.ERROR) serviceBridge.updatePhase(AppPhase.IDLE)
        }
    }
}

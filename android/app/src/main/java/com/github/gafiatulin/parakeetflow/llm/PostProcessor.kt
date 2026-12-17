package com.github.gafiatulin.parakeetflow.llm

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryStore
import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupOutcome
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupRouter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PostProcessor @Inject constructor(
    private val promptBuilder: PromptBuilder,
    private val glossaryStore: GlossaryStore,
    private val router: CleanupRouter
) {
    companion object {
        private const val TAG = "PostProcessor"
        private const val MIN_REWRITE_TIMEOUT_MS = 30_000L

        // Measured on the Flip4 (2026-12-15): about 2 s plus 0.043 s per word, so 862 words took 30 s
        // and were inserted uncleaned. This allows about three times that.
        private const val REWRITE_BASE_MS = 10_000L
        private const val REWRITE_PER_WORD_MS = 120L

        /** How long the model may take for [text] before the raw text is used instead. */
        internal fun rewriteTimeoutMs(text: String): Long =
            maxOf(MIN_REWRITE_TIMEOUT_MS, REWRITE_BASE_MS + REWRITE_PER_WORD_MS * CleanupWords.countWords(text))
    }

    @Volatile
    private var engine: Engine? = null

    // LiteRT-LM runs one conversation at a time, and an abandoned rewrite may still be winding down.
    private val slot = NativeJobSlot()

    @Volatile
    private var isInitialized = false

    val isReady: Boolean
        get() = isInitialized

    suspend fun initialize(modelPath: String, useGpu: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        slot.exclusive { load(modelPath, useGpu) }
    }

    private fun load(modelPath: String, useGpu: Boolean): Boolean {
        try {
            closeEngine()

            val modelFile = java.io.File(modelPath)
            if (!modelFile.exists()) {
                Log.e(TAG, "Model file does not exist: $modelPath")
                return false
            }

            // GPU init can OOM-kill the process on some devices, so only attempt
            // GPU when the user explicitly opts in.
            val backend = if (useGpu) Backend.GPU() else Backend.CPU()
            val eng = try {
                val config = EngineConfig(modelPath = modelPath, backend = backend)
                Engine(config).also {
                    it.initialize()
                    Log.i(TAG, "LLM engine initialized on ${if (useGpu) "GPU" else "CPU"}")
                }
            } catch (e: Exception) {
                if (!useGpu) throw e
                Log.w(TAG, "GPU init failed, falling back to CPU", e)
                val cpuConfig = EngineConfig(modelPath = modelPath, backend = Backend.CPU())
                Engine(cpuConfig).also {
                    it.initialize()
                    Log.i(TAG, "LLM engine initialized on CPU (GPU fallback)")
                }
            }

            engine = eng
            isInitialized = true
            Log.i(TAG, "LLM engine ready from $modelPath")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize LLM engine", e)
            isInitialized = false
            return false
        }
    }

    suspend fun cleanup(
        rawText: String,
        appContext: AppContext,
        allowEmDashes: Boolean = false,
        promptOverride: String? = null,
        // Null means the names of the user's glossary; a test run can name its own.
        names: List<String>? = null,
        allowCloud: Boolean = !appContext.isPassword,
        lineBreaks: Boolean = false,
        trailingCommands: Boolean = false
    ): String = cleanupOutcome(rawText, appContext, allowEmDashes, promptOverride, names, allowCloud, lineBreaks, trailingCommands).text

    /**
     * [cleanup], plus whether the optional cloud model (not the phone's) wrote the result.
     * With [lineBreaks] a spoken "new line" or "new paragraph" is kept out of the model's hands
     * (see [cleanKeepingCommands]); so is a trailing "press send" or "press enter" with
     * [trailingCommands].
     */
    suspend fun cleanupOutcome(
        rawText: String,
        appContext: AppContext,
        allowEmDashes: Boolean = false,
        promptOverride: String? = null,
        names: List<String>? = null,
        allowCloud: Boolean = !appContext.isPassword,
        lineBreaks: Boolean = false,
        trailingCommands: Boolean = false
    ): CleanupOutcome = withContext(Dispatchers.IO) {
        if (rawText.isBlank()) {
            return@withContext CleanupOutcome(rawText)
        }
        val glossary = glossaryStore.current()
        val systemPrompt = promptOverride
            ?: promptBuilder.buildSystemPrompt(appContext, allowEmDashes, names ?: glossary.names())
        cleanKeepingCommands(rawText, lineBreaks, promptBuilder::canSkipCleanup, trailingCommands) { part ->
            router.run(part, systemPrompt, glossary, allowCloud) {
                cleanLocally(part, systemPrompt, glossary)
            }
        }
    }

    private suspend fun cleanLocally(rawText: String, systemPrompt: String, glossary: Glossary): String {
        if (!isInitialized || engine == null) {
            Log.w(TAG, "LLM not initialized, returning raw text")
            return rawText
        }

        return try {
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(systemPrompt),
                samplerConfig = SamplerConfig(
                    topK = 1,
                    topP = 0.9,
                    temperature = 0.1,
                    seed = 0
                )
            )

            val result = slot.run(rewriteTimeoutMs(rawText)) { stopSwitch ->
                val eng = engine?.takeIf { isInitialized } ?: return@run null
                eng.createConversation(convConfig).use { conv ->
                    if (!stopSwitch.arm(conv::cancelProcess)) return@use null
                    try {
                        // Some models emit thinking tags even when asked not to.
                        promptBuilder.stripReply(conv.sendMessage(promptBuilder.wrapTranscript(rawText)).toString())
                    } finally {
                        stopSwitch.disarm()
                    }
                }
            }

            val chosen = promptBuilder.chooseReply(rawText, result, glossary)
            if (result.isNullOrBlank()) {
                Log.w(TAG, "LLM timed out or returned empty, using raw text")
            } else if (chosen === rawText) {
                Log.w(TAG, "LLM answered instead of cleaning, using raw text")
            }
            chosen
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "LLM cleanup failed, returning raw text", e)
            rawText
        }
    }

    /** Stops taking rewrites at once; the engine itself closes after the running one ends. */
    fun release() {
        isInitialized = false
        slot.closeWhenIdle { closeEngine() }
    }

    private fun closeEngine() {
        isInitialized = false
        val old = engine ?: return
        engine = null
        try {
            old.close()
            Log.i(TAG, "LLM engine released")
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing LLM engine", e)
        }
    }
}

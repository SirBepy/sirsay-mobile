package com.github.gafiatulin.parakeetflow.llm.cloud

import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.core.model.CloudConfig
import com.github.gafiatulin.parakeetflow.core.util.CustomWords
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** The cleaned text, and whether a cloud model (not the phone's) produced it. */
class CleanupOutcome(val text: String, val viaCloud: Boolean = false)

/**
 * Decides where a cleanup runs. The cloud is tried only when the user switched it on, saved a key
 * and the text is not going into a password box; any failure falls back to the local model, so a
 * dictation is never lost to a network problem.
 */
class CleanupRouter(
    private val config: suspend () -> CloudConfig,
    private val key: suspend () -> String?,
    private val client: CloudCleanupClient,
    private val promptBuilder: PromptBuilder,
    private val timeoutMs: Long = CLOUD_TIMEOUT_MS,
    // Only ever called with a short reason: never the text, the key or a response body.
    private val log: (String) -> Unit = {}
) {
    companion object {
        const val CLOUD_TIMEOUT_MS = 15_000L
        private const val TEST_SAMPLE = "um so this is a quick test of the cloud cleanup"
    }

    /**
     * Cleans [rawText] in the cloud when allowed, else (or when that fails) with [local].
     * [systemPrompt] is the same prompt the local model gets.
     */
    suspend fun run(
        rawText: String,
        systemPrompt: String,
        glossary: Glossary,
        allowCloud: Boolean,
        local: suspend () -> String
    ): CleanupOutcome {
        val cloud = if (allowCloud) tryCloud(rawText, systemPrompt, glossary) else null
        return cloud?.let { CleanupOutcome(it, viaCloud = true) } ?: CleanupOutcome(local())
    }

    private suspend fun tryCloud(rawText: String, systemPrompt: String, glossary: Glossary): String? {
        val cfg = config()
        if (!cfg.enabled || !cfg.isComplete) return null
        val apiKey = key()?.takeIf { it.isNotBlank() } ?: return null
        val reply = try {
            withTimeoutOrNull(timeoutMs) {
                client.complete(cfg, apiKey, systemPrompt, promptBuilder.wrapTranscript(rawText))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("cloud cleanup failed: ${e.javaClass.simpleName}, using the local model")
            return null
        }
        if (reply == null) {
            log("cloud cleanup timed out, using the local model")
            return null
        }
        val cleaned = promptBuilder.stripReply(reply)
        if (cleaned.isBlank() || promptBuilder.looksLikeAnswer(rawText, cleaned)) {
            log("cloud cleanup answered instead of cleaning, using the local model")
            return null
        }
        return CustomWords.apply(cleaned, glossary)
    }

    /** Sends a fixed sample (no dictated text) and says in a sentence whether the setup works. */
    suspend fun test(): String {
        val prompt = promptBuilder.buildSystemPrompt(AppContext())
        val cfg = config()
        if (!cfg.isComplete) return "Fill in the model and a valid https address first"
        val apiKey = key()?.takeIf { it.isNotBlank() } ?: return "Save a key first"
        val start = System.currentTimeMillis()
        return try {
            val reply = withTimeoutOrNull(timeoutMs) {
                client.complete(cfg, apiKey, prompt, promptBuilder.wrapTranscript(TEST_SAMPLE))
            } ?: return "No answer within ${timeoutMs / 1000} seconds"
            val seconds = (System.currentTimeMillis() - start) / 1000.0
            if (promptBuilder.stripReply(reply).isBlank()) "The model answered with nothing"
            else "Works: the model answered in ${"%.1f".format(java.util.Locale.US, seconds)} s"
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            e.message ?: "The request failed"
        } catch (e: Exception) {
            "Could not reach the service (${e.javaClass.simpleName})"
        }
    }
}

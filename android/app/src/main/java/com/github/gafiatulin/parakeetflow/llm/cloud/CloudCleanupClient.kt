package com.github.gafiatulin.parakeetflow.llm.cloud

import com.github.gafiatulin.parakeetflow.core.model.CloudConfig
import com.github.gafiatulin.parakeetflow.core.model.CloudProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One HTTP request to a cloud model. */
class CloudRequest(val url: String, val headers: Map<String, String>, val body: String) {
    // The headers hold the API key, so a stray log or string template must never print them.
    override fun toString() = "CloudRequest(${url.substringBefore('?')})"
}

class CloudReply(val code: Int, val body: String)

/** The only code that sends anything to the network for the cloud cleanup. */
interface CloudTransport {
    suspend fun post(request: CloudRequest): CloudReply
}

/** What went wrong, in words that never include the response body or the key. */
class CloudException(val status: Int?, message: String) : Exception(message)

/** Builds the request for a provider and reads the cleaned text out of its reply. */
class CloudCleanupClient(private val transport: CloudTransport) {

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }
        private const val ANTHROPIC_VERSION = "2023-06-01"

        // Replies are about as long as the transcript; this only stops a runaway one.
        private fun maxTokens(transcript: String) = (transcript.length / 2 + 256).coerceIn(512, 8192)

        internal fun buildRequest(
            config: CloudConfig,
            key: String,
            systemPrompt: String,
            userMessage: String
        ): CloudRequest {
            val endpoint = config.endpoint ?: throw CloudException(null, "The address is not a valid https address")
            return when (config.provider) {
                CloudProvider.ANTHROPIC -> CloudRequest(
                    url = endpoint,
                    headers = mapOf("x-api-key" to key, "anthropic-version" to ANTHROPIC_VERSION),
                    body = buildJsonObject {
                        put("model", config.model.trim())
                        put("max_tokens", maxTokens(userMessage))
                        put("system", systemPrompt)
                        put("messages", buildJsonArray {
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", userMessage)
                            })
                        })
                    }.toString()
                )
                CloudProvider.OPENAI_COMPATIBLE -> CloudRequest(
                    url = endpoint,
                    headers = mapOf("Authorization" to "Bearer $key"),
                    body = buildJsonObject {
                        put("model", config.model.trim())
                        put("messages", buildJsonArray {
                            add(buildJsonObject {
                                put("role", "system")
                                put("content", systemPrompt)
                            })
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", userMessage)
                            })
                        })
                    }.toString()
                )
            }
        }

        internal fun parseReply(provider: CloudProvider, body: String): String? = runCatching {
            val root = JSON.parseToJsonElement(body).jsonObject
            when (provider) {
                CloudProvider.ANTHROPIC -> root["content"]?.jsonArray
                    ?.filter { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "text" }
                    ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                CloudProvider.OPENAI_COMPATIBLE -> root["choices"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            }
        }.getOrNull()

        /** True when the model stopped at its length limit, so its reply is only the start of the text. */
        internal fun isTruncated(provider: CloudProvider, body: String): Boolean = runCatching {
            val root = JSON.parseToJsonElement(body).jsonObject
            when (provider) {
                CloudProvider.ANTHROPIC -> root["stop_reason"]?.jsonPrimitive?.contentOrNull == "max_tokens"
                CloudProvider.OPENAI_COMPATIBLE ->
                    root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("finish_reason")
                        ?.jsonPrimitive?.contentOrNull == "length"
            }
        }.getOrDefault(false)

        /** A hint for the Test button; the body of the reply is never shown. */
        fun describeStatus(status: Int) = when (status) {
            401, 403 -> "The key was refused (HTTP $status)"
            404 -> "Address or model not found (HTTP 404)"
            429 -> "Rate limited or out of credit (HTTP 429)"
            else -> "The service answered HTTP $status"
        }
    }

    /** The model's reply to [userMessage] under [systemPrompt]. Throws [CloudException] or [IOException]. */
    suspend fun complete(config: CloudConfig, key: String, systemPrompt: String, userMessage: String): String {
        val reply = transport.post(buildRequest(config, key, systemPrompt, userMessage))
        if (reply.code !in 200..299) throw CloudException(reply.code, describeStatus(reply.code))
        if (isTruncated(config.provider, reply.body)) throw CloudException(reply.code, "The reply was cut short")
        return parseReply(config.provider, reply.body)?.takeIf { it.isNotBlank() }
            ?: throw CloudException(reply.code, "The reply had no text")
    }
}

/** The real transport. It follows no redirect, because a redirect could carry the key to another host. */
class OkHttpCloudTransport(
    callTimeoutMs: Long,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .build()
) : CloudTransport {

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()

        // A cleaned dictation is far smaller; this only bounds a misbehaving server.
        const val MAX_BODY_BYTES = 4L * 1024 * 1024
    }

    override suspend fun post(request: CloudRequest): CloudReply = suspendCancellableCoroutine { cont ->
        val builder = Request.Builder().url(request.url).post(request.body.toRequestBody(JSON_TYPE))
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        val call = client.newCall(builder.build())
        // Giving up (timeout, cancel) must stop the upload, not leave it running in the background.
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val text = runCatching { it.peekBody(MAX_BODY_BYTES).string() }.getOrDefault("")
                    if (cont.isActive) cont.resume(CloudReply(it.code, text))
                }
            }
        })
    }
}

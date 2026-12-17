package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.core.model.CloudConfig
import com.github.gafiatulin.parakeetflow.core.model.CloudProvider
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupRouter
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudCleanupClient
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudReply
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudRequest
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudTransport
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CloudCleanupTest {

    // Made up for these tests; it is not a real key.
    private val fakeKey = "FAKE-test-key-not-a-real-credential"
    private val raw = "um so i went to the shop and bought milk"
    private val cleaned = "I went to the shop and bought milk."
    private val prompts = PromptBuilder()
    private val prompt = prompts.buildSystemPrompt(AppContext())

    private class FakeTransport(private val reply: suspend (CloudRequest) -> CloudReply) : CloudTransport {
        val requests = mutableListOf<CloudRequest>()
        override suspend fun post(request: CloudRequest): CloudReply {
            requests += request
            return reply(request)
        }
    }

    private fun anthropicOk(text: String = cleaned) =
        CloudReply(200, """{"content":[{"type":"text","text":${quote(text)}}]}""")

    private fun quote(text: String) = "\"" + text.replace("\"", "\\\"") + "\""

    private fun router(
        transport: CloudTransport,
        config: CloudConfig = CloudConfig(enabled = true),
        key: String? = fakeKey,
        timeoutMs: Long = 2_000L,
        log: MutableList<String> = mutableListOf()
    ) = CleanupRouter(
        config = { config },
        key = { key },
        client = CloudCleanupClient(transport),
        promptBuilder = prompts,
        timeoutMs = timeoutMs,
        log = { log += it }
    )

    private fun run(router: CleanupRouter, allowCloud: Boolean = true, local: () -> String = { "LOCAL" }): Pair<String, Boolean> =
        runBlocking {
            val localCalls = { local() }
            val out = router.run(raw, prompt, Glossary(), allowCloud) { localCalls() }
            out.text to out.viaCloud
        }

    @Test
    fun `cloud cleanup is off by default and sends nothing`() {
        assertFalse(UserSettings().cloudCleanupEnabled)
        assertFalse(CloudConfig().enabled)
        val transport = FakeTransport { anthropicOk() }
        val (text, viaCloud) = run(router(transport, config = CloudConfig()))
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `turned on without a key sends nothing`() {
        val transport = FakeTransport { anthropicOk() }
        val (text, viaCloud) = run(router(transport, key = null))
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `a password field never goes to the cloud`() {
        val transport = FakeTransport { anthropicOk() }
        val (text, viaCloud) = run(router(transport), allowCloud = false)
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `an address that is not https sends nothing`() {
        val transport = FakeTransport { anthropicOk() }
        val config = CloudConfig(true, CloudProvider.OPENAI_COMPATIBLE, "http://example.test/v1", "some-model")
        val (text, _) = run(router(transport, config = config))
        assertEquals("LOCAL", text)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `turned on with a key the cloud text is used and marked`() {
        val transport = FakeTransport { anthropicOk() }
        var localCalled = false
        val (text, viaCloud) = run(router(transport)) { localCalled = true; "LOCAL" }
        assertEquals(cleaned, text)
        assertTrue(viaCloud)
        assertFalse(localCalled)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `the cloud gets the same cleanup prompt as the local model`() {
        val transport = FakeTransport { anthropicOk() }
        run(router(transport))
        val body = transport.requests.single().body
        // The JSON escapes the prompt's line breaks and quotes, so compare its first rule line.
        assertTrue(body.contains("You are a text cleaner, not an assistant."))
        assertTrue(body.contains("<transcript>\\n$raw\\n</transcript>"))
    }

    @Test
    fun `a timeout falls back to the local cleanup`() {
        val transport = FakeTransport { awaitCancellation() }
        val log = mutableListOf<String>()
        val (text, viaCloud) = run(router(transport, timeoutMs = 50, log = log))
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
        assertEquals(1, transport.requests.size)
        assertTrue(log.single().contains("timed out"))
    }

    @Test
    fun `the cloud timeout is fifteen seconds`() {
        assertEquals(15_000L, CleanupRouter.CLOUD_TIMEOUT_MS)
    }

    @Test
    fun `an http error falls back to the local cleanup`() {
        val transport = FakeTransport { CloudReply(500, "boom") }
        val (text, viaCloud) = run(router(transport))
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
    }

    @Test
    fun `a network error falls back to the local cleanup`() {
        val transport = FakeTransport { throw IOException("no route") }
        val (text, viaCloud) = run(router(transport))
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
    }

    @Test
    fun `an empty or unreadable reply falls back to the local cleanup`() {
        for (body in listOf("not json", """{"content":[]}""", """{"content":[{"type":"text","text":"  "}]}""")) {
            val transport = FakeTransport { CloudReply(200, body) }
            assertEquals("LOCAL", run(router(transport)).first)
        }
    }

    @Test
    fun `a reply that answers instead of cleaning falls back to the local cleanup`() {
        val answer = "Sure! Here is a long friendly answer about shops, milk and many other things you did not ask about."
        val transport = FakeTransport { anthropicOk(answer) }
        val (text, viaCloud) = run(router(transport))
        assertEquals("LOCAL", text)
        assertFalse(viaCloud)
    }

    @Test
    fun `a reply cut at the length limit falls back to the local cleanup`() {
        val anthropic = CloudReply(200, """{"stop_reason":"max_tokens","content":[{"type":"text","text":"I went to"}]}""")
        assertEquals("LOCAL", run(router(FakeTransport { anthropic })).first)
        val openAi = CloudReply(200, """{"choices":[{"finish_reason":"length","message":{"content":"I went to"}}]}""")
        val config = CloudConfig(true, CloudProvider.OPENAI_COMPATIBLE, "https://example.test/v1", "m")
        assertEquals("LOCAL", run(router(FakeTransport { openAi }, config = config)).first)
    }

    @Test
    fun `a base address with a query string sends nothing`() {
        val transport = FakeTransport { anthropicOk() }
        val config = CloudConfig(true, CloudProvider.OPENAI_COMPATIBLE, "https://example.test/v1?x=1", "m")
        assertEquals("LOCAL", run(router(transport, config = config)).first)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `failures are logged without the text, the key or the reply`() {
        val log = mutableListOf<String>()
        val transport = FakeTransport { CloudReply(401, "secret reply body $fakeKey") }
        run(router(transport, log = log))
        val all = log.joinToString("\n")
        assertTrue(all.isNotEmpty())
        assertFalse(all.contains(fakeKey))
        assertFalse(all.contains("secret reply body"))
        assertFalse(all.contains("shop"))
    }

    @Test
    fun `the anthropic request carries the key in its header only`() {
        val request = CloudCleanupClient.buildRequest(CloudConfig(true), fakeKey, "SYSTEM", "USER")
        assertEquals("https://api.anthropic.com/v1/messages", request.url)
        assertEquals(fakeKey, request.headers["x-api-key"])
        assertFalse(request.body.contains(fakeKey))
        assertFalse(request.toString().contains(fakeKey))
        assertTrue(request.body.contains("\"system\":\"SYSTEM\""))
    }

    @Test
    fun `the openai compatible request uses the base url, bearer key and the model`() {
        val config = CloudConfig(true, CloudProvider.OPENAI_COMPATIBLE, "https://example.test/v1/", " my-model ")
        val request = CloudCleanupClient.buildRequest(config, fakeKey, "SYSTEM", "USER")
        assertEquals("https://example.test/v1/chat/completions", request.url)
        assertEquals("Bearer $fakeKey", request.headers["Authorization"])
        assertTrue(request.body.contains("\"model\":\"my-model\""))
        assertFalse(request.body.contains(fakeKey))
    }

    @Test
    fun `an openai compatible reply is read from the first choice`() {
        val reply = """{"choices":[{"message":{"role":"assistant","content":"Hello there."}}]}"""
        assertEquals("Hello there.", CloudCleanupClient.parseReply(CloudProvider.OPENAI_COMPATIBLE, reply))
        assertNull(CloudCleanupClient.parseReply(CloudProvider.OPENAI_COMPATIBLE, "{}"))
    }

    @Test
    fun `the test button says what went wrong without showing the reply`() {
        val transport = FakeTransport { CloudReply(401, "secret reply body") }
        val message = runBlocking { router(transport).test() }
        assertTrue(message.contains("401"))
        assertFalse(message.contains("secret"))
        val works = runBlocking { router(FakeTransport { anthropicOk() }).test() }
        assertTrue(works.startsWith("Works"))
        assertEquals("Save a key first", runBlocking { router(FakeTransport { anthropicOk() }, key = null).test() })
    }
}

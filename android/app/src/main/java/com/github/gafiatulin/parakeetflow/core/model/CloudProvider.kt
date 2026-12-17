package com.github.gafiatulin.parakeetflow.core.model

/** The cloud services the optional cloud cleanup can talk to. */
enum class CloudProvider(val label: String) {
    ANTHROPIC("Anthropic"),
    OPENAI_COMPATIBLE("OpenAI-compatible");

    companion object {
        const val ANTHROPIC_URL = "https://api.anthropic.com/v1/messages"
        const val DEFAULT_ANTHROPIC_MODEL = "claude-haiku-5-5"
        const val DEFAULT_OPENAI_URL = "https://api.openai.com/v1"

        fun fromName(name: String?): CloudProvider =
            entries.firstOrNull { it.name == name } ?: ANTHROPIC
    }
}

/**
 * Where the cloud cleanup is sent. It never holds the API key: that lives only in the encrypted
 * key file (CloudKeyStore), so a settings dump or a copy of this object cannot leak it.
 */
data class CloudConfig(
    val enabled: Boolean = false,
    val provider: CloudProvider = CloudProvider.ANTHROPIC,
    val baseUrl: String = CloudProvider.DEFAULT_OPENAI_URL,
    val model: String = CloudProvider.DEFAULT_ANTHROPIC_MODEL
) {
    /** The URL the request goes to, or null when the settings cannot form a safe one. */
    val endpoint: String?
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> CloudProvider.ANTHROPIC_URL
            CloudProvider.OPENAI_COMPATIBLE -> openAiEndpoint(baseUrl)
        }

    /** True when a request can be formed; the key is checked separately. */
    val isComplete: Boolean
        get() = model.isNotBlank() && endpoint != null

    companion object {
        private const val CHAT_PATH = "/chat/completions"

        // https only: the key travels in a header, and a redirect or plain http would expose it.
        internal fun openAiEndpoint(baseUrl: String): String? {
            val base = baseUrl.trim().trimEnd('/')
            if (!base.startsWith("https://") || base.length <= "https://".length) return null
            if (base.any { it.isWhitespace() } || '?' in base || '#' in base) return null
            return if (base.endsWith(CHAT_PATH)) base else base + CHAT_PATH
        }
    }
}

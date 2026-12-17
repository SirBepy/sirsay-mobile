package com.github.gafiatulin.parakeetflow.core.di

import android.util.Log
import com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupRouter
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudCleanupClient
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudKeyStore
import com.github.gafiatulin.parakeetflow.llm.cloud.OkHttpCloudTransport
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import javax.inject.Singleton

/**
 * Hilt module for LLM-related bindings. PostProcessor and PromptBuilder are self-provided via
 * @Singleton @Inject constructor; the cloud cleanup router needs its settings and key wired in.
 */
@Module
@InstallIn(SingletonComponent::class)
object LlmModule {

    @Provides
    @Singleton
    fun cleanupRouter(
        preferences: PreferencesDataStore,
        keyStore: CloudKeyStore,
        promptBuilder: PromptBuilder
    ): CleanupRouter = CleanupRouter(
        config = { preferences.settings.first().cloudConfig },
        key = keyStore::read,
        client = CloudCleanupClient(OkHttpCloudTransport(CleanupRouter.CLOUD_TIMEOUT_MS)),
        promptBuilder = promptBuilder,
        log = { Log.w("CleanupRouter", it) }
    )
}

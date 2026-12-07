package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.model.deleteRetiredModels
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RetiredModelsTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `only the retired cleanup model is deleted`() {
        val models = folder.newFolder("models")
        val old = File(models, "qwen3-llm/model.litertlm").apply { parentFile!!.mkdirs(); writeText("old") }
        val current = File(models, "gemma4-llm/model.litertlm").apply { parentFile!!.mkdirs(); writeText("new") }

        deleteRetiredModels(models)

        assertFalse(old.parentFile!!.exists())
        assertTrue(current.exists())
    }
}

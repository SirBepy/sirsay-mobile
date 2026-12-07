package com.github.gafiatulin.parakeetflow.orchestrator

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stage-by-stage trace readable over adb (release builds strip debug logs).
 * Holds no dictated text, except for self-test audio.
 */
@Singleton
class PipelineLog @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    fun add(line: String) {
        runCatching {
            val file = File(context.getExternalFilesDir(null), "pipeline.log")
            if (file.length() > 100_000) file.delete()
            file.appendText("${System.currentTimeMillis()} $line\n")
        }
    }
}

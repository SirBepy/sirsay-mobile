package com.github.gafiatulin.parakeetflow.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.gafiatulin.parakeetflow.orchestrator.DictationOrchestrator
import com.github.gafiatulin.parakeetflow.orchestrator.PipelineLog
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject

/**
 * `adb shell am broadcast` entry point: feeds selftest.wav (16 kHz mono PCM16) through dictation.
 * With `--ez text true` it cleans the lines of selftest.txt instead and writes selftest-out.txt,
 * using selftest-prompt.txt as the system prompt when that file exists. With `--ez settled true`
 * the lines are the pieces of one dictation (`--el gap <ms>` apart) cleaned as a recording does.
 */
@AndroidEntryPoint
class SelfTestReceiver : BroadcastReceiver() {

    @Inject lateinit var orchestrator: DictationOrchestrator
    @Inject lateinit var pipelineLog: PipelineLog

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("text", false)) {
            val dir = context.getExternalFilesDir(null)
            val input = File(dir, "selftest.txt")
            if (!input.exists()) {
                pipelineLog.add("selftest: no text at ${input.absolutePath}")
                return
            }
            runCatching {
                orchestrator.processTestText(
                    lines = input.readLines().filter { it.isNotBlank() },
                    systemPrompt = File(dir, "selftest-prompt.txt").takeIf { it.exists() }?.readText(),
                    output = File(dir, "selftest-out.txt"),
                    settled = intent.getBooleanExtra("settled", false),
                    pieceGapMs = intent.getLongExtra("gap", 0L),
                    // Comma separated, or "none" for no names line; absent means the user's glossary.
                    names = intent.getStringExtra("names")?.split(',')?.map(String::trim)
                        ?.filter { it.isNotEmpty() && it != "none" }
                )
            }.onFailure { pipelineLog.add("selftest: unreadable text ${it.javaClass.simpleName}") }
            return
        }
        val wav = File(context.getExternalFilesDir(null), "selftest.wav")
        if (!wav.exists() || wav.length() <= 44) {
            pipelineLog.add("selftest: no wav at ${wav.absolutePath}")
            return
        }
        val pcm = ByteBuffer.wrap(wav.readBytes(), 44, wav.length().toInt() - 44)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        orchestrator.processTestAudio(FloatArray(pcm.remaining()) { pcm.get(it) / 32768f })
    }
}

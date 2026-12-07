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

/** `adb shell am broadcast` entry point: feeds selftest.wav (16 kHz mono PCM16) through dictation. */
@AndroidEntryPoint
class SelfTestReceiver : BroadcastReceiver() {

    @Inject lateinit var orchestrator: DictationOrchestrator
    @Inject lateinit var pipelineLog: PipelineLog

    override fun onReceive(context: Context, intent: Intent) {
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

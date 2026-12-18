package com.akshaya.akshaya

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import io.flutter.plugin.common.MethodChannel
import java.io.File

/** AKSHAYA's offline brain: an AI model file stored inside the app. No internet is used. */
object Brain {
    private var llm: LlmInference? = null
    private const val MODEL = "brain.task"

    private fun file(ctx: Context) = File(ctx.filesDir, MODEL)
    private fun main(block: () -> Unit) = Handler(Looper.getMainLooper()).post { block() }

    fun status(ctx: Context): Map<String, Any> {
        val f = file(ctx)
        return mapOf(
            "present" to f.exists(),
            "sizeMb" to (f.length() / 1048576).toInt(),
            "loaded" to (llm != null)
        )
    }

    fun import(ctx: Context, uri: Uri): String {
        close()
        val input = ctx.contentResolver.openInputStream(uri) ?: return "Could not read that file."
        input.use { i -> file(ctx).outputStream().use { o -> i.copyTo(o) } }
        return "Brain file imported (${file(ctx).length() / 1048576} MB)."
    }

    fun load(ctx: Context, result: MethodChannel.Result) {
        if (llm != null) {
            result.success("ready")
            return
        }
        val f = file(ctx)
        if (!f.exists()) {
            result.success("missing")
            return
        }
        Thread {
            val msg = try {
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(f.absolutePath)
                    .setMaxTokens(1024)
                    .build()
                llm = LlmInference.createFromOptions(ctx.applicationContext, options)
                "ready"
            } catch (e: Throwable) {
                "load failed: ${e.message}"
            }
            main { result.success(msg) }
        }.start()
    }

    fun generate(prompt: String, result: MethodChannel.Result) {
        val engine = llm
        if (engine == null) {
            result.success("[no-brain]")
            return
        }
        Thread {
            val out = try {
                engine.generateResponse(prompt)
            } catch (e: Throwable) {
                "[error] ${e.message}"
            }
            main { result.success(out) }
        }.start()
    }

    fun delete(ctx: Context): String {
        close()
        file(ctx).delete()
        return "Brain removed."
    }

    fun close() {
        try {
            llm?.close()
        } catch (_: Throwable) {
        }
        llm = null
    }
}

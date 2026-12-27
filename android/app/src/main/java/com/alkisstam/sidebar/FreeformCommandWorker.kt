package com.alkisstam.sidebar

import android.content.Context
import android.os.SystemClock
import android.util.Log
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FreeformCommandWorker(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private var process: rikka.shizuku.ShizukuRemoteProcess? = null
    private var input: BufferedWriter? = null
    private var output: BufferedReader? = null
    @Volatile private var closed = false

    fun execute(action: String, taskId: Int, callback: (Int, String, String) -> Unit) {
        if (closed) { callback(-1, "", "Worker closed"); return }
        try {
            executor.execute {
                val started = SystemClock.elapsedRealtime()
                try {
                    ensureStarted()
                    input!!.apply { write("$action $taskId\n"); flush() }
                    val response = output!!.readLine() ?: error("Worker disconnected")
                    val success = response == "FUWARI_APPLIED $action $taskId"
                    val failurePrefix = "FUWARI_ERROR $action $taskId "
                    check(success || response.startsWith(failurePrefix)) { "Unexpected worker response: $response" }
                    Log.i("Fuwari", "worker action=$action taskId=$taskId durationMs=${SystemClock.elapsedRealtime() - started} response=$response")
                    callback(if (success) 0 else -1, if (success) response else "", if (success) "" else response.removePrefix(failurePrefix))
                } catch (e: Exception) {
                    Log.e("Fuwari", "worker action=$action taskId=$taskId failed", e)
                    reset()
                    callback(-1, "", e.toString())
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            callback(-1, "", "Worker closed")
        }
    }

    private fun ensureStarted() {
        if (process != null) return
        check(!closed) { "Worker closed" }
        val apk = context.applicationInfo.sourceDir.replace("'", "'\\''")
        val p = Shizuku.newProcess(arrayOf("sh", "-c", "CLASSPATH='$apk' exec app_process /system/bin com.alkisstam.sidebar.FreeformTaskCommand serve"), null, null)
        process = p
        input = p.outputStream.bufferedWriter()
        output = p.inputStream.bufferedReader()
        Thread {
            try { p.errorStream.bufferedReader().useLines { lines -> lines.forEach { Log.e("Fuwari", "worker stderr: $it") } } }
            catch (e: Exception) { Log.w("Fuwari", "worker stderr closed", e) }
        }.start()
        Log.i("Fuwari", "worker started uid=${runCatching { Shizuku.getUid() }.getOrDefault(-1)}")
    }

    private fun reset() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { process?.destroy() }
        input = null; output = null; process = null
    }

    fun stopWhenIdle() {
        if (closed) return
        try { executor.execute { reset() } } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    fun close() {
        closed = true
        executor.shutdown()
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            runCatching { process?.destroy() }
            executor.shutdownNow()
        }
        reset()
    }
}

package com.starrynight.paperkite.util

import android.content.Context
import android.util.Log
import com.starrynight.paperkite.PaperKiteApp
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Persistent file logger for diagnostics.
 *
 * Logs are written to app-internal storage and can be exported via
 * the export page. Rotation: max 5 files × 512 KB each (~2.5 MB total).
 *
 * Usage:
 *   AppLogger.i("Monitor", "Clipboard captured: ${text.take(50)}...")
 *   AppLogger.e("Monitor", "Service crash", exception)
 */
object AppLogger {

    private const val TAG = "PaperKite"
    private const val MAX_FILE_SIZE = 512 * 1024L  // 512 KB
    private const val MAX_FILES = 5
    private const val LOG_DIR = "logs"

    private val formatter = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
        .withZone(ZoneId.of("Asia/Shanghai"))

    private val lock = ReentrantLock()
    private var writer: PrintWriter? = null
    private var currentFile: File? = null
    @Volatile private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        lock.withLock {
            if (initialized) return
            try {
                val dir = File(context.filesDir, LOG_DIR)
                if (!dir.exists()) dir.mkdirs()
                openNextFile(dir)
                initialized = true
                writeHeader()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to init logger", e)
            }
        }
    }

    private fun openNextFile(dir: File) {
        writer?.close()
        val timestamp = formatter.format(Instant.now())
            .replace(" ", "_").replace(":", "-").replace(".", "-")
        currentFile = File(dir, "paperkite_$timestamp.log")
        writer = PrintWriter(FileWriter(currentFile, true), true)
    }

    private fun writeHeader() {
        writer?.let { w ->
            w.println("══════════════════════════════════════════")
            w.println("纸鸢 PaperKite — 诊断日志")
            w.println("启动时间: ${formatter.format(Instant.now())}")
            w.println("══════════════════════════════════════════")
            w.flush()
        }
    }

    // ── Public API ───────────────────────────────────────────────────────

    fun i(tag: String, message: String) = log("INFO", tag, message, null)
    fun w(tag: String, message: String) = log("WARN", tag, message, null)
    fun e(tag: String, message: String, throwable: Throwable? = null) = log("ERROR", tag, message, throwable)
    fun d(tag: String, message: String) = log("DEBUG", tag, message, null)

    fun getLogFiles(): List<File> {
        val dir = File(PaperKiteApp.instance.filesDir, LOG_DIR)
        return if (dir.exists()) dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        else emptyList()
    }

    fun getMergedLogs(): String {
        return getLogFiles()
            .sortedBy { it.name }
            .joinToString("\n") { it.readText() }
    }

    fun clearLogs() {
        val dir = File(PaperKiteApp.instance.filesDir, LOG_DIR)
        if (dir.exists()) dir.listFiles()?.forEach { it.delete() }
    }

    // ── Internal ─────────────────────────────────────────────────────────

    private fun log(level: String, tag: String, message: String, throwable: Throwable?) {
        val timestamp = formatter.format(Instant.now())
        val line = buildString {
            append("$timestamp [$level/$tag] $message")
            if (throwable != null) {
                append("\n")
                append(getStackTrace(throwable))
            }
        }

        // Always print to Logcat
        when (level) {
            "ERROR" -> Log.e(TAG, "$tag: $message", throwable)
            "WARN" -> Log.w(TAG, "$tag: $message")
            "INFO" -> Log.i(TAG, "$tag: $message")
            "DEBUG" -> Log.d(TAG, "$tag: $message")
        }

        // Write to file
        lock.withLock {
            try {
                writer?.let { w ->
                    w.println(line)
                    w.flush()
                    checkRotation(File(PaperKiteApp.instance.filesDir, LOG_DIR))
                }
            } catch (_: Exception) {}
        }
    }

    private fun checkRotation(dir: File) {
        val f = currentFile ?: return
        if (f.length() >= MAX_FILE_SIZE) {
            // Rotate: delete oldest if too many
            val logs = getLogFiles()
            while (logs.size >= MAX_FILES) {
                logs.last().delete()
            }
            openNextFile(dir)
        }
    }

    private fun getStackTrace(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }
}

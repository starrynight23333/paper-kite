package com.starrynight.paperkite.util

import com.starrynight.paperkite.PaperKiteApp
import java.io.File
import java.util.Locale

/**
 * 存储占用统计与清理工具。
 *
 * - 缓存：`context.cacheDir` 递归求和
 * - 日志：`AppLogger.getLogFiles()` 求和
 * - 历史记录：`clipboard.db` 数据库文件大小
 */
object StorageStatsUtil {

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    /** 递归求目录（或单文件）总字节数。 */
    fun dirSize(file: File): Long {
        if (!file.exists()) return 0
        if (file.isFile) return file.length()
        var total = 0L
        file.listFiles()?.forEach { child -> total += dirSize(child) }
        return total
    }

    /** 递归删除目录内容（保留目录本身）。 */
    fun clearDir(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            file.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    child.deleteRecursively()
                } else {
                    child.delete()
                }
            }
        }
    }

    fun cacheSize(): Long {
        val ctx = PaperKiteApp.instance
        return dirSize(ctx.cacheDir)
    }

    fun clearCache() {
        clearDir(PaperKiteApp.instance.cacheDir)
    }

    fun logSize(): Long {
        return AppLogger.getLogFiles().sumOf { it.length() }
    }

    fun clearLogs() {
        AppLogger.clearLogs()
    }
}

package com.starrynight.paperkite.util

import android.content.Context
import com.starrynight.paperkite.R
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeUtils {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm").withLocale(Locale.US)

    // 固定 3 位毫秒 + UTC：保证字符串字典序 == 时间序。
    // Instant.toString() 会省略小数秒尾零（如 .000 vs .500），字典序会颠倒，故统一格式。
    // Locale.US 固定 ASCII 数字，避免阿拉伯/波斯语区域用非 ASCII 数字导致 Instant.parse 失败。
    private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
        .withZone(ZoneOffset.UTC)
        .withLocale(Locale.US)

    fun formatTime(context: Context, isoStr: String?): String {
        if (isoStr.isNullOrEmpty()) return ""
        val instant = try {
            Instant.parse(isoStr)
        } catch (_: Exception) {
            return ""
        }
        val d = instant.atZone(ZoneId.systemDefault())
        val now = Instant.now().atZone(ZoneId.systemDefault())
        val today = now.toLocalDate()
        val target = d.toLocalDate()

        val time = d.format(timeFormatter)
        return when {
            target == today -> context.getString(R.string.time_today, time)
            target == today.minusDays(1) -> context.getString(R.string.time_yesterday, time)
            d.year == now.year -> context.getString(R.string.time_md, d.monthValue, d.dayOfMonth, time)
            else -> context.getString(R.string.time_ymd, d.year, d.monthValue, d.dayOfMonth, time)
        }
    }

    fun nowIso(): String = timestampFormatter.format(Instant.now())

    /** 距今 [days] 天前的时间戳（回收站清理 deadline），与 [nowIso] 同格式保证可比。 */
    fun isoBefore(days: Int): String =
        timestampFormatter.format(Instant.now().minusSeconds(days * 86400L))

    /** 将任意 Instant 规整为固定格式（导入时把外部时间戳统一化，保证字典序）。 */
    fun formatTimestamp(instant: Instant): String = timestampFormatter.format(instant)
}

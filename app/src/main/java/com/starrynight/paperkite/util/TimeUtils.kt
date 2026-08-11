package com.starrynight.paperkite.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object TimeUtils {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun formatTime(isoStr: String?): String {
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
            target == today -> "今天 $time"
            target == today.minusDays(1) -> "昨天 $time"
            d.year == now.year -> "${d.monthValue}月${d.dayOfMonth}日 $time"
            else -> "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
        }
    }

    fun formatDate(isoStr: String?): String {
        if (isoStr.isNullOrEmpty()) return ""
        return try {
            val instant = Instant.parse(isoStr)
            val d = instant.atZone(ZoneId.systemDefault())
            d.format(dateFormatter)
        } catch (_: Exception) {
            ""
        }
    }

    fun getDateLabel(isoStr: String?): String {
        if (isoStr.isNullOrEmpty()) return "更早"
        return try {
            val instant = Instant.parse(isoStr)
            val target = instant.atZone(ZoneId.systemDefault()).toLocalDate()
            val today = LocalDate.now(ZoneId.systemDefault())
            when (target) {
                today -> "今天"
                today.minusDays(1) -> "昨天"
                else -> "更早"
            }
        } catch (_: Exception) {
            "更早"
        }
    }

    fun groupByDate(records: List<Pair<String, Any>>): List<GroupedRecords> {
        val groups = LinkedHashMap<String, MutableList<Any>>()
        for ((dateKey, record) in records) {
            val label = getDateLabel(dateKey)
            groups.getOrPut(label) { mutableListOf() }.add(record)
        }
        return listOf("今天", "昨天", "更早")
            .filter { it in groups }
            .map { GroupedRecords(it, groups[it]!!) }
    }

    fun nowIso(): String = Instant.now().toString()
}

data class GroupedRecords(
    val label: String,
    val items: List<Any>
)

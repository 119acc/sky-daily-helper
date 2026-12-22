package com.example.sky1111.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 季节所处阶段：未开始 / 进行中 / 已结束 */
enum class SeasonPhase { UPCOMING, ONGOING, ENDED }

private fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()

fun SeasonInfo.phaseOn(today: LocalDate): SeasonPhase {
    val start = parseDate(startDate)
    val end = parseDate(endDate)
    if (start == null || end == null) return SeasonPhase.ONGOING
    return when {
        today.isBefore(start) -> SeasonPhase.UPCOMING
        today.isAfter(end) -> SeasonPhase.ENDED
        else -> SeasonPhase.ONGOING
    }
}

/** 整个季节共多少天（含首尾） */
fun SeasonInfo.totalDays(): Int {
    val start = parseDate(startDate) ?: return 0
    val end = parseDate(endDate) ?: return 0
    return (ChronoUnit.DAYS.between(start, end) + 1).toInt().coerceAtLeast(1)
}

/** 今天是本季第几天（1 起，超出范围会被夹到 1..totalDays） */
fun SeasonInfo.dayNumber(today: LocalDate): Int {
    val start = parseDate(startDate) ?: return 0
    val total = totalDays()
    return (ChronoUnit.DAYS.between(start, today).toInt() + 1).coerceIn(1, total)
}

/** 距离结束还有几天（结束当天为 0；已结束为负） */
fun SeasonInfo.daysLeft(today: LocalDate): Int {
    val end = parseDate(endDate) ?: return 0
    return ChronoUnit.DAYS.between(today, end).toInt()
}

/** 距离开始还有几天（只在 UPCOMING 时有意义） */
fun SeasonInfo.daysUntilStart(today: LocalDate): Int {
    val start = parseDate(startDate) ?: return 0
    return ChronoUnit.DAYS.between(today, start).toInt()
}

/** 已经过去了多少比例（0..1） */
fun SeasonInfo.progress(today: LocalDate): Float {
    val total = totalDays()
    if (total <= 0) return 0f
    val start = parseDate(startDate) ?: return 0f
    val elapsed = ChronoUnit.DAYS.between(start, today).toFloat()
    return (elapsed / total).coerceIn(0f, 1f)
}

/** "2026.10.22 – 2027.01.13" */
fun SeasonInfo.rangeText(): String {
    fun fmt(s: String) = parseDate(s)?.let { "${it.year}.${it.monthValue.toString().padStart(2, '0')}.${it.dayOfMonth.toString().padStart(2, '0')}" } ?: s
    return "${fmt(startDate)} – ${fmt(endDate)}"
}

/** 状态短语：剩 23 天 / 今天结束 / 3 天后开启 / 已结束 */
fun SeasonInfo.statusText(today: LocalDate): String = when (phaseOn(today)) {
    SeasonPhase.ONGOING -> daysLeft(today).let { if (it <= 0) "今天结束" else "剩 $it 天" }
    SeasonPhase.UPCOMING -> daysUntilStart(today).let { if (it <= 0) "今天开启" else "$it 天后开启" }
    SeasonPhase.ENDED -> "已结束"
}

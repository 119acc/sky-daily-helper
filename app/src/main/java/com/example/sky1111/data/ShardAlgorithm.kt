package com.example.sky1111.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 碎石 / 季蜡算法 —— 设计文档 5.3 的纯函数实现。
 * 输入日期，输出类型；地点与场次由当日攻略数据覆盖，源数据优先级高于本算法。
 */
object ShardAlgorithm {

    val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
    private val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun today(): LocalDate = LocalDate.now(SHANGHAI)
    fun iso(date: LocalDate): String = date.format(ISO_DATE)

    /** 碎石类型：上半月周二黑/周六周日红；下半月周三黑/周五周日红；其余无 */
    fun shardType(date: LocalDate): ShardType {
        val dow = date.dayOfWeek
        return if (date.dayOfMonth >= 16) {
            when (dow) {
                DayOfWeek.WEDNESDAY -> ShardType.BLACK
                DayOfWeek.FRIDAY, DayOfWeek.SUNDAY -> ShardType.RED
                else -> ShardType.NONE
            }
        } else {
            when (dow) {
                DayOfWeek.TUESDAY -> ShardType.BLACK
                DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> ShardType.RED
                else -> ShardType.NONE
            }
        }
    }

    /** 每场 52 分钟，按星期取起始时刻表 */
    private fun startMinutes(date: LocalDate, type: ShardType): List<Int> {
        return when (type) {
            ShardType.RED -> when (date.dayOfWeek) {
                DayOfWeek.SUNDAY -> listOf(7 * 60 + 8, 13 * 60 + 8, 19 * 60 + 8, 21 * 60 + 8)
                DayOfWeek.FRIDAY -> listOf(11 * 60 + 8, 13 * 60 + 8, 19 * 60 + 8, 21 * 60 + 8)
                DayOfWeek.SATURDAY -> listOf(10 * 60 + 8, 13 * 60 + 8, 19 * 60 + 8, 21 * 60 + 8)
                else -> listOf(7 * 60 + 8, 13 * 60 + 8, 19 * 60 + 8, 21 * 60 + 8)
            }

            ShardType.BLACK -> when (date.dayOfWeek) {
                DayOfWeek.TUESDAY -> listOf(9 * 60 + 8, 14 * 60 + 8, 19 * 60 + 8)
                DayOfWeek.WEDNESDAY -> listOf(9 * 60 + 8, 15 * 60 + 8, 21 * 60 + 8)
                else -> listOf(9 * 60 + 8, 15 * 60 + 8, 21 * 60 + 8)
            }

            ShardType.NONE -> emptyList()
        }
    }

    private fun fmt(minutesOfDay: Int): String {
        val h = minutesOfDay / 60
        val m = minutesOfDay % 60
        // 固定 Locale.US：避免系统语言把数字格式化成非西文数字
        return String.format(java.util.Locale.US, "%d:%02d", h, m)
    }

    /** 场次时间窗，每场 52 分钟 */
    fun shardTimes(date: LocalDate, type: ShardType): List<ShardTime> =
        startMinutes(date, type).map { ShardTime(fmt(it), fmt(it + 52)) }

    /** 地点池（黑暗腐蚀轮换）—— 算法生成值，会被当日攻略覆盖 */
    private val SHARD_PLACES = listOf(
        "霞谷 · 雪隐峰", "雨林 · 水母洞", "暮土 · 遗忘码头", "禁阁 · 星河",
        "云野 · 浮岛", "霞谷 · 溜冰场", "雨林 · 智慧岩壁", "暮土 · 四龙图"
    )

    fun shardPlace(date: LocalDate): String {
        val idx = (date.toEpochDay() % SHARD_PLACES.size).toInt()
        return SHARD_PLACES[idx.coerceAtLeast(0)]
    }

    /** 季蜡五图固定轮换 */
    private val SEASON_MAPS = listOf("云野", "雨林", "霞谷", "暮土", "禁阁")

    fun seasonCandleMap(date: LocalDate): String {
        val idx = (date.toEpochDay() % SEASON_MAPS.size).toInt()
        return SEASON_MAPS[idx.coerceAtLeast(0)]
    }
}

package com.example.sky1111.data

import java.time.LocalDate

/** 某一天的边界事件：开始 / 进行中 / 结束 */
enum class BoundaryKind { NONE, START, ONGOING, END }

/**
 * 某一天的统一摘要 —— 日历、未来 7 天、日详情的唯一数据入口。
 *
 * 合并规则（字段级唯一权威源，避免多源重复/冲突）：
 *   ① 当天（= today 且有 live 速报）：直接用 Report（skydaily 官方小精灵为准，9game 补大蜡/季蜡兜底/日程）
 *   ② 过去某天：用 skydaily /v1/daily/{date} 的历史速报存档（实报，非预测）
 *   ③ 未来或没有存档的日期：只用规则预测碎石类型，地点/场次留空、不编造
 *   ④ 活动：来自 skydaily 公告历史解析（官方公告）
 *   ⑤ 复刻：BWIKI 旅行先祖回归记录 + 网易大神官方动态预告（已按开始日去重，已公布身份优先）
 */
data class DayDigest(
    val date: LocalDate,
    val shardType: ShardType,
    val shardPlace: String,
    val shardTimes: List<ShardTime>,
    /** true = 只有规则预测，没有当日实际速报 */
    val shardPrediction: Boolean,
    val seasonMap: String,
    val bigMaps: List<String>,
    val tasks: List<DailyTask>,
    val event: ScheduleItem?,
    val eventKind: BoundaryKind,
    val spirit: TravelingSpirit?,
    val spiritKind: BoundaryKind,
    /** 季节起止边界（按当前季节档期），无季节档期为 NONE */
    val seasonKind: BoundaryKind = BoundaryKind.NONE
) {
    val hasActual: Boolean get() = !shardPrediction
}

fun digestFor(date: LocalDate, data: AppData, today: LocalDate = ShardAlgorithm.today()): DayDigest {
    val iso = ShardAlgorithm.iso(date)
    val live = data.report.takeIf { it.date == iso && it.date.isNotEmpty() }
    val hist = data.history[iso]
    val actual = live ?: hist

    val predictedType = ShardAlgorithm.shardType(date)
    val shardType = actual?.shardType ?: predictedType
    val shardPlace = actual?.shardPlace.orEmpty()
    val shardTimes = when {
        actual != null -> actual.shardTimes
        predictedType != ShardType.NONE -> ShardAlgorithm.shardTimes(date, predictedType)
        else -> emptyList()
    }
    val seasonMap = actual?.seasonCandleMap.orEmpty()
    val bigMaps = actual?.bigCandleMaps ?: emptyList()
    val tasks = actual?.tasks ?: emptyList()

    val event = data.schedule.firstOrNull { s ->
        val a = runCatching { LocalDate.parse(s.startAt.take(10)) }.getOrNull() ?: return@firstOrNull false
        val b = runCatching { LocalDate.parse(s.endAt.take(10)) }.getOrNull() ?: return@firstOrNull false
        !date.isBefore(a) && !date.isAfter(b)
    }
    val eventStartDate = event?.startAt?.take(10)
    val eventEndDate = event?.endAt?.take(10)
    val eventKind = when {
        event == null -> BoundaryKind.NONE
        date.toString() == eventStartDate -> BoundaryKind.START
        date.toString() == eventEndDate -> BoundaryKind.END
        else -> BoundaryKind.ONGOING
    }

    val spirit = data.traveling.firstOrNull { sp ->
        val a = runCatching { LocalDate.parse(sp.startAt.take(10)) }.getOrNull() ?: return@firstOrNull false
        val b = runCatching { LocalDate.parse(sp.endAt.take(10)) }.getOrNull() ?: return@firstOrNull false
        !date.isBefore(a) && !date.isAfter(b)
    }
    val spiritStartDate = spirit?.startAt?.take(10)
    val spiritEndDate = spirit?.endAt?.take(10)
    val spiritKind = when {
        spirit == null -> BoundaryKind.NONE
        iso == spiritStartDate -> BoundaryKind.START
        iso == spiritEndDate -> BoundaryKind.END
        else -> BoundaryKind.ONGOING
    }

    val seasonKind = run {
        val s = data.season
        val a = s?.let { runCatching { LocalDate.parse(it.startDate) }.getOrNull() }
        val b = s?.let { runCatching { LocalDate.parse(it.endDate) }.getOrNull() }
        when {
            a == null || b == null || date.isBefore(a) || date.isAfter(b) -> BoundaryKind.NONE
            date == a -> BoundaryKind.START
            date == b -> BoundaryKind.END
            else -> BoundaryKind.ONGOING
        }
    }

    return DayDigest(
        date = date,
        shardType = shardType,
        shardPlace = shardPlace,
        shardTimes = shardTimes,
        shardPrediction = actual == null,
        seasonMap = seasonMap,
        bigMaps = bigMaps,
        tasks = tasks,
        event = event,
        eventKind = eventKind,
        spirit = spirit,
        spiritKind = spiritKind,
        seasonKind = seasonKind
    )
}

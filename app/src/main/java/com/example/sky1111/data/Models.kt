package com.example.sky1111.data

import java.time.LocalDate
import java.time.ZoneId

/**
 * 数据契约 v6 —— 严格对应设计文档第 4 节 JSON 结构。
 * 所有时间以 Asia/Shanghai 为准；UI 层只读取这些模型，不做抓取。
 */

/** 碎石类型：red 红石 / black 黑石 / none 无碎石 */
enum class ShardType(val value: String) {
    RED("red"), BLACK("black"), NONE("none");

    companion object {
        fun from(value: String): ShardType = entries.firstOrNull { it.value == value } ?: NONE
    }
}

/** 日程类型 */
enum class ScheduleType(val value: String) {
    EVENT("event"), TRAVELING("traveling"), SEASON("season");

    companion object {
        fun from(value: String): ScheduleType = entries.firstOrNull { it.value == value } ?: EVENT
    }
}

data class ShardTime(val start: String, val end: String)

data class DailyTask(
    val name: String,
    val map: String,
    val how: String,
    /** 攻略过程图（skydaily / SkyDailyInfo 详情里的 images） */
    val guideImages: List<String> = emptyList()
)

data class Reward(val name: String, val price: String = "")

/** 今日定时提醒（如老奶奶的餐桌 08:00–22:00 整点开席） */
data class DailyReminder(
    val title: String,
    val location: String,
    val description: String,
    val times: List<String>
)

/** 今日速报 report */
data class Report(
    val date: String,
    val shardType: ShardType,
    val shardPlace: String,
    val shardTimes: List<ShardTime>,
    val tasks: List<DailyTask>,
    val seasonCandleMap: String,
    val bigCandleMaps: List<String>,
    val eventName: String?,
    val eventRange: String?,
    val eventNotes: List<String>,
    val scheduleNotes: List<String>,
    val sourceName: String,
    val sourceUrl: String,
    val fetchedAt: String,
    val reminders: List<DailyReminder> = emptyList(),
    /** 地点是否由本地算法轮换补出（源未给真实地点）；仅当次内存有效，不持久化 */
    val shardPlaceGuessed: Boolean = false,
    /** 季蜡地图是否由本地算法轮换补出；仅当次内存有效，不持久化 */
    val seasonMapGuessed: Boolean = false
)

/** 日程条目 schedule[] */
data class ScheduleItem(
    val type: ScheduleType,
    val title: String,
    val startAt: String,
    val endAt: String,
    val location: String,
    val description: String,
    val rewards: List<Reward>,
    val source: String,
    val sourceUrl: String
)

/** 公告 announcements[] —— publishedAt 与 author 为必填审核字段 */
data class Announcement(
    val title: String,
    val source: String,
    val author: String,
    val sourceUrl: String,
    val publishedAt: String,
    val foundAt: String,
    val seen: Boolean,
    val body: String = ""
)

/** 来源状态 search.sources[] */
data class SourceStatus(
    val name: String,
    val status: String,
    val url: String,
    /** 源的技术形态标签：第三方接口 / 开源数据 / 网页抓取 / Wiki 接口 / 内部接口 */
    val kind: String = ""
)

/**
 * 用户自己添加的数据源（JSON 订阅）。
 * 约定格式见 SourcesScreen 说明：{ date?, bigCandleMaps?, seasonCandleMap?, notes? }
 * 只存本机；用户自己确认有权使用，App 不做内容背书。
 */
data class UserSource(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true
)

/** 检索状态 search */
data class SearchInfo(
    val lastAt: String,
    val sources: List<SourceStatus>,
    /** 公告时效硬审核概览（候选/保留/过滤计数），空表示未审核 */
    val auditText: String = ""
)

/** 复刻先祖：BWIKI 旅行先祖回归记录 / 官方动态预告 */
data class TravelingSpirit(
    /** 先祖名；官方只预告未公布身份时为空 */
    val ancestor: String,
    val season: String,
    val map: String,
    val items: List<String>,
    /** "2026-12-10T06:00" */
    val startAt: String,
    /** "2026-12-14T12:00" */
    val endAt: String,
    val source: String,
    /** 官方预告里的外观描述（如「红狐面具，热情蹦跳」）；身份公布后仍保留 */
    val note: String = "",
    /** 官方预告配图 URL（网易大神动态 media）；无则为空 */
    val imageUrl: String = "",
    /** 复刻类型（BWIKI 复刻项：常规复刻 / 集体复刻）；官方预告占位条目为空 */
    val kind: String = ""
)

/** 季节先祖（BWIKI 季节页：先祖中文名 / 所在地图 / 物品 / 季卡物品 / 立绘） */
data class SeasonAncestor(
    val name: String,
    val map: String,
    val items: List<String>,
    val passItems: List<String>,
    /** 先祖立绘 URL（BWIKI File 图，经 imageinfo 解析）；取不到为空 */
    val avatarUrl: String = ""
)

/** 当前季节 —— BWIKI「奇妙之旅」季节列表定档期，季节页补宣传语/先祖/任务数 */
data class SeasonInfo(
    /** "珍珠季" */
    val name: String,
    /** "探海寻珍 携光同游" */
    val slogan: String,
    /** "2026-10-22" */
    val startDate: String,
    /** "2027-01-13" */
    val endDate: String,
    val ancestorCount: Int,
    /** 季节任务总数（6 个） */
    val taskCount: Int,
    val prevSeason: String,
    /** 季节新地图，如 "珍珠村" */
    val mapName: String,
    val ancestors: List<SeasonAncestor>,
    val source: String
)

/**
 * 提醒开关 prefs —— 6 项，全部对应真正会触发本机通知的事件。
 */
data class Prefs(
    val shard: Boolean = true,
    val eventStart: Boolean = true,
    val eventEnd: Boolean = true,
    val dailyReminders: Boolean = true,
    /** 复刻先祖到临（公布当天）提醒 */
    val travelingStart: Boolean = true,
    /** 复刻先祖离开（最后一天）提醒 */
    val travelingEnd: Boolean = true
)

/** 根数据 —— App 只读这一份 */
data class AppData(
    val today: String,
    val report: Report,
    val schedule: List<ScheduleItem>,
    val announcements: List<Announcement>,
    val history: Map<String, Report>,
    val search: SearchInfo,
    val prefs: Prefs,
    /** 复刻先祖排期（含官方预告），按开始时间升序 */
    val traveling: List<TravelingSpirit> = emptyList(),
    /** 当前（或最近一期）季节；未取到为 null */
    val season: SeasonInfo? = null
)

/** 空速报 —— 没有任何示例内容，UI 遇到空字段就显示「暂无」 */
fun emptyReport(): Report = Report(
    date = "",
    shardType = ShardType.NONE,
    shardPlace = "",
    shardTimes = emptyList(),
    tasks = emptyList(),
    seasonCandleMap = "",
    bigCandleMaps = emptyList(),
    eventName = null,
    eventRange = null,
    eventNotes = emptyList(),
    scheduleNotes = emptyList(),
    sourceName = "",
    sourceUrl = "",
    fetchedAt = ""
)

/** 空数据 —— 启动初始状态；检索失败时也只保留各源的真实失败状态 */
fun emptyAppData(sources: List<SourceStatus> = emptyList()): AppData = AppData(
    today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString(),
    report = emptyReport(),
    schedule = emptyList(),
    announcements = emptyList(),
    history = emptyMap(),
    search = SearchInfo(lastAt = "", sources = sources),
    prefs = Prefs()
)

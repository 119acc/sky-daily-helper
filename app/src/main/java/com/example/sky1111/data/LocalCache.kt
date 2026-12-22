package com.example.sky1111.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * 本地离线缓存 —— 把最近一次检索到的整份 AppData 落到 filesDir/cache.json。
 * 下次打开先读它（秒开、有内容），再在后台静默刷新；没网也能看上次的数据。
 */
object LocalCache {
    private const val FILE = "cache.json"
    private const val BAK = "cache.bak"
    private const val VERSION = 1

    @Synchronized
    fun load(context: Context): AppData? {
        val main = File(context.filesDir, FILE)
        val bak = File(context.filesDir, BAK)
        // 主缓存读不出来（写坏/截断）时自动退回上一次的备份，避免整份离线数据丢失
        return decodeFile(main) ?: decodeFile(bak)
    }

    private fun decodeFile(f: File): AppData? {
        if (!f.exists() || f.length() <= 0L) return null
        return runCatching {
            val o = JSONObject(f.readText())
            // 版本不强制相等：各字段读取均走 opt 缺省，旧版缓存缺字段按默认值容错解码，避免模型升级后整份离线快照丢失
            decodeAppData(o)
        }.getOrNull()
    }

    @Synchronized
    fun save(context: Context, data: AppData) {
        runCatching {
            val main = File(context.filesDir, FILE)
            val bak = File(context.filesDir, BAK)
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(encodeAppData(data).toString())
            // 旧的主缓存先留作备份（rename 覆盖），再用 tmp 原子替换主文件
            if (main.exists() && main.length() > 0L) {
                runCatching { if (bak.exists()) bak.delete(); main.renameTo(bak) }
            }
            if (!tmp.renameTo(main)) {
                main.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    // ---------- 编码 ----------

    private fun encodeAppData(d: AppData): JSONObject = JSONObject().apply {
        put("v", VERSION)
        put("today", d.today)
        put("report", reportJson(d.report))
        put("schedule", JSONArray().apply { d.schedule.forEach { put(scheduleJson(it)) } })
        // 落盘裁剪：公告只留 30 天内、复刻只留 120 天窗内，过期条目不进缓存，控制 cache.json 体积
        put("announcements", JSONArray().apply {
            d.announcements.filter { announcementFresh(it.publishedAt) }.forEach { put(announcementJson(it)) }
        })
        put("history", JSONObject().apply { d.history.forEach { (k, v) -> put(k, reportJson(v)) } })
        put("search", searchJson(d.search))
        put("prefs", prefsJson(d.prefs))
        put("traveling", JSONArray().apply {
            d.traveling.filter { travelingFresh(it.startAt) }.forEach { put(travelingJson(it)) }
        })
        d.season?.let { put("season", seasonJson(it)) }
    }

    private val CACHE_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 公告是否在 30 天缓存窗内；时间解析不出来时保守保留 */
    private fun announcementFresh(at: String): Boolean {
        if (at.isBlank()) return true
        val pub = runCatching { OffsetDateTime.parse(at).toLocalDate() }.getOrNull() ?: return true
        return !pub.isBefore(LocalDate.now(CACHE_ZONE).minusDays(30))
    }

    /** 复刻是否在 120 天缓存窗内；日期解析不出来时保守保留 */
    private fun travelingFresh(start: String): Boolean {
        val day = start.take(10)
        if (day.isBlank()) return true
        val d = runCatching { LocalDate.parse(day) }.getOrNull() ?: return true
        return !d.isBefore(LocalDate.now(CACHE_ZONE).minusDays(120))
    }

    private fun strArr(list: List<String>): JSONArray = JSONArray().apply { list.forEach { put(it) } }

    private fun reportJson(r: Report): JSONObject = JSONObject().apply {
        put("date", r.date)
        put("shardType", r.shardType.value)
        put("shardPlace", r.shardPlace)
        put("shardTimes", JSONArray().apply { r.shardTimes.forEach { put(JSONObject().put("start", it.start).put("end", it.end)) } })
        put("tasks", JSONArray().apply {
            r.tasks.forEach {
                put(
                    JSONObject().put("name", it.name).put("map", it.map).put("how", it.how)
                        .put("guideImages", strArr(it.guideImages))
                )
            }
        })
        put("seasonCandleMap", r.seasonCandleMap)
        put("bigCandleMaps", strArr(r.bigCandleMaps))
        put("eventName", r.eventName ?: JSONObject.NULL)
        put("eventRange", r.eventRange ?: JSONObject.NULL)
        put("eventNotes", strArr(r.eventNotes))
        put("scheduleNotes", strArr(r.scheduleNotes))
        put("sourceName", r.sourceName)
        put("sourceUrl", r.sourceUrl)
        put("fetchedAt", r.fetchedAt)
        put("reminders", JSONArray().apply {
            r.reminders.forEach {
                put(
                    JSONObject()
                        .put("title", it.title)
                        .put("location", it.location)
                        .put("description", it.description)
                        .put("times", strArr(it.times))
                )
            }
        })
    }

    private fun scheduleJson(s: ScheduleItem): JSONObject = JSONObject().apply {
        put("type", s.type.value)
        put("title", s.title)
        put("startAt", s.startAt)
        put("endAt", s.endAt)
        put("location", s.location)
        put("description", s.description)
        put("rewards", JSONArray().apply {
            s.rewards.forEach { put(JSONObject().put("name", it.name).put("price", it.price)) }
        })
        put("source", s.source)
        put("sourceUrl", s.sourceUrl)
    }

    private fun announcementJson(a: Announcement): JSONObject = JSONObject().apply {
        put("title", a.title)
        put("source", a.source)
        put("author", a.author)
        put("sourceUrl", a.sourceUrl)
        put("publishedAt", a.publishedAt)
        put("foundAt", a.foundAt)
        put("seen", a.seen)
        put("body", a.body)
    }

    private fun searchJson(s: SearchInfo): JSONObject = JSONObject().apply {
        put("lastAt", s.lastAt)
        put("auditText", s.auditText)
        put("sources", JSONArray().apply {
            s.sources.forEach { put(JSONObject().put("name", it.name).put("status", it.status).put("url", it.url).put("kind", it.kind)) }
        })
    }

    private fun prefsJson(p: Prefs): JSONObject = JSONObject().apply {
        put("shard", p.shard)
        put("eventStart", p.eventStart)
        put("eventEnd", p.eventEnd)
        put("dailyReminders", p.dailyReminders)
        put("travelingStart", p.travelingStart)
        put("travelingEnd", p.travelingEnd)
    }

    private fun travelingJson(t: TravelingSpirit): JSONObject = JSONObject().apply {
        put("ancestor", t.ancestor)
        put("season", t.season)
        put("map", t.map)
        put("items", strArr(t.items))
        put("startAt", t.startAt)
        put("endAt", t.endAt)
        put("source", t.source)
        put("note", t.note)
        put("imageUrl", t.imageUrl)
        put("kind", t.kind)
    }

    private fun seasonJson(s: SeasonInfo): JSONObject = JSONObject().apply {
        put("name", s.name)
        put("slogan", s.slogan)
        put("startDate", s.startDate)
        put("endDate", s.endDate)
        put("ancestorCount", s.ancestorCount)
        put("taskCount", s.taskCount)
        put("prevSeason", s.prevSeason)
        put("mapName", s.mapName)
        put("ancestors", JSONArray().apply {
            s.ancestors.forEach {
                put(
                    JSONObject()
                        .put("name", it.name)
                        .put("map", it.map)
                        .put("items", strArr(it.items))
                        .put("passItems", strArr(it.passItems))
                        .put("avatarUrl", it.avatarUrl)
                )
            }
        })
        put("source", s.source)
    }

    // ---------- 解码 ----------

    private fun JSONObject.str(key: String, def: String = ""): String =
        if (isNull(key)) def else optString(key, def)

    private fun JSONObject.strList(key: String): List<String> {
        val a = optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optString(i).takeIf { it.isNotEmpty() } }
    }

    private fun JSONObject.objList(key: String): List<JSONObject> {
        val a = optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }
    }

    private fun decodeAppData(o: JSONObject): AppData {
        val historyObj = o.optJSONObject("history")
        val history = mutableMapOf<String, Report>()
        if (historyObj != null) {
            for (k in historyObj.keys()) {
                historyObj.optJSONObject(k)?.let { history[k] = decodeReport(it) }
            }
        }
        val prefsObj = o.optJSONObject("prefs")
        return AppData(
            today = o.str("today"),
            report = o.optJSONObject("report")?.let { decodeReport(it) } ?: emptyReport(),
            schedule = o.objList("schedule").map { decodeSchedule(it) },
            announcements = o.objList("announcements").map { decodeAnnouncement(it) },
            history = history,
            search = decodeSearch(o.optJSONObject("search")),
            prefs = if (prefsObj == null) Prefs() else Prefs(
                shard = prefsObj.optBoolean("shard", true),
                eventStart = prefsObj.optBoolean("eventStart", true),
                eventEnd = prefsObj.optBoolean("eventEnd", true),
                dailyReminders = prefsObj.optBoolean("dailyReminders", true),
                travelingStart = prefsObj.optBoolean("travelingStart", true),
                travelingEnd = prefsObj.optBoolean("travelingEnd", true)
            ),
            traveling = o.objList("traveling").map { decodeTraveling(it) },
            season = o.optJSONObject("season")?.let { decodeSeason(it) }
        )
    }

    private fun decodeReport(o: JSONObject): Report = Report(
        date = o.str("date"),
        shardType = ShardType.from(o.str("shardType", "none")),
        shardPlace = o.str("shardPlace"),
        shardTimes = o.objList("shardTimes").mapNotNull {
            val s = it.str("start")
            val e = it.str("end")
            if (s.isEmpty() && e.isEmpty()) null else ShardTime(s, e)
        },
        tasks = o.objList("tasks").map {
            DailyTask(it.str("name"), it.str("map"), it.str("how"), it.strList("guideImages"))
        },
        seasonCandleMap = o.str("seasonCandleMap"),
        bigCandleMaps = o.strList("bigCandleMaps"),
        eventName = o.str("eventName").takeIf { it.isNotEmpty() },
        eventRange = o.str("eventRange").takeIf { it.isNotEmpty() },
        eventNotes = o.strList("eventNotes"),
        scheduleNotes = o.strList("scheduleNotes"),
        sourceName = o.str("sourceName"),
        sourceUrl = o.str("sourceUrl"),
        fetchedAt = o.str("fetchedAt"),
        reminders = o.objList("reminders").map {
            DailyReminder(it.str("title"), it.str("location"), it.str("description"), it.strList("times"))
        }
    )

    private fun decodeSchedule(o: JSONObject): ScheduleItem = ScheduleItem(
        type = ScheduleType.from(o.str("type", "event")),
        title = o.str("title"),
        startAt = o.str("startAt"),
        endAt = o.str("endAt"),
        location = o.str("location"),
        description = o.str("description"),
        rewards = o.objList("rewards").map { Reward(it.str("name"), it.str("price")) },
        source = o.str("source"),
        sourceUrl = o.str("sourceUrl")
    )

    private fun decodeAnnouncement(o: JSONObject): Announcement = Announcement(
        title = o.str("title"),
        source = o.str("source"),
        author = o.str("author"),
        sourceUrl = o.str("sourceUrl"),
        publishedAt = o.str("publishedAt"),
        foundAt = o.str("foundAt"),
        seen = o.optBoolean("seen", false),
        body = o.str("body")
    )

    private fun decodeSearch(o: JSONObject?): SearchInfo {
        if (o == null) return SearchInfo("", emptyList())
        return SearchInfo(
            lastAt = o.str("lastAt"),
            sources = o.objList("sources").map { SourceStatus(it.str("name"), it.str("status"), it.str("url"), it.str("kind")) },
            auditText = o.str("auditText")
        )
    }

    private fun decodeTraveling(o: JSONObject): TravelingSpirit = TravelingSpirit(
        ancestor = o.str("ancestor"),
        season = o.str("season"),
        map = o.str("map"),
        items = o.strList("items"),
        startAt = o.str("startAt"),
        endAt = o.str("endAt"),
        source = o.str("source"),
        note = o.str("note"),
        imageUrl = o.str("imageUrl"),
        kind = o.str("kind")
    )

    private fun decodeSeason(o: JSONObject): SeasonInfo = SeasonInfo(
        name = o.str("name"),
        slogan = o.str("slogan"),
        startDate = o.str("startDate"),
        endDate = o.str("endDate"),
        ancestorCount = o.optInt("ancestorCount", 0),
        taskCount = o.optInt("taskCount", 0),
        prevSeason = o.str("prevSeason"),
        mapName = o.str("mapName"),
        ancestors = o.objList("ancestors").map {
            SeasonAncestor(it.str("name"), it.str("map"), it.strList("items"), it.strList("passItems"), it.str("avatarUrl"))
        },
        source = o.str("source")
    )
}

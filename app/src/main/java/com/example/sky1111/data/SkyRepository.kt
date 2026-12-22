package com.example.sky1111.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * App 端直连数据源 —— 多源并发抓取，按「字段级唯一权威源」合并，互备降级：
 *
 * | 字段                 | 主源                                   | 兜底/校验                         |
 * |----------------------|----------------------------------------|-----------------------------------|
 * | 每日任务 + 攻略       | ① skydaily（游戏内小精灵）             | ② SkyDailyInfo（bigram 匹配攻略） |
 * | 碎石类型/地点/场次    | ① skydaily 天气文本 + 规则算场次        | ② SkyDailyInfo weather            |
 * | 季蜡地图             | ① skydaily                             | ③ 九游（仅当主源为空时）           |
 * | 大蜡烛地图           | ③ 九游每日文章（唯一有文字）            | —                                 |
 * | 餐桌整点提醒          | ② SkyDailyInfo events                  | —                                 |
 * | 免费魔法/家具/代币    | ③ 九游日程提醒                         | —                                 |
 * | 活动（起止/兑换/说明）| ① skydaily 公告历史解析（官方公告）     | —                                 |
 * | 复刻先祖             | ④ BWIKI 旅行先祖回归记录（含复刻类型；直连失败用 GitHub 镜像） | ⑥ 网易大神官方动态预告（时间窗 + 线索 + 配图） |
 * | 当前季节（起止/先祖） | ⑦ BWIKI「奇妙之旅」季节列表 + 季节页   | GitHub 镜像补全缺失字段            |
 * | 公告                 | ① skydaily /v1/notice/history          | —                                 |
 * | 历史速报             | ① skydaily /v1/daily/{date}            | —                                 |
 *
 * 所有源统一按 Asia/Shanghai 日期；同一事实只由一个源定稿，页面上的「数据截至」取主日更源的抓取时间，
 * 各源各自的抓取/失败原因只出现在「通知 › 检索状态」。
 * 每日源都失败时返回空数据（report.date 为空）+ 各源真实失败原因，绝不填充示例内容。
 *
 * 合并原则（fetchLive 末尾 → mergeWithPrevious）：本次各源真实结果为主，某源失败/为空时逐字段沿用上次快照；
 * 同一事实同日多条时结构化条目优先、缺的字段从兄弟条目补（pickSpirit / mergeTraveling / mergeAnnouncements / mergeSchedule）。
 */
object SkyRepository {

    /** 上一轮增量抓取仍失败、未落库的历史日期（下轮重试），不持久化到缓存 */
    private var historyMissing: Set<String> = emptySet()

    private const val BASE = "https://skydaily.nankki.com"
    private const val SDI_URL = "https://oivio-up.github.io/SkyDailyInfo/data.json"
    /**
     * skydaily 开源仓库（GuNanOvO/skydaily，MIT）的 data 分支静态镜像：
     * history/daily/{date}.json 与线上 /v1/daily 同结构，线上 API 抓不到时用作备用通道。
     */
    private const val SKYDAILY_MIRROR = "https://raw.githubusercontent.com/GuNanOvO/skydaily/data/history/daily"
    private const val SKYDAILY_MIRROR_JS = "https://cdn.jsdelivr.net/gh/GuNanOvO/skydaily@data/history/daily"
    /**
     * 本仓库的兜底镜像（data/fallback.json，由 tools/sync_season.py 从 BWIKI 同步）：
     * 部分手机网络直连 wiki.biligame.com 会超时/被限流，这里作为季节与复刻排期的第二通道。
     */
    private const val FALLBACK_JS = "https://cdn.jsdelivr.net/gh/119acc/sky-daily-helper@master/data/fallback.json"
    private const val FALLBACK_FASTLY = "https://fastly.jsdelivr.net/gh/119acc/sky-daily-helper@master/data/fallback.json"
    private const val FALLBACK_GCORE = "https://gcore.jsdelivr.net/gh/119acc/sky-daily-helper@master/data/fallback.json"
    private const val FALLBACK_RAW = "https://raw.githubusercontent.com/119acc/sky-daily-helper/master/data/fallback.json"
    /** 九游光遇专区（每日文章内嵌 JSON：大蜡烛/季蜡/日程提醒） */
    private const val NINE_URL = "https://a.9game.cn/skygy/"
    /** BWIKI 旅行先祖回归记录（复刻排期） */
    private const val BWIKI_URL =
        "https://wiki.biligame.com/sky/api.php?action=parse&page=%E6%97%85%E8%A1%8C%E5%85%88%E7%A5%96%E5%9B%9E%E5%BD%92%E8%AE%B0%E5%BD%95&prop=wikitext&format=json"
    /** BWIKI 奇妙之旅（季节总表：每个季节的开始/结束日期） */
    private const val BWIKI_SEASON_LIST_URL =
        "https://wiki.biligame.com/sky/api.php?action=parse&page=%E5%A5%87%E5%A6%99%E4%B9%8B%E6%97%85&prop=wikitext&format=json&redirects=1"
    private const val BWIKI_SEASON_PAGE_BASE = "https://wiki.biligame.com/sky/"
    /** 网易大神官方账号动态（复刻预告） */
    private const val DASHEN_URL =
        "https://inf.ds.163.com/v1/web/feed/basic/getSomeOneFeeds?feedTypes=1,2,3,4,6,7,10,11&someOneUid=154db622a20e4327ac277bc35d4f2e76"
    private const val UA = "Mozilla/5.0 (Linux; Android 14) SkyDailyHelper/1.0"

    private val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 地图名归一：游戏内正字是「暮土」，但部分来源会写成「墓土」，统一后再匹配 */
    private fun normalizeRealm(s: String): String = s.replace("墓土", "暮土")

    private val CITY_NAMES = listOf("云野", "雨林", "霞谷", "暮土", "禁阁", "晨岛", "遇境", "伊甸", "暴风眼")
    private val REALM_NAMES = listOf("晨岛", "云野", "雨林", "霞谷", "暮土", "禁阁", "遇境", "云巢")

    /** 回看天数（文档：最近 30 天；限流 30 次/分，取 14 天更稳） */
    private const val HISTORY_DAYS = 14

    /** 单源统一结构 */
    private data class DailyPayload(
        val date: String,
        val fetchedAt: String,
        val tasks: List<DailyTask>,
        val shardType: ShardType,
        val shardPlace: String,
        val shardTimes: List<ShardTime>,
        val seasonCandleMap: String,
        val reminders: List<DailyReminder>,
        /** 是否走的 GitHub 静态镜像（线上 API 失败时兜底） */
        val fromMirror: Boolean = false
    )

    fun isToday(date: String): Boolean =
        date == LocalDate.now(SHANGHAI).toString()

    /**
     * @param previous 上一次的数据快照：本次某个源失败/字段为空时做字段级兜底，
     *                 保证「数据没变时刷新不会反而变少」
     */
    suspend fun fetchLive(
        userSources: List<UserSource> = emptyList(),
        previous: AppData? = null
    ): AppData = withContext(Dispatchers.IO) {
        val today = LocalDate.now(SHANGHAI)

        // 1) 并发拉取：两个每日速报源 + 公告历史 + 九游（大蜡/日程）+ BWIKI 复刻 + 官方动态预告
        var sd: Result<DailyPayload> = Result.failure(RuntimeException("未请求"))
        var sdi: Result<DailyPayload> = Result.failure(RuntimeException("未请求"))
        var noticeRes: Result<List<JSONObject>> = Result.failure(RuntimeException("未请求"))
        var nineRes: Result<NineDaily> = Result.failure(RuntimeException("未请求"))
        var bwikiRes: Result<List<TravelingSpirit>> = Result.failure(RuntimeException("未请求"))
        var hintRes: Result<TravelingSpirit?> = Result.success(null)
        var seasonRes: Result<SeasonInfo> = Result.failure(RuntimeException("未请求"))
        var mirrorRes: Result<MirrorData> = Result.failure(RuntimeException("未请求"))
        var userResults: List<Pair<UserSource, Result<UserFeed>>> = emptyList()
        coroutineScope {
            val sdD = async { runCatching { fetchSkydaily(today) } }
            val sdiD = async { runCatching { fetchSkyDailyInfo(today) } }
            val noticeD = async { runCatching { fetchNoticeHistory() } }
            val nineD = async { runCatching { fetchNineDaily(today) } }
            val bwikiD = async { runCatching { fetchBwikiSpirits(today) } }
            val hintD = async { runCatching { fetchOfficialSpiritHint(today) } }
            val seasonD = async { runCatching { fetchBwikiSeason(today) } }
            val mirrorD = async { runCatching { fetchMirror() } }
            val userD = userSources.filter { it.enabled }.map { src ->
                async { src to runCatching { fetchUserFeed(src, today) } }
            }
            sd = sdD.await()
            sdi = sdiD.await()
            noticeRes = noticeD.await()
            nineRes = nineD.await()
            bwikiRes = bwikiD.await()
            hintRes = hintD.await()
            seasonRes = seasonD.await()
            mirrorRes = mirrorD.await()
            userResults = userD.awaitAll()
        }

        val sdOk = sd.getOrNull()
        val sdiOk = sdi.getOrNull()
        val notices = noticeRes.getOrDefault(emptyList())
        val nineOk = nineRes.getOrNull()
        val mirrorOk = mirrorRes.getOrNull()
        val mirrorSeason = mirrorOk?.season
        val mirrorTraveling = mirrorOk?.traveling.orEmpty()
        // 季节：BWIKI 直连为主，镜像补全；BWIKI 完全失败时用镜像
        val season = mergeSeason(seasonRes.getOrNull(), mirrorSeason)
        // 用户自定义源（JSON 订阅）：只认「提供的字段」，用户给了就覆盖内置结果
        val userFeeds = userResults.mapNotNull { (_, r) -> r.getOrNull() }
        val userBig = userFeeds.firstOrNull { it.bigCandleMaps.isNotEmpty() }?.bigCandleMaps
        val userSeason = userFeeds.firstOrNull { it.seasonCandleMap.isNotBlank() }?.seasonCandleMap?.takeIf { it.isNotBlank() }
        val userNotes = userFeeds.flatMap { it.notes }.distinct()

        // 复刻排期：优先 BWIKI 公开条目（已移除来源不明的第三方「轻量接口」，避免不可追溯的数据源）；
        // BWIKI 抓不到时用 GitHub 镜像的同源快照，再并上官方动态的「已预告未公布」窗口
        val spiritsFromList = bwikiRes.getOrElse { mirrorTraveling }
        val hint = hintRes.getOrNull()
        val traveling = buildList {
            addAll(spiritsFromList)
            // 预告总是并入：BWIKI 同日已有正式条目时，由 pickSpirit 取正式条目并补上预告线索
            if (hint != null) add(hint)
        }
            .groupBy { it.startAt.take(10) }
            .map { (_, list) -> pickSpirit(list) }
            .sortedBy { it.startAt }

        // 2) 选主：优先「今天且 4 条任务」→ 日期是今天 → 任务条数多；都失败则为 null
        //    （原先「不满足 isValid 就无脑取 skydaily」会把一条任务不完整的今天数据换成昨天数据）
        val primary = listOfNotNull(sdOk, sdiOk)
            .sortedWith(
                compareByDescending<DailyPayload> { isValid(it, today) }
                    .thenByDescending { it.date == today.toString() }
                    .thenByDescending { it.tasks.size }
            )
            .firstOrNull()

        // 3) 合并今日定时提醒（第二源 events：老奶奶的餐桌等）
        val reminders = listOfNotNull(sdiOk, sdOk)
            .flatMap { it.reminders }
            .distinctBy { it.title }

        // 4) 公告 → 日程/活动（来自 skydaily 公告历史）
        //    审核计数如实统计：候选 / 保留 / 过滤（无标题、无发布时间、超时 30 天、重复标题）
        val (announcements, announceAudit) = buildAnnouncements(notices, today)
        val schedule = parseEvents(notices, today)
        val activeEvent = schedule.firstOrNull {
            !parseIso(it.startAt).isAfter(today) && !parseIso(it.endAt).isBefore(today)
        }

        // 5) 最近 14 天历史速报（skydaily，日历回看）
        //    增量：只补上次快照里缺的日期（历史日期数据不再变化）。首次 14 个，之后每天约 1 个，
        //    避免每次刷新都并发 14 个请求把源打到限流、反而导致整天缺失。
        val windowDates = (1..HISTORY_DAYS).map { today.minusDays(it.toLong()).toString() }
        val windowSet = windowDates.toSet()
        val history = mutableMapOf<String, Report>()
        // 上一轮抓取失败、未落库的日期：下轮增量仍要重试，不因为当天缺过就永久跳过
        val priorMissing = historyMissing
        previous?.history?.forEach { (k, v) -> if (k in windowSet) history[k] = v }
        if (sdOk != null) {
            val missing = (windowDates + priorMissing).distinct().filter { it !in history }
            if (missing.isNotEmpty()) {
                val gate = kotlinx.coroutines.sync.Semaphore(4)
                val stillMissing = mutableSetOf<String>()
                coroutineScope {
                    val jobs = missing.map { ds ->
                        async {
                            gate.withPermit {
                                runCatching {
                                    val r = runCatching { JSONObject(httpGet("$BASE/v1/daily/$ds")) }
                                        .recoverCatching {
                                            JSONObject(httpGetAny(listOf("$SKYDAILY_MIRROR/$ds.json", "$SKYDAILY_MIRROR_JS/$ds.json")))
                                        }
                                        .getOrThrow()
                                    // 以请求的日期为准建键：即使源返回的 date 字段异常，也不会把这一天丢掉
                                    val dateStr = r.optString("date").ifEmpty { ds }
                                    ds to parseSkydailyDay(
                                        r.optJSONObject("data") ?: JSONObject(),
                                        ds.ifBlank { dateStr },
                                        toShanghai(r.optJSONObject("meta")?.optString("fetched_at") ?: "")
                                    )
                                }.getOrNull()
                            }
                        }
                    }
                    jobs.awaitAll().forEach { pair ->
                        if (pair != null) history[pair.first] = pair.second
                        else stillMissing.add(pair?.first ?: return@forEach)
                    }
                }
                historyMissing = stillMissing
            }
        }

        val report = if (primary == null) emptyReport() else Report(
            date = primary.date,
            shardType = primary.shardType,
            shardPlace = primary.shardPlace,
            shardTimes = primary.shardTimes,
            tasks = primary.tasks,
            // 只取源里的真实值；算法兜底放到合并之后，避免「算法猜的」盖掉九游真实数据或上次真实数据
            seasonCandleMap = userSeason ?: primary.seasonCandleMap.ifEmpty { nineOk?.seasonCandleMap.orEmpty() },
            bigCandleMaps = userBig ?: nineOk?.bigCandleMaps ?: emptyList(),
            eventName = activeEvent?.title,
            eventRange = activeEvent?.let { "${it.startAt.replace('-', '.')} - ${it.endAt.replace('-', '.')}" },
            eventNotes = emptyList(),
            scheduleNotes = if (userNotes.isNotEmpty()) userNotes else nineOk?.notes ?: emptyList(),
            sourceName = if (primary === sdOk) "skydaily（数据来自游戏内小精灵）" else "SkyDailyInfo（GitHub Pages）",
            sourceUrl = if (primary === sdOk) "https://skydaily.nankki.com/" else "https://oivio-up.github.io/SkyDailyInfo/",
            fetchedAt = primary.fetchedAt,
            reminders = reminders
        )

        // 6) 逐源如实状态行
        val sources = buildList {
            add(
                SourceStatus(
                    "skydaily 公开 API",
                    sd.fold(
                        { "已取到 ${it.tasks.size} 条任务 · ${it.fetchedAt.take(16).replace('T', ' ')}" + if (it.fromMirror) " · 来自 GitHub 镜像" else "" },
                        { failReason(it) }
                    ),
                    "https://skydaily.nankki.com/",
                    "第三方接口"
                )
            )
            add(
                SourceStatus(
                    "SkyDailyInfo（GitHub Pages）",
                    sdi.fold(
                        { "已取到 ${it.tasks.size} 条任务 · ${it.fetchedAt.take(16).replace('T', ' ')}" },
                        { failReason(it) }
                    ),
                    "https://oivio-up.github.io/SkyDailyInfo/",
                    "开源数据"
                )
            )
            add(
                SourceStatus(
                    "九游光遇专区（大蜡/日程）",
                    nineRes.fold(
                        { n ->
                            val big = if (n.bigCandleMaps.isEmpty()) "大蜡 未识别" else "大蜡 ${n.bigCandleMaps.joinToString("、")}"
                            val season = if (n.seasonCandleMap.isBlank()) "" else " · 季蜡 ${n.seasonCandleMap}"
                            "$big$season · 日程 ${n.notes.size} 条"
                        },
                        { failReason(it) }
                    ),
                    NINE_URL,
                    "网页抓取"
                )
            )
            add(
                SourceStatus(
                    "BWIKI 旅行先祖回归记录",
                    bwikiRes.fold(
                        { list ->
                            val now = LocalDate.now(SHANGHAI).toString()
                            val last = list.lastOrNull { it.startAt <= now }
                            "共 ${list.size} 期 · 最近 ${last?.ancestor ?: "—"} ${last?.startAt?.take(10) ?: ""}"
                        },
                        {
                            val err = it.message?.take(36) ?: "未知原因"
                            if (mirrorTraveling.isNotEmpty()) "直连失败（$err）· 已用镜像兜底 ${mirrorTraveling.size} 期"
                            else failReason(it)
                        }
                    ),
                    "https://wiki.biligame.com/sky/旅行先祖回归记录",
                    "Wiki 接口"
                )
            )
            add(
                SourceStatus(
                    "BWIKI 当前季节",
                    seasonRes.fold(
                        { s ->
                            val st = s.statusText(today)
                            "${s.name} · ${s.rangeText()} · $st · ${s.ancestorCount} 先祖 / ${s.taskCount} 个季节任务"
                        },
                        {
                            val err = it.message?.take(36) ?: "未知原因"
                            if (mirrorSeason != null) "直连失败（$err）· 已用镜像兜底：${mirrorSeason.name}"
                            else failReason(it)
                        }
                    ),
                    BWIKI_SEASON_PAGE_BASE + (seasonRes.getOrNull()?.name ?: "奇妙之旅"),
                    "Wiki 接口"
                )
            )
            add(
                SourceStatus(
                    "GitHub 兜底镜像（季节/复刻）",
                    mirrorRes.fold(
                        { m ->
                            val parts = buildList {
                                if (m.season != null) add("季节 ${m.season.name}")
                                if (m.traveling.isNotEmpty()) add("复刻 ${m.traveling.size} 期")
                            }.ifEmpty { listOf("已取到（内容为空）") }
                            "已取到 ${parts.joinToString(" · ")}" +
                                if (m.updatedAt.isNotBlank()) " · 同步于 ${m.updatedAt.take(16).replace('T', ' ')}" else ""
                        },
                        { failReason(it, "未取到") }
                    ),
                    "https://github.com/119acc/sky-daily-helper/blob/master/data/fallback.json",
                    "开源镜像"
                )
            )
            add(
                SourceStatus(
                    "网易大神 官方动态（复刻预告）",
                    hintRes.fold(
                        { h ->
                            if (h == null) "已检查 · 暂无新的复刻预告"
                            else "已预告 ${h.startAt.replace('T', ' ')} 到临" + if (h.map.isNotBlank()) " · ${h.map}" else ""
                        },
                        { failReason(it) }
                    ),
                    "https://ds.163.com/",
                    "内部接口"
                )
            )
            add(
                SourceStatus(
                    "skydaily 公告历史",
                    noticeRes.fold(
                        { "${announceAudit.statusText()} · 解析活动 ${schedule.size} 个" },
                        { failReason(it) }
                    ),
                    "https://skydaily.nankki.com/",
                    "第三方接口"
                )
            )
            add(
                SourceStatus(
                    "skydaily 历史速报",
                    when {
                        sdOk != null -> "已缓存 ${history.size} 天"
                        history.isNotEmpty() -> "沿用上次缓存 ${history.size} 天（skydaily 不可用）"
                        else -> "未取到（skydaily 不可用）"
                    },
                    "https://skydaily.nankki.com/",
                    "第三方接口"
                )
            )
            userSources.forEach { src ->
                val res = userResults.firstOrNull { it.first.id == src.id }?.second
                add(
                    SourceStatus(
                        src.name,
                        when {
                            !src.enabled -> "已停用"
                            res == null -> "未请求"
                            else -> res.fold(
                                { f ->
                                    val parts = buildList {
                                        if (f.bigCandleMaps.isNotEmpty()) add("大蜡 ${f.bigCandleMaps.joinToString("、")}")
                                        if (f.seasonCandleMap.isNotBlank()) add("季蜡 ${f.seasonCandleMap}")
                                        if (f.notes.isNotEmpty()) add("备注 ${f.notes.size} 条")
                                    }.ifEmpty { listOf("已取到（未提供可用字段）") }
                                    parts.joinToString(" · ")
                                },
                                { failReason(it) }
                            )
                        },
                        src.url,
                        "用户订阅"
                    )
                )
            }
        }

        val fresh = AppData(
            today = today.toString(),
            report = report,
            schedule = schedule,
            announcements = announcements,
            history = history,
            search = SearchInfo(
                lastAt = primary?.fetchedAt ?: "",
                sources = sources,
                auditText = if (noticeRes.isSuccess) announceAudit.statusText() else ""
            ),
            prefs = Prefs(),
            traveling = traveling,
            season = season
        )
        mergeWithPrevious(
            fresh = fresh,
            prev = previous,
            today = today,
            travelingSourceFailed = bwikiRes.isFailure && mirrorTraveling.isEmpty(),
            noticeSourceFailed = noticeRes.isFailure
        )
    }

    // ---------- 字段级兜底：本次源失败时不把已有数据刷没 ----------

    private fun mergeWithPrevious(
        fresh: AppData,
        prev: AppData?,
        today: LocalDate,
        travelingSourceFailed: Boolean,
        noticeSourceFailed: Boolean
    ): AppData {
        if (prev == null) {
            return fresh.copy(report = finishReport(fresh.report, today))
        }
        val announcements = if (noticeSourceFailed || fresh.announcements.isEmpty()) {
            prev.announcements.takeIf { it.isNotEmpty() } ?: fresh.announcements
        } else mergeAnnouncements(fresh.announcements, prev.announcements, today)
        val schedule = if (noticeSourceFailed || fresh.schedule.isEmpty()) {
            prev.schedule.takeIf { it.isNotEmpty() } ?: fresh.schedule
        } else mergeSchedule(fresh.schedule, prev.schedule, today)
        val traveling = when {
            // BWIKI 与镜像都失败：完整排期沿用上次；但本次拿到的大神预告（占位窗口）仍要并进去，不能因源挂了丢掉新预告
            travelingSourceFailed ->
                if (prev.traveling.isEmpty()) fresh.traveling
                else if (fresh.traveling.isEmpty()) prev.traveling
                else mergeTraveling(fresh.traveling, prev.traveling, today)
            fresh.traveling.isEmpty() -> prev.traveling.takeIf { it.isNotEmpty() } ?: fresh.traveling
            else -> mergeTraveling(fresh.traveling, prev.traveling, today)
        }
        val season = mergeSeason(fresh.season, prev.season)

        // 合并后的最终日程里取当前进行中的活动：公告源本次失败时，沿用上次活动卡片而不是空白
        val active = schedule.firstOrNull {
            !parseIso(it.startAt).isAfter(today) && !parseIso(it.endAt).isBefore(today)
        }
        val mergedReport = finishReport(mergeReport(fresh.report, prev.report), today).let { r ->
            // 活动卡片统一以「合并后的最终日程」为准：公告源本轮失败时，上次的活动仍在 schedule 里，不会变空白
            r.copy(
                eventName = active?.title,
                eventRange = active?.let { "${it.startAt.replace('-', '.')} - ${it.endAt.replace('-', '.')}" }
            )
        }

        val search = fresh.search.copy(
            lastAt = fresh.search.lastAt.ifBlank { prev.search.lastAt },
            auditText = fresh.search.auditText.ifBlank { prev.search.auditText }
        )
        return fresh.copy(
            report = mergedReport,
            schedule = schedule,
            announcements = announcements,
            traveling = traveling,
            season = season,
            search = search
        )
    }

    /**
     * 同一天的速报字段合并：空字段 / 更少任务 / 缺失时段一律沿用上次的非空值。
     * 跨天时不继承昨天的今日字段（大蜡、任务、季蜡会过期），仅提醒时间全天通用可继承。
     */
    private fun mergeReport(f: Report, p: Report): Report {
        if (p.date.isEmpty()) return f
        if (f.date.isEmpty()) return p            // 两个每日源都挂：沿用上次，别清空
        if (f.date < p.date) return p            // 源回退到更早一天：保留更新的快照
        if (f.date > p.date) return f.copy(reminders = f.reminders.ifEmpty { p.reminders }) // 正常跨天
        val tasks = when {
            f.tasks.isEmpty() -> p.tasks
            p.tasks.size > f.tasks.size -> p.tasks
            else -> f.tasks.map { t ->
                // 只在任务文本一致时补攻略文字/攻略图，避免用别的任务的攻略硬填
                val old = p.tasks.firstOrNull { it.name == t.name } ?: return@map t
                var nt = t
                if (nt.how.isBlank() && old.how.isNotBlank()) nt = nt.copy(how = old.how)
                if (nt.guideImages.isEmpty() && old.guideImages.isNotEmpty()) nt = nt.copy(guideImages = old.guideImages)
                nt
            }
        }
        val shardType =
            if (f.shardType == ShardType.NONE && p.shardType != ShardType.NONE) p.shardType else f.shardType
        return f.copy(
            tasks = tasks,
            shardType = shardType,
            shardPlace = if (shardType == ShardType.NONE) "" else f.shardPlace.ifBlank { p.shardPlace },
            shardTimes = if (shardType == ShardType.NONE) emptyList() else f.shardTimes.ifEmpty { p.shardTimes },
            seasonCandleMap = f.seasonCandleMap.ifBlank { p.seasonCandleMap },
            bigCandleMaps = f.bigCandleMaps.ifEmpty { p.bigCandleMaps },
            eventName = f.eventName ?: p.eventName,
            eventRange = f.eventRange ?: p.eventRange,
            eventNotes = f.eventNotes.ifEmpty { p.eventNotes },
            scheduleNotes = f.scheduleNotes.ifEmpty { p.scheduleNotes },
            reminders = f.reminders.ifEmpty { p.reminders }
        )
    }

    /** 算法兜底放在合并之后：真实源值优先，源没给才用算法补地点 / 季蜡，并标注为本地预测 */
    private fun finishReport(r: Report, today: LocalDate): Report {
        val d = runCatching { LocalDate.parse(r.date) }.getOrDefault(today)
        val placeGuessed = r.shardType != ShardType.NONE && r.shardPlace.isBlank()
        val place = if (placeGuessed) ShardAlgorithm.shardPlace(d) else r.shardPlace
        val mapGuessed = r.seasonCandleMap.isBlank()
        val map = if (mapGuessed) ShardAlgorithm.seasonCandleMap(d) else r.seasonCandleMap
        return r.copy(
            shardPlace = place,
            seasonCandleMap = map,
            shardPlaceGuessed = placeGuessed,
            seasonMapGuessed = mapGuessed
        )
    }

    /** 活动排期合并：本次解析为主，上次有但本次漏掉的（还没过期）补回，避免个别板块解析失败让活动消失 */
    private fun mergeSchedule(
        fresh: List<ScheduleItem>,
        prev: List<ScheduleItem>,
        today: LocalDate
    ): List<ScheduleItem> {
        val keys = fresh.map { it.title + "|" + it.startAt }.toSet()
        val keepPrev = prev.filter { it.title + "|" + it.startAt !in keys }
            .filter {
                val e = parseIso(it.endAt)
                e == LocalDate.MAX || !e.isBefore(today.minusDays(1))
            }
        return (fresh + keepPrev).sortedBy { it.startAt }
    }

    /**
     * 公告合并：本次审核结果为主；同标题条目若本次正文/作者/来源缺失，从上次条目补全，已读状态沿用；
     * 上次有、本次缺的未过期公告补回（30 天硬审核：有标题、可解析发布时间、发布时间在 30 天内；按标题去重）。
     */
    private fun mergeAnnouncements(
        fresh: List<Announcement>,
        prev: List<Announcement>,
        today: LocalDate
    ): List<Announcement> {
        val prevByTitle = prev.associateBy { it.title }
        // 同标题字段级补全：本次缺的内容沿用上条，已读状态保留
        val merged = fresh.map { f ->
            val old = prevByTitle[f.title] ?: return@map f
            f.copy(
                body = f.body.ifBlank { old.body },
                author = f.author.ifBlank { old.author },
                source = f.source.ifBlank { old.source },
                sourceUrl = f.sourceUrl.ifBlank { old.sourceUrl },
                seen = f.seen || old.seen
            )
        }
        val titles = merged.map { it.title }.toSet()
        val cutoff = today.minusDays(30)
        val keepPrev = prev.filter { a ->
            if (a.title.isBlank() || a.title in titles || a.publishedAt.isBlank()) return@filter false
            val published = runCatching {
                java.time.OffsetDateTime.parse(a.publishedAt).toLocalDate()
            }.getOrNull()
            published != null && !published.isBefore(cutoff)
        }
        return (merged + keepPrev).sortedByDescending { publishedAtMillis(it) }
    }

    /** 复刻排期合并：按开始日期去重，本次为主；上次有而本次漏掉的（120 天窗口内）补回；同日条目缺的线索/配图从上次补 */
    private fun mergeTraveling(
        fresh: List<TravelingSpirit>,
        prev: List<TravelingSpirit>,
        today: LocalDate
    ): List<TravelingSpirit> {
        val cut = today.minusDays(120).toString()
        val prevByDay = prev.filter { it.startAt.take(10) >= cut }.groupBy { it.startAt.take(10) }
        val freshDays = fresh.map { it.startAt.take(10) }.toSet()
        val carried = prev.filter { it.startAt.take(10) !in freshDays && it.startAt.take(10) >= cut }
        // 本次 BWIKI 拿到正式条目、但本次大神预告没取到时，别把上次缓存的线索/配图冲掉
        val merged = fresh.map { f -> pickSpirit(listOf(f) + prevByDay[f.startAt.take(10)].orEmpty()) }
        return (merged + carried).groupBy { it.startAt.take(10) }
            .map { (_, list) -> pickSpirit(list) }
            .sortedBy { it.startAt }
    }

    /** 同一开始日期有多条复刻条目时选一条：优先有正式先祖名的（BWIKI），缺的先祖名以外的字段（线索/配图/类型/地图）从兄弟条目补 */
    private fun pickSpirit(list: List<TravelingSpirit>): TravelingSpirit {
        val best = list.firstOrNull { it.ancestor.isNotBlank() } ?: list.first()
        val note = best.note.ifBlank { list.firstOrNull { it.note.isNotBlank() }?.note.orEmpty() }
        val map = best.map.ifBlank { list.firstOrNull { it.map.isNotBlank() }?.map.orEmpty() }
        val imageUrl = best.imageUrl.ifBlank { list.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl.orEmpty() }
        val kind = best.kind.ifBlank { list.firstOrNull { it.kind.isNotBlank() }?.kind.orEmpty() }
        return if (note == best.note && map == best.map && imageUrl == best.imageUrl && kind == best.kind) best
        else best.copy(note = note, map = map, imageUrl = imageUrl, kind = kind)
    }

    /** 季节：抓取失败用上次；同一季但季节页抓取失败（先祖/宣传语/任务数为空或更少）时用上次补全 */
    private fun mergeSeason(f: SeasonInfo?, p: SeasonInfo?): SeasonInfo? {
        if (f == null) return p
        if (p == null) return f
        if (f.name.isEmpty()) return p
        if (f.name != p.name) {
            // 不同赛季（例如内置快照还是上一季）：以结束日期更晚的新赛季为准，别让旧快照把新赛季顶掉
            val fe = parseIso(f.endDate)
            val pe = parseIso(p.endDate)
            return if (fe != LocalDate.MAX && pe != LocalDate.MAX && fe.isBefore(pe)) p else f
        }
        return f.copy(
            slogan = f.slogan.ifBlank { p.slogan },
            startDate = f.startDate.ifBlank { p.startDate },
            endDate = f.endDate.ifBlank { p.endDate },
            ancestorCount = maxOf(f.ancestorCount, p.ancestorCount),
            taskCount = if (f.taskCount == 0) p.taskCount else f.taskCount,
            prevSeason = f.prevSeason.ifBlank { p.prevSeason },
            mapName = f.mapName.ifBlank { p.mapName },
            ancestors = mergeAncestors(f.ancestors, p.ancestors),
            source = f.source.ifBlank { p.source }
        )
    }

    /** 同季先祖合并：人数多的列表为主；按名字用另一份补空的地图 / 物品 / 立绘 */
    private fun mergeAncestors(f: List<SeasonAncestor>, p: List<SeasonAncestor>): List<SeasonAncestor> {
        val big = if (f.size >= p.size) f else p
        val other = if (f.size >= p.size) p else f
        if (big.isEmpty() || other.isEmpty()) return big
        val byName = other.associateBy { it.name }
        return big.map { a ->
            val o = byName[a.name] ?: return@map a
            var n = a
            if (n.map.isBlank() && o.map.isNotBlank()) n = n.copy(map = o.map)
            if (n.items.isEmpty() && o.items.isNotEmpty()) n = n.copy(items = o.items)
            if (n.passItems.isEmpty() && o.passItems.isNotEmpty()) n = n.copy(passItems = o.passItems)
            if (n.avatarUrl.isBlank() && o.avatarUrl.isNotBlank()) n = n.copy(avatarUrl = o.avatarUrl)
            n
        }
    }

    /** 校验：日期=今天即视为今日真数据；任务条数作为次级排序信号，不再用 ≥3 条硬门槛把当天少发任务的真数据判成无效，避免被旧快照顶替 */
    private fun isValid(p: DailyPayload, today: LocalDate): Boolean =
        p.date == today.toString()

    // ---------- 源①：skydaily ----------

    private suspend fun fetchSkydaily(today: LocalDate): DailyPayload = withContext(Dispatchers.IO) {
        // 线上 API 优先；失败则退回 GitHub 上的 MIT 开源镜像（同一份数据结构）
        var fromMirror = false
        val root = runCatching { JSONObject(httpGet("$BASE/v1/daily")) }
            .recoverCatching {
                fromMirror = true
                JSONObject(httpGetAny(listOf("$SKYDAILY_MIRROR/${today}.json", "$SKYDAILY_MIRROR_JS/${today}.json")))
            }
            .getOrThrow()
        val date = root.optString("date")
        if (date.isBlank()) throw RuntimeException("返回缺少 date 字段")
        val fetchedAt = toShanghai(root.optJSONObject("meta")?.optString("fetched_at") ?: "")
        val data = root.optJSONObject("data") ?: JSONObject()
        // 不在这里套算法兜底：原始概率由上层合并后统一补（有来源真实值时优先真实值）
        val report = parseSkydailyDay(data, date, fetchedAt, applyAlgorithmFallback = false)
        DailyPayload(
            date = date,
            fetchedAt = fetchedAt,
            tasks = report.tasks,
            shardType = report.shardType,
            shardPlace = report.shardPlace,
            shardTimes = report.shardTimes,
            seasonCandleMap = report.seasonCandleMap,
            reminders = emptyList(),
            fromMirror = fromMirror
        )
    }

    private fun parseSkydailyDay(
        data: JSONObject,
        date: String,
        fetchedAt: String,
        applyAlgorithmFallback: Boolean = true
    ): Report {
        val dateLocal = runCatching { LocalDate.parse(date) }
            .getOrDefault(LocalDate.now(SHANGHAI))

        val detailMap = mutableMapOf<String, String>()
        val detailImgs = mutableMapOf<String, List<String>>()
        data.optJSONArray("taskDetails")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val kw = o.optString("keyword")
                val txt = o.optString("text")
                val imgs = skydailyDetailImages(o)
                if (kw.isNotEmpty()) {
                    if (txt.isNotBlank()) detailMap[kw] = txt
                    if (imgs.isNotEmpty()) detailImgs[kw] = imgs
                }
            }
        }
        val tasks = mutableListOf<DailyTask>()
        data.optJSONArray("tasks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val text = o.optString("text")
                val kw = if (o.isNull("keyword")) "" else o.optString("keyword")
                val detail = detailMap[kw]
                val haystack = normalizeRealm("$text $kw ${detail ?: ""}")
                val map = CITY_NAMES.firstOrNull { haystack.contains(it) } ?: "任意地图"
                val how = (detail ?: "")
                    .replace(Regex("\\s+"), " ").trim().take(160)
                tasks.add(DailyTask(name = text, map = map, how = how, guideImages = detailImgs[kw].orEmpty()))
            }
        }

        val weatherText = data.optJSONObject("weather")?.optString("text") ?: ""
        val shardType = parseShardType(weatherText)
        val placeFromWeather = Regex("坠落在\\s*([^，。\\n]+)").find(weatherText)
            ?.groupValues?.getOrNull(1)?.trim()
        val shardPlace = if (shardType == ShardType.NONE) "" else
            (placeFromWeather?.takeIf { it.isNotEmpty() }
                ?: if (applyAlgorithmFallback) ShardAlgorithm.shardPlace(dateLocal) else "")
        val shardTimes = if (shardType == ShardType.NONE) emptyList()
        else ShardAlgorithm.shardTimes(dateLocal, shardType)

        val seasonMap = data.optString("seasonCandleMap")

        return Report(
            date = date,
            shardType = shardType,
            shardPlace = shardPlace,
            shardTimes = shardTimes,
            tasks = tasks,
            seasonCandleMap = seasonMap,
            bigCandleMaps = emptyList(),
            eventName = null,
            eventRange = null,
            eventNotes = emptyList(),
            scheduleNotes = emptyList(),
            sourceName = "skydaily（数据来自游戏内小精灵）",
            sourceUrl = "https://skydaily.nankki.com/",
            fetchedAt = fetchedAt
        )
    }

    /** skydaily taskDetails 里的攻略图：主 images + variants[*].images（不同任务变体各有配图），去重保序 */
    private fun skydailyDetailImages(o: JSONObject): List<String> {
        val out = mutableListOf<String>()
        fun addFrom(parent: JSONObject) {
            val a = parent.optJSONArray("images") ?: return
            for (i in 0 until a.length()) {
                val u = a.optString(i).trim()
                if (u.startsWith("http")) out.add(u)
            }
        }
        addFrom(o)
        o.optJSONArray("variants")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { addFrom(it) }
        }
        return out.distinct()
    }

    // ---------- 源②：SkyDailyInfo（GitHub Pages 静态 JSON） ----------

    private suspend fun fetchSkyDailyInfo(today: LocalDate): DailyPayload = withContext(Dispatchers.IO) {
        val root = JSONObject(httpGet(SDI_URL))
        val date = root.optString("date")
        if (date.isBlank()) throw RuntimeException("返回缺少 date 字段")
        val updatedAt = root.optString("updatedAt")

        val details = mutableListOf<Triple<String, String, List<String>>>()
        root.optJSONArray("details")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val key = o.optString("keyword") + " " + o.optString("title")
                val txt = o.optString("text")
                val imgs = sdiDetailImages(o)
                if (txt.isNotBlank() || imgs.isNotEmpty()) details.add(Triple(key, txt, imgs))
            }
        }

        val tasks = mutableListOf<DailyTask>()
        root.optJSONArray("tasks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val text = o.optString("text")
                val detail = bestDetail(text, details)
                val detailText = detail?.first
                val haystack = normalizeRealm("$text ${detailText ?: ""}")
                val map = CITY_NAMES.firstOrNull { haystack.contains(it) } ?: "任意地图"
                val how = (detailText ?: "")
                    .replace(Regex("\\s+"), " ").trim().take(160)
                tasks.add(DailyTask(name = text, map = map, how = how, guideImages = detail?.second.orEmpty()))
            }
        }

        val weatherText = root.optJSONObject("weather")?.optString("text") ?: ""
        val shardType = parseShardType(weatherText)
        val placeFromWeather = Regex("坠落在\\s*([^，。\\n]+)").find(weatherText)
            ?.groupValues?.getOrNull(1)?.trim()
        val shardPlace = if (shardType == ShardType.NONE) "" else placeFromWeather.orEmpty()
        val shardTimes = if (shardType == ShardType.NONE) emptyList()
        else ShardAlgorithm.shardTimes(today, shardType)

        // events → 今日定时提醒（如「老奶奶的餐桌 · 秘密花园」08:00、10:00、…）
        val reminders = mutableListOf<DailyReminder>()
        root.optJSONArray("events")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val title = o.optString("title")
                if (title.isEmpty()) continue
                val times = mutableListOf<String>()
                o.optJSONArray("times")?.let { ta ->
                    for (j in 0 until ta.length()) times.add(ta.optString(j))
                }
                reminders.add(
                    DailyReminder(
                        title = title,
                        location = o.optString("location"),
                        description = o.optString("description"),
                        times = times
                    )
                )
            }
        }

        DailyPayload(
            date = date,
            fetchedAt = toShanghai(updatedAt),
            tasks = tasks,
            shardType = shardType,
            shardPlace = shardPlace,
            shardTimes = shardTimes,
            seasonCandleMap = "",
            reminders = reminders
        )
    }

    /** SkyDailyInfo details[].images：[{src, source}] —— 优先 source（网易相册原图），没有则用 GitHub Pages 上的 src */
    private fun sdiDetailImages(o: JSONObject): List<String> {
        val arr = o.optJSONArray("images") ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val im = arr.optJSONObject(i) ?: continue
            val src = im.optString("source").trim()
            var u = if (src.startsWith("http")) src else im.optString("src").trim()
            if (u.isBlank()) continue
            if (u.startsWith("//")) u = "https:$u"
            if (u.startsWith("http://")) u = "https://" + u.removePrefix("http://")
            if (!u.startsWith("https://")) u = "https://oivio-up.github.io/SkyDailyInfo/" + u.trimStart('/')
            out.add(u)
        }
        return out.distinct()
    }

    /** 任务文本 ↔ 攻略最佳匹配（2 字滑窗重合度）：返回命中的攻略文字与该条目的攻略图 */
    private fun bestDetail(
        taskText: String,
        details: List<Triple<String, String, List<String>>>
    ): Pair<String, List<String>>? {
        var best: Pair<String, List<String>>? = null
        var bestScore = 0
        details.forEach { (key, text, imgs) ->
            val score = sharedBigrams(taskText, key)
            if (score > bestScore) {
                bestScore = score
                best = text to imgs
            }
        }
        return if (bestScore >= 1) best else null
    }

    /** 2 字滑窗重合度（包内可见，供单测覆盖） */
    internal fun sharedBigrams(a: String, b: String): Int {
        val setA = HashSet<String>()
        for (i in 0 until a.length - 1) setA.add(a.substring(i, i + 2))
        val seen = HashSet<String>()
        var count = 0
        for (i in 0 until b.length - 1) {
            val s = b.substring(i, i + 2)
            if (s in setA && seen.add(s)) count++
        }
        return count
    }

    private fun parseShardType(weatherText: String): ShardType = when {
        weatherText.contains("无碎石") || weatherText.contains("无碎") || weatherText.contains("没有碎石") -> ShardType.NONE
        weatherText.contains("灼热") || weatherText.contains("红石") || weatherText.contains("红色碎石") -> ShardType.RED
        weatherText.contains("冷却") || weatherText.contains("黑石") || weatherText.contains("黑色碎石") ||
            weatherText.contains("黑") -> ShardType.BLACK
        else -> ShardType.NONE
    }

    // ---------- 公告历史 ----------

    private fun fetchNoticeHistory(): List<JSONObject> {
        val obj = JSONObject(httpGet("$BASE/v1/notice/history"))
        // 结构异常（缺 data/notices 或为空）视为失败，而不是「成功但没公告」——后者会把已有公告刷空
        val arr = obj.optJSONObject("data")?.optJSONArray("notices")
            ?: throw RuntimeException("公告返回结构变化")
        if (arr.length() == 0) throw RuntimeException("公告返回为空")
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) out.add(arr.getJSONObject(i))
        return out
    }

    /** 公告时效硬审核的逐条计数（候选 → 保留/过滤），如实展示，不隐藏不合格行 */
    data class AnnounceAudit(
        val candidates: Int = 0,
        val kept: Int = 0,
        val noTitle: Int = 0,
        val noTime: Int = 0,
        val tooOld: Int = 0,
        val duplicate: Int = 0,
        val noAuthor: Int = 0
    ) {
        val filtered: Int get() = noTitle + noTime + tooOld + duplicate + noAuthor
        fun statusText(): String =
            "候选 $candidates · 保留 $kept · 过滤 $filtered（无标题 $noTitle / 无时间 $noTime / 超时 $tooOld / 非官方 $noAuthor / 重复 $duplicate）"
    }

    /** 公告：逐条时效硬审核（官方作者 + 真实发布时间 + 30 天内 + 标题去重），只保留合格的 */
    private fun buildAnnouncements(
        notices: List<JSONObject>,
        today: LocalDate
    ): Pair<List<Announcement>, AnnounceAudit> {
        val seenTitles = mutableMapOf<String, Announcement>()
        var noTitle = 0; var noTime = 0; var tooOld = 0; var duplicate = 0; var noAuthor = 0
        notices.forEach { n ->
            val title = n.optString("title").trim()
            if (title.isEmpty()) { noTitle++; return@forEach }
            // 作者必须是官方名单内（skydaily 游戏内公告固定官方作者；缺失则视为不合格）
            val author = n.optString("author").ifBlank { "光·遇 官方" }
            if (!isOfficialAuthor(author)) { noAuthor++; return@forEach }
            val publishedRaw = n.optString("published_at")
            val publishedDate = runCatching { Instant.parse(publishedRaw).atZone(SHANGHAI).toLocalDate() }.getOrNull()
            if (publishedDate == null) { noTime++; return@forEach }
            if (publishedDate.isBefore(today.minusDays(30))) { tooOld++; return@forEach }
            val ann = Announcement(
                title = title,
                source = "skydaily /v1/notice 游戏内公告",
                author = author,
                sourceUrl = "https://skydaily.nankki.com/",
                publishedAt = toShanghai(publishedRaw),
                foundAt = toShanghai(n.optString("first_seen_at")),
                seen = false,
                body = n.optString("message").trim()
            )
            val old = seenTitles[title]
            if (old == null) {
                seenTitles[title] = ann
            } else if (publishedAtMillis(ann) > publishedAtMillis(old)) {
                seenTitles[title] = ann
                duplicate++
            } else {
                duplicate++
            }
        }
        val list = seenTitles.values.sortedByDescending { publishedAtMillis(it) }
        return list to AnnounceAudit(
            candidates = notices.size,
            kept = list.size,
            noTitle = noTitle,
            noTime = noTime,
            tooOld = tooOld,
            duplicate = duplicate,
            noAuthor = noAuthor
        )
    }

    /** 官方作者白名单：游戏内公告源固定官方；若源带作者字段则核对 */
    private fun isOfficialAuthor(author: String): Boolean {
        val a = author.trim()
        if (a.isEmpty()) return false
        return listOf("光·遇 官方", "光遇", "thatgamecompany", "网易游戏小管家", "光·遇", "Sky 光遇")
            .any { a.contains(it) }
    }

    private fun publishedAtMillis(a: Announcement): Long =
        runCatching { java.time.OffsetDateTime.parse(a.publishedAt).toInstant().toEpochMilli() }
            .getOrDefault(0L)

    // ---------- 活动解析 ----------

    /** 公告正文按「【标题】+ 若干条 1、2、3…」切成小节 */
    private val SECTION_REGEX = Regex("【([^】]{2,24})】[ \\t]*\\n?([\\s\\S]*?)(?=\\n【|$)")
    private val EVENT_TIME_REGEX =
        Regex("活动时间[：:][^\\d]*(\\d{1,2})月(\\d{1,2})日[^至到\\-—~～]*?(?:至|到|-|—|~|～)\\s*(?:次年)?(\\d{1,2})月(\\d{1,2})日")
    private val EXCHANGE_REGEX = Regex("(?:新增兑换项|新增兑换|兑换项)[：:]\\s*([^。\\n]+)")

    private fun parseEvents(notices: List<JSONObject>, today: LocalDate): List<ScheduleItem> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<ScheduleItem>()
        notices.forEach notice@{ n ->
            val message = n.optString("message").replace("\r\n", "\n")
            if (message.isEmpty()) return@notice
            SECTION_REGEX.findAll(message).forEach section@{ m ->
                val name = m.groupValues[1].trim()
                val block = m.groupValues[2].trim()
                if (block.isEmpty()) return@section
                val t = EVENT_TIME_REGEX.find(block) ?: return@section
                val sm = t.groupValues[1].toInt(); val sd = t.groupValues[2].toInt()
                val em = t.groupValues[3].toInt(); val ed = t.groupValues[4].toInt()
                val (start, end) = resolveEventRange(today, sm, sd, em, ed) ?: return@section
                if (!isValidEventRange(start, end)) return@section
                val key = "${name}_${start}_${end}"
                if (!seen.add(key)) return@section

                // 活动时间已由卡片上的日期区间展示，正文里去掉这一条避免重复
                val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val bodyLines = lines.filterNot { it.contains("活动时间") }.ifEmpty { lines }
                val rewards = EXCHANGE_REGEX.find(block)?.groupValues?.get(1)
                    ?.split('、', '，', ',')
                    ?.map { it.trim().trimEnd('；', ';', '。') }
                    ?.filter { it.isNotEmpty() && it.length <= 16 }
                    ?.distinct()
                    ?.take(6)
                    ?.map { Reward(it) }
                    ?: emptyList()

                out.add(
                    ScheduleItem(
                        type = ScheduleType.EVENT,
                        title = name,
                        startAt = start.toString(),
                        endAt = end.toString(),
                        location = "",
                        description = bodyLines.joinToString("\n").take(400),
                        rewards = rewards,
                        source = "skydaily /v1/notice 游戏内公告",
                        sourceUrl = "https://skydaily.nankki.com/"
                    )
                )
            }
        }
        return out
    }

    /**
     * 公告只写「X月X日」，不带年份：在 今年-1 / 今年 / 今年+1 三年里选最贴近今天的一组日期，
     * 优先能包含今天的（跨年活动 12月→1月），否则取起止离今天最近的那组。
     * 否则 1 月读到去年 12 月的活动公告时会被算成今年 12 月，活动卡片直接消失。
     */
    /** 活动起止合理性校验：非空、起始不晚于结束、都落在允许的年份窗口内，避免正则/年份猜错导致错配 */
    internal fun isValidEventRange(start: LocalDate, end: LocalDate): Boolean {
        if (start.isAfter(end)) return false
        val year = start.year
        if (year !in 2020..2035) return false
        val endYear = end.year
        if (endYear !in 2020..2035) return false
        // 单次活动跨度不应超过两年
        if (java.time.temporal.ChronoUnit.DAYS.between(start, end) > 730L) return false
        return true
    }

    private fun resolveEventRange(today: LocalDate, sm: Int, sd: Int, em: Int, ed: Int): Pair<LocalDate, LocalDate>? {
        var best: Pair<LocalDate, LocalDate>? = null
        var bestScore = Long.MAX_VALUE
        for (y in listOf(today.year - 1, today.year, today.year + 1)) {
            val endY = if (em < sm) y + 1 else y
            val s = runCatching { LocalDate.of(y, sm, sd) }.getOrNull() ?: continue
            val e = runCatching { LocalDate.of(endY, em, ed) }.getOrNull() ?: continue
            if (!today.isBefore(s) && !today.isAfter(e)) return s to e
            val ds = kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(today, s))
            val de = kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(today, e))
            val score = kotlin.math.min(ds, de)
            if (score < bestScore) {
                bestScore = score
                best = s to e
            }
        }
        return best
    }

    /** 跨年活动日期解析（包内可见，供单测覆盖）：年份在 今-1 / 今 / 今+1 中选择最贴近今天的一组 */
    internal fun resolveEventRangePublic(
        today: LocalDate, sm: Int, sd: Int, em: Int, ed: Int
    ): Pair<LocalDate, LocalDate>? = resolveEventRange(today, sm, sd, em, ed)

    // ---------- 源③：九游光遇专区（大蜡烛 / 季蜡 / 日程提醒，文字） ----------

    /** 用户自定义源的解析结果（约定 JSON 字段） */
    private data class UserFeed(
        val bigCandleMaps: List<String>,
        val seasonCandleMap: String,
        val notes: List<String>
    )

    /**
     * 用户自定义源：只按约定的 JSON 订阅格式解析，字段都可缺省：
     * { "date": "2026-12-22", "bigCandleMaps": ["暮土"], "seasonCandleMap": "霞谷", "notes": ["免费魔法：…"] }
     * date 存在且不是今天 → 视为未更新（不覆盖内置结果）。
     */
    private fun fetchUserFeed(src: UserSource, today: LocalDate): UserFeed {
        val root = JSONObject(httpGet(src.url))
        val date = root.optString("date").trim()
        if (date.isNotBlank() && date != today.toString()) throw RuntimeException("数据日期 $date 不是今天")
        val big = when (val v = root.opt("bigCandleMaps")) {
            is JSONArray -> (0 until v.length()).map { v.optString(it).trim() }.filter { it.isNotEmpty() }
            is String -> v.split("、", ",", "，").map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }.map { normalizeRealm(it) }
        val season = normalizeRealm(root.optString("seasonCandleMap").trim())
        val notes = when (val v = root.opt("notes")) {
            is JSONArray -> (0 until v.length()).map { v.optString(it).trim() }.filter { it.isNotEmpty() }
            is String -> listOf(v.trim()).filter { it.isNotEmpty() }
            else -> emptyList()
        }
        if (big.isEmpty() && season.isBlank() && notes.isEmpty()) throw RuntimeException("没有可用字段（大蜡/季蜡/备注）")
        return UserFeed(big, season, notes)
    }

    private data class NineDaily(
        val date: String,
        val bigCandleMaps: List<String>,
        val seasonCandleMap: String,
        val notes: List<String>
    )

    private fun fetchNineDaily(today: LocalDate): NineDaily {
        val html = httpGet(NINE_URL)
        val marker = "window.__INITIAL_STATE__="
        val mIdx = html.indexOf(marker)
        if (mIdx < 0) throw RuntimeException("页面结构变化")
        val start = mIdx + marker.length
        val end = html.indexOf("</script>", start)
        if (end < 0) throw RuntimeException("页面结构变化")
        var raw = html.substring(start, end).trim()
        if (raw.endsWith(";")) raw = raw.dropLast(1)
        val root = JSONObject(raw)

        val md = "${today.monthValue}.${today.dayOfMonth}"
        val mdCn = "${today.monthValue}月${today.dayOfMonth}日"
        val dayRegex = Regex("(^|[^0-9])${Regex.escape(md)}([^0-9]|$)")
        val isToday = { title: String -> dayRegex.containsMatchIn(title) || title.contains(mdCn) }

        // 2026-12 起九游改版：每日攻略从「带 content 的资讯文章」变成社区帖子，
        // 列表里只剩 summary 摘要 + moreAction 详情链接，正文要再抓一次帖子页。
        val articles = mutableListOf<JSONObject>()
        collectArticles(root, articles, 0)
        val art = articles.filter { a ->
            a.optString("content").contains("大蜡烛") && isToday(a.optString("title"))
        }.maxByOrNull { it.optString("content").length }

        val bodyHtml = if (art != null) {
            art.optString("content")
        } else {
            val posts = mutableListOf<JSONObject>()
            collectPosts(root, posts, 0)
            val post = posts.filter { p ->
                isToday(p.optString("title")) &&
                    (p.optString("moreAction").contains("postsDetail") || p.optString("summary").contains("每日任务"))
            }.maxByOrNull { it.optLong("publishTime") }
                ?: throw RuntimeException("今日大蜡文章未发布")
            fetchNinePostContent(post.optString("moreAction"))
        }
        val text = htmlToLines(bodyHtml)

        val sections = linkedMapOf<String, String>()
        Regex("『([^』]{1,24})』[ \\t]*\\n?([\\s\\S]*?)(?=『|【|$)").findAll(text).forEach { m ->
            val k = m.groupValues[1].trim()
            val v = m.groupValues[2].trim()
            if (k.isNotEmpty() && v.isNotEmpty() && !sections.containsKey(k)) sections[k] = v
        }

        val bigRaw = normalizeRealm(sections["今日大蜡烛位置"].orEmpty())
        val bigMaps = if (bigRaw.contains("全图")) listOf("全图") else REALM_NAMES.filter { bigRaw.take(40).contains(it) }.take(4)
        val seasonRaw = normalizeRealm(sections["今日季节蜡烛位置"].orEmpty())
        val seasonMap = REALM_NAMES.firstOrNull { seasonRaw.take(30).contains(it) } ?: ""

        val notes = mutableListOf<String>()
        val sched = sections["日程提醒"].orEmpty()
        Regex("常规免费魔法[：:]\\s*([^\\n。]+)").find(sched)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { notes.add("免费魔法：$it") }
        Regex("本周家具[^：:\\n]*[：:]\\s*([^\\n。]+)").find(sched)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { notes.add("筑巢工坊本周家具：$it") }
        // 带「每日代币获取方式」的活动小节（如 宴会节）
        sections.forEach { (k, v) ->
            if (v.contains("每日代币获取方式")) {
                Regex("每日代币获取方式[：:]\\s*([^\\n。]+)").find(v)?.groupValues?.get(1)?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let { notes.add("$k 代币：$it") }
                Regex("注[：:]\\s*([^\\n。]+)").find(v)?.groupValues?.get(1)?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let { notes.add("$k 提示：$it") }
            }
        }
        return NineDaily(today.toString(), bigMaps, seasonMap, notes)
    }

    /** 抓九游社区帖子详情页，取 postInfo.content（大蜡烛时段用） */
    private fun fetchNinePostContent(url: String): String {
        if (url.isBlank()) throw RuntimeException("帖子链接为空")
        val html = httpGet(url)
        val marker = "window.__INITIAL_DATA__="
        val i = html.indexOf(marker)
        if (i < 0) throw RuntimeException("帖子页结构变化")
        var rest = html.substring(i + marker.length)
        val scriptEnd = rest.indexOf("</script>")
        if (scriptEnd > 0) rest = rest.substring(0, scriptEnd)
        // JSON 后面还跟着 `;window.__Hyrule_context={}`
        val tail = rest.indexOf(";window.")
        if (tail > 0) rest = rest.substring(0, tail)
        rest = rest.trim().trimEnd(';')
        val content = findPostContent(JSONObject(rest), 0)
            ?: throw RuntimeException("帖子正文未找到")
        return content
    }

    private fun findPostContent(node: Any?, depth: Int): String? {
        if (depth > 10 || node == null) return null
        when (node) {
            is JSONObject -> {
                node.optJSONObject("postInfo")?.let { pi ->
                    val c = pi.optString("content")
                    if (c.isNotEmpty()) return c
                }
                for (k in node.keys()) findPostContent(node.opt(k), depth + 1)?.let { return it }
            }
            is JSONArray -> for (i in 0 until node.length()) findPostContent(node.opt(i), depth + 1)?.let { return it }
        }
        return null
    }

    /** 帖子条目：有 title 和 moreAction/summary，但没有 content（正文在详情页） */
    private fun collectPosts(node: Any?, out: MutableList<JSONObject>, depth: Int) {
        if (depth > 12 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("title") && (node.optString("moreAction").isNotEmpty() || node.has("summary"))) {
                    out.add(node)
                }
                for (k in node.keys()) collectPosts(node.opt(k), out, depth + 1)
            }
            is JSONArray -> for (i in 0 until node.length()) collectPosts(node.opt(i), out, depth + 1)
        }
    }

    private fun collectArticles(node: Any?, out: MutableList<JSONObject>, depth: Int) {
        if (depth > 12 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("title") && node.has("content") && node.opt("content") is String) out.add(node)
                for (k in node.keys()) collectArticles(node.opt(k), out, depth + 1)
            }
            is JSONArray -> for (i in 0 until node.length()) collectArticles(node.opt(i), out, depth + 1)
        }
    }

    private fun htmlToLines(src: String): String {
        var s = src
        s = s.replace(Regex("(?i)</p\\s*>|<br\\s*/?>|</div>|</li>|</h[1-6]>"), "\n")
        s = s.replace(Regex("<[^>]+>"), "")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
        return s.lines().joinToString("\n") { it.trim() }.replace(Regex("\n{2,}"), "\n").trim()
    }

    // ---------- 复刻先祖：BWIKI 排期 + 官方动态预告 ----------

    private fun fetchBwikiSpirits(today: LocalDate): List<TravelingSpirit> {
        val root = JSONObject(httpGet(BWIKI_URL, 12000))
        val text = root.optJSONObject("parse")?.optJSONObject("wikitext")?.optString("*") ?: ""
        if (text.isBlank()) throw RuntimeException("BWIKI 返回为空")
        val cut = today.minusDays(120).toString()
        val list = mutableListOf<TravelingSpirit>()
        Regex("\\{\\{复刻项\\|([^{}]+)\\}\\}").findAll(text).forEach { m ->
            val kv = m.groupValues[1].split("|").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
            }.toMap()
            val name = kv["先祖中文名"]?.takeIf { it.isNotBlank() } ?: return@forEach
            val sd = kv["开始时间"]?.replace('/', '-') ?: return@forEach
            val ed = kv["结束时间"]?.replace('/', '-') ?: return@forEach
            if (ed < cut) return@forEach
            list.add(
                TravelingSpirit(
                    ancestor = name,
                    season = kv["所属季节"].orEmpty(),
                    map = kv["所属地图"].orEmpty(),
                    items = kv["装扮"].orEmpty().split("、").filter { it.isNotBlank() },
                    startAt = "${sd}T06:00",
                    endAt = "${ed}T12:00",
                    source = "BWIKI 旅行先祖回归记录",
                    kind = kv["复刻类型"].orEmpty().trim()
                )
            )
        }
        if (list.isEmpty()) throw RuntimeException("未解析到复刻条目")
        return list.distinctBy { it.startAt.take(10) + it.ancestor }.sortedBy { it.startAt }
    }

    /** 官方动态里「本周四早上 6:00 旅行先祖…」的预告窗口；已公布身份的会自动被 BWIKI 条目覆盖 */
    private fun fetchOfficialSpiritHint(today: LocalDate): TravelingSpirit? {
        val url = "$DASHEN_URL&maxTime=${System.currentTimeMillis() + 86_400_000L}&minTime=0"
        val root = JSONObject(httpGet(url))
        val feeds = root.optJSONObject("result")?.optJSONArray("feeds") ?: return null
        var best: TravelingSpirit? = null
        for (i in 0 until feeds.length()) {
            val f = feeds.optJSONObject(i) ?: continue
            val ct = f.optLong("createTime")
            if (ct <= 0) continue
            val published = Instant.ofEpochMilli(ct).atZone(SHANGHAI).toLocalDate()
            val rawContent = f.opt("content")
            val contentObj = when (rawContent) {
                is JSONObject -> rawContent
                is String -> runCatching { JSONObject(rawContent) }.getOrNull()
                else -> null
            } ?: continue
            val body = contentObj.optJSONObject("body") ?: contentObj
            val all = body.optString("title") + "\n" + body.optString("text")
            if (!(all.contains("旅行先祖") || all.contains("复刻先祖"))) continue
            // 「本周四早上 6:00」：兼容全角冒号、「6 点」以及「星期四」
            val timeOk = listOf("6:00", "06:00", "6：00", "6点", "06点").any { all.contains(it) }
            if (!(all.contains("周四") || all.contains("星期四")) || !timeOk) continue
            val monday = published.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            val startDate = monday.plusDays(3)
            val endDate = monday.plusDays(7)
            if (endDate.isBefore(today.minusDays(1))) continue
            val map = REALM_NAMES.firstOrNull { all.contains(it) }
                ?: Regex("先祖(?:正)?在([\\u4e00-\\u9fa5]{2,8}?)(?:踢|噤声|负手|享受|等待|等候|出现|伫立|眺望|徘徊|歇息|而坐|静坐|坐|站|挥手)")
                    .find(all)?.groupValues?.get(1)?.takeIf { it in REALM_NAMES }.orEmpty()
            val sp = TravelingSpirit(
                ancestor = "",
                season = "",
                map = map,
                items = emptyList(),
                startAt = "${startDate}T06:00",
                endAt = "${endDate}T12:00",
                source = "网易大神官方动态",
                note = parseOfficialHintNote(all),
                imageUrl = parseOfficialHintImage(body)
            )
            if (best == null || sp.startAt > best!!.startAt) best = sp
        }
        return best
    }

    /** 预告动态配图：取 body.media 里第一张图片的真实地址（补全协议，统一 https 避免明文被拦） */
    private fun parseOfficialHintImage(body: JSONObject): String {
        val media = body.optJSONArray("media") ?: return ""
        for (j in 0 until media.length()) {
            val m = media.optJSONObject(j) ?: continue
            val mt = m.optString("mimeType")
            if (mt.isNotEmpty() && !mt.startsWith("image")) continue
            var u = m.optString("url").trim()
            if (u.isEmpty()) continue
            if (u.startsWith("//")) u = "https:$u"
            if (u.startsWith("http://")) u = "https://" + u.removePrefix("http://")
            if (u.startsWith("https://")) return u
        }
        return ""
    }

    /**
     * 官方预告正文里摘外观线索（如「红狐面具，热情蹦跳」）：
     * 去掉话题标签、日期/时间句与「到临/抵达天空王国」这类宣传语，取第一条短描述行。
     */
    private fun parseOfficialHintNote(all: String): String {
        val stop = listOf(
            "旅行先祖", "复刻", "先祖", "天空王国", "到临", "抵达", "周四", "周一", "下周", "本周",
            "旅人", "赠礼", "见面", "换取", "喜欢", "6:00", "12:00", ":", "：", "#", "丨", "|", "~", "～"
        )
        return all.lineSequence()
            .map { it.trim() }
            .firstOrNull { line -> line.length in 2..24 && stop.none { line.contains(it) } }
            .orEmpty()
    }

    // ---------- 当前季节：BWIKI「奇妙之旅」季节列表 + 季节页 ----------

    private data class SeasonRow(val name: String, val start: LocalDate, val end: LocalDate)

    private val WIKI_DATE_REGEX = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val WIKI_FILE_LINK_REGEX = Regex("\\[\\[\\s*[Ff][Ii][Ll][Ee]\\s*:[^\\]]*\\]\\]")
    private val WIKI_LINK_REGEX = Regex("\\[\\[([^\\]|]+)(?:\\|([^\\]]*))?\\]\\]")
    private val SEASON_TOP_REGEX = Regex("\\{\\{季节顶部\\s*\\|([\\s\\S]*?)\\r?\\n\\s*\\}\\}")
    private val SEASON_INTRO_REGEX = Regex("\\{\\{季节简介\\s*\\|([\\s\\S]*?)\\r?\\n\\s*\\}\\}")
    private val SEASON_MAP_REGEX = Regex("==\\s*季节地图\\s*==\\s*\\r?\\n+===\\s*([^=\\n]+?)\\s*===")

    /** 解析「奇妙之旅」页面的季节总表：`|[[珍珠季]] | 2026-10-22 | 2027-01-13 |` */
    private fun parseSeasonTable(wikitext: String): List<SeasonRow> {
        val section = wikitext.substringAfter("==季节列表==", wikitext)
        val out = mutableListOf<SeasonRow>()
        section.split(Regex("\\n\\|-")).forEach { row ->
            val cleaned = WIKI_FILE_LINK_REGEX.replace(row, "")
            val link = WIKI_LINK_REGEX.find(cleaned) ?: return@forEach
            val name = (link.groupValues[2].ifBlank { link.groupValues[1] }).trim()
            val dates = WIKI_DATE_REGEX.findAll(cleaned)
                .mapNotNull { runCatching { LocalDate.parse(it.value) }.getOrNull() }
                .toList()
            if (name.isNotEmpty() && dates.size >= 2 && !dates[0].isAfter(dates[1])) {
                out.add(SeasonRow(name, dates[0], dates[1]))
            }
        }
        return out.distinctBy { it.name }
    }

    /** 模板参数：`|键=值` 一行一条（第一行 `{{模板名` 没有等号会被忽略） */
    private fun wikiFields(block: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        block.lines().forEach { line ->
            val t = line.trim().removePrefix("|").trim()
            val i = t.indexOf('=')
            if (i <= 0) return@forEach
            val key = t.substring(0, i).trim()
            if (key.isNotEmpty() && !key.contains("{{") && !key.contains("}")) map[key] = t.substring(i + 1).trim()
        }
        return map
    }

    private fun parseWikiDate(raw: String?): LocalDate? {
        val s = raw?.trim()?.replace('/', '-')?.takeIf { it.length >= 8 } ?: return null
        return runCatching { LocalDate.parse(s) }.getOrNull()
    }

    private fun splitItems(raw: String): List<String> =
        raw.split('、', ',', '，', '/').map { it.trim() }.filter { it.isNotEmpty() }

    /** 季节页里的先祖（跳过「季节向导」） */
    private fun parseSeasonAncestors(wikitext: String): List<SeasonAncestor> {
        val out = mutableListOf<SeasonAncestor>()
        wikitext.split("{{季节先祖板块").drop(1).forEach { chunk ->
            // 兑换图 是嵌套模板，截断后剩下的都是顶层的平铺字段
            val flat = chunk.substringBefore("兑换图=")
            val close = Regex("\\r?\\n\\s*\\}\\}").find(flat)
            val head = if (close == null) flat else flat.substring(0, close.range.first)
            val kv = wikiFields(head)
            val name = kv["先祖中文名"].orEmpty().trim()
            if (name.isEmpty()) return@forEach
            if (kv["先祖类型"].orEmpty().contains("向导")) return@forEach
            out.add(
                SeasonAncestor(
                    name = name,
                    map = kv["所在地图"].orEmpty().trim(),
                    items = splitItems(kv["物品"].orEmpty()),
                    passItems = splitItems(kv["季卡物品"].orEmpty())
                )
            )
        }
        return out.distinctBy { it.name }
    }

    private fun fetchBwikiSeason(today: LocalDate): SeasonInfo {
        val listText = parseWikiText(httpGet(BWIKI_SEASON_LIST_URL, 12000))
        val rows = parseSeasonTable(listText)
        if (rows.isEmpty()) throw RuntimeException("未解析到季节列表")
        // 优先正在进行的；休季期取最近一个即将开启的，再退到最近结束的
        val row = rows.firstOrNull { !today.isBefore(it.start) && !today.isAfter(it.end) }
            ?: rows.filter { it.start.isAfter(today) }.minByOrNull { it.start }
            ?: rows.filter { it.end.isBefore(today) }.maxByOrNull { it.end }
            ?: throw RuntimeException("未找到当前季节")

        // 季节页：宣传语 / 任务数 / 先祖 / 新地图；失败时只用季节列表的档期
        val pageText = runCatching {
            val url = "https://wiki.biligame.com/sky/api.php?action=parse&page=" +
                java.net.URLEncoder.encode(row.name, "UTF-8") + "&prop=wikitext&format=json&redirects=1"
            parseWikiText(httpGet(url, 12000))
        }.getOrDefault("")

        val top = SEASON_TOP_REGEX.find(pageText)?.let { wikiFields(it.groupValues[1]) }.orEmpty()
        val intro = SEASON_INTRO_REGEX.find(pageText)?.let { wikiFields(it.groupValues[1]) }.orEmpty()
        val ancestors = attachSeasonAvatars(parseSeasonAncestors(pageText), pageText)
        val start = parseWikiDate(intro["开启时间"]) ?: row.start
        val end = parseWikiDate(intro["结束时间"]) ?: row.end
        val mapName = SEASON_MAP_REGEX.find(pageText)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        return SeasonInfo(
            name = top["季节名"].orEmpty().ifBlank { row.name },
            slogan = top["宣传语"].orEmpty(),
            startDate = start.toString(),
            endDate = end.toString(),
            ancestorCount = intro["先祖数量"]?.toIntOrNull() ?: ancestors.size,
            taskCount = top["有无季节任务"]?.toIntOrNull() ?: 0,
            prevSeason = intro["上季"].orEmpty(),
            mapName = mapName,
            ancestors = ancestors,
            source = "BWIKI「${row.name}」季节页"
        )
    }

    private fun parseWikiText(json: String): String {
        val root = JSONObject(json)
        if (root.has("error")) throw RuntimeException(root.optJSONObject("error")?.optString("info")?.take(30) ?: "BWIKI 错误")
        val text = root.optJSONObject("parse")?.optJSONObject("wikitext")?.optString("*").orEmpty()
        if (text.isBlank()) throw RuntimeException("BWIKI 返回为空")
        return text
    }

    /**
     * 季节先祖立绘：季节页里 `[[file:UI-迟疑渔翁.png|link=#迟疑渔翁]]`（文件名 ↔ 页内锚点=先祖名），
     * 用一次批量 imageinfo 查询把文件名换成 patchwiki 直链；任何失败只留空，不影响季节数据本身。
     */
    private fun attachSeasonAvatars(ancestors: List<SeasonAncestor>, pageText: String): List<SeasonAncestor> {
        if (ancestors.isEmpty() || pageText.isBlank()) return ancestors
        val fileByName = mutableMapOf<String, String>()
        Regex("\\[\\[\\s*[Ff][Ii][Ll][Ee]\\s*:\\s*([^\\]|]+?)\\s*\\|\\s*link\\s*=\\s*#([^\\]|]+?)\\s*\\]\\]")
            .findAll(pageText)
            .forEach { m ->
                val file = m.groupValues[1].trim()
                val anchor = m.groupValues[2].trim()
                if (file.isNotEmpty() && anchor.isNotEmpty()) fileByName.putIfAbsent(anchor, file)
            }
        if (fileByName.isEmpty()) return ancestors
        val need = ancestors.mapNotNull { a -> fileByName[a.name]?.let { f -> a.name to f } }.toMap()
        if (need.isEmpty()) return ancestors
        val urls = runCatching { fetchWikiFileUrls(need.values.toSet()) }.getOrDefault(emptyMap())
        if (urls.isEmpty()) return ancestors
        return ancestors.map { a -> need[a.name]?.let { f -> urls[f] }?.let { a.copy(avatarUrl = it) } ?: a }
    }

    /** MediaWiki imageinfo 批量查询：文件标题 → 直链（返回的标题命名空间是「文件:」，按文件名匹配回去） */
    private fun fetchWikiFileUrls(files: Set<String>): Map<String, String> {
        if (files.isEmpty()) return emptyMap()
        val titles = files.joinToString("|") { "File:$it" }
        val url = "https://wiki.biligame.com/sky/api.php?action=query&prop=imageinfo&iiprop=url&format=json&titles=" +
            java.net.URLEncoder.encode(titles, "UTF-8")
        val root = JSONObject(httpGet(url, 12000))
        val pages = root.optJSONObject("query")?.optJSONObject("pages") ?: return emptyMap()
        val want = files.associateBy { it.replace('_', ' ').trim().lowercase() }
        val out = mutableMapOf<String, String>()
        val keys = pages.keys()
        for (k in keys) {
            val p = pages.optJSONObject(k) ?: continue
            val u = p.optJSONArray("imageinfo")?.optJSONObject(0)?.optString("url").orEmpty()
            if (u.isBlank()) continue
            val fname = p.optString("title").substringAfter(':', "").replace('_', ' ').trim().lowercase()
            want[fname]?.let { out[it] = u }
        }
        return out
    }

    // ---------- 兜底镜像（GitHub 上的季节 + 复刻排期快照） ----------

    private data class MirrorData(
        val updatedAt: String,
        val season: SeasonInfo?,
        val traveling: List<TravelingSpirit>
    )

    private fun JSONArray?.toStrList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }

    private suspend fun fetchMirror(): MirrorData {
        val text = httpGetAny(listOf(FALLBACK_JS, FALLBACK_FASTLY, FALLBACK_GCORE, FALLBACK_RAW))
        val root = JSONObject(text)
        val updatedAt = root.optString("updated_at")
        val season = root.optJSONObject("season")?.let { o ->
            val name = o.optString("name").trim()
            if (name.isEmpty()) null else SeasonInfo(
                name = name,
                slogan = o.optString("slogan"),
                startDate = o.optString("startDate"),
                endDate = o.optString("endDate"),
                ancestorCount = o.optInt("ancestorCount", 0),
                taskCount = o.optInt("taskCount", 0),
                prevSeason = o.optString("prevSeason"),
                mapName = o.optString("mapName"),
                ancestors = o.optJSONArray("ancestors")?.let { arr ->
                    buildList {
                        for (i in 0 until arr.length()) {
                            val a = arr.optJSONObject(i) ?: continue
                            val n = a.optString("name").trim()
                            if (n.isEmpty()) continue
                            add(
                                SeasonAncestor(
                                    name = n,
                                    map = a.optString("map"),
                                    items = a.optJSONArray("items").toStrList(),
                                    passItems = a.optJSONArray("passItems").toStrList(),
                                    avatarUrl = a.optString("avatarUrl").trim()
                                )
                            )
                        }
                    }
                } ?: emptyList(),
                source = o.optString("source").ifBlank { "GitHub 兜底镜像" }
            )
        }
        val traveling = root.optJSONArray("traveling")?.let { arr ->
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val startAt = o.optString("startAt")
                    val endAt = o.optString("endAt")
                    if (startAt.isBlank() || endAt.isBlank()) continue
                    add(
                        TravelingSpirit(
                            ancestor = o.optString("ancestor"),
                            season = o.optString("season"),
                            map = o.optString("map"),
                            items = o.optJSONArray("items").toStrList(),
                            startAt = startAt,
                            endAt = endAt,
                            source = o.optString("source").ifBlank { "GitHub 兜底镜像" },
                            note = o.optString("note").trim(),
                            imageUrl = o.optString("imageUrl").trim(),
                            kind = o.optString("kind").trim()
                        )
                    )
                }
            }
        } ?: emptyList()
        if (season == null && traveling.isEmpty()) throw RuntimeException("镜像内容为空")
        return MirrorData(updatedAt, season, traveling)
    }

    // ---------- 网络/时间工具 ----------

    /** 多个地址并行竞速：谁先返回 2xx 就用谁；其余取消。全部失败抛出最后一个错误。 */
    private suspend fun httpGetAny(urls: List<String>): String = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        kotlinx.coroutines.coroutineScope {
            val winner = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val jobs = urls.map { u ->
                async {
                    runCatching { httpGet(u) }.onSuccess { winner.set(it) }
                        .onFailure { last = it }
                }
            }
            // 等待第一个成功：成功后取消其余未完成的协程
            while (winner.get() == null && jobs.any { it.isActive }) {
                if (jobs.all { it.isCompleted }) break
                kotlinx.coroutines.delay(20)
            }
            winner.get()?.let { result ->
                jobs.forEach { it.cancel() }
                return@coroutineScope result
            }
        }
        throw last ?: RuntimeException("无可用地址")
    }

    /**
     * 失败原因归类：网络类（连不上 / 超时 / HTTP 状态码）与解析/内容类（200 但缺字段、正则未匹配、无条目）分开标注，
     * 便于在检索状态行排查是断网还是源结构变化。
     */
    private fun failReason(t: Throwable, prefix: String = "失败"): String {
        val msg = t.message?.take(40) ?: "未知原因"
        val net = when (t) {
            is java.net.UnknownHostException, is java.net.SocketTimeoutException,
            is java.net.ConnectException, is java.net.HttpRetryException,
            is javax.net.ssl.SSLException -> true
            else -> msg.startsWith("HTTP") || msg == "无可用地址" || msg == "请求失败" ||
                msg.contains("超时", ignoreCase = true) || msg.contains("timeout", ignoreCase = true)
        }
        return if (net) "$prefix · 网络：$msg" else "$prefix · 解析/内容：$msg"
    }

    private fun httpGet(url: String, timeoutMs: Int = 8000): String {
        // 单次请求失败（网络抖动 / 超时 / 5xx）退避重试一次，避免偶发抖动直接把该源判空
        var last: Throwable? = null
        repeat(2) { attempt ->
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", UA)
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                last = RuntimeException("HTTP $code")
                // 4xx（请求/鉴权问题）重试无意义，直接跳出
                if (code in 400..499) return@repeat
            } catch (t: Throwable) {
                last = t
            } finally {
                conn?.disconnect()
            }
            if (attempt == 0) runCatching { Thread.sleep(400L) }
        }
        throw last ?: RuntimeException("请求失败")
    }

    private fun parseIso(date: String): LocalDate =
        runCatching { LocalDate.parse(date) }.getOrDefault(LocalDate.MAX)

    private fun toShanghai(iso: String): String {
        if (iso.isBlank()) return iso
        return runCatching {
            val inst = Instant.parse(iso)
            inst.atZone(SHANGHAI).toOffsetDateTime()
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        }.getOrDefault(iso)
    }
}

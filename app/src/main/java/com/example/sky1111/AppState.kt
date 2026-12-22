package com.example.sky1111

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sky1111.data.AppData
import com.example.sky1111.data.SourceStatus
import com.example.sky1111.data.LocalCache
import com.example.sky1111.data.SkyRepository
import com.example.sky1111.data.UpdateChecker
import com.example.sky1111.data.UserSource
import com.example.sky1111.data.emptyAppData
import com.example.sky1111.notify.Reminders
import com.example.sky1111.ui.components.TabDestination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 刷新结果提示 */
sealed class RefreshNotice {
    data object None : RefreshNotice()
    data object Updated : RefreshNotice()
    data object NotPublished : RefreshNotice()
    data object Failed : RefreshNotice()
    /** 同源 5 分钟内不重复抓（防封）：手动刷新过快时的如实提示 */
    data object TooSoon : RefreshNotice()
}

/** 今日未发布的自动重试间隔 */
private const val AUTO_RETRY_MS = 30 * 60_000L

/** 用户连续下拉的最短间隔：只防手抖连点，不拦正常的一次主动刷新 */
private const val MANUAL_REFRESH_GUARD_MS = 8_000L

/**
 * 全局 UI 状态 —— 四个 Tab 共享同一份数据快照。
 * 初始为空数据（没有任何示例内容），首次检索完成后 loaded 才置 true。
 */
class AppState(
    private val scope: CoroutineScope,
    private val appContext: android.content.Context
) {
    var currentTab by mutableStateOf(TabDestination.Today)

    var data by mutableStateOf(emptyAppData())
        private set

    /** 首次检索是否已结束（成功或失败都算结束） */
    var loaded by mutableStateOf(false)
        private set

    /** 是否取到了速报（今日或最近一天） */
    var hasReport by mutableStateOf(false)
        private set

    /**
     * 今日速报是否已到手：按当前日期实时判断（不存快照布尔）。
     * App 开着跨过 0 点后自动失效，不会继续把昨天的速报当「今日」。
     */
    val isFresh: Boolean
        get() = hasReport && SkyRepository.isToday(data.report.date)

    var refreshing by mutableStateOf(false)
        private set

    /** 启动/后台静默刷新中（顶部刷新图标会转，但不阻塞界面） */
    var syncing by mutableStateOf(false)
        private set

    var notice by mutableStateOf<RefreshNotice>(RefreshNotice.None)
        private set

    var unreadCount by mutableStateOf(0)
        private set

    /** 当前展开详情的卡片（全宽底部抽屉） */
    var detail by mutableStateOf<Detail?>(null)
        private set

    /** 独立「检索源」页面是否展开（从通知页顶部按钮进入） */
    var showSources by mutableStateOf(false)

    /** 用户自己添加的数据源（JSON 订阅），存本机 SharedPreferences */
    var userSources by mutableStateOf<List<UserSource>>(emptyList())
        private set

    /** 今日页已手动关掉的公告横幅标题（切 Tab 回来不再弹） */
    var dismissedAnnouncement by mutableStateOf<String?>(null)
        private set

    /** 今日任务的手工勾选（本机记录，按速报日期存，跨天自动清空） */
    var doneTasks by mutableStateOf<Set<Int>>(emptySet())
        private set
    private var doneDate: String = ""
    private val localPrefs = appContext.getSharedPreferences("sky_local", android.content.Context.MODE_PRIVATE)

    /** 手动检查更新：null=未检查，否则为结果（成功/失败都写进来，如实显示） */
    var updateResult by mutableStateOf<UpdateChecker.UpdateResult?>(null)
        private set
    var checkingUpdate by mutableStateOf(false)
        private set

    /** App 是否在前台（ON_RESUME/ON_PAUSE 驱动）；后台时暂停常驻呼吸动效，减少重绘耗电 */
    private var _foreground by mutableStateOf(true)
    val isForeground: Boolean get() = _foreground

    fun setForeground(foreground: Boolean) {
        _foreground = foreground
    }

    fun checkUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        scope.launch {
            updateResult = runCatching { UpdateChecker.check() }
                .getOrElse { UpdateChecker.UpdateResult(false, "", error = "检查失败：${it.message?.take(60) ?: "未知原因"}") }
            checkingUpdate = false
        }
    }

    sealed class Detail {
        /** 任务稳定键：归一后的任务文本；下标仅用于回显，刷新重排不影响定位 */
        data class Task(val key: String) : Detail()
        /** 公告稳定键：标题 + 发布时间 */
        data class Announcement(val key: String) : Detail()
        /** 活动稳定键：标题 + 起止日期 */
        data class Schedule(val key: String) : Detail()
        /** 复刻稳定键：先祖名 + 起止日期 */
        data class Traveling(val key: String) : Detail()
    }

    /** 上次发起检索的本机时间（用于回前台时判断要不要自动刷新） */
    private var lastAttemptAt: Long = 0L

    /** 上次「用户手动下拉」的时间：只用于拦连续的重复下拉 */
    private var lastManualRefreshAt: Long = 0L

    /** 缓存写入锁与最新快照：串行写，始终写最新快照，避免旧快照覆盖新状态 / 并发写坏文件 */
    private val persistLock = Any()

    @Volatile
    private var latestSnapshot: AppData = data

    private fun putData(d: AppData) {
        data = d
        latestSnapshot = d
    }

    /**
     * 缓存写入队列：独立于界面作用域（旋转/重建 Activity 不会打断写入），单并发 FIFO 保证后写覆盖先写
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO.limitedParallelism(1)
    )

    private fun persist() {
        persistScope.launch {
            synchronized(persistLock) {
                runCatching { LocalCache.save(appContext, latestSnapshot) }
            }
        }
    }

    init {
        // 先吃本地缓存：秒开、有上次的数据；随后在后台静默刷新（不出现全屏 loading）
        userSources = loadUserSources()
        val cached = runCatching { LocalCache.load(appContext) }.getOrNull()
        if (cached != null && (cached.report.date.isNotEmpty() || cached.sources().isNotEmpty())) {
            applyCached(cached)
            loaded = true
            // 开机 / 进程被杀后重启：缓存快照还在，但 AlarmManager 里的闹钟可能已被清空，
            // 这里按缓存快照兜底重排一次，避免打开 App 之前收不到提醒。
            runCatching { Reminders.sync(appContext, cached) }
        }
        reload()
    }

    private fun AppData.sources(): List<SourceStatus> = search.sources

    /** 两个每日速报源本次是否全部失败（用于区分「今日未发布」和「刷新失败、沿用旧数据」） */
    private fun AppData.dailySourcesFailed(): Boolean {
        val names = setOf("skydaily 公开 API", "SkyDailyInfo（GitHub Pages）")
        val rows = search.sources.filter { it.name in names }
        return rows.isNotEmpty() && rows.all { it.status.startsWith("失败") }
    }

    /** 直接采用缓存（不合并 prefs / seen —— 缓存里的就是用户本机最新状态） */
    private fun applyCached(d: AppData) {
        putData(d)
        hasReport = d.report.date.isNotEmpty()
        unreadCount = d.announcements.count { !it.seen }
        syncDone(d.report.date)
    }

    /**
     * 任务文本归一为稳定标识：去掉首尾空白、压缩内部空白、统一全角空格与常见标点差异，
     * 避免源里多一个空格 / 换行导致同一天已勾的任务匹配不上。
     */
    fun taskKey(name: String): String =
        name.replace("\u3000", " ").replace(Regex("\\s+"), " ").trim()

    /** 已勾选任务的稳定标识：按归一后的任务文本存，刷新后任务顺序/来源变化也不会勾错位或丢勾 */
    private var doneNames: Set<String> = emptySet()

    /** 切到某天速报时，读回那天已勾选的任务；同一天任务列表变化时按文本重新映射下标 */
    private fun syncDone(date: String) {
        val tasks = data.report.tasks
        if (date != doneDate) {
            doneDate = date
            doneNames = if (date.isEmpty()) emptySet() else runCatching {
                localPrefs.getStringSet("done_$date", emptySet())?.toSet() ?: emptySet()
            }.getOrDefault(emptySet())
        }
        // 兼容旧版按下标存的记录（纯数字）：任务列表可用时映射成任务文本；
        // 无论列表是否为空，都把无法映射的旧下标键清出存储，避免 Prefs 残留垃圾。
        val legacyIdx = doneNames.mapNotNull { it.toIntOrNull() }
        if (legacyIdx.isNotEmpty() && date.isNotEmpty()) {
            val textKeys = doneNames.filter { it.toIntOrNull() == null }.toMutableSet()
            if (tasks.isNotEmpty()) {
                legacyIdx.mapNotNull { tasks.getOrNull(it)?.let { t -> taskKey(t.name) } }
                    .forEach { textKeys.add(it) }
            }
            doneNames = textKeys
            runCatching { localPrefs.edit().putStringSet("done_$date", textKeys).apply() }
        }
        doneTasks = tasks.mapIndexedNotNull { i, t -> if (taskKey(t.name) in doneNames) i else null }.toSet()
    }

    fun toggleTaskDone(index: Int) {
        val date = data.report.date
        if (date.isEmpty()) return
        val tasks = data.report.tasks
        val name = tasks.getOrNull(index)?.name ?: return
        val key = taskKey(name)
        syncDone(date)
        val nextNames = if (key in doneNames) doneNames - key else doneNames + key
        doneNames = nextNames
        doneTasks = tasks.mapIndexedNotNull { i, t -> if (taskKey(t.name) in nextNames) i else null }.toSet()
        runCatching {
            val editor = localPrefs.edit()
            // 只清理更早日期的勾选，不能删掉比当前日期更新的记录（日期回退时会把今天刚勾的抹掉）
            localPrefs.all.keys
                .filter { it.startsWith("done_") && it != "done_$date" && it.removePrefix("done_") < date }
                .forEach { editor.remove(it) }
            editor.putStringSet("done_$date", nextNames)
            editor.apply()
        }
    }

    /**
     * 采用网络结果：保留本机的开关设置、公告已读状态（本次抓取不知道用户读过哪些），
     * 然后写入本地缓存。
     */
    private fun applyLive(d: AppData) {
        val readTitles = data.announcements.filter { it.seen }.map { it.title }.toSet()
        val merged = d.copy(
            prefs = data.prefs,
            announcements = d.announcements.map { if (it.title in readTitles) it.copy(seen = true) else it }
        )
        putData(merged)
        hasReport = merged.report.date.isNotEmpty()
        unreadCount = merged.announcements.count { !it.seen }
        runCatching { Reminders.sync(appContext, merged) }
        persist()
        syncDone(merged.report.date)
    }

    private fun applyFailure(message: String?) {
        // 已经有内容（上次缓存或上次成功的数据）就保留，刷新失败只在刷新手势里弹提示，不把界面清空
        if (hasReport || data.schedule.isNotEmpty() || data.announcements.isNotEmpty() ||
            data.season != null || data.traveling.isNotEmpty()
        ) return
        putData(
            emptyAppData(
                sources = listOf(SourceStatus("检索", "失败：${message?.take(60) ?: "未知原因"}", ""))
            )
        )
        hasReport = false
        unreadCount = 0
    }

    /** 抓取序号：每发起一次真实抓取自增；结果回来时若序号已变（期间有更新的抓取发起），丢弃本次旧结果 */
    private var fetchSeq = 0L

    fun reload() {
        val seq = ++fetchSeq
        syncing = true
        lastAttemptAt = System.currentTimeMillis()
        scope.launch {
            runCatching { SkyRepository.fetchLive(userSources, data) }
                .onSuccess { if (seq == fetchSeq) applyLive(it) }
                .onFailure { err ->
                    if (seq == fetchSeq) {
                        applyFailure(err.message)
                        // 已经保留着上次数据（缓存/上次成功）时，明确告诉用户这次没刷新到
                        if (hasReport) notice = RefreshNotice.Failed
                    }
                }
            // 只有最新一轮抓取结束时才清掉同步状态，避免被后续抓取顶替的旧请求提前把图标停掉
            if (seq == fetchSeq) {
                loaded = true
                syncing = false
            }
        }
    }

    /**
     * 回到前台时调用：
     *  - 跨天了（速报日期不是今天）且距上次尝试超过 5 分钟 → 自动重查一次
     *  - 还是今天但距上次检索超过 20 分钟 → 静默补一次
     * 解决 App 常驻后台过夜、次日切回来还显示昨天数据的问题。
     */
    fun onForeground() {
        if (refreshing || syncing) return
        val now = System.currentTimeMillis()
        val staleDay = !SkyRepository.isToday(data.report.date)
        val interval = if (staleDay) 5 * 60_000L else 20 * 60_000L
        if (now - lastAttemptAt >= interval) reload()
    }

    fun refresh(force: Boolean = false) {
        // 已有刷新在跑：不并发第二个请求；但用户改过数据源（force）时记下来，等这轮结束再补一次
        if (refreshing) {
            if (force) pendingForceReload = true
            return
        }
        val now = System.currentTimeMillis()

        // 启动 / 回前台的自动同步正在进行：跟随它的结果，不并发第二次请求
        if (syncing) {
            refreshing = true
            scope.launch {
                while (syncing) kotlinx.coroutines.delay(80)
                refreshing = false
                // 用户刚改过数据源（force）→ 等自动同步结束再补抓一次，确保新源生效
                if (force) reload()
            }
            return
        }

        // 用户主动下拉 = 明确要看新数据：不再被「5 分钟防封」挡掉，
        // 只拦 8 秒内的连续下拉（手抖连点），提示稍后再试。
        if (!force && now - lastManualRefreshAt < MANUAL_REFRESH_GUARD_MS) {
            notice = RefreshNotice.TooSoon
            return
        }
        lastManualRefreshAt = now
        refreshing = true
        lastAttemptAt = now
        val seq = ++fetchSeq
        scope.launch {
            runCatching { SkyRepository.fetchLive(userSources, data) }
                .onSuccess { d ->
                    if (seq != fetchSeq) return@onSuccess
                    applyLive(d)
                    notice = when {
                        // 两个每日速报源都失败：即便界面沿用了上次数据，也要如实提示这次没刷到
                        d.report.date.isEmpty() || d.dailySourcesFailed() -> RefreshNotice.Failed
                        SkyRepository.isToday(d.report.date) -> RefreshNotice.Updated
                        else -> RefreshNotice.NotPublished
                    }
                }
                .onFailure {
                    if (seq == fetchSeq) {
                        applyFailure(it.message)
                        notice = RefreshNotice.Failed
                    }
                }
            loaded = true
            refreshing = false
            if (pendingForceReload) {
                pendingForceReload = false
                reload()
            }
        }
    }

    /** 刷新进行中用户又改了数据源：等当前这轮结束再补抓一次，确保新配置生效 */
    private var pendingForceReload = false

    /**
     * 今日速报未发布时的自动重试：每 30 分钟静默抓一次，直到拿到今日数据后自动空转。
     * 由 AppRoot 在前台常驻调用；只重试、不打扰（无胶囊提示）。
     */
    private var autoRetryStarted = false

    fun startAutoRetry() {
        if (autoRetryStarted) return
        autoRetryStarted = true
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(AUTO_RETRY_MS)
                if (refreshing || syncing) continue
                // 今日数据到手后不再重试；但若关键字段（大蜡 / 季节 / 先祖 / 公告）仍是空的，说明当时那个源失败了，继续每 30 分钟补一次
                val snapshot = data
                val missingKey = snapshot.report.date.isNotEmpty() &&
                    (snapshot.report.bigCandleMaps.isEmpty() || snapshot.season == null ||
                        snapshot.season.ancestors.isEmpty() || snapshot.announcements.isEmpty())
                // isFresh 按当前日期实时判断：App 开着跨过 0 点后自动变 false，会立刻补抓新的一天
                if (isFresh && !missingKey) continue
                val seq = ++fetchSeq
                runCatching { SkyRepository.fetchLive(userSources, data) }
                    .onSuccess { d ->
                        // 抓取期间若已发起更新的抓取（手动刷新/启动同步）或它们正在跑：丢弃这轮结果，避免旧快照覆盖新数据
                        if (seq != fetchSeq) return@onSuccess
                        if (!refreshing && !syncing && d.report.date.isNotEmpty()) {
                            applyLive(d)
                            lastAttemptAt = System.currentTimeMillis()
                        }
                    }
            }
        }
    }

    fun consumeNotice() {
        notice = RefreshNotice.None
    }

    fun markAnnouncementRead(title: String, publishedAt: String) {
        val idx = data.announcements.indexOfFirst { it.title == title && it.publishedAt == publishedAt }
        if (idx < 0) return
        val list = data.announcements.toMutableList()
        val item = list[idx]
        if (!item.seen) {
            list[idx] = item.copy(seen = true)
            putData(data.copy(announcements = list))
            unreadCount = list.count { !it.seen }
            persist()
        }
    }

    fun markAllAnnouncementsRead() {
        if (data.announcements.none { !it.seen }) return
        val list = data.announcements.map { if (it.seen) it else it.copy(seen = true) }
        putData(data.copy(announcements = list))
        unreadCount = 0
        persist()
    }

    fun togglePref(key: PrefKey) {
        val p = data.prefs
        val next = data.copy(
            prefs = when (key) {
                PrefKey.SHARD -> p.copy(shard = !p.shard)
                PrefKey.EVENT_START -> p.copy(eventStart = !p.eventStart)
                PrefKey.EVENT_END -> p.copy(eventEnd = !p.eventEnd)
                PrefKey.DAILY_REMINDERS -> p.copy(dailyReminders = !p.dailyReminders)
                PrefKey.TRAVELING_START -> p.copy(travelingStart = !p.travelingStart)
                PrefKey.TRAVELING_END -> p.copy(travelingEnd = !p.travelingEnd)
            }
        )
        putData(next)
        runCatching { Reminders.sync(appContext, next) }
        persist()
    }

    fun showDetail(d: Detail?) {
        detail = d
    }

    fun dismissAnnouncement(title: String) {
        dismissedAnnouncement = title
    }

    // ---------- 用户自定义数据源 ----------

    private fun loadUserSources(): List<UserSource> {
        val raw = localPrefs.getString("user_sources", null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url")
                if (url.isBlank()) return@mapNotNull null
                UserSource(
                    id = o.optString("id").ifEmpty { url },
                    name = o.optString("name").ifEmpty { "自定义源" },
                    url = url,
                    enabled = o.optBoolean("enabled", true)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun persistUserSources(list: List<UserSource>) {
        runCatching {
            val arr = org.json.JSONArray()
            list.forEach { u ->
                arr.put(org.json.JSONObject().put("id", u.id).put("name", u.name).put("url", u.url).put("enabled", u.enabled))
            }
            localPrefs.edit().putString("user_sources", arr.toString()).apply()
        }
    }

    fun addUserSource(name: String, url: String): Boolean {
        val cleanUrl = normalizeSourceUrl(url) ?: return false
        // 同址去重：归一后已存在则不再重复添加
        if (userSources.any { normalizeSourceUrl(it.url) == cleanUrl }) return false
        val item = UserSource(
            id = java.util.UUID.randomUUID().toString(),
            name = name.trim().ifEmpty { "自定义源" },
            url = cleanUrl,
            enabled = true
        )
        val next = userSources + item
        userSources = next
        persistUserSources(next)
        refresh(force = true)
        return true
    }

    /** 订阅地址归一：去首尾空白、去尾部斜杠；非法（非 http/https）返回 null */
    private fun normalizeSourceUrl(raw: String): String? {
        val u = raw.trim().trimEnd('/')
        if (!u.startsWith("http://") && !u.startsWith("https://")) return null
        return u
    }

    fun removeUserSource(id: String) {
        val next = userSources.filterNot { it.id == id }
        userSources = next
        persistUserSources(next)
        refresh(force = true)
    }

    fun toggleUserSource(id: String) {
        val next = userSources.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        userSources = next
        persistUserSources(next)
        refresh(force = true)
    }

    enum class PrefKey {
        SHARD, EVENT_START, EVENT_END, DAILY_REMINDERS, TRAVELING_START, TRAVELING_END
    }
}

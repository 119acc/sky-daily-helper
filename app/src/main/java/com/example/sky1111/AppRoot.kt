package com.example.sky1111

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.ui.components.FullWidthSheet
import com.example.sky1111.ui.components.GlassBottomBar
import com.example.sky1111.ui.components.NoticeCapsule
import com.example.sky1111.ui.components.RemoteImage
import com.example.sky1111.ui.components.SheetBodyCopyable
import com.example.sky1111.ui.components.SheetSourceRow
import com.example.sky1111.ui.components.TabDestination
import com.example.sky1111.ui.components.rememberReduceMotion
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun AppRoot() {
    val scope = rememberCoroutineScope()
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val state = remember(scope) { AppState(scope, appContext) }
    val reduce = rememberReduceMotion()

    // 回到前台时检查：跨天或距上次检索太久 → 自动静默重查（App 后台过夜后切回来不再是昨天数据）
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    state.setForeground(true)
                    state.onForeground()
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> state.setForeground(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 今日速报未发布时每 30 分钟自动重试，取到后自动空转（文档红线：重试直到成功）
    LaunchedEffect(Unit) { state.startAutoRetry() }

    LaunchedEffect(state.notice) {
        if (state.notice != RefreshNotice.None) {
            delay(1600)
            state.consumeNotice()
        }
    }

    // 根层 Box：Scaffold 负责页面与底栏；详情抽屉放在 Scaffold 之外，才能全屏贴底、盖住底栏
    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 10.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    GlassBottomBar(
                        current = state.currentTab,
                        unreadCount = state.unreadCount,
                        active = state.isForeground,
                        onSelect = { state.currentTab = it }
                    )
                }
            }
        ) { inner ->
            Box(modifier = Modifier.fillMaxSize().padding(inner)) {
                AnimatedContent(
                    targetState = state.currentTab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        if (reduce) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            // 按 Tab 顺序判断方向：左→右 前进时新页从右侧轻滑入，反向反之
                            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                            (fadeIn(tween(220, delayMillis = 60)) + slideInHorizontally(tween(280)) { dir * it / 9 }) togetherWith
                                (fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { -dir * it / 14 })
                        }
                    },
                    label = "tab"
                ) { tab ->
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        // 平板/折叠屏：内容列限宽居中，避免卡片被拉满、文字行长过长；手机宽度内不生效
                        Box(Modifier.widthIn(max = 560.dp).fillMaxHeight()) {
                            when (tab) {
                                TabDestination.Today -> com.example.sky1111.ui.today.TodayScreen(state)
                                TabDestination.Calendar -> com.example.sky1111.ui.calendar.CalendarScreen(state)
                                TabDestination.Events -> com.example.sky1111.ui.events.EventsScreen(state)
                                TabDestination.Notifications -> com.example.sky1111.ui.notifications.NotificationsScreen(state)
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = state.notice != RefreshNotice.None,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp),
                    enter = fadeIn() + slideInVertically { -it / 2 },
                    exit = fadeOut() + slideOutVertically { -it / 2 }
                ) {
                    NoticeCapsule(state.notice)
                }
            }
        }

        state.detail?.let { detail ->
            FullWidthSheet(onDismiss = { state.showDetail(null) }) {
                SheetContent(state = state, detail = detail)
            }
        }

        // 独立「检索源」页面（通知页顶部按钮打开，整页覆盖）
        if (state.showSources) {
            com.example.sky1111.ui.sources.SourcesScreen(state = state, onBack = { state.showSources = false })
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SheetContent(state: AppState, detail: AppState.Detail) {
    when (detail) {
        is AppState.Detail.Task -> {
            val task = state.data.report.tasks.firstOrNull { state.taskKey(it.name) == detail.key } ?: return
            SheetTitle(task.name)
            SheetMeta("所在地图：${task.map}")
            if (task.how.isNotBlank()) {
                SheetBodyCopyable(task.how)
            } else {
                SheetBody("这个任务没有更多文字说明：进入${task.map}，按任务描述完成即可，每日 06:00 刷新。")
            }
            task.guideImages.forEach { u ->
                RemoteImage(
                    url = u,
                    contentDescription = "任务攻略图",
                    targetWidthPx = 1000,
                    autoHeight = true,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                )
            }
            SheetSource(state.data.report.sourceName)
        }
        is AppState.Detail.Announcement -> {
            val a = state.data.announcements.firstOrNull {
                "${it.title}|${it.publishedAt}" == detail.key
            } ?: return
            SheetTitle(a.title)
            SheetMeta("${a.source} · 发布于 ${friendlyDateTime(a.publishedAt)}")
            SheetBody("作者：${a.author}")
            if (a.body.isNotBlank()) {
                SheetBodyCopyable(a.body)
            } else {
                SheetBody("本条公告已通过时效硬审核（官方作者 + 真实发布时间），按发布时间倒序展示。")
            }
            SheetSourceRow(a.source, a.sourceUrl)
        }
        is AppState.Detail.Schedule -> {
            val s = state.data.schedule.firstOrNull {
                "${it.title}|${it.startAt.take(10)}|${it.endAt.take(10)}" == detail.key
            } ?: return
            SheetTitle(s.title)
            SheetMeta("${friendlyDate(s.startAt)} — ${friendlyDate(s.endAt)}")
            if (s.description.isNotBlank()) SheetBodyCopyable(s.description)
            if (s.rewards.isNotEmpty()) {
                SheetBody("可兑换：" + s.rewards.joinToString("、") { r -> if (r.price.isBlank()) r.name else "${r.name}（${r.price}）" })
            }
            if (s.location.isNotBlank()) SheetBody("入口：${s.location}")
            SheetSourceRow(s.source, s.sourceUrl)
        }
        is AppState.Detail.Traveling -> {
            val sp = state.data.traveling.firstOrNull {
                "${it.ancestor}|${it.startAt.take(10)}|${it.endAt.take(10)}" == detail.key
            } ?: return
            SheetTitle(sp.ancestor.ifBlank { "复刻先祖（身份待公布）" })
            SheetMeta("${friendlyDateTime(sp.startAt)} — ${friendlyDateTime(sp.endAt)}")
            val info = buildList {
                if (sp.kind.isNotBlank()) add("复刻类型：${sp.kind}")
                if (sp.map.isNotBlank()) add("所在地图：${sp.map}")
                if (sp.season.isNotBlank()) add("来自季节：${sp.season}")
            }.joinToString("\n")
            if (info.isNotBlank()) SheetBody(info)
            if (sp.note.isNotBlank()) SheetBodyCopyable("官方预告：${sp.note}")
            if (sp.imageUrl.isNotBlank()) {
                RemoteImage(
                    url = sp.imageUrl,
                    contentDescription = "官方预告配图",
                    autoHeight = true,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                )
            }
            if (sp.items.isNotEmpty()) SheetBody("可兑换物品：" + sp.items.joinToString("、"))
            if (sp.items.isEmpty() && sp.ancestor.isBlank()) {
                SheetBody("官方通常周二中午预告、周四 06:00 到临；公布后这里会自动补全先祖身份与可兑换物品。")
            }
            SheetSourceRow(sp.source, "")
        }
    }
}

/** "2026-12-20" / "2026-12-20T10:00" → "2026年12月20日"；解析失败原样返回 */
private fun friendlyDate(iso: String): String = runCatching {
    val d = LocalDate.parse(iso.take(10))
    "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
}.getOrDefault(iso)

/** "2026-12-20T10:00:00+08:00" → "2026年12月20日 10:00" */
private fun friendlyDateTime(iso: String): String = runCatching {
    val d = LocalDate.parse(iso.take(10))
    val hm = if (iso.length >= 16 && iso.getOrNull(10) == 'T') " " + iso.substring(11, 16) else ""
    "${d.year}年${d.monthValue}月${d.dayOfMonth}日$hm"
}.getOrDefault(iso)

@Composable
private fun SheetTitle(text: String) = Text(
    text, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, lineHeight = 27.sp,
    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
)

@Composable
private fun SheetMeta(text: String) = Text(
    text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp)
)

@Composable
private fun SheetBody(text: String) = Text(
    text, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface,
    lineHeight = 24.sp, modifier = Modifier.padding(top = 14.dp),
    maxLines = 40, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
)

@Composable
private fun SheetSource(text: String) {
    if (text.isBlank()) return
    Text(
        text = "来源：$text",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = 16.sp,
        modifier = Modifier.padding(top = 18.dp)
    )
}

package com.example.sky1111.ui.today

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.AppState
import com.example.sky1111.data.DailyReminder
import com.example.sky1111.data.DailyTask
import com.example.sky1111.data.Report
import com.example.sky1111.data.SeasonInfo
import com.example.sky1111.data.ShardTime
import com.example.sky1111.data.ShardAlgorithm
import com.example.sky1111.data.ShardType
import com.example.sky1111.data.dayNumber
import com.example.sky1111.data.daysLeft
import com.example.sky1111.data.statusText
import com.example.sky1111.ui.components.EmptyStateCard
import com.example.sky1111.ui.components.LabelChip
import com.example.sky1111.ui.components.LoadingCard
import com.example.sky1111.ui.components.SectionCard
import com.example.sky1111.ui.components.SectionTitle
import com.example.sky1111.ui.components.SourceLine
import com.example.sky1111.ui.components.TopBar
import com.example.sky1111.ui.components.formatFetchedAt
import com.example.sky1111.ui.components.humanizeMinutes
import com.example.sky1111.ui.components.parseHm
import com.example.sky1111.ui.components.pressClickable
import com.example.sky1111.ui.components.rememberNow
import com.example.sky1111.ui.components.rememberReduceMotion
import com.example.sky1111.ui.components.rememberStaggerEntrance
import com.example.sky1111.ui.theme.ShardBlack
import com.example.sky1111.ui.theme.ShardNone
import com.example.sky1111.ui.theme.ShardRed
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * 今日页 —— 只回答「今天要做什么」：碎石结论、今日任务、季蜡/大蜡、今日提醒。
 * 季节、复刻先祖、活动日程归活动页；历史与翻月归日历页；公告与检索状态归通知页。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(state: AppState) {
    val reduce = rememberReduceMotion()

    val report = state.data.report
    val hasReport = report.date.isNotEmpty()
    val stale = hasReport && !state.isFresh
    val reportDate = runCatching { LocalDate.parse(report.date) }.getOrDefault(todayInShanghai())
    val weekday = reportDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINESE)

    val unreadAnn = state.data.announcements.firstOrNull { !it.seen && it.title != state.dismissedAnnouncement }

    val listState = rememberLazyListState()
    val context = LocalContext.current
    val enter = rememberStaggerEntrance(reduce)

    Column(modifier = Modifier.fillMaxSize().background(com.example.sky1111.ui.theme.pageBackgroundBrush())) {
        TopBar(
            updateTime = formatFetchedAt(report.fetchedAt),
            refreshing = state.refreshing || state.syncing,
            onRefresh = { state.refresh() },
            active = state.isForeground,
            trailing = {
                if (hasReport) {
                    IconButton(onClick = { shareReport(context, buildShareText(report, state.data)) }) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = "分享今日速报",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        )

        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { state.refresh() },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 过期状态标注①：页眉
                if (stale) {
                    item(key = "stale") { StaleBanner(reportDate = reportDate) }
                }

                // 头图卡：插画 + 日期 + 当前季节小标签（一行，不单独占卡片）
                item(key = "hero") {
                    HeroCard(
                        reportDate = reportDate,
                        weekday = weekday,
                        stale = stale,
                        empty = state.loaded && !hasReport,
                        season = state.data.season,
                        listState = listState,
                        active = state.isForeground,
                        modifier = Modifier.animateItem().then(enter(0))
                    )
                }

                if (unreadAnn != null) {
                    item(key = "ann") {
                        AnnouncementTicker(
                            title = unreadAnn.title,
                            active = state.isForeground,
                            onOpen = { state.currentTab = com.example.sky1111.ui.components.TabDestination.Notifications },
                            onClose = { state.dismissAnnouncement(unreadAnn.title) },
                            modifier = Modifier.animateItem().then(enter(1))
                        )
                    }
                }

                when {
                    !state.loaded -> item(key = "loading") { LoadingCard("正在检索今日数据…") }
                    !hasReport -> {
                        item(key = "empty") {
                            EmptyStateCard(
                                title = "今天没有检索到数据",
                                subtitle = "各数据源都没有取到今日速报。下拉刷新重试；每个源的成功/失败原因见「通知 › 检索状态」。"
                            )
                        }
                        item(key = "footer-empty") { FooterNote(stale = false, fetchedAt = "") }
                    }
                    else -> {
                        // ① 碎石
                        item(key = "shard") {
                            ShardConclusionCard(
                                type = report.shardType,
                                place = report.shardPlace,
                                placeGuessed = report.shardPlaceGuessed,
                                times = report.shardTimes,
                                stale = stale,
                                active = state.isForeground,
                                modifier = Modifier.animateItem().then(enter(2))
                            )
                        }

                        // ② 今日任务
                        item(key = "tasks") {
                            TasksCard(
                                tasks = report.tasks,
                                stale = stale,
                                reportDate = reportDate,
                                done = state.doneTasks,
                                onToggle = { state.toggleTaskDone(it) },
                                onOpen = { index ->
                                    val name = report.tasks.getOrNull(index)?.name ?: return@TasksCard
                                    state.showDetail(AppState.Detail.Task(state.taskKey(name)))
                                },
                                modifier = Modifier.animateItem().then(enter(3))
                            )
                        }

                        // ③ 蜡烛：季蜡 / 大蜡（九游每日文章）
                        item(key = "candles") {
                            Row(
                                modifier = Modifier.fillMaxWidth().animateItem().then(enter(4)),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CandleTile(
                                    label = "季节蜡烛",
                                    values = if (report.seasonCandleMap.isBlank()) emptyList() else listOf(report.seasonCandleMap),
                                    guessed = report.seasonMapGuessed,
                                    modifier = Modifier.weight(1f)
                                )
                                CandleTile(
                                    label = "大蜡烛",
                                    values = report.bigCandleMaps,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // ④ 今日提醒（老奶奶的餐桌等定时事件）
                        item(key = "reminders") {
                            ReminderCard(
                                reminders = report.reminders,
                                fallbackNotes = report.scheduleNotes,
                                modifier = Modifier.animateItem().then(enter(5))
                            )
                        }

                        // 来源行
                        item(key = "source") {
                            Column {
                                SourceLine(report.sourceName, report.fetchedAt, report.sourceUrl)
                                Spacer(Modifier.height(6.dp))
                            }
                        }

                        // 过期状态标注④：页脚
                        item(key = "footer") {
                            FooterNote(stale = stale, fetchedAt = report.fetchedAt)
                        }
                    }
                }

                item(key = "bottom") { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}

private fun todayInShanghai(): LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))

// ---------------- 头图卡 ----------------

@Composable
private fun HeroCard(
    reportDate: LocalDate,
    weekday: String,
    stale: Boolean,
    empty: Boolean,
    season: SeasonInfo?,
    listState: LazyListState,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val reduce = rememberReduceMotion()
    val shimmer = remember { Animatable(0f) }
    LaunchedEffect(reduce, reportDate) {
        if (!reduce) {
            shimmer.snapTo(0f)
            shimmer.animateTo(1f, tween(1700, easing = LinearEasing))
        }
    }
    // 滚动视差：头图向下轻微滞后（画布预先放大到 1.25 倍，留出移动余量）
    val parallax = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else 0f
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp)
            .shadow(if (reduce) 0.dp else 6.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.16f))
            .clip(shape)
    ) {
        HeaderArt(
            date = reportDate,
            reduceMotion = reduce,
            active = active,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (!reduce && parallax > 0f) {
                        scaleX = 1.25f
                        scaleY = 1.25f
                        translationY = parallax * 0.12f
                    }
                }
        )
        // 底部压暗，保证叠字可读
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.40f to Color.Black.copy(alpha = 0.10f),
                        0.72f to Color.Black.copy(alpha = 0.36f),
                        1f to Color.Black.copy(alpha = 0.80f)
                    )
                )
        )
        // 首次进入时一道柔光扫过（减少动效时不放）
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    val t = shimmer.value
                    if (t <= 0f || t >= 1f) return@drawBehind
                    val band = 96.dp.toPx()
                    val skew = 48.dp.toPx()
                    val left = -band + (size.width + band * 2) * t
                    val path = Path().apply {
                        moveTo(left, 0f)
                        lineTo(left + band, 0f)
                        lineTo(left + band - skew, size.height)
                        lineTo(left - skew, size.height)
                        close()
                    }
                    drawPath(
                        path,
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.20f), Color.Transparent),
                            startX = left - skew,
                            endX = left + band
                        )
                    )
                }
        )
        // 右上角状态小标签（不单独占卡片）
        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (stale) {
                HeroPill(text = "往日速报", bg = Color.Black.copy(alpha = 0.48f), color = Color.White)
            }
            if (season != null) {
                HeroPill(
                    text = "${season.name} · ${season.statusText(todayInShanghai())}",
                    bg = Color.Black.copy(alpha = 0.32f),
                    color = Color.White.copy(alpha = 0.92f)
                )
            }
        }
        // 左下角日期 + 副标题
        Column(modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${reportDate.monthValue}月${reportDate.dayOfMonth}日",
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.22f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(weekday, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    stale -> "今日速报尚未更新，显示的是已保存的速报"
                    empty -> "暂时没有检索到今日速报"
                    else -> "打开扫一眼，今天要做什么"
                },
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.88f)
            )
        }
    }
}

@Composable
private fun HeroPill(text: String, bg: Color, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color)
    }
}

@Composable
private fun StaleBanner(reportDate: LocalDate) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f))
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text(
            text = "今日速报尚未更新，显示 ${reportDate.monthValue}月${reportDate.dayOfMonth}日速报 · 下拉可重试",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun AnnouncementTicker(title: String, active: Boolean, onOpen: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(primary.copy(alpha = 0.10f))
            .border(1.dp, primary.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val breathe by rememberInfiniteTransition(label = "annPulse").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
            label = "annDot"
        )
        val reduceAnn = rememberReduceMotion()
        val dotAlpha = if (reduceAnn || !active) 1f else breathe
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(primary)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = dotAlpha))
                )
                Spacer(Modifier.width(4.dp))
                Text("新公告", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "关闭",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ---------------- 碎石结论卡 ----------------

private data class Session(val startText: String, val endText: String, val start: LocalTime, val end: LocalTime)

private fun toSessions(times: List<ShardTime>): List<Session> = times.mapNotNull { t ->
    val s = parseHm(t.start) ?: return@mapNotNull null
    val e = parseHm(t.end) ?: return@mapNotNull null
    Session(t.start, t.end, s, e)
}

@Composable
private fun ShardConclusionCard(
    type: ShardType,
    place: String,
    placeGuessed: Boolean,
    times: List<ShardTime>,
    stale: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    if (type == ShardType.NONE) {
        // 无碎石：压成一行，不占首屏（仍为主卡，保持首屏焦点一致）
        SectionCard(modifier = modifier, featured = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(ShardNone))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("今日无碎石", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        if (stale) "显示的是已保存的速报" else "安心跑图，不用专门等场次",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val color = if (type == ShardType.RED) ShardRed else ShardBlack
    val name = if (type == ShardType.RED) "红石" else "黑石"
    val now by rememberNow(30_000)
    val nowT = now.toLocalTime()
    val sessions = toSessions(times)

    val ongoingIdx = if (stale) -1 else sessions.indexOfFirst { !nowT.isBefore(it.start) && nowT.isBefore(it.end) }
    val nextIdx = if (stale) -1 else sessions.indexOfFirst { nowT.isBefore(it.start) }
    val statusText = when {
        stale -> "往日场次 · 今日场次待公布"
        ongoingIdx >= 0 -> "正在降落 · 剩 ${humanizeMinutes(Duration.between(nowT, sessions[ongoingIdx].end).toMinutes())}"
        nextIdx >= 0 -> "下一场 ${sessions[nextIdx].startText} 开始 · 还有 ${humanizeMinutes(Duration.between(nowT, sessions[nextIdx].start).toMinutes())}"
        else -> "今日场次已全部结束"
    }

    // 进行中时左侧色条呼吸；后台或减少动效时静止
    val pulse by rememberInfiniteTransition(label = "shardPulse").animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    val barAlpha = if (rememberReduceMotion() || !active) 1f else pulse

    SectionCard(modifier = modifier, featured = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 6.dp, height = 40.dp)
                    .graphicsLayer { alpha = if (ongoingIdx >= 0 && !stale) barAlpha else 1f }
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                val placeLabel = when {
                    place.isBlank() -> ""
                    placeGuessed -> " · $place（预测）"
                    else -> " · $place"
                }
                Text(
                    text = "今日$name$placeLabel",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = statusText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (ongoingIdx >= 0 && !stale) color else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sessions.forEachIndexed { idx, s ->
                val state = when {
                    stale || !nowT.isBefore(s.end) -> 3   // 已结束
                    idx == ongoingIdx -> 2                  // 进行中
                    idx == nextIdx -> 1                     // 下一场
                    else -> 0                               // 未开始
                }
                SessionChip(
                    text = "${s.startText}–${s.endText}",
                    state = state,
                    accent = color,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        // 进行中：一条随秒推进的进度条，一眼看出这场还剩多久
        if (ongoingIdx >= 0 && !stale) {
            val cur = sessions[ongoingIdx]
            val total = Duration.between(cur.start, cur.end).toMillis().coerceAtLeast(1L)
            val elapsed = Duration.between(cur.start, nowT).toMillis().coerceIn(0L, total)
            Spacer(Modifier.height(10.dp))
            com.example.sky1111.ui.components.ThinProgress(fraction = elapsed.toFloat() / total)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "共 ${sessions.size} 场 · 每场约 52 分钟" + if (stale) "" else " · 场次每周固定",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** state: 0 未开始 / 1 下一场 / 2 进行中 / 3 已结束 */
@Composable
private fun SessionChip(text: String, state: Int, accent: Color, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val bg = when (state) {
        2 -> accent
        1 -> primary.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val label = when (state) {
        2 -> "进行中"
        1 -> "下一场"
        3 -> "已结束"
        else -> "未开始"
    }
    val labelColor = when (state) {
        2 -> Color.White
        1 -> primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(vertical = 9.dp, horizontal = 4.dp)
            .alpha(if (state == 3) 0.5f else 1f),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (state == 2) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                fontSize = 11.sp,
                color = labelColor,
                fontWeight = if (state == 1 || state == 2) FontWeight.Bold else FontWeight.Normal
            )
        }
    }
}

// ---------------- 今日任务 ----------------

@Composable
private fun TasksCard(
    tasks: List<DailyTask>,
    stale: Boolean,
    reportDate: LocalDate,
    done: Set<Int>,
    onToggle: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val doneCount = tasks.indices.count { it in done }
    val primary = MaterialTheme.colorScheme.primary
    SectionCard(modifier = modifier) {
        SectionTitle(
            text = if (stale) "${reportDate.monthValue}月${reportDate.dayOfMonth}日任务" else "今日任务",
            trailingContent = {
                if (tasks.isNotEmpty()) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { doneCount.toFloat() / tasks.size },
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    when {
                        tasks.isEmpty() -> "暂无"
                        doneCount > 0 -> "已完成 $doneCount/${tasks.size}"
                        else -> "${tasks.size} 项"
                    },
                    fontSize = 12.sp,
                    color = if (doneCount > 0) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (doneCount > 0) FontWeight.Bold else FontWeight.Normal
                )
            }
        )
        Spacer(Modifier.height(12.dp))
        if (tasks.isEmpty()) {
            Text("暂无任务", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tasks.forEachIndexed { index, task ->
                    TaskRow(
                        index = index,
                        task = task,
                        done = index in done,
                        onToggle = { onToggle(index) },
                        onClick = { onOpen(index) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskRow(
    index: Int,
    task: DailyTask,
    done: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit
) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val reduce = rememberReduceMotion()
    val primary = MaterialTheme.colorScheme.primary
    val markBg by androidx.compose.animation.animateColorAsState(
        targetValue = if (done) primary else primary.copy(alpha = 0.16f),
        animationSpec = tween(if (reduce) 0 else 180),
        label = "taskMarkBg"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressClickable(onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 序号块兼作勾选：点一下切换「已完成」，不影响点整行看详情
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(markBg)
                .clickable {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    onToggle()
                },
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = "已完成",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text("${index + 1}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = primary)
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                task.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MapChip(task.map)
                if (task.how.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        task.how,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** 地图小标签：有具体地图用橙色，任意地图用中性色 */
@Composable
private fun MapChip(text: String) {
    val concrete = text.isNotBlank() && text != "任意地图"
    LabelChip(text.ifBlank { "任意地图" }, active = concrete)
}

// ---------------- 蜡烛 ----------------

@Composable
private fun CandleTile(label: String, values: List<String>, guessed: Boolean = false, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    val primary = MaterialTheme.colorScheme.primary
    val hasValue = values.isNotEmpty()
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        primary.copy(alpha = if (hasValue) 0.10f else 0.03f),
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .border(1.dp, primary.copy(alpha = if (hasValue) 0.28f else 0.12f), shape)
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.example.sky1111.ui.components.CandleMark(
                modifier = Modifier.size(16.dp),
                animate = hasValue
            )
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (guessed) {
                Spacer(Modifier.width(4.dp))
                Text("预测", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (!hasValue) {
            Text("暂无", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(
                text = values.joinToString(" · "),
                fontSize = if (values.size == 1) 22.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                color = primary,
                lineHeight = 27.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---------------- 今日提醒 ----------------

@Composable
private fun ReminderCard(
    reminders: List<DailyReminder>,
    fallbackNotes: List<String>,
    modifier: Modifier = Modifier
) {
    SectionCard(modifier = modifier, tonal = true) {
        SectionTitle(
            text = "今日提醒",
            trailing = when {
                reminders.isEmpty() && fallbackNotes.isEmpty() -> "暂无"
                reminders.isNotEmpty() -> "${reminders.size} 项"
                else -> "${fallbackNotes.size} 条"
            }
        )
        Spacer(Modifier.height(10.dp))
        if (reminders.isEmpty() && fallbackNotes.isEmpty()) {
            Text("暂无提醒", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            reminders.forEachIndexed { i, r ->
                ReminderBlock(r)
                if (i != reminders.lastIndex) Spacer(Modifier.height(16.dp))
            }
            fallbackNotes.forEach { note ->
                if (reminders.isNotEmpty()) Spacer(Modifier.height(8.dp))
                Text("· $note", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderBlock(r: DailyReminder) {
    val now by rememberNow(30_000)
    val nowT = now.toLocalTime()
    val primary = MaterialTheme.colorScheme.primary
    val parsed = r.times.mapNotNull { tm -> parseHm(tm)?.let { tm to it } }.sortedBy { it.second }
    val next = parsed.firstOrNull { nowT.isBefore(it.second) }
    val justStarted = parsed.lastOrNull { !nowT.isBefore(it.second) && Duration.between(it.second, nowT).toMinutes() < 20 }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            if (r.location.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                LabelChip(r.location, active = true)
            }
        }
        if (r.description.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(r.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                justStarted != null -> "已开始 · ${justStarted.first} 场，持续中"
                next != null -> "下一场 ${next.first} · 还有 ${humanizeMinutes(Duration.between(nowT, next.second).toMinutes())}"
                parsed.isNotEmpty() -> "今日场次已全部结束"
                else -> "暂无时间表"
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (next != null || justStarted != null) primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            parsed.forEach { (label, t) ->
                val isNext = next != null && label == next.first
                val past = nowT.isAfter(t) && !isNext
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isNext) primary else MaterialTheme.colorScheme.surface)
                        .alpha(if (past) 0.45f else 1f)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        label,
                        fontSize = 12.sp,
                        fontWeight = if (isNext) FontWeight.Bold else FontWeight.Normal,
                        color = if (isNext) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

// ---------------- 加载 / 空状态 / 页脚 ----------------

@Composable
private fun FooterNote(stale: Boolean, fetchedAt: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 过期状态标注④：页脚（与免责声明同时保留，不互相替代）
        if (stale) {
            Text(
                text = "今日速报尚未更新，显示的是已保存的速报 · 上次更新 ${formatFetchedAt(fetchedAt)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text = "非官方玩家工具，与 thatgamecompany / 网易无关",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ---------------- 分享今日速报 ----------------

/** 拼一段可直接发到群里的纯文本速报（只放今日真实内容，没有的项不写） */
private fun buildShareText(report: Report, data: com.example.sky1111.data.AppData): String {
    val d = runCatching { LocalDate.parse(report.date) }.getOrNull()
    val weekday = d?.dayOfWeek?.getDisplayName(TextStyle.SHORT, Locale.CHINESE).orEmpty()
    val today = ShardAlgorithm.today()
    val sb = StringBuilder()
    sb.append("【光遇每日速报】").append(report.date)
    if (weekday.isNotBlank()) sb.append(" ").append(weekday)
    sb.append("\n")

    when (report.shardType) {
        ShardType.NONE -> sb.append("碎石：今日无碎石\n")
        else -> {
            val name = if (report.shardType == ShardType.RED) "红石" else "黑石"
            val place = when {
                report.shardPlace.isBlank() -> ""
                report.shardPlaceGuessed -> " · ${report.shardPlace}（预测）"
                else -> " · ${report.shardPlace}"
            }
            val times = report.shardTimes.joinToString("、") { "${it.start}–${it.end}" }
            sb.append("碎石：").append(name).append(place)
            if (times.isNotBlank()) sb.append("（").append(times).append("）")
            sb.append("\n")
        }
    }
    if (report.tasks.isNotEmpty()) {
        sb.append("今日任务（${report.tasks.size}）：\n")
        report.tasks.forEachIndexed { i, t ->
            sb.append("${i + 1}. ").append(t.name)
            if (t.map.isNotBlank()) sb.append("（").append(t.map).append("）")
            sb.append("\n")
        }
    }
    if (report.seasonCandleMap.isNotBlank()) sb.append("季节蜡烛：").append(report.seasonCandleMap)
        .append(if (report.seasonMapGuessed) "（预测）" else "").append("\n")
    if (report.bigCandleMaps.isNotEmpty()) sb.append("大蜡烛：").append(report.bigCandleMaps.joinToString("、")).append("\n")
    report.reminders.forEach { r ->
        val times = r.times.take(2).joinToString(" ")
        sb.append("提醒：").append(r.title)
        if (times.isNotBlank()) sb.append(" ").append(times).append(if (r.times.size > 2) " 等" else "")
        sb.append("\n")
    }
    // 当前进行中的活动（与活动页同口径：起止日期覆盖今天）
    data.schedule.forEach { s ->
        val a = runCatching { LocalDate.parse(s.startAt.take(10)) }.getOrNull() ?: return@forEach
        val b = runCatching { LocalDate.parse(s.endAt.take(10)) }.getOrNull() ?: return@forEach
        if (!today.isBefore(a) && !today.isAfter(b)) {
            sb.append("活动：").append(s.title)
            sb.append("（").append(scheduleRange(s.startAt, s.endAt)).append("）\n")
        }
    }
    // 当前进行中的复刻
    data.traveling.forEach { sp ->
        val a = runCatching { LocalDate.parse(sp.startAt.take(10)) }.getOrNull() ?: return@forEach
        val b = runCatching { LocalDate.parse(sp.endAt.take(10)) }.getOrNull() ?: return@forEach
        if (!today.isBefore(a) && !today.isAfter(b)) {
            sb.append("复刻：").append(sp.ancestor.ifBlank { "先祖身份待公布" })
            sb.append("（").append(sp.startAt.take(10).replace('-', '.')).append(" – ")
            sb.append(sp.endAt.take(10).replace('-', '.')).append("）\n")
        }
    }
    data.season?.let { s ->
        val a = runCatching { LocalDate.parse(s.startDate) }.getOrNull() ?: return@let
        val b = runCatching { LocalDate.parse(s.endDate) }.getOrNull() ?: return@let
        if (!today.isBefore(a) && !today.isAfter(b)) {
            sb.append("季节：").append(s.name)
            sb.append("（第 ").append(s.dayNumber(today)).append(" 天 / 剩 ").append(s.daysLeft(today)).append(" 天）\n")
        }
    }
    if (report.sourceName.isNotBlank()) sb.append("数据：").append(report.sourceName).append("\n")
    sb.append("— 来自「光遇每日小助手」（非官方玩家工具）")
    return sb.toString()
}

/** 活动起止日期简式："2026.12.22 – 2026.12.28"；解析失败原样取前 10 位 */
private fun scheduleRange(startAt: String, endAt: String): String {
    fun f(s: String): String {
        val p = runCatching { LocalDate.parse(s.take(10)) }.getOrNull() ?: return s.take(10)
        return "${p.year}.${p.monthValue.toString().padStart(2, '0')}.${p.dayOfMonth.toString().padStart(2, '0')}"
    }
    return "${f(startAt)} – ${f(endAt)}"
}

private fun shareReport(context: Context, text: String) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, "光遇每日速报")
        }
        context.startActivity(Intent.createChooser(send, "分享今日速报"))
    }
}

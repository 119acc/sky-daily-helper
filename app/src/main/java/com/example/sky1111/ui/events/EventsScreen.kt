package com.example.sky1111.ui.events

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.AppState
import com.example.sky1111.data.ScheduleItem
import com.example.sky1111.data.SeasonAncestor
import com.example.sky1111.data.SeasonInfo
import com.example.sky1111.data.SeasonPhase
import com.example.sky1111.data.TravelingSpirit
import com.example.sky1111.data.dayNumber
import com.example.sky1111.data.phaseOn
import com.example.sky1111.data.progress
import com.example.sky1111.data.rangeText
import com.example.sky1111.data.statusText
import com.example.sky1111.data.totalDays
import com.example.sky1111.ui.components.SectionCard
import com.example.sky1111.ui.components.SectionTitle
import com.example.sky1111.ui.components.RemoteImage
import com.example.sky1111.ui.components.ThinProgress
import com.example.sky1111.ui.components.TopBar
import com.example.sky1111.ui.components.pressClickable
import com.example.sky1111.ui.components.rememberNow
import com.example.sky1111.ui.components.rememberReduceMotion
import com.example.sky1111.ui.theme.CandleOrange
import com.example.sky1111.ui.theme.CandleOrangeDim
import com.example.sky1111.ui.theme.pageBackgroundBrush
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 活动页 —— 只做「日程」：当前季节（进度 / 先祖）、复刻先祖、活动。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(state: AppState) {
    // 每 30 秒走一次表：复刻倒计时、活动剩余天数、跨天后自动重算（不重抓网络）
    val now by rememberNow(30_000)
    val today = now.toLocalDate()
    val season = state.data.season
    val items = state.data.schedule
    fun parse(s: String) = runCatching { LocalDate.parse(s) }.getOrDefault(LocalDate.MAX)
    val ongoing = items.filter { !parse(it.startAt).isAfter(today) && !parse(it.endAt).isBefore(today) }
    val upcoming = items.filter { parse(it.startAt).isAfter(today) }.sortedBy { it.startAt }
    // 已结束：只保留 30 天内的，更早的历史活动不再占用活动页
    val endedCutoff = today.minusDays(30)
    val ended = items.filter { parse(it.endAt).isBefore(today) && !parse(it.endAt).isBefore(endedCutoff) }
        .sortedByDescending { it.endAt }
    var endedExpanded by remember { mutableStateOf(false) }
    var spiritHistoryExpanded by remember { mutableStateOf(false) }

    // 复刻先祖：进行中 / 即将到来 / 往期
    val nowLdt = now
    val spirits = state.data.traveling.mapNotNull { sp ->
        val s = runCatching { java.time.LocalDateTime.parse(sp.startAt) }.getOrNull() ?: return@mapNotNull null
        val e = runCatching { java.time.LocalDateTime.parse(sp.endAt) }.getOrNull() ?: return@mapNotNull null
        Triple(sp, s, e)
    }
    val ongoingSp = spirits.filter { !nowLdt.isBefore(it.second) && nowLdt.isBefore(it.third) }
    val upcomingSp = spirits.filter { nowLdt.isBefore(it.second) }.sortedBy { it.second }
    val pastSp = spirits.filter { !nowLdt.isBefore(it.third) }.sortedByDescending { it.third }.take(10)

    val reduce = rememberReduceMotion()
    val enter = com.example.sky1111.ui.components.rememberStaggerEntrance(reduce)

    Column(modifier = Modifier.fillMaxSize().background(pageBackgroundBrush())) {
        TopBar(
            updateTime = state.data.search.lastAt.take(16).replace('T', ' '),
            refreshing = state.refreshing || state.syncing,
            onRefresh = { state.refresh() }
        )
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { state.refresh() },
            modifier = Modifier.fillMaxSize()
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .then(enter(0))
        ) {
            // ---- 当前季节（BWIKI：档期 / 进度 / 先祖） ----
            if (season != null) {
                SeasonHero(season, today)
                Spacer(Modifier.height(20.dp))
            }

            // ---- 复刻先祖（始终显示区块，没数据也说明原因，避免用户以为功能不存在）----
            run {
                SectionTitle(
                    text = "复刻先祖",
                    trailing = when {
                        ongoingSp.isNotEmpty() -> "进行中 ${ongoingSp.size} 期"
                        upcomingSp.isNotEmpty() -> "即将到来 ${upcomingSp.size} 期"
                        spirits.isNotEmpty() -> "当前无复刻"
                        else -> "暂无排期"
                    }
                )
                Spacer(Modifier.height(10.dp))
                if (ongoingSp.isEmpty() && upcomingSp.isEmpty()) {
                    SectionCard(tonal = true) {
                        Text(
                            if (spirits.isEmpty()) "暂无复刻排期" else "当前没有复刻先祖",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (spirits.isEmpty()) {
                                "这次没取到复刻数据，或当前确实没有可显示的复刻。数据源恢复后会自动出现；官方一般周二中午预告、周四 06:00 到临。"
                            } else {
                                "官方一般周二中午预告、周四 06:00 到临；公布后这里会自动出现。"
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                (ongoingSp + upcomingSp).forEach { (sp, s, e) ->
                    SpiritCard(
                        sp = sp,
                        start = s,
                        end = e,
                        ongoing = !nowLdt.isBefore(s) && nowLdt.isBefore(e),
                        now = nowLdt,
                        onClick = { state.showDetail(AppState.Detail.Traveling(state.data.traveling.indexOf(sp))) }
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (pastSp.isNotEmpty()) {
                    CollapseHeader(
                        text = "往期复刻（最近 ${pastSp.size} 期）",
                        expanded = spiritHistoryExpanded,
                        onToggle = { spiritHistoryExpanded = !spiritHistoryExpanded }
                    )
                    AnimatedVisibility(
                        visible = spiritHistoryExpanded,
                        enter = expandVertically(tween(240)) + fadeIn(tween(200)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
                    ) {
                        SectionCard {
                            pastSp.forEachIndexed { i, (sp, _, _) ->
                                SpiritPastRow(sp)
                                if (i != pastSp.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                        modifier = Modifier.padding(vertical = 9.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }

            // ---- 活动 ----
            if (ongoing.isNotEmpty() || upcoming.isNotEmpty()) {
                SectionTitle(
                    text = "活动",
                    trailing = listOfNotNull(
                        if (ongoing.isNotEmpty()) "进行中 ${ongoing.size}" else null,
                        if (upcoming.isNotEmpty()) "即将到来 ${upcoming.size}" else null
                    ).joinToString(" · ")
                )
                Spacer(Modifier.height(10.dp))
                ongoing.forEach { EventCard(it, today, state) }
                upcoming.forEach { EventCard(it, today, state) }
                Spacer(Modifier.height(6.dp))
            }
            if (ended.isNotEmpty()) {
                CollapseHeader(
                    text = "已结束活动（${ended.size}）",
                    expanded = endedExpanded,
                    onToggle = { endedExpanded = !endedExpanded }
                )
                AnimatedVisibility(
                    visible = endedExpanded,
                    enter = expandVertically(tween(240)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
                ) {
                    Column {
                        ended.forEach { EventCard(it, today, state) }
                    }
                }
            }

            if (items.isEmpty() && season == null) {
                Spacer(Modifier.height(8.dp))
                SectionCard(tonal = true) {
                    Text("暂无活动与季节信息", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "没有从公告中解析到活动日程，也没有取到季节档期。下拉刷新重试，或稍后再看。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp
                    )
                }
            }
            Spacer(Modifier.height(80.dp))
        }
        }
    }
}

@Composable
private fun CollapseHeader(text: String, expanded: Boolean, onToggle: () -> Unit) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "chevron")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 10.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp).rotate(rotation)
        )
    }
}

// ---------------- 当前季节 ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeasonHero(s: SeasonInfo, today: LocalDate) {
    val phase = s.phaseOn(today)
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        CandleOrange.copy(alpha = if (dark) 0.22f else 0.18f),
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .border(1.dp, CandleOrange.copy(alpha = 0.30f), shape)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (phase == SeasonPhase.UPCOMING) "下个季节" else "当前季节",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = CandleOrange
                )
                Spacer(Modifier.height(3.dp))
                Text(s.name, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                if (s.slogan.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(s.slogan, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (phase == SeasonPhase.ONGOING) CandleOrange else MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    s.statusText(today),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (phase == SeasonPhase.ONGOING) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        ThinProgress(fraction = s.progress(today))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when (phase) {
                    SeasonPhase.ONGOING -> "第 ${s.dayNumber(today)} 天 / 共 ${s.totalDays()} 天"
                    SeasonPhase.UPCOMING -> "${s.rangeText()} 开启"
                    SeasonPhase.ENDED -> "${s.rangeText()} 已结束"
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (phase == SeasonPhase.ONGOING) {
                Spacer(Modifier.weight(1f))
                Text(s.rangeText(), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (s.mapName.isNotBlank()) SeasonChip("新地图 ${s.mapName}", active = true)
            if (s.taskCount > 0) SeasonChip("${s.taskCount} 个季节任务", active = false)
            if (s.ancestorCount > 0) SeasonChip("${s.ancestorCount} 位先祖", active = false)
            if (s.prevSeason.isNotBlank()) SeasonChip("上一季 ${s.prevSeason}", active = false)
        }
        if (s.ancestors.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("季节先祖", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                Text("可兑换物品 · 季卡专属", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.ancestors.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { a ->
                            AncestorTile(a, Modifier.weight(1f))
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("来源：${s.source}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SeasonChip(text: String, active: Boolean) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (active) CandleOrange.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface)
            .border(1.dp, if (active) CandleOrange.copy(alpha = 0.30f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), shape)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            color = if (active) CandleOrange else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AncestorTile(a: SeasonAncestor, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), shape)
            .padding(horizontal = 11.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (a.avatarUrl.isNotBlank()) {
                RemoteImage(
                    url = a.avatarUrl,
                    contentDescription = a.name,
                    targetWidthPx = 120,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CandleOrange.copy(alpha = 0.10f))
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                a.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (a.map.isNotBlank()) {
                Text(a.map, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = CandleOrange)
            }
        }
        if (a.items.isNotEmpty()) {
            Spacer(Modifier.height(5.dp))
            Text(
                "可换 ${a.items.joinToString("、")}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
        if (a.passItems.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                "季卡 ${a.passItems.joinToString("、")}",
                fontSize = 11.sp,
                color = CandleOrangeDim,
                lineHeight = 16.sp
            )
        }
    }
}

// ---------------- 复刻先祖 ----------------

@Composable
private fun SpiritCard(
    sp: TravelingSpirit,
    start: java.time.LocalDateTime,
    end: java.time.LocalDateTime,
    ongoing: Boolean,
    now: java.time.LocalDateTime,
    onClick: () -> Unit
) {
    SectionCard(tonal = !ongoing, featured = ongoing, modifier = Modifier.pressClickable(onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CandleOrange.copy(alpha = if (ongoing) 0.22f else 0.12f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    if (ongoing) "复刻中" else "即将复刻",
                    fontSize = 10.sp,
                    color = CandleOrange,
                    fontWeight = FontWeight.Bold
                )
            }
            if (sp.kind.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                val special = sp.kind.contains("集体")
                val kShape = RoundedCornerShape(6.dp)
                Box(
                    modifier = Modifier
                        .clip(kShape)
                        .background(if (special) CandleOrange.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            1.dp,
                            if (special) CandleOrange.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                            kShape
                        )
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        sp.kind,
                        fontSize = 10.sp,
                        fontWeight = if (special) FontWeight.Bold else FontWeight.Medium,
                        color = if (special) CandleOrange else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                sp.ancestor.ifBlank { "先祖身份待公布" },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (sp.map.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CandleOrange.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(sp.map, fontSize = 10.sp, color = CandleOrange, fontWeight = FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "${rangeText(sp.startAt)} — ${rangeText(sp.endAt)}" + if (sp.season.isNotBlank()) " · ${sp.season}" else "",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (sp.note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "官方预告：${sp.note}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (sp.imageUrl.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            RemoteImage(
                url = sp.imageUrl,
                contentDescription = "官方预告配图",
                autoHeight = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (ongoing) "正在进行 · 剩 ${spiritSpan(now, end)}" else "还有 ${spiritSpan(now, start)} 到临",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = CandleOrange
        )
        if (ongoing) {
            val total = java.time.Duration.between(start, end).toMillis().coerceAtLeast(1L)
            val elapsedMs = java.time.Duration.between(start, now).toMillis().coerceIn(0L, total)
            Spacer(Modifier.height(8.dp))
            ThinProgress(fraction = elapsedMs.toFloat() / total)
        }
        if (sp.items.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("复刻物品", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sp.items.forEach { item ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(item, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("来源：${sp.source}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SpiritPastRow(sp: TravelingSpirit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                sp.ancestor.ifBlank { "待公布" },
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${sp.startAt.take(10).replace('-', '.')} – ${sp.endAt.take(10).replace('-', '.')}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            listOfNotNull(
                if (sp.kind.isNotBlank()) sp.kind else null,
                if (sp.map.isNotBlank()) sp.map else null,
                if (sp.season.isNotBlank()) sp.season else null,
                if (sp.items.isNotEmpty()) sp.items.joinToString("、") else null
            ).filterNotNull().joinToString(" · ").ifBlank { "—" },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 16.sp
        )
    }
}

// ---------------- 活动 ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventCard(item: ScheduleItem, today: LocalDate, state: AppState) {
    val index = state.data.schedule.indexOf(item)
    val startDate = runCatching { LocalDate.parse(item.startAt) }.getOrNull()
    val endDate = runCatching { LocalDate.parse(item.endAt) }.getOrNull()
    val remaining = endDate?.let { ChronoUnit.DAYS.between(today, it).toInt() } ?: -1
    val started = startDate?.let { !it.isAfter(today) } ?: false
    val active = started && remaining >= 0
    SectionCard(
        featured = active,
        tonal = !active,
        modifier = Modifier.pressClickable { state.showDetail(AppState.Detail.Schedule(index)) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CandleOrange.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("活动", fontSize = 10.sp, color = CandleOrange, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                item.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (started && remaining >= 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CandleOrange.copy(alpha = 0.12f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        if (remaining == 0) "今天结束" else "剩 $remaining 天",
                        fontSize = 10.sp,
                        color = CandleOrange,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${shortDay(item.startAt)} — ${shortDay(item.endAt)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (startDate != null && endDate != null) {
                val totalDays = ChronoUnit.DAYS.between(startDate, endDate).toInt()
                if (totalDays > 0) {
                    val elapsed = ChronoUnit.DAYS.between(startDate, today).toInt().coerceIn(0, totalDays)
                    Spacer(Modifier.weight(1f))
                    Text("已过 $elapsed / $totalDays 天", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (startDate != null && endDate != null) {
            val totalDays = ChronoUnit.DAYS.between(startDate, endDate).toInt()
            if (totalDays > 0) {
                val elapsed = ChronoUnit.DAYS.between(startDate, today).toInt().coerceIn(0, totalDays)
                Spacer(Modifier.height(7.dp))
                ThinProgress(fraction = elapsed.toFloat() / totalDays)
            }
        }

        // 公告原文条目：玩法说明 / 内购（活动时间已由区间展示，不重复）
        val lines = item.description.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            lines.take(3).forEachIndexed { i, raw ->
                val line = raw.replace(Regex("^\\d+、"), "").trimEnd('；', ';')
                Text(
                    text = "· $line",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (i != lines.take(3).lastIndex) Spacer(Modifier.height(4.dp))
            }
        }

        if (item.rewards.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("可兑换", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item.rewards.forEach { r ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(r.name, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        if (item.location.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("入口：${item.location}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun shortDay(iso: String): String =
    runCatching {
        val d = LocalDate.parse(iso)
        "${d.monthValue}月${d.dayOfMonth}日"
    }.getOrDefault(iso)

private fun rangeText(iso: String): String =
    runCatching {
        val dt = java.time.LocalDateTime.parse(iso)
        "${dt.monthValue}月${dt.dayOfMonth}日 ${"%02d:%02d".format(dt.hour, dt.minute)}"
    }.getOrDefault(iso)

private fun spiritSpan(now: java.time.LocalDateTime, target: java.time.LocalDateTime): String {
    val mins = java.time.Duration.between(now, target).toMinutes().coerceAtLeast(0)
    val days = mins / (60 * 24)
    val hours = (mins % (60 * 24)) / 60
    return if (days > 0) "$days 天 $hours 小时" else "$hours 小时 ${mins % 60} 分"
}

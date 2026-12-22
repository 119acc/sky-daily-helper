package com.example.sky1111.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.example.sky1111.ui.components.pressClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.AppState
import com.example.sky1111.data.AppData
import com.example.sky1111.data.BoundaryKind
import com.example.sky1111.data.DayDigest
import com.example.sky1111.data.SeasonInfo
import com.example.sky1111.data.ShardType
import com.example.sky1111.data.digestFor
import com.example.sky1111.ui.components.EmptyStateCard
import com.example.sky1111.ui.components.LabelChip
import com.example.sky1111.ui.components.formatFetchedAt
import com.example.sky1111.ui.components.FullWidthSheet
import com.example.sky1111.ui.components.SectionCard
import com.example.sky1111.ui.components.SectionTitle
import com.example.sky1111.ui.components.TabDestination
import com.example.sky1111.ui.components.ToggleSwitch
import com.example.sky1111.ui.components.TopBar
import com.example.sky1111.ui.components.rememberReduceMotion
import com.example.sky1111.ui.theme.CandleOrangeDim
import com.example.sky1111.ui.theme.ShardBlack
import com.example.sky1111.ui.theme.ShardNone
import com.example.sky1111.ui.theme.ShardRed
import com.example.sky1111.ui.theme.pageBackgroundBrush
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/**
 * 日历页 —— 只做「看日子」：月历一屏看清哪天红/黑石、哪天活动/复刻起止；点任意一天看当日详情。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(state: AppState) {
    val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selectedDate by remember { mutableStateOf(today) }
    var showFilter by remember { mutableStateOf(false) }
    var layers by remember { mutableStateOf(FilterLayers()) }
    var suppressClick by remember { mutableStateOf(false) }
    val swipeScope = rememberCoroutineScope()

    // 下拉刷新（与其他页一致的官方手势组件）
    val reduce = rememberReduceMotion()
    val primary = MaterialTheme.colorScheme.primary
    val enter = com.example.sky1111.ui.components.rememberStaggerEntrance(reduce)

    val scroll = rememberScrollState()

    // 按本月实际需要 4~6 行（周一起始，前后补邻月日期），不硬凑 6 行，避免月尾挂一整行空白周
    val gridDates = remember(month) {
        val first = month.atDay(1)
        val offset = (first.dayOfWeek.value + 6) % 7 // 周一 = 0
        val cells = ((offset + month.lengthOfMonth() + 6) / 7) * 7
        val start = first.minusDays(offset.toLong())
        (0 until cells).map { start.plusDays(it.toLong()) }
    }
    val digests = remember(gridDates, state.data, today) {
        gridDates.associateWith { digestFor(it, state.data, today) }
    }
    val monthDigests = remember(month, digests) {
        digests.filterKeys { YearMonth.from(it) == month }.values
    }
    val redDays = monthDigests.count { it.shardType == ShardType.RED }
    val blackDays = monthDigests.count { it.shardType == ShardType.BLACK }
    val eventMarks = monthDigests.count {
        it.eventKind == BoundaryKind.START || it.eventKind == BoundaryKind.END ||
            it.spiritKind == BoundaryKind.START || it.spiritKind == BoundaryKind.END ||
            it.seasonKind == BoundaryKind.START || it.seasonKind == BoundaryKind.END
    }

    fun goMonth(newMonth: YearMonth) {
        month = newMonth
        // 选中日跟着月份走：本月有今天选今天，否则选 1 号，详情卡不显示「别的月」的日子
        if (YearMonth.from(selectedDate) != newMonth) {
            selectedDate = if (YearMonth.from(today) == newMonth) today else newMonth.atDay(1)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(pageBackgroundBrush())) {
        TopBar(
            updateTime = formatFetchedAt(state.data.search.lastAt),
            refreshing = state.refreshing || state.syncing,
            onRefresh = { state.refresh() },
            active = state.isForeground,
            trailing = {
                IconButton(onClick = { showFilter = true }) {
                    Icon(Icons.Filled.FilterList, contentDescription = "筛选", tint = primary)
                }
            }
        )

        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { state.refresh() },
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp)
                    .then(enter(0))
            ) {
                // ① 月历
                SectionCard {
                    MonthHeader(
                        month = month,
                        onPrev = { goMonth(month.minusMonths(1)) },
                        onNext = { goMonth(month.plusMonths(1)) },
                        onToday = { goMonth(YearMonth.from(today)); selectedDate = today }
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                            Text(
                                it,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    MonthGrid(
                        dates = gridDates,
                        month = month,
                        today = today,
                        selected = selectedDate,
                        layers = layers,
                        digests = digests,
                        onSelect = { date ->
                            if (!suppressClick) {
                                if (YearMonth.from(date) != month) goMonth(YearMonth.from(date))
                                selectedDate = date
                            }
                        },
                        onMonthSwipe = { delta ->
                            goMonth(if (delta > 0) month.plusMonths(1) else month.minusMonths(1))
                            suppressClick = true
                        },
                        onSwipeEnd = {
                            // 翻月后 250ms 抑制点击，防翻月手势收尾误触当天格
                            swipeScope.launch {
                                delay(250)
                                suppressClick = false
                            }
                        }
                    )
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatPill(ShardRed, "红石 $redDays 天", muted = redDays == 0)
                        StatPill(shardInk(ShardType.BLACK), "黑石 $blackDays 天", muted = blackDays == 0)
                        if (eventMarks > 0) StatPill(primary, "活动/复刻起止 $eventMarks 天", muted = false)
                    }
                }
                Spacer(Modifier.height(12.dp))

                // ② 选中日看点：点哪天就紧贴月历显示哪天，只讲这一天本身（碎石 + 日程）
                // 换日期时卡片内容淡入并轻微放大，点击有回应
                AnimatedContent(
                    targetState = selectedDate,
                    transitionSpec = {
                        (fadeIn(tween(200)) + androidx.compose.animation.scaleIn(tween(220), initialScale = 0.985f)) togetherWith
                            fadeOut(tween(110))
                    },
                    label = "dayDetail"
                ) { date ->
                    DayDetailCard(
                        digest = remember(date, state.data, today) { digestFor(date, state.data, today) },
                        today = today,
                        season = state.data.season,
                        onGoToday = { state.currentTab = TabDestination.Today }
                    )
                }
                Spacer(Modifier.height(12.dp))

                // ③ 本月日程：活动 / 复刻 / 季节 按时间排成日程清单，点一项跳回月历对应日期
                MonthScheduleCard(
                    month = month,
                    data = state.data,
                    today = today,
                    onPickDate = { date ->
                        if (YearMonth.from(date) == month) selectedDate = date
                        swipeScope.launch { scroll.animateScrollTo(0) }
                    }
                )
                Spacer(Modifier.height(80.dp))
            }
        }
    }

    if (showFilter) {
        FullWidthSheet(onDismiss = { showFilter = false }) {
            SectionTitle(text = "日历显示内容")
            Spacer(Modifier.height(12.dp))
            FilterRow("碎石标记（预测 / 实报）", layers.shard) { layers = layers.copy(shard = it) }
            FilterRow("活动起止橙点", layers.event) { layers = layers.copy(event = it) }
            FilterRow("复刻起止橙点", layers.spirit) { layers = layers.copy(spirit = it) }
            FilterRow("季节起止橙点", layers.season) { layers = layers.copy(season = it) }
            Spacer(Modifier.height(6.dp))
            Text(
                "实心小标 = 速报实报（今天与历史）；空心小标 = 规则预测（未来日，地点与场次当日公布）。橙点：只在对应项目的开始、结束日出现；选中某天可在上方看到完整看点。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
    }
}

private data class FilterLayers(
    val shard: Boolean = true,
    val event: Boolean = true,
    val spirit: Boolean = true,
    val season: Boolean = true
)

@Composable
private fun FilterRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        ToggleSwitch(checked = checked, onChange = { onChange(it) })
    }
}

// ---------------- 月历 ----------------

@Composable
private fun MonthHeader(month: YearMonth, onPrev: () -> Unit, onNext: () -> Unit, onToday: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "${month.monthValue}月",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "${month.year}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "左右滑动翻月",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        CircleIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月", onPrev)
        Spacer(Modifier.width(6.dp))
        CircleIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月", onNext)
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onToday),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(50))
                    .background(primary)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("今天", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CircleIconButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    // 外层 48dp 触摸热区，内层圆形视觉保持 32dp
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = desc, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun shardInk(type: ShardType): Color {
    val dark = isSystemInDarkTheme()
    return when (type) {
        ShardType.RED -> ShardRed
        ShardType.BLACK -> if (dark) Color(0xFFB4B4BA) else ShardBlack
        ShardType.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/** 红/黑 小标的底色与字色（暗色模式下黑石用中灰底，避免黑底看不见） */
@Composable
private fun shardBadgeColors(type: ShardType): Pair<Color, Color> {
    val dark = isSystemInDarkTheme()
    return when (type) {
        ShardType.RED -> ShardRed to Color.White
        ShardType.BLACK -> if (dark) Color(0xFF5C5C64) to Color(0xFFF2F2F5) else ShardBlack to Color.White
        ShardType.NONE -> Color.Transparent to Color.Transparent
    }
}

@Composable
private fun MonthGrid(
    dates: List<LocalDate>,
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    layers: FilterLayers,
    digests: Map<LocalDate, DayDigest>,
    onSelect: (LocalDate) -> Unit,
    onMonthSwipe: (Int) -> Unit,
    onSwipeEnd: () -> Unit
) {
    Column(modifier = Modifier
        .fillMaxWidth()
        .pointerInput(month) {
            var totalX = 0f
            // 只识别横向手势：detectHorizontalDragGestures 在纵向滑动时不会进入拖拽，
            // 从根上消除与外层 verticalScroll 的竞争，不再需要纵向位移比例判定。
            detectHorizontalDragGestures(
                onDragStart = { totalX = 0f },
                onHorizontalDrag = { change, dragAmount ->
                    totalX += dragAmount
                    change.consume()
                },
                onDragEnd = {
                    // 横向位移 ≥110px 才翻月，避免轻点误触
                    if (abs(totalX) >= 110f) {
                        onMonthSwipe(if (totalX < 0) 1 else -1)
                    }
                    onSwipeEnd()
                }
            )
        }
    ) {
        dates.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    val inMonth = YearMonth.from(date) == month
                    DayCell(
                        date = date,
                        today = today,
                        selected = date == selected,
                        inMonth = inMonth,
                        layers = layers,
                        digest = digests[date],
                        onClick = { onSelect(date) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    today: LocalDate,
    selected: Boolean,
    inMonth: Boolean,
    layers: FilterLayers,
    digest: DayDigest?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isToday = date == today
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val primary = MaterialTheme.colorScheme.primary
    val shardType = if (inMonth && layers.shard) digest?.shardType ?: ShardType.NONE else ShardType.NONE
    val isBoundary = { k: BoundaryKind? -> k == BoundaryKind.START || k == BoundaryKind.END }
    val eventDot = inMonth && layers.event && isBoundary(digest?.eventKind)
    val spiritDot = inMonth && layers.spirit && isBoundary(digest?.spiritKind)
    val seasonDot = inMonth && layers.season && isBoundary(digest?.seasonKind)
    val shape = RoundedCornerShape(14.dp)
    val dayDesc = buildList {
        add("${date.monthValue}月${date.dayOfMonth}日")
        if (isToday) add("今天")
        if (selected) add("已选中")
        if (digest?.shardPrediction == true) add("预测")
    }.joinToString("，")
    Box(modifier = modifier.height(54.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 2.dp)
                .clip(shape)
                .background(if (selected) primary.copy(alpha = 0.13f) else Color.Transparent)
                .then(if (selected) Modifier.border(1.5.dp, primary.copy(alpha = 0.65f), shape) else Modifier)
                .semantics { contentDescription = dayDesc }
                .clickable {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (isToday) {
                Box(
                    modifier = Modifier.size(24.dp).clip(CircleShape).background(primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${date.dayOfMonth}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            } else {
                Text(
                    "${date.dayOfMonth}",
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (inMonth) 1f else 0.30f)
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(
                modifier = Modifier.height(13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (shardType != ShardType.NONE) {
                    val label = if (shardType == ShardType.RED) "红" else "黑"
                    if (digest?.shardPrediction == true) {
                        // 未来日：只有规则预测 → 空心小标（浅底 + 描边），与实报的实心小标区分
                        val ink = shardInk(shardType)
                        Box(
                            modifier = Modifier
                                .size(width = 17.dp, height = 13.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(ink.copy(alpha = 0.10f))
                                .border(1.dp, ink.copy(alpha = 0.80f), RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ink, lineHeight = 11.sp)
                        }
                    } else {
                        val (bg, fg) = shardBadgeColors(shardType)
                        Box(
                            modifier = Modifier
                                .size(width = 17.dp, height = 13.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(bg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = fg,
                                lineHeight = 11.sp
                            )
                        }
                    }
                }
                if (eventDot) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(primary))
                }
                if (spiritDot) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant))
                }
                if (seasonDot) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(CandleOrangeDim))
                }
            }
        }
    }
}

@Composable
private fun StatPill(color: Color, text: String, muted: Boolean) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color.copy(alpha = if (muted) 0.35f else 1f)))
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (muted) 0.55f else 1f)
        )
    }
}

// ---------------- 选中日详情 ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetailCard(digest: DayDigest, today: LocalDate, season: SeasonInfo?, onGoToday: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val date = digest.date
    val isToday = date == today
    val isFuture = date.isAfter(today)
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINESE)
    val tagText = when {
        isToday -> "今天"
        isFuture -> "预测"
        digest.hasActual -> "已记录"
        else -> "无存档"
    }
    val subtitle = when {
        isToday -> "今日速报摘要"
        isFuture -> "规则预测 + 已公布日程"
        digest.hasActual -> "当日速报存档"
        else -> "没有速报存档"
    }
    SectionCard {
        // 撕页日历式日期牌
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tileShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .size(54.dp)
                    .clip(tileShape)
                    .background(if (isToday) primary else primary.copy(alpha = 0.14f))
                    .then(if (isToday) Modifier else Modifier.border(1.dp, primary.copy(alpha = 0.30f), tileShape)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "${date.monthValue}月",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isToday) Color.White.copy(alpha = 0.92f) else primary
                )
                Text(
                    "${date.dayOfMonth}",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isToday) Color.White else primary,
                    lineHeight = 23.sp
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(weekday, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isToday) primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    tagText,
                    fontSize = 11.sp,
                    color = if (isToday) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

        // 碎石
        DetailRow("碎石") {
            val color = when (digest.shardType) {
                ShardType.RED -> ShardRed
                ShardType.BLACK -> shardInk(ShardType.BLACK)
                ShardType.NONE -> ShardNone
            }
            val title = when (digest.shardType) {
                ShardType.NONE -> "无碎石"
                ShardType.RED -> "红石" + if (digest.shardPlace.isNotBlank()) " · ${digest.shardPlace}" else ""
                ShardType.BLACK -> "黑石" + if (digest.shardPlace.isNotBlank()) " · ${digest.shardPlace}" else ""
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(8.dp))
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }
            if (digest.shardTimes.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    digest.shardTimes.forEach { t ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("${t.start}–${t.end}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        }
                    }
                }
            }
            if (digest.shardPrediction && digest.shardType != ShardType.NONE) {
                if (digest.shardTimes.isEmpty()) Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        isFuture -> "场次按规则推算，地点当日公布"
                        else -> "已超出最近 14 天历史存档范围，以上仅按规则推算"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // 季节：只在所选日期落在季节档期内时出现
        season?.let { s ->
            val sStart = runCatching { LocalDate.parse(s.startDate) }.getOrNull()
            val sEnd = runCatching { LocalDate.parse(s.endDate) }.getOrNull()
            if (sStart != null && sEnd != null && !date.isBefore(sStart) && !date.isAfter(sEnd)) {
                val dayNo = ChronoUnit.DAYS.between(sStart, date).toInt() + 1
                val total = ChronoUnit.DAYS.between(sStart, sEnd).toInt() + 1
                RowDivider()
                DetailRow("季节") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = primary)
                        Spacer(Modifier.width(6.dp))
                        InfoTag(text = "第 $dayNo 天 / 共 $total 天", active = false)
                        if (date == sStart || date == sEnd) {
                            Spacer(Modifier.width(6.dp))
                            BoundaryTag(if (date == sStart) BoundaryKind.START else BoundaryKind.END, isToday = isToday)
                        }
                    }
                }
            }
        }

        // 活动
        digest.event?.let { ev ->
            RowDivider()
            DetailRow("活动") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ev.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = primary)
                    Spacer(Modifier.width(6.dp))
                    BoundaryTag(digest.eventKind, isToday = isToday)
                }
            }
        }

        // 复刻
        digest.spirit?.let { sp ->
            RowDivider()
            DetailRow("复刻") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        sp.ancestor.ifBlank { "先祖身份待公布" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (sp.ancestor.isBlank()) MaterialTheme.colorScheme.onSurface else primary
                    )
                    if (sp.map.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        InfoTag(text = sp.map, active = false)
                    }
                    Spacer(Modifier.width(6.dp))
                    BoundaryTag(digest.spiritKind, isToday = isToday)
                }
            }
        }

        if (digest.event == null && digest.spirit == null) {
            RowDivider()
            DetailRow("日程") {
                Text("当天没有活动或复刻安排", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (isToday) {
            RowDivider()
            // 今日的碎石场次 / 任务 / 蜡烛 / 提醒明细统一在今日页，这里只给入口，不重复
            DetailRow("速报") {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onGoToday)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("任务 · 季蜡大蜡 · 提醒 去今日页看", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = primary)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = primary, modifier = Modifier.size(16.dp))
                }
            }
        } else if (digest.hasActual && digest.tasks.isEmpty()) {
            // 历史存档：当天有碎石/蜡烛等记录，但存档未回传任务清单，与“无存档”区分提示
            RowDivider()
            DetailRow("任务") {
                Text("当日速报存档未收录任务清单", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, content: @Composable ColumnScope.() -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(38.dp).padding(top = 3.dp)
        )
        Column(modifier = Modifier.weight(1f), content = content)
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
}

@Composable
private fun InfoTag(text: String, active: Boolean) {
    LabelChip(text, active = active)
}

@Composable
private fun BoundaryTag(kind: BoundaryKind, isToday: Boolean) {
    val text = when (kind) {
        BoundaryKind.START -> if (isToday) "今天开始" else "开始"
        BoundaryKind.END -> if (isToday) "今天结束" else "结束"
        BoundaryKind.ONGOING -> "进行中"
        BoundaryKind.NONE -> return
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------- 本月日程（活动 / 复刻 / 季节 清单） ----------------

private enum class SpanKind(val label: String) { EVENT("活动"), SPIRIT("复刻"), SEASON("季节") }

private data class ScheduleSpan(
    val kind: SpanKind,
    val title: String,
    val start: LocalDate,
    val end: LocalDate
) {
    fun covers(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

private fun spansInMonth(month: YearMonth, data: AppData): List<ScheduleSpan> {
    val first = month.atDay(1)
    val last = month.atEndOfMonth()
    fun parse(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()
    fun overlaps(a: LocalDate?, b: LocalDate?): Boolean =
        a != null && b != null && !b.isBefore(first) && !a.isAfter(last)
    return buildList {
        data.schedule.forEach { s ->
            val a = parse(s.startAt.take(10))
            val b = parse(s.endAt.take(10))
            if (overlaps(a, b)) add(ScheduleSpan(SpanKind.EVENT, s.title, a!!, b!!))
        }
        data.traveling.forEach { sp ->
            val a = parse(sp.startAt.take(10))
            val b = parse(sp.endAt.take(10))
            if (overlaps(a, b)) add(ScheduleSpan(SpanKind.SPIRIT, sp.ancestor.ifBlank { "复刻先祖（待公布）" }, a!!, b!!))
        }
        data.season?.let { s ->
            val a = parse(s.startDate)
            val b = parse(s.endDate)
            if (overlaps(a, b)) add(ScheduleSpan(SpanKind.SEASON, s.name, a!!, b!!))
        }
    }
}

private enum class SpanPhase { ONGOING, UPCOMING, ENDED }

private fun spanPhase(span: ScheduleSpan, today: LocalDate): SpanPhase = when {
    today.isBefore(span.start) -> SpanPhase.UPCOMING
    today.isAfter(span.end) -> SpanPhase.ENDED
    else -> SpanPhase.ONGOING
}

@Composable
private fun MonthScheduleCard(month: YearMonth, data: AppData, today: LocalDate, onPickDate: (LocalDate) -> Unit) {
    SectionCard {
        AnimatedContent(
            targetState = month,
            transitionSpec = { fadeIn(tween(190)) togetherWith fadeOut(tween(120)) },
            label = "monthAgenda"
        ) { m ->
            val list = remember(m, data) { spansInMonth(m, data) }
            // 排序：进行中 → 即将开始（按开始日升序）→ 已结束（按结束日倒序）
            val ordered = remember(list, today) {
                list.sortedWith(Comparator { a, b ->
                    val pa = spanPhase(a, today).ordinal
                    val pb = spanPhase(b, today).ordinal
                    if (pa != pb) pa.compareTo(pb)
                    else if (pa == SpanPhase.ENDED.ordinal) b.end.compareTo(a.end)
                    else a.start.compareTo(b.start)
                })
            }
            Column {
                SectionTitle(text = "本月日程", trailing = if (ordered.isEmpty()) "暂无" else "${ordered.size} 项")
                if (ordered.isEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    EmptyStateCard(
                        title = "本月暂无排期",
                        subtitle = "这个月没有活动、复刻或季节排期。翻到下个月看看，或到活动页查看全部日程。"
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    ordered.forEachIndexed { i, span ->
                        AgendaRow(
                            month = m,
                            span = span,
                            today = today,
                            onClick = {
                                val pick = when {
                                    span.covers(today) && YearMonth.from(today) == m -> today
                                    !span.start.isBefore(m.atDay(1)) && !span.start.isAfter(m.atEndOfMonth()) -> span.start
                                    else -> m.atDay(1)
                                }
                                onPickDate(pick)
                            }
                        )
                        if (i != ordered.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "点一项：跳到它覆盖的日期（进行中的跳到今天）",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
private fun AgendaRow(month: YearMonth, span: ScheduleSpan, today: LocalDate, onClick: () -> Unit) {
    val phase = spanPhase(span, today)
    val primary = MaterialTheme.colorScheme.primary
    val color = when (span.kind) {
        SpanKind.EVENT -> primary
        SpanKind.SPIRIT -> MaterialTheme.colorScheme.onSurfaceVariant
        SpanKind.SEASON -> CandleOrangeDim
    }
    val ended = phase == SpanPhase.ENDED
    val daysLeft = ChronoUnit.DAYS.between(today, span.end).toInt()
    val daysToStart = ChronoUnit.DAYS.between(today, span.start).toInt()
    val statusText = when (phase) {
        SpanPhase.ONGOING -> if (daysLeft <= 0) "今天结束" else "剩 $daysLeft 天"
        SpanPhase.UPCOMING -> if (daysToStart <= 0) "今天开始" else "$daysToStart 天后开始"
        SpanPhase.ENDED -> "已结束"
    }
    val statusFg = if (ended) MaterialTheme.colorScheme.onSurfaceVariant else primary
    val statusBg = if (ended) MaterialTheme.colorScheme.surfaceVariant else primary.copy(alpha = 0.14f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .pressClickable(onClick)
            .padding(vertical = 11.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左侧色条：活动橙 / 复刻灰 / 季节深橙；已结束的淡化
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color.copy(alpha = if (ended) 0.35f else 1f))
        )
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                span.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (ended) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    span.kind.label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = color.copy(alpha = if (ended) 0.65f else 1f)
                )
                Text(" · ${spanRangeText(span)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(statusBg)
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Text(statusText, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = statusFg)
        }
    }
}

private fun spanRangeText(span: ScheduleSpan): String {
    fun f(d: LocalDate) = "${d.monthValue}.${d.dayOfMonth.toString().padStart(2, '0')}"
    return "${f(span.start)} – ${f(span.end)}"
}

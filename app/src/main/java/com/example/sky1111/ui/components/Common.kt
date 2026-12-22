package com.example.sky1111.ui.components

import android.content.Context
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.RefreshNotice
import com.example.sky1111.ui.theme.CandleOrange
import com.example.sky1111.ui.theme.CandleOrangeDim
import com.example.sky1111.ui.theme.ShardRed
import kotlinx.coroutines.launch

/** 读取系统「减少动效」设置 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/**
 * 可按压卡片：点击 + 按下缩小到 0.97、松手回弹。
 * 用于所有可点卡片（任务行、活动卡、公告行等），统一手感。
 *
 * 注意：点击与按压缩放必须在同一个手势检测里完成。
 * 之前把 .clickable 和 detectTapGestures 叠在同一个节点上，后者会把 down 消费掉，
 * 结果只剩缩放动画、onClick 永远不触发（点任务/活动/公告都没反应）。
 */
@Composable
fun Modifier.pressClickable(onClick: () -> Unit): Modifier {
    val reduce = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val currentOnClick by rememberUpdatedState(onClick)
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    return this
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .pointerInput(reduce) {
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(0.97f, tween(if (reduce) 0 else 90)) }
                    val released = tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 420f)) }
                    if (released) {
                        runCatching {
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        }
                        currentOnClick()
                    }
                }
            )
        }
}

enum class TabDestination(val label: String, val icon: ImageVector) {
    Today("今日", Icons.Filled.Home),
    Calendar("日历", Icons.Filled.CalendarMonth),
    Events("活动", Icons.Filled.Event),
    Notifications("通知", Icons.Filled.Notifications);

    companion object {
        fun from(route: String): TabDestination = entries.firstOrNull { it.name == route } ?: Today
    }
}

/** 悬浮玻璃胶囊底栏 —— 选中指示器滑动跟随、图标微弹、通知红点 */
@Composable
fun GlassBottomBar(
    current: TabDestination,
    unreadCount: Int,
    onSelect: (TabDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val reduce = rememberReduceMotion()
    val barColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    val shape = RoundedCornerShape(32.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        val itemWidth = maxWidth / TabDestination.entries.size
        val index = TabDestination.entries.indexOf(current)
        val indicatorOffset by animateDpAsState(
            targetValue = itemWidth * index,
            animationSpec = tween(if (reduce) 0 else 260),
            label = "indicator"
        )
        // 玻璃胶囊底：半透明底 + 细描边。
        // 阴影必须画在已 clip(shape) 的这一层上；之前画在父 BoxWithConstraints 上，
        // 因父层没有裁剪，shadow 的 32dp 圆角被忽略，投出方形灰块。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = if (reduce) 0.dp else 14.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.12f),
                    spotColor = Color.Black.copy(alpha = 0.22f)
                )
                .clip(shape)
                .background(barColor)
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)), shape)
        )
        // 选中指示器：整格宽的圆角药丸，随 Tab 滑动
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset, y = 9.dp)
                .width(itemWidth)
                .height(46.dp)
                .padding(horizontal = 6.dp)
                .clip(RoundedCornerShape(23.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(CandleOrange.copy(alpha = 0.20f), CandleOrange.copy(alpha = 0.10f))
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TabDestination.entries.forEach { tab ->
                BottomTabItem(
                    tab = tab,
                    selected = tab == current,
                    unread = if (tab == TabDestination.Notifications) unreadCount else 0,
                    onClick = { onSelect(tab) }
                )
            }
        }
    }
}

@Composable
private fun RowScope.BottomTabItem(
    tab: TabDestination,
    selected: Boolean,
    unread: Int,
    onClick: () -> Unit
) {
    val reduce = rememberReduceMotion()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val color = if (selected) CandleOrange else MaterialTheme.colorScheme.onSurfaceVariant
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.1f else 1f,
        animationSpec = if (reduce) tween(0) else spring(dampingRatio = 0.5f, stiffness = 500f),
        label = "tabIcon"
    )
    Column(
        modifier = Modifier
            .weight(1f)
            // 去掉系统默认的方形涟漪：底栏是圆角胶囊，矩形 ripple 会投出方影破坏观感。
            // 反馈改由图标微弹（下方 iconScale）+ 触感承担。
            .clickable(interactionSource = null, indication = null) {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box {
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = color,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
            if (unread > 0) {
                // 未读脉冲：小范围呼吸，抓眼但不喧宾夺主；减少动效时静止
                val pulse by rememberInfiniteTransition(label = "unreadPulse").animateFloat(
                    initialValue = 1f,
                    targetValue = 1.14f,
                    animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
                    label = "unreadScale"
                )
                val badgeScale = if (reduce) 1f else pulse
                Box(
                    modifier = Modifier
                        .offset(x = 12.dp, y = (-4).dp)
                        .size(16.dp)
                        .graphicsLayer { scaleX = badgeScale; scaleY = badgeScale }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (unread > 9) "9+" else unread.toString(),
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = tab.label,
            color = color,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

/** 品牌烛火标：一小簇带光晕的烛焰，自绘、不依赖素材 */
@Composable
fun CandleMark(modifier: Modifier = Modifier, animate: Boolean = true) {
    val reduce = rememberReduceMotion()
    val flicker by rememberInfiniteTransition(label = "candleFlicker").animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "candleScale"
    )
    val s = if (animate && !reduce) flicker else 1f
    Canvas(modifier = modifier.graphicsLayer { scaleX = s; scaleY = s }) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        // 外光晕
        drawCircle(CandleOrange.copy(alpha = 0.16f), radius = w * 0.5f, center = Offset(cx, h * 0.55f))
        drawCircle(CandleOrange.copy(alpha = 0.12f), radius = w * 0.34f, center = Offset(cx, h * 0.5f))
        // 火焰主体（水滴形）
        val flame = Path().apply {
            moveTo(cx, h * 0.02f)
            cubicTo(w * 0.92f, h * 0.40f, w * 0.80f, h * 0.74f, cx, h * 0.80f)
            cubicTo(w * 0.20f, h * 0.74f, w * 0.08f, h * 0.40f, cx, h * 0.02f)
            close()
        }
        drawPath(flame, Brush.verticalGradient(listOf(Color(0xFFFFD98A), CandleOrange)))
        // 内焰
        val inner = Path().apply {
            moveTo(cx, h * 0.38f)
            cubicTo(w * 0.70f, h * 0.56f, w * 0.64f, h * 0.74f, cx, h * 0.74f)
            cubicTo(w * 0.36f, h * 0.74f, w * 0.30f, h * 0.56f, cx, h * 0.38f)
            close()
        }
        drawPath(inner, Color(0xFFFFF6E2))
    }
}

/** 顶部标题栏：品牌烛火 + App 名 + 数据更新时间 + 刷新按钮（刷新时图标旋转） */
@Composable
fun TopBar(
    updateTime: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val reduce = rememberReduceMotion()
    val spin by rememberInfiniteTransition(label = "refreshSpin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "refreshAngle"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            CandleMark(modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(9.dp))
            Column {
                Text(
                    text = "光遇每日小助手",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = when {
                        refreshing -> "正在更新…"
                        updateTime.isBlank() -> "尚未检索到数据"
                        else -> "数据截至 $updateTime"
                    },
                    fontSize = 11.sp,
                    color = if (refreshing) CandleOrange else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) Row(content = trailing)
        IconButton(onClick = onRefresh, enabled = !refreshing) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = "刷新",
                tint = CandleOrange,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { rotationZ = if (refreshing && !reduce) spin else 0f }
            )
        }
    }
}

/**
 * 通用分层卡片。
 * - 默认：白底 + 细描边 + 轻投影
 * - tonal：浅灰底、无投影（次要信息）
 * - featured：主卡——暖色微渐变底 + 烛光橙描边 + 更强投影，用于当天最重要的一张卡，制造首屏焦点
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    featured: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val reduce = rememberReduceMotion()
    val shape = RoundedCornerShape(20.dp)
    if (featured) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (reduce) 0.dp else 8.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = CandleOrange.copy(alpha = 0.18f),
                    spotColor = CandleOrange.copy(alpha = 0.22f)
                ),
            shape = shape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, CandleOrange.copy(alpha = 0.42f))
        ) {
            Box {
                // 顶部暖色微光：从左上角扩散的极淡烛光，让主卡区别于普通卡
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(CandleOrange.copy(alpha = 0.14f), Color.Transparent)
                            )
                        )
                )
                Column(modifier = Modifier.padding(16.dp), content = content)
            }
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            colors = CardDefaults.cardColors(
                containerColor = if (tonal) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = if (tonal) 0.dp else 1.dp),
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = if (tonal) 0.30f else 0.65f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    }
}

/** 区块标题：左侧烛光橙竖条 + 标题，右侧可选计数（传了 onTrailingClick 就变成橙色可点文字） */
@Composable
fun SectionTitle(
    text: String,
    trailing: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 15.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CandleOrange)
            )
            Spacer(Modifier.width(8.dp))
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        }
        if (trailingContent != null) {
            Row(verticalAlignment = Alignment.CenterVertically, content = trailingContent)
        } else if (trailing != null) {
            if (onTrailingClick != null) {
                Text(
                    text = trailing,
                    fontSize = 12.sp,
                    color = CandleOrange,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onTrailingClick)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            } else {
                Text(text = trailing, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 胶囊提示：刷新结果，约 1 秒后由调用方清除 */
@Composable
fun NoticeCapsule(notice: RefreshNotice) {
    if (notice == RefreshNotice.None) return
    val (text, bg) = when (notice) {
        RefreshNotice.Updated -> "速报已更新" to MaterialTheme.colorScheme.primary
        RefreshNotice.NotPublished -> "今日速报还没发布" to MaterialTheme.colorScheme.tertiary
        RefreshNotice.Failed -> "刷新没成功，稍后再试" to MaterialTheme.colorScheme.error
        RefreshNotice.TooSoon -> "刚刚刷新过，稍等几秒再试" to MaterialTheme.colorScheme.secondary
        RefreshNotice.None -> "" to MaterialTheme.colorScheme.surface
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bg,
        shadowElevation = 6.dp
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )
    }
}

/**
 * 全宽底部抽屉 —— 贴合屏幕底部、顶部圆角、带把手；点遮罩、按返回键、从把手区下滑都能关闭。
 * 注意：面板不能放在遮罩的 clickable 里，否则点正文空白也会穿透到遮罩把抽屉关掉。
 */
@Composable
fun FullWidthSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val reduce = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    // 进场：遮罩淡入 + 面板自下而上滑入（跟随系统动效缩放）
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(if (reduce) 0 else 260, easing = FastOutSlowInEasing))
    }
    // 系统返回键先关抽屉，而不是直接退出 App
    var closing by remember { mutableStateOf(false) }
    fun dismiss() {
        if (closing) return
        closing = true
        scope.launch {
            // 退场：面板顺着下滑淡出，再真正移除
            enter.animateTo(0f, tween(if (reduce) 0 else 180))
            onDismiss()
        }
    }
    BackHandler(onBack = { dismiss() })

    // 只允许从顶部把手区下滑关闭：正文里滚动不会误触，累计下滑超过阈值才关
    var dragY by remember { mutableFloatStateOf(0f) }
    val panelMax = (LocalConfiguration.current.screenHeightDp * 0.74f).coerceAtMost(560f).dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = enter.value }
    ) {
        // 遮罩独立一层，只负责点击关闭
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .pointerInput(Unit) { detectTapGestures { dismiss() } }
        )
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { translationY = (1f - enter.value) * 160f + dragY }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // 把手区域（38dp 高）：下滑关闭的拖动热区
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { dragY = 0f },
                                onVerticalDrag = { change, amount ->
                                    change.consume()
                                    dragY = (dragY + amount).coerceAtLeast(0f)
                                },
                                onDragEnd = {
                                    if (dragY > 96.dp.toPx()) {
                                        dismiss()
                                    } else {
                                        scope.launch {
                                            animate(dragY, 0f) { v, _ -> dragY = v }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        animate(dragY, 0f) { v, _ -> dragY = v }
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outline)
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = panelMax)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    content()
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** 细进度条（季节进度等），橙色渐变填充，fraction 0..1；数值变化时平滑过渡 */
@Composable
fun ThinProgress(fraction: Float, modifier: Modifier = Modifier) {
    val reduce = rememberReduceMotion()
    val target = fraction.coerceIn(0f, 1f)
    val f by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(if (reduce) 0 else 650),
        label = "thinProgress"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        if (f > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(f)
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.horizontalGradient(listOf(CandleOrangeDim, CandleOrange)))
            )
        }
    }
}

/** 来源行（sourceName 为空时不渲染）；sourceUrl 非空时整行可点，拉起浏览器查看原文 */
@Composable
fun SourceLine(sourceName: String, fetchedAt: String, sourceUrl: String) {
    if (sourceName.isBlank()) return
    val context = LocalContext.current
    val canOpen = sourceUrl.startsWith("http")
    Text(
        text = "来源：$sourceName" +
            if (fetchedAt.isBlank()) "" else " · 抓取于 ${fetchedAt.take(16).replace('T', ' ')}" +
            if (canOpen) "  · 查看原文 ›" else "",
        fontSize = 11.sp,
        color = if (canOpen) CandleOrange else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Start,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canOpen) Modifier.clickable {
                    runCatching {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(sourceUrl)
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }
                } else Modifier
            )
    )
}

/** 检索源状态行：圆点（成败）+ 名称 + 类型标签 + 状态描述。通知页与检索源页共用 */
@Composable
fun SourceStatusRow(name: String, status: String, kind: String = "") {
    val ok = !status.startsWith("失败") && !status.startsWith("未取到")
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .padding(top = 5.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(if (ok) CandleOrange else ShardRed)
        )
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (kind.isNotBlank()) {
                    Text(
                        kind,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(status, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp)
        }
    }
}

package com.example.sky1111.ui.notifications

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.sky1111.AppState
import com.example.sky1111.ui.components.SectionCard
import com.example.sky1111.ui.components.SectionTitle
import com.example.sky1111.ui.components.TopBar
import com.example.sky1111.ui.components.pressClickable
import com.example.sky1111.ui.components.rememberReduceMotion
import com.example.sky1111.ui.theme.CandleOrange
import com.example.sky1111.ui.theme.ShardRed

/**
 * 通知页 —— 只做「消息与设置」：官方公告、本机提醒开关、各检索源真实状态。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(state: AppState) {
    val announcements = state.data.announcements.sortedByDescending { it.publishedAt }
    val sources = state.data.search.sources
    // 公告默认只露最近 5 条，其余手动展开，避免首屏被几十条公告淹没
    val annExpanded = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val showNotices = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val visibleAnns = if (annExpanded.value) announcements else announcements.take(5)

    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 授权结果由系统弹窗告知；提醒排期已在同步时完成 */ }
    fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) runCatching { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    val reduce = rememberReduceMotion()
    val enter = com.example.sky1111.ui.components.rememberStaggerEntrance(reduce)

    Column(modifier = Modifier.fillMaxSize().background(com.example.sky1111.ui.theme.pageBackgroundBrush())) {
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
            // ---- 官方公告 ----
            val unreadCount = announcements.count { !it.seen }
            SectionTitle(
                text = "官方公告",
                trailing = when {
                    announcements.isEmpty() -> "暂无"
                    unreadCount > 0 -> "${announcements.size} 条 · 全部已读"
                    else -> "${announcements.size} 条 · 按发布时间倒序"
                },
                onTrailingClick = if (unreadCount > 0) ({ state.markAllAnnouncementsRead() }) else null
            )
            Spacer(Modifier.height(10.dp))
            if (announcements.isEmpty()) {
                SectionCard(tonal = true) {
                    Text("暂无官方公告", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                visibleAnns.forEachIndexed { index, a ->
                    val originIndex = state.data.announcements.indexOf(a)
                    AnnouncementCard(
                        title = a.title,
                        excerpt = a.body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.firstOrNull { !it.startsWith("【") }?.take(48).orEmpty(),
                        publishedAt = a.publishedAt,
                        unread = !a.seen,
                        onClick = {
                            state.markAnnouncementRead(originIndex)
                            state.showDetail(AppState.Detail.Announcement(originIndex))
                        }
                    )
                    if (index != visibleAnns.lastIndex) Spacer(Modifier.height(10.dp))
                }
                if (announcements.size > 5) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { annExpanded.value = !annExpanded.value }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (annExpanded.value) "收起" else "展开全部 ${announcements.size} 条",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = CandleOrange
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))

            // ---- 本机提醒 ----
            SectionTitle(text = "本机提醒", trailing = "到点系统通知")
            Spacer(Modifier.height(10.dp))
            SectionCard {
                val p = state.data.prefs
                ToggleRow("碎石场次", "开场前 5 分钟提醒 · 地点与场次", p.shard) {
                    if (!p.shard) askNotificationPermission()
                    state.togglePref(AppState.PrefKey.SHARD)
                }
                ToggleDivider()
                ToggleRow("餐桌整点", "老奶奶的餐桌等定时事件 · 开场前 5 分钟", p.dailyReminders) {
                    if (!p.dailyReminders) askNotificationPermission()
                    state.togglePref(AppState.PrefKey.DAILY_REMINDERS)
                }
                ToggleDivider()
                ToggleRow("活动开始", "开始当天 10:00 提醒", p.eventStart) {
                    if (!p.eventStart) askNotificationPermission()
                    state.togglePref(AppState.PrefKey.EVENT_START)
                }
                ToggleDivider()
                ToggleRow("活动结束", "最后一天 20:00 提醒", p.eventEnd) {
                    if (!p.eventEnd) askNotificationPermission()
                    state.togglePref(AppState.PrefKey.EVENT_END)
                }
                ToggleDivider()
                ToggleRow("复刻到临", "公布先祖到临当天 10:00 提醒", p.travelingStart) {
                    if (!p.travelingStart) askNotificationPermission()
                    state.togglePref(AppState.PrefKey.TRAVELING_START)
                }
                ToggleDivider()
                ToggleRow("复刻离开", "复刻最后一天 20:00 提醒", p.travelingEnd) {
                    if (!p.travelingEnd) askNotificationPermission()
                    state.togglePref(AppState.PrefKey.TRAVELING_END)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "提醒由手机本地闹钟触发，不联网、不登录；每次打开 App 或有新数据会自动重排今天剩余的提醒。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
            Spacer(Modifier.height(20.dp))

            // ---- 检索状态 ----
            SectionTitle(text = "检索状态", trailing = "逐源如实显示")
            Spacer(Modifier.height(10.dp))
            SectionCard {
                Text(
                    state.data.search.lastAt.takeIf { it.isNotBlank() }
                        ?.let { "上次检索：${it.take(16).replace('T', ' ')}" }
                        ?: "尚未检索到数据",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                if (state.data.search.auditText.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "公告审核：${state.data.search.auditText}",
                        fontSize = 11.sp,
                        color = CandleOrange,
                        lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                }
                if (sources.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("暂无检索记录", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    sources.forEachIndexed { index, s ->
                        SourceStatusRow(s.name, s.status)
                        if (index != sources.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))

            // ---- 关于 + 检查更新 ----
            SectionTitle(text = "关于", trailing = "版本 ${com.example.sky1111.BuildConfig.VERSION_NAME}")
            Spacer(Modifier.height(10.dp))
            SectionCard(tonal = true) {
                Text(
                    "本 App（桌面名「光遇小助手（非官方）」）是个人非官方玩家工具，与 thatgamecompany / 网易无关。内容来自公开网页与游戏内公告，可能存在延迟或误差，仅供玩家参考；数据缓存在本机，不登录、不收费、无广告。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Spacer(Modifier.height(4.dp))
                // 手动检查更新：只在点击时联网，不后台轮询
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.checkingUpdate) { state.checkUpdate() }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(CandleOrange))
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (state.checkingUpdate) "正在检查更新…" else "检查更新",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "手动查询最新版本，不后台联网",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.checkingUpdate) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = CandleOrange
                        )
                    } else {
                        Icon(
                            Icons.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                // 检查结果
                state.updateResult?.let { r ->
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Spacer(Modifier.height(10.dp))
                    when {
                        r.error != null -> Text(
                            r.error!!,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error,
                            lineHeight = 17.sp
                        )
                        r.available -> {
                            Text(
                                "发现新版本 v${r.latestVersion}（当前 v${r.currentVersion}）",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = CandleOrange
                            )
                            if (r.notes.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(r.notes, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 17.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CandleOrange)
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(
                                                    android.content.Intent.ACTION_VIEW,
                                                    android.net.Uri.parse(r.url)
                                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text("前往下载", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                        else -> Text(
                            "已是最新版本 v${r.currentVersion}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                // 开源许可与数据来源（合规展示：组件许可、数据出处、商标声明）
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showNotices.value = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(CandleOrange))
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "开源许可与数据来源",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "第三方组件许可、数据出处与商标声明",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(80.dp))
        }
        }
    }

    // 开源许可与数据来源抽屉
    if (showNotices.value) {
        val noticesText = androidx.compose.runtime.remember {
            runCatching {
                context.resources.openRawResource(com.example.sky1111.R.raw.notices)
                    .bufferedReader().use { it.readText() }
            }.getOrDefault("")
        }
        com.example.sky1111.ui.components.FullWidthSheet(onDismiss = { showNotices.value = false }) {
            Text(
                "开源许可与数据来源",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(12.dp))
            Text(
                noticesText,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AnnouncementCard(
    title: String,
    excerpt: String,
    publishedAt: String,
    unread: Boolean,
    onClick: () -> Unit
) {
    SectionCard(modifier = Modifier.pressClickable(onClick)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    if (unread) {
                        Box(
                            Modifier
                                .padding(top = 7.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(CandleOrange)
                        )
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(
                        title,
                        fontSize = 15.sp,
                        fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 21.sp
                    )
                }
                if (excerpt.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        excerpt,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp
                    )
                }
                Spacer(Modifier.height(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CandleOrange.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("官方", fontSize = 10.sp, color = CandleOrange, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "发布于 ${publishedAt.take(16).replace('T', ' ')}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp).size(18.dp)
            )
        }
    }
}

@Composable
private fun ToggleDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
}

@Composable
private fun ToggleRow(label: String, hint: String, checked: Boolean, onChange: () -> Unit) {
    val reduce = rememberReduceMotion()
    val anim = tween<Color>(if (reduce) 0 else 160)
    val track by animateColorAsState(
        targetValue = if (checked) CandleOrange else MaterialTheme.colorScheme.outline,
        animationSpec = anim,
        label = "track"
    )
    val thumbX by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = tween(if (reduce) 0 else 160),
        label = "thumb"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onChange)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(hint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 26.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(track)
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .offset(x = thumbX)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun SourceStatusRow(name: String, status: String) {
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
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(status, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp)
        }
    }
}

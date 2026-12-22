package com.example.sky1111.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")

/** 每隔 intervalMs 刷新一次的上海当前时间，只在用到倒计时的小卡片里调用，避免整页重组 */
@Composable
fun rememberNow(intervalMs: Long = 1000L): State<LocalDateTime> {
    val state = remember { mutableStateOf(LocalDateTime.now(SHANGHAI)) }
    LaunchedEffect(intervalMs) {
        while (true) {
            state.value = LocalDateTime.now(SHANGHAI)
            delay(intervalMs)
        }
    }
    return state
}

/** "13:08" / "9:08" → LocalTime；解析失败返回 null */
fun parseHm(text: String): LocalTime? {
    val fixed = if (text.length == 4 && text[1] == ':') "0$text" else text
    return runCatching { LocalTime.parse(fixed) }.getOrNull()
}

/** 把「还有多少分钟」说成人话：2 小时 13 分 / 13 分钟 / 不到 1 分钟 */
fun humanizeMinutes(minutes: Long): String = when {
    minutes <= 0L -> "不到 1 分钟"
    minutes >= 60 -> "${minutes / 60} 小时 ${minutes % 60} 分"
    else -> "$minutes 分钟"
}

/** ISO 时间戳 → "yyyy-MM-dd HH:mm"；空串/解析缺失返回空串，供来源行统一展示 */
fun formatFetchedAt(iso: String): String {
    if (iso.isBlank()) return ""
    return iso.take(16).replace('T', ' ')
}

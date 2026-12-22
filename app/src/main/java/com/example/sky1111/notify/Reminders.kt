package com.example.sky1111.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.sky1111.MainActivity
import com.example.sky1111.data.AppData
import com.example.sky1111.data.ShardType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 本机提醒 —— 不依赖服务器：每次取到数据或切换开关后，把「今天剩余的碎石场次 / 餐桌整点 /
 * 活动开始与结束」排进 AlarmManager（提前 5 分钟 / 当天 10:00、20:00 各响一次）。
 * 用 setAndAllowWhileIdle（非精确但免特殊权限），误差通常在一两分钟内。
 */
object Reminders {

    const val CHANNEL_ID = "sky_reminders"
    private val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun sync(context: Context, data: AppData) {
        val app = context.applicationContext
        runCatching {
            ensureChannel(app)
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            // 先清掉上一轮排的全部提醒（只扫用到的号段，避免几百次 binder 调用）
            listOf(1000..1030, 1100..1180, 1200..1240, 1300..1340, 1400..1440, 1500..1540).forEach { range ->
                for (id in range) {
                    val pi = PendingIntent.getBroadcast(
                        app, id, Intent(app, ReminderReceiver::class.java),
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                    )
                    if (pi != null) {
                        am.cancel(pi)
                        pi.cancel()
                    }
                }
            }

            val today = LocalDate.now(ZONE)
            val now = System.currentTimeMillis()
            val report = data.report
            val expired = report.date.isEmpty() || report.date != today.toString()
            if (expired) return

            // ① 碎石场次：开播前 5 分钟
            if (data.prefs.shard && report.shardType != ShardType.NONE) {
                val typeName = if (report.shardType == ShardType.RED) "红石" else "黑石"
                report.shardTimes.forEachIndexed { i, t ->
                    val start = parseTime(t.start) ?: return@forEachIndexed
                    val trigger = today.atTime(start).minusMinutes(5).atZone(ZONE).toInstant().toEpochMilli()
                    if (trigger > now) {
                        val id = 1000 + i
                        set(
                            app, id, trigger,
                            "$typeName ${t.start} 开始 · 5 分钟后",
                            "地点：${report.shardPlace.ifBlank { "见速报" }} · 场次 ${t.start}–${t.end}"
                        )
                    }
                }
            }

            // ② 定时提醒（老奶奶的餐桌等）：整点前 5 分钟
            if (data.prefs.dailyReminders) {
                report.reminders.forEachIndexed { i, r ->
                    r.times.forEachIndexed { j, tm ->
                        val start = parseTime(tm) ?: return@forEachIndexed
                        val trigger = today.atTime(start).minusMinutes(5).atZone(ZONE).toInstant().toEpochMilli()
                        if (trigger > now) {
                            val id = 1100 + i * 10 + j
                            val loc = if (r.location.isBlank()) "" else "地点：${r.location} · "
                            val desc = r.description.take(40)
                            set(app, id, trigger, "${r.title} $tm 开始", "$loc${desc.ifBlank { "5 分钟后开始" }}")
                        }
                    }
                }
            }

            // ③ 活动开始 / 结束：开始日 10:00、结束日 20:00
            data.schedule.forEachIndexed { i, s ->
                val start = runCatching { LocalDate.parse(s.startAt) }.getOrNull() ?: return@forEachIndexed
                val end = runCatching { LocalDate.parse(s.endAt) }.getOrNull() ?: return@forEachIndexed
                if (data.prefs.eventStart) {
                    val trigger = start.atTime(LocalTime.of(10, 0)).atZone(ZONE).toInstant().toEpochMilli()
                    if (trigger > now && start >= today) {
                        set(app, 1200 + i, trigger, "活动开始：${s.title}", "${s.startAt} — ${s.endAt}")
                    }
                }
                if (data.prefs.eventEnd) {
                    val trigger = end.atTime(LocalTime.of(20, 0)).atZone(ZONE).toInstant().toEpochMilli()
                    if (trigger > now && end >= today) {
                        set(app, 1300 + i, trigger, "活动最后一天：${s.title}", "${s.title} 将于 ${s.endAt} 结束")
                    }
                }
            }

            // ④ 复刻先祖：到临当天 10:00、离开当天 20:00
            data.traveling.forEachIndexed { i, sp ->
                val start = runCatching { LocalDateTime.parse(sp.startAt) }.getOrNull()?.toLocalDate()
                    ?: return@forEachIndexed
                val end = runCatching { LocalDateTime.parse(sp.endAt) }.getOrNull()?.toLocalDate()
                    ?: return@forEachIndexed
                val name = sp.ancestor.ifBlank { "复刻先祖" }
                if (data.prefs.travelingStart) {
                    val trigger = start.atTime(LocalTime.of(10, 0)).atZone(ZONE).toInstant().toEpochMilli()
                    if (trigger > now && start >= today) {
                        set(app, 1400 + i, trigger, "复刻到临：$name", "$name ${sp.startAt.take(16).replace('T', ' ')} 起 · ${sp.map.ifBlank { "见活动页" }}")
                    }
                }
                if (data.prefs.travelingEnd) {
                    val trigger = end.atTime(LocalTime.of(20, 0)).atZone(ZONE).toInstant().toEpochMilli()
                    if (trigger > now && end >= today) {
                        set(app, 1500 + i, trigger, "复刻离开：$name", "$name 将于 ${sp.endAt.take(16).replace('T', ' ')} 离开")
                    }
                }
            }
        }
    }

    private fun parseTime(s: String): LocalTime? =
        runCatching { LocalTime.parse(if (s.length == 4) "0$s" else s) }.getOrNull()

    private fun set(context: Context, id: Int, triggerAt: Long, title: String, text: String) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("id", id)
            putExtra("title", title)
            putExtra("text", text)
        }
        val pi = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, "每日提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "碎石场次、餐桌整点与活动起止的本机提醒"
        }
        nm.createNotificationChannel(ch)
    }
}

/** 到点弹出本机通知 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: return
        val text = intent.getStringExtra("text") ?: ""
        val id = intent.getIntExtra("id", 1)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        Reminders.ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, Reminders.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(id, notification) }
    }
}

/**
 * 开机 / 应用升级后重排提醒。
 * AlarmManager 里排的闹钟在设备重启、App 被系统卸载重装或进程被杀后不会保留，
 * 这里收到 BOOT_COMPLETED / PACKAGE_REPLACED 后读本地缓存，按缓存里的快照重排一次。
 */
class BootReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.PACKAGE_REPLACED" -> Unit
            else -> return
        }
        val app = context.applicationContext
        runCatching {
            val cached = com.example.sky1111.data.LocalCache.load(app) ?: return
            Reminders.sync(app, cached)
        }
    }
}

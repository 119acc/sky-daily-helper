package com.example.sky1111.data

import com.example.sky1111.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 应用内升级渠道 —— 手动触发，查询 GitHub 最新 Release。
 *
 * 设计约束（对齐项目「本地优先、不后台联网」的定位）：
 *  - 只在用户点「检查更新」时发起，不后台轮询、不静默抓取；
 *  - 只读取公开 Release API，不需要 token、不上传任何本机信息；
 *  - 版本号比较只看数字段，忽略 v 前缀与预发布后缀；
 *  - 任何失败都如实返回错误文案，不假装「已是最新」。
 */
object UpdateChecker {

    private const val API = "https://api.github.com/repos/119acc/sky-daily-helper/releases/latest"
    private const val RELEASE_PAGE = "https://github.com/119acc/sky-daily-helper/releases/latest"

    /** 一次检查的结果 */
    data class UpdateResult(
        val available: Boolean,
        val latestVersion: String,
        val currentVersion: String = BuildConfig.VERSION_NAME,
        val notes: String = "",
        val url: String = RELEASE_PAGE,
        val error: String? = null
    )

    suspend fun check(): UpdateResult = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SkyDailyHelper/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                .bufferedReader().use { it.readText() }
            conn.disconnect()
            if (code != 200) {
                return@runCatching UpdateResult(
                    available = false,
                    latestVersion = "",
                    error = when (code) {
                        404 -> "仓库还没有发布版本"
                        in 400..499 -> "检查失败（$code）"
                        else -> "网络异常（$code）"
                    }
                )
            }
            val o = JSONObject(body)
            val tag = o.optString("tag_name").ifBlank { o.optString("name") }
            val latest = tag.removePrefix("v").trim()
            val current = BuildConfig.VERSION_NAME.trim()
            val available = compare(latest, current) > 0
            UpdateResult(
                available = available,
                latestVersion = latest.ifBlank { "未知" },
                notes = o.optString("body").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(6).joinToString("\n"),
                url = o.optString("html_url").ifBlank { RELEASE_PAGE }
            )
        }.getOrElse { e ->
            UpdateResult(
                available = false,
                latestVersion = "",
                error = "检查失败：${e.message?.take(60) ?: "网络不可用"}"
            )
        }
    }

    /**
     * 比较语义化版本，返回 1 表示 a 更新，-1 表示 b 更新，0 相等。
     * 数字段逐位比较；预发布后缀（-beta / -rc / -alpha）按 SemVer 规则低于正式版。
     */
    private fun compare(a: String, b: String): Int {
        data class V(val core: List<Int>, val pre: List<String>)
        fun parse(s: String): V {
            val cleaned = s.trim().removePrefix("v")
            val (corePart, prePart) = if (cleaned.contains('-')) {
                cleaned.substringBefore('-') to cleaned.substringAfter('-')
            } else cleaned to ""
            val core = corePart.split('.').mapNotNull { it.toIntOrNull() }
            val pre = prePart.split('.').filter { it.isNotEmpty() }
            return V(core, pre)
        }
        val va = parse(a)
        val vb = parse(b)
        val n = maxOf(va.core.size, vb.core.size)
        for (i in 0 until n) {
            val x = va.core.getOrNull(i) ?: 0
            val y = vb.core.getOrNull(i) ?: 0
            if (x != y) return if (x > y) 1 else -1
        }
        // 核心版本相同：有预发布后缀的低于正式版；同为预发布再逐段比较
        if (va.pre.isEmpty() && vb.pre.isEmpty()) return 0
        if (va.pre.isEmpty()) return 1
        if (vb.pre.isEmpty()) return -1
        val m = maxOf(va.pre.size, vb.pre.size)
        for (i in 0 until m) {
            val x = va.pre.getOrNull(i) ?: ""
            val y = vb.pre.getOrNull(i) ?: ""
            val xi = x.toIntOrNull()
            val yi = y.toIntOrNull()
            val cmp = when {
                xi != null && yi != null -> xi.compareTo(yi)
                xi != null -> -1 // 数字段优先级低于字母段
                yi != null -> 1
                else -> x.compareTo(y)
            }
            if (cmp != 0) return if (cmp > 0) 1 else -1
        }
        return 0
    }

    /** 版本比较（包内可见，供单测覆盖）：1=a 更新，-1=b 更新，0 相等 */
    internal fun comparePublic(a: String, b: String): Int = compare(a, b)
}

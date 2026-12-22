package com.example.sky1111.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 远程图片（零第三方依赖）：
 *  内存 LRU → 本地磁盘缓存（filesDir/images/<sha256>.img，一次下载永久复用）→ 网络下载并落盘。
 *  解码按宽度降采样（长图同时限制最长边 3600px）+ RGB_565 压缩内存。
 *
 * [autoHeight] = true 时按图片原始宽高比撑开高度（不裁切，长图完整显示）；否则按调用方给的尺寸以 [contentScale] 裁剪。
 * 加载中显示底色占位（autoHeight 按 16:9 占位），加载失败整块不渲染。
 */
@Composable
fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetWidthPx: Int = 720,
    contentDescription: String? = null,
    autoHeight: Boolean = false
) {
    if (url.isBlank()) return
    val appContext = LocalContext.current.applicationContext
    // 内存缓存键带上目标宽度：同一张图先以小尺寸（如先祖头像）解码后，大图场景不会误用低清位图
    val cacheKey = "$url#$targetWidthPx"
    val state by produceState<RemoteImageState>(
        initialValue = RemoteBitmapCache.get(cacheKey)?.let { RemoteImageState.Ok(it) } ?: RemoteImageState.Loading,
        key1 = cacheKey
    ) {
        if (value is RemoteImageState.Ok) return@produceState
        val bmp = withContext(Dispatchers.IO) {
            runCatching { loadRemoteBitmap(appContext, url, targetWidthPx) }.getOrNull()
        }
        if (bmp != null) {
            RemoteBitmapCache.put(cacheKey, bmp)
            value = RemoteImageState.Ok(bmp)
        } else {
            value = RemoteImageState.Failed
        }
    }
    when (val s = state) {
        is RemoteImageState.Ok -> {
            val ratioMod = if (autoHeight) Modifier.aspectRatio(s.bmp.width.toFloat() / s.bmp.height.coerceAtLeast(1)) else Modifier
            Image(
                bitmap = s.bmp,
                contentDescription = contentDescription,
                contentScale = if (autoHeight) ContentScale.Fit else contentScale,
                modifier = modifier.then(ratioMod)
            )
        }
        RemoteImageState.Loading -> Box(
            modifier = (if (autoHeight) modifier.aspectRatio(16f / 9f) else modifier)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
        )
        RemoteImageState.Failed -> Box(
            modifier = (if (autoHeight) modifier.aspectRatio(16f / 9f) else modifier)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.BrokenImage,
                contentDescription = "图片加载失败",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

private sealed interface RemoteImageState {
    data object Loading : RemoteImageState
    data class Ok(val bmp: ImageBitmap) : RemoteImageState
    data object Failed : RemoteImageState
}

private object RemoteBitmapCache {
    private val lru = object : LruCache<String, ImageBitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 2
    }

    fun get(url: String): ImageBitmap? = runCatching { lru.get(url) }.getOrNull()
    fun put(url: String, bmp: ImageBitmap) {
        runCatching { lru.put(url, bmp) }
    }
}

/** 磁盘缓存：filesDir/images/<sha256(url)>.img，存原始响应字节；总量超过 60MB 时按最后访问时间淘汰最旧的文件 */
private object RemoteDiskCache {
    private const val MAX_BYTES = 60L * 1024 * 1024

    private fun dir(context: Context): File = File(context.filesDir, "images")

    private fun file(context: Context, url: String): File {
        val md = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val name = md.joinToString("") { "%02x".format(it) } + ".img"
        return File(dir(context), name)
    }

    fun read(context: Context, url: String): ByteArray? = runCatching {
        val f = file(context, url)
        if (!f.exists() || f.length() <= 0L) null else f.readBytes()
    }.getOrNull()

    fun write(context: Context, url: String, bytes: ByteArray) {
        runCatching {
            val d = dir(context)
            if (!d.exists()) d.mkdirs()
            val f = file(context, url)
            // 临时文件名唯一：同一张图被两处同时下载时不会互相写坏半成品
            val tmp = File(d, f.name + "." + System.nanoTime() + ".tmp")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(f)) {
                    f.writeBytes(bytes)
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
            f.setLastModified(System.currentTimeMillis())
            trim(context)
        }
    }

    fun markUsed(context: Context, url: String) {
        runCatching { file(context, url).setLastModified(System.currentTimeMillis()) }
    }

    private fun trim(context: Context) {
        val all = dir(context).listFiles { f -> f.isFile } ?: return
        // 清理异常退出残留的半成品临时文件（超过 1 小时）
        val now = System.currentTimeMillis()
        all.filter { it.name.endsWith(".tmp") && now - it.lastModified() > 60 * 60_000L }
            .forEach { runCatching { it.delete() } }
        val files = all.filter { !it.name.endsWith(".tmp") }
        var total = files.sumOf { it.length() }
        if (total <= MAX_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total > MAX_BYTES) {
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }
}

private fun loadRemoteBitmap(context: Context, url: String, targetWidthPx: Int): ImageBitmap? {
    // 1) 磁盘缓存命中的直接用，不再联网
    val cached = RemoteDiskCache.read(context, url)
    if (cached != null) {
        val bmp = decodeRemoteBytes(cached, targetWidthPx)
        if (bmp != null) {
            RemoteDiskCache.markUsed(context, url)
            return bmp
        }
        // 缓存文件损坏：删掉重新下载（write 会覆盖）
    }
    // 2) 网络下载 → 落盘（原始字节）→ 解码
    val bytes = httpDownloadImage(url) ?: return null
    RemoteDiskCache.write(context, url, bytes)
    return decodeRemoteBytes(bytes, targetWidthPx)
}

private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024

private fun httpDownloadImage(url: String): ByteArray? {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 15000
        requestMethod = "GET"
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) SkyDailyHelper/1.0")
        setRequestProperty("Accept", "image/*,*/*;q=0.8")
    }
    try {
        if (conn.responseCode !in 200..299) return null
        return conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                // 异常的巨型响应直接放弃，避免把内存撑爆
                if (total > MAX_IMAGE_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    } finally {
        conn.disconnect()
    }
}

/**
 * 按目标宽度降采样。除最长边 3600px 外，再给解码后位图设一个面积上限：
 * 超长攻略图（窄而高）即使 sample 仍很小，也按面积上限再压一档，避免解码后位图撑爆内存。
 * RGB_565 省一半内存。
 */
private fun decodeRemoteBytes(bytes: ByteArray, targetWidthPx: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while (w / (sample * 2) >= targetWidthPx || maxOf(w, h) / (sample * 2) >= 3600) sample *= 2
    // 面积上限：约 1600×1600（像素），超长图再降一档
    val areaLimit = 1600 * 1600
    while (w.toLong() * h.toLong() / (sample * sample) > areaLimit) sample *= 2
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap() }
        .getOrNull()
}

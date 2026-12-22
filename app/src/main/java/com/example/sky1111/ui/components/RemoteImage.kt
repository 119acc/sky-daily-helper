package com.example.sky1111.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 远程图片（零第三方依赖）：HttpURLConnection 下载 → BitmapFactory 降采样解码 → 内存 LRU。
 * 加载中显示底色占位（同尺寸，避免卡片高度跳动）；加载失败整块不渲染。
 */
@Composable
fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetWidthPx: Int = 720,
    contentDescription: String? = null
) {
    val state by produceState<RemoteImageState>(
        initialValue = RemoteBitmapCache.get(url)?.let { RemoteImageState.Ok(it) } ?: RemoteImageState.Loading,
        key1 = url
    ) {
        if (value is RemoteImageState.Ok || url.isBlank()) return@produceState
        val bmp = withContext(Dispatchers.IO) {
            runCatching { decodeRemoteBitmap(url, targetWidthPx) }.getOrNull()
        }
        if (bmp != null) {
            RemoteBitmapCache.put(url, bmp)
            value = RemoteImageState.Ok(bmp)
        } else {
            value = RemoteImageState.Failed
        }
    }
    when (val s = state) {
        is RemoteImageState.Ok -> Image(
            bitmap = s.bmp,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
        RemoteImageState.Loading -> Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
        )
        RemoteImageState.Failed -> Unit
    }
}

private sealed interface RemoteImageState {
    data object Loading : RemoteImageState
    data class Ok(val bmp: ImageBitmap) : RemoteImageState
    data object Failed : RemoteImageState
}

private object RemoteBitmapCache {
    private val lru = object : LruCache<String, ImageBitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun get(url: String): ImageBitmap? = runCatching { lru.get(url) }.getOrNull()
    fun put(url: String, bmp: ImageBitmap) {
        runCatching { lru.put(url, bmp) }
    }
}

private fun decodeRemoteBitmap(url: String, targetWidthPx: Int): ImageBitmap? {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 12000
        requestMethod = "GET"
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) SkyDailyHelper/1.0")
        setRequestProperty("Accept", "image/*,*/*;q=0.8")
    }
    try {
        if (conn.responseCode !in 200..299) return null
        val bytes = conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            input.copyTo(out)
            out.toByteArray()
        }
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= targetWidthPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    } finally {
        conn.disconnect()
    }
}

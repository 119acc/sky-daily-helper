package com.example.sky1111.ui.today

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.sin

private const val PI_F = 3.1415927f

/**
 * 4 张自制插画头图（按日期确定性轮换，禁用游戏截图/官方素材）。
 * 夜空 → 雨林黄昏 → 雪山极光 → 清晨云海，以 Asia/Shanghai 日期的天数 mod 4。
 * 动态版：星光呼吸、极光流转、云海漂移、暖光浮动——减少动效时全部静止。
 */
private enum class ArtScene(val desc: String) {
    NightSky("夜空下，光之子与点点星光相伴"),
    RainforestDusk("雨林黄昏，暖光穿过树冠"),
    SnowAurora("雪山之上，极光流转"),
    MorningClouds("清晨云海，阳光洒向群山")
}

private fun sceneFor(date: LocalDate): ArtScene =
    ArtScene.entries[((date.toEpochDay() % 4) + 4).toInt() % 4]

@Composable
fun HeaderArt(date: LocalDate, modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    val scene = sceneFor(date)
    val infinite = rememberInfiniteTransition(label = "headerArt")
    // 0..1 的循环相位；reduceMotion 时用固定值，画面完全静止
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart),
        label = "artPhase"
    )
    val p = if (reduceMotion) 0.22f else phase

    // 无障碍：插画整体说明文字
    Canvas(modifier = modifier.fillMaxWidth(), contentDescription = scene.desc) {
        when (scene) {
            ArtScene.NightSky -> drawNightSky(p)
            ArtScene.RainforestDusk -> drawRainforestDusk(p)
            ArtScene.SnowAurora -> drawSnowAurora(p)
            ArtScene.MorningClouds -> drawMorningClouds(p)
        }
    }
}

/** 相位 → 平滑的 0..1 正弦呼吸 */
private fun breath(p: Float, offset: Float = 0f): Float =
    ((sin((p + offset) * 2f * PI_F) + 1f) / 2f)

private fun DrawScope.drawNightSky(p: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF10143A), Color(0xFF2B2F6B), Color(0xFF4A3C7A))))
    val stars = listOf(
        0.08f to 0.18f, 0.22f to 0.32f, 0.35f to 0.12f, 0.51f to 0.24f,
        0.66f to 0.15f, 0.78f to 0.3f, 0.9f to 0.2f, 0.15f to 0.5f, 0.58f to 0.44f,
        0.44f to 0.08f, 0.72f to 0.46f, 0.94f to 0.4f
    )
    stars.forEachIndexed { i, (x, y) ->
        val twinkle = 0.45f + 0.55f * breath(p, i * 0.13f)
        val r = (if (i % 3 == 0) 3.5f else 2f) * (0.8f + 0.3f * twinkle)
        drawCircle(Color(0xFFFFF6D8).copy(alpha = twinkle), r, Offset(size.width * x, size.height * y))
    }
    // 月亮 + 呼吸光晕
    val moon = Offset(size.width * 0.82f, size.height * 0.28f)
    drawCircle(Color(0xFFFFFBEA).copy(alpha = 0.12f + 0.12f * breath(p)), 34f, moon)
    drawCircle(Color(0xFFFFFBEA), 22f, moon)
    drawCircle(Color(0xFF1B1F52), 20f, Offset(size.width * 0.84f, size.height * 0.24f))
    drawMountain(Color(0xFF0B0E2A), 0.78f, 0.62f)
    drawMountain(Color(0xFF07091C), 0.9f, 0.74f)
}

private fun DrawScope.drawRainforestDusk(p: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFF2A65A), Color(0xFFE07A5F), Color(0xFF6B4A6B))))
    val sun = Offset(size.width * 0.7f, size.height * 0.42f)
    drawCircle(Color(0xFFFFD9A0).copy(alpha = 0.18f + 0.14f * breath(p)), 52f, sun)
    drawCircle(Color(0xFFFFD9A0), 34f, sun)
    // 树冠层：随时间轻微明暗浮动
    for (i in 0..5) {
        val x = size.width * (i / 5f)
        val h = size.height * (0.35f + (i % 3) * 0.12f)
        val shade = 0.9f + 0.1f * breath(p, i * 0.2f)
        drawRoundRect(
            Color(0xFF2E4A32).copy(alpha = shade),
            topLeft = Offset(x - 26f, size.height - h),
            size = Size(52f, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(26f, 26f)
        )
    }
    drawRect(Color(0x33213A22), topLeft = Offset(0f, size.height * 0.5f), size = Size(size.width, size.height * 0.5f))
}

private fun DrawScope.drawSnowAurora(p: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF0A1F3C), Color(0xFF123C5A), Color(0xFF2E6E73))))
    // 极光带：控制点随相位横向流转
    val drift = (breath(p) - 0.5f) * size.width * 0.16f
    val glow = 0.55f + 0.45f * breath(p, 0.25f)
    val aurora = Path().apply {
        moveTo(0f, size.height * 0.18f)
        quadraticTo(size.width * 0.3f + drift, size.height * 0.05f, size.width * 0.55f + drift, size.height * 0.22f)
        quadraticTo(size.width * 0.8f + drift, size.height * 0.4f, size.width, size.height * 0.16f)
        lineTo(size.width, size.height * 0.42f)
        quadraticTo(size.width * 0.75f + drift, size.height * 0.6f, size.width * 0.5f + drift, size.height * 0.42f)
        quadraticTo(size.width * 0.25f + drift, size.height * 0.3f, 0f, size.height * 0.5f)
        close()
    }
    drawPath(aurora, Brush.verticalGradient(listOf(Color(0x8864E8B0).copy(alpha = glow), Color(0x0064E8B0))))
    // 极光里几点微光
    for (i in 0..3) {
        val x = size.width * (0.2f + i * 0.2f) + drift
        val y = size.height * (0.14f + 0.06f * breath(p, i * 0.2f))
        drawCircle(Color(0xAAFFFFFF), 1.8f, Offset(x, y))
    }
    drawSnowMountain()
}

private fun DrawScope.drawMorningClouds(p: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFA8D8E8), Color(0xFFF6D9A8), Color(0xFFF3ECD9))))
    val sun = Offset(size.width * 0.24f, size.height * 0.32f)
    drawCircle(Color(0xFFFFF0C8).copy(alpha = 0.2f + 0.12f * breath(p)), 46f, sun)
    drawCircle(Color(0xFFFFF0C8), 30f, sun)
    // 云海：整体缓慢横向漂移
    val drift = (breath(p) - 0.5f) * 18f
    for (i in 0..6) {
        val cx = size.width * (i / 6f) + drift
        val cy = size.height * (0.62f + (i % 2) * 0.08f)
        drawCircle(Color(0xFFFFFFFF), 40f, Offset(cx, cy), alpha = 0.85f)
        drawCircle(Color(0xFFFFFFFF), 28f, Offset(cx + 30f, cy + 6f), alpha = 0.8f)
    }
    drawMountain(Color(0xFF6E8A94), 0.85f, 0.5f)
}

private fun DrawScope.drawMountain(color: Color, peakX: Float, peakY: Float) {
    val path = Path().apply {
        moveTo(0f, size.height)
        lineTo(size.width * (peakX - 0.35f), size.height)
        lineTo(size.width * peakX, size.height * peakY)
        lineTo(size.width * (peakX + 0.35f), size.height)
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawSnowMountain() {
    val path = Path().apply {
        moveTo(0f, size.height)
        lineTo(size.width * 0.2f, size.height * 0.62f)
        lineTo(size.width * 0.42f, size.height * 0.82f)
        lineTo(size.width * 0.62f, size.height * 0.45f)
        lineTo(size.width * 0.82f, size.height * 0.78f)
        lineTo(size.width, size.height * 0.6f)
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, Color(0xFFDCE8F0))
    val cap = Path().apply {
        moveTo(size.width * 0.62f, size.height * 0.45f)
        lineTo(size.width * 0.55f, size.height * 0.56f)
        lineTo(size.width * 0.62f, size.height * 0.53f)
        lineTo(size.width * 0.69f, size.height * 0.57f)
        close()
    }
    drawPath(cap, Color.White)
}

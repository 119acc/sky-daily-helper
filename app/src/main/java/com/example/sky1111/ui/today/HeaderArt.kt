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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin

private const val TAU = 6.2831855f

/**
 * 4 张自制插画头图（按日期确定性轮换，禁用游戏截图/官方素材）。
 * 星夜草原 → 雨林黄昏 → 雪山极光 → 清晨云海，以 Asia/Shanghai 日期的天数 mod 4。
 * 所有尺寸按画布宽高的比例换算（适配任意分辨率），动态版：星光呼吸、星云/极光/云海/萤火漂移，
 * 减少动效时全部静止。画面左上/中上留给主景，底部压暗后叠日期文字，右上留给状态标签。
 */
private enum class ArtScene(val desc: String) {
    NightSky("星夜草原，银河与萤火相伴"),
    RainforestDusk("雨林黄昏，暖光穿过树冠"),
    SnowAurora("雪山之夜，极光在天际流转"),
    MorningClouds("清晨云海，朝阳越过群山")
}

private fun sceneFor(date: LocalDate): ArtScene =
    ArtScene.entries[((date.toEpochDay() % 4) + 4).toInt() % 4]

@Composable
fun HeaderArt(date: LocalDate, modifier: Modifier = Modifier, reduceMotion: Boolean = false, active: Boolean = true) {
    val scene = sceneFor(date)
    val running = !reduceMotion && active
    val infinite = rememberInfiniteTransition(label = "headerArt")
    // 0..1 的慢循环相位；reduceMotion 或后台时用固定值，画面完全静止
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart),
        label = "artPhase"
    )
    val p = if (running) phase else 0.22f
    Canvas(modifier = modifier.fillMaxWidth(), contentDescription = scene.desc) {
        when (scene) {
            ArtScene.NightSky -> drawNightSky(p)
            ArtScene.RainforestDusk -> drawRainforestDusk(p)
            ArtScene.SnowAurora -> drawSnowAurora(p)
            ArtScene.MorningClouds -> drawMorningClouds(p)
        }
    }
}

// ---------------- 通用绘制工具 ----------------

/** 相位 → 正弦波（-1..1） */
private fun wave(p: Float, offset: Float = 0f): Float = sin((p + offset) * TAU)

/** 相位 → 平滑的 0..1 呼吸 */
private fun breath(p: Float, offset: Float = 0f): Float = (wave(p, offset) + 1f) * 0.5f

/** 柔光：径向渐变圆（大半径低透明度，用于太阳/月亮/萤火光晕） */
private fun DrawScope.glow(center: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0f || radius <= 0f) return
    val a = alpha.coerceIn(0f, 1f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = a),
            0.45f to color.copy(alpha = a * 0.42f),
            1f to color.copy(alpha = 0f),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

/**
 * 山脊 / 地平线剪影：points 为 (x 比例, y 比例) 从左到右的脊线控制点。
 * smooth=true 用二次曲线过中点（柔和山丘 / 云坡），false 为折线（尖峭雪山）。
 * 自动向下封底到画布底部。
 */
private fun DrawScope.ridge(points: List<Pair<Float, Float>>, smooth: Boolean = true): Path {
    val w = size.width
    val h = size.height
    val path = Path()
    val first = points.first()
    path.moveTo(-w * 0.03f, h)
    path.lineTo(first.first * w, first.second * h)
    if (smooth && points.size > 2) {
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            path.quadraticTo(
                prev.first * w, prev.second * h,
                (prev.first + cur.first) * 0.5f * w, (prev.second + cur.second) * 0.5f * h
            )
        }
        val last = points.last()
        path.lineTo(last.first * w, last.second * h)
    } else {
        for (i in 1 until points.size) path.lineTo(points[i].first * w, points[i].second * h)
    }
    path.lineTo(w * 1.03f, h)
    path.close()
    return path
}

/** 雪山雪顶：沿尖峰两侧山坡取一小段，填白色（永远落在山体轮廓内） */
private fun DrawScope.snowCap(points: List<Pair<Float, Float>>, idx: Int, color: Color, depth: Float = 0.30f) {
    if (idx <= 0 || idx >= points.size - 1) return
    val w = size.width
    val h = size.height
    val peak = points[idx]
    val left = points[idx - 1]
    val right = points[idx + 1]
    val lx = peak.first + (left.first - peak.first) * depth
    val ly = peak.second + (left.second - peak.second) * depth
    val rx = peak.first + (right.first - peak.first) * depth
    val ry = peak.second + (right.second - peak.second) * depth
    // 雪线中间略微下垂成锯齿
    val mx = (lx + rx) * 0.5f + (rx - lx) * 0.06f
    val my = (ly + ry) * 0.5f + (if (peak.second < 0.6f) 0.018f else 0.012f)
    val path = Path().apply {
        moveTo(peak.first * w, peak.second * h)
        lineTo(lx * w, ly * h)
        lineTo(mx * w, my * h)
        lineTo(rx * w, ry * h)
        close()
    }
    drawPath(path, color)
}

/** 满天星斗：确定性布点（不依赖随机数，每次绘制位置稳定）+ 呼吸闪烁 */
private fun DrawScope.starField(p: Float, count: Int, seed: Int, maxY: Float, baseAlpha: Float = 0.9f) {
    val w = size.width
    val h = size.height
    for (i in 0 until count) {
        val fx = ((i * 73 + seed * 31) % 1000) / 1000f
        val fy = (((i * 197 + seed * 57) % 1000) / 1000f) * maxY
        val big = i % 7 == 0
        val tw = 0.35f + 0.65f * breath(p, i * 0.083f)
        val r = (if (big) 0.0038f else 0.0019f) * w
        val c = if (i % 5 == 0) Color(0xFFC9DBFF) else Color(0xFFFFF3D6)
        val center = Offset(fx * w, fy * h)
        if (big) {
            glow(center, r * 5.5f, c, 0.36f * tw * baseAlpha)
        }
        drawCircle(c.copy(alpha = (tw * baseAlpha).coerceIn(0f, 1f)), r, center)
    }
}

/** 萤火 / 光点：从下往上缓缓漂浮，路径中段最亮、两端淡出 */
private fun DrawScope.fireflies(p: Float, count: Int, color: Color, seed: Int, yBase: Float = 0.86f, yRange: Float = 0.34f) {
    val w = size.width
    val h = size.height
    for (i in 0 until count) {
        val fx = 0.06f + (((i * 149 + seed * 41) % 1000) / 1000f) * 0.88f
        val t = ((p + i * 0.137f + seed * 0.03f) % 1f + 1f) % 1f
        val fy = yBase - t * yRange + 0.02f * sin(t * TAU + i)
        val a = sin(t * PI.toFloat()).coerceIn(0f, 1f)
        val r = w * (0.0032f + 0.0014f * (i % 3))
        val center = Offset((fx + 0.025f * sin(t * TAU + i * 2.1f)) * w, fy * h)
        glow(center, r * 5.5f, color, 0.50f * a)
        drawCircle(color.copy(alpha = 0.95f * a), r, center)
    }
}

// ---------------- 场景一：星夜草原 ----------------

private fun DrawScope.drawNightSky(p: Float) {
    val w = size.width
    val h = size.height
    drawRect(
        Brush.verticalGradient(
            0f to Color(0xFF070B24),
            0.42f to Color(0xFF131A48),
            0.72f to Color(0xFF272C68),
            1f to Color(0xFF423D7A)
        )
    )
    // 斜向星云带（左下 → 右上），一簇柔光叠成银河
    val bandShift = wave(p, 0.10f) * w * 0.008f
    for (i in 0..6) {
        val t = i / 6f
        val cx = w * (0.10f + t * 0.84f) + bandShift
        val cy = h * (0.86f - t * 0.66f)
        val col = if (i % 2 == 0) Color(0xFF6E7BFF) else Color(0xFF9A7BFF)
        glow(Offset(cx, cy), w * 0.22f, col, 0.10f + 0.05f * breath(p, i * 0.15f))
    }
    // 银河里的细碎星尘
    for (i in 0..36) {
        val t = i / 36f
        val fx = 0.08f + t * 0.86f + 0.006f * sin(p * TAU + i)
        val fy = 0.88f - t * 0.70f + (((i * 53) % 11) - 5) * 0.007f
        val a = (0.22f + 0.50f * breath(p, i * 0.11f)).coerceIn(0f, 1f)
        drawCircle(Color(0xFFDCE6FF).copy(alpha = a), w * 0.0016f, Offset(fx * w, fy * h))
    }
    starField(p, count = 58, seed = 7, maxY = 0.70f)

    // 流星：每轮相位划过一颗
    val shoot = ((p + 0.08f) % 1f) / 0.15f
    if (shoot in 0f..1f) {
        val fade = sin(shoot * PI.toFloat()).coerceIn(0f, 1f)
        val sx = w * (0.44f + shoot * 0.22f)
        val sy = h * (0.06f + shoot * 0.15f)
        val len = w * 0.10f
        drawLine(
            brush = Brush.linearGradient(
                0f to Color.Transparent,
                1f to Color(0xFFFFF6D8).copy(alpha = 0.90f * fade),
                start = Offset(sx - len, sy - len * 0.55f),
                end = Offset(sx, sy)
            ),
            start = Offset(sx - len, sy - len * 0.55f),
            end = Offset(sx, sy),
            strokeWidth = w * 0.0042f,
            cap = StrokeCap.Round
        )
    }

    // 月亮（左上，满月带双层光晕与淡淡的月海阴影）
    val moon = Offset(w * 0.235f, h * 0.30f)
    val moonPulse = 0.85f + 0.15f * breath(p, 0.20f)
    glow(moon, w * 0.36f, Color(0xFFB9CCFF), 0.24f * moonPulse)
    glow(moon, w * 0.16f, Color(0xFFFFF4D2), 0.52f * moonPulse)
    drawCircle(Color(0xFFFFF9E4), w * 0.060f, moon)
    drawCircle(Color(0xFFE9DFC4).copy(alpha = 0.45f), w * 0.014f, Offset(moon.x - w * 0.020f, moon.y - h * 0.014f))
    drawCircle(Color(0xFFE9DFC4).copy(alpha = 0.35f), w * 0.010f, Offset(moon.x + w * 0.016f, moon.y + h * 0.018f))
    drawCircle(Color(0xFFE9DFC4).copy(alpha = 0.30f), w * 0.007f, Offset(moon.x + w * 0.022f, moon.y - h * 0.022f))

    // 远山三层（越近越深，带垂直渐变和空气透视）
    drawPath(
        ridge(listOf(0.00f to 0.66f, 0.14f to 0.59f, 0.30f to 0.64f, 0.48f to 0.55f, 0.66f to 0.63f, 0.84f to 0.57f, 1.00f to 0.63f)),
        Brush.verticalGradient(
            0f to Color(0xFF313A80),
            1f to Color(0xFF1D2458),
            startY = h * 0.52f,
            endY = h
        )
    )
    drawPath(
        ridge(listOf(0.00f to 0.75f, 0.18f to 0.68f, 0.36f to 0.73f, 0.56f to 0.66f, 0.74f to 0.72f, 0.90f to 0.67f, 1.00f to 0.71f)),
        Brush.verticalGradient(
            0f to Color(0xFF1A2052),
            1f to Color(0xFF10143C),
            startY = h * 0.64f,
            endY = h
        )
    )
    drawPath(
        ridge(listOf(0.00f to 0.85f, 0.22f to 0.79f, 0.44f to 0.85f, 0.64f to 0.80f, 0.84f to 0.85f, 1.00f to 0.82f)),
        Brush.verticalGradient(
            0f to Color(0xFF0B102E),
            1f to Color(0xFF050816),
            startY = h * 0.76f,
            endY = h
        )
    )

    // 前景草坡剪影
    val ground = Path().apply {
        moveTo(-w * 0.03f, h)
        lineTo(-w * 0.03f, h * 0.91f)
        quadraticTo(w * 0.22f, h * 0.855f, w * 0.48f, h * 0.905f)
        quadraticTo(w * 0.74f, h * 0.95f, w * 1.03f, h * 0.885f)
        lineTo(w * 1.03f, h)
        close()
    }
    drawPath(
        ground,
        Brush.verticalGradient(0f to Color(0xFF090D21), 1f to Color(0xFF03050E), startY = h * 0.85f, endY = h)
    )
    // 草叶：贴着草坡的细弧，随风轻摆
    val sway = wave(p, 0.30f) * w * 0.006f
    for (i in 0..24) {
        val fx = 0.015f + i * 0.042f
        val bx = w * fx
        val baseY = h * (0.906f - 0.022f * sin(i * 1.7f))
        val bladeH = h * (0.042f + 0.030f * (i % 3))
        val tipX = bx + sway * (if (i % 2 == 0) 1f else -1f)
        val blade = Path().apply {
            moveTo(bx, baseY)
            quadraticTo(bx + (tipX - bx) * 0.35f, baseY - bladeH * 0.62f, tipX, baseY - bladeH)
        }
        drawPath(blade, Color(0xFF080C20), style = Stroke(width = w * 0.0055f, cap = StrokeCap.Round))
    }

    // 萤火缓缓上浮
    fireflies(p, count = 12, color = Color(0xFFFFE08A), seed = 3)
}

// ---------------- 场景二：雨林黄昏 ----------------

private fun DrawScope.drawRainforestDusk(p: Float) {
    val w = size.width
    val h = size.height
    drawRect(
        Brush.verticalGradient(
            0f to Color(0xFF2B1C50),
            0.28f to Color(0xFF753D6C),
            0.50f to Color(0xFFD46A60),
            0.66f to Color(0xFFF5A55A),
            0.78f to Color(0xFFFFD08C),
            1f to Color(0xFF2A1A30)
        )
    )
    // 落日
    val sun = Offset(w * 0.64f, h * 0.53f)
    val pulse = 0.88f + 0.12f * breath(p, 0.15f)
    glow(sun, w * 0.55f, Color(0xFFFFC978), 0.40f * pulse)
    glow(sun, w * 0.26f, Color(0xFFFFE6B0), 0.55f * pulse)
    drawCircle(Color(0xFFFFF3D0), w * 0.068f, sun)
    drawCircle(Color(0xFFFFFBEC), w * 0.048f, sun)

    // 晚霞云带
    val cloudDrift = wave(p, 0.20f) * w * 0.012f
    for (i in 0 until 6) {
        val fx = w * (0.10f + i * 0.16f) + cloudDrift * (if (i % 2 == 0) 1f else -0.7f)
        val fy = h * (0.22f + (i % 3) * 0.11f)
        val cw = w * (0.28f + 0.06f * (i % 2))
        val ch = h * 0.034f
        drawOval(
            color = if (i % 2 == 0) Color(0xFFFFB48C).copy(alpha = 0.28f) else Color(0xFFFFE2BC).copy(alpha = 0.24f),
            topLeft = Offset(fx - cw / 2f, fy),
            size = Size(cw, ch)
        )
    }

    // 雾化远林（两层山脊 + 林冠圆团）
    drawPath(
        ridge(listOf(0.00f to 0.67f, 0.16f to 0.63f, 0.34f to 0.66f, 0.52f to 0.62f, 0.70f to 0.65f, 0.88f to 0.61f, 1.00f to 0.64f)),
        Brush.verticalGradient(
            0f to Color(0xFF8F4C6C).copy(alpha = 0.85f),
            1f to Color(0xFF5C3159),
            startY = h * 0.58f,
            endY = h
        )
    )
    drawPath(
        ridge(listOf(0.00f to 0.73f, 0.18f to 0.67f, 0.38f to 0.71f, 0.58f to 0.65f, 0.78f to 0.70f, 1.00f to 0.66f)),
        Brush.verticalGradient(
            0f to Color(0xFF4C2B54),
            1f to Color(0xFF2B1939),
            startY = h * 0.63f,
            endY = h
        )
    )
    for (i in 0..13) {
        val cx = w * (i / 13f) + w * 0.02f
        val r = w * (0.042f + 0.018f * ((i * 7) % 3))
        drawCircle(Color(0xFF3A2046), r, Offset(cx, h * (0.668f - 0.02f * (i % 3))))
    }

    // 穿过树冠的斜向光束
    val rayAlpha = 0.10f + 0.05f * breath(p, 0.25f)
    for (i in 0..2) {
        val ray = Path().apply {
            moveTo(sun.x - w * 0.02f + i * w * 0.032f, sun.y)
            lineTo(sun.x - w * 0.34f + i * w * 0.055f, h * 1.03f)
            lineTo(sun.x - w * 0.20f + i * w * 0.055f, h * 1.03f)
            lineTo(sun.x + w * 0.018f + i * w * 0.022f, sun.y)
            close()
        }
        drawPath(
            ray,
            Brush.verticalGradient(
                0f to Color(0xFFFFE2A8).copy(alpha = rayAlpha),
                1f to Color(0xFFFFE2A8).copy(alpha = rayAlpha * 0.12f),
                startY = sun.y,
                endY = h
            )
        )
    }

    // 两侧前景树干（上细下粗，略微内倾）
    val trunkColor = Color(0xFF1B1128)
    listOf(
        listOf(0.085f, 0.030f, 0.075f, 0.012f),
        listOf(0.925f, 0.026f, 0.060f, -0.014f)
    ).forEach { t ->
        val cx = w * t[0]
        val topW = w * t[1]
        val bottomW = w * t[2]
        val lean = w * t[3]
        val path = Path().apply {
            moveTo(cx - bottomW * 0.5f, h * 1.03f)
            lineTo(cx - topW * 0.5f + lean, -h * 0.05f)
            lineTo(cx + topW * 0.5f + lean, -h * 0.05f)
            lineTo(cx + bottomW * 0.5f, h * 1.03f)
            close()
        }
        drawPath(path, trunkColor)
    }

    // 上方左右垂入的树冠与藤蔓
    val canopy = Color(0xFF160E24)
    listOf(
        -0.02f to -0.08f, 0.07f to -0.03f, 0.15f to 0.05f, 0.04f to 0.09f,
        1.02f to -0.08f, 0.93f to -0.03f, 0.85f to 0.05f, 0.96f to 0.09f
    ).forEachIndexed { i, (fx, fy) ->
        drawCircle(canopy, w * (0.105f - 0.012f * (i % 3)), Offset(w * fx, h * fy))
    }
    for (i in 0..4) {
        val startX = w * (0.07f + i * 0.042f)
        val len = h * (0.28f + 0.10f * (i % 3))
        val drift = wave(p, 0.20f + i * 0.07f) * w * 0.008f
        val vine = Path().apply {
            moveTo(startX, -h * 0.03f)
            quadraticTo(startX - w * 0.02f + drift, len * 0.55f, startX + drift, len)
        }
        drawPath(vine, Color(0xFF150E22), style = Stroke(width = w * 0.0055f, cap = StrokeCap.Round))
        drawCircle(canopy, w * 0.013f, Offset(startX + drift, len))
    }
    for (i in 0..2) {
        val startX = w * (0.90f - i * 0.04f)
        val len = h * (0.24f + 0.08f * (i % 2))
        val drift = wave(p, 0.40f + i * 0.09f) * w * 0.007f
        val vine = Path().apply {
            moveTo(startX, -h * 0.03f)
            quadraticTo(startX + w * 0.015f + drift, len * 0.5f, startX + drift, len)
        }
        drawPath(vine, Color(0xFF150E22), style = Stroke(width = w * 0.005f, cap = StrokeCap.Round))
    }

    // 底部前景蕨叶剪影（左右两丛，把视线引向中间落日）
    for (side in 0..1) {
        val baseX = if (side == 0) w * 0.02f else w * 0.98f
        val dir = if (side == 0) 1f else -1f
        for (i in 0..4) {
            val len = w * (0.24f - i * 0.028f)
            val ex = baseX + dir * len
            val ey = h * (0.74f + i * 0.06f)
            val leaf = Path().apply {
                moveTo(baseX, h * 1.03f)
                quadraticTo(baseX + dir * len * 0.45f, h * (0.78f + i * 0.045f), ex, ey)
                quadraticTo(baseX + dir * len * 0.28f, h * (0.92f + i * 0.02f), baseX, h * 1.03f)
                close()
            }
            drawPath(leaf, Color(0xFF120B1E))
        }
    }

    fireflies(p, count = 10, color = Color(0xFFFFD98A), seed = 9, yBase = 0.88f, yRange = 0.40f)
}

// ---------------- 场景三：雪山极光 ----------------

private fun DrawScope.drawSnowAurora(p: Float) {
    val w = size.width
    val h = size.height
    drawRect(
        Brush.verticalGradient(
            0f to Color(0xFF050B22),
            0.36f to Color(0xFF0B2142),
            0.64f to Color(0xFF123F5B),
            0.84f to Color(0xFF236C78),
            1f to Color(0xFF0E2E44)
        )
    )
    starField(p, count = 44, seed = 11, maxY = 0.58f, baseAlpha = 0.82f)

    // 极光三层光幕（不同高度/颜色/透明度，相位错开）
    drawAuroraCurtain(p, phaseShift = 0.00f, yBase = 0.15f, amp = 0.050f,
        colorTop = Color(0xFF6BF5B8), colorBottom = Color(0xFF39A9F0), alpha = 0.50f)
    drawAuroraCurtain(p, phaseShift = 0.30f, yBase = 0.26f, amp = 0.055f,
        colorTop = Color(0xFF8E8CFF), colorBottom = Color(0xFF45D6E8), alpha = 0.34f)
    drawAuroraCurtain(p, phaseShift = 0.62f, yBase = 0.36f, amp = 0.038f,
        colorTop = Color(0xFF5BF0C8), colorBottom = Color(0xFF6A7BFF), alpha = 0.22f)

    // 地平线附近的极光映光
    glow(Offset(w * 0.50f, h * 0.56f), w * 0.72f, Color(0xFF4FE0C0), 0.18f)

    // 远处雪山（浅蓝，带雪顶）
    val farPeaks = listOf(
        0.00f to 0.64f, 0.08f to 0.56f, 0.17f to 0.63f, 0.28f to 0.47f, 0.39f to 0.61f,
        0.50f to 0.50f, 0.62f to 0.62f, 0.74f to 0.46f, 0.86f to 0.60f, 0.95f to 0.53f, 1.00f to 0.60f
    )
    drawPath(
        ridge(farPeaks, smooth = false),
        Brush.verticalGradient(
            0f to Color(0xFFB9DCF2),
            0.45f to Color(0xFF6FA3C7),
            1f to Color(0xFF3B6488),
            startY = h * 0.44f,
            endY = h * 0.80f
        )
    )
    snowCap(farPeaks, 3, Color(0xFFEFF9FF).copy(alpha = 0.88f))
    snowCap(farPeaks, 5, Color(0xFFEFF9FF).copy(alpha = 0.82f))
    snowCap(farPeaks, 7, Color(0xFFEFF9FF).copy(alpha = 0.88f))

    // 近处雪山（深蓝，雪顶更实）
    val nearPeaks = listOf(
        0.00f to 0.80f, 0.12f to 0.70f, 0.24f to 0.81f, 0.38f to 0.66f,
        0.52f to 0.79f, 0.66f to 0.68f, 0.80f to 0.81f, 0.92f to 0.72f, 1.00f to 0.78f
    )
    drawPath(
        ridge(nearPeaks, smooth = false),
        Brush.verticalGradient(
            0f to Color(0xFF2C5679),
            0.5f to Color(0xFF16304C),
            1f to Color(0xFF0A1B2E),
            startY = h * 0.66f,
            endY = h
        )
    )
    snowCap(nearPeaks, 1, Color(0xFFE3F3FF).copy(alpha = 0.85f))
    snowCap(nearPeaks, 3, Color(0xFFE3F3FF).copy(alpha = 0.90f))
    snowCap(nearPeaks, 5, Color(0xFFE3F3FF).copy(alpha = 0.88f))
    snowCap(nearPeaks, 7, Color(0xFFE3F3FF).copy(alpha = 0.85f))

    // 左侧山脊上的松树剪影
    for (i in 0..2) {
        val tx = w * (0.055f + i * 0.042f)
        val ty = h * (0.855f - i * 0.018f)
        val th = h * (0.115f - i * 0.012f)
        val tw = w * 0.018f
        drawPath(
            Path().apply {
                moveTo(tx, ty - th)
                lineTo(tx - tw, ty)
                lineTo(tx + tw, ty)
                close()
            },
            Color(0xFF081726)
        )
    }

    // 前景雪坡
    val snowGround = Path().apply {
        moveTo(-w * 0.03f, h)
        lineTo(-w * 0.03f, h * 0.90f)
        quadraticTo(w * 0.26f, h * 0.85f, w * 0.52f, h * 0.905f)
        quadraticTo(w * 0.78f, h * 0.95f, w * 1.03f, h * 0.89f)
        lineTo(w * 1.03f, h)
        close()
    }
    drawPath(
        snowGround,
        Brush.verticalGradient(
            0f to Color(0xFF8FB8D6),
            0.35f to Color(0xFF4E7CA0),
            1f to Color(0xFF1C3B58),
            startY = h * 0.84f,
            endY = h
        )
    )

    // 缓缓飘落的雪粒
    for (i in 0..15) {
        val fx = ((i * 127 + 19) % 100) / 100f
        val t = ((p + i * 0.11f) % 1f + 1f) % 1f
        val fy = 0.18f + t * 0.68f
        val a = (sin(t * PI.toFloat()).coerceIn(0f, 1f)) * 0.7f
        val r = w * (0.0018f + 0.0011f * (i % 3))
        drawCircle(
            Color.White.copy(alpha = a),
            r,
            Offset((fx + 0.018f * sin(t * TAU + i)) * w, fy * h)
        )
    }
}

/** 极光光幕：一条沿正弦波起伏的飘带 + 竖向光线纹理 */
private fun DrawScope.drawAuroraCurtain(
    p: Float,
    phaseShift: Float,
    yBase: Float,
    amp: Float,
    colorTop: Color,
    colorBottom: Color,
    alpha: Float
) {
    val w = size.width
    val h = size.height
    val t = p + phaseShift
    val samples = 26
    fun topFrac(fx: Float): Float =
        yBase + amp * sin(fx * TAU * 1.25f + t * TAU) + amp * 0.45f * sin(fx * TAU * 2.6f - t * TAU * 0.6f + 1.1f)

    fun thickFrac(fx: Float): Float =
        0.105f + 0.035f * sin(fx * TAU * 3.1f + t * TAU * 0.8f)

    val ribbon = Path()
    for (i in 0..samples) {
        val fx = -0.05f + (i / samples.toFloat()) * 1.10f
        val y = h * topFrac(fx)
        if (i == 0) ribbon.moveTo(fx * w, y) else ribbon.lineTo(fx * w, y)
    }
    for (i in samples downTo 0) {
        val fx = -0.05f + (i / samples.toFloat()) * 1.10f
        val y = h * (topFrac(fx) + thickFrac(fx))
        ribbon.lineTo(fx * w, y)
    }
    ribbon.close()
    val breathe = 0.70f + 0.30f * breath(p, phaseShift)
    drawPath(
        ribbon,
        Brush.verticalGradient(
            0f to colorTop.copy(alpha = alpha * breathe),
            0.5f to colorBottom.copy(alpha = alpha * 0.48f * breathe),
            1f to colorBottom.copy(alpha = 0f),
            startY = h * (yBase - amp),
            endY = h * (yBase + amp + 0.32f)
        )
    )
    // 光幕内的竖向光线（亮暗交替，随风轻摆）
    for (i in 0 until 30) {
        val fx = i / 29f
        val yTop = topFrac(fx) * h
        val rayH = h * (0.055f + 0.050f * (0.5f + 0.5f * sin(fx * 21f + t * TAU * 2f)))
        val a = ((0.06f + 0.10f * (0.5f + 0.5f * sin(fx * 13f - t * TAU))) * breathe).coerceIn(0f, 1f)
        drawLine(
            color = if (i % 3 == 0) Color(0xFFB8A6FF).copy(alpha = a * 0.9f) else colorTop.copy(alpha = a),
            start = Offset(fx * w, yTop + h * 0.004f),
            end = Offset(fx * w + wave(t, fx) * w * 0.007f, yTop + rayH),
            strokeWidth = w * 0.0042f,
            cap = StrokeCap.Round
        )
    }
}

// ---------------- 场景四：清晨云海 ----------------

private fun DrawScope.drawMorningClouds(p: Float) {
    val w = size.width
    val h = size.height
    drawRect(
        Brush.verticalGradient(
            0f to Color(0xFF2E5C8A),
            0.26f to Color(0xFF6296BC),
            0.48f to Color(0xFFA9C8D8),
            0.62f to Color(0xFFF3C48C),
            0.74f to Color(0xFFFCE3B8),
            1f to Color(0xFFE7B388)
        )
    )
    // 朝阳
    val sun = Offset(w * 0.62f, h * 0.47f)
    val pulse = 0.90f + 0.10f * breath(p, 0.20f)
    glow(sun, w * 0.62f, Color(0xFFFFD49A), 0.42f * pulse)
    glow(sun, w * 0.26f, Color(0xFFFFF0D0), 0.65f * pulse)
    drawCircle(Color(0xFFFFF8E7), w * 0.056f, sun)

    // 高空薄云
    val highDrift = wave(p, 0.10f) * w * 0.02f
    for (i in 0..4) {
        val fx = w * (0.10f + i * 0.21f) + highDrift * (if (i % 2 == 0) 1f else -0.6f)
        val fy = h * (0.11f + (i % 2) * 0.08f)
        drawOval(
            color = Color(0xFFFFF6EA).copy(alpha = 0.22f),
            topLeft = Offset(fx - w * 0.15f, fy),
            size = Size(w * 0.30f, h * 0.030f)
        )
        drawOval(
            color = Color(0xFFFFF6EA).copy(alpha = 0.16f),
            topLeft = Offset(fx - w * 0.10f, fy - h * 0.016f),
            size = Size(w * 0.20f, h * 0.022f)
        )
    }

    // 远山从云海中露出山尖
    val peaks = listOf(
        0.00f to 0.67f, 0.10f to 0.58f, 0.22f to 0.65f, 0.34f to 0.55f,
        0.48f to 0.64f, 0.62f to 0.56f, 0.78f to 0.65f, 0.90f to 0.59f, 1.00f to 0.64f
    )
    drawPath(
        ridge(peaks, smooth = false),
        Brush.verticalGradient(
            0f to Color(0xFFA6BDD2),
            1f to Color(0xFF708CA8),
            startY = h * 0.52f,
            endY = h * 0.76f
        )
    )
    snowCap(peaks, 1, Color.White.copy(alpha = 0.55f), depth = 0.26f)
    snowCap(peaks, 3, Color.White.copy(alpha = 0.60f), depth = 0.26f)
    snowCap(peaks, 5, Color.White.copy(alpha = 0.55f), depth = 0.26f)
    snowCap(peaks, 7, Color.White.copy(alpha = 0.50f), depth = 0.26f)

    // 云海三层：远层暖粉 → 中层奶白 → 前层亮白（体积感靠底部阴影）
    cloudBank(p, baseY = 0.655f, radiusF = 0.040f, color = Color(0xFFFFEEDC), shade = Color(0xFFF4C9A4),
        bottomShade = Color(0xFFF4C9A4), driftFrac = 0.012f, seed = 0.10f, solidBelow = false)
    cloudBank(p, baseY = 0.745f, radiusF = 0.058f, color = Color(0xFFFFF6EC), shade = Color(0xFFE9C7AA),
        bottomShade = Color(0xFFE3BFA6), driftFrac = 0.018f, seed = 0.37f, solidBelow = true)
    cloudBank(p, baseY = 0.865f, radiusF = 0.080f, color = Color(0xFFFFFCF6), shade = Color(0xFFD8C0BA),
        bottomShade = Color(0xFF7A6878), driftFrac = 0.024f, seed = 0.71f, solidBelow = true)

    // 飞鸟：远处几只，缓缓滑翔并轻扇翅膀
    for (i in 0..3) {
        val bx = w * (0.15f + i * 0.072f) + sin((p + i * 0.17f) * TAU) * w * 0.018f
        val by = h * (0.28f - i * 0.020f) + sin((p + i * 0.23f) * TAU * 1.3f) * h * 0.008f
        val wing = w * (0.016f - i * 0.0016f)
        val flap = 0.55f + 0.45f * (0.5f + 0.5f * sin((p + i * 0.3f) * TAU * 2f))
        val bird = Path().apply {
            moveTo(bx - wing, by - wing * 0.30f * flap)
            quadraticTo(bx - wing * 0.45f, by - wing * 0.70f * flap, bx, by)
            quadraticTo(bx + wing * 0.45f, by - wing * 0.70f * flap, bx + wing, by - wing * 0.34f * flap)
        }
        drawPath(bird, Color(0xFF3F5670).copy(alpha = 0.72f), style = Stroke(width = w * 0.0038f, cap = StrokeCap.Round))
    }
}

/**
 * 一排云团：沿水平方向按间距铺开圆团（带底部阴影），整体按相位缓慢左右漂移；
 * solidBelow=true 时下方用渐变填实成云海，避免露出天空。
 */
private fun DrawScope.cloudBank(
    p: Float,
    baseY: Float,
    radiusF: Float,
    color: Color,
    shade: Color,
    bottomShade: Color,
    driftFrac: Float,
    seed: Float,
    solidBelow: Boolean
) {
    val w = size.width
    val h = size.height
    val r = w * radiusF
    val cyBase = h * baseY
    val drift = sin((p + seed) * TAU) * w * driftFrac
    if (solidBelow) {
        drawRect(
            Brush.verticalGradient(0f to color, 1f to bottomShade, startY = cyBase, endY = h),
            topLeft = Offset(0f, cyBase),
            size = Size(w, h - cyBase)
        )
    }
    val spacing = r * 0.72f
    val count = (w / spacing).toInt() + 5
    for (i in -3..count) {
        val x = i * spacing + drift + (if (i % 2 == 0) 0f else spacing * 0.42f)
        val k = 0.78f + 0.26f * sin(i * 1.9f + seed * 7f)
        val rr = r * k
        val y = cyBase + r * 0.14f * sin(i * 1.3f + seed * 3f)
        drawCircle(shade, rr, Offset(x + rr * 0.08f, y + rr * 0.14f))
        drawCircle(color, rr, Offset(x, y - rr * 0.05f))
    }
}

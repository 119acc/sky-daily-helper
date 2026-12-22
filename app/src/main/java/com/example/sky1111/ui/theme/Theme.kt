package com.example.sky1111.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    // 亮态主色用深橙，保证橙字/图标/描边在白底上可读；填充按钮白字
    primary = LightPrimary,
    onPrimary = Color.White,
    secondary = CandleOrangeDim,
    primaryContainer = CandleOrange.copy(alpha = 0.14f),
    onPrimaryContainer = LightPrimary,
    background = Color.White,
    onBackground = Color(0xFF1A1A1A),
    surface = Color.White,
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFF4F4F5),
    onSurfaceVariant = Color(0xFF55555C),
    outline = Color(0xFFD8D8DC),
    error = ShardRed
)

private val DarkColorScheme = darkColorScheme(
    primary = CandleOrange,
    onPrimary = Color.Black,
    secondary = CandleOrangeDim,
    primaryContainer = CandleOrange.copy(alpha = 0.16f),
    onPrimaryContainer = CandleOrange,
    background = DarkBase,
    onBackground = Color(0xFFF2F2F2),
    surface = DarkCard,
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = DarkCard2,
    // 次级文字提亮：暗色底上保证正文级次要信息达到 WCAG AA（约 4.6:1）
    onSurfaceVariant = Color(0xFFBBBBC2),
    outline = Color(0xFF333338),
    error = ShardRed
)

/**
 * 页面底色：顶部一层极淡的烛光暖色逐渐过渡回纯白/纯黑，让页面不显得死白或死黑。
 * 只在页面最底层用一次，卡片仍是不透明纯白/深灰。
 */
@Composable
fun pageBackgroundBrush(): Brush {
    val dark = isSystemInDarkTheme()
    val bg = MaterialTheme.colorScheme.background
    val glow = CandleOrange.copy(alpha = if (dark) 0.10f else 0.07f)
    return Brush.verticalGradient(0f to glow, 0.30f to bg, 1f to bg)
}

@Composable
fun Sky1111Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

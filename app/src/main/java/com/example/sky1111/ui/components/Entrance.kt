package com.example.sky1111.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 屏幕级「错落入场」：首次进入时各卡片按 index 依次淡入上移，形成层叠浮现的质感。
 * 只在首次播放一次——滚动出屏再回来不会重播（played 后固定在终态）。
 * 系统开启「减少动效」时直接呈现终态。
 */
@Composable
fun rememberStaggerEntrance(reduce: Boolean): (Int) -> Modifier {
    val played = remember { mutableStateOf(false) }
    val progress = remember { mutableFloatStateOf(if (reduce) 1f else 0f) }
    LaunchedEffect(reduce) {
        if (reduce) {
            progress.value = 1f
            played.value = true
        } else {
            Animatable(0f).animateTo(1f, tween(780, easing = FastOutSlowInEasing)) {
                progress.value = value
            }
            played.value = true
        }
    }
    return { index ->
        Modifier.graphicsLayer {
            if (played.value) {
                alpha = 1f
                translationY = 0f
            } else {
                val local = ((progress.value - index * 0.07f) / 0.55f).coerceIn(0f, 1f)
                alpha = local
                translationY = (1f - local) * 18f
            }
        }
    }
}

package com.example.sky1111.ui.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.ui.theme.CandleOrange
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 下拉刷新状态机 —— 设计文档 3.1 真机手感规范。
 * - 仅 scrollY=0 且纵向下拉接管；横向占优放弃
 * - 方向锁定：位移 >16px 且纵向占优才接管，以接管点重置锚点
 * - 起滑先上滑整段归滚动；已拉出提示后反向上滑 1:1 交还滚动
 * - 阻尼跟随，视觉上限约 92px；阈值约 54px 提示「松开刷新」
 */
class PullRefreshState(
    private val onRefresh: () -> Unit,
    private val density: androidx.compose.ui.unit.Density,
    private val reduceMotion: Boolean,
    private val scope: kotlinx.coroutines.CoroutineScope
) {
    val offsetPx = Animatable(0f)
    private val _status: MutableState<PullStatus> = mutableStateOf(PullStatus.IDLE)
    val status: PullStatus get() = _status.value

    private val takeOverPx = with(density) { 16.dp.toPx() }
    private val triggerPx = with(density) { 54.dp.toPx() }
    private val maxPx = with(density) { 92.dp.toPx() }

    /** 本次触摸是否已被判定为「起滑上滑 → 整段归滚动」 */
    private var releasedToScroll = false
    /** 是否已经接管（拉过 16px） */
    private var engaged = false
    private var anchorY = 0f

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            val dy = available.y

            if (dy < 0f) {
                // 上滑
                if (releasedToScroll) return Offset.Zero
                if (offsetPx.value > 0f) {
                    // 已拉出提示后反向上滑：1:1 交还给页面滚动
                    val handBack = (-dy).coerceAtMost(offsetPx.value)
                    launchSet(offsetPx.value - handBack)
                    if (offsetPx.value <= 0.5f) resetGesture()
                    return Offset.Zero
                }
                // 起滑先上滑（约 -8px 内判定）：整段归滚动
                releasedToScroll = true
                return Offset.Zero
            }

            if (dy > 0f && !releasedToScroll) {
                // 横向占优 → 放弃接管
                if (abs(available.x) > abs(dy)) return Offset.Zero
                if (!engaged) {
                    anchorY += dy
                    if (anchorY < takeOverPx) return Offset.Zero
                    engaged = true
                }
                // 阻尼跟随
                val raw = offsetPx.value + dy * 0.55f
                val damped = maxPx * (1f - kotlin.math.exp(-raw / maxPx))
                launchSet(damped.coerceAtMost(maxPx))
                _status.value = if (offsetPx.value >= triggerPx) PullStatus.RELEASE else PullStatus.PULL
                return Offset(0f, dy)
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput && available.y > 0f && !releasedToScroll) {
                // 页面已滚到顶仍有余量：继续喂给下拉
                if (abs(available.x) <= abs(available.y)) {
                    val raw = offsetPx.value + available.y * 0.55f
                    val damped = maxPx * (1f - kotlin.math.exp(-raw / maxPx))
                    launchSet(damped.coerceAtMost(maxPx))
                    _status.value = if (offsetPx.value >= triggerPx) PullStatus.RELEASE else PullStatus.PULL
                    return Offset(0f, available.y)
                }
            }
            return Offset.Zero
        }
    }

    private fun launchSet(value: Float) {
        scope.launch { offsetPx.snapTo(value.coerceAtLeast(0f)) }
    }

    /** 手指抬起 */
    fun onRelease() {
        if (releasedToScroll) { resetGesture(); return }
        if (status == PullStatus.RELEASE) {
            _status.value = PullStatus.REFRESHING
            onRefresh()
        } else {
            settleBack()
        }
        engaged = false
    }

    /** 刷新结束后回弹 */
    fun finishRefresh() {
        if (status == PullStatus.REFRESHING) settleBack()
    }

    private fun settleBack() {
        scope.launch {
            if (reduceMotion) offsetPx.snapTo(0f)
            else offsetPx.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 260f))
            _status.value = PullStatus.IDLE
        }
    }

    private fun resetGesture() {
        releasedToScroll = false
        engaged = false
        anchorY = 0f
    }

    companion object {
        @Composable
        fun remember(onRefresh: () -> Unit, reduceMotion: Boolean): PullRefreshState {
            val density = LocalDensity.current
            val scope = rememberCoroutineScope()
            return remember(onRefresh, reduceMotion) { PullRefreshState(onRefresh, density, reduceMotion, scope) }
        }
    }
}

enum class PullStatus { IDLE, PULL, RELEASE, REFRESHING }

/** 把下拉刷新挂到可滚动内容上；内容跟随手指下移 */
@Composable
fun PullRefreshContainer(
    state: PullRefreshState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val offsetDp = with(LocalDensity.current) { state.offsetPx.value.toDp() }
    val indicatorText = when (state.status) {
        PullStatus.PULL -> "下拉刷新"
        PullStatus.RELEASE -> "松开刷新"
        PullStatus.REFRESHING -> "正在刷新…"
        PullStatus.IDLE -> ""
        else -> ""
    }

    Box(modifier = modifier.nestedScroll(state.connection)) {
        Box(modifier = Modifier.offset(y = offsetDp).fillMaxSize()) {
            content()
        }
        if (state.status != PullStatus.IDLE) {
            val density = LocalDensity.current
            val triggerPx = with(density) { 54.dp.toPx() }
            val fadeInPx = with(density) { 26.dp.toPx() }
            val progress = (state.offsetPx.value / triggerPx).coerceIn(0f, 1f)
            val capsuleAlpha = (state.offsetPx.value / fadeInPx).coerceIn(0f, 1f)
            val arrowRotation = when (state.status) {
                PullStatus.RELEASE -> 180f
                PullStatus.PULL -> progress * 180f
                else -> 0f
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (offsetDp - 48.dp).coerceAtLeast(0.dp))
                    .alpha(capsuleAlpha)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.status == PullStatus.REFRESHING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = CandleOrange
                        )
                    } else {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = CandleOrange,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = arrowRotation }
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        indicatorText,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

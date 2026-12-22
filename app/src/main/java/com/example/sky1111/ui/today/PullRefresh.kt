package com.example.sky1111.ui.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.ui.theme.CandleOrange
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 下拉刷新状态机 —— 设计文档 3.1 真机手感规范。
 * - 只在页面滚到顶后的「多余下滑」里接管：onPreScroll 不消费下滑，避免抢走列表正常往回滚
 * - 方向锁定：多余位移累计 >16dp 且纵向占优才接管
 * - 起滑先上滑整段归滚动；已拉出提示后反向上滑 1:1 交还滚动
 * - 阻尼跟随，视觉上限约 92dp；阈值约 54dp 提示「松开刷新」
 * - NestedScrollConnection 收不到抬手事件，由容器上的 pointerInput 监听抬手触发 onRelease
 */
class PullRefreshState(
    private val onRefresh: () -> Unit,
    private val density: androidx.compose.ui.unit.Density,
    private val reduceMotion: Boolean,
    private val scope: kotlinx.coroutines.CoroutineScope,
    /** onRefresh 同步返回后立刻判断：刷新是否真的开始了（识别被 5 分钟限流直接拒绝的情况） */
    private val isRefreshing: () -> Boolean = { true }
) {
    val offsetPx = Animatable(0f)
    private val _status: MutableState<PullStatus> = mutableStateOf(PullStatus.IDLE)
    val status: PullStatus get() = _status.value

    private val takeOverPx = with(density) { 16.dp.toPx() }
    private val triggerPx = with(density) { 54.dp.toPx() }
    private val maxPx = with(density) { 92.dp.toPx() }

    /**
     * 手势期间的同步影子值。Animatable.snapTo 是挂起调用，滚动回调里读 offsetPx.value
     * 拿到的还是上一帧的旧值，连续拖动时会「越拉越慢」甚至拉不动，所以用 cur 做基准。
     */
    private var cur = 0f

    /** 本次触摸是否已被判定为「起滑上滑 → 整段归滚动」 */
    private var releasedToScroll = false
    /** 是否已经接管（多余下滑累计过 16dp） */
    private var engaged = false
    private var anchorY = 0f

    private fun applyOffset(next: Float) {
        val v = next.coerceIn(0f, maxPx)
        cur = v
        scope.launch { offsetPx.snapTo(v) }
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            val dy = available.y

            if (dy < 0f) {
                // 上滑
                if (releasedToScroll) return Offset.Zero
                if (cur > 0f) {
                    // 已拉出提示后反向上滑：1:1 收回，交还页面滚动
                    applyOffset(cur + dy)
                    _status.value = when {
                        cur >= triggerPx -> PullStatus.RELEASE
                        cur > 0.5f -> PullStatus.PULL
                        else -> PullStatus.IDLE
                    }
                    if (cur <= 0.5f) resetGesture()
                }
                return Offset.Zero
            }

            // 下滑：这里一律不消费，先让页面自己滚；滚到顶还有余量时才由 onPostScroll 接管成下拉
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (available.y <= 0f || releasedToScroll) return Offset.Zero
            // 横向占优 → 放弃接管
            if (abs(available.x) > abs(available.y)) return Offset.Zero

            if (!engaged) {
                anchorY += available.y
                if (anchorY < takeOverPx) return Offset.Zero
                engaged = true
                anchorY = 0f
            }

            // 阻尼跟随
            val raw = cur + available.y * 0.55f
            val damped = maxPx * (1f - kotlin.math.exp(-raw / maxPx))
            applyOffset(damped)
            _status.value = if (cur >= triggerPx) PullStatus.RELEASE else PullStatus.PULL
            return Offset(0f, available.y)
        }
    }

    /** 手指按下：重置本次手势的判定状态，并把基准对齐到当前实际位移 */
    fun resetGestureOnDown() {
        releasedToScroll = false
        engaged = false
        anchorY = 0f
        cur = offsetPx.value.coerceAtLeast(0f)
    }

    /** 手指抬起（由容器上的手势监听调用） */
    fun onRelease() {
        if (releasedToScroll) { resetGesture(); return }
        if (status == PullStatus.REFRESHING) { resetGesture(); return }
        if (status == PullStatus.IDLE && cur <= 0f) { resetGesture(); return }
        if (status == PullStatus.RELEASE) {
            _status.value = PullStatus.REFRESHING
            onRefresh()
            // 被 5 分钟限流挡掉时 refreshing 不会变 true，直接回弹，避免卡在「正在刷新…」
            if (!isRefreshing()) settleBack()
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
            // 动画被新手势打断时不会走到这里，此时基准由手势自己接管
            if (offsetPx.value <= 0.5f) {
                cur = 0f
                _status.value = PullStatus.IDLE
            }
        }
    }

    private fun resetGesture() {
        releasedToScroll = false
        engaged = false
        anchorY = 0f
    }

    companion object {
        @Composable
        fun remember(
            onRefresh: () -> Unit,
            reduceMotion: Boolean,
            isRefreshing: () -> Boolean = { true }
        ): PullRefreshState {
            val density = LocalDensity.current
            val scope = rememberCoroutineScope()
            return androidx.compose.runtime.remember(onRefresh, reduceMotion) {
                PullRefreshState(onRefresh, density, reduceMotion, scope, isRefreshing)
            }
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

    Box(
        modifier = modifier
            .nestedScroll(state.connection)
            // NestedScrollConnection 收不到「手指抬起」事件，必须自己监听。
            // 在 Initial 阶段只观察不消费，避免干扰子内容滚动；所有手指抬起后触发 onRelease。
            .pointerInput(state) {
                awaitEachGesture {
                    state.resetGestureOnDown()
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    state.onRelease()
                }
            }
    ) {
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

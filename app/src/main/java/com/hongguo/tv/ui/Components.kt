package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * TV 焦点容器。
 *
 * 遥控器：走 focusable + onKeyEvent（OK / Enter 触发）。
 * 鼠标 / 触摸：额外挂 detectTapGestures，这样在 WSA、模拟器、会议室触屏上也能点
 * （v1.1 只有 onKeyEvent，鼠标点击完全没反应，是个真 bug）。
 */
@Composable
fun TvFocusable(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onConfirm: () -> Unit = {},
    onFocused: () -> Unit = {},
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .focusable(enabled)
            .onKeyEvent { ev ->
                val isConfirm = ev.key == Key.DirectionCenter || ev.key == Key.Enter
                if (isConfirm && ev.type == KeyEventType.KeyUp) {
                    onConfirm()
                    true
                } else {
                    false
                }
            }
            .pointerInput(enabled) {
                if (enabled) {
                    detectTapGestures(onTap = { onConfirm() })
                }
            },
    ) {
        content(focused)
    }
}

/** 统一焦点描边：白边 + 轻微提亮底，和系统的 focus ring 视觉接近。 */
@Composable
fun FocusRing(
    focused: Boolean,
    shape: Shape = RoundedCornerShape(10.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            // border 是向内画的：不留出 2.5dp 内边距，白框会直接压在
            // 卡片右下角的「全 N 集」角标和标题上（v1.2 实测问题）。
            .border(
                width = 2.5.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = shape,
            )
            .background(
                color = if (focused) Color(0x22FFFFFF) else Color.Transparent,
                shape = shape,
            )
            .padding(2.5.dp),
    ) {
        content()
    }
}

/**
 * 整页错误提示：文案 + 一个可聚焦的「返回上一页」。
 *
 * v1.2 里详情页出错只画了两行字（"加载失败：HTTP 404 / 按返回键回到上一页"），
 * 电视遥控器在这种页面上没有焦点可落，看着像卡死。补一个真正的返回按钮。
 */
@Composable
fun ErrorPane(text: String, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                fontSize = 15.sp,
                color = HgTextSecondary,
            )
            Spacer(Modifier.height(22.dp))
            TvFocusable(onConfirm = onBack) { focused ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (focused) HgRed else HgSurface)
                        .padding(horizontal = 40.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = "返回上一页",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (focused) Color.White else HgTextPrimary,
                    )
                }
            }
        }
    }
}

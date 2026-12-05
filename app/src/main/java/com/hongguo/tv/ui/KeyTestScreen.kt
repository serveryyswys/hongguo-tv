package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.tv.data.KeyBus

/**
 * 遥控器按键测试页。
 *
 * 极米、部分投影仪的菜单键在系统层就被吃掉了，根本到不了 Activity.dispatchKeyEvent，
 * 靠猜码值没用。这里把系统真正收到的 keyCode 打出来：用户按一下菜单键就能看到数字，
 * 把数字补进 KeyBus.MENU_KEYCODES 就行。
 */
@Composable
fun KeyTestScreen(onBack: () -> Unit) {
    val logs = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        KeyBus.handler = { ev ->
            val act = if (ev.action == android.view.KeyEvent.ACTION_DOWN) "DOWN" else "UP  "
            val name = android.view.KeyEvent.keyCodeToString(ev.keyCode).removePrefix("KEYCODE_")
            val line = (ev.keyCode.toString() + "   ").padEnd(7, ' ') + act +
                "   repeat=" + ev.repeatCount + "   " + name
            logs.add(0, line)
            while (logs.size > 16) logs.removeAt(logs.size - 1)
            // 不消费：返回键还要能正常退出去
            false
        }
        onDispose { KeyBus.handler = null }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 30.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val backRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(150)
                runCatching { backRequester.requestFocus() }
            }
            KtBackButton("← 返回", onBack, backRequester)
            Spacer(Modifier.width(22.dp))
            Text(
                text = "遥控器按键测试",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = HgTextPrimary,
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "按遥控器上任意键，下面会显示系统实际收到的 keyCode。\n" +
                "把「菜单键」多按几下，记下滚动出现的那几行数字，反馈给开发者就能补上映射。",
            color = Color(0xFF9A9AA2),
            fontSize = 15.sp,
            lineHeight = 24.sp,
        )
        Spacer(Modifier.height(18.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF121214))
                .padding(horizontal = 22.dp, vertical = 16.dp),
        ) {
            if (logs.isEmpty()) {
                Text(text = "等待按键…", color = Color(0xFF5A5A62), fontSize = 16.sp)
            }
            logs.forEach { line ->
                Text(
                    text = line,
                    color = Color(0xFFDADAE2),
                    fontSize = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun KtBackButton(text: String, onClick: () -> Unit, requester: FocusRequester) {
    val shape = RoundedCornerShape(8.dp)
    TvFocusable(
        modifier = Modifier.width(124.dp).height(48.dp),
        focusRequester = requester,
        onConfirm = onClick,
    ) { focused ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(if (focused) HgSurfaceFocused else Color(0xFF26262B))
                .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = text, color = Color.White, fontSize = 16.sp)
        }
    }
}


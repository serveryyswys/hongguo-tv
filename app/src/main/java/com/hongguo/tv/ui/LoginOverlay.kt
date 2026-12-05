package com.hongguo.tv.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.SessionStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private sealed interface LoginState {
    data object Loading : LoginState
    data class Ready(val qr: HgApi.LoginQr) : LoginState
    data class Failed(val message: String) : LoginState
}

/**
 * 扫码登录覆盖层。
 *
 * 红果网页版的登录只有两路：手机验证码、扫码。TV 上用遥控器输手机号+验证码太痛苦，
 * 所以这里做扫码：电视上显示二维码，用**红果 App**扫完确认，Cookie 落盘后即登录态。
 */
@Composable
fun LoginOverlay(
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit,
) {
    var state by remember { mutableStateOf<LoginState>(LoginState.Loading) }
    var hint by remember { mutableStateOf("请打开红果 App 扫描二维码") }
    var refreshTick by remember { mutableStateOf(0) }

    BackHandler(enabled = true) { onDismiss() }

    suspend fun fetchQr() {
        state = LoginState.Loading
        hint = "正在获取二维码…"
        HgApi.requestLoginQr().fold(
            onSuccess = {
                state = LoginState.Ready(it)
                hint = "请打开红果 App 扫描二维码"
            },
            onFailure = { state = LoginState.Failed(it.message ?: "二维码获取失败") },
        )
    }

    LaunchedEffect(refreshTick) { fetchQr() }

    // 轮询扫码状态
    val qr = (state as? LoginState.Ready)?.qr
    LaunchedEffect(qr?.token) {
        val q = qr ?: return@LaunchedEffect
        while (isActive) {
            delay(1500)
            val poll = HgApi.pollLoginQr(q.token).getOrNull() ?: continue
            when (poll.status.lowercase()) {
                "new", "" -> Unit
                "scan", "scanned", "1" -> hint = "已扫描，请在手机上点击确认"
                "confirmed", "success", "2", "login" -> {
                    hint = "已确认，正在完成登录…"
                    val ok = HgApi.finishLogin(poll.redirectUrl).getOrDefault(false)
                    if (ok || SessionStore.loggedIn) {
                        SessionStore.nickname = "红果用户"
                        onLoggedIn()
                    } else {
                        hint = "已扫码但没拿到登录态，请点「刷新二维码」重试"
                        state = LoginState.Ready(q)
                    }
                    return@LaunchedEffect
                }
                "expired", "3" -> {
                    hint = "二维码已过期，请点击「刷新二维码」"
                    return@LaunchedEffect
                }
                else -> hint = "等待手机确认…"
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xF20D0D0F)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.width(620.dp).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "登录红果账号",
                style = MaterialTheme.typography.headlineMedium,
                color = HgTextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "登录后同步红果账号状态（网页版接口仍只下发前 5 集）",
                style = MaterialTheme.typography.bodyMedium,
                color = HgTextSecondary,
            )
            Spacer(Modifier.height(28.dp))

            Box(
                modifier = Modifier
                    .size(280.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                when (val s = state) {
                    is LoginState.Loading -> CircularProgressIndicator(color = HgRed)
                    is LoginState.Failed -> Text(
                        text = s.message,
                        color = Color(0xFFB00020),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp),
                    )
                    is LoginState.Ready -> {
                        val bmp = remember(s.qr.qrBase64) {
                            runCatching {
                                val bytes = Base64.decode(s.qr.qrBase64, Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }.getOrNull()
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "登录二维码",
                                modifier = Modifier.size(252.dp),
                            )
                        } else {
                            Text("二维码解析失败", color = Color(0xFFB00020), fontSize = 13.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.titleMedium,
                color = if (state is LoginState.Failed) HgRed else HgTextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "电视请用手机扫码，二维码 5 分钟内有效",
                style = MaterialTheme.typography.bodySmall,
                color = HgTextSecondary,
            )

            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                TvFocusable(
                    modifier = Modifier.width(200.dp),
                    onConfirm = { refreshTick++ },
                ) { focused ->
                    BtnBox("刷新二维码", focused)
                }
                TvFocusable(
                    modifier = Modifier.width(200.dp),
                    onConfirm = onDismiss,
                ) { focused ->
                    BtnBox("返回", focused)
                }
            }
        }
    }
}

@Composable
private fun BtnBox(label: String, focused: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) HgRed else HgSurface),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

package com.hongguo.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.hongguo.tv.data.HistoryStore
import com.hongguo.tv.data.KeyBus
import com.hongguo.tv.data.SessionStore
import com.hongguo.tv.data.SettingsStore
import com.hongguo.tv.ui.HongguoApp
import com.hongguo.tv.ui.HongguoTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionStore.init(this)
        HistoryStore.init(this)
        SettingsStore.init(this)

        // 电视上永远全屏，避免糊黑边与状态栏遮挡
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // 调试 / 深链入口：adb shell am start -n com.hongguo.tv/.MainActivity -e screen settings --ei section 2
        val startScreen = intent?.getStringExtra("screen")
        val startSection = intent?.getIntExtra("section", 0) ?: 0

        setContent {
            HongguoTheme {
                HongguoApp(startScreen = startScreen, startSection = startSection)
            }
        }
    }

    /**
     * 遥控器按键先过一遍页面注册的 handler。
     *
     * 只拦 DOWN 事件（UP 跟随 DOWN 的消费结果，避免半截状态），
     * handler 返回 true 才消费，其余照常交给 Compose 焦点系统。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val h = KeyBus.handler
            val consumed = h?.invoke(event) ?: false
            android.util.Log.i("HgKey", "code=" + event.keyCode + " repeat=" + event.repeatCount + " consumed=" + consumed)
            if (consumed) return true

            // 极米 / 当贝一类投影仪遥控器的返回键发的是 KEYCODE_ESCAPE(111)，
            // Android 默认不会把它当成返回。播放页有 KeyBus 兜着，其他页面
            // （首页 / 详情页 / 设置页 / 推荐流）此前按返回毫无反应，就在这里统一转成返回。
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                onBackPressedDispatcher.onBackPressed()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
package com.hongguo.tv.data

import android.view.KeyEvent

/**
 * Activity 级按键总线。
 *
 * 为什么需要它：TV 上遥控器按键能不能到 UI，取决于 Compose 焦点是否落在某个可聚焦节点上。
 * 播放页在"控制条收起"时界面里一个可聚焦控件都没有，焦点会随节点移除而彻底丢失，
 * 之后的按键全部被丢弃 —— 表现就是"按 OK 再也唤不出控制条、返回键也没反应"。
 * 而各家投影仪 / 电视盒子的返回键码值还不统一（极米这类发的是 ESC），
 * 单靠 Compose 的 BackHandler 也不保险。
 *
 * 传整个 KeyEvent 而不是 keyCode：长按快进/快退要靠 repeatCount 判断，
 * 只拿 keyCode 的话单击和长按没法区分。
 *
 * 由 MainActivity.dispatchKeyEvent 统一拦截，交给当前页面注册的 handler 优先处理；
 * handler 返回 true 表示已消费，不再往下派发。
 */
object KeyBus {
    @Volatile
    var handler: ((KeyEvent) -> Boolean)? = null

    /**
     * 「菜单」键在各家遥控器上的码值完全不同，标准 MENU(82) 只是其中一种。
     * 实测极米投影仪按菜单键时 App 收不到 82，右 Alt 附近的键在 HID 层被映射成别的码。
     * 这里把常见候选全收下来，宁可多认几个也不能让菜单键彻底没入口。
     */
    private val MENU_KEYCODES = setOf(
        KeyEvent.KEYCODE_MENU,        // 82  标准菜单键
        KeyEvent.KEYCODE_SETTINGS,    // 176 设置键，部分投影仪拿它当菜单
        KeyEvent.KEYCODE_ALT_RIGHT,   // 58  右 Alt，极米/TCL 这类最常见
        KeyEvent.KEYCODE_ALT_LEFT,    // 57
        KeyEvent.KEYCODE_HELP,        // 259
        KeyEvent.KEYCODE_EXPLORER,    // 64  浏览器键，部分盒子映射成菜单
        KeyEvent.KEYCODE_PROG_RED,    // 183 彩色键
        KeyEvent.KEYCODE_BUTTON_START // 108 手柄 start
    )

    fun isMenuKey(code: Int): Boolean = code in MENU_KEYCODES
}

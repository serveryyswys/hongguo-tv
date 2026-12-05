package com.hongguo.tv.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 本机播放偏好。电视上没有"设置页"的时代已经过去了 —— 这些值都要能在
 * 「我的 → 设置」里改，并且播放页读同一份。
 */
object SettingsStore {

    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("hg_settings", Context.MODE_PRIVATE)
    }

    /** 首选清晰度高度（360/480/540/720/1080），0 = 自动（≤720p 的最优档）。 */
    var preferredHeight: Int
        get() = if (::sp.isInitialized) sp.getInt("height", 0) else 0
        set(v) = sp.edit().putInt("height", v).apply()

    /** 播完自动下一集。 */
    var autoNext: Boolean
        get() = if (::sp.isInitialized) sp.getBoolean("auto_next", true) else true
        set(v) = sp.edit().putBoolean("auto_next", v).apply()

    /** 播放控制条自动收起秒数，0 = 不收起。 */
    var controlsSeconds: Int
        get() = if (::sp.isInitialized) sp.getInt("controls_sec", 4) else 4
        set(v) = sp.edit().putInt("controls_sec", v).apply()

    /** 上次的播放倍速。 */
    var speed: Float
        get() = if (::sp.isInitialized) sp.getFloat("speed", 1f) else 1f
        set(v) = sp.edit().putFloat("speed", v).apply()

    /** 竖屏剧默认铺满。 */
    var zoomPortrait: Boolean
        get() = if (::sp.isInitialized) sp.getBoolean("zoom_portrait", false) else false
        set(v) = sp.edit().putBoolean("zoom_portrait", v).apply()
}

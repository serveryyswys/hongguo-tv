package com.hongguo.tv.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 登录态（Cookie）持久化。
 *
 * 红果网页版的登录态完全靠 Cookie（sessionid 等）维持，登录后服务端才会在
 * 详情页 SSR 里下发完整 vid_list 并把 accessible_episode_cnt 放开到全剧。
 * 这里只存一份 "name=value; name2=value2" 的扁平串，由 [HgCookieJar] 解析。
 */
object SessionStore {
    private const val PREFS = "hg_session"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_NICK = "nickname"
    private const val KEY_UID = "uid"
    private const val KEY_AVATAR = "avatar"
    private const val KEY_LOGIN_AT = "login_at"

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    var cookie: String
        get() = prefs?.getString(KEY_COOKIE, "").orEmpty()
        set(value) = prefs?.edit()?.putString(KEY_COOKIE, value)?.apply() ?: Unit

    var nickname: String
        get() = prefs?.getString(KEY_NICK, "").orEmpty()
        set(value) = prefs?.edit()?.putString(KEY_NICK, value)?.apply() ?: Unit

    var uid: String
        get() = prefs?.getString(KEY_UID, "").orEmpty()
        set(value) = prefs?.edit()?.putString(KEY_UID, value)?.apply() ?: Unit

    /** 头像地址（登录后从网页版首页的账号菜单里抓）。 */
    var avatar: String
        get() = prefs?.getString(KEY_AVATAR, "").orEmpty()
        set(value) = prefs?.edit()?.putString(KEY_AVATAR, value)?.apply() ?: Unit

    /** 登录成功时间戳（毫秒），用于「我的」页展示。 */
    var loginAt: Long
        get() = prefs?.getLong(KEY_LOGIN_AT, 0L) ?: 0L
        set(value) = prefs?.edit()?.putLong(KEY_LOGIN_AT, value)?.apply() ?: Unit

    /** 字节 passport 登录成功后一定会有 sessionid / sessionid_ss。 */
    val loggedIn: Boolean
        get() = cookie.contains("sessionid=")

    fun clear() {
        prefs?.edit()?.clear()?.apply()
    }
}

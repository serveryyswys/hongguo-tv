package com.hongguo.tv.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 把服务端 Set-Cookie 落到 [SessionStore]，并在后续请求时回填。
 *
 * 只做单域名（hongguoduanju.com）的搬运，不做过期/域匹配的精细处理——
 * 红果这边所有接口都在同一个 host 下，够用且行为可预测。
 */
class HgCookieJar : CookieJar {

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val map = parse(SessionStore.cookie)
        val old = map.toMap()
        for (c in cookies) map[c.name] = c.value
        if (map == old) return
        SessionStore.cookie = map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val raw = SessionStore.cookie
        if (raw.isBlank()) return emptyList()
        return parse(raw).mapNotNull { (name, value) ->
            if (name.isBlank() || value.isBlank()) return@mapNotNull null
            runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain("hongguoduanju.com")
                    .path("/")
                    .build()
            }.getOrNull()
        }
    }

    private fun parse(raw: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (raw.isBlank()) return map
        for (part in raw.split(';')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val name = part.substring(0, idx).trim()
            val value = part.substring(idx + 1).trim()
            if (name.isNotEmpty()) map[name] = value
        }
        return map
    }
}

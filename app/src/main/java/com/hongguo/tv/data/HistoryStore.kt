package com.hongguo.tv.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 观看历史本地存储。
 *
 * 官方没有提供「历史」接口（网页版历史需要登录且接口未公开），
 * 这里在电视本地记录最近播放的剧集与进度，数据不出设备。
 */
object HistoryStore {

    private const val PREFS = "hg_history"
    private const val KEY = "entries"
    private const val MAX = 120

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    fun list(): List<HistoryEntry> {
        val raw = prefs?.getString(KEY, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<HistoryEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sid = o.optString("seriesId")
            if (sid.isBlank()) continue
            out += HistoryEntry(
                seriesId = sid,
                title = o.optString("title"),
                cover = o.optString("cover"),
                episodeIndex = o.optInt("episodeIndex", 0),
                episodeCnt = o.optInt("episodeCnt", 0),
                positionMs = o.optLong("positionMs", 0L),
                durationMs = o.optLong("durationMs", 0L),
                updatedAt = o.optLong("updatedAt", 0L),
            )
        }
        return out.sortedByDescending { it.updatedAt }
    }

    /** 同一部剧只保留最新一条，按更新时间倒序。 */
    fun record(entry: HistoryEntry) {
        if (entry.seriesId.isBlank()) return
        val rest = list().filterNot { it.seriesId == entry.seriesId }
        val merged = (listOf(entry) + rest).take(MAX)
        val arr = JSONArray()
        for (e in merged) {
            arr.put(
                JSONObject()
                    .put("seriesId", e.seriesId)
                    .put("title", e.title)
                    .put("cover", e.cover)
                    .put("episodeIndex", e.episodeIndex)
                    .put("episodeCnt", e.episodeCnt)
                    .put("positionMs", e.positionMs)
                    .put("durationMs", e.durationMs)
                    .put("updatedAt", e.updatedAt)
            )
        }
        prefs?.edit()?.putString(KEY, arr.toString())?.apply()
    }

    fun find(seriesId: String): HistoryEntry? = list().firstOrNull { it.seriesId == seriesId }

    fun clear() {
        prefs?.edit()?.remove(KEY)?.apply()
    }
}

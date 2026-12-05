package com.hongguo.tv.data

import android.util.Log

/**
 * 推荐流数据源。
 *
 * 之前直接把首页四个板块当成推荐流 —— 总共 27 条，来回刷是同一批，这不是推荐流。
 * 番茄 App 的推荐接口实测只返回"同类小说"，video_detail 的 rec_video_data 恒为 null，
 * 网页版 feed 走客户端异步拿不到，所以这里改用「分类库」当主水源：
 * 分类有 4 种类型 × 20 多个题材 × 每页 24 部 × 几十页，几千部够刷很久。
 *
 * 排序与选片做了三件事让"推荐"成立：
 * 1. 首页热播当开胃菜（打乱、看过的后置）；
 * 2. **用本机观看历史反推口味**：把看过剧的题材标签数一数，取最高频的几个，
 *    到分类的 selectorList 里找到同名题材，按这个题材定向翻页 —— 这才是"结合历史做推荐"；
 * 3. 口味翻完了再退回全分类轮换，保证永远刷得下去。
 */
object FeedSource {

    private const val TAG = "FeedSource"

    /** 已经吐给 UI 的 seriesId，用来去重。 */
    private val served = LinkedHashSet<String>()

    /** seriesId -> 题材标签列表，用首页/分类返回的对象顺手建索引。 */
    private val tagIndex = HashMap<String, List<String>>()

    /** 一个"口味"：分类类型 + 题材名 + 题材过滤 id。 */
    private class Taste(val type: String, val name: String, val jsonIds: List<String>) {
        var page = 0
        var dead = false
    }

    private var tastes: List<Taste> = emptyList()
    private var tasteCursor = 0
    private var fallbackCursor = 0
    private val fallbackPage = HashMap<String, Int>()

    fun reset() {
        served.clear()
        tagIndex.clear()
        tastes = emptyList()
        tasteCursor = 0
        fallbackCursor = 0
        fallbackPage.clear()
    }

    /** 首页热播当种子：打乱 + 已看过的后置，同时反推口味。 */
    suspend fun initial(): List<SeriesSummary> {
        val feed = HgApi.loadHome().getOrThrow()
        val raw = ArrayList<SeriesSummary>()
        feed.sections.forEach { s -> raw.addAll(s.items) }
        val uniq = raw.distinctBy { it.seriesId }
        uniq.forEach { index(it) }

        val watched = HistoryStore.list().map { it.seriesId }.toHashSet()
        tastes = runCatching { buildTastes() }.getOrDefault(emptyList())

        val fresh = uniq.filter { it.seriesId !in watched }.shuffled()
        val seen = uniq.filter { it.seriesId in watched }.shuffled()
        val merged = fresh + seen

        served.clear()
        merged.forEach { served.add(it.seriesId) }
        Log.i(
            TAG,
            "initial seeds=" + merged.size + " watched=" + watched.size +
                " tastes=" + tastes.joinToString(",") { it.type + "/" + it.name },
        )
        return merged
    }

    private fun index(s: SeriesSummary) {
        val list = s.tags.split("·").map { it.trim() }.filter { it.isNotBlank() }
        if (list.isNotEmpty()) tagIndex[s.seriesId] = list
    }

    /**
     * 用观看历史反推口味。
     *
     * 历史记录里只有 seriesId，没有题材，所以先用本次加载建立起来的 tagIndex 去查；
     * 查不到（历史是上次启动时看的）就补几次详情接口把 tags 捞回来。
     * 拿到高频题材后，去四个类型的 selectorList 里找同名题材的 category_json_ids。
     */
    private suspend fun buildTastes(): List<Taste> {
        val hist = HistoryStore.list().take(12)
        if (hist.isEmpty()) return emptyList()

        val counter = HashMap<String, Int>()
        hist.forEach { h ->
            tagIndex[h.seriesId]?.forEach { t -> counter[t] = (counter[t] ?: 0) + 1 }
        }

        if (counter.isEmpty()) {
            hist.take(3).forEach { h ->
                val d = runCatching { HgApi.loadDetail(h.seriesId).getOrThrow() }.getOrNull()
                d?.tags?.forEach { t -> counter[t] = (counter[t] ?: 0) + 1 }
            }
        }
        if (counter.isEmpty()) return emptyList()

        // 取最高频的几个题材。二级细分词（玄幻仙侠 / 御兽）会靠下面的匹配落到"玄幻"上。
        val top = counter.entries.sortedByDescending { it.value }.take(4).map { it.key }
        Log.i(TAG, "history tags=" + counter.entries.sortedByDescending { it.value }.take(6).joinToString(",") { it.key + ":" + it.value })

        val out = ArrayList<Taste>()
        HgApi.categoryTypes.forEach { (type, _) ->
            val cd = runCatching { HgApi.loadCategory(type, 1).getOrThrow() }.getOrNull() ?: return@forEach
            top.forEach { tag ->
                val f = cd.filters.firstOrNull { it.name != "全部" && matches(it.name, tag) }
                if (f != null && out.none { it.type == type && it.name == f.name }) {
                    out.add(Taste(type, f.name, f.jsonIds))
                }
            }
        }
        return out
    }

    /** 详情的题材是「玄幻·玄幻仙侠·御兽」这种，分类题材是「玄幻」，做双向包含匹配。 */
    private fun matches(filter: String, tag: String): Boolean =
        filter == tag || tag.contains(filter) || filter.contains(tag)

    /** 续命一批：先按口味翻，再退回全分类轮换；都翻空返回 emptyList 表示到底了。 */
    suspend fun next(): List<SeriesSummary> {
        while (tasteCursor < tastes.size) {
            val t = tastes[tasteCursor]
            if (t.dead) {
                tasteCursor++
                continue
            }
            val page = t.page + 1
            val res = runCatching { HgApi.loadCategory(t.type, page, t.jsonIds).getOrThrow() }.getOrNull()
            if (res == null || res.page.items.isEmpty()) {
                t.dead = true
                tasteCursor++
                continue
            }
            t.page = page
            res.page.items.forEach { index(it) }
            val fresh = res.page.items.filter { served.add(it.seriesId) }
            if (fresh.isEmpty()) continue
            Log.i(TAG, "next taste=" + t.name + " type=" + t.type + " page=" + page + " fresh=" + fresh.size)
            return fresh
        }

        val types = HgApi.categoryTypes.map { it.first }
        repeat(types.size * 2) {
            val type = types[fallbackCursor % types.size]
            val page = (fallbackPage[type] ?: 0) + 1
            val res = runCatching { HgApi.loadCategory(type, page).getOrThrow() }.getOrNull()
            if (res == null || res.page.items.isEmpty()) {
                fallbackCursor++
                fallbackPage[type] = 0
                return@repeat
            }
            fallbackPage[type] = page
            res.page.items.forEach { index(it) }
            val fresh = res.page.items.filter { served.add(it.seriesId) }
            if (fresh.isNotEmpty()) {
                Log.i(TAG, "next fallback type=" + type + " page=" + page + " fresh=" + fresh.size)
                fallbackCursor++
                return fresh
            }
        }
        Log.i(TAG, "next: exhausted")
        return emptyList()
    }
}

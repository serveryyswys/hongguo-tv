package com.hongguo.tv.data

/** 列表页用的轻量剧集信息（首页板块、分类、搜索、历史都会用到）。 */
data class SeriesSummary(
    val seriesId: String,
    val title: String,
    val cover: String,
    val intro: String = "",
    val episodeCnt: Int = 0,
    val episodeText: String = "",
    val rating: String = "",
    val hotText: String = "",
    val tags: String = "",
)

/** 详情页数据。vids 是服务端实际下发、可直接换播放地址的集数。 */
data class SeriesDetail(
    val seriesId: String,
    val title: String,
    val cover: String,
    val intro: String,
    val episodeCnt: Int,
    val accessibleCnt: Int,
    val episodeText: String,
    val rating: String,
    val tags: List<String>,
    val vids: List<String>,
)

data class HomeSection(
    val name: String,
    val items: List<SeriesSummary>,
)

data class HomeFeed(
    val banner: List<SeriesSummary>,
    val sections: List<HomeSection>,
)

/** 分类页的一个题材筛选项（爱情/年代/逆袭…）。 */
data class CategoryFilter(
    val id: String,
    val name: String,
    val jsonIds: List<String> = emptyList(),
)

/** 分类页 / 搜索页通用的一页结果。 */
data class PageItems(
    val items: List<SeriesSummary>,
    val page: Int,
    val totalPages: Int,
    val total: Int,
) {
    val hasMore: Boolean get() = page < totalPages
}

/** 本地观看历史（只存在电视上，不上传）。 */
data class HistoryEntry(
    val seriesId: String,
    val title: String,
    val cover: String,
    val episodeIndex: Int = 0,
    val episodeCnt: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val percent: Int
        get() = if (durationMs <= 0L) 0
        else ((positionMs * 100) / durationMs).coerceIn(0L, 100L).toInt()

    val episodeText: String
        get() = if (episodeCnt > 0) "看到第 ${episodeIndex + 1} 集 / 共 ${episodeCnt} 集"
        else "第 ${episodeIndex + 1} 集"
}

/** 番茄接口(album_detail)返回的单集信息。vid 是数字形态，需要签名换播放地址。 */
data class EpisodeItem(
    val vid: String,
    val index: Int,
    val title: String,
    val durationSec: Int = 0,
    val cover: String = "",
)

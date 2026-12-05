package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.SeriesSummary
import kotlinx.coroutines.delay

private val KEY_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".toList()
private const val KEY_DEL = "DEL"
private const val KEY_CLEAR = "CLEAR"
private const val KEY_GO = "GO"

/**
 * 搜索页。
 *
 * 红果网页版的搜索接口天生支持拼音（jianzong→剑宗、wenye→温夜潮湿），
 * 所以在电视上不用折腾中文输入法，给一个字母键盘就够了。
 */
@Composable
fun SearchScreen(onOpenSeries: (String) -> Unit) {
    var keyword by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf<List<SeriesSummary>>(emptyList()) }
    var results by remember { mutableStateOf<List<SeriesSummary>>(emptyList()) }
    var totalCount by remember { mutableStateOf(0) }
    var hotList by remember { mutableStateOf<List<SeriesSummary>>(emptyList()) }

    // 键盘还没输入时，用首页第一板块的前 10 部填「热门推荐」，
    // 免得空着一整屏（v1.2 只有个标题，下面是空的）。
    LaunchedEffect(Unit) {
        HgApi.loadHome().getOrNull()?.let { feed ->
            val first = feed.sections.firstOrNull { it.items.isNotEmpty() }
                ?: feed.sections.firstOrNull()
            hotList = first?.items?.take(10).orEmpty()
        }
    }

    // 输入过程中实时联想（防抖 280ms）
    LaunchedEffect(keyword) {
        if (keyword.isBlank()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        if (submitted) return@LaunchedEffect
        delay(280)
        suggestions = HgApi.suggest(keyword).getOrDefault(emptyList())
    }

    fun runSearch() {
        if (keyword.isBlank()) return
        submitted = true
        loading = true
        error = null
    }

    LaunchedEffect(submitted, keyword) {
        if (!submitted) return@LaunchedEffect
        loading = true
        error = null
        HgApi.search(keyword, 1).fold(
            onSuccess = {
                results = it.items
                totalCount = it.total
            },
            onFailure = {
                error = it.message ?: "搜索失败"
                results = emptyList()
                totalCount = 0
            },
        )
        loading = false
    }

    val shown = when {
        submitted -> results
        keyword.isNotBlank() -> suggestions
        else -> hotList
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 48.dp)) {
        // ---------------- 左：输入 + 键盘
        Column(Modifier.width(430.dp).fillMaxHeight()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(HgSurface)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (keyword.isBlank()) "输入拼音或剧名" else keyword,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (keyword.isBlank()) Color(0xFF6A6A70) else HgTextPrimary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .width(2.dp)
                            .height(22.dp)
                            .background(if (keyword.isNotBlank()) HgRed else Color.Transparent),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "支持拼音：jianzong / wenye / duanju",
                fontSize = 11.sp,
                color = Color(0xFF6A6A70),
            )
            Spacer(Modifier.height(14.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(KEY_LETTERS) { _, ch ->
                    KeyCap(ch.toString(), wide = false) {
                        if (keyword.length < 24) {
                            keyword += ch
                            submitted = false
                        }
                    }
                }
                item {
                    KeyCap("←", wide = true) {
                        if (keyword.isNotEmpty()) {
                            keyword = keyword.dropLast(1)
                            submitted = false
                        }
                    }
                }
                item {
                    KeyCap("清空", wide = true) {
                        keyword = ""
                        submitted = false
                        results = emptyList()
                        suggestions = emptyList()
                    }
                }
                item {
                    KeyCap("搜索", wide = true, accent = true) { runSearch() }
                }
            }
        }

        Spacer(Modifier.width(40.dp))

        // ---------------- 右：结果
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        submitted && keyword.isNotBlank() -> "「" + keyword + "」的搜索结果"
                        keyword.isNotBlank() -> if (suggestions.isEmpty() && !loading) "没有匹配的联想词" else "联想结果"
                        else -> "热门推荐"
                    },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = HgTextPrimary,
                )
                Spacer(Modifier.width(10.dp))
                if (submitted && totalCount > 0) {
                    Text(
                        text = "共 " + totalCount + " 条",
                        fontSize = 12.sp,
                        color = HgTextSecondary,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Box(Modifier.fillMaxWidth().weight(1f)) {
                when {
                    loading -> CenterHint("正在搜索…", true)
                    error != null -> CenterHint("搜索失败：" + error, false)
                    shown.isEmpty() && keyword.isBlank() ->
                        CenterHint("用左侧键盘输入拼音开始搜索", false)
                    shown.isEmpty() -> CenterHint("没有找到相关短剧，换个关键词试试", false)
                    else -> LazyVerticalGrid(
                        state = rememberLazyGridState(),
                        columns = GridCells.Fixed(5),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(shown) { _, item ->
                            GridSeriesCard(item) {
                                onOpenSeries(item.seriesId)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyCap(
    label: String,
    wide: Boolean,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    TvFocusable(onConfirm = onClick) { focused ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (wide) 44.dp else 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    when {
                        focused -> HgRed
                        accent -> Color(0xFF3A2226)
                        else -> HgSurface
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = if (label.length > 2) 13.sp else 16.sp,
                fontWeight = if (accent) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) Color.White else if (accent) HgRed else HgTextPrimary,
            )
        }
    }
}

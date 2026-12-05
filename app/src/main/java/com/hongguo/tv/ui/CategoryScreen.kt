package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguo.tv.data.CategoryFilter
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.SeriesSummary
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun CategoryScreen(onOpenSeries: (String) -> Unit) {
    var type by remember { mutableStateOf(HgApi.categoryTypes[0].first) }
    var filterIdx by remember { mutableStateOf(0) }
    var filters by remember { mutableStateOf<List<CategoryFilter>>(emptyList()) }
    var items by remember { mutableStateOf<List<SeriesSummary>>(emptyList()) }
    var page by remember { mutableStateOf(1) }
    var totalPages by remember { mutableStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val gridState = rememberLazyGridState()

    fun currentIds(): List<String> =
        if (filterIdx == 0) emptyList() else filters.getOrNull(filterIdx - 1)?.jsonIds ?: emptyList()

    LaunchedEffect(type, filterIdx) {
        loading = true
        error = null
        items = emptyList()
        page = 1
        totalPages = 1
        val r = HgApi.loadCategory(type, 1, currentIds())
        r.onSuccess { d ->
            items = d.page.items
            page = d.page.page
            totalPages = d.page.totalPages
            if (d.filters.isNotEmpty()) filters = d.filters
        }.onFailure { error = it.message ?: "加载失败" }
        loading = false
    }

    LaunchedEffect(gridState, type, filterIdx, page, totalPages) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { last ->
                if (last >= items.size - 7 && page < totalPages && !loadingMore && !loading && error == null) {
                    loadingMore = true
                    val next = page + 1
                    HgApi.loadCategory(type, next, currentIds()).onSuccess { d ->
                        items = items + d.page.items
                        page = d.page.page
                        totalPages = d.page.totalPages
                    }
                    loadingMore = false
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        // 内容类型
        Row(
            modifier = Modifier.padding(horizontal = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HgApi.categoryTypes.forEach { pair ->
                TvFocusable(onConfirm = {
                    if (type != pair.first) {
                        type = pair.first
                        filterIdx = 0
                        filters = emptyList()
                    }
                }) { focused ->
                    val active = type == pair.first
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    active -> HgRed
                                    focused -> HgSurfaceFocused
                                    else -> HgSurface
                                },
                            )
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = pair.second,
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) androidx.compose.ui.graphics.Color.White else HgTextPrimary,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 题材筛选
        if (filters.isNotEmpty()) {
            LazyRowWithAll(
                filters = filters,
                selected = filterIdx,
                onSelect = { filterIdx = it },
            )
            Spacer(Modifier.height(14.dp))
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                loading -> CenterHint("正在加载分类…", showSpinner = true)
                error != null -> CenterHint("加载失败：" + error + "\n请检查网络后重试", false)
                items.isEmpty() -> CenterHint("该分类下暂无内容", false)
                else -> LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(6),
                    contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(items) { _, item ->
                        GridSeriesCard(item) { onOpenSeries(item.seriesId) }
                    }
                }
            }
            if (loadingMore) {
                Box(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = HgRed,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.width(22.dp).height(22.dp),
                    )
                }
            }
        }

        Text(
            text = "共 " + items.size + " 部 · 第 " + page + "/" + totalPages + " 页",
            fontSize = 11.sp,
            color = androidx.compose.ui.graphics.Color(0xFF6A6A70),
            modifier = Modifier.padding(horizontal = 48.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun LazyRowWithAll(
    filters: List<CategoryFilter>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip("全部", selected == 0) { onSelect(0) }
        }
        rowItemsIndexed(filters) { idx, f ->
            FilterChip(f.name, selected == idx + 1) { onSelect(idx + 1) }
        }
    }
}

@Composable
private fun FilterChip(text: String, active: Boolean, onClick: () -> Unit) {
    TvFocusable(onConfirm = onClick) { focused ->
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(
                    when {
                        active -> androidx.compose.ui.graphics.Color(0xFF3A2226)
                        focused -> HgSurfaceFocused
                        else -> androidx.compose.ui.graphics.Color(0xFF17171A)
                    },
                )
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                text = text,
                fontSize = 13.sp,
                color = if (active) HgRed else if (focused) androidx.compose.ui.graphics.Color.White else HgTextSecondary,
            )
        }
    }
}

@Composable
fun GridSeriesCard(item: SeriesSummary, onClick: () -> Unit) {
    TvFocusable(onConfirm = onClick) { focused ->
        FocusRing(focused = focused, shape = RoundedCornerShape(10.dp)) {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.74f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(HgSurface),
                ) {
                    AsyncImage(
                        model = item.cover,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    val badge = item.episodeText.ifBlank {
                        if (item.episodeCnt > 0) "全" + item.episodeCnt + "集" else ""
                    }
                    if (badge.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(androidx.compose.ui.graphics.Color(0xCC000000))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        ) {
                            Text(text = badge, fontSize = 10.sp, color = HgTextPrimary)
                        }
                    }
                    if (item.rating.isNotBlank() && item.rating != "0") {
                        Text(
                            text = item.rating,
                            fontSize = 11.sp,
                            color = androidx.compose.ui.graphics.Color(0xFFFFC94A),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                        )
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HgTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

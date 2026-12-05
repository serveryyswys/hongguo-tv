package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.SeriesSummary
import kotlinx.coroutines.delay

/**
 * 首页板块的二级列表页 —— 板块横排末尾那个「更多 ›」进来。
 *
 * 先把首页已经给的那批铺上，再按板块对应的分类翻页续，滚到底自动加载。
 */
@Composable
fun SectionListScreen(
    title: String,
    initialItems: List<SeriesSummary>,
    onOpenSeries: (String) -> Unit,
    onBack: () -> Unit,
) {
    val type = remember(title) { categoryTypeOf(title) }
    var items by remember(title) { mutableStateOf(initialItems) }
    var page by remember(title) { mutableIntStateOf(0) }
    var loading by remember(title) { mutableStateOf(false) }
    var ended by remember(title) { mutableStateOf(false) }
    var err by remember(title) { mutableStateOf<String?>(null) }
    val backRequester = remember { FocusRequester() }
    val gridState = rememberLazyGridState()

    LaunchedEffect(title) {
        delay(120)
        runCatching { backRequester.requestFocus() }
    }

    LaunchedEffect(type) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (loading || ended) return@collect
                if (items.isEmpty() || last >= items.size - 12) {
                    loading = true
                    val next = page + 1
                    runCatching { HgApi.loadCategory(type, next).getOrThrow() }
                        .onSuccess { cd ->
                            val fresh = cd.page.items.filter { it2 -> items.none { it.seriesId == it2.seriesId } }
                            items = items + fresh
                            page = next
                            ended = !cd.page.hasMore || fresh.isEmpty()
                        }
                        .onFailure { err = it.message }
                    loading = false
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton("← 返回", onBack, backRequester)
            Spacer(Modifier.width(18.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = HgTextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (ended) "共 " + items.size + " 部" else "共 " + items.size + " 部 · 可继续加载",
                color = HgTextSecondary,
                fontSize = 13.sp,
            )
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = 16.dp
            val pagePad = 48.dp
            val avail = (maxWidth - pagePad * 2).coerceAtLeast(320.dp)
            val cols = ((avail + gap) / (150.dp + gap)).toInt().coerceIn(4, 12)
            val cardW = (avail - gap * (cols - 1)) / cols

            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = gridState,
                contentPadding = PaddingValues(start = pagePad, end = pagePad, top = 4.dp, bottom = 30.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(items, key = { it.seriesId }) { item ->
                    SeriesCard(
                        item = item,
                        cardWidth = cardW,
                        onClick = { onOpenSeries(item.seriesId) },
                    )
                }
            }
        }
    }

    if (loading) {
        Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = HgRed, strokeWidth = 2.dp)
        }
    }
    err?.let {
        Text(
            text = "加载失败：" + it,
            color = Color(0xFFB0B0B8),
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 48.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun BackButton(text: String, onClick: () -> Unit, requester: FocusRequester) {
    TvFocusable(focusRequester = requester, onConfirm = onClick) { focused ->
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (focused) Color(0x33FFFFFF) else Color(0xFF232328))
                .then(
                    if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                    else Modifier
                )
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            Text(text = text, color = Color.White, fontSize = 14.sp)
        }
    }
}

/** 按板块名推断对应的分类 key（和 HgApi.categoryTypes 对齐）。 */
private fun categoryTypeOf(name: String): String = when {
    name.contains("漫画") -> "comic"
    name.contains("漫剧") || name.contains("漫") -> "comic-drama"
    name.contains("AI") || name.contains("ai") -> "ai-drama"
    else -> "real-drama"
}

package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.HomeFeed
import com.hongguo.tv.data.SeriesSummary
import kotlinx.coroutines.delay

private sealed interface HomeState {
    data object Loading : HomeState
    data class Ready(val feed: HomeFeed) : HomeState
    data class Error(val msg: String) : HomeState
}

@Composable
fun HomeScreen(
    onOpenSeries: (String) -> Unit,
    onOpenSection: (String, List<SeriesSummary>) -> Unit,
) {
    var state by remember { mutableStateOf<HomeState>(HomeState.Loading) }

    LaunchedEffect(Unit) {
        state = HomeState.Loading
        val r = HgApi.loadHome()
        state = r.fold(
            onSuccess = { HomeState.Ready(it) },
            onFailure = { HomeState.Error(it.message ?: "加载失败") },
        )
    }

    when (val s = state) {
        is HomeState.Loading -> CenterHint("正在加载热播短剧…", showSpinner = true)
        is HomeState.Error -> CenterHint("加载失败：" + s.msg + "\n请检查电视网络后重新打开应用", false)
        is HomeState.Ready -> HomeContent(s.feed, onOpenSeries, onOpenSection)
    }
}

@Composable
private fun HomeContent(
    feed: HomeFeed,
    onOpenSeries: (String) -> Unit,
    onOpenSection: (String, List<SeriesSummary>) -> Unit,
) {
    val firstCard = remember { FocusRequester() }
    var asked by remember { mutableStateOf(false) }

    LaunchedEffect(feed) {
        if (!asked) {
            asked = true
            delay(120)
            runCatching { firstCard.requestFocus() }
        }
    }

    // 自适应列宽：按可用宽度算出每行能放下几张完整卡片，
    // 卡片宽=(可用宽 - 间距)/列数，这样一行正好整张，不会被裁掉半张。
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 16.dp
        val pagePad = 48.dp
        val avail = (maxWidth - pagePad * 2).coerceAtLeast(320.dp)
        val minCard = 150.dp
        val cols = ((avail + gap) / (minCard + gap)).toInt().coerceIn(4, 12)
        val cardW = (avail - gap * (cols - 1)) / cols

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = pagePad, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(feed.sections.size) { si ->
                val section = feed.sections[si]
                Column {
                    Text(
                        text = section.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = HgTextPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        items(section.items.size) { ii ->
                            val item = section.items[ii]
                            SeriesCard(
                                item = item,
                                cardWidth = cardW,
                                focusRequester = if (si == 0 && ii == 0) firstCard else null,
                                onClick = { onOpenSeries(item.seriesId) },
                            )
                        }
                        // 横排末尾的「更多」——进该板块的二级列表页
                        item {
                            MoreCard(
                                cardWidth = cardW,
                                onClick = { onOpenSection(section.name, section.items) },
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun SeriesCard(
    item: SeriesSummary,
    cardWidth: androidx.compose.ui.unit.Dp = 132.dp,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    TvFocusable(
        focusRequester = focusRequester,
        onConfirm = onClick,
    ) { focused ->
        FocusRing(focused = focused, shape = RoundedCornerShape(10.dp)) {
            Column(modifier = Modifier.width(cardWidth)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.75f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(HgSurface),
                ) {
                    AsyncImage(
                        model = item.cover,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (item.episodeText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(androidx.compose.ui.graphics.Color(0xCC000000))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = item.episodeText,
                                fontSize = 10.sp,
                                style = MaterialTheme.typography.labelMedium,
                                color = HgTextPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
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

@Composable
fun CenterHint(text: String, showSpinner: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (showSpinner) {
                CircularProgressIndicator(color = HgRed, strokeWidth = 3.dp)
                Spacer(Modifier.height(16.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = HgTextSecondary,
            )
        }
    }
}

/** 板块末尾的「更多 ›」入口卡片，尺寸和海报卡一致，不破坏横排节奏。 */
@Composable
private fun MoreCard(cardWidth: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    TvFocusable(onConfirm = onClick) { focused ->
        FocusRing(focused = focused, shape = RoundedCornerShape(10.dp)) {
            Column(
                modifier = Modifier
                    .width(cardWidth)
                    .height(cardWidth * 4f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) Color(0x33FFFFFF) else Color(0xFF1A1A1F)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "更多",
                    color = if (focused) Color.White else Color(0xFFB8B8C0),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "查看全部",
                    color = if (focused) Color(0xFFD8D8DE) else Color(0xFF6E6E76),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

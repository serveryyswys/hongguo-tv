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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguo.tv.data.HistoryEntry
import com.hongguo.tv.data.HistoryStore

@Composable
fun HistoryScreen(onOpenSeries: (String) -> Unit) {
    var entries by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(tick) {
        entries = HistoryStore.list()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "观看历史",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = HgTextPrimary,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "共 " + entries.size + " 部 · 仅保存在本机",
                fontSize = 12.sp,
                color = HgTextSecondary,
            )
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                TvFocusable(onConfirm = {
                    HistoryStore.clear()
                    tick++
                }) { focused ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (focused) HgRed else HgSurface)
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = "清除全部",
                            fontSize = 14.sp,
                            color = if (focused) Color.White else HgTextSecondary,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (entries.isEmpty()) {
            CenterHint("还没有观看记录\n从首页挑一部短剧开始看吧", false)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(entries) { _, e ->
                    HistoryCard(e) { onOpenSeries(e.seriesId) }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(e: HistoryEntry, onClick: () -> Unit) {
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
                        model = e.cover,
                        contentDescription = e.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(26.dp)
                            .background(Color(0xCC000000)),
                    ) {
                        Text(
                            text = "看到第 " + (e.episodeIndex + 1) + " 集",
                            fontSize = 11.sp,
                            color = HgTextPrimary,
                            modifier = Modifier.padding(start = 7.dp, top = 5.dp),
                        )
                    }
                    // 进度条
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color(0x33FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((e.percent.coerceIn(1, 100)) / 100f)
                                .height(3.dp)
                                .background(HgRed),
                        )
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    text = e.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HgTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (e.episodeCnt > 0) "共 " + e.episodeCnt + " 集" else "短剧",
                    fontSize = 11.sp,
                    color = HgTextSecondary,
                )
            }
        }
    }
}

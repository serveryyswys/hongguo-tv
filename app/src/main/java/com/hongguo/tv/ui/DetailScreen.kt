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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.util.Log
import android.widget.Toast
import coil.compose.AsyncImage
import com.hongguo.tv.data.EpisodeItem
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.SeriesDetail

private sealed interface DetailState {
    data object Loading : DetailState
    data class Ready(val detail: SeriesDetail) : DetailState
    data class Error(val msg: String) : DetailState
}

@Composable
fun DetailScreen(
    seriesId: String,
    sessionTick: Int,
    loggedIn: Boolean,
    onPlay: (SeriesDetail, List<EpisodeItem>, Int) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    var state by remember { mutableStateOf<DetailState>(DetailState.Loading) }
    var episodes by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }
    var reloadTick by remember { mutableStateOf(0) }

    LaunchedEffect(seriesId, reloadTick, sessionTick) {
        state = DetailState.Loading
        HgApi.loadDetail(seriesId).fold(
            onSuccess = { state = DetailState.Ready(it) },
            onFailure = { state = DetailState.Error(it.message ?: "加载失败") },
        )
    }

    // 番茄通道：一次拿到这部剧的全部剧集，不再受网页版只下发 5 个 vid 的限制。
    LaunchedEffect(seriesId) {
        episodes = HgApi.albumEpisodes(seriesId).getOrDefault(emptyList())
        Log.i("DetailEp", "series=$seriesId episodes=" + episodes.size)
    }

    when (val s = state) {
        is DetailState.Loading -> CenterHint("正在加载剧集…", true)
        is DetailState.Error -> ErrorPane("加载失败：" + s.msg, onBack)
        is DetailState.Ready -> DetailContent(
            detail = s.detail,
            episodes = episodes,
            loggedIn = loggedIn,
            onPlay = onPlay,
            onBack = onBack,
            onLogin = onLogin,
            onLogout = {
                onLogout()
                reloadTick++
            },
        )
    }
}

@Composable
private fun DetailContent(
    detail: SeriesDetail,
    episodes: List<EpisodeItem>,
    loggedIn: Boolean,
    onPlay: (SeriesDetail, List<EpisodeItem>, Int) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    val ctx = LocalContext.current
    val firstEp = remember { FocusRequester() }
    var askedFocus by remember { mutableStateOf(false) }

    LaunchedEffect(detail) {
        if (!askedFocus) {
            askedFocus = true
            kotlinx.coroutines.delay(100)
            runCatching { firstEp.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 1500.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 48.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvFocusable(onConfirm = onBack) { focused ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (focused) HgRed else HgSurface)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "← 返回",
                            fontSize = 14.sp,
                            color = if (focused) androidx.compose.ui.graphics.Color.White else HgTextSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Row {
                Box(
                    modifier = Modifier
                        .width(176.dp)
                        .aspectRatio(0.74f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HgSurface),
                ) {
                    AsyncImage(
                        model = detail.cover,
                        contentDescription = detail.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(Modifier.width(28.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = HgTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (detail.rating.isNotBlank() && detail.rating != "0") {
                            Text(
                                text = detail.rating,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color(0xFFFFC94A),
                            )
                            Spacer(Modifier.width(16.dp))
                        }
                        Text(
                            text = "共 " + detail.episodeCnt + " 集",
                            fontSize = 15.sp,
                            color = HgTextSecondary,
                        )
                        if (loggedIn) {
                            Spacer(Modifier.width(14.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(androidx.compose.ui.graphics.Color(0x2234C759))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = "已登录",
                                    fontSize = 11.sp,
                                    color = androidx.compose.ui.graphics.Color(0xFF4ADE80),
                                )
                            }
                        }
                    }

                    if (detail.tags.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = detail.tags.joinToString(" · "),
                            fontSize = 13.sp,
                            color = androidx.compose.ui.graphics.Color(0xFF7E7E88),
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = detail.intro,
                        style = MaterialTheme.typography.bodyMedium,
                        color = androidx.compose.ui.graphics.Color(0xFFB4B4BC),
                        lineHeight = 24.sp,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(26.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "选集",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = HgTextPrimary,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = if (episodes.isNotEmpty())
                        "全 " + episodes.size + " 集 · 点任意集直接播放"
                    else
                        "网页版可播 " + detail.vids.size + " / " + detail.episodeCnt + " 集",
                    fontSize = 12.sp,
                    color = Color6A,
                )
            }

            Spacer(Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(12),
                contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                val total = if (episodes.isNotEmpty()) episodes.size else detail.episodeCnt
                itemsIndexed((0 until total).toList()) { i, _ ->
                    val locked = episodes.isEmpty() && i >= detail.vids.size
                    EpisodeCell(
                        index = i,
                        locked = locked,
                        focusRequester = if (i == 0) firstEp else null,
                        onClick = {
                            if (locked) {
                                Toast.makeText(
                                    ctx,
                                    "第 " + (i + 1) + " 集起请在手机「红果短剧」App 观看（网页版仅提供前 " + detail.vids.size + " 集）",
                                    Toast.LENGTH_LONG,
                                ).show()
                            } else if (i < total) {
                                onPlay(detail, episodes, i)
                            }
                        },
                    )
                }
            }
        }
    }
}

private val Color6A = androidx.compose.ui.graphics.Color(0xFF6A6A70)

@Composable
private fun EpisodeCell(
    index: Int,
    locked: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    TvFocusable(
        focusRequester = focusRequester,
        onConfirm = onClick,
    ) { focused ->
        // 锁定的集数聚焦时不再变红（v1.1 的 bug：锁定格和可播格视觉上没有区别）
        val bg = when {
            focused && !locked -> HgRed
            focused && locked -> androidx.compose.ui.graphics.Color(0xFF3C3C44)
            locked -> androidx.compose.ui.graphics.Color(0xFF161618)
            else -> HgSurface
        }
        val textColor = when {
            focused && !locked -> androidx.compose.ui.graphics.Color.White
            locked -> androidx.compose.ui.graphics.Color(0xFF62626A)
            else -> HgTextPrimary
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = (index + 1).toString(),
                fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
            )
            if (locked) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color(0xFF4A4A52)),
                )
            }
        }
    }
}
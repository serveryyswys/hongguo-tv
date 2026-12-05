package com.hongguo.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.hongguo.tv.data.EpisodeItem
import com.hongguo.tv.data.FeedSource
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.KeyBus
import com.hongguo.tv.data.SeriesSummary
import com.hongguo.tv.data.SettingsStore
import com.hongguo.tv.data.TomatoCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 竖屏短视频推荐流 —— 对标云视听小电视 / 华数鲜时光的「推荐」。
 *
 * 交互：
 *  - ↑ ↓ 上下刷视频（到头了就不消费，焦点自然回到顶栏，能出去）
 *  - OK 播放 / 暂停
 *  - ← → 快退 / 快进 10 秒
 *  - 菜单键 打开菜单（观看全集 / 查看详情）
 *
 * 每个条目播的是这部剧的第 1 集，方便「刷到就想看」的场景；
 * 要看全剧就从菜单进连播。
 */
@Composable
fun FeedScreen(
    /** 由 App 层统一持有，整个 App 只有一个播放器实例 —— WSA / 电视盒子的 HEVC 软解实例数很少，
     *  推荐流和播放页各建一个会直接撞 Error 0x80001001（解码器资源耗尽）。 */
    player: ExoPlayer,
    startIndex: Int = 0,
    onIndexChange: (Int) -> Unit = {},
    /** 第一条再按 ↑ 时把焦点交还顶栏的「推荐」，否则焦点系统会瞎找（实测落到「历史」）。 */
    onUpToTab: () -> Unit = {},
    onWatchFull: (SeriesSummary) -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val context = LocalContext.current

    var list by remember { mutableStateOf<List<SeriesSummary>>(emptyList()) }
    var listErr by remember { mutableStateOf<String?>(null) }

    var index by remember { mutableIntStateOf(startIndex) }
    var loading by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var osd by remember { mutableStateOf<String?>(null) }
    var osdTick by remember { mutableIntStateOf(0) }
    var lastSeekAt by remember { mutableLongStateOf(0L) }
    /** 底部剧名信息栏：播放几秒后自动收起，按键时再出现，别一直压着画面。 */
    var infoTick by remember { mutableIntStateOf(0) }
    var infoVisible by remember { mutableStateOf(true) }
    /** 长按确认弹出菜单后，同一次长按的松手要吃掉，否则会落到菜单第一项上被当成确认。 */
    var swallowUp by remember { mutableStateOf(false) }

    // MENU 键在部分遥控器上到不了 Compose（被系统先吃掉），
    // 走 Activity 级按键总线才收得到 —— 和播放页同一套。
    DisposableEffect(Unit) {
        KeyBus.handler = { ev ->
            if (ev.action != android.view.KeyEvent.ACTION_DOWN) {
                false
            } else if (KeyBus.isMenuKey(ev.keyCode)) {
                menuOpen = !menuOpen
                infoTick++
                true
            } else {
                false
            }
        }
        onDispose { KeyBus.handler = null }
    }

    // 共享播放器只停不释放，否则把播放页要用实例也一起废掉了
    DisposableEffect(player) {
        player.playWhenReady = true
        player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
        onDispose {
            runCatching {
                player.stop()
                player.clearMediaItems()
            }
        }
    }

    // 推荐流数据：首页热播当种子，刷到底再按分类翻页续命。
    // 单靠首页只有 27 条，来回刷是同一批，不算推荐流。
    var fetching by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        FeedSource.reset()
        try {
            list = FeedSource.initial()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            listErr = t.message ?: "推荐流加载失败"
        }
    }

    // 快刷到尾部时自动补货：剩 8 条以内就去要下一批，别等最后一条才开始拉
    LaunchedEffect(index, list.size) {
        if (list.isEmpty() || index < list.size - 8 || fetching) return@LaunchedEffect
        fetching = true
        try {
            val more = FeedSource.next()
            if (more.isNotEmpty()) list = list + more
        } finally {
            fetching = false
        }
    }

    fun showOsd(t: String) {
        osd = t
        osdTick++
    }

    // 切到某一条：拉第 1 集 → 解析 → 下载解密 → 播放
    LaunchedEffect(index, list) {
        val s = list.getOrNull(index) ?: return@LaunchedEffect
        err = null
        menuOpen = false
        loading = true
        try {
            runCatching {
                player.stop()
                player.clearMediaItems()
            }
            val eps = HgApi.albumEpisodes(s.seriesId).getOrThrow()
            val ep: EpisodeItem = eps.firstOrNull() ?: error("这部剧还没有可播的剧集")
            val ready = TomatoCache.prepare(context, ep.vid, SettingsStore.preferredHeight)
            player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(ready.file).toString()))
            player.prepare()
            player.playWhenReady = true
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            err = t.message ?: "播放失败"
        } finally {
            loading = false
        }
    }

    // 把当前条目报给上层，这样从「观看全集」连播返回时还能停在原来那一部

    // 当前这部开始播之后，后台把下一部准备好（拉剧集 + 下载 + 解密进缓存），
    // 这样按 ↓ 切过去时番茄缓存直接命中，做到无缝。
    LaunchedEffect(index, list) {
        val next = list.getOrNull(index + 1) ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val eps = HgApi.albumEpisodes(next.seriesId).getOrThrow()
                val ep = eps.firstOrNull() ?: return@runCatching
                TomatoCache.prepare(context, ep.vid, SettingsStore.preferredHeight)
            }
        }
    }

    LaunchedEffect(index) { onIndexChange(index) }

    LaunchedEffect(osdTick) {
        if (osd == null) return@LaunchedEffect
        delay(1600)
        osd = null
    }

    // 换一条视频时重新显示 4 秒，之后收起；按键会再把 infoTick 顶一次
    LaunchedEffect(index, infoTick) {
        infoVisible = true
        delay(4000)
        infoVisible = false
    }

    LaunchedEffect(player) {
        while (true) {
            playing = player.isPlaying
            delay(400)
        }
    }

    // 根容器吃方向键：必须 focusable，否则按键会被顶栏接走
    val rootRequester = remember { FocusRequester() }
    val menuFirstRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(200)
        runCatching { rootRequester.requestFocus() }
    }

    // 菜单开关时在「根容器 ⇄ 第一项」之间交接焦点，
    // 否则菜单弹出来了焦点还留在背景上，方向键全被根容器的 onPreviewKeyEvent 吃掉。
    LaunchedEffect(menuOpen) {
        delay(120)
        runCatching { if (menuOpen) menuFirstRequester.requestFocus() else rootRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) {
                    // 长按确认刚弹出菜单时焦点已经跳到第一项，
                    // 这一下松手如果放过去就会直接触发「观看全集」。
                    if (swallowUp) {
                        swallowUp = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                infoTick++
                when (ev.key) {
                    Key.DirectionUp -> {
                        if (menuOpen) {
                            false
                        } else if (index > 0) {
                            index -= 1
                            true
                        } else {
                            onUpToTab()
                            true
                        }
                    }
                    Key.DirectionDown -> {
                        if (menuOpen) {
                            false
                        } else if (index < list.size - 1) {
                            index += 1
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (menuOpen) return@onPreviewKeyEvent false
                        val delta = if (ev.key == Key.DirectionLeft) -10_000L else 10_000L
                        val now = System.currentTimeMillis()
                        if (now - lastSeekAt < 250L) return@onPreviewKeyEvent true
                        lastSeekAt = now
                        val dur = player.duration.coerceAtLeast(0L)
                        val target = (player.currentPosition + delta).coerceIn(0L, dur)
                        player.seekTo(target)
                        showOsd(if (delta > 0) "快进 10 秒" else "快退 10 秒")
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (menuOpen) {
                            false // 交给菜单行自己的 onConfirm
                        } else if (ev.nativeKeyEvent.repeatCount > 0) {
                            // 长按 OK 呼出「更多」菜单。
                            // 极米这类遥控器的菜单键根本到不了 App，长按 OK 是保底入口，
                            // 任何能按确定的遥控器都走这条。
                            menuOpen = true
                            infoTick++
                            swallowUp = true
                            true
                        } else if (loading || player.mediaItemCount == 0) {
                            // 还在拉签名 / 下载 / 解密，这时切换播放态没有意义，
                            // 又容易和加载流程抢状态 —— 直接提示就好
                            showOsd("正在准备…")
                            true
                        } else {
                            if (player.isPlaying) player.pause() else player.play()
                            showOsd(if (player.isPlaying) "继续播放" else "已暂停")
                            true
                        }
                    }
                    Key.Menu -> {
                        menuOpen = !menuOpen
                        true
                    }
                    Key.Escape -> false
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                }
            },
            update = { view ->
                // 统一自适应：不裁画面，竖屏剧宁可左右留黑边也不切掉内容。
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 底部渐变：竖屏流的画面往往很亮，白字直接压上去几乎看不见
        // ---------- 右下信息栏 ----------
        val cur = list.getOrNull(index)
        if (cur != null) {
            val infoAlpha by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (infoVisible || menuOpen) 1f else 0f,
                animationSpec = androidx.compose.animation.core.tween(320),
                label = "feedInfo",
            )
            // 底部渐变遮罩跟着信息栏一起淡出，否则字没了还压着一片黑。
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(420.dp)
                    .alpha(infoAlpha)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC000000), Color(0xF2000000)),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 56.dp, end = 380.dp, bottom = 48.dp)
                    .widthIn(max = 900.dp)
                    .alpha(infoAlpha),
            ) {
                Text(
                    text = cur.title,
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "第 1 集 · 共 " + cur.episodeCnt + " 集",
                        color = Color(0xFFD6D6DC),
                        fontSize = 15.sp,
                    )
                    if (cur.rating.isNotBlank() && cur.rating != "0") {
                        Spacer(Modifier.width(16.dp))
                        Text(text = cur.rating + " 分", color = HgRed, fontSize = 15.sp)
                    }
                }
                if (cur.tags.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = cur.tags.replace("·", "、"),
                        color = Color(0xFF8F8F98),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (cur.intro.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = cur.intro,
                        color = Color(0xFFA8A8B0),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "↑ ↓ 切换　OK 播放/暂停　← → 快退快进　菜单 更多",
                    color = Color(0xFF6E6E76),
                    fontSize = 12.sp,
                )
            }

        }

        // ---------- 加载 / 错误 ----------
        if (loading) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x99000000))
                    .padding(horizontal = 28.dp, vertical = 20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.width(22.dp).height(22.dp), color = HgRed)
                    Spacer(Modifier.width(14.dp))
                    Text(text = "正在准备…", color = Color.White, fontSize = 15.sp)
                }
            }
        }

        val message = err ?: listErr
        if (message != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = "播放失败：" + message, color = Color(0xFFFF9A9A), fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Text(text = "按 ↑ ↓ 换一部，或返回键回首页", color = Color(0xFF9A9AA2), fontSize = 13.sp)
            }
        }

        // ---------- OSD ----------
        // OSD 走标准 TV 客户端语义：底部进度浮层，不是居中 toast。
        // 顶栏占 96dp，所以这里往下留出，和长剧播放页的位置大致对齐。
        osd?.let { t ->
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // 底部信息栏（剧名/集数/操作提示）占着最下面约 190dp，
                    // OSD 得让开它，否则进度条会压在提示文字上
                    .padding(start = 120.dp, end = 120.dp, bottom = 210.dp),
            ) {
                Text(
                    text = t,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                val dur = runCatching { player.duration }.getOrDefault(0L)
                val pos = runCatching { player.currentPosition }.getOrDefault(0L)
                if (dur > 0) {
                    Spacer(Modifier.height(8.dp))
                    val frac = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x55FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(HgRed),
                        )
                    }
                }
            }
        }

        // ---------- 菜单 ----------
        if (menuOpen) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 72.dp)
                    .width(360.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF2101012))
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "更多",
                    color = Color(0xFF9A9AA2),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 6.dp, bottom = 4.dp),
                )
                FeedMenuRow("观看全集", requester = menuFirstRequester) {
                    menuOpen = false
                    onWatchFull(cur ?: return@FeedMenuRow)
                }
                FeedMenuRow("查看详情") {
                    menuOpen = false
                    cur?.let { onOpenDetail(it.seriesId) }
                }
                FeedMenuRow("重新播放") {
                    menuOpen = false
                    player.seekTo(0)
                    player.play()
                    showOsd("从头播放")
                }
                FeedMenuRow("关闭菜单") { menuOpen = false }
            }
        }
    }
}

@Composable
private fun FeedMenuRow(text: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    TvFocusable(focusRequester = requester, onConfirm = onClick) { focused ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(if (focused) HgRed else Color(0xFF26262B))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(text = text, color = Color.White, fontSize = 16.sp)
        }
    }
}

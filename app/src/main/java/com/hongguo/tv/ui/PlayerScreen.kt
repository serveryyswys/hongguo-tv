package com.hongguo.tv.ui

import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.KeyEvent as AndroidKeyEvent
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.hongguo.tv.data.EpisodeItem
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.HistoryEntry
import com.hongguo.tv.data.HistoryStore
import com.hongguo.tv.data.KeyBus
import com.hongguo.tv.data.SeriesDetail
import com.hongguo.tv.data.SessionStore
import com.hongguo.tv.data.SettingsStore
import com.hongguo.tv.data.TomatoPlay
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val SEEK_STEP_MS = 10_000L

/** 倍速档位。 */
private val SPEED_STEPS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/** 播放页底部弹出的面板。 */
private enum class PlayerPanel { None, Quality, Episode, Speed }

private fun qualityText(h: Int): String = if (h <= 0) "自动" else h.toString() + "P"

private fun speedText(s: Float): String = if (abs(s - 1f) < 0.01f) "1.0x" else s.toString() + "x"

/**
 * 播放页。
 *
 * 交互照主流 TV 端（奇异果 / 芒果 / 云视听）的做法来：
 *  - 播放中按 OK 或菜单键呼出底部控制条，4 秒无操作自动收起；
 *  - 控制条是一排**可聚焦按钮**（播放暂停 / 快退 / 快进 / 上一集 / 下一集 /
 *    清晰度 / 选集 / 倍速 / 画面），左右键在按钮间移动，OK 执行；
 *  - 点「清晰度 / 选集 / 倍速」在底部弹出横向选项面板，左右选、OK 应用、返回关闭；
 *  - 返回键：面板打开先关面板，控制条显示先收起，否则退出播放。
 *
 * 焦点管理：根 Box 本身 focusable，负责在没有 UI 时接住按键（并用
 * onPreviewKeyEvent 兜住菜单键 / ESC，因为各家遥控器返回键码值不一样）；
 * 控制条显示时焦点交给播放按钮，面板打开时交给面板第一项。
 */
@Composable
fun PlayerScreen(
    detail: SeriesDetail,
    episodes: List<EpisodeItem>,
    startIndex: Int,
    /** 全 App 共用的那一个播放器实例，见 FeedScreen 里的说明。 */
    player: ExoPlayer,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    /** 番茄通道拿到全剧集时用 episodes，否则退回网页版下发的 5 个 vid。 */
    val useTomato = episodes.isNotEmpty()
    val epCount = if (useTomato) episodes.size else detail.vids.size
    val maxIndex = (epCount - 1).coerceAtLeast(0)

    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, maxIndex)) }
    var url by remember { mutableStateOf<String?>(null) }
    var errMsg by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    /** 每次唤出控制条自增，用来重置"自动收起"计时（不能用 position 当 key）。 */
    var controlsTick by remember { mutableIntStateOf(0) }
    var isPortrait by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(SettingsStore.zoomPortrait) }
    var finishedAll by remember { mutableStateOf(false) }

    // ---- 播放设置 ----
    var play by remember { mutableStateOf<TomatoPlay?>(null) }
    var qualityHeight by remember { mutableIntStateOf(SettingsStore.preferredHeight) }
    var speed by remember { mutableFloatStateOf(if (SettingsStore.speed > 0f) SettingsStore.speed else 1f) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf(PlayerPanel.None) }
    /** 换清晰度重载时保留播放进度。 */
    var pendingSeekMs by remember { mutableLongStateOf(0L) }

    /** 遥控器操作反馈（暂停 / 快进 10 秒…），显示 1.2 秒自动消失。 */
    var osd by remember { mutableStateOf<String?>(null) }
    var osdTick by remember { mutableIntStateOf(0) }
    /** 长按连续 seek 的节流时间戳。 */
    var lastSeekAt by remember { mutableLongStateOf(0L) }

    /**
     * 自动连播的关键：播放器回调只置「该切下一集」的标记，集数推进交给协程串行执行。
     * v1.1 直接在 onPlaybackStateChanged 里 index++，而切集要先异步取播放地址，
     * 这期间 player 仍停在 STATE_ENDED，回调被反复触发，集数一路连跳到底然后自动退出。
     */
    var pendingNext by remember { mutableStateOf(false) }

    val rootRequester = remember { FocusRequester() }
    val playRequester = remember { FocusRequester() }
    val panelFirstRequester = remember { FocusRequester() }

    // 播放器由 App 层持有；这里只重置状态，绝不能在 onDispose 里 release
    DisposableEffect(player) {
        player.playWhenReady = true
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setPlaybackSpeed(speed)
        onDispose { }
    }

    val indexNow by rememberUpdatedState(index)
    val posNow by rememberUpdatedState(position)
    val durNow by rememberUpdatedState(duration)

    fun bumpControls() {
        showControls = true
        controlsTick++
    }

    fun showOsd(text: String) {
        osd = text
        osdTick++
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    if (SettingsStore.autoNext) pendingNext = true else finishedAll = true
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                isPortrait = videoSize.height > videoSize.width && videoSize.width > 0
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e("PlayerTomato", "player error " + error.errorCodeName, error)
                errMsg = "播放出错：" + error.errorCodeName
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            runCatching {
                HistoryStore.record(
                    HistoryEntry(
                        seriesId = detail.seriesId,
                        title = detail.title,
                        cover = detail.cover,
                        episodeIndex = indexNow,
                        episodeCnt = detail.episodeCnt,
                        positionMs = posNow,
                        durationMs = durNow,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
            player.stop()
            player.clearMediaItems()
        }
    }

    // 切集 / 换清晰度时先把播放器拉离 ENDED，再异步取新地址
    LaunchedEffect(index, useTomato, reloadKey) {
        url = null
        errMsg = null
        if (reloadKey == 0 || pendingSeekMs == 0L) {
            position = 0L
            duration = 0L
        }
        runCatching {
            player.stop()
            player.clearMediaItems()
        }
        if (useTomato) {
            val ep = episodes.getOrNull(index)
            if (ep == null) {
                errMsg = "没有这一集"
                return@LaunchedEffect
            }
            try {
                // 下载 + 解密必须离开主线程，否则 NetworkOnMainThreadException
                val ready = com.hongguo.tv.data.TomatoCache.prepare(context, ep.vid, qualityHeight)
                play = ready.play
                url = android.net.Uri.fromFile(ready.file).toString()
            } catch (t: Throwable) {
                // 切集时上一个 LaunchedEffect 会被取消，这不是错误，不能弹提示
                if (t is kotlinx.coroutines.CancellationException) throw t
                Log.e("PlayerTomato", "err", t)
                errMsg = t.message ?: "播放准备失败"
            }
        } else {
            HgApi.playUrl(detail.vids[index]).fold(
                onSuccess = { url = it },
                onFailure = { errMsg = it.message ?: "取播放地址失败" },
            )
        }
    }

    LaunchedEffect(url) {
        val u = url ?: return@LaunchedEffect
        val resume = if (pendingSeekMs > 0L) {
            pendingSeekMs.also { pendingSeekMs = 0L }
        } else {
            HistoryStore.find(detail.seriesId)
                ?.takeIf { it.episodeIndex == index }
                ?.positionMs ?: 0L
        }
        player.setMediaItem(MediaItem.fromUri(u))
        player.prepare()
        if (resume > 2000L) player.seekTo(resume)
        player.setPlaybackSpeed(speed)
        player.playWhenReady = true
        bumpControls()
    }

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = if (player.duration > 0) player.duration else 0L
            delay(500)
        }
    }

    LaunchedEffect(pendingNext) {
        if (!pendingNext) return@LaunchedEffect
        pendingNext = false
        if (index < maxIndex) index += 1 else finishedAll = true
    }

    LaunchedEffect(finishedAll) {
        if (finishedAll) {
            delay(1600)
            onExit()
        }
    }

    /** OSD 提示 1.2 秒自动消失；重复按同一个键靠 osdTick 重新计时。 */
    LaunchedEffect(osdTick) {
        if (osd == null) return@LaunchedEffect
        delay(1200)
        osd = null
    }

    /** 控制条自动收起。key 只能用 controlsTick / panel —— 之前用 position 每 500ms 重置，永远收不起来。 */
    LaunchedEffect(controlsTick, showControls, panel) {
        if (!showControls || panel != PlayerPanel.None) return@LaunchedEffect
        val sec = SettingsStore.controlsSeconds
        if (sec <= 0) return@LaunchedEffect
        delay(sec * 1000L)
        showControls = false
    }

    /** 焦点跟着界面走：面板 → 控制条 → 根容器（静默态）。 */
    LaunchedEffect(showControls, panel) {
        delay(120)
        val target = when {
            panel != PlayerPanel.None -> panelFirstRequester
            showControls -> playRequester
            else -> rootRequester
        }
        // 目标节点可能刚进组合还没 attach，失败就再等一帧重试，避免焦点落空
        val ok = runCatching { target.requestFocus(); true }.getOrDefault(false)
        if (!ok) {
            delay(120)
            runCatching { target.requestFocus() }.onFailure {
                Log.w("PlayerKey", "requestFocus fail", it)
            }
        }
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
        bumpControls()
    }

    /** 只跳进度，不唤控制条 —— 静默态连续快进靠它，弹控制条会打断长按。 */
    fun seekBy(delta: Long) {
        val target = (player.currentPosition + delta).coerceIn(0L, duration.coerceAtLeast(0L))
        player.seekTo(target)
        position = target
    }

    /**
     * 遥控器左右键：单击跳 10 秒，长按连续跳。
     * Android 长按每 ~50ms 抛一次 repeat，全接会变成 seek 风暴（画面一顿一顿），
     * 这里节流到 200ms 一次，手感接近奇异果的连续快进。
     */
    fun seekRepeat(delta: Long, repeat: Int) {
        if (repeat > 0) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSeekAt < 200L) return
            lastSeekAt = now
        } else {
            lastSeekAt = SystemClock.elapsedRealtime()
        }
        seekBy(delta)
        showOsd(if (delta > 0) "快进 " + (delta / 1000L) + " 秒" else "快退 " + (-delta / 1000L) + " 秒")
    }

    fun reloadAtCurrentQuality() {
        pendingSeekMs = player.currentPosition
        reloadKey++
    }

    fun changeQuality(h: Int) {
        panel = PlayerPanel.None
        if (h == qualityHeight) return
        qualityHeight = h
        SettingsStore.preferredHeight = h
        reloadAtCurrentQuality()
    }

    fun changeSpeed(s: Float) {
        panel = PlayerPanel.None
        speed = s
        SettingsStore.speed = s
        player.setPlaybackSpeed(s)
        bumpControls()
    }

    fun jumpTo(i: Int) {
        panel = PlayerPanel.None
        if (i in 0..maxIndex && i != index) index = i
        bumpControls()
    }

    /** 返回键统一语义：先关面板，再收控制条，最后退出。 */
    fun handleBack() {
        when {
            panel != PlayerPanel.None -> {
                panel = PlayerPanel.None
                bumpControls()
            }
            showControls -> showControls = false
            else -> onExit()
        }
    }

    BackHandler { handleBack() }

    /**
     * 再兜一层 Activity 级按键：
     * 控制条收起后界面上没有任何可聚焦控件，Compose 焦点可能整个丢掉，
     * 此时只有 dispatchKeyEvent 这条路还稳。极米遥控器的返回键发的是 ESC(111)，
     * 一并在这里处理。
     */
    val backNow by rememberUpdatedState { handleBack() }
    /** 静默态：控制条与面板都不在，方向键可以直接生效。 */
    val silentNow by rememberUpdatedState(!showControls && panel == PlayerPanel.None)
    /** 还没拿到播放地址时按暂停没有意义，直接忽略。 */
    val readyNow by rememberUpdatedState(play != null)
    val showControlsNow by rememberUpdatedState(showControls)
    val panelNow by rememberUpdatedState(panel)
    val bumpNow by rememberUpdatedState {
        showControls = true
        controlsTick++
    }
    val togglePlayNow by rememberUpdatedState {
        val playing = player.isPlaying
        if (playing) player.pause() else player.play()
        showOsd(if (playing) "已暂停" else "继续播放")
        controlsTick++
    }
    val seekNow by rememberUpdatedState { d: Long, r: Int -> seekRepeat(d, r) }
    DisposableEffect(Unit) {
        KeyBus.handler = { ev ->
            if (KeyBus.isMenuKey(ev.keyCode)) {
                // 菜单键：永远唤出控制条（面板开着就先关面板）。
                // 别做成 toggle —— 控制条恰好还亮着时按菜单反而会收起来，很反直觉。
                // 码值不统一，交给 KeyBus.isMenuKey 认。
                if (panelNow != PlayerPanel.None) panel = PlayerPanel.None
                bumpNow()
                true
            } else when (ev.keyCode) {
                AndroidKeyEvent.KEYCODE_BACK, AndroidKeyEvent.KEYCODE_ESCAPE -> {
                    backNow(); true
                }
                // 静默态左右键 = 快退 / 快进（长按连续），不再做成按钮
                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (silentNow) { seekNow(-SEEK_STEP_MS, ev.repeatCount); true } else false
                }
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (silentNow) { seekNow(SEEK_STEP_MS, ev.repeatCount); true } else false
                }
                // 静默态上下键 = 唤出控制条，再从按钮里挑功能
                AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (silentNow) { bumpNow(); true } else false
                }
                // 静默态 OK = 暂停 / 继续播放
                AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                -> {
                    if (silentNow && readyNow) { togglePlayNow(); true } else false
                }
                else -> false
            }
        }
        onDispose { KeyBus.handler = null }
    }

    val qualityOptions = listOf(0) + (play?.streamsByQuality()?.map { it.height } ?: emptyList())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { ev ->
                Log.i("PlayerKey", "key " + ev.key + " type=" + ev.type)
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    // 菜单键：面板开着先关面板，否则唤出控制条
                    Key.Menu -> {
                        if (panel != PlayerPanel.None) {
                            panel = PlayerPanel.None
                            bumpControls()
                        } else {
                            bumpControls()
                        }
                        true
                    }
                    // 各家遥控器返回键码值不一致：极米这类发 ESC，必须在这里兜住
                    Key.Escape -> {
                        handleBack(); true
                    }
                    // 静默态按 OK 呼出控制条；控制条显示时不能吃这个键，否则按钮收不到
                    Key.DirectionCenter, Key.Enter -> {
                        if (!showControls && panel == PlayerPanel.None) {
                            bumpControls(); true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            },
    ) {
        // 静默态的焦点锚点：必须常驻在组合里，不能随控制条一起被移除，
        // 否则消失瞬间锚点也跟着没了，整棵 Compose 树失去焦点、遥控器全部失灵。
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .width(1.dp)
                .height(1.dp)
                .focusRequester(rootRequester)
                .focusable(),
        )

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    // 播放器自己别抢焦点，否则遥控器按键会被吞
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = if (zoomed) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // ---------------- 顶部信息条 ----------------
        AnimatedVisibility(
            visible = showControls && panel == PlayerPanel.None,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xCC000000), Color(0x00000000))),
                    )
                    .padding(horizontal = 44.dp, vertical = 24.dp),
            ) {
                Text(
                    text = detail.title,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "第 " + (index + 1) + " 集 / 共 " + epCount + " 集",
                        fontSize = 14.sp,
                        color = Color(0xFFD0D0D6),
                    )
                    if (!useTomato && detail.vids.size < detail.episodeCnt) {
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = if (SessionStore.loggedIn) {
                                "网页版仅提供前 " + detail.vids.size + " 集"
                            } else {
                                "未登录仅可看前 " + detail.vids.size + " 集"
                            },
                            fontSize = 14.sp,
                            color = Color(0xFFFFB4B4),
                        )
                    }
                    if (isPortrait) {
                        Spacer(Modifier.width(14.dp))
                        Text("竖屏", fontSize = 14.sp, color = Color(0xFFA8D8FF))
                    }
                }
            }
        }

        // ---------------- 底部控制条 ----------------
        AnimatedVisibility(
            visible = showControls && panel == PlayerPanel.None,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0x00000000), Color(0xE6000000))),
                    )
                    // 控制条里按方向键移动焦点也算"有操作"，得重新计时，
                    // 否则用户还在挑按钮，4 秒一到整条就没了。
                    .onPreviewKeyEvent {
                        controlsTick++
                        false
                    }
                    .padding(horizontal = 44.dp, vertical = 26.dp),
            ) {
                ProgressBar(position = position, duration = duration)

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = fmt(position) + " / " + fmt(duration),
                        fontSize = 13.sp,
                        color = Color(0xFFD0D0D6),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = qualityText(qualityHeight) + " · " +
                            (if (zoomed) "铺满" else "适应") + " · " + speedText(speed),
                        fontSize = 13.sp,
                        color = Color(0xFFB8B8C0),
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ControlButton(
                        text = "上一集",
                        enabled = index > 0,
                        onConfirm = { if (index > 0) { index -= 1; bumpControls() } },
                    )
                    ControlButton(
                        text = "下一集",
                        enabled = index < maxIndex,
                        onConfirm = { if (index < maxIndex) { index += 1; bumpControls() } },
                    )
                    // 第一焦点挂在清晰度上：上一集/下一集在剧集首尾会灰掉不可聚焦，
                    // 拿它们当入口会让焦点扑空，整页按键失灵。
                    ControlButton(
                        text = "清晰度 " + qualityText(qualityHeight),
                        requester = playRequester,
                    ) {
                        panel = PlayerPanel.Quality
                    }
                    ControlButton(text = "选集 第" + (index + 1) + "集") {
                        panel = PlayerPanel.Episode
                    }
                    ControlButton(text = "倍速 " + speedText(speed)) {
                        panel = PlayerPanel.Speed
                    }
                    ControlButton(text = "画面 " + (if (zoomed) "铺满" else "适应")) {
                        zoomed = !zoomed
                        SettingsStore.zoomPortrait = zoomed
                        bumpControls()
                    }
                }
            }
        }

        // ---------------- 弹出面板 ----------------
        if (panel != PlayerPanel.None) {
            // 压暗整屏，避免画面里的字幕和选项文字糊在一起
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xF5101012))
                    .padding(horizontal = 44.dp, vertical = 30.dp),
            ) {
                Text(
                    text = when (panel) {
                        PlayerPanel.Quality -> "清晰度"
                        PlayerPanel.Episode -> "选集"
                        else -> "倍速"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Spacer(Modifier.height(18.dp))

                when (panel) {
                    PlayerPanel.Quality -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(qualityOptions) { i, h ->
                            PanelChip(
                                text = qualityText(h),
                                selected = h == qualityHeight,
                                requester = if (i == 0) panelFirstRequester else null,
                                onConfirm = { changeQuality(h) },
                            )
                        }
                    }

                    PlayerPanel.Episode -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(episodes) { i, _ ->
                            PanelChip(
                                text = (i + 1).toString(),
                                selected = i == index,
                                requester = if (i == 0) panelFirstRequester else null,
                                onConfirm = { jumpTo(i) },
                            )
                        }
                    }

                    else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(SPEED_STEPS) { i, s ->
                            PanelChip(
                                text = speedText(s),
                                selected = abs(s - speed) < 0.01f,
                                requester = if (i == 0) panelFirstRequester else null,
                                onConfirm = { changeSpeed(s) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "← → 选择　OK 确认　返回键 / 菜单键 关闭",
                    fontSize = 12.sp,
                    color = Color(0xFF8A8A92),
                )
            }
        }

        // 遥控器操作反馈（静默态按左右/OK 时的画面提示）。
        // 带进度条：seek 只弹这一小块，不拉起整条控制条，长按快进才不会被打断。
        // 标准 TV 客户端的做法：底部进度浮层，不做居中卡片 toast。
        // 只显示进度条 + 时间，1.2 秒后自动消失，不抢焦点、不打断长按连发。
        osd?.let { text ->
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0x00000000), Color(0xCC000000))),
                    )
                    .padding(horizontal = 44.dp)
                    .padding(top = 48.dp, bottom = 30.dp),
            ) {
                Text(
                    text = text,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(10.dp))
                ProgressBar(position = position, duration = duration)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = fmt(position),
                        color = Color.White,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = fmt(duration),
                        color = Color(0xFFB8B8C0),
                        fontSize = 14.sp,
                    )
                }
            }
        }

        if (errMsg != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC1A1A1D))
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            ) {
                Text(text = errMsg!!, color = Color(0xFFFF9A9A), fontSize = 14.sp)
            }
        }

        if (finishedAll) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC1A1A1D))
                    .padding(horizontal = 26.dp, vertical = 18.dp),
            ) {
                Text(text = "已播完全部剧集，正在返回…", color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

/** 控制条上的按钮：聚焦时白框 + 提亮，选中态红底由外部决定。 */
@Composable
private fun ControlButton(
    text: String,
    enabled: Boolean = true,
    requester: FocusRequester? = null,
    onConfirm: () -> Unit,
) {
    TvFocusable(
        enabled = enabled,
        focusRequester = requester,
        onConfirm = onConfirm,
    ) { focused ->
        val shape = RoundedCornerShape(9.dp)
        Box(
            modifier = Modifier
                .clip(shape)
                .background(
                    when {
                        !enabled -> Color(0x22FFFFFF)
                        focused -> Color(0x33FFFFFF)
                        else -> Color(0x1AFFFFFF)
                    },
                    shape,
                )
                .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
                .padding(horizontal = 18.dp, vertical = 11.dp),
        ) {
            Text(
                text = text,
                fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                color = if (enabled) Color.White else Color(0x55FFFFFF),
            )
        }
    }
}

/** 面板里的选项块。 */
@Composable
private fun PanelChip(
    text: String,
    selected: Boolean,
    requester: FocusRequester?,
    onConfirm: () -> Unit,
) {
    TvFocusable(
        focusRequester = requester,
        onConfirm = onConfirm,
    ) { focused ->
        val shape = RoundedCornerShape(9.dp)
        Box(
            modifier = Modifier
                .clip(shape)
                .background(
                    when {
                        focused -> HgRed
                        selected -> Color(0xFF2E2E36)
                        else -> Color(0xFF26262B)
                    },
                    shape,
                )
                // 只有焦点才画框。以前 selected 也画一圈 0x66FFFFFF，
                // 亮度和焦点框几乎一样，焦点一移开就像"多出来一个空框"。
                .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
                .padding(horizontal = 24.dp, vertical = 13.dp),
        ) {
            Text(
                text = text,
                fontSize = 16.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    focused || selected -> Color.White
                    else -> Color(0xFF9A9AA2)
                },
            )
        }
    }
}

@Composable
private fun ProgressBar(position: Long, duration: Long) {
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0x55FFFFFF)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(HgRed),
        )
    }
}

private fun fmt(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val m = total / 60L
    val s = total % 60L
    return (if (m < 10) "0" + m else m.toString()) + ":" + (if (s < 10) "0" + s else s.toString())
}
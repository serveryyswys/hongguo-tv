package com.hongguo.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import com.hongguo.tv.data.EpisodeItem
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.SeriesDetail
import androidx.media3.exoplayer.ExoPlayer
import com.hongguo.tv.data.SessionStore
import kotlinx.coroutines.launch

/** 顶部导航的一级页面。「推荐」对标云视听小电视的竖屏推荐流，是最高频入口。 */
enum class Tab(val label: String) {
    Recommend("推荐"),
    Home("首页"),
    Category("分类"),
    Search("搜索"),
    History("历史"),
    Profile("我的"),
}

private data class PlayerArgs(
    val detail: SeriesDetail,
    val episodes: List<EpisodeItem>,
    val startIndex: Int,
)

@Composable
fun HongguoApp(
    /** 调试 / 深链入口：profile=直接进「我的」，settings=直接进设置页。正常启动是 null。 */
    startScreen: String? = null,
    /** 配合 startScreen=settings：进来直接定位到哪个分区（0 播放设置 / 1 历史 / 2 存储）。 */
    startSection: Int = 0,
) {
    var tab by remember {
        mutableStateOf(if (startScreen == "profile" || startScreen == "settings") Tab.Profile else Tab.Recommend)
    }
    var detailId by remember { mutableStateOf<String?>(null) }
    var playerArgs by remember { mutableStateOf<PlayerArgs?>(null) }
    var showLogin by remember { mutableStateOf(false) }
    var loggedIn by remember { mutableStateOf(SessionStore.loggedIn) }
    /** 登录态变化时 +1，用来让详情页 / 我的页重新拉数据。 */
    var sessionTick by remember { mutableStateOf(0) }

    // 「我的」页里的设置子页开关；切走 Tab 时自动复位
    // -1 = 不在设置子页；>=0 = 在设置子页，值是从「我的」页哪个入口进来的
    var settingsSection by remember { mutableStateOf(if (startScreen == "settings") startSection else -1) }
    // 从设置子页返回时，告诉「我的」页把焦点还给进来时那一行
    var profileFocus by remember { mutableStateOf(startSection) }
    var keyTestOpen by remember { mutableStateOf(false) }

    // 推荐流刷到第几条，存在这里，从连播返回时不至于弹回第一条
    var feedIndex by remember { mutableStateOf(0) }
    /** 非空时显示板块二级页：页面标题 → 初始列表 */
    var sectionPage by remember { mutableStateOf<Pair<String, List<com.hongguo.tv.data.SeriesSummary>>?>(null) }
    val recommendTabRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    val scope = rememberCoroutineScope()

    // 全 App 唯一播放器：WSA / 电视盒子的 HEVC 软解实例很少，
    // 推荐流和播放页各建一个会直接撞 MediaCodec 资源耗尽（Error 0x80001001）。
    val appContext = LocalContext.current
    val sharedPlayer = remember { ExoPlayer.Builder(appContext).build().apply { playWhenReady = true } }
    DisposableEffect(Unit) {
        onDispose { runCatching { sharedPlayer.release() } }
    }

    val openSeries: (String) -> Unit = {
        detailId = it
        playerArgs = null
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(HgBackground),
    ) {
        when {
            playerArgs != null -> {
                val pa = playerArgs!!
                PlayerScreen(
                    detail = pa.detail,
                    episodes = pa.episodes,
                    startIndex = pa.startIndex,
                    player = sharedPlayer,
                    onExit = { playerArgs = null },
                )
            }

            detailId != null -> {
                DetailScreen(
                    seriesId = detailId!!,
                    sessionTick = sessionTick,
                    loggedIn = loggedIn,
                    onPlay = { d, eps, idx -> playerArgs = PlayerArgs(d, eps, idx) },
                    onBack = { detailId = null },
                    onLogin = { showLogin = true },
                    onLogout = {
                        SessionStore.clear()
                        loggedIn = false
                        sessionTick++
                    },
                )
            }

            sectionPage != null -> {
                SectionListScreen(
                    title = sectionPage!!.first,
                    initialItems = sectionPage!!.second,
                    onOpenSeries = openSeries,
                    onBack = { sectionPage = null },
                )
            }

            else -> {
                Column(Modifier.fillMaxSize()) {
                    TopTabBar(
                        current = tab,
                        recommendRequester = recommendTabRequester,
                        onSelect = { tab = it; settingsSection = -1 },
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            // 推荐流：刷到想看的那部，点「观看全集」直接进连播
                            Tab.Recommend -> FeedScreen(
                                player = sharedPlayer,
                                startIndex = feedIndex,
                                onIndexChange = { feedIndex = it },
                                onUpToTab = { runCatching { recommendTabRequester.requestFocus() } },
                                onWatchFull = { s ->
                                    scope.launch {
                                        runCatching {
                                            val d = HgApi.loadDetail(s.seriesId).getOrThrow()
                                            val eps = HgApi.albumEpisodes(s.seriesId).getOrThrow()
                                            playerArgs = PlayerArgs(d, eps, 0)
                                        }
                                    }
                                },
                                onOpenDetail = openSeries,
                            )

                            Tab.Home -> HomeScreen(
                                onOpenSeries = openSeries,
                                onOpenSection = { name, items -> sectionPage = name to items },
                            )
                            Tab.Category -> CategoryScreen(onOpenSeries = openSeries)
                            Tab.Search -> SearchScreen(onOpenSeries = openSeries)
                            Tab.History -> HistoryScreen(onOpenSeries = openSeries)
                            Tab.Profile -> if (keyTestOpen) {
                                KeyTestScreen(onBack = { keyTestOpen = false })
                            } else if (settingsSection >= 0) {
                                SettingsScreen(
                                    loggedIn = loggedIn,
                                    sessionTick = sessionTick,
                                    initialSection = settingsSection,
                                    onBack = { settingsSection = -1 },
                                    onOpenKeyTest = { keyTestOpen = true },
                                )
                            } else {
                                ProfileScreen(
                                    loggedIn = loggedIn,
                                    sessionTick = sessionTick,
                                    onLogin = { showLogin = true },
                                    onLogout = {
                                        SessionStore.clear()
                                        loggedIn = false
                                        sessionTick++
                                    },
                                    onOpenSettings = { sec ->
                                        profileFocus = sec
                                        settingsSection = sec
                                    },
                                    initialFocus = profileFocus,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showLogin) {
            LoginOverlay(
                onLoggedIn = {
                    showLogin = false
                    loggedIn = true
                    sessionTick++
                },
                onDismiss = { showLogin = false },
            )
        }
    }

    // 统一的返回栈：登录遮罩 > 播放页 > 详情页 > 非首页 Tab > 交给系统退出。
    BackHandler(
        enabled = showLogin || playerArgs != null || detailId != null || sectionPage != null || settingsSection >= 0 || keyTestOpen || tab != Tab.Home,
    ) {
        when {
            showLogin -> showLogin = false
            playerArgs != null -> playerArgs = null
            detailId != null -> detailId = null
            sectionPage != null -> sectionPage = null
            keyTestOpen -> keyTestOpen = false
            settingsSection >= 0 -> settingsSection = -1
            // 推荐页按返回：光标回到顶层 Tab，不直接跳首页
            tab == Tab.Recommend -> runCatching { recommendTabRequester.requestFocus() }
            else -> tab = Tab.Home
        }
    }
}

@Composable
private fun TopTabBar(
    current: Tab,
    onSelect: (Tab) -> Unit,
    recommendRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "红果短剧 TV",
            style = MaterialTheme.typography.titleLarge,
            color = HgTextPrimary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "第三方客户端",
            style = MaterialTheme.typography.bodySmall,
            color = HgTextSecondary,
        )

        Spacer(Modifier.width(48.dp))

        // 选中态用「白框圈住」，不用红底下划线 —— 电视上红字在深色背景里反而看不清，
        // 而且和卡片焦点框的视觉语言一致，遥控器一移就知道当前在哪。
        // 选中框要比焦点框细、要暗，否则遥控器停在别的 Tab 上时会同时看到两个一模一样的白框。
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Tab.entries.forEach { t ->
                val active = current == t
                TvFocusable(
                    focusRequester = if (t == Tab.Recommend) recommendRequester else null,
                    onConfirm = { onSelect(t) },
                ) { focused ->
                    val shape = RoundedCornerShape(9.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(
                                when {
                                    focused -> Color(0x2EFFFFFF)
                                    active -> Color(0x0AFFFFFF)
                                    else -> Color.Transparent
                                },
                                shape,
                            )
                            .border(
                                width = if (focused) 2.5.dp else 1.5.dp,
                                color = when {
                                    focused -> Color.White
                                    active -> Color(0x66FFFFFF)
                                    else -> Color.Transparent
                                },
                                shape = shape,
                            )
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = t.label,
                            fontSize = 17.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                focused || active -> Color.White
                                else -> HgTextSecondary
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Text(
            text = if (loggedInText()) "已登录" else "未登录",
            style = MaterialTheme.typography.bodySmall,
            color = if (loggedInText()) HgTextSecondary else Color(0xFF7A7A80),
        )
    }
}

private fun loggedInText(): Boolean = SessionStore.loggedIn
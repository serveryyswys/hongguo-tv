@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.hongguo.tv.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.hongguo.tv.R
import com.hongguo.tv.data.HgApi
import com.hongguo.tv.data.HistoryStore
import com.hongguo.tv.data.SessionStore
import com.hongguo.tv.data.SettingsStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch
import androidx.compose.foundation.ScrollState
import kotlinx.coroutines.delay

/**
 * 设置页滚动上下文。
 *
 * verticalScroll 里焦点上下移动不会自动翻页，而 bringIntoView 在「固定标题行 + 内层滚动」
 * 这种嵌套结构里会挂起不返回（logcat 里只有进页那一条 bring 日志，之后再也不打印），
 * 所以改成手动记录每行在滚动内容里的 y，聚焦时自己算要滚到哪。
 */
private class SettingScroll(val state: androidx.compose.foundation.ScrollState, val viewport: Int)

private val LocalSettingScroll = androidx.compose.runtime.compositionLocalOf<SettingScroll?> { null }

/** 默认清晰度候选（0 = 自动）。 */
private val QUALITY_STEPS = listOf(0, 360, 480, 540, 720, 1080)

/** 倍速候选，和播放页保持一致。 */
private val PROFILE_SPEED_STEPS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/** 控制条自动收起秒数，0 = 不收起。 */
private val CONTROLS_STEPS = listOf(0, 2, 4, 6, 8)

/** 客户端版本号，改版本时和 app/build.gradle.kts 一起改。 */
private const val CLIENT_VERSION = "v1.0.0"

/**
 * 「我的」页 —— 只放账号信息和入口，具体设置搬进 [SettingsScreen] 子页。
 *
 * 之前设置项直接内联在这一页，一是列表太长要一直按向下键翻，
 * 二是每行固定 720dp 宽，在宽屏电视上右侧一大片留白。
 */
@Composable
fun ProfileScreen(
    loggedIn: Boolean,
    sessionTick: Int,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    /** 参数是设置子页要定位到的分区：0 播放设置 / 1 观看历史与同步 / 2 存储与数据 */
    onOpenSettings: (Int) -> Unit,
    initialFocus: Int = 0,
) {
    var historyCount by remember { mutableStateOf(0) }
    var nick by remember { mutableStateOf(SessionStore.nickname) }
    var avatar by remember { mutableStateOf(SessionStore.avatar) }
    var uid by remember { mutableStateOf(SessionStore.uid) }
    var loginAt by remember { mutableLongStateOf(SessionStore.loginAt) }
    var profileErr by remember { mutableStateOf<String?>(null) }
    // 从设置子页按返回时，焦点要落回进来时那一行，否则会飞回 Tab 栏导致后续按键全乱。
    val entryPlayer = remember { FocusRequester() }
    val entryHistory = remember { FocusRequester() }
    val entryStorage = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(160)
        runCatching {
            when (initialFocus) {
                1 -> entryHistory
                2 -> entryStorage
                else -> entryPlayer
            }.requestFocus()
        }
    }

    LaunchedEffect(sessionTick) {
        historyCount = HistoryStore.list().size
        nick = SessionStore.nickname
        avatar = SessionStore.avatar
        uid = SessionStore.uid
        loginAt = SessionStore.loginAt
        // 登录后从网页版首页抓昵称和头像：passport 的 user_info 接口对这个 aid
        // 返回「该应用无权限」，只有首页 SSR 里带着账号菜单。
        if (loggedIn) {
            HgApi.loadProfile()
                .onSuccess {
                    nick = it.nickname
                    avatar = it.avatar
                    loginAt = SessionStore.loginAt
                    profileErr = null
                }
                .onFailure { profileErr = it.message }
        } else {
            profileErr = null
        }
    }

    val pageScroll = rememberScrollState()
    var pageViewport by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(pageScroll)
            .onSizeChanged { pageViewport = it.height }
            .padding(horizontal = 48.dp, vertical = 8.dp),
    ) {
        // ---------------- 账号 ----------------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(if (loggedIn) HgRed else HgSurface),
                contentAlignment = Alignment.Center,
            ) {
                val letter: @Composable () -> Unit = {
                    Text(
                        text = if (loggedIn) nick.take(1).ifBlank { "果" } else "?",
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (loggedIn) Color.White else HgTextSecondary,
                    )
                }
                if (loggedIn && avatar.isNotBlank()) {
                    // douyinpic 的头像偶尔会被防盗链拦掉，失败时回退成昵称首字
                    SubcomposeAsyncImage(
                        model = avatar,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        loading = { letter() },
                        error = { letter() },
                    )
                } else {
                    letter()
                }
            }

            Spacer(Modifier.width(28.dp))

            Column {
                Text(
                    text = if (loggedIn) nick.ifBlank { "红果用户" } else "未登录",
                    style = MaterialTheme.typography.headlineMedium,
                    color = HgTextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        !loggedIn -> "用红果 App 扫码登录，可同步观看记录"
                        profileErr != null -> "账号信息同步失败：" + profileErr
                        uid.isNotBlank() -> "UID " + uid
                        else -> "已登录"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (profileErr != null) Color(0xFFFF9A9A) else HgTextSecondary,
                )
            }

            Spacer(Modifier.weight(1f))

            if (loggedIn) {
                ActionButton("退出登录", false, onLogout)
            } else {
                ActionButton("扫码登录", true, onLogin)
            }
        }

        Spacer(Modifier.height(28.dp))

        // ---------------- 账号卡片 ----------------
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            InfoCard("登录状态", if (loggedIn) "已登录" else "未登录",
                if (loggedIn) "红果 App 扫码" else "点击右上角扫码", Modifier.weight(1f))
            InfoCard("昵称", nick.ifBlank { "—" }, if (loggedIn) "来自网页版账号" else "—", Modifier.weight(1f))
            InfoCard("登录时间", if (loginAt > 0L) fmtDate(loginAt) else "—", "本机记录", Modifier.weight(1f))
            InfoCard("观看历史", historyCount.toString() + " 部", "仅存本机，不上传", Modifier.weight(1f))
            InfoCard("客户端版本", CLIENT_VERSION, "第三方非官方客户端", Modifier.weight(1f))
        }

        Spacer(Modifier.height(34.dp))

        // ---------------- 入口 ----------------
        SectionTitle("设置与管理")

        // 三个入口分别落到设置页对应分区，之前三个都调同一个回调、进来都停在最上面，
        // 用户体感就是"点了不一样的东西跳到了同一页"。
        EntryRow(
            title = "播放设置",
            hint = "默认清晰度 · 倍速 · 自动连播 · 控制条收起 · 竖屏铺满",
            value = "",
            requester = entryPlayer,
            onClick = { onOpenSettings(0) },
        )
        EntryRow(
            title = "观看历史与同步",
            hint = "多设备播放进度同步（接入中）",
            value = historyCount.toString() + " 部",
            requester = entryHistory,
            onClick = { onOpenSettings(1) },
        )
        EntryRow(
            title = "存储与数据",
            hint = "播放缓存 · 本机观看记录",
            value = "",
            requester = entryStorage,
            onClick = { onOpenSettings(2) },
        )

        Spacer(Modifier.height(34.dp))

        SectionTitle("关于")
        BrandRow()
        FocusableText(
            text = "本应用是社区第三方 TV 客户端，不是红果官方产品，也不提供任何绕过官方限制的能力。\n" +
                "· 首页 / 分类 / 搜索 / 详情取自官方网页版公开数据；\n" +
                "· 全剧集播放走番茄 App 的公开接口，未做任何破解；\n" +
                "· 账号信息与登录态来自红果网页版。",
            scroll = pageScroll,
            viewportH = pageViewport,
        )

        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 设置子页 —— 从「我的」页 OK 进来，返回键回上一页。
 *
 * 所有设置项都集中在这里，横向铺满，宽度跟着屏幕走，不再固定 720dp。
 */
@Composable
fun SettingsScreen(
    loggedIn: Boolean,
    sessionTick: Int,
    /** 从「我的」页哪个入口进来的，进来后直接把焦点放到对应分区。 */
    initialSection: Int = 0,
    onBack: () -> Unit,
    onOpenKeyTest: () -> Unit = {},
) {
    val context = LocalContext.current

    var historyCount by remember { mutableStateOf(0) }
    var cacheSize by remember { mutableLongStateOf(0L) }

    // 设置项（改完立刻落盘）
    var quality by remember { mutableIntStateOf(SettingsStore.preferredHeight) }
    var speed by remember { mutableFloatStateOf(SettingsStore.speed) }
    var autoNext by remember { mutableStateOf(SettingsStore.autoNext) }
    var controlsSec by remember { mutableIntStateOf(SettingsStore.controlsSeconds) }
    var zoomPortrait by remember { mutableStateOf(SettingsStore.zoomPortrait) }

    val backRequester = remember { FocusRequester() }
    val sectionQuality = remember { FocusRequester() }
    val sectionHistory = remember { FocusRequester() }
    val sectionStorage = remember { FocusRequester() }

    // 内容区滚动状态，每行聚焦时靠它把目标行滚进视口
    val scrollState = rememberScrollState()
    var viewportH by remember { mutableIntStateOf(0) }

    LaunchedEffect(sessionTick) {
        historyCount = HistoryStore.list().size
        cacheSize = dirSize(File(context.cacheDir, "tomato"))
    }

    // 进页把焦点放到入口对应的分区（滚动由 SettingRow 的 bringIntoView 负责），
    // 之前一律落在「返回」按钮上，用户要自己一路按下去。
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        val target = when (initialSection) {
            1 -> sectionHistory
            2 -> sectionStorage
            else -> sectionQuality
        }
        runCatching { target.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton("← 返回", onBack, backRequester)
            Spacer(Modifier.width(24.dp))
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineMedium,
                color = HgTextPrimary,
            )
        }

        Spacer(Modifier.height(18.dp))

        // 内容区单独滚动，标题行固定在顶部 —— 否则进第二/第三分区时「返回」按钮会滚出屏幕
        androidx.compose.runtime.CompositionLocalProvider(
            LocalSettingScroll provides SettingScroll(scrollState, viewportH),
        ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .onSizeChanged { viewportH = it.height },
        ) {

        // ---------------- 播放设置 ----------------
        SectionTitle("播放设置")

        SettingRow(
            requester = sectionQuality,
            upTo = backRequester,
            label = "默认清晰度",
            value = if (quality == 0) "自动（优先 720P）" else quality.toString() + "P",
            hint = "按 ← → 切换，下一集生效",
            onAdjust = { dir ->
                val i = QUALITY_STEPS.indexOf(quality).let { if (it < 0) 0 else it }
                quality = QUALITY_STEPS[(i + dir + QUALITY_STEPS.size) % QUALITY_STEPS.size]
                SettingsStore.preferredHeight = quality
            },
        )

        SettingRow(
            label = "默认倍速",
            value = if (abs(speed - 1f) < 0.01f) "1.0x（正常）" else speed.toString() + "x",
            hint = "按 ← → 调整",
            onAdjust = { dir ->
                val cur = PROFILE_SPEED_STEPS.indexOfFirst { f -> Math.abs(f - speed) < 0.01f }
                val i = if (cur < 0) 1 else cur
                speed = PROFILE_SPEED_STEPS[(i + dir + PROFILE_SPEED_STEPS.size) % PROFILE_SPEED_STEPS.size]
                SettingsStore.speed = speed
            },
        )

        SettingRow(
            label = "自动连播",
            value = if (autoNext) "开" else "关",
            hint = "一集播完自动播下一集",
            onAdjust = { _ ->
                autoNext = !autoNext
                SettingsStore.autoNext = autoNext
            },
        )

        SettingRow(
            label = "控制条自动收起",
            value = if (controlsSec == 0) "不自动收起" else controlsSec.toString() + " 秒",
            hint = "播放页按任意键可重新唤出",
            onAdjust = { dir ->
                val i = CONTROLS_STEPS.indexOf(controlsSec).let { if (it < 0) 2 else it }
                controlsSec = CONTROLS_STEPS[(i + dir + CONTROLS_STEPS.size) % CONTROLS_STEPS.size]
                SettingsStore.controlsSeconds = controlsSec
            },
        )

        SettingRow(
            label = "竖屏剧默认铺满",
            value = if (zoomPortrait) "开" else "关",
            hint = "横屏电视上看竖屏短剧时默认裁切铺满",
            onAdjust = { _ ->
                zoomPortrait = !zoomPortrait
                SettingsStore.zoomPortrait = zoomPortrait
            },
        )

        Spacer(Modifier.height(18.dp))

        // ---------------- 观看历史与同步 ----------------
        SectionTitle("观看历史与同步")

        SettingRow(
            requester = sectionHistory,
            label = "本机观看记录",
            value = historyCount.toString() + " 部",
            hint = "在顶部「历史」标签查看完整列表",
            onAdjust = null,
            onConfirm = null,
        )

        SettingRow(
            label = "清除本机观看历史",
            value = historyCount.toString() + " 部",
            hint = "OK 键清除，仅删本机记录",
            onAdjust = null,
            onConfirm = {
                HistoryStore.clear()
                historyCount = 0
            },
        )

        Text(
            text = "多设备播放进度同步：正在接入红果账号的云端观看记录，接入后同一账号在不同设备上会接着上次的进度继续看。目前进度只存在本机。",
            fontSize = 12.sp,
            color = Color(0xFF6A6A70),
            lineHeight = 20.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
        )

        Spacer(Modifier.height(18.dp))

        // ---------------- 存储与数据 ----------------
        SectionTitle("存储与数据")

        SettingRow(
            requester = sectionStorage,
            scrollToEnd = true,
            label = "清除播放缓存",
            value = fmtSize(cacheSize),
            hint = "OK 键清除，已解密的剧集缓存会被删掉",
            onAdjust = null,
            onConfirm = {
                deleteDir(File(context.cacheDir, "tomato"))
                cacheSize = 0L
            },
        )

        Spacer(Modifier.height(18.dp))

        // ---------------- 调试 ----------------
        SectionTitle("调试")
        EntryRow(
            title = "遥控器按键测试",
            hint = "菜单键没反应时，进来看看系统实际收到的 keyCode",
            value = "",
            onClick = onOpenKeyTest,
        )

        Spacer(Modifier.height(18.dp))

        // ---------------- 关于 ----------------
        SectionTitle("关于")
        BrandRow()
        FocusableText(
            text = "本应用是社区第三方 TV 客户端，不是红果官方产品，也不提供任何绕过官方限制的能力。\n" +
                "· 首页 / 分类 / 搜索 / 详情取自官方网页版公开数据；\n" +
                "· 全剧集播放走番茄 App 的公开接口，未做任何破解；\n" +
                "· 账号信息与登录态来自红果网页版。",
            scroll = scrollState,
            viewportH = viewportH,
        )

        Spacer(Modifier.height(24.dp))
        }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = HgTextPrimary,
        modifier = Modifier.padding(bottom = 12.dp),
    )
}

/** 关于段的制作组品牌行：站点图标 + 站点名。 */
@Composable
private fun BrandRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HgSurface)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.servericon_huibai),
            contentDescription = null,
            modifier = Modifier.size(46.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                text = "辰锤开发组",
                color = HgTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "凝聚星辰，共筑未来",
                color = HgTextSecondary,
                fontSize = 12.5.sp,
            )
        }
    }
}

/** 我的页上的入口行：左侧标题 + 说明，右侧值，OK 键进入目标页。 */
@Composable
private fun EntryRow(
    title: String,
    hint: String,
    value: String,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .bringIntoViewRequester(bring)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .clip(shape)
            .background(if (focused) HgSurfaceFocused else HgSurface)
            .then(if (focused) Modifier.border(2.dp, Color(0x99FFFFFF), shape) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) scope.launch { runCatching { bring.bringIntoView() } }
            }
            .focusable()
            .onKeyEvent { ev ->
                // 确认键的按下和抬起都要吃掉：只吃按下的话 KeyUp 会冒泡到顶栏，
                // 进设置页那一瞬间就被「推荐」Tab 的 onConfirm 拽走（实测 openSettings 后 146ms selectTab）。
                val isConfirm = ev.key == Key.DirectionCenter || ev.key == Key.Enter
                if (!isConfirm) return@onKeyEvent false
                if (ev.type == KeyEventType.KeyUp) onClick()
                true
            }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(text = title, fontSize = 16.sp, color = HgTextPrimary)
            Spacer(Modifier.height(3.dp))
            Text(text = hint, fontSize = 11.sp, color = Color(0xFF6A6A70))
        }
        Spacer(Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(text = value, fontSize = 15.sp, color = HgTextSecondary)
            Spacer(Modifier.width(14.dp))
        }
        Text(
            text = "›",
            fontSize = 20.sp,
            color = if (focused) Color.White else Color(0xFF5A5A62),
        )
    }
}

@Composable
private fun BackButton(text: String, onClick: () -> Unit, requester: FocusRequester) {
    // focusRequester 必须交给 TvFocusable（它内部才是真正的 focusable 节点），
    // 挂在 content 的 Box 上 requestFocus() 会静默失败，焦点留在 Tab 栏。
    TvFocusable(focusRequester = requester, onConfirm = onClick) { focused ->
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (focused) HgSurfaceFocused else HgSurface)
                .then(
                    if (focused) {
                        Modifier.border(2.dp, Color(0x99FFFFFF), RoundedCornerShape(9.dp))
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Text(text = text, fontSize = 15.sp, color = HgTextPrimary)
        }
    }
}

/**
 * 一行设置项：方向键 ← → 调值，OK 键触发动作（onConfirm）。
 *
 * TvFocusable 只处理 OK 键，设置项还需要左右调值，所以这里单独实现焦点容器。
 */
@Composable
private fun SettingRow(
    label: String,
    value: String,
    hint: String,
    onAdjust: ((Int) -> Unit)?,
    onConfirm: (() -> Unit)? = null,
    requester: FocusRequester? = null,
    /** 焦点按 ↑ 时交给谁（用来从内容区回到标题行的「返回」按钮）。 */
    upTo: FocusRequester? = null,
    /** 这是内容区最后一个可聚焦项：聚焦时直接滚到底，让下面的纯文本（关于）露出来。 */
    scrollToEnd: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    // 这里原来用 bringIntoView，但在「固定标题行 + 内层滚动」的嵌套里它会挂起不返回
    // （logcat 里只有进页那一条 bring 日志），所以改成自己记位置、自己滚。
    val scrollCtx = LocalSettingScroll.current
    val scope = rememberCoroutineScope()
    var yTop by remember { mutableFloatStateOf(0f) }
    var rowH by remember { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            // 之前写死 720dp，宽屏电视右侧会空出一大块，改成跟随容器宽度
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(shape)
            .background(if (focused) HgSurfaceFocused else HgSurface)
            .then(if (focused) Modifier.border(2.dp, Color(0x99FFFFFF), shape) else Modifier)
            // 记下这一行在滚动内容里的位置：内容本身滚动时这个坐标不变
            .onGloballyPositioned { c ->
                yTop = c.positionInParent().y
                rowH = c.size.height.toFloat()
            }
            .onFocusChanged {
                focused = it.isFocused
                val ctx = scrollCtx
                if (it.isFocused && ctx != null && ctx.viewport > 0) {
                    scope.launch {
                        kotlinx.coroutines.delay(40)
                        val rel = yTop - ctx.state.value
                        val below = rel + rowH > ctx.viewport - 24f
                        val above = rel < 24f
                        if (scrollToEnd) {
                            // 最后一项：焦点到底了，但下面还有「关于」段落，
                            // 只把这一行滚进视口用户永远看不到下面的字，直接滚到底
                            ctx.state.animateScrollTo(ctx.state.maxValue)
                        } else if (below || above) {
                            // 往下走时把目标行放到视口上三分之一处，留出下文；
                            // 往上走时放到顶部留 40px
                            val target = if (below) yTop - ctx.viewport * 0.3f else yTop - 40f
                            ctx.state.animateScrollTo(target.toInt().coerceIn(0, ctx.state.maxValue))
                        }
                    }
                }
            }
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .focusProperties { if (upTo != null) up = upTo }
            .focusable()
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft -> {
                        onAdjust?.invoke(-1)
                        onAdjust != null
                    }
                    Key.DirectionRight -> {
                        onAdjust?.invoke(1)
                        onAdjust != null
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        onConfirm?.invoke()
                        onConfirm != null
                    }
                    else -> false
                }
            }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(text = label, fontSize = 16.sp, color = HgTextPrimary)
            Spacer(Modifier.height(3.dp))
            Text(text = hint, fontSize = 11.sp, color = Color(0xFF6A6A70))
        }
        Spacer(Modifier.weight(1f))
        if (onAdjust != null) {
            Text(
                text = "◀",
                fontSize = 13.sp,
                color = if (focused) Color.White else Color(0xFF5A5A62),
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = if (focused) Color.White else HgTextPrimary,
        )
        if (onAdjust != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = "▶",
                fontSize = 13.sp,
                color = if (focused) Color.White else Color(0xFF5A5A62),
            )
        }
    }
}

@Composable
private fun ActionButton(text: String, primary: Boolean, onClick: () -> Unit) {
    TvFocusable(onConfirm = onClick) { focused ->
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(
                    when {
                        focused && primary -> Color(0xFFF04A4D)
                        focused -> HgSurfaceFocused
                        primary -> HgRed
                        else -> HgSurface
                    },
                )
                .padding(horizontal = 26.dp, vertical = 12.dp),
        ) {
            Text(
                text = text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (primary) Color.White else HgTextPrimary,
            )
        }
    }
}

@Composable
private fun InfoCard(label: String, value: String, hint: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .widthIn(min = 200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HgSurface)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column {
            Text(text = label, fontSize = 12.sp, color = HgTextSecondary)
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = HgTextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(text = hint, fontSize = 11.sp, color = Color(0xFF6A6A70))
        }
    }
}

private fun fmtDate(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))

private fun fmtSize(bytes: Long): String = when {
    bytes <= 0L -> "0 MB"
    bytes < 1024L * 1024L -> (bytes / 1024L).toString() + " KB"
    else -> String.format(Locale.CHINA, "%.1f MB", bytes / 1024.0 / 1024.0)
}

private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0L
    var total = 0L
    dir.listFiles()?.forEach { f ->
        total += if (f.isDirectory) dirSize(f) else f.length()
    }
    return total
}

private fun deleteDir(dir: File) {
    if (!dir.exists()) return
    dir.listFiles()?.forEach { f ->
        if (f.isDirectory) deleteDir(f) else f.delete()
    }
    dir.delete()
}

/**
 * 纯文本块也要能参与焦点序列。
 *
 * 否则焦点走到最后一个可聚焦项就停住，页面不再往下滚，底部那段「关于」永远看不见 ——
 * 设置页和我的页都踩过这个坑。聚焦时把整块滚进视野。
 */
@Composable
private fun FocusableText(
    text: String,
    scroll: ScrollState,
    viewportH: Int,
) {
    var focused by remember { mutableStateOf(false) }
    var yTop by remember { mutableFloatStateOf(0f) }
    var boxH by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) HgSurfaceFocused else Color.Transparent)
            .then(
                if (focused) Modifier.border(1.5.dp, Color(0x99FFFFFF), RoundedCornerShape(10.dp))
                else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .onGloballyPositioned { c ->
                yTop = c.positionInParent().y
                boxH = c.size.height.toFloat()
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && viewportH > 0) {
                    scope.launch {
                        delay(40)
                        val rel = yTop - scroll.value
                        if (rel + boxH > viewportH - 16f || rel < 16f) {
                            scroll.animateScrollTo(
                                (yTop + boxH - viewportH + 28f).toInt().coerceIn(0, scroll.maxValue)
                            )
                        }
                    }
                }
            }
            .focusable(),
    ) {
        Text(text = text, color = Color(0xFF9A9AA2), fontSize = 13.sp, lineHeight = 21.sp)
    }
}

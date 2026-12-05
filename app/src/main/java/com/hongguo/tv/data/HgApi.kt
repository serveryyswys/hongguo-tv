package com.hongguo.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 红果短剧网页版(hongguoduanju.com) 数据接口封装。
 *
 * 官方没有 TV 版也没有开放接口，这里复用的都是网页版自身的公开能力：
 *  - 首页 / 分类 / 详情：SSR HTML 里内联的 _ROUTER_DATA
 *  - 搜索：/api/search/result（GET，支持中文与拼音）
 *  - 联想：/api/search/suggestion
 *  - 播放：/api/video/protected/fallback-play-info
 * 都不需要 x-gorgon / a_bogus 之类的加密签名。
 */
object HgApi {

    private const val BASE = "https://hongguoduanju.com"
    private const val AID = "8662"

    /** passport（扫码登录）用的是站点级 aid，和播放接口的 AID 不是同一个。 */
    private const val PASSPORT_AID = "513755"
    private const val PASSPORT_NEXT = "https%3A%2F%2Fhongguoduanju.com%2F"

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /** 带登录 Cookie 的客户端，用于详情、播放、passport。 */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .cookieJar(HgCookieJar())
        .build()

    /**
     * 不带 Cookie 的客户端。
     *
     * 关键点：首页在「已登录」状态下服务端会切成推荐 feed 结构（video_list 不再下发），
     * 而首页内容本身与登录态无关，所以浏览类请求固定走匿名客户端，避免登录后首页空白。
     */
    private val anonymousClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // ---------------------------------------------------------------- 基础请求

    private fun getText(url: String, anonymous: Boolean = false): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        val c = if (anonymous) anonymousClient else client
        c.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP " + resp.code)
            return resp.body?.string() ?: error("响应为空")
        }
    }

    private fun getJson(url: String): JSONObject? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("x-xs-from-web", "1")
            .header("Referer", BASE + "/")
            .build()
        client.newCall(req).execute().use { resp ->
            val txt = resp.body?.string() ?: return null
            if (txt.isBlank()) return null
            return runCatching { JSONObject(txt) }.getOrNull()
        }
    }

    private fun postJson(url: String, body: String): JSONObject? {
        val req = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json;charset=utf-8".toMediaType()))
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(req).execute().use { resp ->
            val txt = resp.body?.string() ?: return null
            if (txt.isBlank()) return null
            return runCatching { JSONObject(txt) }.getOrNull()
        }
    }

    // ------------------------------------------------- 从 SSR HTML 抽 _ROUTER_DATA

    /**
     * 页面数据全部内联在 _ROUTER_DATA = {...} 里。
     * 用带字符串转义的括号配平截取完整 JSON，避免正则贪婪匹配出错。
     */
    fun extractRouterData(html: String): JSONObject? {
        val marker = "_ROUTER_DATA"
        var i = html.indexOf(marker)
        if (i < 0) return null
        i = html.indexOf('{', i)
        if (i < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (j in i until html.length) {
            val c = html[j]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return runCatching { JSONObject(html.substring(i, j + 1)) }.getOrNull()
                    }
                }
            }
        }
        return null
    }

    /** loaderData 下的 key 不固定（路由名驱动），递归找第一个含目标字段的对象。 */
    private fun deepFind(node: Any?, key: String, depth: Int = 0): JSONObject? {
        if (depth > 12 || node == null) return null
        when (node) {
            is JSONObject -> {
                if (node.has(key)) return node
                val names = node.keys()
                while (names.hasNext()) {
                    val found = deepFind(node.opt(names.next()), key, depth + 1)
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (k in 0 until node.length()) {
                    val found = deepFind(node.opt(k), key, depth + 1)
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun routerRoot(html: String): JSONObject? =
        extractRouterData(html)?.optJSONObject("loaderData")

    // ---------------------------------------------------------------- 首页

    suspend fun loadHome(): Result<HomeFeed> = withContext(Dispatchers.IO) {
        runCatching {
            // 固定用匿名客户端：登录后服务端会切成 feed 结构，首页就解析不出来了。
            val html = getText(BASE + "/", anonymous = true)
            val loader = routerRoot(html) ?: error("首页数据解析失败，站点结构可能已变更")
            val home = deepFind(loader, "homeSections") ?: error("未找到 homeSections")

            val sections = mutableListOf<HomeSection>()
            val arr = home.optJSONArray("homeSections") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val sec = arr.optJSONObject(i) ?: continue
                val list = sec.optJSONArray("video_list") ?: sec.optJSONArray("videoList") ?: continue
                val items = mutableListOf<SeriesSummary>()
                for (k in 0 until list.length()) {
                    val o = list.optJSONObject(k) ?: continue
                    items += o.toSummary()
                }
                if (items.isEmpty()) continue
                val name = sec.optString("tab_name").ifBlank { sec.optString("tabName") }
                sections += HomeSection(name.ifBlank { "短剧" }, items)
            }

            val banners = mutableListOf<SeriesSummary>()
            home.optJSONArray("bannerList")?.let { bArr ->
                for (i in 0 until bArr.length()) {
                    val b = bArr.optJSONObject(i) ?: continue
                    val sid = b.optString("series_id").ifBlank { b.optString("seriesId") }
                    if (sid.isBlank()) continue
                    banners += SeriesSummary(
                        seriesId = sid,
                        title = b.optString("series_name").ifBlank { b.optString("seriesName") },
                        cover = b.optString("background_cover_pc")
                            .ifBlank { b.optString("series_cover") },
                    )
                }
            }

            if (sections.isEmpty()) error("首页无可用内容")
            HomeFeed(banners, sections)
        }
    }

    private fun JSONObject.toSummary(): SeriesSummary {
        val tagSb = StringBuilder()
        optJSONArray("category_list")?.let { arr ->
            for (i in 0 until arr.length()) {
                val n = arr.optJSONObject(i)?.optString("name").orEmpty()
                if (n.isNotBlank()) {
                    if (tagSb.isNotEmpty()) tagSb.append("·")
                    tagSb.append(n)
                }
            }
        }
        if (tagSb.isEmpty()) {
            val t = optString("tags")
            if (t.isNotBlank()) tagSb.append(t)
        }
        return SeriesSummary(
            seriesId = optString("series_id").ifBlank { optString("seriesId") },
            title = optString("series_title").ifBlank { optString("seriesTitle") }
                .ifBlank { optString("series_name") }
                .ifBlank { optString("seriesName") },
            cover = optString("series_cover").ifBlank { optString("seriesCover") },
            intro = optString("series_intro").ifBlank { optString("seriesIntro") },
            episodeCnt = optInt("episode_cnt", optInt("episodeCnt", 0)),
            episodeText = optString("episode_right_text").ifBlank { optString("episodeRightText") },
            rating = optString("rating"),
            hotText = optJSONObject("hot_score_data")?.optString("text").orEmpty(),
            tags = tagSb.toString(),
        )
    }

    // ---------------------------------------------------------------- 分类

    /** 分类页支持的内容类型（与官网 /category/<type> 对齐）。 */
    val categoryTypes = listOf(
        "real-drama" to "真人剧",
        "comic-drama" to "漫剧",
        "ai-drama" to "AI剧",
        "comic" to "漫画",
    )

    data class CategoryData(
        val page: PageItems,
        val filters: List<CategoryFilter>,
    )

    /**
     * 拉一页分类数据。
     * @param type real-drama / comic-drama / ai-drama / comic
     * @param categoryJsonIds 题材过滤（空列表 = 全部）
     */
    suspend fun loadCategory(
        type: String,
        page: Int,
        categoryJsonIds: List<String> = emptyList(),
    ): Result<CategoryData> = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder(BASE + "/category/" + type + "?page=" + page)
            if (categoryJsonIds.isNotEmpty()) {
                sb.append("&category_json_ids=").append(categoryJsonIds.joinToString(","))
            }
            val html = getText(sb.toString(), anonymous = true)
            val loader = routerRoot(html) ?: error("分类数据解析失败")
            val holder = deepFind(loader, "recommendList") ?: error("未找到分类列表")
            val list = holder.optJSONArray("recommendList") ?: JSONArray()
            val items = mutableListOf<SeriesSummary>()
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                items += o.toSummary()
            }

            val pag = holder.optJSONObject("pagination")
            val totalPages = pag?.optInt("totalPages", 1) ?: 1
            val total = pag?.optInt("total", items.size) ?: items.size
            val pageNum = pag?.optInt("pageNum", page) ?: page

            val filters = mutableListOf<CategoryFilter>()
            holder.optJSONArray("selectorList")?.let { rows ->
                for (r in 0 until rows.length()) {
                    val row = rows.optJSONObject(r) ?: continue
                    val arr = row.optJSONArray("items") ?: continue
                    for (j in 0 until arr.length()) {
                        val it2 = arr.optJSONObject(j) ?: continue
                        val name = it2.optString("show_name")
                        if (name.isBlank()) continue
                        val ids = mutableListOf<String>()
                        it2.optJSONArray("category_json_ids")?.let { idArr ->
                            for (x in 0 until idArr.length()) ids += idArr.optString(x)
                        }
                        filters += CategoryFilter(
                            id = it2.optString("selector_item_id").ifBlank { name },
                            name = name,
                            jsonIds = ids,
                        )
                    }
                }
            }

            CategoryData(
                page = PageItems(items, pageNum, totalPages, total),
                filters = filters,
            )
        }
    }

    // ---------------------------------------------------------------- 详情

    suspend fun loadDetail(seriesId: String): Result<SeriesDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val html = getText(BASE + "/detail?series_id=" + seriesId)
            val loader = routerRoot(html) ?: error("详情数据解析失败")
            val holder = deepFind(loader, "seriesDetail") ?: error("未找到 seriesDetail")
            val d = holder.optJSONObject("seriesDetail") ?: error("seriesDetail 为空")

            val vids = mutableListOf<String>()
            d.optJSONArray("vid_list")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) vids += v
                }
            }

            val tags = mutableListOf<String>()
            d.optJSONArray("tags")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i)
                    if (t.isNotBlank()) tags += t
                }
            }

            val rating = deepFind(loader, "seriesSocialInfo")
                ?.optJSONObject("seriesSocialInfo")
                ?.optString("rating")
                .orEmpty()

            SeriesDetail(
                seriesId = seriesId,
                title = d.optString("series_name").ifBlank { d.optString("seriesName") },
                cover = d.optString("series_cover").ifBlank { d.optString("seriesCover") },
                intro = d.optString("series_intro").ifBlank { d.optString("seriesIntro") },
                episodeCnt = d.optInt("episode_cnt", vids.size),
                accessibleCnt = d.optInt("accessible_episode_cnt", vids.size),
                episodeText = d.optString("episode_right_text"),
                rating = rating,
                tags = tags,
                vids = vids,
            )
        }
    }

    // ---------------------------------------------------------------- 播放地址

    /**
     * 公开兜底播放接口：只需要 vid，不需要登录，
     * 但未登录时服务端只对前若干集下发地址。
     */
    suspend fun playUrl(vid: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("item_id", vid)
                .put("force_refresh", false)
                .toString()
            val json = postJson(BASE + "/api/video/protected/fallback-play-info?aid=" + AID, body)
                ?: error("播放接口无响应")
            val code = json.optJSONObject("base_resp")?.optInt("StatusCode", 0) ?: 0
            val url = json.optString("main_url")
            if (url.isBlank()) error("该集没有可用播放地址（StatusCode=" + code + "）")
            url
        }
    }

    // ---------------------------------------------------------------- 搜索

    /**
     * 搜索联想。服务端同时支持中文与拼音（jianzong / jian 都能命中中文剧名），
     * 所以在 TV 上只要给一个字母键盘就能覆盖大部分搜剧场景。
     */
    suspend fun suggest(keyword: String): Result<List<SeriesSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            if (keyword.isBlank()) return@runCatching emptyList()
            val q = java.net.URLEncoder.encode(keyword, "UTF-8")
            val json = getJson(BASE + "/api/search/suggestion?aid=" + AID + "&query=" + q)
                ?: return@runCatching emptyList()
            val out = mutableListOf<SeriesSummary>()
            val list = json.optJSONArray("suggestionList") ?: JSONArray()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val vd = item.optJSONObject("video_data")
                val kw = item.optString("keyword")
                // org.json 的 optString 遇到 JSON null 会返回字面量 "null"。
                // 联想接口里有一批 keyword 形如 1_xxxx 哈希、series_id 为 null 的聚合词
                // （"AI短剧" "AI萌娃小剧场" 之类），不过滤就会渲染成灰块，点进去还会 404。
                val rawSid = vd?.optString("series_id").orEmpty().let { if (it == "null") "" else it }
                val sid = when {
                    rawSid.isNotBlank() && rawSid.all { ch -> ch.isDigit() } -> rawSid
                    kw.isNotBlank() && kw.all { ch -> ch.isDigit() } -> kw
                    else -> ""
                }
                if (sid.isBlank()) continue
                val cover = vd?.optString("series_cover").orEmpty().let { if (it == "null") "" else it }
                if (cover.isBlank()) continue
                out += SeriesSummary(
                    seriesId = sid,
                    title = vd?.optString("series_title").orEmpty()
                        .ifBlank { item.optString("name") },
                    cover = cover,
                    intro = vd?.optString("series_intro").orEmpty(),
                    episodeCnt = vd?.optInt("episode_cnt", 0) ?: 0,
                    rating = vd?.optString("rating").orEmpty(),
                )
            }
            out.distinctBy { it.seriesId }
        }
    }

    /** 搜索结果分页（GET /api/search/result/，10 条一页）。 */
    suspend fun search(keyword: String, page: Int = 1): Result<PageItems> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (keyword.isBlank()) return@runCatching PageItems(emptyList(), 1, 1, 0)
                val q = java.net.URLEncoder.encode(keyword, "UTF-8")
                val json = getJson(BASE + "/api/search/result/?aid=" + AID + "&query=" + q + "&page=" + page)
                    ?: error("搜索接口无响应")
                val list = json.optJSONArray("searchList") ?: JSONArray()
                val out = mutableListOf<SeriesSummary>()
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val vd = item.optJSONObject("video_data") ?: continue
                    val sid = vd.optString("series_id")
                    if (sid.isBlank()) continue
                    out += SeriesSummary(
                        seriesId = sid,
                        title = vd.optString("series_title").ifBlank { item.optString("name") },
                        cover = vd.optString("series_cover"),
                        intro = vd.optString("series_intro"),
                        episodeCnt = vd.optInt("episode_cnt", 0),
                        rating = vd.optString("rating"),
                        episodeText = vd.optString("episode_right_text"),
                    )
                }
                PageItems(
                    items = out,
                    page = json.optInt("pageNum", page),
                    totalPages = json.optInt("totalPages", 1),
                    total = json.optInt("totalCount", out.size),
                )
            }
        }

    // ---------------------------------------------------------------- 登录（扫码）

    data class LoginQr(val token: String, val qrBase64: String, val expireAt: Long)

    data class QrPoll(val status: String, val redirectUrl: String)

    /**
     * 取一张登录二维码。
     * 红果网页版的登录走字节 passport：get_qrcode 直接返回 base64 PNG，
     * 不用自己生成二维码；配套的 token 用于轮询 check_qrconnect。
     */
    suspend fun requestLoginQr(): Result<LoginQr> = withContext(Dispatchers.IO) {
        runCatching {
            val url = BASE + "/passport/web/get_qrcode/?next=" + PASSPORT_NEXT +
                "&aid=" + PASSPORT_AID + "&language=zh" +
                "&passport_jssdk_version=2.4.13&passport_jssdk_type=normal" +
                "&is_from_ttaccountsdk=1&account_sdk_source=web"
            val json = getJson(url) ?: error("二维码接口无响应")
            val data = json.optJSONObject("data") ?: error("二维码接口返回异常")
            val err = data.optInt("error_code", 0)
            if (err != 0) error("二维码接口错误码 " + err)
            val token = data.optString("token")
            val qr = data.optString("qrcode")
            if (token.isBlank() || qr.isBlank()) error("二维码内容为空")
            LoginQr(
                token = token,
                qrBase64 = qr.substringAfter("base64,", qr),
                expireAt = data.optLong("expire_time") * 1000L,
            )
        }
    }

    /** 轮询扫码状态：new（未扫） / scan（已扫待确认） / confirmed（已确认） / expired（过期）。 */
    suspend fun pollLoginQr(token: String): Result<QrPoll> = withContext(Dispatchers.IO) {
        runCatching {
            val url = BASE + "/passport/web/check_qrconnect/?next=" + PASSPORT_NEXT +
                "&token=" + token +
                "&passport_jssdk_version=2.4.13&passport_jssdk_type=normal" +
                "&is_from_ttaccountsdk=1&account_sdk_source=web&aid=" + PASSPORT_AID + "&language=zh"
            val json = getJson(url) ?: error("状态接口无响应")
            val data = json.optJSONObject("data") ?: error("状态接口返回异常")
            QrPoll(
                status = data.optString("status"),
                redirectUrl = data.optString("redirect_url"),
            )
        }
    }

    /** 扫码确认后走最后一跳，让服务端把 sessionid 之类写进 CookieJar。 */
    suspend fun finishLogin(redirectUrl: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (redirectUrl.isNotBlank()) {
                val req = Request.Builder()
                    .url(redirectUrl)
                    .header("User-Agent", UA)
                    .build()
                client.newCall(req).execute().use { resp -> resp.body?.string() }
            }
            val ok = SessionStore.loggedIn
            if (ok && SessionStore.loginAt <= 0L) SessionStore.loginAt = System.currentTimeMillis()
            ok
        }
    }

    // ---------------------------------------------------------------- 番茄播放通道

    private const val TOMATO_BASE = "https://reading.snssdk.com"
    private const val TOMATO_UA = "okhttp/3.12.13"

    /**
     * 从番茄 album_detail 拿某一部剧的全部剧集。
     *
     * 红果网页版在 SSR 里只下发前 5 集的 vid（登录与否都一样），而这个接口一次给出
     * 全剧集，每集带数字 vid、时长、标题、封面。数字 vid 本身不能直接换播放地址，
     * 需要配合签名通道（x-gorgon/x-medusa）再走 multi_video_model 拿 video_model。
     *
     * 注意：
     *  - aid 必须是 1967（番茄小说），8662 会返回「该剧集已下架」
     *  - body 里 series_ids 必须是数字，且 need_video_detail_info=true + biz_param 键存在
     *  - 不需要任何签名 / Cookie
     */
    suspend fun albumEpisodes(seriesId: String): Result<List<EpisodeItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val sid = seriesId.toLongOrNull() ?: error("seriesId 不是数字")
            val url = TOMATO_BASE + "/novel/player/album_detail/v1/?aid=1967"
            // 手拼 JSON：避免 JSONObject 对 int64 的精度隐患
            val body = "{\"album_id\":\"" + sid + "\",\"need_video_detail_info\":true," +
                "\"series_ids\":[" + sid + "],\"biz_param\":{}}"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", TOMATO_UA)
                .header("Content-Type", "application/json")
                .header("Accept-Encoding", "identity")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val txt = anonymousClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP " + resp.code)
                resp.body?.string() ?: error("响应为空")
            }
            val root = JSONObject(txt)
            if (root.optInt("code", -1) != 0) {
                error(root.optString("message", "album_detail 失败"))
            }
            val data = root.optJSONObject("data") ?: error("缺少 data")
            val vdd = data.optJSONObject("video_detail_data") ?: error("该剧没有剧集数据")
            val one = vdd.optJSONObject(seriesId) ?: vdd.optJSONObject("" + sid) ?: run {
                val keys = vdd.keys()
                if (keys.hasNext()) vdd.optJSONObject(keys.next()) else null
            } ?: error("video_detail_data 为空")
            val vd = one.optJSONObject("video_data") ?: one
            val list = vd.optJSONArray("video_list") ?: JSONArray()
            val out = ArrayList<EpisodeItem>(list.length())
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val vid = o.optString("vid")
                if (vid.isBlank()) continue
                out.add(
                    EpisodeItem(
                        vid = vid,
                        index = o.optInt("vid_index", i + 1),
                        title = o.optString("title"),
                        durationSec = o.optInt("duration"),
                        cover = o.optString("episode_cover").ifBlank { o.optString("cover") },
                    )
                )
            }
            if (out.isEmpty()) error("剧集列表为空")
            out
        }
    }

    fun logout() = SessionStore.clear()

    // ---------------------------------------------------------------- 账号信息

    data class UserProfile(val nickname: String, val avatar: String)

    private val NICK_RE = Regex("pc-profile__nickname[^\"]*\">([^<]+)<")
    private val AVATAR_RE = Regex("pc-profile__avatar[^\"]*\"><img\\s+src=\"([^\"]+)\"")

    /**
     * 抓账号信息（昵称 + 头像）。
     *
     * passport 的 user_info / account_info 接口对 aid=513755 一律返回
     * 「该应用无权限」，唯一能拿到用户昵称的地方是**网页版首页的账号菜单**：
     * 登录态下 SSR 会输出
     *   <button class="pc-profile__trigger-XXX" aria-label="账号菜单：忆一世悟一世">
     *     <span class="pc-profile__avatar-XXX"><img src="https://p11.douyinpic.com/..."></span>
     *     <span class="pc-profile__nickname-XXX">忆一世悟一世</span>
     * 未登录时这段 HTML 不存在，正好用来判断登录是否还有效。
     */
    suspend fun loadProfile(): Result<UserProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val html = getText(BASE + "/")
            val nick = NICK_RE.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val avatar = AVATAR_RE.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (nick.isBlank()) error("登录已失效")
            SessionStore.nickname = nick
            if (avatar.isNotBlank()) SessionStore.avatar = avatar
            UserProfile(nick, avatar)
        }
    }
}

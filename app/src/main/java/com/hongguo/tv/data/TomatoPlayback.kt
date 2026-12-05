package com.hongguo.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import com.hongguo.tv.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 一档清晰度的播放源。 */
data class TomatoStream(
    val quality: String,
    val width: Int,
    val height: Int,
    val url: String,
    val size: Long,
)

/** 一集的播放数据：多档地址 + CENC 内容密钥。 */
data class TomatoPlay(
    val videoId: String,
    val durationSec: Int,
    val keyHex: String,
    val kidHex: String,
    val streams: List<TomatoStream>,
) {
    /** 按高度从高到低找一个尽量不超过 720p 的档位（电视够用且省带宽）。 */
    /** 按高度降序的档位列表，播放失败时可以逐档降级重试。 */
    fun streamsByQuality(): List<TomatoStream> = streams.sortedByDescending { it.height }

    /**
     * 默认选 720p 及以下最接近的一档，但**宽度必须 <=1280**。
     * 电视盒子 / WSA 的 HEVC 硬解普遍卡在 1280 宽，番茄 720p 档实测是 1282x720，
     * 直接丢给 MediaCodec 会报 "Format exceeds selected codec's capabilities" 黑屏。
     */
    fun bestStream(): TomatoStream? {
        if (streams.isEmpty()) return null
        val sorted = streams.sortedByDescending { it.height }
        return sorted.firstOrNull { it.width <= 1280 } ?: sorted.lastOrNull()
    }
}

/**
 * 番茄/红果 App 播放通道的纯客户端实现。
 *
 * 链路：
 *  1. 用匿名设备参数拼 `/novel/player/video_model/v1/` 的 query + body；
 *  2. 把这个 (url, body) 交给签名服务 `/feature-hash`，换回 x-gorgon/x-medusa/x-helios/
 *     x-khronos/x-argus/x-ladon 六个签名头（签名算法在 native 库里，本地无法复现）；
 *  3. 带着签名头 POST，得到 video_model；
 *  4. main_url 可能是被 AES 包装过的 base64，用 key_seed 解出真实地址；
 *  5. encrypt_info.spade_a 里藏着 CENC 内容密钥，按播放器的置换算法还原成 16 字节 AES key。
 *
 * 注意：多集接口 `multi_video_model/v1/` 从 2026-11-29 起对匿名请求返回 200+空 body，
 * 这里直接用老版单集接口 `video_model/v1/`（version 7.3.9.32），实测可返回完整 video_model。
 */
object TomatoPlayback {

    private const val API = "https://api5-normal-sinfonlinea.fqnovel.com"
    /** 签名服务地址由构建期注入（local.properties 的 hg.signer.url 或环境变量 HG_SIGNER_URL）。 */
    private val SIGNER: String = BuildConfig.SIGNER_URL.trimEnd('/')
    private const val PATH = "/novel/player/video_model/v1/"

    private const val AID = "8662"
    private const val APP_NAME = "novelread"
    private const val VERSION_CODE = "73932"
    private const val VERSION_NAME = "7.3.9.32"

    // 匿名设备 profile（首次用服务端 device_register 注册得到，可长期复用）
    private const val DEVICE_ID = "14709150479004"
    private const val INSTALL_ID = "1281346546211360"
    private const val CDID = "018e5ef7-d507-4c81-b7fc-c3d1e8a031ff"
    private const val OPENUDID = "cb5d34a6a8cd77e2"
    private const val TTREQ = "1\$543f0f7d25258abb898952153e56fc8bb1aeab99"
    private const val CHANNEL = "xiaomi_8662_64"
    private const val DEVICE_TYPE = "23127PN0CC"
    private const val DEVICE_BRAND = "Xiaomi"
    private const val OS_VERSION = "14"
    private const val OS_API = 34
    private const val RESOLUTION = "1200*2670"
    private const val DPI = 460
    private const val BUILD = "UKQ1.230804.001"

    private const val UA = "com.phoenix.read/" + VERSION_CODE +
        " (Linux; U; Android " + OS_VERSION + "; zh_CN; " + DEVICE_TYPE + "; Build/" + BUILD +
        "; Cronet/TTNetVersion:8d40f833 2026-03-03 QuicVersion:21ac1950 2025-11-18)"

    private val mediaJson = "application/json; charset=UTF-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /** 解析一集的播放地址与内容密钥。 */
    suspend fun resolve(videoId: String): Result<TomatoPlay> = withContext(Dispatchers.IO) {
        runCatching {
            if (SIGNER.isEmpty()) {
                error("未配置签名服务：请在 local.properties 写 hg.signer.url，或设置环境变量 HG_SIGNER_URL")
            }
            val body = "{\"video_id\":\"" + videoId + "\",\"biz_param\":{" +
                "\"video_id_type\":0,\"need_all_video_definition\":true,\"video_platform\":3}}"
            val url = buildUrl()
            val signHeaders = sign(url, body)
            val model = fetchModel(url, body, signHeaders)
            parsePlay(model, videoId)
        }
    }

    // ------------------------------------------------------------ 请求构造

    private fun buildUrl(): String {
        val nowMs = System.currentTimeMillis()
        val ts = nowMs / 1000
        val q = StringBuilder(API).append(PATH).append('?')
        val pairs = listOf(
            "iid" to INSTALL_ID,
            "device_id" to DEVICE_ID,
            "ac" to "wifi",
            "channel" to CHANNEL,
            "aid" to AID,
            "app_name" to APP_NAME,
            "cdid" to CDID,
            "version_code" to VERSION_CODE,
            "version_name" to VERSION_NAME,
            "device_platform" to "android",
            "os" to "android",
            "ssmix" to "a",
            "device_type" to DEVICE_TYPE,
            "device_brand" to DEVICE_BRAND,
            "language" to "zh",
            "os_api" to OS_API.toString(),
            "os_version" to OS_VERSION,
            "manifest_version_code" to VERSION_CODE,
            "resolution" to RESOLUTION,
            "dpi" to DPI.toString(),
            "update_version_code" to VERSION_CODE,
            "host_abi" to "arm64-v8a",
            "dragon_device_type" to "phone",
            "pv_player" to VERSION_CODE,
            "compliance_status" to "0",
            "need_personal_recommend" to "1",
            "player_so_load" to "1",
            "is_android_pad_screen" to "0",
            "openudid" to OPENUDID,
            "ts" to ts.toString(),
            "_rticket" to nowMs.toString(),
        )
        for ((i, p) in pairs.withIndex()) {
            if (i > 0) q.append('&')
            q.append(p.first).append('=').append(p.second)
        }
        return q.toString()
    }

    /** 调签名服务换六个头。 */
    private fun sign(url: String, body: String): Map<String, String> {
        val payload = JSONObject()
            .put("url", url)
            .put("body_hex", body.toByteArray(Charsets.UTF_8).joinToString("") { b ->
                "%02x".format(b)
            })
            .toString()
        val req = Request.Builder()
            .url(SIGNER + "/feature-hash")
            .header("Content-Type", "application/json")
            .header("Accept-Encoding", "identity")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        val txt = client.newCall(req).execute().use { resp ->
            val s = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("签名服务 HTTP " + resp.code + " " + s.take(200))
            s
        }
        val headers = JSONObject(txt).optJSONObject("headers") ?: error("签名服务没有返回 headers")
        val out = HashMap<String, String>()
        val it = headers.keys()
        while (it.hasNext()) {
            val k = it.next()
            out[k.lowercase()] = headers.optString(k)
        }
        if (out["x-medusa"].isNullOrBlank()) error("签名服务没有返回 x-medusa")
        return out
    }

    /** 带签名头发请求，返回 data.video_model 的 JSON 文本。 */
    private fun fetchModel(url: String, body: String, signHeaders: Map<String, String>): String {
        val b = Request.Builder()
            .url(url)
            .header("Accept", "application/json; charset=utf-8,application/x-protobuf")
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("Cookie", "passport_csrf_token=; passport_csrf_token_default=; " +
                "store-region=cn-sc; store-region-src=did; install_id=" + INSTALL_ID +
                "; ttreq=" + TTREQ)
            .header("User-Agent", UA)
            .header("lc", "101")
            .header("passport-sdk-version", "50561")
            .header("sdk-version", "2")
            .header("x-reading-request", System.currentTimeMillis().toString() + "-" +
                (1 + (Math.random() * Int.MAX_VALUE).toInt()))
            .header("x-ss-dp", AID)
            .header("x-ss-req-ticket", System.currentTimeMillis().toString())
            .header("x-tt-request-tag", "t=0;n=0")
            .header("x-vc-bdturing-sdk-version", "3.7.2.cn")
            .header("x-xs-from-web", "0")
        for ((k, v) in signHeaders) b.header(k, v)
        val req = b.post(body.toRequestBody(mediaJson)).build()

        val txt = client.newCall(req).execute().use { resp ->
            val s = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("播放接口 HTTP " + resp.code)
            if (s.isBlank()) error("播放接口返回空 body（签名或设备参数被拒）")
            s
        }
        val root = JSONObject(txt)
        val code = root.optInt("code", -1)
        if (code != 0) error("播放接口 code=" + code + " " + root.optString("message"))
        val data = root.optJSONObject("data") ?: error("播放接口缺少 data")
        // data.video_model 可能是对象，也可能是 JSON 字符串
        val raw = data.opt("video_model") ?: error("缺少 video_model")
        return if (raw is String) raw else raw.toString()
    }

    // ------------------------------------------------------------ 解析

    private fun parsePlay(modelText: String, videoId: String): TomatoPlay {
        val model = JSONObject(modelText)
        android.util.Log.i("TomatoPB", "MODEL len=" + modelText.length + " head=" + modelText.take(500))
        val duration = model.optDouble("video_duration", 0.0).toInt()
        val keySeed = model.optString("key_seed")
        val list = model.optJSONObject("video_list")
        val listArr = model.optJSONArray("video_list")
        android.util.Log.i("TomatoPB", "top keys=" + model.keys().asSequence().toList())
        android.util.Log.i("TomatoPB", "video_list obj=" + (list?.length() ?: -1) +
            " arr=" + (listArr?.length() ?: -1) + " seedLen=" + keySeed.length)
        if (listArr != null && listArr.length() > 0) {
            val first = listArr.optJSONObject(0)
            android.util.Log.i("TomatoPB", "arr[0] keys=" + (first?.keys()?.asSequence()?.toList() ?: emptyList<String>()))
            android.util.Log.i("TomatoPB", "arr[0]=" + (first?.toString()?.take(700) ?: ""))
        }
        if (list != null && list.length() > 0) {
            val k = list.keys().next()
            android.util.Log.i("TomatoPB", "obj[" + k + "]=" + (list.optJSONObject(k)?.toString()?.take(700) ?: ""))
        }

        val streams = ArrayList<TomatoStream>()
        var keyHex = ""
        var kidHex = ""

        if (listArr != null) {
            for (i in 0 until listArr.length()) {
                val v = listArr.optJSONObject(i) ?: continue
                val mainUrl = v.optString("main_url")
                if (mainUrl.isBlank()) continue
                val url = playbackUrl(mainUrl, keySeed)
                if (url.isBlank()) continue
                val meta = v.optJSONObject("video_meta")
                val enc = v.optJSONObject("encrypt_info")
                if (i == 0) {
                    android.util.Log.i("TomatoPB", "video_meta=" + (meta?.toString()?.take(300) ?: "null") +
                        " encrypt_info keys=" + (enc?.keys()?.asSequence()?.toList() ?: emptyList<String>()))
                }
                val spade = enc?.optString("spade_a").orEmpty()
                if (keyHex.isBlank() && spade.isNotBlank()) keyHex = deriveKey(spade).orEmpty()
                if (kidHex.isBlank()) kidHex = enc?.optString("kid").orEmpty()
                streams.add(
                    TomatoStream(
                        quality = meta?.optString("quality") ?: v.optString("quality_type"),
                        width = meta?.optInt("vwidth") ?: meta?.optInt("width") ?: 0,
                        height = meta?.optInt("vheight") ?: meta?.optInt("height") ?: 0,
                        url = url,
                        size = meta?.optLong("size") ?: v.optLong("size"),
                    )
                )
            }
        } else if (list != null) {
            val it = list.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = list.optJSONObject(k) ?: continue
                val mainUrl = v.optString("main_url")
                if (mainUrl.isBlank()) continue
                val url = playbackUrl(mainUrl, keySeed)
                if (url.isBlank()) continue
                val enc = v.optJSONObject("encrypt_info")
                val spade = enc?.optString("spade_a").orEmpty()
                if (keyHex.isBlank() && spade.isNotBlank()) keyHex = deriveKey(spade).orEmpty()
                if (kidHex.isBlank()) kidHex = enc?.optString("kid").orEmpty()
                streams.add(
                    TomatoStream(
                        quality = v.optString("quality"),
                        width = v.optInt("vwidth"),
                        height = v.optInt("vheight"),
                        url = url,
                        size = v.optLong("size"),
                    )
                )
            }
        }

        // 长剧集可能走 DASH
        if (streams.isEmpty()) {
            val dyn = model.optJSONObject("dynamic_video")
            val dl = dyn?.optJSONArray("dynamic_video_list")
            if (dl != null) {
                for (i in 0 until dl.length()) {
                    val v = dl.optJSONObject(i) ?: continue
                    val mainUrl = v.optString("main_url")
                    if (mainUrl.isBlank()) continue
                    val url = playbackUrl(mainUrl, keySeed)
                    if (url.isBlank()) continue
                    val spade = v.optJSONObject("encrypt_info")?.optString("spade_a").orEmpty()
                    if (keyHex.isBlank() && spade.isNotBlank()) keyHex = deriveKey(spade).orEmpty()
                    streams.add(
                        TomatoStream(
                            quality = v.optString("quality"),
                            width = v.optInt("vwidth"),
                            height = v.optInt("vheight"),
                            url = url,
                            size = v.optLong("size"),
                        )
                    )
                }
            }
        }

        if (streams.isEmpty()) error("没有可用的播放地址")
        return TomatoPlay(
            videoId = model.optString("video_id").ifBlank { videoId },
            durationSec = duration,
            keyHex = keyHex,
            kidHex = kidHex,
            streams = streams,
        )
    }

    // ------------------------------------------------------------ 地址与密钥解密

    private fun b64(s: String): ByteArray {
        val t = s.trim().replace('+', '-').replace('/', '_').trimEnd('=')
        return android.util.Base64.decode(t, android.util.Base64.URL_SAFE or
            android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
    }

    /** 把被包装过的 main_url 还原成明文地址。 */
    private fun playbackUrl(value: String, seed: String): String {
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        return runCatching {
            var raw = b64(value)
            if (raw.isNotEmpty() && (raw[0].toInt() and 0xFF) == 0xA8 &&
                raw.size >= 4 && raw[2].toInt() == 1 && raw[3].toInt() == 0 &&
                (raw.size - 4) % 16 == 0
            ) {
                val seedBytes = b64(seed)
                val first = MessageDigest.getInstance("SHA-512").digest(seedBytes)
                val key = MessageDigest.getInstance("SHA-512").digest(
                    first + CENC_CONSTANTS
                )
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(key.copyOfRange(0, 16), "AES"),
                    IvParameterSpec(key.copyOfRange(16, 32))
                )
                raw = cipher.doFinal(raw, 4, raw.size - 4)
            }
            String(raw, Charsets.UTF_8).trimEnd('\u0000')
        }.getOrDefault("")
    }

    /** 从 encrypt_info.spade_a 还原 16 字节 CENC 内容密钥（小写 hex）。 */
    fun deriveKey(spadeA: String): String? {
        return runCatching {
            val raw = android.util.Base64.decode(spadeA.trim(), android.util.Base64.DEFAULT)
            if (raw.size < 4) return@runCatching null
            val marker = (raw[0].toInt() xor raw[1].toInt() xor raw[2].toInt()) and 0xFF
            val prefixLen = marker - 0x30
            if (prefixLen < 1 || prefixLen > raw.size) return@runCatching null
            val outLen = raw.size - marker + 0x2F
            if (outLen < 2 || 1 + outLen > raw.size) return@runCatching null
            val buf = raw.copyOfRange(1, 1 + outLen)
            val tail = raw.size - prefixLen
            if (tail - 2 < 0 || tail > raw.size) return@runCatching null
            val b16 = raw[tail - 2].toInt()
            val b14 = raw[tail - 1].toInt()
            val tag = ByteArray(prefixLen)
            for (i in 0 until prefixLen) {
                if (i + tail >= raw.size) return@runCatching null
                tag[i] = ((b14 xor b16 xor raw[i + tail].toInt()) and 0xFF).toByte()
            }
            val tagText = String(tag, Charsets.ISO_8859_1)
            scramble(buf, tagText.startsWith("app_v2") || tagText.startsWith("web_v2"))
            val versionLen = hexDigit(buf[0])
            if (versionLen < 1 || versionLen >= outLen) return@runCatching null
            val keyLen = outLen - versionLen
            val hex = String(buf, 1, keyLen - 1, Charsets.ISO_8859_1)
            if (hex.isEmpty() || hex.length % 2 != 0) return@runCatching null
            for (c in hex) if (hexDigit(c.code.toByte()) < 0) return@runCatching null
            hex.lowercase()
        }.getOrNull()
    }

    private fun scramble(buf: ByteArray, v2: Boolean) {
        if (v2) {
            var i = 0
            while (i + 1 < buf.size) {
                val t = buf[i]; buf[i] = buf[i + 1]; buf[i + 1] = t
                i += 2
            }
        }
        var prev = 0x55
        var cur = 0xFA
        for (i in buf.indices) {
            val b = buf[i].toInt() and 0xFF
            val term = -(0x15 + popcount(i.toLong()))
            if (i % 2 == 0) {
                val v = if (v2) ((cur xor b) - prev + term) else (term + (cur xor b))
                buf[i] = v.toByte()
                cur = b
            } else {
                val v = if (v2) ((prev xor b) - prev + term) else (term + (prev xor b))
                buf[i] = v.toByte()
                prev = b
            }
        }
    }

    private fun popcount(v: Long): Int {
        var n = 0
        var x = v
        for (i in 0 until 4) {
            var byte = ((x shr (i * 8)) and 0xFF).toInt()
            while (byte != 0) { byte = byte and (byte - 1); n++ }
        }
        return n
    }

    private fun hexDigit(c: Byte): Int {
        val v = c.toInt() and 0xFF
        return when {
            v >= '0'.code && v <= '9'.code -> v - '0'.code
            v >= 'a'.code && v <= 'f'.code -> v - 'a'.code + 10
            v >= 'A'.code && v <= 'F'.code -> v - 'A'.code + 10
            else -> -1
        }
    }

    private val CENC_CONSTANTS: ByteArray = (
        "4dd4c2e6b83162090e52b3c7a6733ba41cb2462b829ab58a196b39db57177524" +
            "f49baf7f08e8d68d26a72e37c1a95a2f1f05a51892aef2949732b62a38aadd58"
        ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
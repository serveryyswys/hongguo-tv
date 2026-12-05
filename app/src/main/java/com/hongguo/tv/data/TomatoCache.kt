package com.hongguo.tv.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 番茄通道「取一集可播文件」的封装：签名解析 → 选档 → 下载 → 解密 → 落本地缓存。
 *
 * 播放页和竖屏推荐流都要跑这一套，抽在这里避免两份实现各自走偏。
 */
object TomatoCache {

    private val dlClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 一集准备好之后的东西：本地文件、播放数据、实际选中的档位。
     * 宽高一起带出来，UI 要据此判断竖屏 / 横屏来定画面适配方式。
     */
    data class Ready(
        val file: File,
        val play: TomatoPlay,
        val quality: String,
        val width: Int,
        val height: Int,
    )

    /**
     * @param qualityHeight 0 表示用 [TomatoPlay.bestStream] 的自动档，否则按高度精确匹配。
     */
    suspend fun prepare(context: Context, videoId: String, qualityHeight: Int = 0): Ready =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "tomato")
            if (!dir.exists()) dir.mkdirs()
            val p = TomatoPlayback.resolve(videoId).getOrThrow()
            val streams = p.streamsByQuality()
            val st = (
                if (qualityHeight <= 0) {
                    p.bestStream()
                } else {
                    streams.firstOrNull { it.height == qualityHeight } ?: p.bestStream()
                }
                ) ?: throw IllegalStateException("没有可用的清晰度")

            val plain = File(dir, videoId + "_" + st.height + ".mp4")
            if (!plain.exists() || plain.length() < 4096L) {
                val enc = File(dir, videoId + "_" + st.height + ".enc")
                val t0 = System.currentTimeMillis()
                dlClient.newCall(Request.Builder().url(st.url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("下载失败 HTTP " + resp.code)
                    resp.body!!.byteStream().use { input ->
                        enc.outputStream().use { out -> input.copyTo(out) }
                    }
                }
                val key = Mp4Decryptor.hexToBytes(p.keyHex)
                    ?: throw IllegalStateException("内容密钥无效")
                val t1 = System.currentTimeMillis()
                val ok = Mp4Decryptor.decrypt(enc, plain, key)
                enc.delete()
                if (!ok) throw IllegalStateException("解密失败")
                Log.i(
                    "TomatoCache",
                    "ready " + st.quality + " dl=" + (t1 - t0) +
                        "ms dec=" + (System.currentTimeMillis() - t1) + "ms size=" + plain.length(),
                )
            } else {
                Log.i("TomatoCache", "cache hit " + st.quality + " size=" + plain.length())
            }
            Ready(plain, p, st.quality, st.width, st.height)
        }
}

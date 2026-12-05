package com.hongguo.tv.data

import android.util.Log
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 把番茄的 CENC(AENC) mp4 就地解成明文 mp4。
 *
 * 这些片子是 cenc-aes-ctr 全 sample 加密：stbl 里有 senc（每个 sample 8 字节 IV）、
 * saiz/saio，stsd 的 sample entry 是 encv/enca。解密流程：
 *  1. 解析 moov -> trak -> mdia -> minf -> stbl，取 stsd/stsz/stco/stsc/senc/saiz；
 *  2. 用 stsc+stco+stsz 还原每个 sample 在文件里的偏移；
 *  3. AES-CTR（IV = senc 的 8 字节 + 8 字节 0）逐 sample 解密；
 *  4. 把 stsd 的 encv/enca 改成 hvc1/mp4a，播放器就当明文处理（sinf 留着会被忽略）。
 *
 * 实测 ffmpeg -f null 全片解码零错误。
 */
object Mp4Decryptor {

    private const val TAG = "Mp4Decryptor"
    private const val VISUAL_SAMPLE_ENTRY_HDR = 78

    /** HEVC Level 4.0。电视/WSA 的软解只认到这一档，更高会被判不支持。 */
    private const val TARGET_HEVC_LEVEL = 120

    /** "195c21c7..." -> 16 字节。奇数长度或非 hex 返回 null。 */
    fun hexToBytes(s: String): ByteArray? {
        val t = s.trim()
        if (t.isEmpty() || t.length % 2 != 0) return null
        val out = ByteArray(t.length / 2)
        for (i in out.indices) {
            val hi = hexVal(t[i * 2])
            val lo = hexVal(t[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexVal(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    fun decrypt(src: File, dst: File, key: ByteArray): Boolean {
        return try {
            val data = src.readBytes()
            val ok = transform(data, key)
            if (ok) {
                dst.writeBytes(data)
                Log.i(TAG, "decrypt ok " + src.length() + " -> " + dst.length())
            }
            ok
        } catch (t: Throwable) {
            Log.e(TAG, "decrypt failed", t)
            false
        }
    }

    private fun transform(d: ByteArray, key: ByteArray): Boolean {
        val moov = findBox(d, 0, d.size, "moov") ?: run {
            Log.e(TAG, "no moov")
            return false
        }
        var any = false
        for (trak in children(d, moov.body, moov.end).filter { it.type == "trak" }) {
            val mdia = children(d, trak.body, trak.end).firstOrNull { it.type == "mdia" } ?: continue
            val minf = children(d, mdia.body, mdia.end).firstOrNull { it.type == "minf" } ?: continue
            val stbl = children(d, minf.body, minf.end).firstOrNull { it.type == "stbl" } ?: continue
            val sb = children(d, stbl.body, stbl.end)
            val stsd = sb.firstOrNull { it.type == "stsd" } ?: continue
            val stsz = sb.firstOrNull { it.type == "stsz" } ?: continue
            val stco = sb.firstOrNull { it.type == "stco" }
            val co64 = sb.firstOrNull { it.type == "co64" }
            val stsc = sb.firstOrNull { it.type == "stsc" } ?: continue
            val senc = sb.firstOrNull { it.type == "senc" } ?: continue
            val saiz = sb.firstOrNull { it.type == "saiz" } ?: continue

            val stsdBody = stsd.body
            val entryOff = stsdBody + 8
            if (entryOff + 8 > stsd.end) continue
            val entrySize = u32(d, entryOff)
            val entryType = str(d, entryOff + 4, 4)
            val newType = when (entryType) {
                "encv" -> "hvc1"
                "enca" -> "mp4a"
                else -> null
            } ?: continue
            // hvc1 但实际是 avc 的情况极少；这里按 hvcC/avcC 判断更稳
            val kids = children(
                d,
                entryOff + 8 + VISUAL_SAMPLE_ENTRY_HDR,
                entryOff + entrySize
            )
            val finalType = if (entryType == "encv") {
                if (kids.any { it.type == "avcC" }) "avc1" else "hvc1"
            } else "mp4a"
            putStr(d, entryOff + 4, finalType)
            Log.i(TAG, "entry " + entryType + " -> " + finalType + " size=" + entrySize)
            // 番剧的 hvcC 头与 SPS 一律标 Level 6.2（186），远超电视/WSA 解码器能力，
            // 会被 MediaCodecRenderer 判为 "Format exceeds selected codec's capabilities" 黑屏。
            // 实际码流最高 1080p30，标 120（Level 4.0）足够。hvcC 头和 SPS 都要改：
            // ExoPlayer 读 hvcC 头，而平台 MediaExtractor 会从 SPS 重新生成 csd。
            if (finalType == "hvc1") {
                val hvcc = kids.firstOrNull { it.type == "hvcC" }
                if (hvcc != null) patchHevcLevel(d, hvcc.body, hvcc.end)
            }

            val ivSize = d[saiz.body + 4].toInt() and 0xFF
            val sencBody = senc.body
            val sencFlags = ((d[sencBody + 1].toInt() and 0xFF) shl 16) or
                ((d[sencBody + 2].toInt() and 0xFF) shl 8) or (d[sencBody + 3].toInt() and 0xFF)
            val sampleCount = u32(d, sencBody + 4)
            if ((sencFlags and 0x2) != 0) {
                Log.w(TAG, "subsample encryption not supported, skip")
                continue
            }
            var p = sencBody + 8
            val ivs = ArrayList<ByteArray>(sampleCount)
            val ivsOk = if (ivSize in 8..16) {
                for (i in 0 until sampleCount) {
                    if (p + ivSize > senc.end) break
                    ivs.add(d.copyOfRange(p, p + ivSize))
                    p += ivSize
                }
                ivs.size == sampleCount
            } else false
            if (!ivsOk) {
                Log.e(TAG, "bad senc ivSize=" + ivSize + " count=" + sampleCount)
                continue
            }

            val sizes = readSampleSizes(d, stsz)
            val chunks = if (stco != null) readChunkOffsets32(d, stco) else readChunkOffsets64(d, co64!!)
            val stscTab = readStsc(d, stsc)
            val n = sizes.size
            var si = 0
            for (ci in chunks.indices) {
                var base = chunks[ci].toInt()
                val per = samplesPerChunk(stscTab, ci + 1)
                for (k in 0 until per) {
                    if (si >= n) break
                    val sz = sizes[si]
                    if (base + sz > d.size) break
                    val iv = ivs[si]
                    val iv16 = if (iv.size == 16) iv else iv + ByteArray(16 - iv.size)
                    val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                    cipher.init(
                        Cipher.DECRYPT_MODE,
                        SecretKeySpec(key, "AES"),
                        IvParameterSpec(iv16),
                    )
                    val plain = cipher.doFinal(d, base, sz)
                    System.arraycopy(plain, 0, d, base, sz)
                    base += sz
                    si++
                }
            }
            Log.i(TAG, "track decrypted samples=" + si + " chunks=" + chunks.size)
            any = true
        }
        return any
    }

    /**
     * 把 hvcC 头里的 general_level_idc 和 SPS 里的 general_level_idc 都降到 120（Level 4.0）。
     *
     * 番茄的片源一律标 Level 6.2(186)，OMX.android.latte.hevc.decoder 这类软解会直接拒绝。
     * SPS 的 level 不是按裸字节偏移能改的 —— RBSP 里插了 emulation prevention 字节 0x03，
     * 必须先按 EPB 规则映射回原始偏移。
     */
    private fun patchHevcLevel(d: ByteArray, hvccBody: Int, hvccEnd: Int) {
        if (hvccBody + 23 > hvccEnd) return
        val headLevel = d[hvccBody + 12].toInt() and 0xFF
        if (headLevel > TARGET_HEVC_LEVEL) d[hvccBody + 12] = TARGET_HEVC_LEVEL.toByte()
        var q = hvccBody + 22
        val numArrays = d[q].toInt() and 0xFF
        q += 1
        for (i in 0 until numArrays) {
            if (q + 3 > hvccEnd) break
            val nalType = d[q].toInt() and 0x3F
            val numNalus = ((d[q + 1].toInt() and 0xFF) shl 8) or (d[q + 2].toInt() and 0xFF)
            q += 3
            for (j in 0 until numNalus) {
                if (q + 2 > hvccEnd) return
                val len = ((d[q].toInt() and 0xFF) shl 8) or (d[q + 1].toInt() and 0xFF)
                q += 2
                if (q + len > hvccEnd) return
                if (nalType == 33 && len > 16) {
                    val off = rbspOffset(d, q + 2, q + len, 12)
                    if (off > 0) {
                        val spsLevel = d[off].toInt() and 0xFF
                        if (spsLevel > TARGET_HEVC_LEVEL) d[off] = TARGET_HEVC_LEVEL.toByte()
                        Log.i(TAG, "hevc level head=" + headLevel + " sps=" + spsLevel + " -> " + TARGET_HEVC_LEVEL)
                    }
                }
                q += len
            }
        }
    }

    /** 在 [start,end) 的 SPS payload 里找到第 rbspIdx 个 RBSP 字节的原始偏移（跳过 00 00 03 的填充字节）。 */
    private fun rbspOffset(d: ByteArray, start: Int, end: Int, rbspIdx: Int): Int {
        var raw = start
        var seen = 0
        var zeros = 0
        while (raw < end) {
            val b = d[raw].toInt() and 0xFF
            if (zeros >= 2 && b == 0x03) {
                zeros = 0
                raw++
                continue
            }
            if (seen == rbspIdx) return raw
            seen++
            zeros = if (b == 0) zeros + 1 else 0
            raw++
        }
        return -1
    }

    private fun readSampleSizes(d: ByteArray, stsz: Box): IntArray {
        val b = stsz.body
        val fixed = u32(d, b + 4)
        val count = u32(d, b + 8)
        return if (fixed != 0) {
            IntArray(count) { fixed }
        } else {
            IntArray(count) { i -> u32(d, b + 12 + i * 4) }
        }
    }

    private fun readChunkOffsets32(d: ByteArray, stco: Box): LongArray {
        val b = stco.body
        val count = u32(d, b + 4)
        return LongArray(count) { i -> (u32(d, b + 8 + i * 4).toLong() and 0xFFFFFFFFL) }
    }

    private fun readChunkOffsets64(d: ByteArray, co64: Box): LongArray {
        val b = co64.body
        val count = u32(d, b + 4)
        return LongArray(count) { i -> u64(d, b + 8 + i * 8) }
    }

    private fun readStsc(d: ByteArray, stsc: Box): List<IntArray> {
        val b = stsc.body
        val count = u32(d, b + 4)
        return List(count) { i ->
            intArrayOf(
                u32(d, b + 8 + i * 12),
                u32(d, b + 12 + i * 12),
                u32(d, b + 16 + i * 12),
            )
        }
    }

    private fun samplesPerChunk(tab: List<IntArray>, chunkNo: Int): Int {
        var per = 1
        for (e in tab) {
            if (chunkNo >= e[0]) per = e[1]
        }
        return per
    }

    private class Box(val type: String, val off: Int, val end: Int, val hdr: Int) {
        val body: Int get() = off + hdr
    }

    private fun children(d: ByteArray, start: Int, end: Int): List<Box> {
        val out = ArrayList<Box>()
        var p = start
        while (p + 8 <= end) {
            var size = u32(d, p)
            val type = str(d, p + 4, 4)
            var hdr = 8
            if (size == 1) {
                if (p + 16 > end) break
                size = u64(d, p + 8).toInt()
                hdr = 16
            } else if (size == 0) {
                size = end - p
            }
            if (size < 8 || p + size > end) break
            out.add(Box(type, p, p + size, hdr))
            p += size
        }
        return out
    }

    private fun findBox(d: ByteArray, start: Int, end: Int, type: String): Box? {
        return children(d, start, end).firstOrNull { it.type == type }
    }

    private fun u32(d: ByteArray, p: Int): Int =
        ((d[p].toInt() and 0xFF) shl 24) or ((d[p + 1].toInt() and 0xFF) shl 16) or
            ((d[p + 2].toInt() and 0xFF) shl 8) or (d[p + 3].toInt() and 0xFF)

    private fun u64(d: ByteArray, p: Int): Long =
        (u32(d, p).toLong() shl 32) or (u32(d, p + 4).toLong() and 0xFFFFFFFFL)

    private fun str(d: ByteArray, p: Int, n: Int): String =
        String(d, p, n, Charsets.US_ASCII)

    private fun putStr(d: ByteArray, p: Int, s: String) {
        val b = s.toByteArray(Charsets.US_ASCII)
        System.arraycopy(b, 0, d, p, minOf(b.size, 4))
    }
}
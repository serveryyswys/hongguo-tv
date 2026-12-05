package com.hongguo.tv.data

import android.media.MediaDrm
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.decoder.CryptoConfig
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.drm.DrmSession
import androidx.media3.exoplayer.drm.DrmSessionEventListener
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkCryptoConfig
import java.util.Base64

/**
 * 给番茄的 CENC mp4 用 ClearKey 解开。
 *
 * 这些 mp4 带 encv/senc/tenc 但没有 pssh，ExoPlayer 因此认为轨道是明文，
 * 直接把密文当 NAL 解析（Invalid NAL length）。这里自己建一个 DrmSessionManager：
 * getCryptoType 永远返回 CUSTOM_BASE，让 MediaCodecRenderer 对每个轨道都拿 DRM session；
 * DrmSession 用 Android 自带的 ClearKey MediaDrm 灌入内容密钥，再把 sessionId 包成
 * FrameworkCryptoConfig 交给解码器（Media3 会用 new MediaCrypto(uuid, sessionId) 去解密）。
 */
class ClearKeyDrmSessionManager(key: ByteArray, kid: ByteArray) : DrmSessionManager {

    private val session = ClearKeySession(key, kid)

    override fun setPlayer(playbackLooper: Looper, playerId: PlayerId) {}

    override fun getCryptoType(format: Format): Int = C.CRYPTO_TYPE_CUSTOM_BASE

    override fun acquireSession(
        eventDispatcher: DrmSessionEventListener.EventDispatcher?,
        format: Format,
    ): DrmSession = session

    override fun release() {
        session.close()
    }
}

private class ClearKeySession(key: ByteArray, kid: ByteArray) : DrmSession {

    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val drm: MediaDrm = MediaDrm(C.CLEARKEY_UUID)
    private val sessionId: ByteArray
    private var state: Int = DrmSession.STATE_OPENED

    init {
        sessionId = drm.openSession()
        try {
            val kidB64 = b64.encodeToString(kid)
            val keyB64 = b64.encodeToString(key)
            val initData = """{"kids":[{"kty":"oct","kid":"$kidB64"}]}""".toByteArray()
            val req = drm.getKeyRequest(sessionId, initData, "video/mp4", MediaDrm.KEY_TYPE_STREAMING, null)
            Log.i("TomatoPB", "clearkey req defaultUrl=" + req.defaultUrl + " type=" + req.requestType)
            val license = """{"keys":[{"kty":"oct","k":"$keyB64","kid":"$kidB64"}],"type":"temporary"}""".toByteArray()
            drm.provideKeyResponse(sessionId, license)
            state = DrmSession.STATE_OPENED_WITH_KEYS
            Log.i("TomatoPB", "clearkey session ready keys=" + drm.queryKeyStatus(sessionId))
        } catch (t: Throwable) {
            Log.e("TomatoPB", "clearkey session err", t)
        }
    }

    override fun getState(): Int = state

    override fun getError(): DrmSession.DrmSessionException? = null

    override fun getSchemeUuid() = C.CLEARKEY_UUID

    override fun getCryptoConfig(): CryptoConfig =
        FrameworkCryptoConfig(C.CLEARKEY_UUID, sessionId, false)

    override fun queryKeyStatus(): Map<String, String>? = null

    override fun getOfflineLicenseKeySetId(): ByteArray? = null

    override fun playClearSamplesWithoutKeys(): Boolean = false

    override fun requiresSecureDecoder(mimeType: String): Boolean = false

    override fun acquire(eventDispatcher: DrmSessionEventListener.EventDispatcher?) {}

    override fun release(eventDispatcher: DrmSessionEventListener.EventDispatcher?) {}

    fun close() {
        runCatching {
            drm.closeSession(sessionId)
            drm.release()
        }
    }
}

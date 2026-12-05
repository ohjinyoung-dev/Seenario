package com.buzzerbeater.seenario.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * 이어폰 버튼을 우리 미디어 세션이 받도록, 앱이 직접 아주 짧은 무음을 한 번 재생한다.
 *
 * Android 8부터 이어폰 버튼은 "최근에 미디어 소리를 직접 낸 앱"의 세션으로만 간다.
 * 씨나리오의 말은 TTS 엔진이, 알림음(ToneGenerator)은 시스템이 재생해서 우리 앱으로 치지 않으므로,
 * 세션을 켜도 버튼 받을 앱이 정해지지 않아(Media button session null) 버즈 탭이 버려진다.
 * 오디오 포커스는 요청하지 않으므로 다른 앱의 재생을 멈추지 않는다.
 */
internal object MediaButtonClaim {
    private const val TAG = "SEENARIO_VOICE"
    private const val SAMPLE_RATE = 16_000
    private const val DURATION_MS = 300
    private val handler = Handler(Looper.getMainLooper())

    fun claim() {
        val bytes = SAMPLE_RATE * 2 * DURATION_MS / 1000 // 16비트 모노
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(bytes)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "이어폰 버튼 받기 준비 실패", e)
            return
        }
        try {
            track.write(ByteArray(bytes), 0, bytes)
            track.play()
        } catch (e: Exception) {
            Log.w(TAG, "이어폰 버튼 받기 무음 재생 실패", e)
            track.release()
            return
        }
        handler.postDelayed({ runCatching { track.stop() }; track.release() }, DURATION_MS + 200L)
    }
}

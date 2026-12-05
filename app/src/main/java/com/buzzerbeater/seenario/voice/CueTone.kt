package com.buzzerbeater.seenario.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * 듣기 직전 알림음("삐" 한 번). ToneGenerator의 비프음은 크기를 최대로 해도 TTS보다 한참 작아서,
 * 짧은 사인파를 앱이 직접 만들어 미디어 볼륨으로 재생한다. 크기는 [LEVEL]로 TTS와 비슷하게 맞춘다.
 * 앱이 직접 미디어 소리를 내므로 이어폰 버튼을 받는 데에도 도움이 된다([MediaButtonClaim] 참고).
 */
internal class CueTone {
    private val track: AudioTrack = run {
        val samples = SAMPLE_RATE * DURATION_MS / 1000
        val fade = SAMPLE_RATE * FADE_MS / 1000
        val pcm = ShortArray(samples) { i ->
            // 앞뒤를 짧게 줄였다 키워서 "딱" 하는 잡음이 나지 않게 한다.
            val envelope = min(1.0, min(i, samples - 1 - i).toDouble() / fade)
            (sin(2 * PI * FREQUENCY_HZ * i / SAMPLE_RATE) * envelope * LEVEL * Short.MAX_VALUE).toInt().toShort()
        }
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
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
            .setBufferSizeInBytes(samples * 2)
            .build()
            .also { it.write(pcm, 0, pcm.size) }
    }

    /** 처음부터 다시 재생한다(앞 소리가 아직 울리고 있어도). */
    fun play() {
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        track.reloadStaticData()
        track.play()
    }

    fun release() = track.release()

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val DURATION_MS = 150
        const val FADE_MS = 8
        const val FREQUENCY_HZ = 880.0

        /** 최대 크기 대비 비율(0~1). TTS와 비슷하게 들리도록 맞춘 값. */
        const val LEVEL = 0.8
    }
}

package com.buzzerbeater.seenario.camera

import kotlin.math.abs

/**
 * 요청에 보낼 사진 고르기(순수 규칙).
 *
 * 폰 아래쪽 마이크를 입에 대고 말하면, 말이 끝난 순간의 사진은 흔들리거나 바닥·턱을 찍는다.
 * 그래서 듣기 알림(탭·이어폰 버튼·대답 듣기) 순간 앞뒤의 사진을 먼저 쓴다. 이때는 보통 폰이 풍경을 향해 있다.
 * - 알림 순간 사진 중 가장 덜 흔들린 것이 [STEADY_MAX] 이하면 그것을 쓴다(같으면 알림 순간에 가까운 것).
 * - 조금 흔들렸어도([BLURRY_MIN] 이하) 알림 순간 사진을 쓴다. 지금 사진은 마이크를 입에 댄 채라
 *   가만히 있어도 바닥·턱을 찍기 쉽기 때문이다(기기 테스트: 알림 순간 대신 움직임 0.24인 입 근처 사진이 감).
 * - 알림 순간 사진이 크게 흔들렸고([BLURRY_MIN] 초과) 지금 사진이 흔들리지 않았을 때만 지금 사진을 쓴다.
 * - 알림 순간 사진이 없으면(길게 눌러 묘사, 알림이 오래전) 지금 사진을 쓴다.
 * 움직임 값이 없는 사진(자이로 없음)은 흔들리지 않은 것으로 본다.
 */
object FramePick {
    /** 이 값(rad/s) 이하면 흔들리지 않은 사진으로 본다. 손에 들고 가만히 있을 때가 대략 0.05~0.2. */
    const val STEADY_MAX = 0.3f

    /** 이 값(rad/s)을 넘으면 알림 순간 사진도 크게 흔들린 것으로 본다(번짐이 눈에 띄는 정도). */
    const val BLURRY_MIN = 1.0f

    /** 알림 순간보다 이만큼 앞선 사진까지 후보로 본다. */
    const val CUE_BEFORE_MS = 1_500L

    /** 알림 순간보다 이만큼 늦은 사진까지 후보로 본다(절전 모드는 알림 때 새로 찍으므로 조금 늦게 온다). */
    const val CUE_AFTER_MS = 700L

    /** 알림 뒤 이 시간이 지나도록 요청이 없으면 알림 순간 사진을 쓰지 않는다. */
    const val CUE_VALID_MS = 15_000L

    fun inCueWindow(frame: CameraFrame, cueAtMs: Long): Boolean =
        frame.timestampMs in (cueAtMs - CUE_BEFORE_MS)..(cueAtMs + CUE_AFTER_MS)

    /** 알림 순간 사진 중 가장 덜 흔들린 것. 움직임이 같으면 알림 순간에 가까운 것. */
    fun bestAtCue(cueFrames: List<CameraFrame>, cueAtMs: Long): CameraFrame? =
        cueFrames.sortedBy { abs(it.timestampMs - cueAtMs) }.minByOrNull { it.motion ?: 0f }

    fun isSteady(frame: CameraFrame): Boolean = (frame.motion ?: 0f) <= STEADY_MAX

    /** 알림 순간 사진([atCue])을 먼저 쓰고, 그것이 크게 흔들렸고 지금 사진([later])이 흔들리지 않았을 때만 지금 사진. */
    fun choose(atCue: CameraFrame?, later: CameraFrame?): CameraFrame? = when {
        atCue == null -> later
        later != null && (atCue.motion ?: 0f) > BLURRY_MIN && isSteady(later) -> later
        else -> atCue
    }
}

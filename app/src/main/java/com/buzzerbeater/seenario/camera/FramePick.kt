package com.buzzerbeater.seenario.camera

import kotlin.math.abs

/**
 * 요청에 보낼 사진 고르기(순수 규칙).
 *
 * 폰 아래쪽 마이크를 입에 대고 말하면, 말이 끝난 순간의 사진은 흔들리거나 바닥·턱을 찍는다.
 * 그래서 듣기 알림(탭·이어폰 버튼·대답 듣기) 순간 앞뒤의 사진을 먼저 쓴다. 이때는 보통 폰이 풍경을 향해 있다.
 * - 알림 순간 사진 중 가장 덜 흔들린 것이 [STEADY_MAX] 이하면 그것을 쓴다(같으면 알림 순간에 가까운 것).
 * - 모두 흔들렸으면 지금 사진([later])과 비교해 덜 흔들린 쪽을 쓴다.
 * - 알림 순간 사진이 없으면(길게 눌러 묘사, 알림이 오래전) 지금 사진을 쓴다.
 * 움직임 값이 없는 사진(자이로 없음)은 흔들리지 않은 것으로 본다.
 */
object FramePick {
    /** 이 값(rad/s) 이하면 흔들리지 않은 사진으로 본다. 손에 들고 가만히 있을 때가 대략 0.05~0.2. */
    const val STEADY_MAX = 0.3f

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

    /** [atCue]가 흔들렸을 때 지금 사진([later])과 비교해 고른다. */
    fun choose(atCue: CameraFrame?, later: CameraFrame?): CameraFrame? = when {
        atCue == null -> later
        isSteady(atCue) || later == null -> atCue
        (later.motion ?: 0f) < (atCue.motion ?: 0f) -> later
        else -> atCue
    }
}

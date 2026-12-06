package com.buzzerbeater.seenario.camera

/**
 * 지켜보기 모드에서 새 사진을 서버로 보낼지 정하는 규칙(순수 규칙).
 *
 * - 시작 뒤 [MAX_DURATION_MS]가 지나면 끝([Step.EXPIRED]).
 * - 폰이 흔들리면([FramePick.STEADY_MAX] 초과) 보지 않는다([Step.SHAKY]). 들어 올리거나 돌리는 중이라 장면이 바뀐 것처럼 보이기 때문.
 * - 기준 사진(마지막으로 보낸 사진)이 없으면 지금 사진을 기준으로 삼는다([Step.SET_BASE]).
 * - 마지막 전송(또는 알림) 뒤 [MIN_SEND_INTERVAL_MS]가 안 지났으면 비교하지 않는다([Step.TOO_SOON]).
 * - 위를 모두 통과하면 비교하고([Step.COMPARE]), 유사도가 [threshold]보다 작으면 바뀐 것([isChanged]).
 * 움직임 값이 없는 사진(자이로 없음)은 흔들리지 않은 것으로 본다.
 */
object WatchPolicy {
    /** CNN 임베딩 코사인 유사도 기준 시작값. 기기에서 맞춘다. */
    const val SIMILARITY_THRESHOLD = 0.9f

    /** 서버로 보내는 최소 간격. */
    const val MIN_SEND_INTERVAL_MS = 8_000L

    /** 지켜보기 자동 종료. */
    const val MAX_DURATION_MS = 5 * 60_000L

    /** 절전 모드(미리 찍어 둔 사진이 없음)에서 사진을 요청하는 간격. */
    const val POWER_SAVE_REQUEST_MS = 2_000L

    enum class Step { EXPIRED, SET_BASE, SHAKY, TOO_SOON, COMPARE }

    fun isExpired(startedAtMs: Long, nowMs: Long): Boolean = nowMs - startedAtMs >= MAX_DURATION_MS

    /** 비교(무거운 계산) 전에 정할 수 있는 것을 먼저 정한다. */
    fun step(
        frame: CameraFrame,
        hasBase: Boolean,
        startedAtMs: Long,
        lastSentAtMs: Long,
        nowMs: Long,
    ): Step = when {
        isExpired(startedAtMs, nowMs) -> Step.EXPIRED
        !FramePick.isSteady(frame) -> Step.SHAKY
        !hasBase -> Step.SET_BASE
        nowMs - lastSentAtMs < MIN_SEND_INTERVAL_MS -> Step.TOO_SOON
        else -> Step.COMPARE
    }

    fun isChanged(similarity: Float, threshold: Float = SIMILARITY_THRESHOLD): Boolean = similarity < threshold

    /** 절전 모드처럼 최근 사진이 없거나 오래됐으면 새 사진을 요청해야 한다. */
    fun needsFrameRequest(latest: CameraFrame?, nowMs: Long): Boolean =
        latest == null || nowMs - latest.timestampMs > LatestFrameProvider.FRESH_MAX_AGE_MS
}

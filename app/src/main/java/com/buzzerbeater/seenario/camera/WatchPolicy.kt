package com.buzzerbeater.seenario.camera

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.min

/**
 * 지켜보기 모드에서 새 사진을 서버로 보낼지 정하는 규칙(순수 규칙).
 *
 * 사용자가 가만히 있을 거라고 가정하지 않는다. 폰이 돌아가거나 사용자가 걸으면 장면이 바뀐 것처럼 보이므로,
 * 이때는 비교하지 않고 기준 사진을 새로 잡는다(사람이 떠났다고 잘못 알리지 않게). 돌림([Step.TURNED])과 걸음([Step.WALKING])은
 * 센서로 정확히 가르기 어려워서 둘 다 "폰이 움직였다"로만 다룬다.
 *
 * - 시작 뒤 [MAX_DURATION_MS]가 지나면 끝([Step.EXPIRED]).
 * - 걷는 중(최근 4초 걸음 봉우리 [WALK_MIN_STEPS]번 이상)이면 보지 않는다([Step.WALKING]).
 * - 폰이 흔들리면([FramePick.STEADY_MAX] 초과) 보지 않는다([Step.SHAKY]).
 * - 기준 사진이 없으면 지금 사진을 기준으로 삼는다([Step.SET_BASE]). 다만 폰을 돌렸거나 걸은 뒤 [SETTLE_MS] 동안은 기다린다
 *   ([Step.SETTLING]). 막 움직인 뒤에는 카메라 밝기·초점이 아직 맞춰지는 중이라, 그 사진을 기준으로 삼으면 곧 "바뀜"이 나온다.
 * - 기준 사진 뒤로 폰이 [TURN_DEGREES]도 넘게 돌았으면 방향이 바뀐 것([Step.TURNED]). 느리게 돌려도 각도 차이로 본다.
 * - 마지막 전송(또는 알림) 뒤 [MIN_SEND_INTERVAL_MS]가 안 지났으면 비교하지 않는다([Step.TOO_SOON]).
 * - 위를 모두 통과하면 비교하고([Step.COMPARE]), 유사도가 [threshold]보다 작으면 바뀐 것([isChanged]).
 * 센서 값이 없는 사진(센서 없음)은 흔들리지 않고, 걷지 않고, 돌지 않은 것으로 본다.
 */
object WatchPolicy {
    /** CNN 임베딩 코사인 유사도 기준 시작값. 기기에서 맞춘다. */
    const val SIMILARITY_THRESHOLD = 0.9f

    /**
     * 서버로 보내는 최소 간격. 방향 바뀜·걷기 뒤 알림도 이 간격을 지킨다.
     * 8초는 폰을 들고 기다리기에 길어서 5초로 줄였다("변화 없음" 응답 바로 뒤에 생긴 변화를 덜 기다리게).
     */
    const val MIN_SEND_INTERVAL_MS = 5_000L

    /** 지켜보기 자동 종료. */
    const val MAX_DURATION_MS = 5 * 60_000L

    /** 절전 모드(미리 찍어 둔 사진이 없음)에서 사진을 요청하는 간격. */
    const val POWER_SAVE_REQUEST_MS = 2_000L

    /** 기준 사진 뒤로 폰이 이 각도(도)보다 많이 돌면 방향이 바뀐 것으로 본다. 손에 들고 있을 때의 흔들림(5~10도)보다 크게. */
    const val TURN_DEGREES = 20f

    /**
     * 최근 4초 동안 걸음 봉우리가 이만큼 있으면 걷는 중으로 본다. 보통 걸음은 4초에 6~8걸음, 천천히 걸어도 4걸음 안팎.
     * 흔들림 크기로 보면 앉아서 폰을 돌릴 때도 걷는 것처럼 잡혀서(S21+ 실측) 되풀이 횟수로 본다. 기기에서 맞춘다.
     */
    const val WALK_MIN_STEPS = 4

    /** 폰을 돌렸거나 걸은 뒤 기준 사진을 잡기 전에 기다리는 시간. 카메라 밝기·초점이 맞춰지는 동안. */
    const val SETTLE_MS = 1_500L

    /**
     * 쉬기 시작하기 이만큼 전부터 쉬는 동안에 듣기 알림이 있었으면, 사용자가 말하느라 폰을 입에 댔다 내린 것으로 본다.
     * 탭 → 알림 → 듣기 사이에 상태가 바뀌는 순서와 상관없게 넉넉히 둔다.
     */
    const val LISTEN_CUE_BEFORE_PAUSE_MS = 2_000L

    enum class Step { EXPIRED, WALKING, SHAKY, SETTLING, SET_BASE, TURNED, TOO_SOON, COMPARE }

    fun isExpired(startedAtMs: Long, nowMs: Long): Boolean = nowMs - startedAtMs >= MAX_DURATION_MS

    fun isWalking(frame: CameraFrame): Boolean = (frame.steps ?: 0) >= WALK_MIN_STEPS

    /** 두 사진 사이에 폰이 돈 각도(도). 둘 중 하나라도 방향 값이 없으면 null. */
    fun turnDegrees(a: CameraFrame, b: CameraFrame): Float? {
        val p = a.orientation ?: return null
        val q = b.orientation ?: return null
        if (p.size < 4 || q.size < 4) return null
        val dot = abs(p[0] * q[0] + p[1] * q[1] + p[2] * q[2] + p[3] * q[3])
        return Math.toDegrees(2.0 * acos(min(1f, dot).toDouble())).toFloat()
    }

    fun isTurned(base: CameraFrame, frame: CameraFrame): Boolean = (turnDegrees(base, frame) ?: 0f) > TURN_DEGREES

    /** 마지막 전송(또는 알림) 뒤 충분히 지나 다시 알려도 되는지. */
    fun canNotify(lastSentAtMs: Long, nowMs: Long): Boolean = nowMs - lastSentAtMs >= MIN_SEND_INTERVAL_MS

    /** 비교(무거운 계산) 전에 정할 수 있는 것을 먼저 정한다. */
    fun step(
        frame: CameraFrame,
        base: CameraFrame?,
        startedAtMs: Long,
        lastSentAtMs: Long,
        nowMs: Long,
        settleUntilMs: Long = 0L,
    ): Step = when {
        isExpired(startedAtMs, nowMs) -> Step.EXPIRED
        isWalking(frame) -> Step.WALKING
        !FramePick.isSteady(frame) -> Step.SHAKY
        base == null && nowMs < settleUntilMs -> Step.SETTLING
        base == null -> Step.SET_BASE
        isTurned(base, frame) -> Step.TURNED
        !canNotify(lastSentAtMs, nowMs) -> Step.TOO_SOON
        else -> Step.COMPARE
    }

    fun isChanged(similarity: Float, threshold: Float = SIMILARITY_THRESHOLD): Boolean = similarity < threshold

    /** 절전 모드처럼 최근 사진이 없거나 오래됐으면 새 사진을 요청해야 한다. */
    fun needsFrameRequest(latest: CameraFrame?, nowMs: Long): Boolean =
        latest == null || nowMs - latest.timestampMs > LatestFrameProvider.FRESH_MAX_AGE_MS
}

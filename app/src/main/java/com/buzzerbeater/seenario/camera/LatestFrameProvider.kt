package com.buzzerbeater.seenario.camera

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 화면 밖(에이전트 요청 등)에서 가장 최근 카메라 프레임을 필요할 때 꺼내 쓰는 통로.
 * 앱이 만들어 [CameraStreamScreen]의 `latestFrames`로 넘기면, 카메라가 새 프레임을 만들 때마다 채워진다.
 *
 * - 메모리에 1장만 들고 있고 디스크에 저장하지 않는다(사진 비저장 원칙).
 * - 카메라 화면이 사라지면 비운다.
 * - 오래된 사진인지 판단이 필요하면 [CameraFrame.timestampMs](`SystemClock.elapsedRealtime()` 기준)를 보면 된다.
 * - 절전 모드에서는 카메라가 프레임을 미리 만들어 두지 않으므로 [fresh]로 받아야 한다.
 * - 요청에 보낼 사진은 [forRequest]로 받는다. 듣기 알림 때 [markCue]를 불러 두면 그 순간 앞뒤의 덜 흔들린 사진을 쓴다
 *   (폰을 입에 대고 말하면 말이 끝난 순간 사진이 흔들리기 때문, 규칙은 [FramePick]). 알림 순간 사진 몇 장만 잠깐 들고 있는다.
 *
 * 사용 예:
 * ```
 * val frames = LatestFrameProvider()
 * CameraStreamScreen(describer, trigger = trigger, latestFrames = frames)
 * val image = frames.fresh()?.let { Base64.encodeToString(it.jpeg, Base64.NO_WRAP) }
 * ```
 */
class LatestFrameProvider(
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val log: (String) -> Unit = { Log.d(TAG, it) },
) {
    private val frame = MutableStateFlow<CameraFrame?>(null)

    /** 새 사진 흐름(지켜보기 모드용). 카메라가 새 사진을 만들 때마다 바뀌고, 카메라 화면이 사라지면 null. */
    val frames: StateFlow<CameraFrame?> = frame.asStateFlow()

    /** 알림 순간 앞의 사진을 찾을 수 있게 최근 몇 장만 들고 있는다. */
    private val recent = ArrayDeque<CameraFrame>()

    /** 마지막 듣기 알림 시각. 요청에 쓰거나 [clearCue]하면 지운다. */
    private var cueAtMs: Long? = null

    /** 마지막으로 [markCue]한 시각(지우지 않음). 지켜보기가 "말하려고 폰을 입에 댔다 내린 것"인지 볼 때 쓴다. 없으면 null. */
    @Volatile
    var lastCueAtMs: Long? = null
        private set

    /** 알림 순간 앞뒤([FramePick.inCueWindow])의 사진. */
    private val cueFrames = mutableListOf<CameraFrame>()

    /** 카메라에 새 프레임을 1장 만들어 달라고 요청한다. 카메라 화면이 채우고, 사라지면 null로 비운다. */
    @Volatile
    internal var requester: (() -> Unit)? = null

    /** 가장 최근 프레임. 카메라가 아직 준비 전이거나 카메라 화면이 사라졌으면 null. 어느 스레드에서 불러도 된다. */
    fun latest(): CameraFrame? = frame.value

    /**
     * 최근 프레임이 [maxAgeMs] 안에 만든 것이면 바로 돌려주고(일반 모드는 1초마다 채워지므로 늘 여기),
     * 아니면 카메라에 새 프레임을 요청해 [timeoutMs]까지 기다린다(절전 모드).
     * 기다려도 오지 않으면 지금 있는 프레임(없으면 null)을 돌려준다.
     */
    suspend fun fresh(maxAgeMs: Long = FRESH_MAX_AGE_MS, timeoutMs: Long = FRESH_TIMEOUT_MS): CameraFrame? {
        val current = frame.value
        if (current != null && now() - current.timestampMs <= maxAgeMs) return current
        val request = requester ?: return current
        request()
        return withTimeoutOrNull(timeoutMs) { frame.first { it != null && it !== current } } ?: frame.value
    }

    /**
     * 듣기 알림 순간(탭·이어폰 버튼·대답 듣기)을 기록한다. 이 순간 앞뒤의 사진을 다음 [forRequest]에 먼저 쓴다.
     * 최근 사진이 없으면(절전 모드) 이때 1장 찍어 달라고 한다.
     */
    fun markCue() {
        val at = now()
        lastCueAtMs = at
        synchronized(this) {
            cueAtMs = at
            cueFrames.clear()
            recent.filterTo(cueFrames) { FramePick.inCueWindow(it, at) }
        }
        val current = frame.value
        if (current == null || at - current.timestampMs > FRESH_MAX_AGE_MS) requester?.invoke()
    }

    /** 알림 순간 사진을 버린다(길게 눌러 묘사처럼, 알림 없이 지금 풍경을 볼 때). */
    @Synchronized
    fun clearCue() {
        cueAtMs = null
        cueFrames.clear()
    }

    /**
     * 요청(묘사·질문·소리)에 보낼 사진. 알림 순간 사진 중 가장 덜 흔들린 것을 먼저 쓰고,
     * 그것이 크게 흔들렸으면 [fresh]와 비교한다([FramePick.choose]). 알림 순간 사진은 한 번 쓰면 지운다.
     */
    suspend fun forRequest(): CameraFrame? {
        val at: Long?
        val atCue: CameraFrame?
        synchronized(this) {
            at = cueAtMs?.takeIf { now() - it <= FramePick.CUE_VALID_MS }
            atCue = at?.let { FramePick.bestAtCue(cueFrames.toList(), it) }
            if (at != null) log("알림 순간 후보 ${cueFrames.size}장: " + cueFrames.joinToString { describe(it, at) })
            cueAtMs = null
            cueFrames.clear()
        }
        if (atCue != null && (atCue.motion ?: 0f) <= FramePick.BLURRY_MIN) {
            log("사진: 알림 순간 ${describe(atCue, at!!)}")
            return atCue
        }
        val later = fresh()
        val chosen = FramePick.choose(atCue, later)
        log(
            when {
                chosen == null -> "사진: 없음"
                chosen === atCue -> "사진: 알림 순간(크게 흔들림, 지금 사진도 흔들림) ${describe(chosen, at!!)}"
                atCue != null -> "사진: 알림 순간이 크게 흔들려 지금 사진 ${describe(chosen, now())}"
                else -> "사진: 지금 ${describe(chosen, now())}"
            },
        )
        return chosen
    }

    /**
     * 지켜보기 첫 장면처럼 알림 순간이 아닌 "지금" 사진이 필요할 때. 흔들리지 않은 사진([FramePick.isSteady])이 나올 때까지
     * 카메라에 사진을 요청하며 [timeoutMs]까지 기다리고, 끝내 흔들리면 그동안 가장 덜 흔들린 사진을 돌려준다.
     * 화면을 밀거나 탭해 켜는 순간에는 손이 폰에 닿아 있어 첫 사진이 흔들리기 쉽기 때문이다. 알림 순간 사진은 버린다.
     */
    suspend fun steady(timeoutMs: Long = STEADY_WAIT_MS): CameraFrame? {
        clearCue()
        val startMs = now()
        var best = fresh() ?: return null
        var waited = 0
        while (!FramePick.isSteady(best)) {
            val left = timeoutMs - (now() - startMs)
            val request = requester
            if (left <= 0 || request == null) break
            val previous = frame.value
            request()
            val next = withTimeoutOrNull(left) { frame.first { it != null && it !== previous } } ?: break
            waited++
            if ((next.motion ?: 0f) < (best.motion ?: 0f)) best = next
        }
        log("사진: 흔들리지 않은 지금 사진${if (waited > 0) "(${waited}장 더 봄)" else ""} ${describe(best, now())}")
        return best
    }

    private fun describe(f: CameraFrame, base: Long): String =
        "(${f.timestampMs - base}ms, 움직임 ${f.motion?.let { "%.2f".format(it) } ?: "모름"})"

    internal fun update(value: CameraFrame?) {
        frame.value = value
        synchronized(this) {
            if (value == null) {
                recent.clear()
                cueAtMs = null
                cueFrames.clear()
                return
            }
            recent.addLast(value)
            while (recent.size > RECENT_FRAMES) recent.removeFirst()
            val at = cueAtMs
            if (at != null && FramePick.inCueWindow(value, at)) cueFrames += value
        }
    }

    companion object {
        const val FRESH_MAX_AGE_MS = 1_500L
        const val FRESH_TIMEOUT_MS = 1_000L

        /** [steady]가 흔들리지 않은 사진을 기다리는 최대 시간. */
        const val STEADY_WAIT_MS = 1_500L

        /** 1초에 1장이므로 알림 순간 앞 1.5초를 덮기에 충분하다. */
        const val RECENT_FRAMES = 3
        private const val TAG = "SEENARIO_CAMERA"
    }
}

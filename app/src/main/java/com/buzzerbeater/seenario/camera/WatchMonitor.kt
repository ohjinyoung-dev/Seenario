package com.buzzerbeater.seenario.camera

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/**
 * 지켜보기 모드의 휴대폰 안 변화 감지.
 *
 * [LatestFrameProvider.frames]의 새 사진(일반 모드는 1초마다)을 별도 스레드에서 기준 사진과 비교해,
 * [WatchPolicy]가 보내라고 하면 [onChange](기준 사진, 지금 사진)를 부른다. 시작 뒤 5분이 지나면 [onExpired]를 부르고 스스로 멈춘다.
 *
 * - 기준 사진은 [markSent]로 바꾼다(앱이 서버로 보낸 사진). 그 전까지는 처음 들어온 흔들리지 않은 사진을 기준으로 삼는다.
 * - [onChange]를 부른 뒤에도 앱이 [markSent]하지 않으면(바빠서 안 보냄) 기준 사진은 그대로이고, 5초 뒤 다시 비교한다.
 * - [pause] 동안(앱이 듣기·생각·말하는 중)은 사진을 보지 않고 요청도 하지 않는다. 5분이 그때 지나면 [resume] 뒤에 [onExpired]를 부른다.
 * - 절전 모드처럼 최근 사진이 1.5초보다 오래됐으면 2초마다 카메라에 사진 1장을 요청한다.
 * - 폰이 움직였으면(20도 넘게 돌았거나 걷는 중) 비교하지 않는다(사람이 떠났다고 잘못 알리지 않게). 돌림과 걸음은 가르지 않는다.
 *   움직임이 멈추고 카메라 밝기·초점이 맞춰지도록 1.5초 기다린 뒤의 사진을 새 기준으로 삼고 [onMoved](그 사진)를 부른다.
 *   앱은 "폰이 움직였어요"라고 알리고 그 사진으로 지금 모습을 첫 장면처럼 알려 주면 된다.
 *   [onMoved]도 마지막 전송 뒤 5초가 지나야 부른다. 그 전에 자리 잡으면 버리지 않고 5초가 될 때까지 기다렸다가 부른다.
 *   사용자가 말한 동안([pause]~[resume] 사이에 듣기 알림 [LatestFrameProvider.markCue]가 있었음) 이미 폰이 돌아가 있었으면
 *   조용히 기준만 바꾼다(말하려고 폰을 입에 댔다가 내려놓기 때문). 앱이 알림을 읽기만 한 동안(듣기 없음) 돌린 것은 알린다
 *   (사용자는 알림이 끝나기 전에 폰을 돌리곤 한다).
 * - [comparerFactory]는 [start] 때 작업 스레드에서 부르고(모델 읽기), [stop] 때 닫는다. 만들지 못하면 로그를 남기고 [onExpired]로 끝낸다.
 * - 콜백은 [callbackContext](기본 메인 스레드)에서 부른다. 사진은 메모리에서만 다룬다.
 *
 * 사용 예:
 * ```
 * val watch = WatchMonitor.withEmbedder(context, frames, onChange = { prev, cur -> ... }, onExpired = { ... })
 * watch.start(); watch.markSent(firstFrame)
 * ```
 */
class WatchMonitor(
    private val frames: LatestFrameProvider,
    private val comparerFactory: () -> SceneComparer,
    private val onChange: (previous: CameraFrame, current: CameraFrame) -> Unit,
    private val onExpired: () -> Unit,
    private val onMoved: (current: CameraFrame) -> Unit = {},
    private val threshold: Float = WatchPolicy.SIMILARITY_THRESHOLD,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val log: (String) -> Unit = { Log.d(TAG, it) },
    private val callbackContext: CoroutineContext = Dispatchers.Main.immediate,
    /** 테스트용: 작업 스레드 대신 쓸 디스패처. null이면 지켜보기마다 스레드 1개를 만든다. */
    private val workerDispatcher: CoroutineDispatcher? = null,
    private val tickMs: Long = WatchPolicy.POWER_SAVE_REQUEST_MS,
) {
    private val lock = Any()
    private var scope: CoroutineScope? = null
    private var running = false
    private var paused = false
    private var startedAtMs = 0L
    private var lastSentAtMs = 0L
    private var base: CameraFrame? = null

    /** 폰이 움직여 기준 사진을 버렸는지. 자리를 잡으면 새 기준을 잡고 [onMoved]로 알린다. */
    private var pendingMove = false

    /** [pendingMove]를 알리지 않고 조용히 넘길지([resume] 직후였는지). */
    private var pendingQuiet = false

    /** 이 시각까지는 새 기준 사진을 잡지 않는다(움직인 뒤 카메라가 자리 잡는 중). */
    private var settleUntilMs = 0L

    /** [resume] 뒤 첫 사진에서, 쉬는 동안 폰이 이미 움직였는지 본다. 움직였으면 그 움직임은 알리지 않는다. 쉬는 동안 듣기가 있었을 때만. */
    private var quietRebase = false

    /** 쉬기 시작한 시각. */
    private var pausedAtMs = 0L

    val isRunning: Boolean get() = synchronized(lock) { running }

    /** 지켜보기를 시작한다. 이미 하는 중이면 아무것도 하지 않는다. */
    fun start() {
        val ownDispatcher: ExecutorCoroutineDispatcher?
        val newScope: CoroutineScope
        synchronized(lock) {
            if (running) return
            running = true
            paused = false
            base = null
            pendingMove = false
            pendingQuiet = false
            settleUntilMs = 0L
            quietRebase = false
            startedAtMs = now()
            lastSentAtMs = startedAtMs
            ownDispatcher = if (workerDispatcher == null) {
                Executors.newSingleThreadExecutor { Thread(it, "SeenarioWatch") }.asCoroutineDispatcher()
            } else {
                null
            }
            newScope = CoroutineScope(SupervisorJob() + (workerDispatcher ?: ownDispatcher!!))
            scope = newScope
        }
        ownDispatcher?.let { d -> newScope.coroutineContext[Job]!!.invokeOnCompletion { d.close() } }
        log("지켜보기 시작")
        newScope.launch { run(newScope) }
    }

    /** 지켜보기를 끝낸다(그만 봐, 뒤로가기, 앱 벗어남). 비교 모델도 닫는다. 콜백은 더 부르지 않는다. */
    fun stop() {
        val old = synchronized(lock) {
            if (!running) return
            running = false
            base = null
            scope.also { scope = null }
        }
        log("지켜보기 끝")
        old?.coroutineContext?.get(Job)?.cancel()
    }

    /** 앱이 듣기·생각·말하는 동안 잠시 쉰다. */
    fun pause() = synchronized(lock) {
        if (!paused) pausedAtMs = now()
        paused = true
    }

    /** 쉬던 것을 이어서 본다. */
    fun resume() = synchronized(lock) {
        if (paused) {
            val cue = frames.lastCueAtMs
            quietRebase = cue != null && cue >= pausedAtMs - WatchPolicy.LISTEN_CUE_BEFORE_PAUSE_MS
        }
        paused = false
    }

    /** 앱이 [frame]을 서버로 보냈다. 이제 이 사진이 기준이고, 다음 전송까지 5초를 센다. */
    fun markSent(frame: CameraFrame) = synchronized(lock) {
        base = frame
        lastSentAtMs = now()
    }

    private suspend fun run(scope: CoroutineScope) {
        val comparer = try {
            comparerFactory()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("지켜보기 비교 모델을 만들지 못함: ${e.javaClass.simpleName}")
            expire(scope)
            return
        }
        try {
            coroutineScope {
                launch { frames.frames.filterNotNull().collect { onFrame(it, comparer, scope) } }
                launch {
                    while (true) {
                        onTick(scope)
                        delay(tickMs)
                    }
                }
            }
        } finally {
            comparer.close()
        }
    }

    private fun onFrame(frame: CameraFrame, comparer: SceneComparer, scope: CoroutineScope) {
        var toCompare: CameraFrame? = null
        var notify: (() -> Unit)? = null
        synchronized(lock) {
            if (!running || paused || this.scope !== scope) return
            val nowMs = now()
            val step = WatchPolicy.step(frame, base, startedAtMs, lastSentAtMs, nowMs, settleUntilMs)
            // 쉬고 난 뒤 첫 사진으로만 판단한다: 이때 이미 돌아가 있거나 걷는 중이면 쉬는 동안 움직인 것.
            // 흔들리는 사진이어도 방향 값은 정확하므로 기다리지 않는다(기다리면 그 뒤에 돌린 것까지 조용해진다).
            val quiet = quietRebase && base?.let { WatchPolicy.isTurned(it, frame) || WatchPolicy.isWalking(frame) } == true
            quietRebase = false
            when (step) {
                WatchPolicy.Step.EXPIRED -> {
                    expireLocked(scope)
                    return
                }
                WatchPolicy.Step.WALKING -> {
                    settleUntilMs = nowMs + WatchPolicy.SETTLE_MS
                    if (base == null && pendingMove) return
                    if (!pendingMove) pendingQuiet = quiet
                    pendingMove = true
                    base = null
                    log("지켜보기 폰 움직임: 걸음(${frame.steps}) → 자리 잡으면 새 기준 사진")
                    return
                }
                WatchPolicy.Step.SHAKY, WatchPolicy.Step.TOO_SOON, WatchPolicy.Step.SETTLING -> return
                WatchPolicy.Step.SET_BASE -> {
                    val moved = pendingMove
                    if (moved && !pendingQuiet && !WatchPolicy.canNotify(lastSentAtMs, nowMs)) {
                        // 보낸 지 얼마 안 됐으면 움직임 알림을 버리지 않고, 간격이 지날 때까지 기준 없이 기다린다.
                        settleUntilMs = lastSentAtMs + WatchPolicy.MIN_SEND_INTERVAL_MS
                        log("지켜보기 움직인 뒤 자리 잡음 → %.1f초 뒤 알림(보낸 지 얼마 안 됨)".format((settleUntilMs - nowMs) / 1000f))
                        return
                    }
                    base = frame
                    pendingMove = false
                    if (!moved) {
                        log("지켜보기 기준 사진 정함")
                        return
                    }
                    val tell = !pendingQuiet
                    pendingQuiet = false
                    log("지켜보기 움직인 뒤 자리 잡음 → 새 기준 사진" + if (tell) "" else "(쉬는 동안 움직여 알리지 않음)")
                    if (!tell) return
                    lastSentAtMs = nowMs
                    notify = { onMoved(frame) }
                }
                WatchPolicy.Step.TURNED -> {
                    val degrees = WatchPolicy.turnDegrees(base!!, frame) ?: 0f
                    base = null
                    pendingMove = true
                    pendingQuiet = quiet
                    settleUntilMs = nowMs + WatchPolicy.SETTLE_MS
                    log("지켜보기 폰 움직임: 회전 %.0f도(걸음 %s) → 자리 잡으면 새 기준 사진".format(degrees, frame.steps?.toString() ?: "모름"))
                    return
                }
                WatchPolicy.Step.COMPARE -> {
                    val b = base!!
                    if (frame === b || frame.timestampMs <= b.timestampMs) return
                    toCompare = b
                }
            }
        }
        notify?.let { block ->
            scope.launch(callbackContext) { block() }
            return
        }
        val previous = toCompare ?: return
        val similarity = try {
            comparer.similarity(previous, frame)
        } catch (e: Exception) {
            log("지켜보기 비교 실패: ${e.javaClass.simpleName}")
            return
        }
        val changed = WatchPolicy.isChanged(similarity, threshold)
        log(
            "지켜보기 유사도 %.3f(기준 %+.1fs, 회전 %s, 걸음 %s)%s".format(
                similarity,
                (frame.timestampMs - previous.timestampMs) / 1000f,
                WatchPolicy.turnDegrees(previous, frame)?.let { "%.0f도".format(it) } ?: "모름",
                frame.steps?.toString() ?: "모름",
                if (changed) " → 바뀜" else "",
            ),
        )
        if (!changed) return
        synchronized(lock) {
            if (!running || paused || this.scope !== scope || base !== previous) return
            lastSentAtMs = now()
        }
        scope.launch(callbackContext) { onChange(previous, frame) }
    }

    private fun onTick(scope: CoroutineScope) {
        synchronized(lock) {
            if (!running || paused || this.scope !== scope) return
            if (WatchPolicy.isExpired(startedAtMs, now())) {
                expireLocked(scope)
                return
            }
        }
        if (WatchPolicy.needsFrameRequest(frames.latest(), now())) frames.requester?.invoke()
    }

    private fun expire(scope: CoroutineScope) = synchronized(lock) { expireLocked(scope) }

    /** [lock]을 잡은 채 부른다. 멈추고, 멈춘 뒤에도 불리도록 따로 [onExpired]를 부른다. */
    private fun expireLocked(scope: CoroutineScope) {
        if (!running || this.scope !== scope) return
        running = false
        base = null
        this.scope = null
        log("지켜보기 시간 끝")
        scope.coroutineContext[Job]?.cancel()
        CoroutineScope(callbackContext).launch { onExpired() }
    }

    companion object {
        private const val TAG = "SEENARIO_CAMERA"

        /** CNN 임베딩([SceneEmbedder])으로 비교하는 지켜보기. */
        fun withEmbedder(
            context: Context,
            frames: LatestFrameProvider,
            onChange: (previous: CameraFrame, current: CameraFrame) -> Unit,
            onExpired: () -> Unit,
            onMoved: (current: CameraFrame) -> Unit = {},
        ): WatchMonitor {
            val app = context.applicationContext
            return WatchMonitor(frames, { SceneEmbedder(app) }, onChange, onExpired, onMoved)
        }
    }
}


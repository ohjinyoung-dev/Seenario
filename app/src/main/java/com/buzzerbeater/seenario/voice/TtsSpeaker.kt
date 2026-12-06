package com.buzzerbeater.seenario.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * [TextToSpeech] 래퍼. 말하기 시작/종료를 메인 스레드에서 [onSpeakingChanged]로 알린다.
 *
 * [speak]를 부르는 즉시 "말하는 중"으로 바뀐다. 그래야 음성 인식이 TTS 시작 전에
 * 재시작되어 자기 목소리를 듣는 일이 없다. 새 문장은 이전 문장을 끊고 말한다.
 *
 * TalkBack이 말하는 중이면 멈춰 달라고 요청하고, 조용해진 뒤에(최대 [MAX_TALKBACK_WAIT_MS]) 말해서
 * 두 목소리가 겹치지 않게 한다. 예: 홈 화면 날씨 위젯을 TalkBack이 길게 읽는 중에 앱을 실행한 경우.
 *
 * 말하는 도중에 TalkBack이 말을 시작하면 보통은 TalkBack을 다시 멈춘다(창 제목 등 자동으로 나오는 말).
 * 단, `yieldToTalkBack`으로 읽는 문장(사용법)은 [TalkBackPriority] 규칙에 따라 씨나리오가 멈추고 TalkBack에 양보한다.
 * 길어서 화면 글을 TalkBack으로 다시 읽을 가능성이 높기 때문이다. 멈춘 문장은 이어 읽지 않는다.
 */
class TtsSpeaker(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
) {
    private val resolver = context.applicationContext.contentResolver
    private val mainHandler = Handler(Looper.getMainLooper())
    private val talkBack: TalkBackSpeechMonitor =
        TalkBackSpeechMonitor(context.applicationContext, mainHandler, ::onTalkBackStarted)
    private val pending = ArrayDeque<String>()
    private var ready = false
    private var failed = false
    private var utteranceSeq = 0
    private var currentUtteranceId: String? = null

    /** 대기 중인 문장이 TalkBack에 양보하는 문장인지. */
    private var pendingYields = false

    /** 대기 중인 문장 / 지금 읽는 문장을 끝까지 읽었을 때 부를 함수(끊기거나 실패하면 부르지 않음). */
    private var pendingOnDone: (() -> Unit)? = null
    private var currentOnDone: (() -> Unit)? = null

    /** 지금 읽는 문장이 TalkBack에 양보하는 문장인지와 읽기 시작한 시각. */
    private var currentYields = false
    private var currentStartedAt = 0L

    /** 대기 중인 문장을 언제부터 기다렸는지. TalkBack을 무한정 기다리지 않기 위해 쓴다. */
    private var waitStartedAt = 0L
    private var interruptedTalkBack = false
    private val flushPendingRunnable = Runnable { flushPending() }

    var isSpeaking = false
        private set

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        mainHandler.post { onInit(status) }
    }

    /**
     * [text]를 읽는다. [yieldToTalkBack]이면 읽는 도중 TalkBack이 말을 시작할 때 씨나리오가 멈춘다
     * (읽기 시작 직후 [TalkBackPriority.GRACE_MS] 안은 제외).
     * [onDone]은 끝까지 읽었을 때만 메인 스레드에서 부른다. 새 문장, [stop], 에러로 끊기면 부르지 않는다.
     * TTS를 쓸 수 없어(초기화 실패) 읽지 못하면 false.
     */
    fun speak(text: String, yieldToTalkBack: Boolean = false, onDone: (() -> Unit)? = null): Boolean {
        if (failed) {
            Log.w(TAG, "TTS 사용 불가, 말하지 못함: $text")
            return false
        }
        setSpeaking(true)
        // 이전 문장은 바로 끊는다. 끊긴 문장의 종료 콜백이 상태를 바꾸지 않도록 id를 먼저 지운다.
        if (ready && currentUtteranceId != null) {
            currentUtteranceId = null
            currentOnDone = null
            tts.stop()
        }
        pending.clear()
        pending.addLast(text)
        pendingYields = yieldToTalkBack
        pendingOnDone = onDone
        waitStartedAt = SystemClock.uptimeMillis()
        interruptedTalkBack = false
        mainHandler.removeCallbacks(flushPendingRunnable)
        flushPending()
        return true
    }

    fun stop() {
        pending.clear()
        pendingOnDone = null
        mainHandler.removeCallbacks(flushPendingRunnable)
        currentUtteranceId = null
        currentOnDone = null
        if (ready) tts.stop()
        setSpeaking(false)
    }

    fun shutdown() {
        stop()
        mainHandler.removeCallbacksAndMessages(null)
        talkBack.release()
        tts.shutdown()
    }

    /** 엔진이 준비됐고 TalkBack이 조용하면(또는 너무 오래 기다렸으면) 대기 중인 문장을 말한다. */
    private fun flushPending() {
        if (!ready || pending.isEmpty()) return
        // TalkBack은 문장 사이에 잠깐 쉬므로, 조용해 보여도 줄 서 있는 말이 있을 수 있다.
        // 그래서 말하기 전에는 항상 한 번 멈춤을 요청해 줄 서 있는 말까지 버리게 한다.
        if (!interruptedTalkBack && talkBack.isEnabled) {
            Log.d(TAG, "말하기 전에 TalkBack 멈춤 요청")
            talkBack.interrupt()
            interruptedTalkBack = true
        }
        val waited = SystemClock.uptimeMillis() - waitStartedAt
        if (waited < MAX_TALKBACK_WAIT_MS && talkBack.isSpeaking(TALKBACK_QUIET_MS)) {
            mainHandler.postDelayed(flushPendingRunnable, TALKBACK_POLL_MS)
            return
        }
        if (waited >= TALKBACK_POLL_MS) Log.d(TAG, "TalkBack이 말을 마칠 때까지 ${waited}ms 기다림")
        val text = pending.removeLast()
        pending.clear()
        val onDone = pendingOnDone
        pendingOnDone = null
        speakNow(text, pendingYields, onDone)
    }

    /**
     * 씨나리오가 말하는 도중에 TalkBack이 말을 시작했을 때.
     * 사용법처럼 양보하는 문장이면 씨나리오가 멈추고(이어 읽지 않음), 아니면
     * (줄 서 있던 이전 화면의 말, 창 제목 등) TalkBack을 다시 멈춘다.
     */
    private fun onTalkBackStarted() {
        if (currentUtteranceId == null) return
        val elapsed = SystemClock.uptimeMillis() - currentStartedAt
        if (TalkBackPriority.shouldYield(currentYields, elapsed)) {
            Log.d(TAG, "사용법을 읽는 중에 TalkBack이 말을 시작함(${elapsed}ms) → 씨나리오 멈춤")
            stop()
        } else {
            Log.d(TAG, "씨나리오가 말하는 중에 TalkBack이 말을 시작함 → 멈춤 요청")
            talkBack.interrupt()
        }
    }

    private fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Log.e(TAG, "TTS 초기화 실패: $status")
            failed = true
            pending.clear()
            pendingOnDone = null
            setSpeaking(false)
            return
        }
        val langResult = tts.setLanguage(Locale.KOREAN)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.e(TAG, "한국어 TTS를 사용할 수 없음: $langResult")
        }
        tts.setOnUtteranceProgressListener(progressListener)
        ready = true
        flushPending()
    }

    private fun speakNow(text: String, yieldToTalkBack: Boolean, onDone: (() -> Unit)?) {
        val id = "seenario-${++utteranceSeq}"
        currentUtteranceId = id
        currentOnDone = onDone
        currentYields = yieldToTalkBack
        currentStartedAt = SystemClock.uptimeMillis()
        tts.setSpeechRate(speechRate())
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result != TextToSpeech.SUCCESS) {
            Log.e(TAG, "TTS speak 실패: $result")
            currentUtteranceId = null
            currentOnDone = null
            setSpeaking(false)
        }
    }

    /** [completed]는 끝까지 읽었는지(onDone). 끊기거나 에러면 false라서 [currentOnDone]을 부르지 않는다. */
    private fun onUtteranceFinished(utteranceId: String?, completed: Boolean) {
        mainHandler.post {
            if (utteranceId != null && utteranceId == currentUtteranceId) {
                val onDone = currentOnDone
                currentUtteranceId = null
                currentOnDone = null
                setSpeaking(false)
                if (completed) onDone?.invoke()
            }
        }
    }

    private fun setSpeaking(speaking: Boolean) {
        if (isSpeaking == speaking) return
        isSpeaking = speaking
        onSpeakingChanged(speaking)
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) = onUtteranceFinished(utteranceId, completed = true)

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onUtteranceFinished(utteranceId, completed = false)

        override fun onError(utteranceId: String?, errorCode: Int) = onUtteranceFinished(utteranceId, completed = false)

        override fun onStop(utteranceId: String?, interrupted: Boolean) =
            onUtteranceFinished(utteranceId, completed = false)
    }

    /**
     * 휴대폰 기본 TTS 속도에 [SPEED_UP]을 곱한 속도. 앱이 속도를 정하면 휴대폰 설정 대신 그 값을 쓰므로,
     * 휴대폰에서 직접 맞춘 속도를 덮지 않도록 그 위에 곱한다. 읽을 때마다 다시 읽어 설정 변경을 바로 따른다.
     */
    private fun speechRate(): Float =
        Settings.Secure.getInt(resolver, Settings.Secure.TTS_DEFAULT_RATE, DEFAULT_RATE) / DEFAULT_RATE.toFloat() * SPEED_UP

    private companion object {
        const val TAG = "SEENARIO_VOICE"

        /** 휴대폰 기본 속도보다 이만큼 빠르게 읽는다. 1f로 바꾸면 원래 속도. */
        const val SPEED_UP = 1.2f

        /** Settings.Secure.TTS_DEFAULT_RATE의 보통 속도(1.0배). */
        const val DEFAULT_RATE = 100

        /** TalkBack이 이만큼 조용하면 말을 마쳤다고 본다(문장 사이 쉼보다 길게). */
        const val TALKBACK_QUIET_MS = 400L
        const val TALKBACK_POLL_MS = 100L
        /** TalkBack이 계속 말해도 이만큼 기다린 뒤에는 말한다. */
        const val MAX_TALKBACK_WAIT_MS = 5_000L
    }
}

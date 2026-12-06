package com.buzzerbeater.seenario.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.buzzerbeater.seenario.agent.SoundMode
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class VoiceStatus(val label: String) {
    IDLE("대기 중"),
    LISTENING("듣는 중"),
    SPEAKING("말하는 중"),
}

data class VoiceUiState(
    val status: VoiceStatus = VoiceStatus.IDLE,
    val lastHeard: String? = null,
    val hasMicPermission: Boolean = true,
    /** false면 음성 인식을 못 쓰는 기기라서, 누르면 바로 묘사를 요청한다. */
    val speechAvailable: Boolean = true,
    /** 시작 안내를 읽기 시작했는지(프로세스당 한 번). */
    val greeted: Boolean = false,
)

/**
 * 눌러서 말하기(push-to-talk) 방식으로 음성 명령을 처리한다.
 *
 * 평소에는 듣지 않고, [onTriggerPressed]가 불릴 때만 한 번 듣는다.
 * 트리거: 화면 탭, 이어폰/헤드셋의 재생·일시정지 버튼. 볼륨 키는 볼륨 조절에 그대로 둔다.
 *
 * Activity의 onCreate에서 만들고 `lifecycle.addObserver(controller)`로 등록한 뒤,
 * Activity의 onKeyDown/onKeyUp에서 [handleKeyDown]/[handleKeyUp]을 불러 준다.
 *
 * [requestPermissions]를 넘기면 마이크 권한 요청을 직접 하지 않고 그쪽에 맡긴다
 * (카메라와 마이크 권한을 한 번에 묻기 위해). 이때는 시작할 때 자동으로 권한을 묻지 않는다.
 *
 * [startupGreeting]은 읽는 순간 TalkBack이 켜져 있는지를 받아 시작 안내 전체를 돌려준다
 * (익숙한 사용자면 짧은 안내를 고르고, 지난 모드 제안 같은 덧붙일 말을 붙인다).
 * 음성 인식을 쓰는 기기의 시작 안내에만 쓴다(말로 명령할 수 없는 기기에는 맞지 않아서).
 * 1초 안에 받지 못하면 [UsageGuide.greeting]의 처음 사용자용 안내를 읽는다.
 */
class VoiceController(
    private val activity: ComponentActivity,
    private val listener: VoiceCommandListener,
    private val requestPermissions: (() -> Unit)? = null,
    private val startupGreeting: suspend (talkBack: Boolean) -> String = { UsageGuide.greeting(it) },
) : DefaultLifecycleObserver {

    private val tts = TtsSpeaker(activity, ::onSpeakingChanged)
    private val speech = SpeechListener(activity, ::onSpeechResults, ::onNoSpeech, ::onSpeechError)

    /** 음성 인식 서비스가 없는 기기면 false. 이때는 누르면 바로 묘사를 요청한다(대체 동작). */
    private val speechAvailable = speech.isAvailable().also {
        if (!it) Log.w(TAG, "이 기기에서 음성 인식을 사용할 수 없음 → 탭하면 바로 묘사 요청")
    }

    var uiState by mutableStateOf(
        VoiceUiState(hasMicPermission = hasPermission(), speechAvailable = speechAvailable, greeted = greeted),
    )
        private set
    private var mediaSession: MediaSession? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 듣기 직전에 내는 짧은 알림음(진동과 함께). 처음 쓸 때 만든다. */
    private var cueTone: CueTone? = null
    private val listenAfterCueRunnable = Runnable { startReplyListening() }

    /** 탭(또는 이어폰 버튼) 뒤 알림을 주고 마이크를 켜기를 기다리는 중인지. */
    private var tapListenPending = false
    private val tapListenRunnable = Runnable { startTapListening() }

    /** 듣는 중에 도착해서 듣기가 끝날 때까지 미뤄 둔 대답([speakReply]). */
    private var heldReply: HeldReply? = null

    /** 지금 읽는 안내(예: 들은 명령의 대답)가 끝나면 [heldReply]를 읽을지. */
    private var releaseHeldAfterSpeaking = false

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> onPermissionResult(granted) }

    override fun onCreate(owner: LifecycleOwner) {
        // 음성 인식을 못 쓰면 마이크 권한도 필요 없다.
        if (requestPermissions == null && speechAvailable && !hasPermission()) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        startMediaSession()
    }

    override fun onResume(owner: LifecycleOwner) {
        refreshPermission()
        greetIfNeeded()
    }

    override fun onStop(owner: LifecycleOwner) {
        mainHandler.removeCallbacks(listenAfterCueRunnable)
        cancelTapListen()
        // 앱을 벗어나면 미뤄 둔 대답은 읽지 않는다(화면 글과 "다시"로는 남아 있다).
        dropHeldReply()
        speech.destroy()
        tts.stop()
        releaseMediaSession()
        updateStatus(VoiceStatus.IDLE)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        mainHandler.removeCallbacks(listenAfterCueRunnable)
        cancelTapListen()
        cueTone?.release()
        cueTone = null
        speech.destroy()
        tts.shutdown()
        releaseMediaSession()
    }

    /**
     * 화면 탭과 헤드셋 버튼이 여기로 온다. 알림(알림음 + 진동)을 주고 [CUE_TO_LISTEN_MS] 뒤에 한 번 듣는다
     * (질문 뒤 대답 듣기와 같은 방식. 알림음이 인식에 섞이지 않게 끝난 뒤 마이크를 켠다).
     * 말하는 중에 누르면 말을 바로 끊는다. 알림 뒤 듣기를 기다리는 중에 또 누르면 무시한다.
     * 음성 인식을 못 쓰는 기기에서는 대신 바로 묘사를 요청한다.
     */
    fun onTriggerPressed() {
        if (!speechAvailable) {
            Log.d(TAG, "음성 인식 미지원 → 바로 DESCRIBE")
            handleCommand(VoiceCommand.DESCRIBE)
            return
        }
        if (!hasPermission()) {
            if (requestPermissions != null) {
                requestPermissions.invoke()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            return
        }
        if (speech.isListening || tapListenPending) return
        // 질문 뒤 대답 듣기를 기다리던 중이면 그 듣기는 취소하고 탭 듣기로 바꾼다.
        mainHandler.removeCallbacks(listenAfterCueRunnable)
        // 먼저 듣기 대기로 바꿔야, 아래에서 말을 끊을 때 미뤄 둔 대답이 읽히지 않는다.
        tapListenPending = true
        // 말하는 중에 누르면 말을 끊는다.
        if (tts.isSpeaking) tts.stop()
        Log.d(TAG, "탭 → 알림 뒤 듣기")
        playCue()
        mainHandler.postDelayed(tapListenRunnable, CUE_TO_LISTEN_MS)
    }

    /**
     * 탭 알림 뒤 마이크를 켠다. 기다리는 사이 새 안내가 시작됐어도 사용자가 누른 것이므로 끊고 듣는다
     * (예: 생각하는 중에 눌렀는데 그 사이 답이 도착함).
     */
    private fun startTapListening() {
        if (!speechAvailable || !hasPermission() || speech.isListening ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) {
            tapListenPending = false
            releaseHeldReply()
            return
        }
        // 듣기 대기 표시는 말을 끊은 뒤에 내린다(끊는 순간 미뤄 둔 대답이 읽히지 않도록).
        if (tts.isSpeaking) tts.stop()
        tapListenPending = false
        Log.d(TAG, "듣기 시작")
        startListening()
    }

    private fun cancelTapListen() {
        tapListenPending = false
        mainHandler.removeCallbacks(tapListenRunnable)
    }

    private fun startListening() {
        speech.listenOnce()
        if (speech.isListening) {
            updateStatus(VoiceStatus.LISTENING)
            listener.onListeningStarted()
        }
    }

    /**
     * 안내 문장을 읽는다. 이전 문장은 끊는다. 말하는 동안 [uiState]의 상태는 SPEAKING이다.
     * [yieldToTalkBack]이면 읽는 도중 TalkBack이 말을 시작할 때 씨나리오가 멈춘다(사용법처럼 긴 글).
     * [listenAfter]면 끝까지 읽은 뒤 짧은 알림음을 내고 한 번 듣는다(에이전트가 질문하고 대답을 기다릴 때).
     * 중간에 끊기면(화면 탭, 새 안내, TalkBack에 양보, 앱 벗어남) 듣지 않는다.
     */
    fun speak(text: String, yieldToTalkBack: Boolean = false, listenAfter: Boolean = false) {
        mainHandler.removeCallbacks(listenAfterCueRunnable)
        tts.speak(text, yieldToTalkBack, onDone = if (listenAfter) ::listenForReply else null)
    }

    /**
     * 에이전트(또는 대신 묘사)의 대답을 읽는다. 사용자가 듣는 중이거나 탭 알림 뒤 듣기를 기다리는 중이면
     * 말을 끊지 않도록 바로 읽지 않고 미뤄 둔다. 미뤄 둔 대답은 듣기가 끝나면 읽는다.
     * - 아무 말이 없거나 인식에 실패하면 바로 읽는다(실패 안내가 있으면 그 뒤에).
     * - 들은 말이 휴대폰 명령이면 명령의 안내를 먼저 읽고 이어서 읽는다.
     * - 그 사이 [dropHeldReply]가 불리면 읽지 않는다(새 질문, "다시", "보내줘" 등).
     * 바로 읽기 시작했으면 true, 미뤘으면 false.
     */
    fun speakReply(text: String, yieldToTalkBack: Boolean = false, listenAfter: Boolean = false): Boolean {
        if (speech.isListening || tapListenPending) {
            Log.d(TAG, "듣는 중에 대답 도착 → 듣기가 끝난 뒤 읽음")
            heldReply = HeldReply(text, yieldToTalkBack, listenAfter)
            releaseHeldAfterSpeaking = false
            return false
        }
        speak(text, yieldToTalkBack, listenAfter)
        return true
    }

    /** 미뤄 둔 대답을 버린다. 버린 대답이 있었으면 true. */
    fun dropHeldReply(): Boolean {
        val had = heldReply != null
        if (had) Log.d(TAG, "미뤄 둔 대답 버림")
        heldReply = null
        releaseHeldAfterSpeaking = false
        return had
    }

    /**
     * 듣기가 끝난 뒤 미뤄 둔 대답을 읽는다. 다른 안내(명령의 대답, 실패 안내)를 읽는 중이면 그 안내가 끝난 뒤 읽는다.
     * 다시 듣기 시작했으면 그 듣기가 끝날 때까지 더 미룬다.
     */
    private fun releaseHeldReply() {
        val held = heldReply ?: return
        if (speech.isListening || tapListenPending) return
        if (tts.isSpeaking) {
            releaseHeldAfterSpeaking = true
            return
        }
        heldReply = null
        releaseHeldAfterSpeaking = false
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        Log.d(TAG, "미뤄 둔 대답 읽기")
        speak(held.text, held.yieldToTalkBack, held.listenAfter)
    }

    /**
     * 하던 일을 모두 멈춘다(뒤로가기). 읽던 말을 끊고, 듣기와 탭·대답 듣기 대기를 취소하고, 미뤄 둔 대답을 버린다.
     */
    fun stopAll() {
        mainHandler.removeCallbacks(listenAfterCueRunnable)
        cancelTapListen()
        dropHeldReply()
        speech.cancel()
        tts.stop()
        updateStatus(VoiceStatus.IDLE)
    }

    /**
     * [text]를 끝까지 읽은 뒤 [then]을 부른다(예: 안내를 마치고 공유 창 열기). 중간에 끊기면 부르지 않는다.
     * TTS를 쓸 수 없는 기기에서는 읽지 못하므로 바로 부른다.
     */
    fun speakThen(text: String, then: () -> Unit) {
        mainHandler.removeCallbacks(listenAfterCueRunnable)
        if (!tts.speak(text, onDone = then)) then()
    }

    /**
     * 질문을 다 읽은 뒤 대답을 듣는다. 사용자가 모르는 사이에 마이크가 켜지지 않도록 먼저 알림음을 내고,
     * 알림음이 인식에 섞이지 않게 끝난 뒤에 듣기 시작한다. 아무 말이 없으면 조용히 대기 중으로 돌아간다.
     */
    private fun listenForReply() {
        if (!canListenForReply()) return
        Log.d(TAG, "대답 기다림 → 알림음 뒤 듣기")
        playCue()
        mainHandler.postDelayed(listenAfterCueRunnable, CUE_TO_LISTEN_MS)
    }

    private fun startReplyListening() {
        if (!canListenForReply()) return
        startListening()
    }

    private fun canListenForReply(): Boolean =
        speechAvailable && hasPermission() && !speech.isListening && !tts.isSpeaking &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** 듣기 직전 알림: 짧은 알림음과 진동([VoiceCommandListener.onListenCue])을 같은 순간에 준다. */
    private fun playCue() {
        listener.onListenCue()
        try {
            val tone = cueTone ?: CueTone().also { cueTone = it }
            tone.play()
        } catch (e: RuntimeException) {
            // 알림음을 낼 수 없는 기기에서도 듣기는 한다.
            Log.w(TAG, "알림음 재생 실패", e)
        }
    }

    /** 트리거 키(헤드셋 버튼)면 소비(true)한다. 볼륨 키는 소비하지 않으므로 볼륨이 그대로 조절된다. */
    fun handleKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode !in TRIGGER_KEYS) return false
        if (event.repeatCount == 0) onTriggerPressed()
        return true
    }

    /** 짝이 되는 key up도 소비해서 시스템이나 다른 미디어 앱으로 넘어가지 않게 한다. */
    fun handleKeyUp(keyCode: Int): Boolean = keyCode in TRIGGER_KEYS

    private fun greetIfNeeded() {
        if (greeted) return
        // 음성 인식을 쓰는 기기는 마이크 권한을 받은 뒤에 안내한다.
        if (speechAvailable && !hasPermission()) return
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        greeted = true
        if (!speechAvailable) {
            tts.speak(GREETING_NO_SPEECH)
            uiState = uiState.copy(greeted = true)
            return
        }
        activity.lifecycleScope.launch {
            // 덧붙일 말을 잠깐만 기다리고, 늦으면 원래 안내만 읽는다.
            val talkBack = isTalkBackOn()
            val text = withTimeoutOrNull(GREETING_EXTRA_WAIT_MS) { startupGreeting(talkBack) }
                ?: UsageGuide.greeting(talkBack)
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                // 기다리는 사이 앱을 벗어났으면 다음에 돌아왔을 때 안내한다.
                greeted = false
                return@launch
            }
            tts.speak(text)
            uiState = uiState.copy(greeted = true)
        }
    }

    private fun onPermissionResult(granted: Boolean) {
        Log.d(TAG, "마이크 권한 결과: $granted")
        refreshPermission()
        if (granted) greetIfNeeded() else tts.speak(MSG_PERMISSION_DENIED)
    }

    private fun onSpeakingChanged(speaking: Boolean) {
        if (speaking) {
            // 듣는 중에 다른 안내가 시작돼 듣기가 끊기면, 미뤄 둔 대답은 그 안내 뒤에 읽는다.
            if (speech.isListening && heldReply != null) releaseHeldAfterSpeaking = true
            speech.cancel()
            updateStatus(VoiceStatus.SPEAKING)
        } else {
            if (!speech.isListening) updateStatus(VoiceStatus.IDLE)
            if (releaseHeldAfterSpeaking) releaseHeldReply()
        }
    }

    private fun onSpeechResults(candidates: List<String>) {
        val command = CommandParser.parse(candidates)
        val heard = candidates.firstOrNull {
            command != VoiceCommand.UNKNOWN && CommandParser.parse(it) == command
        } ?: candidates.first()
        Log.d(TAG, "heard=\"$heard\" command=$command candidates=$candidates")
        uiState = uiState.copy(lastHeard = heard)
        updateStatus(VoiceStatus.IDLE)
        listener.onVoiceInputRecognized()
        handleCommand(command, heard)
        releaseHeldReply()
    }

    private fun onNoSpeech() {
        Log.d(TAG, "아무 말 없음, 듣기 종료")
        updateStatus(VoiceStatus.IDLE)
        releaseHeldReply()
    }

    private fun onSpeechError(error: Int) {
        updateStatus(VoiceStatus.IDLE)
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            refreshPermission()
        } else {
            tts.speak(MSG_LISTEN_FAILED)
        }
        releaseHeldReply()
    }

    /** 휴대폰 명령은 바로 처리하고, 그 밖의 말([VoiceCommand.UNKNOWN])은 에이전트에 대화로 넘긴다. */
    private fun handleCommand(command: VoiceCommand, heard: String? = null) {
        when (command) {
            VoiceCommand.DESCRIBE -> listener.onDescribeRequested(heard)
            VoiceCommand.SOUND_AMBIENT -> listener.onSoundModeRequested(SoundMode.AMBIENT)
            VoiceCommand.SOUND_MUSIC -> listener.onSoundModeRequested(SoundMode.MUSIC)
            VoiceCommand.SOUND_OFF -> listener.onSoundModeRequested(SoundMode.OFF)
            VoiceCommand.SOUND_ON -> listener.onSoundOnRequested()
            VoiceCommand.EMOTIONAL_MODE -> listener.onEmotionalModeRequested()
            VoiceCommand.WATCH_MODE -> listener.onWatchModeRequested()
            VoiceCommand.WATCH_STOP -> listener.onWatchStopRequested()
            VoiceCommand.BRIEF_DESCRIBE -> listener.onDescribeWithDetailRequested(detailed = false, heard)
            VoiceCommand.DETAILED_DESCRIBE -> listener.onDescribeWithDetailRequested(detailed = true, heard)
            VoiceCommand.OPEN_SETTINGS -> listener.onOpenSettingsRequested()
            VoiceCommand.RESET -> listener.onResetRequested()
            VoiceCommand.SAVE -> tts.speak("저장 명령을 받았어요")
            VoiceCommand.REPEAT -> listener.onRepeatRequested()
            VoiceCommand.POWER_SAVE_ON -> listener.onPowerSaveRequested(true)
            VoiceCommand.POWER_SAVE_OFF -> listener.onPowerSaveRequested(false)
            VoiceCommand.FORGET_MEMORIES -> listener.onForgetMemoriesRequested()
            VoiceCommand.SHARE -> listener.onShareRequested(textOnly = false, kakao = CommandParser.isKakaoShare(heard))
            VoiceCommand.SHARE_TEXT_ONLY -> listener.onShareRequested(textOnly = true, kakao = CommandParser.isKakaoShare(heard))
            VoiceCommand.USAGE -> listener.onUsageRequested()
            VoiceCommand.USAGE_DETAILED -> listener.onDetailedUsageRequested()
            VoiceCommand.UNKNOWN -> if (!heard.isNullOrBlank()) listener.onSpeechInput(heard)
        }
    }

    /**
     * 블루투스 헤드셋 버튼은 Activity의 onKeyDown으로 오지 않을 수 있어서,
     * 앱이 화면에 있는 동안(onStart~onStop)만 미디어 세션으로도 받는다.
     */
    private fun startMediaSession() {
        if (mediaSession != null) return
        mediaSession = MediaSession(activity, "SeenarioVoice").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val event = IntentCompat.getParcelableExtra(
                        mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java,
                    ) ?: return false
                    if (event.keyCode !in TRIGGER_KEYS) {
                        if (event.action == KeyEvent.ACTION_DOWN) Log.d(TAG, "받지 않는 미디어 버튼 ${event.keyCode}")
                        return false
                    }
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        Log.d(TAG, "미디어 버튼 ${event.keyCode}")
                        onTriggerPressed()
                    }
                    return true
                }
            })
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY_PAUSE)
                    .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                    .build(),
            )
            isActive = true
        }
        MediaButtonClaim.claim()
    }

    private fun releaseMediaSession() {
        mediaSession?.run {
            isActive = false
            release()
        }
        mediaSession = null
    }

    private fun refreshPermission() {
        val granted = hasPermission()
        if (uiState.hasMicPermission != granted) uiState = uiState.copy(hasMicPermission = granted)
    }

    private fun updateStatus(status: VoiceStatus) {
        if (uiState.status != status) uiState = uiState.copy(status = status)
    }

    /** TalkBack(터치 탐색)이 지금 켜져 있는지. */
    private fun isTalkBackOn(): Boolean =
        activity.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private data class HeldReply(val text: String, val yieldToTalkBack: Boolean, val listenAfter: Boolean)

    private companion object {
        const val TAG = "SEENARIO_VOICE"
        const val MSG_PERMISSION_DENIED =
            "음성 명령을 들으려면 마이크 권한이 필요해요. 화면을 두 번 탭하면 다시 요청할게요. " +
                "계속 거부되면 설정에서 마이크 권한을 켜 주세요."
        const val GREETING_NO_SPEECH = "화면을 누르면 주변을 묘사해 드려요."
        const val MSG_LISTEN_FAILED = "잘 듣지 못했어요. 다시 눌러 말해 주세요."

        /** 알림음을 내고 듣기 시작할 때까지의 시간. 알림음 소리는 [CueTone]. */
        const val CUE_TO_LISTEN_MS = 250L

        /** 시작 안내에 덧붙일 말을 기다리는 최대 시간. */
        const val GREETING_EXTRA_WAIT_MS = 1_000L

        /**
         * 이어폰 한 번 누르기로 오는 키. 블루투스 이어폰(갤럭시 버즈 등)은 재생 상태를 보고
         * PLAY_PAUSE 대신 PLAY(일시정지 상태일 때)나 PAUSE를 보내므로 둘 다 받는다.
         */
        val TRIGGER_KEYS = setOf(
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
        )

        /** 화면 회전 등으로 Activity가 다시 만들어져도 안내 멘트는 프로세스당 한 번만. */
        var greeted = false
    }
}

package com.buzzerbeater.seenario

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.buzzerbeater.seenario.agent.AgentAction
import com.buzzerbeater.seenario.agent.MemoryStore
import com.buzzerbeater.seenario.share.Moment
import com.buzzerbeater.seenario.share.PostcardKind
import com.buzzerbeater.seenario.share.PostcardSharer
import com.buzzerbeater.seenario.share.SharePolicy
import com.buzzerbeater.seenario.agent.AgentClient
import com.buzzerbeater.seenario.agent.AgentRequest
import com.buzzerbeater.seenario.agent.AgentResponse
import com.buzzerbeater.seenario.agent.ConversationHistory
import com.buzzerbeater.seenario.agent.Detail
import com.buzzerbeater.seenario.agent.HistoryItem
import com.buzzerbeater.seenario.agent.InputType
import com.buzzerbeater.seenario.agent.SoundMode
import com.buzzerbeater.seenario.camera.CameraFrame
import com.buzzerbeater.seenario.camera.CameraStreamScreen
import com.buzzerbeater.seenario.camera.DescribeTrigger
import com.buzzerbeater.seenario.camera.LatestFrameProvider
import com.buzzerbeater.seenario.camera.SceneDescriber
import com.buzzerbeater.seenario.camera.WatchMonitor
import com.buzzerbeater.seenario.data.SupabaseProvider
import com.buzzerbeater.seenario.data.UserSettings
import com.buzzerbeater.seenario.power.PowerSavePolicy
import com.buzzerbeater.seenario.sound.DataStoreLastSoundModeStorage
import com.buzzerbeater.seenario.sound.LastSoundMode
import com.buzzerbeater.seenario.sound.MediaPlayerSoundEngine
import com.buzzerbeater.seenario.sound.SoundActionRunner
import com.buzzerbeater.seenario.sound.SoundCache
import com.buzzerbeater.seenario.sound.SoundFeedbackPolicy
import com.buzzerbeater.seenario.sound.SoundLog
import com.buzzerbeater.seenario.sound.SoundNoticeStorage
import com.buzzerbeater.seenario.sound.SoundModePolicy
import com.buzzerbeater.seenario.sound.SoundModeStore
import com.buzzerbeater.seenario.sound.SoundModeSwipe
import com.buzzerbeater.seenario.sound.SoundPlayer
import com.buzzerbeater.seenario.sound.SoundRequester
import com.buzzerbeater.seenario.voice.TalkBackSpeechMonitor
import com.buzzerbeater.seenario.voice.BackExit
import com.buzzerbeater.seenario.voice.DataStoreGuideFamiliarityStorage
import com.buzzerbeater.seenario.voice.GuideCounts
import com.buzzerbeater.seenario.voice.GuideFamiliarity
import com.buzzerbeater.seenario.voice.UsageGuide
import com.buzzerbeater.seenario.voice.VoiceCommandListener
import com.buzzerbeater.seenario.voice.VoiceController
import com.buzzerbeater.seenario.voice.VoiceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "SEENARIO"

/** 에이전트 응답의 actions 등 에이전트 관련 로그. */
private const val AGENT_TAG = "SEENARIO_AGENT"

/** 엽서 공유 로그. 사진과 글 내용은 남기지 않는다. */
private const val SHARE_TAG = "SEENARIO_SHARE"

/** 이만큼 누르고 있으면 듣지 않고 바로 묘사한다. */
private const val LONG_PRESS_DESCRIBE_MS = 1_000L

/** 길게 눌러 바로 묘사할 때 진동 길이. */
private const val LONG_PRESS_VIBRATION_MS = 150L

/** 가로로 밀어 소리 모드를 바꿀 때 진동 길이(길게 누르기보다 짧게). */
private const val SWIPE_VIBRATION_MS = 60L

/** 듣기 직전 알림(알림음과 함께)의 진동 길이(길게 누르기와 가로 밀기 사이). */
private const val LISTEN_VIBRATION_MS = 100L

/** 앱을 끌 때 진동 길이. 듣기 알림(0.1초)과 헷갈리지 않게 길게. */
private const val EXIT_VIBRATION_MS = 300L

/** TalkBack + 버튼에서 "씨나리오가 종료돼요."를 다 읽기를 기다리는 최대 시간. */
private const val EXIT_SPEECH_WAIT_MS = 2_000L

/** 손가락이 이 안에서만 움직이면 탭이나 길게 누르기로 본다(손 떨림 허용, 손끝 너비 정도). */
private val TAP_TOLERANCE = 32.dp

/** 진동 세기 최댓값(1~255). */
private const val MAX_AMPLITUDE = 255

/** 감성 모드(소리 없이 3~4문장 묘사)의 화면·TalkBack 이름. */
private const val EMOTIONAL_MODE_LABEL = "감성 모드"

/** 지켜보기 모드(장면이 달라질 때만 한 문장으로 알림)의 화면·TalkBack 이름. 가칭이라 이름은 [UsageGuide.WATCH_MODE_NAME]에서만 바꾼다. */
private const val WATCH_MODE_LABEL = "${UsageGuide.WATCH_MODE_NAME} 모드"

/** 화면 위쪽에 보여 주는 상태. 음성 상태([VoiceStatus])에 "생각하는 중"을 더했다. */
enum class SeenarioStatus(val label: String) {
    IDLE("대기 중"),
    LISTENING("듣는 중"),
    THINKING("생각하는 중"),
    SPEAKING("말하는 중"),
}

/**
 * 화면 회전 등으로 Activity(와 컨트롤러)가 다시 만들어져도 유지할 값. 프로세스가 끝나면(앱을 다시 켜면) 사라진다.
 */
private object Session {
    /** 에이전트에 같이 보내는 최근 대화 기록. "처음부터"라고 하면 지운다. */
    val history = ConversationHistory()

    /** 지금 소리 모드. 앱을 켜면 항상 기본 모드(off, 1~2문장 묘사)로 시작한다. */
    var soundMode by mutableStateOf(SoundMode.OFF)

    /**
     * 감성 모드인지(소리 모드는 off이고 3~4문장으로 감성 묘사). [soundMode]가 OFF일 때만 true다.
     * false이고 OFF면 기본 모드(심플, 1~2문장)다. 저장하지 않으므로 앱을 다시 켜면 기본 모드다.
     */
    var emotional by mutableStateOf(false)

    /**
     * 지켜보기 모드인지(소리 모드는 off, 장면이 달라질 때만 한 문장으로 알림). [soundMode]가 OFF일 때만 true이고 [emotional]과 함께 true일 수 없다.
     * 저장하지 않는다. 묘사는 기본 모드처럼 1~2문장([brief])이다.
     */
    var watching by mutableStateOf(false)

    /** 기본 모드(심플)인지. 이때만 묘사를 1~2문장(detail brief)으로 받는다. */
    val brief: Boolean get() = soundMode == SoundMode.OFF && !emotional

    /**
     * 사용자가 말로 고른 절전 모드("절전 모드 켜/꺼"). null이면 휴대폰 절전 모드를 따른다.
     * 휴대폰 절전 모드가 바뀌면 지운다. 저장하지 않으므로 앱을 다시 켜면 null이다.
     */
    var powerSaveChoice by mutableStateOf<Boolean?>(null)

    /** 사용자가 이미 말로 모드를 바꿨으면 늦게 끝난 시작 처리(DB를 off로 저장)가 덮어쓰지 않게 한다. */
    var soundModeChangedByUser = false

    /**
     * 마지막 묘사의 순간(글 + 그 묘사에 쓴 사진 1장 + 서버 사진 검사 결과). "보내줘"로 엽서를 만들 때 쓴다.
     * 메모리에만 두고 디스크에 쓰지 않는다. 새 묘사가 오면 바뀌고, 앱을 다시 켜면 사라진다.
     */
    var lastMoment: Moment? = null

    private var lastSoundMode: LastSoundMode? = null

    /** 휴대폰에 저장된 "지난 모드". 프로세스당 하나만 만든다. */
    fun lastSoundMode(context: Context): LastSoundMode =
        lastSoundMode ?: LastSoundMode(DataStoreLastSoundModeStorage(context)).also { lastSoundMode = it }

    private var guideFamiliarity: GuideFamiliarity? = null

    /** 성공한 실행 횟수. 한 실행(프로세스)에 한 번만 세므로 프로세스당 하나만 만든다. */
    fun guideFamiliarity(context: Context): GuideFamiliarity =
        guideFamiliarity ?: GuideFamiliarity(DataStoreGuideFamiliarityStorage(context)).also { guideFamiliarity = it }
}

/**
 * 음성 모듈(voice/), 에이전트(agent/), 카메라 모듈(camera/)을 잇는다.
 *
 * 흐름: 화면 탭 → 듣기 → 휴대폰 명령(다시, 설정, 처음부터, 소리 모드)이면 바로 처리,
 * 아니면 에이전트에 대화(speech)로 보낸다. "묘사해줘"(또는 화면 1초 길게 누르기)는 describe로 보낸다.
 * → 생각하는 중 → 응답의 speech는 TTS로, display는 아래쪽에 표시 → 대기 중.
 * describe가 에러로 실패하면 남은 시간 안에서 기존 describe-scene 묘사([DescribeTrigger.request])로 대신한다(20초 초과면 바로 실패 안내).
 *
 * 카메라·마이크 권한도 여기서 한 번에 요청한다. Activity의 onCreate에서 만든다.
 */
class SeenarioController(
    private val activity: ComponentActivity,
) : VoiceCommandListener, DefaultLifecycleObserver {

    private val lastSoundMode = Session.lastSoundMode(activity.applicationContext)

    private val powerManager = activity.getSystemService(PowerManager::class.java)

    private val familiarity = Session.guideFamiliarity(activity.applicationContext)

    /** 켤 때 읽은 성공한 실행 횟수. 읽기 전이면 null(처음 사용자로 본다). */
    private var guideCounts by mutableStateOf<GuideCounts?>(null)

    /** 지금 TalkBack 상태에서 조작에 익숙한 사용자인지. 시작 안내와 힌트 글을 줄인다. */
    val guideFamiliar: Boolean
        get() = guideCounts?.let { GuideFamiliarity.isFamiliar(it, talkBackOn) } == true

    init {
        // 힌트 글도 켤 때 횟수로 고르므로 시작 안내를 기다리지 않고 미리 읽는다.
        activity.lifecycleScope.launch { guideCounts = familiarity.load() }
    }

    /**
     * 익숙한 사용자면 짧은 시작 안내를 고른다.
     * 끝에 지난 모드가 환경음/배경음이면 다시 켜는 방법을 한 줄 붙인다.
     * 휴대폰이 절전 모드면 절전 모드로 시작한다는 줄도 붙인다.
     */
    val voice = VoiceController(
        activity,
        this,
        requestPermissions = ::requestPermissions,
        startupGreeting = { talkBack ->
            val counts = familiarity.load().also { guideCounts = it }
            val greeting = UsageGuide.greeting(talkBack, familiar = GuideFamiliarity.isFamiliar(counts, talkBack))
            PowerSavePolicy.startupGreeting(
                SoundModePolicy.startupGreeting(greeting, lastSoundMode.get()),
                systemPowerSave = powerManager?.isPowerSaveMode == true,
            )
        },
    )
    val trigger = DescribeTrigger()
    val describer = SceneDescriber(SupabaseProvider.client, brief = { Session.brief })

    /** 카메라 화면이 채우는 최신 프레임. 에이전트 요청에 사진으로 넣는다. */
    val frames = LatestFrameProvider()
    private val agent = AgentClient.create(SupabaseProvider.client)
    private val soundModeStore = SoundModeStore(SupabaseProvider.client)
    private val memoryStore = MemoryStore(SupabaseProvider.client)
    private val postcards = PostcardSharer(activity.applicationContext)

    /** 에이전트 응답의 play_sound / stop_sound를 실행한다. */
    private val player = SoundPlayer(
        scope = activity.lifecycleScope,
        source = SoundCache(activity.applicationContext),
        engineFactory = ::MediaPlayerSoundEngine,
        onStarted = { onSoundStarted() },
    )
    private val soundNotice = SoundNoticeStorage(activity.applicationContext)

    /** 소리 모드를 켤 때 보내는 조용한 소리 요청(input_type "sound"). */
    private val soundRequester = SoundRequester(agent)
    private var soundRequestJob: Job? = null

    /** 응답의 소리 지시를 최신 요청 우선 규칙([com.buzzerbeater.seenario.sound.SoundRequestOrder])으로 실행한다. */
    private val soundActions = SoundActionRunner(player)

    /** 처음 소리를 틀 때 하는 안전 안내를 이미 했는지. 저장소에서 읽기 전에는 false. */
    private var soundNoticeDone = false

    /**
     * 듣는 중·생각하는 중이 된 횟수. 소리 요청을 보낸 뒤로 대화가 있었는지 볼 때 쓴다
     * (그랬다면 소리를 못 고른 안내를 하지 않는다).
     */
    private var conversationCount = 0

    /** TalkBack이 말하는 중인지(API 30 이상에서만 알 수 있다). 소리를 낮출 때 쓴다. */
    private var talkBackSpeaking by mutableStateOf(false)
    private val talkBackMonitor = TalkBackSpeechMonitor(
        activity.applicationContext,
        Handler(Looper.getMainLooper()),
        onStartedSpeaking = { talkBackSpeaking = true },
        onStoppedSpeaking = { talkBackSpeaking = false },
    )

    /** 에이전트(또는 대신하는 describe-scene) 응답을 기다리는 중. */
    var thinking by mutableStateOf(false)
        private set

    /** 휴대폰 절전 모드가 켜져 있는지. 화면에 있는 동안 [powerSaveReceiver]로 따라간다. */
    private var systemPowerSave by mutableStateOf(powerManager?.isPowerSaveMode == true)

    /** 지금 절전 모드인지. 미리보기를 끄고(검은 화면, 밝기 최소) 사진은 요청할 때만 만든다. */
    val powerSave: Boolean get() = PowerSavePolicy.isOn(Session.powerSaveChoice, systemPowerSave)

    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onSystemPowerSaveChanged()
    }

    /** 지금 소리 모드. 화면 위쪽에 보여 준다. */
    val soundMode: SoundMode get() = Session.soundMode

    /** 지금 감성 모드인지. 화면 위쪽에 보여 준다. */
    val emotional: Boolean get() = Session.emotional

    /** 지켜보기 모드인지. 상태 패널에 "지켜보기 모드"로 보여 준다. */
    val watching: Boolean get() = Session.watching

    private val accessibilityManager = activity.getSystemService(AccessibilityManager::class.java)

    /**
     * TalkBack(터치 탐색)이 켜져 있는지. 화면에 있는 동안(onStart~onStop) [touchExplorationListener]로 따라간다.
     * 화면 아래쪽 안내와 사용법 글을 TalkBack 조작(두 번 탭, 두 손가락 밀기)에 맞게 바꿀 때 쓴다.
     */
    var talkBackOn by mutableStateOf(accessibilityManager?.isTouchExplorationEnabled == true)
        private set

    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
        Log.d(TAG, "TalkBack ${if (enabled) "켜짐" else "꺼짐"}")
        talkBackOn = enabled
    }

    /** 아래쪽에 띄운 결과 글. */
    private var shownText by mutableStateOf<String?>(null)

    /** 아래쪽에 사용법을 띄운 상태인지. 이때는 TalkBack 여부가 바뀌면 글도 바로 바뀐다. */
    private var showingUsage by mutableStateOf(false)

    /** 아래쪽에 보여 줄 텍스트. null이면 사용 안내를 보여 준다. */
    val resultText: String?
        get() = if (showingUsage) UsageGuide.display(talkBackOn, voice.uiState.speechAvailable) else shownText

    /** [resultText]를 TTS가 읽었는지. 읽었다면 TalkBack이 또 읽지 않도록 liveRegion을 끈다. */
    var resultNarrated by mutableStateOf(false)
        private set

    /** 아직 허용되지 않은 권한. 카메라 권한이 있어야 미리보기를 띄운다. */
    var missingPermissions by mutableStateOf(findMissingPermissions())
        private set

    val status: SeenarioStatus
        get() = when {
            voice.uiState.status == VoiceStatus.LISTENING -> SeenarioStatus.LISTENING
            thinking -> SeenarioStatus.THINKING
            voice.uiState.status == VoiceStatus.SPEAKING -> SeenarioStatus.SPEAKING
            else -> SeenarioStatus.IDLE
        }

    /** "다시"라고 하면 읽어 줄 마지막 답변. */
    private var lastAnswer: String? = null

    /**
     * 듣기를 시작한 순간의 마지막 묘사. "보내줘"는 이 순간을 보낸다.
     * 누르고 말하는 사이에 새 묘사가 도착해도 사용자가 누를 때 들은 묘사가 나가게 하기 위해서다.
     */
    private var momentAtListen: Moment? = null

    /**
     * 공유 안내를 읽고 공유 창을 열 때까지 true. 이 사이에 도착한 응답은 TTS로 읽지 않는다
     * (안내가 끊기면 공유 창이 열리지 않으므로). 화면 글과 대화 기록에는 그대로 남긴다.
     */
    private var sharePending = false

    /** 공유 요청 번호. 이전 공유의 정리가 새 공유의 [sharePending]을 풀지 않게 한다. */
    private var shareSeq = 0

    /** describe-scene으로 대신 묘사하는 중이면 그 요청의 입력(대화 기록용). */
    private var fallbackInput: String? = null

    /** 지금 생각하는 중인 에이전트 요청. 생각하는 중에 새 말이 오면 취소한다. */
    private var agentJob: Job? = null

    /** 생각하는 중인 요청의 사용자 말. 새 말로 취소되면 대화 기록에 넣는다. */
    private var pendingInput: String? = null
    private var fallbackWatchdog: Job? = null

    /** 뒤로가기로 끄는 규칙(TalkBack + 버튼은 한 번, 그 밖은 3초 안에 두 번). */
    private val backExit = BackExit()

    /**
     * 지켜보기 모드의 휴대폰 안 장면 변화 감지(camera/, 팀원 담당). 바뀐 것 같으면 [onWatchChange],
     * 폰을 돌리거나 옮긴 뒤 자리를 잡으면 [onWatchMoved], 5분이 지나면 [onWatchExpired]를 메인 스레드에서 부른다.
     */
    private val watchMonitor = WatchMonitor.withEmbedder(
        activity,
        frames,
        onChange = { previous, current -> onWatchChange(previous, current) },
        onExpired = { onWatchExpired() },
        onMoved = { current -> onWatchMoved(current) },
    )

    /** 진행 중인 지켜보기 요청(첫 장면 또는 변화 확인). 한 번에 하나만 보낸다. */
    private var watchJob: Job? = null

    /** 끄는 중이면 true. 이때 오는 뒤로가기는 무시한다. */
    private var exiting = false

    /** 끄기를 마쳤으면(finish 요청) true. onDestroy에서 프로세스까지 끝낸다. */
    private var exitFinished = false
    private var requestingPermissions = false
    private var permanentlyDenied = false

    /**
     * 앱을 켜고 씨나리오가 시작 안내(권한 안내 → 시작 인사)를 읽는 동안 true.
     * 이때는 화면의 접근성 정보를 숨겨서 TalkBack이 화면 버튼을 같이 읽지 않게 한다.
     * 이전 화면에서 TalkBack이 읽던 말(예: 홈 화면 날씨 위젯)은 TtsSpeaker가 멈춤을 요청해서 끊는다.
     */
    var startupQuiet by mutableStateOf(!startupQuietDone)
        private set

    /** 시작할 때 권한이 거부되어 시작 인사 대신 거부 안내를 읽었는지. */
    private var startupDenied by mutableStateOf(false)

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
        ::onPermissionResult,
    )

    init {
        // VoiceController를 먼저 등록해서 onResume 순서가 음성 → 화면 조립이 되게 한다.
        activity.lifecycle.addObserver(voice)
        activity.lifecycle.addObserver(this)
        if (startupQuiet) quietTalkBackDuringStartup()
        activity.lifecycleScope.launch { soundNoticeDone = soundNoticeDone || soundNotice.isDone() }
        duckWhileSpeaking()
        dimWhilePowerSave()
        countConversations()
        activity.onBackPressedDispatcher.addCallback(activity) { onBackPressed() }
        // 지난번에 공유한 엽서 파일은 앱을 켤 때 지운다(받는 앱이 다 읽었을 시간이 지났으므로).
        activity.lifecycleScope.launch { postcards.clear() }
    }

    /** 듣는 중이나 생각하는 중이 될 때마다 [conversationCount]를 올린다. */
    private fun countConversations() {
        activity.lifecycleScope.launch {
            snapshotFlow { status }.distinctUntilChanged().collect {
                if (it == SeenarioStatus.LISTENING || it == SeenarioStatus.THINKING) {
                    conversationCount++
                    // 탭·이어폰 버튼·말로 다른 일을 시작하면 뒤로가기 두 번째를 기다리지 않는다.
                    backExit.reset()
                }
                // 지켜보기: 듣기·생각·말하는 동안은 변화를 보지 않고, 대기 중이 되면 이어서 본다.
                if (Session.watching) {
                    if (it == SeenarioStatus.IDLE) watchMonitor.resume() else watchMonitor.pause()
                }
                // 사용자가 말하기 시작하면 늦게 올 변화 알림은 의미가 없으므로 보내던 요청을 버린다.
                if (it == SeenarioStatus.LISTENING) cancelWatchRequest("듣기 시작")
            }
        }
    }

    fun handleKeyDown(keyCode: Int, event: KeyEvent): Boolean = voice.handleKeyDown(keyCode, event)

    fun handleKeyUp(keyCode: Int): Boolean = voice.handleKeyUp(keyCode)

    override fun onResume(owner: LifecycleOwner) {
        refreshPermissions()
        if (!startupPermissionAsked) {
            startupPermissionAsked = true
            requestPermissions()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        ContextCompat.registerReceiver(
            activity,
            powerSaveReceiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // 화면 밖에 있는 동안 휴대폰 절전 모드가 바뀌었을 수 있다.
        onSystemPowerSaveChanged()
        accessibilityManager?.let {
            it.addTouchExplorationStateChangeListener(touchExplorationListener)
            // 화면 밖에 있는 동안 TalkBack을 켜거나 껐을 수 있다.
            talkBackOn = it.isTouchExplorationEnabled
        }
    }

    /** 앱이 화면에서 사라지면 소리를 바로 멈춘다. 돌아와도 다시 틀지 않고 다음 play_sound를 기다린다. */
    override fun onStop(owner: LifecycleOwner) {
        activity.unregisterReceiver(powerSaveReceiver)
        accessibilityManager?.removeTouchExplorationStateChangeListener(touchExplorationListener)
        cancelSoundRequest("앱이 화면에서 사라짐")
        player.stop(fade = false, reason = "앱이 화면에서 사라짐")
        // 지켜보기는 앱을 벗어나면 끝내고 기본 모드로 돌아간다(돌아와도 다시 켜지 않음). 화면에 없으니 말하지 않는다.
        endWatch("앱이 화면에서 사라짐", notice = null)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        stopWatch("화면 없어짐")
        player.release()
        talkBackMonitor.release()
        if (exitFinished) {
            // 시작 안내·기본 모드 시작 같은 규칙은 "프로세스가 새로 뜨면 앱을 다시 켠 것"으로 본다.
            // 뒤로가기로 끈 뒤 다시 켰을 때 처음 켠 것처럼 시작하도록, 다른 onDestroy가 끝난 뒤 프로세스를 끝낸다.
            Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
        }
    }

    /**
     * 뒤로가기(버튼, 제스처, TalkBack 제스처 모두 여기로 온다). 하던 일(말하기, 듣기, 생각하기)을 모두 멈춘다.
     * - TalkBack + 버튼 내비게이션: 진동 + "씨나리오가 종료돼요."를 읽고 끈다.
     * - 그 밖: 첫 번째는 "한 번 더 누르면 씨나리오가 종료돼요.", [BackExit.WINDOW_MS] 안에 두 번째면 진동 후 바로 끈다.
     *   잘못 눌렀으면 "다시"(말하던 답), 다시 탭(듣기), 다시 요청(생각하던 묘사·질문)으로 이어 가면 된다.
     * 배경음·환경음은 하던 일로 보지 않아 첫 번째에서는 그대로 두고, 끌 때 멈춘다.
     */
    private fun onBackPressed() {
        if (exiting) return
        val singlePress = BackExit.singlePress(talkBackOn, navigationMode())
        val action = backExit.onBack(SystemClock.elapsedRealtime(), singlePress)
        Log.d(TAG, "뒤로가기 → $action (TalkBack ${if (talkBackOn) "켜짐" else "꺼짐"}, 한 번에 끄기=$singlePress)")
        voice.stopAll()
        cancelThinking()
        // 지켜보기도 하던 일로 보고 끝낸다(기본 모드로). 안내는 아래 경고와 한 번에 읽는다.
        val wasWatching = endWatch("뒤로가기", notice = null)
        when (action) {
            BackExit.Action.WARN -> show(if (wasWatching) "$MSG_WATCH_END_SHORT ${BackExit.MSG_WARN}" else BackExit.MSG_WARN)
            BackExit.Action.EXIT -> exitApp(announce = singlePress)
        }
    }

    /** 휴대폰의 내비게이션 방식(0: 버튼 3개, 1: 버튼 2개, 2: 제스처). 읽지 못하면 null. */
    private fun navigationMode(): Int? =
        Settings.Secure.getInt(activity.contentResolver, NAVIGATION_MODE_SETTING, -1).takeIf { it >= 0 }

    /** 진동하고 끈다. [announce]면 "씨나리오가 종료돼요."를 다 읽은 뒤(최대 [EXIT_SPEECH_WAIT_MS]) 끈다. */
    private fun exitApp(announce: Boolean) {
        exiting = true
        vibrate(EXIT_VIBRATION_MS)
        cancelSoundRequest("앱 종료")
        player.stop(fade = false, reason = "앱 종료")
        if (!announce) {
            finishApp()
            return
        }
        voice.speakThen(BackExit.MSG_EXIT) { finishApp() }
        activity.lifecycleScope.launch {
            delay(EXIT_SPEECH_WAIT_MS)
            finishApp()
        }
    }

    private fun finishApp() {
        if (exitFinished) return
        exitFinished = true
        Log.d(TAG, "앱 종료")
        activity.finishAndRemoveTask()
    }

    /**
     * 씨나리오 TTS나 TalkBack이 말하는 동안 소리를 원래 볼륨의 30%로 낮추고, 끝나면 되돌린다.
     * 문장 사이의 짧은 쉼에 볼륨이 오르내리지 않도록 조용해진 뒤 [UNDUCK_DELAY_MS] 기다렸다가 되돌린다.
     */
    private fun duckWhileSpeaking() {
        activity.lifecycleScope.launch {
            snapshotFlow { voice.uiState.status == VoiceStatus.SPEAKING || talkBackSpeaking }
                .distinctUntilChanged()
                .collectLatest { speaking ->
                    if (!speaking) delay(UNDUCK_DELAY_MS)
                    player.setDucking(speaking)
                }
        }
    }

    /** "절전 모드 켜/꺼". 휴대폰 절전 모드보다 사용자 선택을 따른다(휴대폰 절전 모드가 다시 바뀔 때까지). */
    override fun onPowerSaveRequested(on: Boolean) {
        val wasOn = powerSave
        Session.powerSaveChoice = on
        Log.d(TAG, "절전 모드 ${if (on) "켜기" else "끄기"} (사용자)")
        voice.speak(PowerSavePolicy.userNotice(wasOn, on))
    }

    /** 휴대폰 절전 모드가 바뀌면 사용자 선택을 지우고 휴대폰을 따른다. 상태가 바뀌었을 때만 알린다. */
    private fun onSystemPowerSaveChanged() {
        val now = powerManager?.isPowerSaveMode == true
        if (now == systemPowerSave) return
        val wasOn = powerSave
        systemPowerSave = now
        Session.powerSaveChoice = null
        Log.d(TAG, "휴대폰 절전 모드 ${if (now) "켜짐" else "꺼짐"}")
        PowerSavePolicy.systemChangeNotice(wasOn, now)?.let { voice.speak(it) }
    }

    /** 절전 모드에서는 이 화면의 밝기를 최소로 낮추고, 끄면 시스템 밝기로 되돌린다. */
    private fun dimWhilePowerSave() {
        activity.lifecycleScope.launch {
            snapshotFlow { powerSave }.distinctUntilChanged().collect { on ->
                val window = activity.window
                window.attributes = window.attributes.apply {
                    screenBrightness = if (on) MIN_BRIGHTNESS else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
                Log.d(TAG, if (on) "절전 모드 켜짐: 밝기 최소, 미리보기 끔" else "절전 모드 꺼짐: 밝기 되돌림, 미리보기 켬")
            }
        }
    }

    /**
     * 화면을 길게 눌렀을 때(TalkBack에서는 두 번 탭하고 누르고 있기). 진동으로 알리고 바로 묘사한다.
     * 터치 피드백 진동은 시스템 '터치 시 진동' 설정이 꺼져 있으면 무시되므로,
     * 진동 용도를 접근성으로 지정해서 울린다.
     */
    fun onLongPressDescribe() {
        vibrate(LONG_PRESS_VIBRATION_MS)
        // 말하지 않으니 폰을 앞으로 든 지금 사진을 쓴다(예전 알림 순간 사진은 버림).
        frames.clearCue()
        recordGuideSuccess()
        onDescribeRequested()
    }

    /** 말을 알아들었으면(명령이든 질문이든) 성공한 실행으로 센다. */
    override fun onVoiceInputRecognized() = recordGuideSuccess()

    /**
     * 성공한 실행으로 센다(한 실행에 한 번만, 지금 TalkBack 상태로). 화면 밀기는 세지 않는다.
     * 이번 실행의 안내는 켤 때 횟수로 정하므로, 세기 전에 그 횟수를 읽어 둔다.
     */
    private fun recordGuideSuccess() {
        val talkBack = talkBackOn
        activity.lifecycleScope.launch {
            guideCounts = familiarity.load()
            if (familiarity.recordSuccess(talkBack)) {
                Log.d(TAG, "성공한 실행 기록 (TalkBack ${if (talkBack) "켜짐" else "꺼짐"}, 켤 때 ${guideCounts?.of(talkBack)}번)")
            }
        }
    }

    /**
     * 화면을 가로로 밀었을 때(방향 상관없음). 짧게 진동하고 다음 모드로 바꾼다(기본 → 감성 → 지켜보기 → 환경음 → 배경음 → 기본).
     * 말로 바꿀 때와 같은 [changeSoundMode]를 쓰되, 빠르게 여러 번 넘길 때 요청이 쌓이지 않도록
     * 소리 요청은 마지막 스와이프 뒤 [SoundModeSwipe.REQUEST_DELAY_MS]가 지나면 한 번만 보낸다.
     * 듣는 중에는 모드 안내가 마이크에 섞이므로 무시한다.
     */
    fun onSwipeSoundMode() {
        if (voice.uiState.status == VoiceStatus.LISTENING) {
            Log.d(TAG, "스와이프 무시: 듣는 중")
            return
        }
        backExit.reset()
        vibrate(SWIPE_VIBRATION_MS)
        val next = SoundModeSwipe.next(SoundModeSwipe.Mode(Session.soundMode, Session.emotional, Session.watching))
        val extra = when {
            next.emotional -> " (감성)"
            next.watching -> " (지켜보기)"
            else -> ""
        }
        Log.d(TAG, "스와이프 → ${next.soundMode.wire}$extra")
        changeSoundMode(
            next.soundMode,
            emotional = next.emotional,
            watching = next.watching,
            soundRequestDelayMs = SoundModeSwipe.REQUEST_DELAY_MS,
        )
    }

    /**
     * 화면을 세로로 밀었을 때(방향 상관없음, TalkBack에서는 두 손가락). 짧게 진동하고 사용법을 읽는다.
     * 듣는 중에는 안내가 마이크에 섞이므로 무시한다.
     */
    fun onSwipeUsage() {
        if (voice.uiState.status == VoiceStatus.LISTENING) {
            Log.d(TAG, "세로 스와이프 무시: 듣는 중")
            return
        }
        backExit.reset()
        vibrate(SWIPE_VIBRATION_MS)
        onUsageRequested()
    }

    /**
     * "사용법" / 세로 스와이프. 지금 TalkBack 여부에 맞는 사용법을 읽고 아래쪽에 글로 띄운다.
     * 묘사 답변이 아니므로 "다시"로 다시 읽을 마지막 답변([lastAnswer])은 바꾸지 않는다.
     */
    override fun onUsageRequested() {
        val speechAvailable = voice.uiState.speechAvailable
        Log.d(TAG, "사용법 (TalkBack ${if (talkBackOn) "켜짐" else "꺼짐"})")
        // 사용법은 길어서 화면 글을 TalkBack으로 다시 읽을 수 있으므로, 읽는 도중 TalkBack이 말하면 씨나리오가 멈춘다.
        show(
            UsageGuide.display(talkBackOn, speechAvailable),
            UsageGuide.speech(talkBackOn, speechAvailable),
            yieldToTalkBack = true,
        )
        showingUsage = true
    }

    /** "자세한 사용법". 심화 내용을 읽고, 화면에는 사용법과 같은 글(사용법 + 자세한 사용법)을 띄운다. */
    override fun onDetailedUsageRequested() {
        Log.d(TAG, "자세한 사용법")
        show(
            UsageGuide.display(talkBackOn, voice.uiState.speechAvailable),
            UsageGuide.detailedSpeech(talkBackOn),
            yieldToTalkBack = true,
        )
        showingUsage = true
    }

    private fun vibrate(durationMs: Long) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            activity.getSystemService(Vibrator::class.java)
        }
        if (vibrator?.hasVibrator() != true) return
        // 세기를 조절할 수 있는 기기면 최대 세기로, 아니면 기본 세기로 울린다.
        val amplitude = if (vibrator.hasAmplitudeControl()) MAX_AMPLITUDE else VibrationEffect.DEFAULT_AMPLITUDE
        val effect = VibrationEffect.createOneShot(durationMs, amplitude)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ACCESSIBILITY))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(
                effect,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).build(),
            )
        }
    }

    override fun onDescribeRequested(heard: String?) {
        askAgent(InputType.DESCRIBE, heard ?: DESCRIBE_INPUT)
    }

    override fun onSpeechInput(text: String) {
        askAgent(InputType.SPEECH, text)
    }

    override fun onRepeatRequested() {
        // 말하는 사이 도착한 대답이 있으면 그 대답이 마지막 답변이므로 한 번만 읽는다.
        voice.dropHeldReply()
        val last = lastAnswer
        when {
            last == null -> voice.speak(MSG_NOTHING_TO_REPEAT)
            thinking -> voice.speak(last)
            else -> show(last)
        }
    }

    override fun onResetRequested() {
        Session.history.clear()
        Log.d(AGENT_TAG, "대화 기록 초기화")
        voice.speak(MSG_RESET)
    }

    /**
     * "기억 지워줘": 다녀간 곳과 들려준 이야기 기억을 바로 모두 지운다(다시 묻지 않음).
     * 대화 기록과 "다시"의 대상은 그대로 둔다.
     */
    /**
     * "보내줘" / "글만 보내줘": 마지막 묘사의 순간을 엽서로 공유한다. 규칙은 [SharePolicy].
     * 안내를 다 읽은 뒤 공유 창을 연다(공유 창이나 받는 앱이 앱을 가리면 읽던 안내가 끊기므로).
     * 생각하는 중이어도 이미 받은 마지막 묘사는 보낼 수 있다.
     */
    override fun onListeningStarted() {
        momentAtListen = Session.lastMoment
    }

    /**
     * 듣기 직전 알림(화면 탭, 이어폰 버튼, 질문 뒤 대답 듣기). 알림음과 같은 순간에 진동한다.
     * 시작 안내의 "알림이 오면"이 이 알림음과 진동이다.
     */
    override fun onListenCue() {
        vibrate(LISTEN_VIBRATION_MS)
        // 이 순간은 보통 폰이 아직 풍경을 향해 있다(말할 때 마이크를 입에 대면 흔들리므로). 이때 사진을 요청에 먼저 쓴다.
        frames.markCue()
    }

    override fun onShareRequested(textOnly: Boolean, kakao: Boolean) {
        // 공유 안내 중에 도착한 응답처럼, 말하는 사이 도착한 대답도 읽지 않는다(화면 글과 "다시"로 들을 수 있다).
        voice.dropHeldReply()
        // 듣기를 시작한 순간의 묘사를 보낸다(그 사이 도착한 새 묘사가 아니라).
        val moment = momentAtListen
        val outcome = SharePolicy.decide(moment, textOnly, kakao)
        Log.d(
            SHARE_TAG,
            "share textOnly=$textOnly kakao=$kakao → ${outcome.send ?: "보내지 않음"} (photo_ok=${moment?.photoOk}, issue=${moment?.photoIssue}, " +
                "latest=${moment === Session.lastMoment})",
        )
        val kind = outcome.send
        if (kind == null || moment == null) {
            voice.speak(outcome.message)
            return
        }
        val photo = if (kind == PostcardKind.PHOTO) moment.jpeg else null
        val seq = ++shareSeq
        sharePending = true
        var opening = false
        voice.speakThen(outcome.message) {
            opening = true
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                endSharePending(seq)
                return@speakThen
            }
            activity.lifecycleScope.launch {
                try {
                    when (postcards.share(activity, moment.text, photo, kakao)) {
                        PostcardSharer.Result.OPENED -> Unit
                        PostcardSharer.Result.FAILED -> voice.speak(SharePolicy.MSG_FAILED)
                        // 카카오톡이 없으면 알리고 공유 창을 연다. 안내가 끊기면(탭 등) 열지 않는다.
                        PostcardSharer.Result.KAKAO_UNAVAILABLE -> voice.speakThen(SharePolicy.MSG_KAKAO_UNAVAILABLE) {
                            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@speakThen
                            activity.lifecycleScope.launch {
                                if (postcards.share(activity, moment.text, photo) != PostcardSharer.Result.OPENED) {
                                    voice.speak(SharePolicy.MSG_FAILED)
                                }
                            }
                        }
                    }
                } finally {
                    endSharePending(seq)
                }
            }
        }
        // 안내가 끝까지 읽히지 않고 끊기면(화면 탭, 새 안내, 앱 벗어남) 공유 창을 열지 않으므로 바로 푼다.
        activity.lifecycleScope.launch {
            withTimeoutOrNull(SPEECH_WAIT_MS) {
                snapshotFlow { voice.uiState.status }.first { it != VoiceStatus.SPEAKING }
            }
            if (!opening) endSharePending(seq)
        }
    }

    private fun endSharePending(seq: Int) {
        if (seq == shareSeq) sharePending = false
    }

    override fun onForgetMemoriesRequested() {
        activity.lifecycleScope.launch {
            val message = try {
                memoryStore.clearAll()
                Log.d(AGENT_TAG, "기억 모두 지움")
                MSG_MEMORIES_CLEARED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AGENT_TAG, "기억 지우기 실패", e)
                MSG_MEMORIES_CLEAR_FAILED
            }
            voice.speak(message)
        }
    }

    override fun onOpenSettingsRequested() {
        openAppSettings()
    }

    override fun onSoundModeRequested(mode: SoundMode) = changeSoundMode(mode)

    /** "감성 모드": 감성 모드(소리 없이 3~4문장 묘사)로 바꾼다. 묘사는 하지 않는다. */
    override fun onEmotionalModeRequested() = changeSoundMode(SoundMode.OFF, emotional = true)

    /** "지켜봐줘": 지켜보기 모드로 바꾼다. 이미 지켜보는 중이면 안내만 다시 읽는다. */
    override fun onWatchModeRequested() = changeSoundMode(SoundMode.OFF, watching = true)

    /** "그만 봐": 지켜보기를 끝내고 기본 모드로 돌아간다. */
    override fun onWatchStopRequested() {
        if (!endWatch("그만 봐", notice = MSG_WATCH_END)) voice.speak(MSG_NOT_WATCHING)
    }

    /**
     * "간단하게 묘사해줘"([detailed] = false) / "자세히 묘사해줘"(true). 필요하면 모드를 바꾸고 바로 묘사한다.
     * - 간단하게: 기본 모드가 아니면(감성·환경음·배경음) 기본 모드로 바꾼다(소리도 멈춘다).
     * - 자세히: 기본 모드면 감성 모드로 바꾼다. 환경음·배경음은 이미 자세한 묘사라서 모드를 그대로 둔다.
     * 모드를 바꿨으면 모드 안내와 "살펴볼게요"를 한 번에 읽는다(따로 읽으면 뒤 말이 앞 말을 끊는다).
     * 지켜보기 모드에서는 모드를 바꾸지 않고 이번 묘사의 길이만 정한다.
     */
    override fun onDescribeWithDetailRequested(detailed: Boolean, heard: String?) {
        // 생각하는 중이면 askAgent가 앞 요청을 취소하고 앞 말을 대화 기록에 넣어 함께 보낸다.
        if (Session.watching) {
            // 지켜보기는 그대로 두고 이번 묘사만 원하는 길이로 한다.
            askAgent(InputType.DESCRIBE, heard ?: DESCRIBE_INPUT, detail = if (detailed) Detail.FULL else Detail.BRIEF)
            return
        }
        val switched = if (detailed) Session.brief else !Session.brief
        if (switched) changeSoundMode(SoundMode.OFF, emotional = detailed, announce = false)
        askAgent(
            InputType.DESCRIBE,
            heard ?: DESCRIBE_INPUT,
            lookingSpeech = if (switched) "${soundModeNotice(SoundMode.OFF, detailed)} $MSG_LOOKING" else MSG_LOOKING,
        )
    }

    /** "소리 켜": 지난 모드가 환경음/배경음이면 그 모드로, 기본 모드이거나 없으면 환경음으로. */
    override fun onSoundOnRequested() {
        activity.lifecycleScope.launch { changeSoundMode(lastSoundMode.modeForSoundOn()) }
    }

    /**
     * 시작할 때 MainActivity가 로그인과 user_settings 읽기를 마치면 부른다.
     * 앱은 항상 기본 모드(off)로 시작하므로 DB의 sound_mode도 off로 저장한다.
     * 사용자가 고른 것이 아니므로 "지난 모드"에는 기록하지 않는다.
     */
    fun onSettingsLoaded(settings: UserSettings) {
        if (Session.soundModeChangedByUser) return
        Session.soundMode = SoundMode.OFF
        if (settings.soundMode != SoundMode.OFF.wire) saveSoundModeToDb(SoundMode.OFF)
    }

    /**
     * 소리 모드를 바꾸고 TTS로 알린 뒤, 지난 모드(휴대폰)와 user_settings.sound_mode(DB)에 저장한다.
     * 이미 같은 환경음/배경음 모드면 모드 안내 없이 지금 장면으로 소리 요청만 다시 보낸다.
     * [soundRequestDelayMs]만큼 기다렸다가 소리 요청을 보낸다(스와이프용. 말로 바꿀 때는 바로).
     * [announce]가 false면 모드 안내를 읽지 않는다(호출한 쪽이 따로 읽을 때).
     * [emotional]이면 감성 모드([mode]는 OFF)로 바꾼다. 감성 모드는 DB와 지난 모드에 off로 남는다.
     * 기본·환경음·배경음 모드로 바꾸면 감성 모드는 풀린다.
     * [watching]이면 지켜보기 모드([mode]는 OFF)로 바꾸고 지켜보기를 시작한다(첫 장면은 [soundRequestDelayMs] 뒤 요청).
     * 다른 모드로 바꾸면 지켜보기를 멈춘다. 지켜보기 모드도 DB와 지난 모드에 off로 남는다.
     */
    private fun changeSoundMode(
        mode: SoundMode,
        emotional: Boolean = false,
        watching: Boolean = false,
        soundRequestDelayMs: Long = 0L,
        announce: Boolean = true,
    ) {
        val old = Session.soundMode
        val plan = SoundFeedbackPolicy.planModeCommand(old, mode)
        val toEmotional = emotional && mode == SoundMode.OFF
        val toWatching = watching && mode == SoundMode.OFF && !toEmotional
        val wasWatching = Session.watching
        Session.soundModeChangedByUser = true
        Session.soundMode = mode
        Session.emotional = toEmotional
        Session.watching = toWatching
        if (wasWatching && !toWatching) stopWatch("다른 모드로 바뀜")
        // 기본 모드로 바뀌거나 환경음 ↔ 배경음으로 바뀌면 지금 소리를 페이드로 멈춘다.
        // 사용자가 직접 말한 명령이므로 요청 순서 규칙과 상관없이 바로 적용한다.
        soundActions.onUserSoundModeChanged(old, mode)
        if (plan.announceMode && announce) {
            // 처음 소리를 켤 때는 모드 안내 뒤에 안전 안내를 이어 읽는다(소리 요청의 응답은 읽지 않으므로).
            val notice = soundModeNotice(mode, toEmotional, toWatching)
            voice.speak(if (plan.requestSound && !soundNoticeDone) "$notice $MSG_SOUND_SAFETY" else notice)
        }
        if (plan.sameModeAgain) SoundLog.d("같은 모드 다시 요청: ${mode.wire} (모드 안내 없이 소리 요청을 다시 보냄)")
        if (plan.requestSound) requestSound(mode, soundRequestDelayMs) else cancelSoundRequest("기본 모드로 바뀜")
        if (toWatching && !wasWatching) startWatch(soundRequestDelayMs)
        activity.lifecycleScope.launch { lastSoundMode.record(mode) }
        saveSoundModeToDb(mode)
    }

    private fun saveSoundModeToDb(mode: SoundMode) {
        activity.lifecycleScope.launch {
            try {
                soundModeStore.save(mode)
                Log.d(TAG, "sound_mode 저장: ${mode.wire}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "sound_mode 저장 실패", e)
            }
        }
    }

    /**
     * 소리 모드를 켤 때(같은 모드를 다시 켤 때 포함) 조용한 소리 요청을 보낸다.
     * "생각하는 중"으로 바꾸지 않아서 사용자는 바로 다른 말을 할 수 있다.
     * 응답의 speech는 읽지 않고 actions만 실행한다. 소리를 못 골랐거나 요청이 실패하면 [announceSoundOutcome]이 알린다.
     * [delayMs]가 있으면 그만큼 기다렸다가 보낸다. 기다리는 동안 모드가 또 바뀌면 이 요청은 취소된다.
     */
    private fun requestSound(mode: SoundMode, delayMs: Long = 0L) {
        cancelSoundRequest("새 소리 요청")
        soundRequestJob = activity.lifecycleScope.launch {
            if (delayMs > 0) delay(delayMs)
            val seq = soundActions.nextRequest()
            val conversationsAtRequest = conversationCount
            // 듣기 알림 순간의 덜 흔들린 사진, 없으면 지금 사진. 절전 모드에서는 이때 새로 만든다(최대 1초).
            val image = frames.forRequest()?.jpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
            val result = try {
                withTimeout(AGENT_TIMEOUT_MS) { soundRequester.request(image, mode) }
            } catch (e: TimeoutCancellationException) {
                Log.w(AGENT_TAG, "[sound] 응답 시간 초과")
                null
            }
            if (result != null) runSoundActions(result.actions, mode, seq)
            announceSoundOutcome(SoundFeedbackPolicy.outcomeOf(result?.actions), mode, conversationsAtRequest)
        }
    }

    /**
     * 소리 요청 결과가 "소리 없음"이나 "실패"면 TTS로 알린다([SoundFeedbackPolicy.decide]).
     * 모드 안내처럼 앱이 하던 말을 끊지 않도록(TTS는 새 말이 오면 하던 말을 끊는다) 그 말이 끝나길 기다린 뒤 판단한다.
     * 대화 중이거나 그 사이 대화가 있었으면, 모드가 바뀌었으면, 이미 소리가 나오고 있으면 알리지 않는다.
     */
    private suspend fun announceSoundOutcome(
        outcome: SoundFeedbackPolicy.Outcome,
        mode: SoundMode,
        conversationsAtRequest: Int,
    ) {
        if (outcome == SoundFeedbackPolicy.Outcome.SOUND) return
        val label = if (outcome == SoundFeedbackPolicy.Outcome.NO_SOUND) "소리 없음 안내" else "실패 안내"
        withTimeoutOrNull(SPEECH_WAIT_MS) {
            snapshotFlow { voice.uiState.status }.first { it != VoiceStatus.SPEAKING }
        }
        val decision = SoundFeedbackPolicy.decide(
            outcome,
            SoundFeedbackPolicy.Situation(
                requestMode = mode,
                currentMode = Session.soundMode,
                conversationNow = status != SeenarioStatus.IDLE,
                conversationSinceRequest = conversationCount != conversationsAtRequest,
                soundActive = player.activeSoundId != null,
            ),
        )
        val message = decision.message
        SoundLog.d("$label: ${if (message != null) "함" else "안 함"} (${decision.reason}, mode=${mode.wire})")
        if (message != null && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            voice.speak(message)
        }
    }

    /** 진행 중인 조용한 소리 요청이 있으면 취소한다. */
    private fun cancelSoundRequest(reason: String) {
        val job = soundRequestJob ?: return
        soundRequestJob = null
        if (job.isActive) {
            job.cancel()
            Log.d(AGENT_TAG, "[sound] 요청 취소 ($reason)")
        }
    }

    /**
     * 사용자 입력을 에이전트로 보낸다.
     * 생각하는 중이면 앞 요청을 취소하고, 답하지 못한 앞 말을 대화 기록에 넣은 뒤 새 말을 보낸다.
     * 에이전트가 두 말을 함께 보고 한 번만 답한다(고쳐 말했으면 새 말 위주로, 덧붙였으면 둘 다).
     */
    private fun askAgent(
        type: InputType,
        input: String,
        lookingSpeech: String = MSG_LOOKING,
        detail: Detail = if (Session.brief) Detail.BRIEF else Detail.FULL,
    ) {
        if (type == InputType.DESCRIBE) {
            refreshPermissions()
            if (Manifest.permission.CAMERA in missingPermissions) {
                requestPermissions()
                return
            }
        }
        if (thinking) interruptThinking()
        // 말하는 사이 도착해 아직 읽지 않은 대답이 있으면 생각하는 중에 끼어든 것과 같게 본다:
        // 앞 대답은 버리고 앞 말만 대화 기록에 남겨, 에이전트가 두 말을 함께 보고 한 번만 답한다.
        if (voice.dropHeldReply()) {
            Session.history.removeLastAgentReply()
            Log.d(AGENT_TAG, "말하는 사이 도착한 대답 → 읽지 않고 버림, 앞 말만 대화 기록에 남김")
        }
        if (type == InputType.DESCRIBE) {
            show(TEXT_LOOKING, speech = lookingSpeech)
        } else {
            show(TEXT_THINKING, speech = MSG_THINKING)
        }
        thinking = true
        pendingInput = input
        val seq = soundActions.nextRequest()
        // 사진 받기, 에이전트, 대신 묘사를 합쳐 전체 대기 시간이 AGENT_TIMEOUT_MS를 넘지 않게 한다.
        val startMs = SystemClock.elapsedRealtime()
        agentJob = activity.lifecycleScope.launch {
            // 카메라 사진(긴 변 768px JPEG). 듣기 알림 순간의 덜 흔들린 사진을 먼저 쓴다(LatestFrameProvider.forRequest).
            // 절전 모드에서는 이때 새로 만든다(최대 1초).
            // 카메라 준비 전이거나 권한이 없으면 null이라 사진 없이 보낸다.
            // describe에 사진이 없으면 서버가 400 image_required를 주고, 아래에서 describe-scene으로 대신 묘사한다.
            val jpeg = frames.forRequest()?.jpeg
            val request = AgentRequest(
                input = input,
                inputType = type,
                image = jpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) },
                history = Session.history.snapshot(),
                soundMode = Session.soundMode,
                detail = detail,
                currentSoundId = player.activeSoundId,
            )
            if (BuildConfig.DEBUG) {
                // 사진은 포함 여부와 크기만 남긴다.
                val image = if (jpeg != null) "yes(${(jpeg.size + 1023) / 1024}KB)" else "no"
                Log.d(
                    AGENT_TAG,
                    "request input_type=${type.wire}, sound_mode=${request.soundMode.wire}, detail=${request.detail.wire}, " +
                        "history=${request.history.size}, image=$image, power_save=$powerSave, current_sound=${request.currentSoundId != null}",
                )
            }
            val response = try {
                val leftMs = AGENT_TIMEOUT_MS - (SystemClock.elapsedRealtime() - startMs)
                withTimeout(leftMs) { agent.send(request) }
            } catch (e: TimeoutCancellationException) {
                // 시간을 다 썼으므로 대신 묘사 없이 바로 실패로 끝낸다.
                Log.w(AGENT_TAG, "에이전트 응답 시간 초과", e)
                failAgent()
                return@launch
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AGENT_TAG, "에이전트 요청 실패", e)
                null
            }
            val remainingMs = AGENT_TIMEOUT_MS - (SystemClock.elapsedRealtime() - startMs)
            when {
                response != null -> {
                    // 묘사면 엽서로 보낼 수 있게 글과 사진, 사진 검사 결과를 남긴다(대화 답변은 공유 대상이 아님).
                    if (type == InputType.DESCRIBE) {
                        Session.lastMoment = Moment(
                            text = response.description?.takeIf { it.isNotBlank() } ?: response.speech,
                            jpeg = jpeg,
                            photoOk = response.photoOk,
                            photoIssue = response.photoIssue,
                        )
                    }
                    onAgentResponse(input, response, request.soundMode, seq)
                }
                type == InputType.DESCRIBE && remainingMs > 0 -> startFallbackDescribe(input, remainingMs)
                else -> failAgent()
            }
        }
    }

    /**
     * 지켜보기를 시작한다. 휴대폰 안 변화 감지([watchMonitor])를 켜고, [delayMs] 뒤 지금 장면 사진 1장으로 첫 요청을 보낸다.
     * 첫 요청의 사진이 비교 기준이 된다. 카메라 권한이 없으면 먼저 묻는다(허용되면 그때부터 사진이 들어온다).
     */
    private fun startWatch(delayMs: Long) {
        refreshPermissions()
        if (Manifest.permission.CAMERA in missingPermissions) requestPermissions()
        watchMonitor.start()
        if (status != SeenarioStatus.IDLE) watchMonitor.pause()
        cancelWatchRequest("지켜보기 다시 시작")
        watchJob = activity.lifecycleScope.launch {
            if (delayMs > 0) delay(delayMs)
            // 켜는 순간(화면 밀기·탭)에는 손이 닿아 흔들리기 쉬워 흔들리지 않은 사진을 잠깐 기다린다(최대 1.5초).
            val frame = frames.steady()
            if (frame == null) {
                Log.d(AGENT_TAG, "[watch] 첫 사진 없음 → 휴대폰 안 감지가 기준 사진을 정함")
                return@launch
            }
            watchMonitor.markSent(frame)
            sendWatch(previous = null, current = frame)
        }
    }

    /** 휴대폰 안에서 장면이 바뀐 것 같을 때. 보내던 요청이 있으면 이번은 건너뛴다(기준 사진이 그대로라 5초 뒤 다시 비교). */
    private fun onWatchChange(previous: CameraFrame, current: CameraFrame) {
        if (!Session.watching) return
        if (watchJob?.isActive == true) {
            Log.d(AGENT_TAG, "[watch] 변화 감지, 앞 요청이 진행 중이라 건너뜀")
            return
        }
        watchMonitor.markSent(current)
        watchJob = activity.lifecycleScope.launch { sendWatch(previous, current) }
    }

    /**
     * 지켜보기 요청을 보낸다. [previous]가 없으면 첫 요청(지금 장면), 있으면 아까와 지금을 비교한다.
     * speech가 빈 글이면(바뀐 게 없음) 조용히 있는다. 실패해도 알리지 않는다(다음 변화에서 다시 본다).
     * 알림은 대기 중일 때만 읽고, 대화 기록에 에이전트 말로 넣고, "다시"의 대상으로 둔다.
     * 첫 장면 문장은 모드 안내를 끊지 않도록 안내가 끝나길 기다린 뒤 읽는다.
     * [prefix]("폰이 움직였어요.")가 있으면 앞에 붙여 한 번에 읽고 화면에 띄운다(대화 기록·"다시"에는 장면 문장만).
     */
    private suspend fun sendWatch(previous: CameraFrame?, current: CameraFrame, prefix: String? = null) {
        val first = previous == null
        val request = AgentRequest(
            input = "",
            inputType = InputType.WATCH,
            image = Base64.encodeToString(current.jpeg, Base64.NO_WRAP),
            previousImage = previous?.let { Base64.encodeToString(it.jpeg, Base64.NO_WRAP) },
            history = Session.history.snapshot(),
            soundMode = SoundMode.OFF,
        )
        Log.d(AGENT_TAG, "[watch] 요청 images=${if (first) 1 else 2}, power_save=$powerSave")
        val response = try {
            withTimeout(WATCH_TIMEOUT_MS) { agent.send(request) }
        } catch (e: TimeoutCancellationException) {
            Log.w(AGENT_TAG, "[watch] 응답 시간 초과")
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AGENT_TAG, "[watch] 요청 실패", e)
            return
        }
        val speech = response.speech.trim()
        if (speech.isEmpty()) {
            Log.d(AGENT_TAG, "[watch] 바뀐 것 없음 → 조용히")
            return
        }
        if (first) {
            withTimeoutOrNull(SPEECH_WAIT_MS) {
                snapshotFlow { voice.uiState.status }.first { it != VoiceStatus.SPEAKING }
            }
        }
        if (!Session.watching || status != SeenarioStatus.IDLE || sharePending ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) {
            Log.d(AGENT_TAG, "[watch] 알림 버림 (지켜보기 끝났거나 대기 중이 아님)")
            return
        }
        Log.d(AGENT_TAG, "[watch] ${if (prefix != null) "폰 움직임 뒤 " else ""}${if (first) "첫 장면" else "변화"} 알림")
        Session.history.add(HistoryItem.ROLE_AGENT, speech)
        lastAnswer = speech
        val display = response.display.ifBlank { speech }
        show(
            if (prefix != null) "$prefix $display" else display,
            speech = if (prefix != null) "$prefix $speech" else speech,
            isResponse = true,
        )
    }

    /**
     * 폰을 돌리거나 옮긴 뒤 자리를 잡았을 때(휴대폰 안 감지가 새 기준 사진 [current]를 잡음).
     * 보던 장면과 비교하던 요청은 의미가 없으므로 버리고, "폰이 움직였어요." + 지금 모습을 첫 장면처럼 알린다.
     * 사람이 떠났다고 잘못 알리지 않기 위해서다. 알림 조건은 변화 알림과 같다(대기 중일 때만).
     */
    private fun onWatchMoved(current: CameraFrame) {
        if (!Session.watching) return
        cancelWatchRequest("폰 움직임")
        watchMonitor.markSent(current)
        watchJob = activity.lifecycleScope.launch { sendWatch(previous = null, current = current, prefix = MSG_WATCH_MOVED) }
    }

    /** 5분이 지나 휴대폰 안 감지가 스스로 멈췄을 때. 기본 모드로 돌아가고 알린다. */
    private fun onWatchExpired() {
        endWatch("5분 지남", notice = MSG_WATCH_END)
    }

    /**
     * 지켜보기 모드면 끝내고 기본 모드로 돌아간다. 끝냈으면 true.
     * [notice]가 있고 앱이 화면에 있으면 읽는다.
     */
    private fun endWatch(reason: String, notice: String?): Boolean {
        if (!Session.watching) return false
        Log.d(TAG, "지켜보기 끝: $reason")
        changeSoundMode(SoundMode.OFF, announce = false)
        if (notice != null && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) voice.speak(notice)
        return true
    }

    /** 휴대폰 안 감지와 보내던 요청을 멈춘다(모드는 바꾸지 않음). */
    private fun stopWatch(reason: String) {
        cancelWatchRequest(reason)
        if (watchMonitor.isRunning) watchMonitor.stop()
    }

    private fun cancelWatchRequest(reason: String) {
        val job = watchJob ?: return
        watchJob = null
        if (job.isActive) {
            job.cancel()
            Log.d(AGENT_TAG, "[watch] 요청 취소 ($reason)")
        }
    }

    /**
     * 생각하는 중에 새 말이 왔을 때. 앞 요청(에이전트 또는 대신 묘사)을 취소하고, 앞 말을 사용자 말로만 대화 기록에 넣는다.
     * 앞 요청의 응답은 늦게 와도 버린다. 대신 묘사는 카메라 쪽 요청을 되돌릴 수 없지만, [fallbackInput]이 없어서 결과가 무시된다.
     */
    private fun interruptThinking() {
        val previous = pendingInput
        Log.d(AGENT_TAG, "생각하는 중에 새 요청 → 앞 요청 취소, 앞 말을 대화 기록에 넣음")
        agentJob?.cancel()
        agentJob = null
        finishFallback()
        if (previous != null) Session.history.add(HistoryItem.ROLE_USER, previous)
    }

    /** 생각하는 중인 요청을 버린다(뒤로가기). 끼어들기와 달리 앞 말을 대화 기록에 넣지 않는다. */
    private fun cancelThinking() {
        if (!thinking && agentJob?.isActive != true && fallbackInput == null) return
        Log.d(AGENT_TAG, "뒤로가기 → 생각하는 중인 요청 취소")
        agentJob?.cancel()
        agentJob = null
        finishFallback()
    }

    private fun failAgent() {
        thinking = false
        pendingInput = null
        show(MSG_ERROR, isResponse = true)
    }

    private fun onAgentResponse(input: String, response: AgentResponse, requestMode: SoundMode, seq: Int) {
        thinking = false
        pendingInput = null
        val willPlay = runSoundActions(response.actions, requestMode, seq)
        Session.history.addExchange(input, response.speech)
        lastAnswer = response.speech
        // 처음 소리를 틀 때는 응답 뒤에 안전 안내를 이어 읽는다(TTS만. 화면, 대화 기록, "다시"에는 넣지 않음).
        val speech = if (willPlay && !soundNoticeDone) "${response.speech} $MSG_SOUND_SAFETY" else response.speech
        // 질문으로 끝난 답이면 다 읽은 뒤 알림음을 내고 대답을 한 번 듣는다.
        if (response.expectsReply) Log.d(AGENT_TAG, "expects_reply → 읽은 뒤 대답 듣기")
        show(response.display, speech = speech, listenAfter = response.expectsReply, isResponse = true)
    }

    /**
     * 응답의 소리 지시를 실행한다. 새 소리를 틀기 시작하면 true.
     * 다음 경우에는 play_sound를 실행하지 않는다.
     * - 응답을 기다리는 동안 기본 모드나 다른 소리 모드로 바뀜, 앱이 화면에 없음 (여기서 판단)
     * - 더 나중에 보낸 요청의 소리 지시(play_sound/stop_sound)가 이미 실행됨 ([SoundActionRunner]가 판단)
     * stop_sound도 더 나중에 보낸 요청의 소리 지시가 이미 실행됐으면 버린다.
     */
    private fun runSoundActions(actions: List<AgentAction>, requestMode: SoundMode, seq: Int): Boolean {
        actions.forEach {
            Log.d(AGENT_TAG, "action #$seq type=${it.type}, sound_id=${it.soundId}, title=${it.title}")
        }
        return soundActions.run(actions, seq) {
            val mode = Session.soundMode
            when {
                mode == SoundMode.OFF || mode != requestMode ->
                    "지금 모드 ${mode.wire}, 요청할 때 모드 ${requestMode.wire}"
                !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> "앱이 화면에 없음"
                else -> null
            }
        }
    }

    /** 소리가 실제로 재생되기 시작하면 안전 안내를 한 것으로 기록한다(다운로드에 실패하면 다음에 다시 안내). */
    private fun onSoundStarted() {
        if (soundNoticeDone) return
        soundNoticeDone = true
        activity.lifecycleScope.launch { soundNotice.markDone() }
    }

    /**
     * describe 요청이 (시간 초과가 아닌) 에러로 실패하면 기존 describe-scene 묘사로 대신한다.
     * 남은 시간 [timeoutMs] 안에 결과가 [onDescribed]/[onDescribeFailed]로 오지 않으면 실패로 끝낸다.
     */
    private fun startFallbackDescribe(input: String, timeoutMs: Long) {
        Log.d(AGENT_TAG, "describe 에러 → describe-scene으로 대신 묘사 (남은 시간 ${timeoutMs}ms)")
        fallbackInput = input
        trigger.request()
        // 카메라 화면이 아직 요청을 받을 수 없는 상태였다면 결과가 오지 않으므로, 남은 시간이 지나면 실패로 끝낸다.
        fallbackWatchdog = activity.lifecycleScope.launch {
            delay(timeoutMs)
            Log.w(TAG, "Describe timed out")
            onDescribeFailed()
        }
    }

    fun onDescribed(description: String) {
        val input = fallbackInput ?: return
        finishFallback()
        Session.history.addExchange(input, description)
        // 대신 묘사는 사진 검사 결과가 없어서 "보내줘"면 글 엽서로 보낸다.
        Session.lastMoment = Moment(text = description, jpeg = null, photoOk = null, photoIssue = null)
        lastAnswer = description
        show(description, isResponse = true)
    }

    fun onDescribeFailed() {
        if (fallbackInput == null) return
        finishFallback()
        show(MSG_ERROR, isResponse = true)
    }

    private fun finishFallback() {
        thinking = false
        pendingInput = null
        fallbackInput = null
        fallbackWatchdog?.cancel()
        fallbackWatchdog = null
    }

    /**
     * [yieldToTalkBack]이면 읽는 도중 TalkBack이 말을 시작할 때 씨나리오가 멈춘다(사용법).
     * [listenAfter]면 끝까지 읽은 뒤 알림음을 내고 한 번 듣는다(expects_reply).
     * [isResponse](에이전트·대신 묘사의 결과)는 공유 안내 중이면([sharePending]) 읽지 않고 화면에만 띄운다.
     */
    private fun show(
        text: String,
        speech: String = text,
        yieldToTalkBack: Boolean = false,
        listenAfter: Boolean = false,
        isResponse: Boolean = false,
    ) {
        shownText = text
        showingUsage = false
        if (isResponse && sharePending) {
            // 공유 안내를 끊지 않도록 TTS로 읽지 않는다. TalkBack도 읽지 않게 liveRegion을 끈다("다시"로 들을 수 있다).
            Log.d(SHARE_TAG, "공유 안내 중에 도착한 응답 → 읽지 않고 화면에만 표시")
            resultNarrated = true
            return
        }
        if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (isResponse && !voice.speakReply(speech, yieldToTalkBack, listenAfter)) {
                // 사용자가 말하는 중이라 듣기가 끝난 뒤 읽는다. 그 사이 TalkBack이 읽어 마이크에 섞이지 않게 한다.
                resultNarrated = true
                return
            }
            if (!isResponse) voice.speak(speech, yieldToTalkBack, listenAfter)
        }
        // TTS를 쓸 수 없는 기기에서는 SPEAKING이 되지 않으므로 TalkBack이 대신 읽게 둔다.
        resultNarrated = voice.uiState.status == VoiceStatus.SPEAKING
    }

    /** 빠진 권한을 TTS로 먼저 안내한 뒤, 안내가 끝나면 한 번에 요청한다. */
    private fun requestPermissions() {
        refreshPermissions()
        val missing = missingPermissions
        if (missing.isEmpty() || requestingPermissions) return
        requestingPermissions = true
        val goToSettings = permanentlyDenied
        voice.speak(if (goToSettings) MSG_OPEN_SETTINGS else permissionNotice(missing))
        activity.lifecycleScope.launch {
            withTimeoutOrNull(SPEECH_WAIT_MS) {
                snapshotFlow { voice.uiState.status }.first { it != VoiceStatus.SPEAKING }
            }
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                // 안내 중에 앱을 벗어났으면 다음에 돌아왔을 때 다시 묻는다.
                requestingPermissions = false
                startupPermissionAsked = false
                return@launch
            }
            if (goToSettings) {
                requestingPermissions = false
                openAppSettings()
            } else {
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    private fun onPermissionResult(results: Map<String, Boolean>) {
        requestingPermissions = false
        refreshPermissions()
        val denied = results.filterValues { !it }.keys
        Log.d(TAG, "권한 결과: $results")
        if (denied.isEmpty()) return
        // 두 번 거부하면 시스템이 더 묻지 않으므로, 다음부터는 설정 화면으로 안내한다.
        permanentlyDenied = denied.any { !ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        // 마이크가 허용됐다면 곧 VoiceController가 시작 안내를 하므로 덮어쓰지 않는다.
        // 카메라만 거부된 경우는 묘사를 요청할 때 다시 안내한다.
        if (Manifest.permission.RECORD_AUDIO in denied || !voice.uiState.speechAvailable) {
            voice.speak(if (permanentlyDenied) MSG_DENIED_SETTINGS else MSG_DENIED_RETRY)
            startupDenied = true
        }
    }

    /**
     * 시작 안내가 끝날 때까지 TalkBack이 화면 버튼을 읽지 않게 한다.
     * 시작 인사(또는 권한 거부 안내)를 다 읽으면 원래대로 돌린다. TTS를 못 쓰는 기기는 바로 돌린다.
     */
    private fun quietTalkBackDuringStartup() {
        activity.lifecycleScope.launch {
            snapshotFlow { voice.uiState.greeted || startupDenied }.first { it }
            snapshotFlow { voice.uiState.status }.first { it != VoiceStatus.SPEAKING }
            startupQuietDone = true
            startupQuiet = false
            Log.d(TAG, "시작 안내 끝 → TalkBack에 화면 정보 공개")
        }
    }

    private fun refreshPermissions() {
        val missing = findMissingPermissions()
        if (missing != missingPermissions) missingPermissions = missing
        if (missing.isEmpty()) permanentlyDenied = false
    }

    private fun findMissingPermissions(): List<String> = buildList {
        add(Manifest.permission.CAMERA)
        // 음성 인식을 못 쓰는 기기는 마이크가 필요 없다.
        if (voice.uiState.speechAvailable) add(Manifest.permission.RECORD_AUDIO)
    }.filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }

    private fun openAppSettings() {
        activity.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.packageName, null),
            ),
        )
    }

    private companion object {
        /** 에이전트 응답과 대신하는 describe-scene 묘사를 합쳐 기다리는 최대 시간. */
        const val AGENT_TIMEOUT_MS = 20_000L
        const val SPEECH_WAIT_MS = 15_000L

        /** 내비게이션 방식 설정 이름(공개 API는 아니지만 삼성·구글 기기에 있음). */
        const val NAVIGATION_MODE_SETTING = "navigation_mode"

        /** 절전 모드의 화면 밝기(0~1). 0은 기기에 따라 화면을 완전히 끌 수 있어 조금 남긴다. */
        const val MIN_BRIGHTNESS = 0.01f

        /** 말이 끝나고 이만큼 조용하면 소리 볼륨을 되돌린다. */
        const val UNDUCK_DELAY_MS = 500L

        const val MSG_SOUND_SAFETY = "분위기를 위한 효과음이에요. 주변 소리가 잘 들리도록 안전한 곳에서 사용해 주세요."

        const val MSG_LOOKING = "잠시만요, 주변을 살펴볼게요."
        const val TEXT_LOOKING = "주변을 살펴보고 있어요…"
        const val MSG_THINKING = "잠시만요, 생각해 볼게요."
        const val TEXT_THINKING = "생각하고 있어요…"
        const val MSG_RESET = "대화를 처음부터 다시 시작할게요."

        const val MSG_WATCH_END_SHORT = "${UsageGuide.WATCH_MODE_NAME}를 마칠게요."
        const val MSG_WATCH_END = "$MSG_WATCH_END_SHORT 기본 모드로 돌아왔어요."
        const val MSG_NOT_WATCHING = "지금은 지켜보고 있지 않아요."
        const val MSG_WATCH_MOVED = "폰이 움직였어요."

        /** 지켜보기 요청을 기다리는 최대 시간(서버는 8초). 늦은 변화 알림은 이미 지난 일이라 짧게 둔다. */
        const val WATCH_TIMEOUT_MS = 10_000L

        /** 화면 길게 누르기처럼 들은 말이 없는 describe 요청의 input. */
        const val DESCRIBE_INPUT = "묘사해줘"
        const val MSG_MEMORIES_CLEARED = "기억을 모두 지웠어요."
        const val MSG_MEMORIES_CLEAR_FAILED = "기억을 지우지 못했어요. 다시 시도해 주세요."
        const val MSG_ERROR = "주변을 살펴보지 못했어요. 다시 시도해 주세요."
        const val MSG_NOTHING_TO_REPEAT = "아직 들려드린 묘사가 없어요. '묘사해줘'라고 말해 주세요."
        const val MSG_DENIED_RETRY = "권한이 있어야 씨나리오를 쓸 수 있어요. 화면을 누르면 다시 물어볼게요."
        const val MSG_DENIED_SETTINGS =
            "권한이 꺼져 있어요. 화면을 누르면 설정 화면을 열게요. 권한에서 카메라와 마이크를 허용해 주세요."
        const val MSG_OPEN_SETTINGS = "설정 화면을 열게요. 권한에서 카메라와 마이크를 허용해 주세요."

        fun soundModeNotice(mode: SoundMode, emotional: Boolean = false, watching: Boolean = false): String = when (mode) {
            SoundMode.OFF -> when {
                emotional -> "감성 모드로 바꿨어요."
                watching -> "${WATCH_MODE_LABEL}로 바꿨어요. 달라지는 게 있으면 알려 드릴게요. 그만하려면 '그만 봐'라고 하세요."
                else -> "기본 모드로 바꿨어요."
            }
            SoundMode.AMBIENT -> "환경음 모드로 바꿨어요."
            SoundMode.MUSIC -> "배경음 모드로 바꿨어요."
        }

        fun permissionNotice(missing: List<String>): String {
            val names = when {
                missing.size >= 2 -> "카메라와 마이크"
                Manifest.permission.CAMERA in missing -> "카메라"
                else -> "마이크"
            }
            return "곧 $names 권한을 묻는 창이 떠요. '앱 사용 중에만 허용'을 선택해 주세요."
        }

        /** 화면 회전 등으로 Activity가 다시 만들어져도 시작할 때 권한은 프로세스당 한 번만 묻는다. */
        var startupPermissionAsked = false

        /** 시작 안내 중 TalkBack 숨김은 프로세스당 한 번만. */
        var startupQuietDone = false
    }
}

/**
 * 씨나리오 메인 화면.
 * - 배경: 카메라 미리보기 전체(절전 모드에서는 검은 화면)
 * - 위쪽: 상태와 마지막으로 인식한 말
 * - 아래쪽: 묘사 결과
 * 화면 어디를 탭해도(TalkBack에서는 두 번 탭) 듣기를 시작한다. 탭은 이 화면에서만 처리한다.
 * 1초 이상 누르고 있으면(TalkBack에서는 두 번 탭하고 누르고 있기) 듣지 않고 바로 묘사한다.
 */
@Composable
fun SeenarioScreen(controller: SeenarioController, modifier: Modifier = Modifier) {
    val voiceState = controller.voice.uiState
    val missing = controller.missingPermissions
    val cameraGranted = Manifest.permission.CAMERA !in missing
    val tapLabel = when {
        !voiceState.speechAvailable -> "풍경 묘사 요청"
        !voiceState.hasMicPermission -> "권한 다시 요청"
        else -> "음성 명령 말하기"
    }
    val hint = when {
        missing.isNotEmpty() -> "권한이 필요해요. 화면을 누르면 다시 물어볼게요."
        else -> UsageGuide.hint(controller.talkBackOn, voiceState.speechAvailable, controller.guideFamiliar)
    }

    // 시작 안내 중에는 접근성 정보를 비워서 TalkBack이 씨나리오 TTS와 겹쳐 읽지 않게 한다.
    // 터치는 그대로 동작한다.
    val quiet = if (controller.startupQuiet) Modifier.clearAndSetSemantics {} else Modifier
    Box(modifier = modifier.fillMaxSize().background(Color.Black).then(quiet)) {
        if (cameraGranted) {
            CameraStreamScreen(
                describer = controller.describer,
                trigger = controller.trigger,
                onDescribed = controller::onDescribed,
                onError = controller::onDescribeFailed,
                latestFrames = controller.frames,
                powerSave = controller.powerSave,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 탭 영역은 글자 아래에 깔아서, 글자 위를 눌러도 여기로 온다.
        // 짧게 누르면 듣기, 1초 이상 누르고 있으면 손을 떼기 전에 바로 묘사(진동으로 알림).
        // 손가락이 TAP_TOLERANCE 안에서만 움직여야 탭/길게 누르기다. 그보다 많이 움직이면 길게 누르기는 취소되고,
        // 손을 뗐을 때 가로로 충분히 밀었으면 다음 소리 모드로 바꾸고, 세로로 충분히 밀었으면 사용법을 읽고,
        // 아니면(애매한 움직임) 아무것도 하지 않는다. TalkBack에서는 두 손가락 밀기가 한 손가락 밀기로 들어온다.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(controller) {
                    val tapTolerance = TAP_TOLERANCE.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = down.position
                        val press = withTimeoutOrNull(LONG_PRESS_DESCRIBE_MS) {
                            awaitUpOrMove(down.id, start, tapTolerance)
                        }
                        when (press) {
                            is Press.Up -> {
                                press.change.consume()
                                controller.voice.onTriggerPressed()
                            }
                            // 1초 전에 취소되면 아무것도 하지 않는다.
                            Press.Cancelled -> Unit
                            Press.Moved -> {
                                val end = awaitRelease(down.id) ?: return@awaitEachGesture
                                val delta = end - start
                                val touch = SoundModeSwipe.classify(
                                    delta.x, delta.y, size.width.toFloat(), size.height.toFloat(), tapTolerance,
                                )
                                if (BuildConfig.DEBUG) {
                                    Log.d(
                                        TAG,
                                        "화면 움직임: $touch (dx=${delta.x.toInt()}, dy=${delta.y.toInt()}, " +
                                            "너비=${size.width}, 높이=${size.height})",
                                    )
                                }
                                when (touch) {
                                    SoundModeSwipe.Touch.SWIPE -> controller.onSwipeSoundMode()
                                    SoundModeSwipe.Touch.VERTICAL_SWIPE -> controller.onSwipeUsage()
                                    else -> Unit
                                }
                            }
                            null -> {
                                controller.onLongPressDescribe()
                                waitForUpOrCancellation()?.consume()
                            }
                        }
                    }
                }
                .semantics {
                    contentDescription = "화면 전체 버튼"
                    role = Role.Button
                    onClick(label = tapLabel) {
                        controller.voice.onTriggerPressed()
                        true
                    }
                    onLongClick(label = "바로 풍경 묘사") {
                        controller.onLongPressDescribe()
                        true
                    }
                },
        )

        StatusPanel(
            status = controller.status,
            soundMode = controller.soundMode,
            emotional = controller.emotional,
            watching = controller.watching,
            powerSave = controller.powerSave,
            lastHeard = voiceState.lastHeard,
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(16.dp),
        )

        val result = controller.resultText
        val announce = result != null && !controller.resultNarrated
        // 검은 배경은 내비게이션 바 밑까지 깔고, 글은 바 위에서 끝나게 한다(바 여백을 스크롤 바깥에 둔다).
        // 최대 높이는 화면의 60%: 묘사(서버가 190자 이내로 보냄)가 스크롤 없이 한 번에 보인다. 더 긴 글(사용법)은 스크롤.
        val maxTextHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.75f))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
        ) {
            Text(
                text = result ?: hint,
                fontSize = 24.sp,
                lineHeight = 34.sp,
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxTextHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    // TTS가 읽은 글은 TalkBack이 자동으로 또 읽지 않게 한다.
                    .semantics { if (announce) liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun StatusPanel(
    status: SeenarioStatus,
    soundMode: SoundMode,
    emotional: Boolean,
    watching: Boolean,
    powerSave: Boolean,
    lastHeard: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(
            text = status.label,
            fontSize = 32.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.semantics { contentDescription = "현재 상태: ${status.label}" },
        )
        Spacer(Modifier.height(4.dp))
        // 감성·지켜보기 모드는 소리 모드로는 off지만 화면에는 그 이름으로 보여 준다.
        val modeLabel = when {
            soundMode != SoundMode.OFF -> soundMode.label
            emotional -> EMOTIONAL_MODE_LABEL
            watching -> WATCH_MODE_LABEL
            else -> soundMode.label
        }
        Text(
            text = "소리: $modeLabel",
            fontSize = 20.sp,
            lineHeight = 28.sp,
            color = Color.White,
            modifier = Modifier.semantics { contentDescription = "현재 소리 모드: $modeLabel" },
        )
        if (powerSave) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "절전 모드",
                fontSize = 20.sp,
                lineHeight = 28.sp,
                color = Color.White,
                modifier = Modifier.semantics { contentDescription = "절전 모드 켜짐. 카메라 화면을 끄고 배터리를 아끼는 중" },
            )
        }
        if (lastHeard != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "“$lastHeard”",
                fontSize = 20.sp,
                lineHeight = 28.sp,
                color = Color.White,
                modifier = Modifier.semantics { contentDescription = "마지막으로 인식한 말: $lastHeard" },
            )
        }
    }
}

/** 누른 뒤 1초 안에 일어난 일. */
private sealed interface Press {
    /** 탭 허용 범위 안에서 손을 뗐다. */
    data class Up(val change: PointerInputChange) : Press

    /** 손가락이 탭 허용 범위를 벗어났다(탭도 길게 누르기도 아님). */
    data object Moved : Press

    /** 다른 곳에서 터치를 가져갔다. */
    data object Cancelled : Press
}

/** 손가락 [id]가 떼지거나 [start]에서 [tolerance]보다 멀리 움직일 때까지 기다린다. */
private suspend fun AwaitPointerEventScope.awaitUpOrMove(id: PointerId, start: Offset, tolerance: Float): Press {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return Press.Cancelled
        if (change.changedToUp()) return Press.Up(change)
        if (change.isConsumed) return Press.Cancelled
        if ((change.position - start).getDistance() > tolerance) return Press.Moved
    }
}

/** 손가락 [id]를 뗄 때까지 기다려 뗀 위치를 돌려준다. 다른 곳에서 터치를 가져가면 null. */
private suspend fun AwaitPointerEventScope.awaitRelease(id: PointerId): Offset? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return null
        if (change.changedToUp()) {
            change.consume()
            return change.position
        }
        if (change.isConsumed) return null
    }
}

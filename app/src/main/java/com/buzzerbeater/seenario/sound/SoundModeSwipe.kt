package com.buzzerbeater.seenario.sound

import com.buzzerbeater.seenario.agent.SoundMode
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 화면을 가로로 밀어 소리 모드를 바꾸는 규칙. 안드로이드에 의존하지 않아 단위 테스트할 수 있다.
 *
 * - 방향과 상관없이 가로로 밀면 항상 다음 모드: 기본 → 감성 → 지켜보기(가칭) → 환경음 → 배경음 → 기본.
 *   기본 모드(심플), 감성 모드, 지켜보기 모드는 모두 소리 모드 off다. 기본은 1~2문장, 감성은 3~4문장으로 묘사하고,
 *   지켜보기는 장면이 달라질 때만 한 문장으로 알린다.
 * - 손가락이 탭 허용 범위 안에서만 움직였으면 탭/길게 누르기, 가로로 충분히 밀었으면 스와이프(모드 바꾸기),
 *   세로로 충분히 밀었으면 세로 스와이프(사용법), 그 사이(애매한 움직임)는 아무것도 하지 않는다.
 * - 위·아래 가장자리(알림창, 홈)와 왼쪽·오른쪽 가장자리(뒤로 가기)에서 시작한 밀기는 OS가 먼저 가져가므로
 *   막지 않고, 화면 가운데에서만 밀어도 넉넉히 넘는 길이로 판정한다. 사용법에서 "가운데에서 밀어 주세요"라고 안내한다.
 */
object SoundModeSwipe {

    /** 마지막 스와이프 뒤 이만큼 더 밀지 않으면 그때 소리 요청을 한 번 보낸다(빠르게 넘길 때 요청이 쌓이지 않게). */
    const val REQUEST_DELAY_MS = 1_000L

    /** 스와이프로 보려면 가로로 화면 너비의 이 비율 이상 움직여야 한다. */
    const val MIN_WIDTH_RATIO = 0.25f

    /** 스와이프로 보려면 가로 이동이 세로 이동의 이 배수 이상이어야 한다. */
    const val MIN_HORIZONTAL_RATIO = 2f

    /** 세로 스와이프로 보려면 세로로 화면 높이의 이 비율 이상 움직여야 한다. */
    const val MIN_HEIGHT_RATIO = 0.2f

    /** 세로 스와이프로 보려면 세로 이동이 가로 이동의 이 배수 이상이어야 한다. */
    const val MIN_VERTICAL_RATIO = 2f

    /** 손을 뗐을 때 터치의 종류. */
    enum class Touch {
        /** 탭 허용 범위 안에서만 움직임(탭이나 길게 누르기). */
        STILL,

        /** 가로 스와이프(다음 모드). */
        SWIPE,

        /** 세로 스와이프(사용법 듣기). 방향은 상관없다. */
        VERTICAL_SWIPE,

        /** 탭도 스와이프도 아닌 움직임. 무시한다. */
        AMBIGUOUS,
    }

    /**
     * 스와이프로 도는 모드 하나. [emotional](감성 모드)과 [watching](지켜보기 모드)은 [soundMode]가 OFF일 때만 true이고,
     * 둘이 함께 true일 수는 없다.
     */
    data class Mode(val soundMode: SoundMode, val emotional: Boolean = false, val watching: Boolean = false)

    fun next(mode: Mode): Mode = when (mode.soundMode) {
        SoundMode.OFF -> when {
            mode.watching -> Mode(SoundMode.AMBIENT)
            mode.emotional -> Mode(SoundMode.OFF, watching = true)
            else -> Mode(SoundMode.OFF, emotional = true)
        }
        SoundMode.AMBIENT -> Mode(SoundMode.MUSIC)
        SoundMode.MUSIC -> Mode(SoundMode.OFF)
    }

    /** 누른 곳에서 뗀 곳까지 [dx], [dy]만큼 움직였을 때의 터치 종류. */
    fun classify(dx: Float, dy: Float, screenWidth: Float, screenHeight: Float, tapTolerance: Float): Touch = when {
        hypot(dx, dy) <= tapTolerance -> Touch.STILL
        abs(dx) >= screenWidth * MIN_WIDTH_RATIO && abs(dx) >= abs(dy) * MIN_HORIZONTAL_RATIO -> Touch.SWIPE
        abs(dy) >= screenHeight * MIN_HEIGHT_RATIO && abs(dy) >= abs(dx) * MIN_VERTICAL_RATIO -> Touch.VERTICAL_SWIPE
        else -> Touch.AMBIGUOUS
    }
}

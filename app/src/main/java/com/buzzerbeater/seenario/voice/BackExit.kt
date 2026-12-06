package com.buzzerbeater.seenario.voice

/**
 * 뒤로가기로 앱을 끄는 규칙.
 * - TalkBack + 버튼 내비게이션: 버튼에 포커스를 잡고 두 번 탭해야 눌리므로 의도가 분명하다. 한 번에 끈다.
 * - 그 밖(TalkBack + 제스처, TalkBack 없이 버튼·제스처): 실수로 나가지 않게 [windowMs] 안에 두 번 해야 끈다.
 *   첫 번째는 [MSG_WARN]으로 알리고, 시간이 지나거나 다른 조작을 하면([reset]) 처음부터 센다.
 * 시각은 밖에서 받아서(테스트하기 쉽게) 판단만 한다.
 */
class BackExit(private val windowMs: Long = WINDOW_MS) {

    enum class Action { WARN, EXIT }

    /** 첫 번째 뒤로가기를 받은 시각. null이면 기다리는 중이 아니다. */
    private var armedAtMs: Long? = null

    fun onBack(nowMs: Long, singlePress: Boolean): Action {
        val armedAt = armedAtMs
        if (singlePress || (armedAt != null && nowMs - armedAt <= windowMs)) {
            armedAtMs = null
            return Action.EXIT
        }
        armedAtMs = nowMs
        return Action.WARN
    }

    /** 다른 조작(탭, 듣기, 화면 밀기, 길게 누르기)을 하면 두 번째를 기다리지 않는다. */
    fun reset() {
        armedAtMs = null
    }

    companion object {
        const val WINDOW_MS = 3_000L

        const val MSG_WARN = "한 번 더 누르면 씨나리오가 종료돼요."
        const val MSG_EXIT = "씨나리오가 종료돼요."

        /** Settings.Secure "navigation_mode" 값. 0: 버튼 3개, 1: 버튼 2개, 2: 제스처. */
        private val BUTTON_NAVIGATION_MODES = setOf(0, 1)

        /**
         * 한 번에 끌지. TalkBack이 켜져 있고 뒤로 버튼이 있는 내비게이션일 때만 true.
         * [navigationMode]를 읽지 못했으면(null) 두 번 방식으로 본다.
         */
        fun singlePress(talkBack: Boolean, navigationMode: Int?): Boolean =
            talkBack && navigationMode in BUTTON_NAVIGATION_MODES
    }
}

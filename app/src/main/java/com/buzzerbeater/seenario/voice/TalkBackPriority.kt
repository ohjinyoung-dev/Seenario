package com.buzzerbeater.seenario.voice

/**
 * 씨나리오 TTS와 TalkBack 중 누가 먼저 말할지 정하는 규칙. 안드로이드에 의존하지 않아 단위 테스트할 수 있다.
 *
 * - 보통 안내(시작 안내, 묘사, 모드 안내 등): 씨나리오가 우선. TalkBack이 끼어들면 TalkBack을 멈춘다.
 * - 사용법: TalkBack이 우선. 읽는 도중 TalkBack이 말을 시작하면(사용자가 화면 글을 읽게 함) 씨나리오가 멈춘다.
 *   단, 읽기 시작 직후 [GRACE_MS] 안의 TalkBack 말은 화면이 바뀌며 자동으로 나온 말로 보고 TalkBack을 멈춘다.
 */
object TalkBackPriority {

    /** 사용법을 읽기 시작한 뒤 이 시간 안에 TalkBack이 말하면 자동으로 나온 말로 본다. */
    const val GRACE_MS = 1_000L

    /** 씨나리오가 멈추고 TalkBack에 양보해야 하면 true. [elapsedMs]는 지금 문장을 읽기 시작한 뒤 지난 시간. */
    fun shouldYield(yieldToTalkBack: Boolean, elapsedMs: Long): Boolean =
        yieldToTalkBack && elapsedMs >= GRACE_MS
}

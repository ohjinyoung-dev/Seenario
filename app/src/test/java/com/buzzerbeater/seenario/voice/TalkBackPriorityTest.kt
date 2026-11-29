package com.buzzerbeater.seenario.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkBackPriorityTest {

    @Test
    fun `보통 안내는 TalkBack에 양보하지 않는다`() {
        assertFalse(TalkBackPriority.shouldYield(yieldToTalkBack = false, elapsedMs = 0))
        assertFalse(TalkBackPriority.shouldYield(yieldToTalkBack = false, elapsedMs = 10_000))
    }

    @Test
    fun `사용법은 읽기 시작하고 1초가 지나면 TalkBack에 양보한다`() {
        assertTrue(TalkBackPriority.shouldYield(yieldToTalkBack = true, elapsedMs = 1_000))
        assertTrue(TalkBackPriority.shouldYield(yieldToTalkBack = true, elapsedMs = 30_000))
    }

    @Test
    fun `사용법도 읽기 시작 직후의 TalkBack 말은 자동으로 나온 말로 본다`() {
        assertFalse(TalkBackPriority.shouldYield(yieldToTalkBack = true, elapsedMs = 0))
        assertFalse(TalkBackPriority.shouldYield(yieldToTalkBack = true, elapsedMs = 999))
    }
}

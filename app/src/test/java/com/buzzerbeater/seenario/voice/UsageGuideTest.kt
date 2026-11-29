package com.buzzerbeater.seenario.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageGuideTest {

    @Test
    fun `시작 안내는 TalkBack 여부에 맞는 조작을 알린다`() {
        val plain = UsageGuide.greeting(talkBack = false)
        val talkBack = UsageGuide.greeting(talkBack = true)
        assertTrue(plain.startsWith("씨나리오가 준비됐어요."))
        assertTrue(talkBack.startsWith("씨나리오가 준비됐어요."))
        assertTrue(plain.contains("'묘사해줘'") && plain.contains("'사용법'") && plain.contains("1초"))
        assertFalse(plain.contains("두 번 탭"))
        assertTrue(talkBack.contains("두 번 탭") && talkBack.contains("'사용법'"))
    }

    @Test
    fun `사용법은 TalkBack이면 두 손가락 밀기를 안내한다`() {
        val plain = UsageGuide.speech(talkBack = false, speechAvailable = true)
        val talkBack = UsageGuide.speech(talkBack = true, speechAvailable = true)
        assertFalse(plain.contains("두 손가락"))
        assertTrue(talkBack.contains("두 손가락으로 화면을 옆으로"))
        assertTrue(plain.contains("가운데에서 밀어"))
        assertTrue(talkBack.contains("가운데에서 밀어"))
    }

    @Test
    fun `사용법 끝에 TalkBack 여부에 맞게 자세한 사용법 부르는 법을 알린다`() {
        assertTrue(
            UsageGuide.speech(talkBack = false, speechAvailable = true)
                .endsWith("더 궁금하면 화면을 누르고 '자세한 사용법'이라고 말해 주세요."),
        )
        assertTrue(
            UsageGuide.speech(talkBack = true, speechAvailable = true)
                .endsWith("더 궁금하면 화면을 두 번 탭하고 '자세한 사용법'이라고 말해 주세요."),
        )
    }

    @Test
    fun `자세한 사용법은 심화 내용을 읽는다`() {
        val text = UsageGuide.detailedSpeech()
        assertTrue(text.startsWith("자세한 사용법을 알려 드릴게요."))
        assertTrue(text.contains("'다시'") && text.contains("감성 모드"))
        assertFalse(UsageGuide.speech(talkBack = false, speechAvailable = true).contains("'다시'"))
    }

    @Test
    fun `화면 글은 사용법과 자세한 사용법을 줄마다 나눠 담는다`() {
        val lines = UsageGuide.display(talkBack = false, speechAvailable = true).lines()
        assertEquals("사용법", lines.first())
        assertTrue("자세한 사용법" in lines)
        assertTrue(lines.filter { it.isNotEmpty() && !it.endsWith("사용법") }.all { it.startsWith("• ") })
    }

    @Test
    fun `음성 인식을 못 쓰면 말하기 설명과 자세한 사용법을 뺀다`() {
        val text = UsageGuide.speech(talkBack = false, speechAvailable = false)
        assertFalse(text.contains("'묘사해줘'"))
        assertFalse(text.contains("자세한 사용법"))
        assertTrue(text.contains("화면을 누르면 주변을 묘사해"))
        assertFalse(UsageGuide.display(talkBack = false, speechAvailable = false).contains("자세한 사용법"))
    }
}

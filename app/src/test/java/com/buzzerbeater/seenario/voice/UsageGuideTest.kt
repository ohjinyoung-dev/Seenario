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
        assertTrue(plain.contains("'묘사해줘'") && plain.contains("궁금한 걸") && plain.contains("'사용법'"))
        assertFalse(plain.contains("두 번 탭"))
        assertFalse(plain.contains("한 번 탭"))
        assertTrue(talkBack.contains("두 번 탭") && talkBack.contains("궁금한 걸") && talkBack.contains("'사용법'"))
        // TalkBack은 처음에 화면 가운데를 골라야 두 번 탭이 듣기 버튼에 간다.
        assertTrue(talkBack.contains("먼저 화면 가운데를 한 번 탭해 주세요."))
        // 마이크가 켜졌다는 알림(진동) 뒤에 말하라고 알린다.
        assertTrue(plain.contains("화면을 누르고 알림이 오면 '묘사해줘'"))
        assertTrue(talkBack.contains("두 번 탭하고 알림이 오면 '묘사해줘'"))
    }

    @Test
    fun `화면 힌트는 질문하기와 길게 누르기, 사용법 부르는 법을 담는다`() {
        val plain = UsageGuide.hint(talkBack = false, speechAvailable = true)
        val talkBack = UsageGuide.hint(talkBack = true, speechAvailable = true)
        assertTrue(plain.contains("궁금한 걸") && plain.contains("길게 누르면") && plain.contains("'사용법'"))
        assertFalse(plain.contains("두 번 탭"))
        assertTrue(talkBack.contains("궁금한 걸") && talkBack.contains("두 번 탭하고 누르고 있으면") && talkBack.contains("'사용법'"))
    }

    @Test
    fun `익숙한 사용자에게는 시작 안내를 첫 문장만 읽는다`() {
        assertEquals("씨나리오가 준비됐어요.", UsageGuide.greeting(talkBack = false, familiar = true))
        assertEquals("씨나리오가 준비됐어요.", UsageGuide.greeting(talkBack = true, familiar = true))
    }

    @Test
    fun `익숙한 사용자의 힌트 글은 처음이시면 문장만 뺀다`() {
        for (talkBack in listOf(false, true)) {
            val first = UsageGuide.hint(talkBack, speechAvailable = true, familiar = false)
            val familiar = UsageGuide.hint(talkBack, speechAvailable = true, familiar = true)
            assertTrue(first.endsWith("처음이시면 '사용법'이라고 말해 보세요."))
            assertFalse(familiar.contains("처음이시면"))
            assertEquals(first.removeSuffix(" 처음이시면 '사용법'이라고 말해 보세요."), familiar)
        }
    }

    @Test
    fun `사용법은 TalkBack이면 두 손가락 밀기를 안내한다`() {
        val plain = UsageGuide.speech(talkBack = false, speechAvailable = true)
        val talkBack = UsageGuide.speech(talkBack = true, speechAvailable = true)
        assertFalse(plain.contains("두 손가락"))
        assertTrue(plain.contains("가운데에서 옆으로 밀면 모드가 바뀌어요."))
        assertTrue(talkBack.contains("두 손가락으로 가운데에서 옆으로 밀면 모드가 바뀌어요."))
        // 사용법을 말로 불렀다면 이미 두 번 탭할 줄 아니까 포커스 안내는 시작 안내에만 둔다.
        assertFalse(talkBack.contains("한 번 탭"))
    }

    @Test
    fun `사용법 끝에 TalkBack 여부에 맞게 자세한 사용법 부르는 법을 알린다`() {
        assertTrue(
            UsageGuide.speech(talkBack = false, speechAvailable = true)
                .endsWith("더 알고 싶으면 '자세한 사용법'이라고 말해 주세요."),
        )
        assertTrue(
            UsageGuide.speech(talkBack = true, speechAvailable = true)
                .endsWith("더 알고 싶으면 두 번 탭하고 '자세한 사용법'이라고 말해 주세요."),
        )
    }

    @Test
    fun `자세한 사용법은 질문 예시와 모드, 사용법 다시 듣기를 읽는다`() {
        val plain = UsageGuide.detailedSpeech(talkBack = false)
        val talkBack = UsageGuide.detailedSpeech(talkBack = true)
        assertTrue(plain.startsWith("자세한 사용법을 알려 드릴게요."))
        assertTrue(plain.contains("'앞에 뭐가 있어?'") && plain.contains("감성 모드") && plain.contains("'환경음 켜'"))
        assertTrue(plain.contains("'자세히 묘사해줘'") && plain.contains("'절전 모드 켜'"))
        // 지켜보기 모드(가칭): 다섯 가지 모드, 켜는 말과 끄는 말
        assertTrue(plain.contains("모드는 다섯 가지예요.") && plain.contains("'지켜봐줘'") && plain.contains("'그만 봐'"))
        assertTrue(plain.contains("다녀간 곳과 들려주신 이야기를 글로 기억해요.") && plain.contains("'기억 지워줘'"))
        assertTrue(plain.contains("'보내줘'라고 하면 방금 들은 묘사를 사진과 함께 엽서로 보낼 수 있어요."))
        assertTrue(plain.contains("'카톡으로 보내줘'라고 하면 카카오톡에서 친구를 바로 고를 수 있어요."))
        // 버즈 대화 감지 안내는 자세한 사용법에만, 화면 글에도 나온다.
        assertTrue(plain.contains(UsageGuide.BUDS_VOICE_DETECT) && talkBack.contains(UsageGuide.BUDS_VOICE_DETECT))
        assertFalse(UsageGuide.speech(talkBack = false, speechAvailable = true).contains("버즈"))
        assertTrue(UsageGuide.display(talkBack = false, speechAvailable = true).contains("• ${UsageGuide.BUDS_VOICE_DETECT}"))
        // 기억 안내는 자세한 사용법에만 둔다.
        assertFalse(UsageGuide.speech(talkBack = false, speechAvailable = true).contains("기억"))
        assertTrue(plain.endsWith("가운데에서 위아래로 밀면 사용법을 다시 들을 수 있어요."))
        assertFalse(plain.contains("두 손가락"))
        assertTrue(talkBack.endsWith("두 손가락으로 가운데에서 위아래로 밀면 사용법을 다시 들을 수 있어요."))
        // 질문 예시는 자세한 사용법에만 둔다.
        assertFalse(UsageGuide.speech(talkBack = false, speechAvailable = true).contains("'앞에 뭐가 있어?'"))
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

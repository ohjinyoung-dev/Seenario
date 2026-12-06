package com.buzzerbeater.seenario.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    private fun assertCommand(expected: VoiceCommand, text: String) =
        assertEquals("\"$text\"", expected, CommandParser.parse(text))

    @Test
    fun share() {
        assertCommand(VoiceCommand.SHARE, "보내줘")
        assertCommand(VoiceCommand.SHARE, "이거 보내 줘")
        assertCommand(VoiceCommand.SHARE, "공유해줘")
        assertCommand(VoiceCommand.SHARE, "공유해 주세요")
        assertCommand(VoiceCommand.SHARE, "이 순간 엄마한테 보내줄래")
        // "풍경", "묘사", "다시"가 있어도 공유가 먼저다.
        assertCommand(VoiceCommand.SHARE, "이 풍경 엄마한테 보내줘")
        assertCommand(VoiceCommand.SHARE, "다시 보내줘")
        assertCommand(VoiceCommand.SHARE_TEXT_ONLY, "글만 보내줘")
        assertCommand(VoiceCommand.SHARE_TEXT_ONLY, "사진 없이 보내줘")
        assertCommand(VoiceCommand.SHARE_TEXT_ONLY, "사진 빼고 공유해줘")
        assertCommand(VoiceCommand.SHARE_TEXT_ONLY, "묘사만 보내 줘")
        // 끝이 부탁하는 말이 아니면 명령이 아니다.
        assertCommand(VoiceCommand.UNKNOWN, "사진 보내도 돼")
        assertCommand(VoiceCommand.UNKNOWN, "보내면 누가 받아")
        assertCommand(VoiceCommand.DESCRIBE, "이 풍경 보내기 전에 묘사해줘")
    }

    @Test
    fun kakaoShare() {
        // 카톡으로 보내 달라는 말도 공유 명령이고, 글만 보내기도 함께 알아듣는다.
        assertCommand(VoiceCommand.SHARE, "카톡으로 보내줘")
        assertCommand(VoiceCommand.SHARE, "카카오톡으로 공유해줘")
        assertCommand(VoiceCommand.SHARE_TEXT_ONLY, "카톡으로 글만 보내줘")
        assertTrue(CommandParser.isKakaoShare("카톡으로 보내줘"))
        assertTrue(CommandParser.isKakaoShare("카카오톡으로 공유해 주세요"))
        assertTrue(CommandParser.isKakaoShare("까톡으로 보내줘"))
        assertFalse(CommandParser.isKakaoShare("보내줘"))
        assertFalse(CommandParser.isKakaoShare(null))
    }

    @Test
    fun forgetMemories() {
        assertCommand(VoiceCommand.FORGET_MEMORIES, "기억 지워줘")
        assertCommand(VoiceCommand.FORGET_MEMORIES, "기억을 지워 줘")
        assertCommand(VoiceCommand.FORGET_MEMORIES, "기억 다 지워")
        assertCommand(VoiceCommand.FORGET_MEMORIES, "기억을 모두 삭제해줘")
        assertCommand(VoiceCommand.FORGET_MEMORIES, "기억 전부 없애줘")
        // 질문이나 다른 꼴은 명령이 아니다(에이전트로).
        assertCommand(VoiceCommand.UNKNOWN, "기억 지우면 어떻게 돼")
        assertCommand(VoiceCommand.UNKNOWN, "기억 지워도 돼?")
        assertCommand(VoiceCommand.UNKNOWN, "내가 여기 온 거 기억해?")
        assertCommand(VoiceCommand.UNKNOWN, "이거 기억해줘")
    }

    @Test
    fun describeModes() {
        // 기본 모드(= 심플 모드)
        assertCommand(VoiceCommand.SOUND_OFF, "기본 모드")
        assertCommand(VoiceCommand.SOUND_OFF, "심플 모드")
        assertCommand(VoiceCommand.SOUND_OFF, "심플 모드로 바꿔줘")
        assertCommand(VoiceCommand.SOUND_OFF, "간단 모드")
        // 감성 모드
        assertCommand(VoiceCommand.EMOTIONAL_MODE, "감성 모드")
        assertCommand(VoiceCommand.EMOTIONAL_MODE, "감성모드로 바꿔줘")
        // 길이를 말하며 묘사 요청
        assertCommand(VoiceCommand.BRIEF_DESCRIBE, "간단하게 묘사해줘")
        assertCommand(VoiceCommand.BRIEF_DESCRIBE, "간단히 묘사해 줘")
        assertCommand(VoiceCommand.BRIEF_DESCRIBE, "짧게 말해줘")
        assertCommand(VoiceCommand.DETAILED_DESCRIBE, "자세히 묘사해줘")
        assertCommand(VoiceCommand.DETAILED_DESCRIBE, "자세하게 말해 줘")
        // "간단"만 있는 말은 명령이 아니다.
        assertCommand(VoiceCommand.UNKNOWN, "간단한 질문 하나 있어")
    }

    @Test
    fun describe() {
        assertCommand(VoiceCommand.DESCRIBE, "지금 풍경 묘사해줘")
        assertCommand(VoiceCommand.DESCRIBE, "묘사해 줘")
        assertCommand(VoiceCommand.DESCRIBE, "주변에 뭐 있어")
        assertCommand(VoiceCommand.DESCRIBE, "뭐가 보여?")
        assertCommand(VoiceCommand.DESCRIBE, "뭐가보여")
    }

    @Test
    fun soundOnAndOff() {
        assertCommand(VoiceCommand.SOUND_ON, "소리 켜줘")
        assertCommand(VoiceCommand.SOUND_ON, "소리켜")
        assertCommand(VoiceCommand.SOUND_MUSIC, "배경음 틀어줘")
        assertCommand(VoiceCommand.SOUND_OFF, "소리 꺼줘")
        assertCommand(VoiceCommand.SOUND_OFF, "소리 끄기")
        assertCommand(VoiceCommand.SOUND_OFF, "배경음 꺼")
        assertCommand(VoiceCommand.SOUND_OFF, "환경음 꺼줘")
    }

    @Test
    fun basicMode_isSoundOff() {
        assertCommand(VoiceCommand.SOUND_OFF, "기본 모드")
        assertCommand(VoiceCommand.SOUND_OFF, "기본 모드로 가줘")
        assertCommand(VoiceCommand.SOUND_OFF, "기본 모드로 돌아가")
        assertCommand(VoiceCommand.SOUND_OFF, "기본으로")
        assertCommand(VoiceCommand.SOUND_OFF, "소리 없이")
        assertCommand(VoiceCommand.SOUND_OFF, "조용히")
        assertCommand(VoiceCommand.SOUND_OFF, "소리 꺼")
    }

    @Test
    fun quietAndBasic_asCommand_isSoundOff() {
        assertCommand(VoiceCommand.SOUND_OFF, "조용히 해줘")
        assertCommand(VoiceCommand.SOUND_OFF, "조용히 해")
        assertCommand(VoiceCommand.SOUND_OFF, "조용히 해 주세요.")
        assertCommand(VoiceCommand.SOUND_OFF, "좀 조용히 해줘")
        assertCommand(VoiceCommand.SOUND_OFF, "기본으로 돌아가")
        assertCommand(VoiceCommand.SOUND_OFF, "기본으로 바꿔줘")
        assertCommand(VoiceCommand.SOUND_OFF, "기본으로 가줘")
    }

    @Test
    fun quietAndBasic_inQuestion_goesToAgent() {
        assertCommand(VoiceCommand.UNKNOWN, "여기 조용히 해야 하는 곳이야?")
        assertCommand(VoiceCommand.UNKNOWN, "조용히 해야 해?")
        assertCommand(VoiceCommand.UNKNOWN, "조용히 해줘?")
        assertCommand(VoiceCommand.UNKNOWN, "사람들이 조용히 이야기하고 있어?")
        assertCommand(VoiceCommand.UNKNOWN, "기본으로 뭐가 있어?")
        assertCommand(VoiceCommand.UNKNOWN, "여기는 기본으로 시끄러운 곳이야?")
    }

    @Test
    fun turnOnByModeName() {
        assertCommand(VoiceCommand.SOUND_AMBIENT, "환경음 켜")
        assertCommand(VoiceCommand.SOUND_AMBIENT, "환경음 켜줘")
        assertCommand(VoiceCommand.SOUND_MUSIC, "배경음 켜")
        assertCommand(VoiceCommand.SOUND_MUSIC, "배경음 켜 줘")
        assertCommand(VoiceCommand.SOUND_ON, "소리 켜")
    }

    @Test
    fun soundModes() {
        assertCommand(VoiceCommand.SOUND_AMBIENT, "환경음 모드")
        assertCommand(VoiceCommand.SOUND_AMBIENT, "환경음 모드로 바꿔줘")
        assertCommand(VoiceCommand.SOUND_MUSIC, "배경음 모드")
        assertCommand(VoiceCommand.SOUND_MUSIC, "배경음모드 켜줘")
    }

    @Test
    fun phoneCommands() {
        assertCommand(VoiceCommand.OPEN_SETTINGS, "설정 열어줘")
        assertCommand(VoiceCommand.OPEN_SETTINGS, "설정 화면 보여줘")
        assertCommand(VoiceCommand.RESET, "처음부터")
        assertCommand(VoiceCommand.RESET, "처음부터 다시 하자")
        assertCommand(VoiceCommand.REPEAT, "다시")
    }

    @Test
    fun conversation_isUnknown() {
        // 휴대폰 명령이 아닌 말은 UNKNOWN → 에이전트에 대화로 보낸다.
        assertCommand(VoiceCommand.UNKNOWN, "여기 앉을 자리 있어?")
        assertCommand(VoiceCommand.UNKNOWN, "앞에 사람이 많아?")
    }

    @Test
    fun saveAndRepeat() {
        assertCommand(VoiceCommand.SAVE, "이거 저장해줘")
        assertCommand(VoiceCommand.REPEAT, "다시 말해줘")
        assertCommand(VoiceCommand.REPEAT, "한 번 더")
        assertCommand(VoiceCommand.REPEAT, "한번 더 들려줘")
    }

    @Test
    fun priority() {
        assertCommand(VoiceCommand.SAVE, "묘사 저장해줘")
        assertCommand(VoiceCommand.DESCRIBE, "다시 묘사해줘")
        assertCommand(VoiceCommand.SOUND_OFF, "배경음 꺼줘")
    }

    @Test
    fun unknown() {
        assertCommand(VoiceCommand.UNKNOWN, "")
        assertCommand(VoiceCommand.UNKNOWN, "   ")
        assertCommand(VoiceCommand.UNKNOWN, "오늘 날씨 어때")
    }

    @Test
    fun candidates_pickFirstKnown() {
        assertEquals(VoiceCommand.DESCRIBE, CommandParser.parse(listOf("뭐 사줘", "묘사해줘")))
        assertEquals(VoiceCommand.SAVE, CommandParser.parse(listOf("저장", "묘사")))
        assertEquals(VoiceCommand.UNKNOWN, CommandParser.parse(listOf("안녕", "고마워")))
        assertEquals(VoiceCommand.UNKNOWN, CommandParser.parse(emptyList()))
    }
    @Test
    fun powerSave() {
        assertCommand(VoiceCommand.POWER_SAVE_ON, "절전 모드 켜")
        assertCommand(VoiceCommand.POWER_SAVE_ON, "절전 모드로 바꿔줘")
        assertCommand(VoiceCommand.POWER_SAVE_ON, "배터리 절약 모드")
        assertCommand(VoiceCommand.POWER_SAVE_OFF, "절전 모드 꺼")
        assertCommand(VoiceCommand.POWER_SAVE_OFF, "절전 모드 꺼줘")
        assertCommand(VoiceCommand.POWER_SAVE_OFF, "절전 모드 끄기")
        assertCommand(VoiceCommand.POWER_SAVE_OFF, "절약 모드 해제")
        assertCommand(VoiceCommand.POWER_SAVE_OFF, "절전 모드 그만")
    }

    @Test
    fun powerSave_doesNotChangeOtherCommands() {
        assertCommand(VoiceCommand.SOUND_OFF, "소리 꺼")
        assertCommand(VoiceCommand.SOUND_OFF, "기본 모드")
        assertCommand(VoiceCommand.SOUND_AMBIENT, "환경음 모드")
        assertCommand(VoiceCommand.DESCRIBE, "묘사해줘")
    }

    @Test
    fun usage() {
        assertCommand(VoiceCommand.USAGE, "사용법")
        assertCommand(VoiceCommand.USAGE, "사용법 알려줘")
        assertCommand(VoiceCommand.USAGE, "도움말")
        assertCommand(VoiceCommand.USAGE, "사용 설명 해줘")
        assertCommand(VoiceCommand.USAGE, "절전 모드 사용법")
    }

    @Test
    fun usage_notForPhotoQuestions() {
        assertCommand(VoiceCommand.UNKNOWN, "이거 설명해줘")
        assertCommand(VoiceCommand.UNKNOWN, "이거 어떻게 써")
    }

    @Test
    fun usageDetailed() {
        assertCommand(VoiceCommand.USAGE_DETAILED, "자세한 사용법")
        assertCommand(VoiceCommand.USAGE_DETAILED, "자세한 사용법 알려줘")
        assertCommand(VoiceCommand.USAGE_DETAILED, "사용법 자세히 말해줘")
        assertCommand(VoiceCommand.USAGE_DETAILED, "자세한 도움말")
        assertCommand(VoiceCommand.DETAILED_DESCRIBE, "자세히 말해줘")
    }

    @Test
    fun watchMode() {
        assertCommand(VoiceCommand.WATCH_MODE, "지켜봐줘")
        assertCommand(VoiceCommand.WATCH_MODE, "지켜 봐 줘")
        assertCommand(VoiceCommand.WATCH_MODE, "지켜보기 모드")
        assertCommand(VoiceCommand.WATCH_MODE, "지켜보기 모드로 바꿔줘")
        // "주변"이 있어도 묘사가 아니라 지켜보기
        assertCommand(VoiceCommand.WATCH_MODE, "주변 지켜봐 줘")
        // 물음표가 있으면 질문이라 에이전트로 보낸다.
        assertCommand(VoiceCommand.UNKNOWN, "지켜보기 모드가 뭐야?")
    }

    @Test
    fun watchStop() {
        assertCommand(VoiceCommand.WATCH_STOP, "그만 봐")
        assertCommand(VoiceCommand.WATCH_STOP, "이제 그만 봐도 돼")
        assertCommand(VoiceCommand.WATCH_STOP, "그만 보자")
        assertCommand(VoiceCommand.WATCH_STOP, "지켜보기 꺼")
        assertCommand(VoiceCommand.WATCH_STOP, "지켜보기 그만해")
        assertCommand(VoiceCommand.WATCH_STOP, "지켜보는 거 끝내줘")
        // 절전 끄기의 "그만"과 겹치지 않는다(절전이 먼저).
        assertCommand(VoiceCommand.POWER_SAVE_OFF, "절전 모드 그만")
    }
}

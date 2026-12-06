package com.buzzerbeater.seenario.voice

/** 음성으로 인식한 문장을 분류한 결과. UNKNOWN은 휴대폰 명령이 아니라서 에이전트로 보낸다. */
enum class VoiceCommand {
    DESCRIBE,
    SOUND_ON,
    SOUND_OFF,
    /** 환경음 모드(ambient)로 바꾸기. */
    SOUND_AMBIENT,
    /** 배경음 모드(music)로 바꾸기. */
    SOUND_MUSIC,
    /** 감성 모드(소리 없이 3~4문장 감성 묘사)로 바꾸기. 묘사는 하지 않는다. */
    EMOTIONAL_MODE,
    /** "간단하게 묘사해줘" 등. 기본 모드(1~2문장)가 아니면 기본 모드로 바꾸고 바로 묘사한다. */
    BRIEF_DESCRIBE,
    /** "자세히 묘사해줘" 등. 기본 모드면 감성 모드로 바꾸고 바로 자세히 묘사한다. */
    DETAILED_DESCRIBE,
    /** 앱 설정(시스템 앱 정보) 화면 열기. */
    OPEN_SETTINGS,
    /** 대화 기록 초기화. */
    RESET,
    SAVE,
    REPEAT,
    /** 절전 모드 켜기(미리보기 끄기, 사진은 요청할 때만). */
    POWER_SAVE_ON,
    /** 절전 모드 끄기. */
    POWER_SAVE_OFF,
    /** "기억 지워줘": 다녀간 곳과 들려준 이야기 기억(memories, 프로필 요약)을 확인 없이 모두 지운다. */
    FORGET_MEMORIES,
    /** "보내줘", "공유해줘": 마지막 묘사의 순간(사진 + 글)을 엽서로 공유한다. 사진 검사에 걸리면 보내지 않는다. */
    SHARE,
    /** "글만 보내줘", "사진 없이 보내줘": 마지막 묘사를 사진 없이 글 엽서로 공유한다. */
    SHARE_TEXT_ONLY,
    /** 사용법 듣기("사용법", "도움말", "사용 설명"). 핵심 조작만 짧게. */
    USAGE,
    /** 자세한 사용법 듣기("자세한 사용법"). 질문, 모드 설명, 말로 하는 명령 같은 심화 내용. */
    USAGE_DETAILED,
    /** "지켜봐줘", "지켜보기 모드": 지켜보기 모드(가칭)로 바꾸기. 장면이 달라질 때만 한 문장으로 알린다. */
    WATCH_MODE,
    /** "그만 봐", "지켜보기 꺼": 지켜보기를 끝내고 기본 모드로 돌아가기. */
    WATCH_STOP,
    UNKNOWN,
}

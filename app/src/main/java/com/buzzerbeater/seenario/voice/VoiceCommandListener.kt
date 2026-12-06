package com.buzzerbeater.seenario.voice

import com.buzzerbeater.seenario.agent.SoundMode

/**
 * 음성 모듈이 다른 모듈(에이전트, 카메라 등)에 명령을 전달하는 통로.
 * 항상 메인 스레드에서 호출된다.
 */
interface VoiceCommandListener {
    /** 말을 알아들었을 때(명령이든 질문이든) 명령을 처리하기 전에 호출된다. 사용자가 누르고 말하기를 해냈다는 신호. */
    fun onVoiceInputRecognized() {}

    /** 듣기를 시작했을 때(화면 탭, 이어폰 버튼, 질문 뒤 대답 듣기) 호출된다. */
    fun onListeningStarted() {}

    /** 듣기 직전 알림음을 낼 때 호출된다(마이크는 잠시 뒤 켜진다). 진동처럼 함께 줄 알림을 여기서 준다. */
    fun onListenCue() {}

    /**
     * 사용자가 "묘사해줘"라고 말했거나, 음성 인식을 못 쓰는 기기에서 화면을 탭했을 때 호출된다.
     * [heard]는 인식한 문장(없으면 null).
     */
    fun onDescribeRequested(heard: String? = null)

    /** 사용자가 "다시 들려줘"라고 말했을 때 호출된다. */
    fun onRepeatRequested() {}

    /** 휴대폰 명령이 아닌 말. 에이전트에 대화로 보낸다. */
    fun onSpeechInput(text: String) {}

    /** "환경음 모드" / "배경음 모드" / "소리 꺼". */
    fun onSoundModeRequested(mode: SoundMode) {}

    /** "감성 모드": 감성 모드(소리 없이 3~4문장 묘사)로 바꾼다. */
    fun onEmotionalModeRequested() {}

    /** "지켜봐줘": 지켜보기 모드(가칭)로 바꾼다. 장면이 달라질 때만 한 문장으로 알린다. */
    fun onWatchModeRequested() {}

    /** "그만 봐": 지켜보기를 끝내고 기본 모드로 돌아간다. */
    fun onWatchStopRequested() {}

    /**
     * "간단하게 묘사해줘"([detailed] = false) / "자세히 묘사해줘"(true).
     * 필요하면 기본 모드 / 감성 모드로 바꾸고 바로 묘사한다. [heard]는 인식한 문장.
     */
    fun onDescribeWithDetailRequested(detailed: Boolean, heard: String? = null) {}

    /** "소리 켜": 마지막으로 쓴 모드(없으면 환경음)로 켠다. */
    fun onSoundOnRequested() {}

    /** "사용법" / "도움말" / "사용 설명": 사용법을 읽고 화면에 띄운다. */
    fun onUsageRequested() {}

    /** "자세한 사용법": 심화 내용을 읽고 화면에 사용법을 띄운다. */
    fun onDetailedUsageRequested() {}

    /** "설정 열어줘". */
    fun onOpenSettingsRequested() {}

    /** "처음부터": 대화 기록을 지운다. */
    fun onResetRequested() {}

    /** "기억 지워줘": 기억을 모두 지운다(말 자체가 분명한 의도라 다시 묻지 않는다). */
    fun onForgetMemoriesRequested() {}

    /**
     * "보내줘"([textOnly] = false) / "글만 보내줘"(true): 마지막 묘사를 엽서로 공유한다.
     * [kakao]("카톡으로 보내줘")면 공유 창 없이 카카오톡으로 바로 보낸다.
     */
    fun onShareRequested(textOnly: Boolean, kakao: Boolean = false) {}

    /** "절전 모드 켜"([on] = true) / "절전 모드 꺼"(false). */
    fun onPowerSaveRequested(on: Boolean) {}
}

package com.buzzerbeater.seenario.voice

/**
 * 시작 안내와 사용법 문구. 안드로이드에 의존하지 않아 단위 테스트할 수 있다.
 *
 * - 사용법("사용법", 세로 스와이프): 핵심 조작만 짧게 읽는다. 끝에 '자세한 사용법'을 부르는 법을 알려 준다
 *   (설명이 끝나도 음성 인식을 저절로 켜지 않는다. 사용자가 모르는 사이에 다른 말이 들어갈 수 있어서).
 * - 자세한 사용법("자세한 사용법"): 질문, 모드 설명, 말로 하는 명령 같은 심화 내용을 읽는다.
 * - 화면 글은 둘 다 사용법과 자세한 사용법을 모두 띄운다. TalkBack 사용자는 필요한 줄만 골라 들을 수 있다.
 *
 * TalkBack(터치 탐색)이 켜져 있으면 조작이 달라서(두 번 탭, 두 손가락 밀기) 문구를 나눈다.
 * TalkBack 여부는 읽는 순간에 확인해서 넘긴다(앱을 쓰다가 TalkBack을 켜고 꺼도 다음 안내부터 맞게 나온다).
 * 음성 인식을 못 쓰는 기기([speechAvailable] = false)는 탭하면 바로 묘사하므로 말하기 설명을 뺀다.
 */
object UsageGuide {

    /**
     * 음성 인식을 쓰는 기기의 시작 안내.
     * TalkBack에서 두 번 탭은 포커스가 있는 항목을 누르므로, 처음에 화면 가운데를 한 번 탭해 고르게 한다
     * (사용법을 말로 불렀다면 이미 할 줄 아는 것이라 사용법에는 넣지 않는다).
     * 익숙한 사용자([familiar], [GuideFamiliarity])에게는 앱을 켤 때마다 듣지 않도록 첫 문장만 읽는다.
     * "알림이 오면": 듣기 직전 알림(알림음 + 진동) 뒤에 말하라는 뜻. 처음 사용자 안내에만 넣는다.
     */
    fun greeting(talkBack: Boolean, familiar: Boolean = false): String = when {
        familiar -> GREETING_READY
        talkBack -> "$GREETING_READY 먼저 화면 가운데를 한 번 탭해 주세요. " +
            "그다음 두 번 탭하고 알림이 오면 '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요. $FIRST_TIME"
        else -> "$GREETING_READY 화면을 누르고 알림이 오면 '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요. $FIRST_TIME"
    }

    /**
     * 아무 결과도 없을 때 화면 아래쪽에 보이는 짧은 안내.
     * 계속 떠 있는 글이라 시작 안내(소리)와 달리 길게 누르기까지 조작 요약을 담는다.
     * 익숙한 사용자([familiar])에게는 "처음이시면" 문장만 뺀다(오랜만에 켰을 때 조작을 찾는 곳이라 요약은 남긴다).
     */
    fun hint(talkBack: Boolean, speechAvailable: Boolean, familiar: Boolean = false): String {
        if (!speechAvailable) {
            return if (talkBack) "화면을 두 번 탭하면 주변을 묘사해 드려요." else "화면을 누르면 주변을 묘사해 드려요."
        }
        val summary = if (talkBack) {
            "화면을 두 번 탭하고 '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요. 두 번 탭하고 누르고 있으면 바로 묘사해요."
        } else {
            "화면을 누르고 '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요. 길게 누르면 바로 묘사해요."
        }
        return if (familiar) summary else "$summary $FIRST_TIME"
    }

    /** 사용법(짧게)을 TTS로 읽을 문장. */
    fun speech(talkBack: Boolean, speechAvailable: Boolean): String =
        (listOf("사용법을 알려 드릴게요.") + basicLines(talkBack, speechAvailable)).joinToString(" ")

    /** 자세한 사용법을 TTS로 읽을 문장. */
    fun detailedSpeech(talkBack: Boolean): String =
        (listOf("자세한 사용법을 알려 드릴게요.") + detailedLines(talkBack)).joinToString(" ")

    /**
     * 사용법을 화면에 띄울 글. 사용법과 자세한 사용법을 모두 담고,
     * TalkBack에서 한 줄씩 넘겨 들을 수 있게 줄을 나눈다.
     */
    fun display(talkBack: Boolean, speechAvailable: Boolean): String = buildList {
        add("사용법")
        basicLines(talkBack, speechAvailable).forEach { add("• $it") }
        if (speechAvailable) {
            add("")
            add("자세한 사용법")
            detailedLines(talkBack).forEach { add("• $it") }
        }
    }.joinToString("\n")

    /**
     * 사용법(짧게): 할 수 있는 일과 하는 법만 담는다. 묘사와 질문, 길게 누르기, 모드가 있다는 것.
     * 화면 가장자리는 OS 제스처가 먼저 가져가므로 "가운데에서" 밀라고 한다.
     */
    private fun basicLines(talkBack: Boolean, speechAvailable: Boolean): List<String> = buildList {
        val swipe = if (talkBack) "두 손가락으로 가운데에서" else "가운데에서"
        if (speechAvailable) {
            val tap = if (talkBack) "화면을 두 번 탭하고" else "화면을 누르고"
            add("$tap '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요.")
            add(if (talkBack) "두 번 탭하고 누르고 있으면 바로 묘사해요." else "길게 누르면 바로 묘사해요.")
        } else {
            add(if (talkBack) "화면을 두 번 탭하면 주변을 묘사해 드려요." else "화면을 누르면 주변을 묘사해 드려요.")
        }
        add("$swipe 옆으로 밀면 모드가 바뀌어요.")
        if (speechAvailable) {
            add(if (talkBack) "더 알고 싶으면 두 번 탭하고 '자세한 사용법'이라고 말해 주세요." else "더 알고 싶으면 '자세한 사용법'이라고 말해 주세요.")
        }
    }

    private const val GREETING_READY = "씨나리오가 준비됐어요."
    private const val FIRST_TIME = "처음이시면 '사용법'이라고 말해 보세요."

    /**
     * 갤럭시 버즈의 '대화 감지'가 켜져 있으면 버즈 탭이 앱으로 오지 않고 버즈에서만 처리된다
     * (예: 생각하는 중에 버즈를 탭해도 끊고 듣지 않고 앞 묘사가 나옴). 앱에서 제어할 수 없어 끄기를 권장만 한다.
     * 버즈를 안 쓰는 사람도 듣게 되므로 자세한 사용법에만 짧게 둔다.
     */
    /**
     * 지켜보기 모드(장면이 달라질 때만 알림)의 이름. 가칭이라 여기서만 바꾼다(화면의 "… 모드" 이름도 이걸 쓴다).
     * 안내 문장에서 "…는"으로 이어지므로 받침 없는 이름이 자연스럽다.
     */
    const val WATCH_MODE_NAME = "지켜보기"

    const val BUDS_VOICE_DETECT = "갤럭시 버즈를 쓰시면 버즈 설정에서 '대화 감지'를 끄는 걸 권장해요."

    /** 자세한 사용법: 질문 예시, 모드 종류(다섯 가지)와 바꾸는 말, 절전 모드, 기억과 지우는 말, 엽서 보내기(카톡으로 바로), 버즈 대화 감지, 사용법을 다시 부르는 밀기. */
    private fun detailedLines(talkBack: Boolean): List<String> = listOf(
        "'앞에 뭐가 있어?', '여기 분위기 어때?'처럼 물어볼 수 있고, 이어서 물어봐도 돼요.",
        "모드는 다섯 가지예요. 기본은 짧게, 감성은 자세히 묘사해요. " +
            "${WATCH_MODE_NAME}는 폰을 세워 둔 동안 앞이 달라질 때만 알려 드려요. " +
            "환경음은 분위기에 맞는 소리를, 배경음은 음악을 함께 틀어요.",
        "'감성 모드', '지켜봐줘', '환경음 켜', '소리 꺼'처럼 말해도 바뀌어요. ${WATCH_MODE_NAME}는 '그만 봐'라고 하면 끝나요.",
        "'자세히 묘사해줘'라고 하면 감성 모드로, '간단하게 묘사해줘'라고 하면 기본 모드로 바꿔서 묘사해요.",
        "'절전 모드 켜'라고 하면 배터리를 아껴요.",
        "다녀간 곳과 들려주신 이야기를 글로 기억해요. '기억 지워줘'라고 하면 모두 지워요.",
        "'보내줘'라고 하면 방금 들은 묘사를 사진과 함께 엽서로 보낼 수 있어요.",
        "'카톡으로 보내줘'라고 하면 카카오톡에서 친구를 바로 고를 수 있어요.",
        BUDS_VOICE_DETECT,
        (if (talkBack) "두 손가락으로 가운데에서" else "가운데에서") + " 위아래로 밀면 사용법을 다시 들을 수 있어요.",
    )
}

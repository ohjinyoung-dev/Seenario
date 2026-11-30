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

    /** 음성 인식을 쓰는 기기의 시작 안내. */
    fun greeting(talkBack: Boolean): String = if (talkBack) {
        "씨나리오가 준비됐어요. 화면을 두 번 탭하고 '묘사해줘'나 '사용법'이라고 말해 보세요. " +
            "두 번 탭하고 누르고 있으면 바로 묘사해 드려요."
    } else {
        "씨나리오가 준비됐어요. 화면을 누르고 '묘사해줘'나 '사용법'이라고 말해 보세요. " +
            "화면을 1초 동안 길게 누르면 바로 묘사해 드려요."
    }

    /** 아무 결과도 없을 때 화면 아래쪽에 보이는 짧은 안내. */
    fun hint(talkBack: Boolean, speechAvailable: Boolean): String = when {
        !speechAvailable -> if (talkBack) "화면을 두 번 탭하면 주변을 묘사해 드려요." else "화면을 누르면 주변을 묘사해 드려요."
        talkBack -> "화면을 두 번 탭하고 '묘사해줘'나 '사용법'이라고 말해 주세요. 두 번 탭하고 누르고 있으면 바로 묘사해 드려요."
        else -> "화면을 누르고 '묘사해줘'나 '사용법'이라고 말해 주세요. 1초 동안 길게 누르면 바로 묘사해 드려요."
    }

    /** 사용법(짧게)을 TTS로 읽을 문장. */
    fun speech(talkBack: Boolean, speechAvailable: Boolean): String =
        (listOf("사용법을 알려 드릴게요.") + basicLines(talkBack, speechAvailable)).joinToString(" ")

    /** 자세한 사용법을 TTS로 읽을 문장. */
    fun detailedSpeech(): String = (listOf("자세한 사용법을 알려 드릴게요.") + DETAILED_LINES).joinToString(" ")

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
            DETAILED_LINES.forEach { add("• $it") }
        }
    }.joinToString("\n")

    private fun basicLines(talkBack: Boolean, speechAvailable: Boolean): List<String> = buildList {
        val tap = if (talkBack) "화면을 두 번 탭하고" else "화면을 누르고"
        val swipe = if (talkBack) "두 손가락으로 화면을" else "화면을"
        if (talkBack) add("화면 가운데를 한 번 눌러 고른 뒤 두 번 탭해 주세요.")
        if (speechAvailable) {
            add("$tap 말하면 들어요. '묘사해줘'라고 하면 주변을 묘사해 드려요.")
            add(if (talkBack) "두 번 탭하고 누르고 있으면 말하지 않아도 바로 묘사해요." else "화면을 1초 동안 길게 누르면 말하지 않아도 바로 묘사해요.")
        } else {
            add(if (talkBack) "화면을 두 번 탭하면 주변을 묘사해 드려요." else "화면을 누르면 주변을 묘사해 드려요.")
        }
        add("$swipe 옆으로 밀면 모드가 바뀌고, 위아래로 밀면 이 사용법이 나와요.")
        add("밀 때는 화면 가장자리 말고 가운데에서 밀어 주세요.")
        if (speechAvailable) add("더 궁금하면 $tap '자세한 사용법'이라고 말해 주세요.")
    }

    private val DETAILED_LINES = listOf(
        "'앞에 뭐가 있어?'처럼 궁금한 것을 물어봐도 돼요.",
        "모드는 기본, 감성, 환경음, 배경음 네 가지예요. 기본 모드는 짧게, 감성 모드는 자세히 묘사해요. " +
            "환경음과 배경음 모드는 어울리는 소리를 함께 틀어 드려요.",
        "'감성 모드', '환경음 켜', '소리 꺼'처럼 말해도 모드가 바뀌어요.",
        "'자세히 묘사해줘', '간단하게 묘사해줘'라고 하면 그 길이로 바로 묘사해요.",
        "'다시'라고 하면 마지막 답을 다시 들려 드려요.",
        "'절전 모드 켜'라고 하면 화면을 끄고 배터리를 아껴요.",
        "답해 주는 AI 모델은 처음에 제미나이예요. '모델 바꿔줘'나 '젬마로 바꿔줘'라고 하면 다른 무료 모델로 바꿀 수 있어요.",
    )
}

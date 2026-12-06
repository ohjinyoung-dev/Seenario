package com.buzzerbeater.seenario.voice

/**
 * 인식된 문장을 [VoiceCommand]로 분류한다.
 *
 * 공백을 모두 지운 뒤 키워드 포함 여부로 판단하므로 "소리 켜"와 "소리켜"를 같게 본다.
 * 규칙은 위에서부터 순서대로 검사한다(우선순위):
 * - "배경음 꺼"/"환경음 꺼"는 모드 바꾸기("배경음"/"환경음")보다 SOUND_OFF가 먼저 걸린다.
 * - "기본 모드", "심플 모드", "소리 없이"도 SOUND_OFF(기본 모드 = 소리 없이 1~2문장 묘사)다.
 * - "조용히"와 "기본으로"는 질문에도 자주 나오므로, 문장 전체가 명령 꼴일 때만 SOUND_OFF다.
 *   예: "조용히", "조용히 해줘", "기본으로", "기본으로 돌아가" → SOUND_OFF.
 *   "여기 조용히 해야 하는 곳이야?" → 다른 규칙도 없으면 UNKNOWN(에이전트로 보냄).
 * - "묘사 저장해줘"는 SAVE, "다시 묘사해줘"는 DESCRIBE가 된다.
 * - "감성 모드"는 EMOTIONAL_MODE(모드만 바꿈).
 * - "간단하게 묘사해줘", "짧게 말해줘"는 BRIEF_DESCRIBE, "자세히 묘사해줘", "자세하게 말해줘"는 DETAILED_DESCRIBE
 *   (필요하면 모드를 바꾸고 바로 묘사). "묘사"보다 먼저 검사한다.
 *   "간단"만 있는 말("간단한 질문 있어")은 UNKNOWN(에이전트로 보냄).
 * - "절전"/"절약"이 들어가면 가장 먼저 절전 모드 명령으로 본다. "꺼", "끄", "해제", "그만", "풀"이 같이 있으면 끄기.
 *   예: "절전 모드 켜", "배터리 절약 모드" → POWER_SAVE_ON, "절전 모드 꺼줘" → POWER_SAVE_OFF.
 * - "사용법", "도움말", "사용 설명"이 들어가면 가장 먼저 USAGE(사용법 듣기)다(절전보다 먼저).
 *   "자세한 사용법", "사용법 자세히" 등은 USAGE_DETAILED이고, USAGE보다 먼저 검사한다
 *   ("사용법 자세히 말해줘"가 자세히 묘사로 가지 않게).
 *   "설명"만으로는 USAGE가 아니다("이거 설명해줘"는 사진 질문). "어떻게 써"도 물건 질문일 수 있어 넣지 않는다.
 * - "기억 지워줘", "기억을 모두 삭제해줘", "기억 없애줘"는 FORGET_MEMORIES다(사용법·절전 다음, 다른 명령보다 먼저).
 *   "기억"과 지우는 말("지워", "삭제해", "없애")이 가까이(사이에 4글자 이하) 있어야 한다.
 *   "기억 지우면 어떻게 돼?"처럼 지우는 말의 다른 꼴("지우면", "삭제하면")이나 물음표가 있으면 명령이 아니다.
 * - "보내줘", "공유해줘"처럼 "보내/공유해" + "줘/줘요/주세요/줄래"로 끝나는 말은 SHARE다("기억 지워줘" 다음, 다른 명령보다 먼저.
 *   "이 풍경 엄마한테 보내줘"가 DESCRIBE로 가지 않게). "사진 보내도 돼"처럼 끝이 다르면 명령이 아니다.
 *   "글만", "사진 없이", "사진 빼고", "텍스트만", "묘사만"이 있으면 SHARE_TEXT_ONLY.
 *   "카톡", "카카오"가 있으면 공유 창 없이 카카오톡으로 바로 보낸다([isKakaoShare]). 예: "카톡으로 보내줘", "카카오톡으로 글만 공유해줘".
 * - "그만 봐", "지켜보기 꺼"는 WATCH_STOP, "지켜봐줘", "지켜보기 모드"는 WATCH_MODE다(공유 다음, 다른 모드·묘사보다 먼저.
 *   "주변 지켜봐줘"가 DESCRIBE로 가지 않게). 물음표가 있으면("지켜보기 모드가 뭐야?") 명령이 아니다.
 * - 어느 규칙에도 맞지 않으면 UNKNOWN이고, 이 말은 에이전트에 대화로 보낸다.
 */
object CommandParser {

    private val rules: List<Pair<VoiceCommand, List<String>>> = listOf(
        VoiceCommand.SOUND_OFF to listOf(
            "소리꺼", "소리끄", "배경음꺼", "배경음끄", "환경음꺼", "환경음끄",
            "기본모드", "심플", "간단모드", "소리없이",
        ),
        VoiceCommand.SOUND_AMBIENT to listOf("환경음"),
        VoiceCommand.SOUND_MUSIC to listOf("배경음"),
        VoiceCommand.SOUND_ON to listOf("소리켜"),
        VoiceCommand.EMOTIONAL_MODE to listOf("감성모드"),
        VoiceCommand.BRIEF_DESCRIBE to listOf(
            "간단하게묘사", "간단히묘사", "짧게묘사", "간단하게말해", "간단히말해", "짧게말해",
        ),
        VoiceCommand.DETAILED_DESCRIBE to listOf("자세히묘사", "자세하게묘사", "자세히말해", "자세하게말해"),
        VoiceCommand.OPEN_SETTINGS to listOf("설정열어", "설정화면"),
        VoiceCommand.RESET to listOf("처음부터"),
        VoiceCommand.SAVE to listOf("저장"),
        VoiceCommand.DESCRIBE to listOf("묘사", "풍경", "주변", "뭐가보여"),
        VoiceCommand.REPEAT to listOf("다시", "한번더"),
    )

    fun parse(text: String): VoiceCommand {
        val normalized = text.filterNot { it.isWhitespace() }.lowercase()
        if (normalized.isEmpty()) return VoiceCommand.UNKNOWN
        if (USAGE_DETAILED_KEYWORDS.any { normalized.contains(it) }) return VoiceCommand.USAGE_DETAILED
        if (USAGE_KEYWORDS.any { normalized.contains(it) }) return VoiceCommand.USAGE
        if (POWER_SAVE_KEYWORDS.any { normalized.contains(it) }) {
            return if (POWER_SAVE_OFF_KEYWORDS.any { normalized.contains(it) }) {
                VoiceCommand.POWER_SAVE_OFF
            } else {
                VoiceCommand.POWER_SAVE_ON
            }
        }
        if (FORGET_MEMORIES.containsMatchIn(normalized) && '?' !in normalized) return VoiceCommand.FORGET_MEMORIES
        if (SHARE.containsMatchIn(normalized)) {
            return if (SHARE_TEXT_ONLY_KEYWORDS.any { normalized.contains(it) }) {
                VoiceCommand.SHARE_TEXT_ONLY
            } else {
                VoiceCommand.SHARE
            }
        }
        if ('?' !in normalized) {
            if (WATCH_STOP.any { it.containsMatchIn(normalized) }) return VoiceCommand.WATCH_STOP
            if (WATCH_KEYWORDS.any { normalized.contains(it) }) return VoiceCommand.WATCH_MODE
        }
        if (BASIC_MODE_COMMANDS.any { it.matches(normalized) }) return VoiceCommand.SOUND_OFF
        return rules.firstOrNull { (_, keywords) -> keywords.any { normalized.contains(it) } }
            ?.first
            ?: VoiceCommand.UNKNOWN
    }

    /**
     * 명령 꼴일 때만 기본 모드로 보는 "조용히"/"기본으로" 문장(공백을 지운 전체 문장과 비교).
     * 물음표가 붙은 문장이나 "조용히 해야 하는 곳이야"처럼 뒤에 다른 말이 이어지면 맞지 않는다.
     */
    private val BASIC_MODE_COMMANDS = listOf(
        Regex("""(소리)?(좀)?조용히(좀)?(해|해줘|해주세요|해줄래|하자)?[.!~]*"""),
        Regex("""(소리)?(좀)?기본으로(돌아가|돌아가줘|돌아가자|돌려|돌려줘|바꿔|바꿔줘|바꿔주세요|가|가줘|가자|해|해줘)?[.!~]*"""),
    )

    /** 지켜보기를 끝내는 말: "그만 봐", "그만 보자", "지켜보기 꺼", "지켜보는 거 그만해". */
    private val WATCH_STOP = listOf(
        Regex("""그만(좀)?(봐|보)"""),
        Regex("""지켜보.{0,4}(꺼|끄|그만|끝|멈춰|중지)"""),
    )

    /** 지켜보기 모드로 바꾸는 말: "지켜봐줘", "지켜보기 모드", "주변 지켜봐 줘". */
    private val WATCH_KEYWORDS = listOf("지켜봐", "지켜보기")

    /** "기억" 뒤 4글자 안에 지우라는 말이 오는 문장(공백을 지운 뒤). */
    private val FORGET_MEMORIES = Regex("""기억.{0,4}(지워|삭제해|없애)""")

    /** "보내/공유해" + 부탁하는 끝("줘", "줘요", "주세요", "줄래")으로 끝나는 문장. */
    private val SHARE = Regex("""(보내|공유해)(줘|줘요|주세요|줄래)[.!~]*$""")
    private val SHARE_TEXT_ONLY_KEYWORDS = listOf("글만", "사진없이", "사진빼고", "텍스트만", "묘사만")

    /** 카카오톡으로 보내 달라는 말. 인식기가 "까톡"으로 적을 때도 있다. */
    private val KAKAO_KEYWORDS = listOf("카톡", "카카오", "까톡")

    /** 공유 명령([VoiceCommand.SHARE], [VoiceCommand.SHARE_TEXT_ONLY])인 [text]가 카카오톡으로 보내 달라는 말이면 true. */
    fun isKakaoShare(text: String?): Boolean {
        val normalized = text?.filterNot { it.isWhitespace() }?.lowercase() ?: return false
        return KAKAO_KEYWORDS.any { normalized.contains(it) }
    }

    private val USAGE_DETAILED_KEYWORDS = listOf(
        "자세한사용법", "사용법자세히", "사용법자세하게", "자세한도움말", "도움말자세히", "도움말자세하게",
    )
    private val USAGE_KEYWORDS = listOf("사용법", "도움말", "사용설명")

    private val POWER_SAVE_KEYWORDS = listOf("절전", "절약")
    private val POWER_SAVE_OFF_KEYWORDS = listOf("꺼", "끄", "해제", "그만", "풀")

    /** 인식기의 후보 문장들(N-best) 중 UNKNOWN이 아닌 첫 결과를 고른다. */
    fun parse(candidates: List<String>): VoiceCommand =
        candidates.asSequence()
            .map { parse(it) }
            .firstOrNull { it != VoiceCommand.UNKNOWN }
            ?: VoiceCommand.UNKNOWN
}

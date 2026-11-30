package com.buzzerbeater.seenario.voice

import com.buzzerbeater.seenario.agent.AiModel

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
 * - AI 모델 명령은 절전 다음, 소리 모드 규칙보다 먼저 검사한다.
 *   "지금 모델 뭐야", "모델 목록" → MODEL_INFO.
 *   모델 이름(제미나이·젬마·네모트론)이 있고 "바꿔/변경/써" 같은 말이 같이 있거나 문장 전체가 "젬마로", "네모트론 모델"
 *   꼴이면 MODEL_SELECT(어느 모델인지는 [parseModel]). 이름만 있는 질문("젬마가 뭐야?")은 UNKNOWN.
 *   이름 없이 "모델 바꿔줘", "다른 모델" → MODEL_NEXT(다음 모델로).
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
        parseModelCommand(normalized)?.let { return it }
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

    private val USAGE_DETAILED_KEYWORDS = listOf(
        "자세한사용법", "사용법자세히", "사용법자세하게", "자세한도움말", "도움말자세히", "도움말자세하게",
    )
    private val USAGE_KEYWORDS = listOf("사용법", "도움말", "사용설명")

    private val POWER_SAVE_KEYWORDS = listOf("절전", "절약")
    private val POWER_SAVE_OFF_KEYWORDS = listOf("꺼", "끄", "해제", "그만", "풀")

    /** 문장에 나온 모델 이름. 없으면 null. MODEL_SELECT일 때 어느 모델인지 꺼낼 때 쓴다. */
    fun parseModel(text: String): AiModel? {
        val normalized = text.filterNot { it.isWhitespace() }.lowercase()
        return MODEL_NAMES.entries.firstOrNull { (_, names) -> names.any { normalized.contains(it) } }?.key
    }

    private fun parseModelCommand(normalized: String): VoiceCommand? {
        if (MODEL_INFO_KEYWORDS.any { normalized.contains(it) }) return VoiceCommand.MODEL_INFO
        val name = MODEL_NAMES.values.flatten().firstOrNull { normalized.contains(it) }
        if (name != null) {
            val asCommand = MODEL_CHANGE_WORDS.any { normalized.contains(it) } ||
                Regex("""${Regex.escape(name)}(모델)?(으로|로)?(해|해줘|가자|가줘)?[.!~]*""").matches(normalized)
            return if (asCommand) VoiceCommand.MODEL_SELECT else null
        }
        if (MODEL_NEXT_KEYWORDS.any { normalized.contains(it) }) return VoiceCommand.MODEL_NEXT
        return null
    }

    /** 음성 인식이 다르게 적을 수 있는 이름까지 넣는다(공백 없이, 소문자). */
    private val MODEL_NAMES: Map<AiModel, List<String>> = mapOf(
        AiModel.GEMINI to listOf("제미나이", "재미나이", "제미니", "gemini"),
        AiModel.GEMMA to listOf("젬마", "잼마", "gemma"),
        AiModel.NEMOTRON to listOf("네모트론", "니모트론", "nemotron"),
    )
    private val MODEL_INFO_KEYWORDS = listOf("지금모델", "무슨모델", "어떤모델", "모델목록", "모델뭐", "모델알려")
    private val MODEL_CHANGE_WORDS = listOf("바꿔", "바꾸", "변경", "전환", "써줘", "쓸래", "사용", "선택", "골라")
    private val MODEL_NEXT_KEYWORDS = listOf("모델바꿔", "모델바꾸", "모델변경", "모델전환", "모델교체", "다른모델")

    /** 인식기의 후보 문장들(N-best) 중 UNKNOWN이 아닌 첫 결과를 고른다. */
    fun parse(candidates: List<String>): VoiceCommand =
        candidates.asSequence()
            .map { parse(it) }
            .firstOrNull { it != VoiceCommand.UNKNOWN }
            ?: VoiceCommand.UNKNOWN
}

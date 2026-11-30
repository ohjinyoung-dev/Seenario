package com.buzzerbeater.seenario.agent

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 에이전트에 보내는 입력 종류. */
@Serializable
enum class InputType(val wire: String) {
    /** 사용자가 한 말(질문, 대화). */
    @SerialName("speech")
    SPEECH("speech"),

    /** "묘사해줘" 또는 화면 길게 누르기. */
    @SerialName("describe")
    DESCRIBE("describe"),

    /** 소리 모드를 켤 때 소리만 고르는 조용한 요청(input은 ""). 응답의 speech는 읽지 않는다. */
    @SerialName("sound")
    SOUND("sound"),
}

/** 소리 모드. 사용자가 말로 고르고 `user_settings.sound_mode`에 [wire] 값으로 저장한다. */
@Serializable
enum class SoundMode(val wire: String, val label: String) {
    @SerialName("off")
    OFF("off", "기본 모드"),

    @SerialName("ambient")
    AMBIENT("ambient", "환경음"),

    @SerialName("music")
    MUSIC("music", "배경음");

    companion object {
        /** 모르는 값이나 null이면 기본값 [OFF]. */
        fun fromWire(value: String?): SoundMode = entries.firstOrNull { it.wire == value } ?: OFF
    }
}

/** 묘사 길이. 기본 모드면 [BRIEF](1~2문장), 그 밖에는 [FULL](3~4문장). describe에만 쓰인다. */
@Serializable
enum class Detail(val wire: String) {
    @SerialName("brief")
    BRIEF("brief"),

    @SerialName("full")
    FULL("full"),
}

/**
 * 사용자가 고른 AI 모델. 기본은 [GEMINI]이고, 나머지는 서버가 OpenRouter 무료 모델로 부른다.
 * 앱은 짧은 이름([wire])만 보내고 실제 모델 ID는 서버가 정한다. [label]은 안내와 화면에 쓰는 이름.
 * 저장하지 않으므로 앱을 켜면 항상 [GEMINI]다.
 */
@Serializable
enum class AiModel(val wire: String, val label: String) {
    @SerialName("gemini")
    GEMINI("gemini", "제미나이"),

    @SerialName("gemma")
    GEMMA("gemma", "젬마"),

    @SerialName("nemotron")
    NEMOTRON("nemotron", "네모트론");

    /** "모델 바꿔줘": 제미나이 → 젬마 → 네모트론 → 제미나이. */
    fun next(): AiModel = entries[(ordinal + 1) % entries.size]

    companion object {
        /** 모르는 값이나 null이면 기본값 [GEMINI]. */
        fun fromWire(value: String?): AiModel = entries.firstOrNull { it.wire == value } ?: GEMINI
    }
}

/** 대화 기록 한 줄. */
@Serializable
data class HistoryItem(
    /** "user" 또는 "agent". */
    val role: String,
    val text: String,
) {
    companion object {
        const val ROLE_USER = "user"
        const val ROLE_AGENT = "agent"
    }
}

/** 앱 → Edge Function `seenario-agent` 요청. 형식은 CLAUDE.md "앱 ↔ 에이전트 약속". */
@Serializable
data class AgentRequest(
    val input: String,
    @SerialName("input_type") val inputType: InputType,
    /** base64 JPEG. 카메라에서 최신 프레임을 받을 수 있게 되기 전까지는 null(전송 생략). */
    val image: String? = null,
    val history: List<HistoryItem> = emptyList(),
    @SerialName("sound_mode") val soundMode: SoundMode = SoundMode.OFF,
    /** 묘사 길이. 기본 모드면 brief. */
    val detail: Detail = Detail.FULL,
    /** 사용자가 고른 AI 모델. describe, speech, sound 모두에 쓰인다. */
    val model: AiModel = AiModel.GEMINI,
)

/** 에이전트 응답. [speech]는 TTS로 읽고 [display]는 화면에 보여 준다. */
@Serializable
data class AgentResponse(
    val speech: String,
    val display: String,
    val actions: List<AgentAction> = emptyList(),
)

/** 앱이 할 일. `sound/SoundPlayer`가 실행한다. */
@Serializable
data class AgentAction(
    /** "play_sound" 또는 "stop_sound". */
    val type: String,
    @SerialName("sound_id") val soundId: String? = null,
    val title: String? = null,
    val url: String? = null,
    val volume: Double? = null,
    val loopable: Boolean? = null,
) {
    companion object {
        const val PLAY_SOUND = "play_sound"
        const val STOP_SOUND = "stop_sound"
    }
}

/** 요청/응답 JSON 변환. 모르는 필드는 무시하고, null 필드는 보내지 않는다. */
object AgentJson {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun encodeRequest(request: AgentRequest): String = json.encodeToString(AgentRequest.serializer(), request)

    fun parseResponse(text: String): AgentResponse = json.decodeFromString(AgentResponse.serializer(), text)

    /** 서버 에러 본문 `{"error":"image_required"}`에서 에러 코드를 꺼낸다. 형식이 다르면 null. */
    fun parseErrorCode(body: String): String? = try {
        (json.parseToJsonElement(body) as? JsonObject)?.get("error")?.let { (it as? JsonPrimitive)?.contentOrNull }
    } catch (e: SerializationException) {
        null
    }
}

/** Edge Function이 에러 상태 코드로 응답했을 때. [code]는 본문의 `error` 값(없으면 null). */
class AgentServerException(val status: Int, val code: String?) : Exception("agent server error $status ${code.orEmpty()}")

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

    /**
     * 지켜보기 모드(가칭)의 장면 변화 요청(input은 ""). 첫 요청은 사진 1장(지금 장면 한 문장),
     * 그다음은 [AgentRequest.previousImage](아까)와 [AgentRequest.image](지금)를 비교해 바뀌었을 때만 한 문장. 아니면 speech는 "".
     */
    @SerialName("watch")
    WATCH("watch"),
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
    /** 지금 틀고 있는(받는 중 포함) 곡의 sound_id. 없으면 null(전송 생략). 서버는 새 장면에도 어울리면 이 곡을 유지한다. */
    @SerialName("current_sound_id") val currentSoundId: String? = null,
    /** watch만: 비교할 아까 사진(base64 JPEG). 첫 요청이나 다른 요청에서는 null(전송 생략). */
    @SerialName("previous_image") val previousImage: String? = null,
)

/** 에이전트 응답. [speech]는 TTS로 읽고 [display]는 화면에 보여 준다. */
@Serializable
data class AgentResponse(
    val speech: String,
    val display: String,
    val actions: List<AgentAction> = emptyList(),
    /**
     * 답이 질문으로 끝나서 사용자의 대답을 기다리는지. true면 다 읽은 뒤 알림음을 내고 한 번 듣는다.
     * 서버가 보내지 않으면(이전 서버) false.
     */
    @SerialName("expects_reply") val expectsReply: Boolean = false,
    /** describe만: 기억 질문을 뺀 묘사. 엽서에 쓴다. 없으면 [speech]를 쓴다. */
    val description: String? = null,
    /** describe만: 사진을 공유해도 되는지. 서버가 판단하지 못했으면 null. */
    @SerialName("photo_ok") val photoOk: Boolean? = null,
    /** [photoOk]가 false일 때 이유 코드: face, personal_info, private_place, blurry. */
    @SerialName("photo_issue") val photoIssue: String? = null,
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

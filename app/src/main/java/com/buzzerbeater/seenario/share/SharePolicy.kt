package com.buzzerbeater.seenario.share

/**
 * 공유할 "순간": 마지막 묘사 글과 그 묘사에 쓴 사진 1장. 프로세스 메모리에만 둔다(디스크에 쓰지 않음).
 *
 * @property jpeg 묘사 요청에 보낸 사진(긴 변 768px). 대신 묘사(describe-scene)였거나 사진이 없었으면 null.
 * @property photoOk 서버가 사진을 공유해도 된다고 판단했는지. 판단 결과가 없으면 null.
 * @property photoIssue [photoOk]가 false일 때 이유 코드(face, personal_info, private_place, blurry).
 */
class Moment(
    val text: String,
    val jpeg: ByteArray?,
    val photoOk: Boolean?,
    val photoIssue: String?,
)

/** "보내줘"를 어떻게 처리할지. [send]가 null이면 보내지 않고 [message]만 읽는다. */
data class ShareOutcome(val send: PostcardKind?, val message: String)

enum class PostcardKind {
    /** 사진 + 묘사 글 엽서. */
    PHOTO,

    /** 사진 없이 묘사 글만 담은 엽서. */
    TEXT,
}

/**
 * "보내줘" / "글만 보내줘" 판단 규칙. 안드로이드에 의존하지 않아 단위 테스트할 수 있다.
 *
 * 사용자는 사진을 확인할 수 없으므로 서버 검사(photo_ok)를 통과한 사진만 보낸다.
 * 걸린 사진은 다시 요청해도 보내지 않는다("그래도 보내줘"도 막음). 고를 수 있는 건 "글만 보내줘"나 다시 "묘사해줘"다.
 * 검사 결과가 없으면(서버가 판단하지 못함, 대신 묘사, 사진 없음) 확인할 수 없으므로 글 엽서로 보낸다.
 */
object SharePolicy {

    /**
     * [kakao]("카톡으로 보내줘")여도 보낼지·무엇을 보낼지는 같고, 보낼 때 안내 끝만
     * "보낼 앱을 골라 주세요." 대신 "카카오톡에서 보낼 친구를 골라 주세요."로 바뀐다.
     */
    fun decide(moment: Moment?, textOnly: Boolean, kakao: Boolean = false): ShareOutcome {
        val outcome = when {
            moment == null -> ShareOutcome(null, MSG_NOTHING)
            textOnly -> ShareOutcome(PostcardKind.TEXT, MSG_TEXT_ONLY)
            moment.photoOk == false -> ShareOutcome(null, blockedMessage(moment.photoIssue))
            moment.photoOk == true && moment.jpeg != null -> ShareOutcome(PostcardKind.PHOTO, MSG_PHOTO)
            else -> ShareOutcome(PostcardKind.TEXT, MSG_UNCHECKED)
        }
        return if (kakao && outcome.send != null) {
            outcome.copy(message = outcome.message.replace(PICK_APP, PICK_KAKAO_FRIEND))
        } else {
            outcome
        }
    }

    private fun blockedMessage(issue: String?): String {
        val reason = when (issue) {
            "face" -> "사진에 사람 얼굴이 보여서"
            "personal_info" -> "사진에 개인정보가 보여서"
            "private_place" -> "사적인 장소로 보여서"
            "blurry" -> "사진이 흔들리거나 흐려서"
            else -> "사진을 보내기 어려워서"
        }
        return "$reason 사진은 보낼 수 없어요. '글만 보내줘'라고 하면 묘사만 엽서로 보내고, " +
            "카메라를 돌려 다시 '묘사해줘'라고 하면 새 순간을 보낼 수 있어요."
    }

    const val MSG_NOTHING = "아직 보낼 묘사가 없어요. '묘사해줘'라고 먼저 말해 주세요."
    const val MSG_PHOTO = "이 순간을 엽서로 보낼게요. 보낼 앱을 골라 주세요."
    const val MSG_TEXT_ONLY = "묘사만 엽서로 보낼게요. 보낼 앱을 골라 주세요."
    const val MSG_UNCHECKED = "이번 묘사는 사진을 확인하지 못해서 글만 엽서로 보낼게요. 보낼 앱을 골라 주세요."
    const val MSG_FAILED = "엽서를 보내지 못했어요. 다시 시도해 주세요."

    /** 카카오톡을 열 수 없을 때(설치 안 됨 등). 이 안내 뒤 공유 창을 연다. */
    const val MSG_KAKAO_UNAVAILABLE = "카카오톡을 열 수 없어요. 보낼 앱을 고르는 창을 열게요."

    private const val PICK_APP = "보낼 앱을 골라 주세요."
    private const val PICK_KAKAO_FRIEND = "카카오톡에서 보낼 친구를 골라 주세요."
}

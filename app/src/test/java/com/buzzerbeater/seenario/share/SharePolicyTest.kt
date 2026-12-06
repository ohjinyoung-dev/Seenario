package com.buzzerbeater.seenario.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePolicyTest {

    private val jpeg = byteArrayOf(1, 2, 3)

    private fun moment(jpeg: ByteArray? = this.jpeg, ok: Boolean? = true, issue: String? = null) =
        Moment(text = "햇살이 창가에 길게 들어와요.", jpeg = jpeg, photoOk = ok, photoIssue = issue)

    @Test
    fun `순간이 없으면 보내지 않는다`() {
        val outcome = SharePolicy.decide(null, textOnly = false)
        assertNull(outcome.send)
        assertEquals(SharePolicy.MSG_NOTHING, outcome.message)
        assertNull(SharePolicy.decide(null, textOnly = true).send)
    }

    @Test
    fun `검사를 통과한 사진은 사진 엽서로 보낸다`() {
        assertEquals(ShareOutcome(PostcardKind.PHOTO, SharePolicy.MSG_PHOTO), SharePolicy.decide(moment(), false))
    }

    @Test
    fun `걸린 사진은 다시 요청해도 보내지 않고 이유를 알려 준다`() {
        val face = SharePolicy.decide(moment(ok = false, issue = "face"), false)
        assertNull(face.send)
        assertTrue(face.message.startsWith("사진에 사람 얼굴이 보여서 사진은 보낼 수 없어요."))
        assertTrue(face.message.contains("'글만 보내줘'") && face.message.contains("'묘사해줘'"))
        assertTrue(SharePolicy.decide(moment(ok = false, issue = "personal_info"), false).message.startsWith("사진에 개인정보가"))
        assertTrue(SharePolicy.decide(moment(ok = false, issue = "private_place"), false).message.startsWith("사적인 장소로"))
        assertTrue(SharePolicy.decide(moment(ok = false, issue = "blurry"), false).message.startsWith("사진이 흔들리거나"))
        assertTrue(SharePolicy.decide(moment(ok = false, issue = "new_code"), false).message.startsWith("사진을 보내기 어려워서"))
        assertTrue(SharePolicy.decide(moment(ok = false, issue = null), false).message.startsWith("사진을 보내기 어려워서"))
    }

    @Test
    fun `글만 보내줘는 검사 결과와 상관없이 글 엽서다`() {
        val expected = ShareOutcome(PostcardKind.TEXT, SharePolicy.MSG_TEXT_ONLY)
        assertEquals(expected, SharePolicy.decide(moment(ok = false, issue = "face"), true))
        assertEquals(expected, SharePolicy.decide(moment(), true))
        assertEquals(expected, SharePolicy.decide(moment(jpeg = null, ok = null), true))
    }

    @Test
    fun `검사 결과나 사진이 없으면 글 엽서로 보낸다`() {
        val expected = ShareOutcome(PostcardKind.TEXT, SharePolicy.MSG_UNCHECKED)
        assertEquals(expected, SharePolicy.decide(moment(ok = null), false))
        assertEquals(expected, SharePolicy.decide(moment(jpeg = null, ok = null), false))
        assertEquals(expected, SharePolicy.decide(moment(jpeg = null, ok = true), false))
    }

    @Test
    fun `카톡으로 보내줘는 같은 규칙에 안내 끝만 카카오톡 친구 고르기로 바뀐다`() {
        val photo = SharePolicy.decide(moment(), false, kakao = true)
        assertEquals(PostcardKind.PHOTO, photo.send)
        assertEquals("이 순간을 엽서로 보낼게요. 카카오톡에서 보낼 친구를 골라 주세요.", photo.message)
        assertTrue(SharePolicy.decide(moment(), true, kakao = true).message.endsWith("카카오톡에서 보낼 친구를 골라 주세요."))
        assertTrue(SharePolicy.decide(moment(ok = null), false, kakao = true).message.endsWith("카카오톡에서 보낼 친구를 골라 주세요."))
        // 보내지 않는 경우(사진 검사에 걸림, 묘사 없음)는 카톡이어도 안내가 같다.
        assertEquals(SharePolicy.decide(moment(ok = false, issue = "face"), false), SharePolicy.decide(moment(ok = false, issue = "face"), false, kakao = true))
        assertEquals(SharePolicy.decide(null, false), SharePolicy.decide(null, false, kakao = true))
    }
}

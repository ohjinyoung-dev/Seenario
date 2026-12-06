package com.buzzerbeater.seenario.camera

import com.buzzerbeater.seenario.camera.WatchPolicy.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPolicyTest {

    private fun frame(timestampMs: Long = 0, motion: Float? = 0.1f) =
        CameraFrame(ByteArray(1), width = 1, height = 1, timestampMs = timestampMs, motion = motion)

    private fun step(
        frame: CameraFrame = frame(),
        hasBase: Boolean = true,
        startedAtMs: Long = 0,
        lastSentAtMs: Long = 0,
        nowMs: Long = 10_000,
    ) = WatchPolicy.step(frame, hasBase, startedAtMs, lastSentAtMs, nowMs)

    @Test
    fun `가만하고 8초가 지났으면 비교한다`() {
        assertEquals(Step.COMPARE, step(lastSentAtMs = 2_000, nowMs = 10_000))
    }

    @Test
    fun `흔들리면 보지 않는다`() {
        assertEquals(Step.SHAKY, step(frame(motion = FramePick.STEADY_MAX + 0.01f)))
    }

    @Test
    fun `가만함 경계값과 움직임 모름은 가만한 것으로 본다`() {
        assertEquals(Step.COMPARE, step(frame(motion = FramePick.STEADY_MAX)))
        assertEquals(Step.COMPARE, step(frame(motion = null)))
    }

    @Test
    fun `마지막 전송 뒤 8초가 안 지났으면 비교하지 않는다`() {
        assertEquals(Step.TOO_SOON, step(lastSentAtMs = 2_001, nowMs = 10_000))
        assertEquals(Step.COMPARE, step(lastSentAtMs = 2_000, nowMs = 10_000))
    }

    @Test
    fun `기준 사진이 없으면 가만한 지금 사진을 기준으로 삼는다`() {
        assertEquals(Step.SET_BASE, step(hasBase = false))
        assertEquals(Step.SHAKY, step(frame(motion = 0.5f), hasBase = false))
    }

    @Test
    fun `시작 뒤 5분이 지나면 끝난다`() {
        assertEquals(Step.COMPARE, step(startedAtMs = 0, nowMs = WatchPolicy.MAX_DURATION_MS - 1))
        assertEquals(Step.EXPIRED, step(startedAtMs = 0, nowMs = WatchPolicy.MAX_DURATION_MS))
        assertEquals(Step.EXPIRED, step(frame(motion = 2f), startedAtMs = 0, nowMs = WatchPolicy.MAX_DURATION_MS))
        assertTrue(WatchPolicy.isExpired(1_000, 1_000 + 5 * 60_000))
        assertFalse(WatchPolicy.isExpired(1_000, 5 * 60_000))
    }

    @Test
    fun `유사도가 임계값보다 작을 때만 바뀐 것이다`() {
        assertTrue(WatchPolicy.isChanged(0.89f))
        assertFalse(WatchPolicy.isChanged(0.9f))
        assertFalse(WatchPolicy.isChanged(0.99f))
        assertTrue(WatchPolicy.isChanged(0.7f, threshold = 0.75f))
        assertEquals(0.9f, WatchPolicy.SIMILARITY_THRESHOLD)
    }

    @Test
    fun `최근 사진이 없거나 1점5초보다 오래되면 사진을 요청한다`() {
        assertTrue(WatchPolicy.needsFrameRequest(null, 10_000))
        assertTrue(WatchPolicy.needsFrameRequest(frame(timestampMs = 8_499), 10_000))
        assertFalse(WatchPolicy.needsFrameRequest(frame(timestampMs = 8_500), 10_000))
    }
}

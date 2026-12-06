package com.buzzerbeater.seenario.camera

import com.buzzerbeater.seenario.camera.WatchPolicy.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class WatchPolicyTest {

    /** z축으로 [degrees]도 돈 방향(쿼터니언 w, x, y, z). */
    private fun yaw(degrees: Double) = Math.toRadians(degrees / 2).let { floatArrayOf(cos(it).toFloat(), 0f, 0f, sin(it).toFloat()) }

    private fun frame(
        timestampMs: Long = 0,
        motion: Float? = 0.1f,
        orientation: FloatArray? = yaw(0.0),
        steps: Int? = 0,
    ) = CameraFrame(ByteArray(1), width = 1, height = 1, timestampMs = timestampMs, motion = motion, orientation = orientation, steps = steps)

    private val base = frame()

    private fun step(
        frame: CameraFrame = frame(),
        hasBase: Boolean = true,
        startedAtMs: Long = 0,
        lastSentAtMs: Long = 0,
        nowMs: Long = 10_000,
    ) = WatchPolicy.step(frame, if (hasBase) base else null, startedAtMs, lastSentAtMs, nowMs)

    @Test
    fun `가만하고 5초가 지났으면 비교한다`() {
        assertEquals(Step.COMPARE, step(lastSentAtMs = 5_000, nowMs = 10_000))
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
    fun `마지막 전송 뒤 5초가 안 지났으면 비교하지 않는다`() {
        assertEquals(Step.TOO_SOON, step(lastSentAtMs = 5_001, nowMs = 10_000))
        assertEquals(Step.COMPARE, step(lastSentAtMs = 5_000, nowMs = 10_000))
        assertEquals(5_000L, WatchPolicy.MIN_SEND_INTERVAL_MS)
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

    @Test
    fun `걷는 중이면 보지 않는다(흔들림보다 먼저)`() {
        assertEquals(Step.WALKING, step(frame(steps = WatchPolicy.WALK_MIN_STEPS)))
        assertEquals(Step.WALKING, step(frame(steps = 7, motion = 1f), hasBase = false))
        assertEquals(Step.COMPARE, step(frame(steps = WatchPolicy.WALK_MIN_STEPS - 1)))
        assertEquals(Step.COMPARE, step(frame(steps = null)))
    }

    @Test
    fun `기준 사진 뒤로 20도 넘게 돌았으면 방향이 바뀐 것이다`() {
        assertEquals(Step.COMPARE, step(frame(orientation = yaw(19.0))))
        assertEquals(Step.TURNED, step(frame(orientation = yaw(25.0))))
        assertEquals(Step.TURNED, step(frame(orientation = yaw(-90.0))))
    }

    @Test
    fun `방향 바뀜은 5초 안이어도 먼저 본다`() {
        assertEquals(Step.TURNED, step(frame(orientation = yaw(40.0)), lastSentAtMs = 9_000, nowMs = 10_000))
    }

    @Test
    fun `방향 값이 없으면 돈 것으로 보지 않는다`() {
        assertEquals(Step.COMPARE, step(frame(orientation = null)))
        assertNull(WatchPolicy.turnDegrees(frame(orientation = null), base))
    }

    @Test
    fun `돈 각도를 쿼터니언으로 잰다`() {
        assertEquals(0f, WatchPolicy.turnDegrees(base, frame())!!, 0.01f)
        assertEquals(30f, WatchPolicy.turnDegrees(base, frame(orientation = yaw(30.0)))!!, 0.1f)
        assertEquals(90f, WatchPolicy.turnDegrees(frame(orientation = yaw(-45.0)), frame(orientation = yaw(45.0)))!!, 0.1f)
        // q와 -q는 같은 방향이다.
        val q = yaw(10.0)
        assertEquals(0f, WatchPolicy.turnDegrees(frame(orientation = q), frame(orientation = q.map { -it }.toFloatArray()))!!, 0.01f)
    }

    @Test
    fun `움직인 뒤 자리 잡는 동안은 기준 사진을 잡지 않는다`() {
        val f = frame()
        assertEquals(Step.SETTLING, WatchPolicy.step(f, null, 0, 0, 10_000, settleUntilMs = 10_001))
        assertEquals(Step.SET_BASE, WatchPolicy.step(f, null, 0, 0, 10_001, settleUntilMs = 10_001))
        // 기준 사진이 있으면 자리 잡기와 상관없다.
        assertEquals(Step.COMPARE, WatchPolicy.step(f, base, 0, 0, 10_000, settleUntilMs = 20_000))
    }

    @Test
    fun `5초가 지나야 다시 알릴 수 있다`() {
        assertFalse(WatchPolicy.canNotify(5_001, 10_000))
        assertTrue(WatchPolicy.canNotify(5_000, 10_000))
    }
}

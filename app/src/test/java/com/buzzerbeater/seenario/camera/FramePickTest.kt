package com.buzzerbeater.seenario.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePickTest {

    private fun frame(timestampMs: Long, motion: Float?) =
        CameraFrame(ByteArray(1), width = 1, height = 1, timestampMs = timestampMs, motion = motion)

    @Test
    fun `알림 순간 앞 1점5초부터 뒤 0점7초까지가 후보다`() {
        assertTrue(FramePick.inCueWindow(frame(8_500, null), 10_000))
        assertTrue(FramePick.inCueWindow(frame(10_700, null), 10_000))
        assertFalse(FramePick.inCueWindow(frame(8_400, null), 10_000))
        assertFalse(FramePick.inCueWindow(frame(10_800, null), 10_000))
    }

    @Test
    fun `알림 순간 사진 중 가장 덜 흔들린 것을 고른다`() {
        val shaky = frame(10_200, 1.2f)
        val steady = frame(9_300, 0.1f)
        assertSame(steady, FramePick.bestAtCue(listOf(shaky, steady), 10_000))
    }

    @Test
    fun `움직임을 모르면 알림 순간에 가까운 것을 고른다`() {
        val far = frame(8_600, null)
        val near = frame(9_800, null)
        assertSame(near, FramePick.bestAtCue(listOf(far, near), 10_000))
    }

    @Test
    fun `알림 순간 사진이 흔들리지 않았으면 그것을 쓴다`() {
        val atCue = frame(9_500, 0.2f)
        assertSame(atCue, FramePick.choose(atCue, frame(15_000, 0.0f)))
    }

    @Test
    fun `알림 순간 사진이 조금 흔들렸으면 가만히 있던 지금 사진보다 알림 순간 사진을 쓴다`() {
        val atCue = frame(9_500, 0.8f)
        assertSame(atCue, FramePick.choose(atCue, frame(15_000, 0.2f)))
    }

    @Test
    fun `알림 순간 사진이 크게 흔들렸으면 흔들리지 않은 지금 사진을 쓴다`() {
        val atCue = frame(9_500, 1.5f)
        val later = frame(15_000, 0.1f)
        assertSame(later, FramePick.choose(atCue, later))
    }

    @Test
    fun `지금 사진이 더 흔들렸으면 알림 순간 사진을 쓴다`() {
        val atCue = frame(9_500, 1.5f)
        assertSame(atCue, FramePick.choose(atCue, frame(15_000, 0.6f)))
    }

    @Test
    fun `알림 순간 사진이 없으면 지금 사진, 둘 다 없으면 null`() {
        val later = frame(15_000, 1.0f)
        assertSame(later, FramePick.choose(null, later))
        assertNull(FramePick.choose(null, null))
    }
}

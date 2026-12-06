package com.buzzerbeater.seenario.camera

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LatestFrameProviderTest {

    private fun frame(timestampMs: Long, motion: Float? = null) =
        CameraFrame(ByteArray(1), width = 1, height = 1, timestampMs = timestampMs, motion = motion)

    /** 시각을 바꿀 수 있는 provider(로그는 버림). */
    private class Clock(var ms: Long)

    private fun provider(clock: Clock) = LatestFrameProvider(now = { clock.ms }, log = {})

    @Test
    fun `처음에는 프레임이 없다`() {
        assertNull(LatestFrameProvider().latest())
    }

    @Test
    fun `가장 최근에 채운 프레임을 돌려준다`() {
        val provider = LatestFrameProvider()
        val first = frame(1)
        val second = frame(2)
        provider.update(first)
        assertSame(first, provider.latest())
        provider.update(second)
        assertSame(second, provider.latest())
    }

    @Test
    fun `비우면 null을 돌려준다`() {
        val provider = LatestFrameProvider()
        provider.update(frame(1))
        provider.update(null)
        assertNull(provider.latest())
    }
    @Test
    fun `최근 프레임이면 요청하지 않고 바로 돌려준다`() = runBlocking {
        val provider = LatestFrameProvider(now = { 2_000L })
        var requests = 0
        provider.requester = { requests++ }
        val recent = frame(1_000)
        provider.update(recent)
        assertSame(recent, provider.fresh(maxAgeMs = 1_500))
        assertEquals(0, requests)
    }

    @Test
    fun `오래된 프레임이면 새 프레임을 요청하고 기다린다`() = runBlocking {
        val provider = LatestFrameProvider(now = { 10_000L })
        val old = frame(1_000)
        val newer = frame(10_000)
        provider.update(old)
        provider.requester = { provider.update(newer) }
        assertSame(newer, provider.fresh(maxAgeMs = 1_500, timeoutMs = 1_000))
    }

    @Test
    fun `요청한 프레임이 늦게 와도 기다린다`() = runBlocking {
        val provider = LatestFrameProvider(now = { 10_000L })
        var requests = 0
        provider.requester = { requests++ }
        val result = async { provider.fresh(timeoutMs = 1_000) }
        yield()
        val newer = frame(10_000)
        provider.update(newer)
        assertSame(newer, result.await())
        assertEquals(1, requests)
    }

    @Test
    fun `기다려도 오지 않으면 지금 있는 프레임을 돌려준다`() = runBlocking {
        val provider = LatestFrameProvider(now = { 10_000L })
        val old = frame(1_000)
        provider.update(old)
        provider.requester = {}
        assertSame(old, provider.fresh(maxAgeMs = 1_500, timeoutMs = 50))
    }

    @Test
    fun `카메라가 없으면 기다리지 않는다`() = runBlocking {
        val provider = LatestFrameProvider(now = { 10_000L })
        assertNull(provider.fresh(timeoutMs = 5_000))
    }

    @Test
    fun `알림 순간 앞의 덜 흔들린 사진을 요청에 쓴다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        val beforeCue = frame(9_400, motion = 0.1f)
        p.update(beforeCue)
        p.markCue()
        // 말하는 동안 입에 대서 흔들린 사진들
        p.update(frame(10_300, motion = 1.5f))
        clock.ms = 16_000
        p.update(frame(15_800, motion = 0.2f))
        assertSame(beforeCue, p.forRequest())
    }

    @Test
    fun `알림 순간 사진이 크게 흔들렸으면 흔들리지 않은 지금 사진을 쓴다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        p.update(frame(9_600, motion = 1.5f))
        p.markCue()
        clock.ms = 16_000
        val now = frame(15_800, motion = 0.1f)
        p.update(now)
        assertSame(now, p.forRequest())
    }

    @Test
    fun `알림 순간 사진이 조금 흔들렸으면 입 근처의 가만한 사진보다 먼저 쓴다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        val atCue = frame(9_600, motion = 0.6f)
        p.update(atCue)
        p.markCue()
        clock.ms = 16_000
        p.update(frame(15_800, motion = 0.24f))
        assertSame(atCue, p.forRequest())
    }

    @Test
    fun `알림 순간 사진은 한 번 쓰면 지운다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        val beforeCue = frame(9_500, motion = 0.1f)
        p.update(beforeCue)
        p.markCue()
        clock.ms = 12_000
        val now = frame(11_900, motion = 0.0f)
        p.update(now)
        assertSame(beforeCue, p.forRequest())
        assertSame(now, p.forRequest())
    }

    @Test
    fun `알림 뒤 오래 지나면 알림 순간 사진을 쓰지 않는다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        p.update(frame(9_500, motion = 0.1f))
        p.markCue()
        clock.ms = 10_000 + FramePick.CUE_VALID_MS + 1
        val now = frame(clock.ms - 100, motion = 0.0f)
        p.update(now)
        assertSame(now, p.forRequest())
    }

    @Test
    fun `clearCue 뒤에는 지금 사진을 쓴다(길게 눌러 묘사)`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        p.update(frame(9_500, motion = 0.1f))
        p.markCue()
        clock.ms = 13_000
        val now = frame(12_900, motion = 0.5f)
        p.update(now)
        p.clearCue()
        assertSame(now, p.forRequest())
    }

    @Test
    fun `steady는 지금 사진이 흔들리지 않으면 바로 돌려준다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        var requests = 0
        p.requester = { requests++ }
        val still = frame(9_900, motion = 0.1f)
        p.update(still)
        assertSame(still, p.steady())
        assertEquals(0, requests)
    }

    @Test
    fun `steady는 흔들리면 새 사진을 요청해 흔들리지 않은 것을 기다린다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        p.update(frame(9_900, motion = 1.4f))
        val still = frame(10_100, motion = 0.2f)
        p.requester = { p.update(still) }
        assertSame(still, p.steady())
    }

    @Test
    fun `steady는 끝내 흔들리면 가장 덜 흔들린 사진을 돌려준다`() = runBlocking {
        val clock = Clock(10_000)
        val p = provider(clock)
        val shaky = frame(9_900, motion = 1.4f)
        val lessShaky = frame(10_100, motion = 0.6f)
        val shakyAgain = frame(10_200, motion = 0.9f)
        p.update(shaky)
        val replies = ArrayDeque(listOf(lessShaky, shakyAgain))
        p.requester = { replies.removeFirstOrNull()?.let(p::update) }
        assertSame(lessShaky, p.steady(timeoutMs = 200))
    }

    @Test
    fun `steady는 사진이 없으면 null`() = runBlocking {
        assertNull(provider(Clock(10_000)).steady(timeoutMs = 50))
    }

    @Test
    fun `절전 모드처럼 최근 사진이 없으면 알림 때 1장 요청한다`() {
        val clock = Clock(10_000)
        val p = provider(clock)
        var requests = 0
        p.requester = { requests++ }
        p.markCue()
        assertEquals(1, requests)
        p.update(frame(9_900))
        p.markCue()
        assertEquals(1, requests)
    }
}

package com.buzzerbeater.seenario.camera

import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class WatchMonitorTest {

    private class Clock(@Volatile var ms: Long)

    /** 사진의 첫 바이트가 같으면 같은 장면(1.0), 다르면 다른 장면(0.5). */
    private class FakeComparer : SceneComparer {
        val calls = AtomicInteger()
        @Volatile var closed = false
        override fun similarity(a: CameraFrame, b: CameraFrame): Float {
            calls.incrementAndGet()
            return if (a.jpeg[0] == b.jpeg[0]) 1.0f else 0.5f
        }
        override fun close() { closed = true }
    }

    private val clock = Clock(1_000_000)
    private val provider = LatestFrameProvider(now = { clock.ms }, log = {})
    private val comparer = FakeComparer()
    private val changes = CopyOnWriteArrayList<Pair<CameraFrame, CameraFrame>>()
    private val expired = AtomicInteger()
    private var monitor: WatchMonitor? = null

    private fun monitor(
        factory: () -> SceneComparer = { comparer },
        tickMs: Long = 60_000,
    ) = WatchMonitor(
        frames = provider,
        comparerFactory = factory,
        onChange = { prev, cur -> changes += prev to cur },
        onExpired = { expired.incrementAndGet() },
        now = { clock.ms },
        log = {},
        callbackContext = Dispatchers.Unconfined,
        workerDispatcher = Dispatchers.Unconfined,
        tickMs = tickMs,
    ).also { monitor = it }

    /** 장면 [scene]을 찍은 사진. 시각은 지금. */
    private fun frame(scene: Int, motion: Float? = 0.1f) =
        CameraFrame(byteArrayOf(scene.toByte()), width = 1, height = 1, timestampMs = clock.ms, motion = motion)

    private fun waitUntil(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 2_000
        while (!condition() && System.currentTimeMillis() < until) Thread.sleep(5)
    }

    @After
    fun tearDown() {
        monitor?.stop()
    }

    @Test
    fun `장면이 바뀌면 기준 사진과 지금 사진으로 onChange를 부른다`() {
        val m = monitor()
        m.start()
        val first = frame(scene = 1)
        m.markSent(first)
        clock.ms += 9_000
        val second = frame(scene = 2)
        provider.update(second)
        waitUntil { changes.isNotEmpty() }
        assertEquals(1, changes.size)
        assertSame(first, changes[0].first)
        assertSame(second, changes[0].second)
    }

    @Test
    fun `같은 장면이면 부르지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 9_000
        provider.update(frame(scene = 1))
        waitUntil { comparer.calls.get() > 0 }
        assertEquals(1, comparer.calls.get())
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `기준 사진이 없으면 처음 사진을 기준으로 삼고 바뀌면 알린다`() {
        val m = monitor()
        m.start()
        val first = frame(scene = 1)
        provider.update(first)
        clock.ms += 9_000
        val second = frame(scene = 2)
        provider.update(second)
        waitUntil { changes.isNotEmpty() }
        assertSame(first, changes.single().first)
        assertSame(second, changes.single().second)
    }

    @Test
    fun `8초 안이거나 흔들리면 비교하지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 7_000
        provider.update(frame(scene = 2))
        clock.ms += 2_000
        provider.update(frame(scene = 3, motion = 0.8f))
        Thread.sleep(50)
        assertEquals(0, comparer.calls.get())
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `알린 뒤 보내지 않아도 8초 동안은 다시 알리지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 9_000
        provider.update(frame(scene = 2))
        waitUntil { changes.size == 1 }
        clock.ms += 1_000
        provider.update(frame(scene = 3))
        Thread.sleep(50)
        assertEquals(1, changes.size)
        clock.ms += 8_000
        provider.update(frame(scene = 4))
        waitUntil { changes.size == 2 }
        assertEquals(2, changes.size)
    }

    @Test
    fun `보낸 사진이 새 기준이 된다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 9_000
        val sent = frame(scene = 2)
        m.markSent(sent)
        clock.ms += 9_000
        provider.update(frame(scene = 2))
        Thread.sleep(50)
        assertTrue(changes.isEmpty())
        clock.ms += 1
        val moved = frame(scene = 3)
        provider.update(moved)
        waitUntil { changes.isNotEmpty() }
        assertSame(sent, changes.single().first)
    }

    @Test
    fun `쉬는 동안은 보지 않고 이어서 보면 다시 본다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 9_000
        provider.update(frame(scene = 2))
        Thread.sleep(50)
        assertEquals(0, comparer.calls.get())
        m.resume()
        clock.ms += 1
        provider.update(frame(scene = 3))
        waitUntil { changes.isNotEmpty() }
        assertEquals(1, changes.size)
    }

    @Test
    fun `멈추면 더 부르지 않고 비교 모델을 닫는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.stop()
        waitUntil { comparer.closed }
        assertTrue(comparer.closed)
        assertFalse(m.isRunning)
        clock.ms += 9_000
        provider.update(frame(scene = 2))
        Thread.sleep(50)
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `5분이 지나면 onExpired를 한 번 부르고 멈춘다`() {
        val m = monitor(tickMs = 10)
        m.start()
        clock.ms += WatchPolicy.MAX_DURATION_MS
        waitUntil { expired.get() > 0 }
        Thread.sleep(50)
        assertEquals(1, expired.get())
        assertFalse(m.isRunning)
        waitUntil { comparer.closed }
        assertTrue(comparer.closed)
    }

    @Test
    fun `쉬는 중에 5분이 지나면 이어서 볼 때 끝낸다`() {
        val m = monitor(tickMs = 10)
        m.start()
        m.pause()
        clock.ms += WatchPolicy.MAX_DURATION_MS
        Thread.sleep(50)
        assertEquals(0, expired.get())
        m.resume()
        waitUntil { expired.get() > 0 }
        assertEquals(1, expired.get())
    }

    @Test
    fun `최근 사진이 없으면(절전 모드) 사진을 요청한다`() {
        val requests = AtomicInteger()
        provider.requester = { requests.incrementAndGet() }
        val m = monitor(tickMs = 10)
        m.start()
        waitUntil { requests.get() >= 2 }
        assertTrue(requests.get() >= 2)
    }

    @Test
    fun `최근 사진이 있으면 요청하지 않는다`() {
        val requests = AtomicInteger()
        provider.requester = { requests.incrementAndGet() }
        provider.update(frame(scene = 1))
        val m = monitor(tickMs = 10)
        m.start()
        Thread.sleep(50)
        assertEquals(0, requests.get())
    }

    @Test
    fun `비교 모델을 만들지 못하면 onExpired로 끝낸다`() {
        val m = monitor(factory = { error("모델 없음") })
        m.start()
        waitUntil { expired.get() > 0 }
        assertEquals(1, expired.get())
        assertFalse(m.isRunning)
    }
}

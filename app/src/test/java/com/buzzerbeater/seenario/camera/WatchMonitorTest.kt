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
import kotlin.math.cos
import kotlin.math.sin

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
    private val moves = CopyOnWriteArrayList<CameraFrame>()
    private var monitor: WatchMonitor? = null

    private fun monitor(
        factory: () -> SceneComparer = { comparer },
        tickMs: Long = 60_000,
    ) = WatchMonitor(
        frames = provider,
        comparerFactory = factory,
        onChange = { prev, cur -> changes += prev to cur },
        onExpired = { expired.incrementAndGet() },
        onMoved = { cur -> moves += cur },
        now = { clock.ms },
        log = {},
        callbackContext = Dispatchers.Unconfined,
        workerDispatcher = Dispatchers.Unconfined,
        tickMs = tickMs,
    ).also { monitor = it }

    /** z축으로 [degrees]도 돈 방향(쿼터니언 w, x, y, z). */
    private fun yaw(degrees: Double) = Math.toRadians(degrees / 2).let { floatArrayOf(cos(it).toFloat(), 0f, 0f, sin(it).toFloat()) }

    /** 장면 [scene]을 찍은 사진. 시각은 지금. [turned]는 폰 방향(도), [steps]가 크면 걷는 중. */
    private fun frame(scene: Int, motion: Float? = 0.1f, turned: Double = 0.0, steps: Int = 0) =
        CameraFrame(
            byteArrayOf(scene.toByte()), width = 1, height = 1, timestampMs = clock.ms, motion = motion,
            orientation = yaw(turned), steps = steps,
        )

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
    fun `5초 안이거나 흔들리면 비교하지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 4_000
        provider.update(frame(scene = 2))
        clock.ms += 2_000
        provider.update(frame(scene = 3, motion = 0.8f))
        Thread.sleep(50)
        assertEquals(0, comparer.calls.get())
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `알린 뒤 보내지 않아도 5초 동안은 다시 알리지 않는다`() {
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

    /** 움직인 뒤 자리 잡는 시간을 넘긴다. */
    private fun settle() {
        clock.ms += WatchPolicy.SETTLE_MS
    }

    @Test
    fun `폰을 돌렸으면 비교하지 않고 자리 잡은 뒤 새 기준으로 삼아 onMoved를 부른다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 9_000
        provider.update(frame(scene = 2, turned = 60.0))
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        // 자리 잡기 전 사진은 기준이 되지 않는다.
        clock.ms += 500
        provider.update(frame(scene = 2, turned = 60.0))
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        settle()
        val settled = frame(scene = 2, turned = 60.0)
        provider.update(settled)
        waitUntil { moves.isNotEmpty() }
        assertSame(settled, moves.single())
        assertEquals(0, comparer.calls.get())
        assertTrue(changes.isEmpty())
        // 새 기준과 같은 장면이면 조용하다.
        clock.ms += 9_000
        provider.update(frame(scene = 2, turned = 60.0))
        waitUntil { comparer.calls.get() > 0 }
        assertTrue(changes.isEmpty())
        // 새 기준에서 장면이 바뀌면 새 기준과 비교해 알린다.
        clock.ms += 1
        provider.update(frame(scene = 3, turned = 60.0))
        waitUntil { changes.isNotEmpty() }
        assertSame(settled, changes.single().first)
    }

    @Test
    fun `보낸 지 5초 안에 돌았으면 버리지 않고 5초가 지나면 알린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 1_000
        provider.update(frame(scene = 2, turned = 60.0))
        settle()
        provider.update(frame(scene = 2, turned = 60.0))
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        // 아직 5초 전이면 기다린다.
        clock.ms += 1_000
        provider.update(frame(scene = 2, turned = 60.0))
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        // 보낸 지 5초가 되면 그때 사진으로 알린다.
        clock.ms = clock.ms - 3_500 + WatchPolicy.MIN_SEND_INTERVAL_MS
        val settled = frame(scene = 2, turned = 60.0)
        provider.update(settled)
        waitUntil { moves.isNotEmpty() }
        assertSame(settled, moves.single())
        assertEquals(0, comparer.calls.get())
        // 그 사진이 새 기준이다.
        clock.ms += 9_000
        provider.update(frame(scene = 3, turned = 60.0))
        waitUntil { changes.isNotEmpty() }
        assertSame(settled, changes.single().first)
    }

    @Test
    fun `알림을 읽는 동안(듣기 없음) 폰을 돌렸으면 알린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        // 오래전 듣기 알림은 상관없다.
        provider.markCue()
        clock.ms += 10_000
        m.pause()
        clock.ms += 6_000
        m.resume()
        provider.update(frame(scene = 2, turned = 70.0))
        settle()
        val settled = frame(scene = 2, turned = 70.0)
        provider.update(settled)
        waitUntil { moves.isNotEmpty() }
        assertSame(settled, moves.single())
    }

    @Test
    fun `말을 마치고 이어서 본 뒤에 돌리면 알린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 9_000
        m.resume()
        // 이어서 본 첫 사진은 그대로다(쉬는 동안 움직이지 않음). 흔들려도 방향으로 판단한다.
        provider.update(frame(scene = 1, motion = 0.8f))
        clock.ms += 1_000
        provider.update(frame(scene = 2, turned = 90.0, motion = 1.5f))
        clock.ms += 1_000
        provider.update(frame(scene = 2, turned = 90.0))
        settle()
        val settled = frame(scene = 2, turned = 90.0)
        provider.update(settled)
        waitUntil { moves.isNotEmpty() }
        assertSame(settled, moves.single())
    }

    @Test
    fun `질문하는 동안(듣기 알림 있음) 다른 곳을 비추게 됐어도 알린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 1_000
        provider.markCue()
        clock.ms += 500
        m.pause()
        clock.ms += 20_000
        m.resume()
        provider.update(frame(scene = 2, turned = 166.0))
        settle()
        val settled = frame(scene = 2, turned = 166.0)
        provider.update(settled)
        waitUntil { moves.isNotEmpty() }
        assertSame(settled, moves.single())
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `쉬는 동안 다른 곳을 향해 자리 잡았으면 이어서 볼 때 바로 알린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 4_000
        provider.update(frame(scene = 2, turned = 120.0))
        clock.ms += 1_000
        provider.update(frame(scene = 2, turned = 118.0))
        clock.ms += 1_000
        val latest = frame(scene = 2, turned = 121.0)
        provider.update(latest)
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        assertEquals(0, comparer.calls.get())
        clock.ms += 500
        m.resume()
        waitUntil { moves.isNotEmpty() }
        assertSame(latest, moves.single())
        // 그 사진이 새 기준이다.
        clock.ms += 9_000
        provider.update(frame(scene = 3, turned = 121.0))
        waitUntil { changes.isNotEmpty() }
        assertSame(latest, changes.single().first)
    }

    @Test
    fun `쉬는 동안 돌렸지만 아직 자리 잡는 중이면 남은 시간만 기다린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 9_000
        provider.update(frame(scene = 2, turned = 90.0))
        clock.ms += 500
        m.resume()
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        clock.ms += 500
        provider.update(frame(scene = 2, turned = 90.0))
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        // 쉬는 동안 머물기 시작한 때부터 1.5초.
        clock.ms += 500
        val settled = frame(scene = 2, turned = 90.0)
        provider.update(settled)
        waitUntil { moves.isNotEmpty() }
        assertSame(settled, moves.single())
    }

    @Test
    fun `쉬는 동안 돌렸다가 원래 방향으로 돌아오면 알리지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 1_000
        provider.update(frame(scene = 2, turned = 100.0))
        clock.ms += 2_000
        provider.update(frame(scene = 2, turned = 100.0))
        clock.ms += 1_000
        provider.update(frame(scene = 1, turned = 5.0))
        clock.ms += 2_000
        provider.update(frame(scene = 1, turned = 6.0))
        m.resume()
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
    }

    @Test
    fun `쉬는 동안 자리 잡았어도 보낸 지 5초 안이면 5초까지 기다린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 500
        provider.update(frame(scene = 2, turned = 90.0))
        clock.ms += 2_000
        provider.update(frame(scene = 2, turned = 90.0))
        m.resume()
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        clock.ms += 2_500
        val later = frame(scene = 2, turned = 90.0)
        provider.update(later)
        waitUntil { moves.isNotEmpty() }
        assertSame(later, moves.single())
    }

    @Test
    fun `쉬는 동안 흔들리면 자리 잡은 것으로 보지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        m.pause()
        clock.ms += 9_000
        provider.update(frame(scene = 2, turned = 90.0))
        clock.ms += 2_000
        provider.update(frame(scene = 2, turned = 90.0, motion = 1.2f))
        m.resume()
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
    }

    @Test
    fun `질문하려고 입에 댔다가 원래 방향으로 내리면 알리지 않는다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        provider.markCue()
        m.pause()
        clock.ms += 10_000
        m.resume()
        val back = frame(scene = 1, turned = 12.0)
        provider.update(back)
        waitUntil { comparer.calls.get() > 0 }
        assertTrue(moves.isEmpty())
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `걸었으면 비교하지 않고 멈춘 뒤 자리 잡으면 새 기준으로 onMoved를 부른다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 1_000
        provider.update(frame(scene = 2, steps = 6, motion = 1f))
        clock.ms += 1_000
        provider.update(frame(scene = 3, steps = 6))
        clock.ms += 8_000
        val stopped = frame(scene = 4)
        provider.update(stopped)
        waitUntil { moves.isNotEmpty() }
        assertSame(stopped, moves.single())
        assertEquals(0, comparer.calls.get())
        // 다시 걸으면 또 알린다. 멈춘 직후 사진은 자리 잡기 전이라 기준이 되지 않는다.
        clock.ms += 1_000
        provider.update(frame(scene = 5, steps = 6))
        clock.ms += 1_000
        provider.update(frame(scene = 6))
        Thread.sleep(50)
        assertEquals(1, moves.size)
        clock.ms += 8_000
        provider.update(frame(scene = 7))
        waitUntil { moves.size == 2 }
        assertEquals(2, moves.size)
    }

    @Test
    fun `걷다가 5초 안에 멈추면 5초가 지난 뒤 알린다`() {
        val m = monitor()
        m.start()
        m.markSent(frame(scene = 1))
        clock.ms += 1_000
        provider.update(frame(scene = 2, steps = 6))
        clock.ms += 2_000
        provider.update(frame(scene = 3))
        Thread.sleep(50)
        assertTrue(moves.isEmpty())
        clock.ms += 2_000
        val stopped = frame(scene = 3)
        provider.update(stopped)
        waitUntil { moves.isNotEmpty() }
        assertSame(stopped, moves.single())
    }
}

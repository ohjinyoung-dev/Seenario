package com.buzzerbeater.seenario.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class StepWindowTest {

    private val g = 9.81f

    /** [seconds]초 동안 50Hz로 [signal](t초 → 중력 뺀 가속도)을 넣고 끝 시각의 봉우리 수. */
    private fun count(seconds: Double, signal: (Double) -> Double): Int? {
        val w = StepWindow(windowMs = 4_000, minSamples = 20)
        var t = 0L
        while (t <= (seconds * 1000).toLong()) {
            w.add(t, g + signal(t / 1000.0).toFloat())
            t += 20
        }
        return w.steps(t - 20)
    }

    @Test
    fun `걸으면(초당 2걸음, 3 m_s2) 4초에 6번 넘게 센다`() {
        val steps = count(4.0) { 3 * sin(2 * PI * 2 * it) }!!
        assertTrue("걸음 $steps", steps >= 6)
    }

    @Test
    fun `천천히 걸어도(초당 1걸음, 2 m_s2) 기준을 넘는다`() {
        val steps = count(4.0) { 2 * sin(2 * PI * 1 * it) }!!
        assertTrue("걸음 $steps", steps >= WatchPolicy.WALK_MIN_STEPS)
    }

    @Test
    fun `가만히 들고 있으면 0이다`() {
        assertEquals(0, count(4.0) { 0.2 * sin(2 * PI * 5 * it) })
    }

    @Test
    fun `폰을 한 번 크게 돌리면(봉우리 1~2번) 걷기가 아니다`() {
        // 0.8초 동안 크게 한 번 휘두르고, 반대로 한 번 더.
        val steps = count(4.0) { t -> 4 * exp(-((t - 1.5) / 0.15).let { it * it }) + 3 * exp(-((t - 2.3) / 0.15).let { it * it }) }!!
        assertTrue("걸음 $steps", steps < WatchPolicy.WALK_MIN_STEPS)
    }

    @Test
    fun `손떨림처럼 빠른 진동은 간격이 짧아 적게 센다`() {
        val steps = count(4.0) { 2 * sin(2 * PI * 8 * it) }!!
        assertTrue("걸음 $steps", steps <= 14)
    }

    @Test
    fun `값이 모자라면 모른다`() {
        val w = StepWindow(windowMs = 4_000, minSamples = 20)
        w.add(0, g)
        assertNull(w.steps(0))
    }
}

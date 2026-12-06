package com.buzzerbeater.seenario.voice

import com.buzzerbeater.seenario.voice.BackExit.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackExitTest {

    @Test
    fun singlePress_exitsAtOnce() {
        assertEquals(Action.EXIT, BackExit().onBack(nowMs = 0, singlePress = true))
    }

    @Test
    fun twoPressesWithinWindow_exit() {
        val exit = BackExit()
        assertEquals(Action.WARN, exit.onBack(1_000, singlePress = false))
        assertEquals(Action.EXIT, exit.onBack(1_000 + BackExit.WINDOW_MS, singlePress = false))
    }

    @Test
    fun secondPressAfterWindow_warnsAgain() {
        val exit = BackExit()
        assertEquals(Action.WARN, exit.onBack(1_000, singlePress = false))
        assertEquals(Action.WARN, exit.onBack(1_001 + BackExit.WINDOW_MS, singlePress = false))
        // 다시 시작한 첫 번째에서 3초 안이면 끈다.
        assertEquals(Action.EXIT, exit.onBack(2_000 + BackExit.WINDOW_MS, singlePress = false))
    }

    @Test
    fun reset_cancelsWaiting() {
        val exit = BackExit()
        exit.onBack(0, singlePress = false)
        exit.reset()
        assertEquals(Action.WARN, exit.onBack(500, singlePress = false))
    }

    @Test
    fun singlePress_onlyTalkBackWithButtons() {
        assertTrue(BackExit.singlePress(talkBack = true, navigationMode = 0))
        assertTrue(BackExit.singlePress(talkBack = true, navigationMode = 1))
        assertFalse(BackExit.singlePress(talkBack = true, navigationMode = 2))
        assertFalse(BackExit.singlePress(talkBack = false, navigationMode = 0))
        assertFalse(BackExit.singlePress(talkBack = false, navigationMode = 2))
        // 내비게이션 방식을 모르면 두 번 방식
        assertFalse(BackExit.singlePress(talkBack = true, navigationMode = null))
    }
}

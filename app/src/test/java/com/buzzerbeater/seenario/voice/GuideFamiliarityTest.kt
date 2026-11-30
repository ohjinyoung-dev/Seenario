package com.buzzerbeater.seenario.voice

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideFamiliarityTest {

    /** 휴대폰 저장소 대신 쓰는 메모리 저장소. */
    private class FakeStorage(var counts: GuideCounts = GuideCounts()) : GuideFamiliarityStorage {
        var loadCount = 0

        override suspend fun load(): GuideCounts {
            loadCount++
            return counts
        }

        override suspend fun increment(talkBack: Boolean) {
            counts = if (talkBack) counts.copy(talkBack = counts.talkBack + 1) else counts.copy(plain = counts.plain + 1)
        }
    }

    @Test
    fun `한 실행에서 여러 번 성공해도 한 번만 센다`() = runBlocking {
        val storage = FakeStorage()
        val familiarity = GuideFamiliarity(storage)
        assertTrue(familiarity.recordSuccess(talkBack = false))
        repeat(9) { assertFalse(familiarity.recordSuccess(talkBack = false)) }
        assertEquals(GuideCounts(plain = 1), storage.counts)
    }

    @Test
    fun `TalkBack 켜짐과 꺼짐은 따로 센다`() = runBlocking {
        val storage = FakeStorage()
        GuideFamiliarity(storage).recordSuccess(talkBack = true)
        GuideFamiliarity(storage).recordSuccess(talkBack = false)
        GuideFamiliarity(storage).recordSuccess(talkBack = true)
        assertEquals(GuideCounts(plain = 1, talkBack = 2), storage.counts)
    }

    @Test
    fun `이번 실행의 성공은 켤 때 읽은 횟수에 섞이지 않는다`() = runBlocking {
        val storage = FakeStorage(GuideCounts(plain = 2))
        val familiarity = GuideFamiliarity(storage)
        familiarity.recordSuccess(talkBack = false)
        assertEquals(GuideCounts(plain = 2), familiarity.load())
        assertEquals(1, storage.loadCount)
        // 다음 실행부터 반영된다.
        assertEquals(GuideCounts(plain = 3), GuideFamiliarity(storage).load())
    }

    @Test
    fun `성공한 실행이 3번 쌓이면 익숙한 사용자다`() {
        assertFalse(GuideFamiliarity.isFamiliar(GuideCounts(plain = 2), talkBack = false))
        assertTrue(GuideFamiliarity.isFamiliar(GuideCounts(plain = 3), talkBack = false))
        // TalkBack을 처음 켜면 다시 처음 사용자다.
        assertFalse(GuideFamiliarity.isFamiliar(GuideCounts(plain = 3), talkBack = true))
        assertTrue(GuideFamiliarity.isFamiliar(GuideCounts(talkBack = 3), talkBack = true))
    }
}

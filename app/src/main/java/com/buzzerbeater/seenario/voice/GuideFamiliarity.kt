package com.buzzerbeater.seenario.voice

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** TalkBack 켜짐/꺼짐별 "성공한 실행" 횟수. */
data class GuideCounts(val plain: Int = 0, val talkBack: Int = 0) {
    fun of(talkBack: Boolean): Int = if (talkBack) this.talkBack else plain
}

/** "성공한 실행" 횟수를 휴대폰 안에 저장하는 곳. */
interface GuideFamiliarityStorage {
    suspend fun load(): GuideCounts

    /** [talkBack] 상태의 횟수에 1을 더한다. */
    suspend fun increment(talkBack: Boolean)
}

/**
 * 사용자가 조작에 익숙해졌는지 판단해 시작 안내와 힌트 글을 줄인다.
 *
 * - 한 번 켠 동안(프로세스, 시작 안내도 프로세스당 한 번) 처음 성공했을 때만 그때 TalkBack 상태의 횟수에 1을 더한다.
 *   한 실행에서 열 번 성공해도 1번이다. 첫날 이것저것 해 본 사람이 다음 날 바로 짧은 안내를 듣지 않게 하려는 것.
 * - TalkBack 켜짐/꺼짐은 조작이 달라서 따로 센다.
 * - 익숙한지는 켤 때 읽은 횟수([load])로 그 실행 동안 판단한다. 이번 실행에서 기준을 채워도 다음 실행부터 짧아진다.
 * - 성공: 말로 한 명령이 인식됨, 길게 눌러 묘사. 화면 밀기는 세지 않는다(실수로 밀 수 있고, 시작 안내가 가르치는 건 누르고 말하기라서).
 */
class GuideFamiliarity(private val storage: GuideFamiliarityStorage) {
    private val mutex = Mutex()
    private var snapshot: GuideCounts? = null
    private var recordedThisLaunch = false

    /** 켤 때의 횟수. 처음 한 번만 저장소에서 읽고 이후에는 그 값을 그대로 돌려준다(이번 실행의 성공은 반영하지 않음). */
    suspend fun load(): GuideCounts = mutex.withLock { loadLocked() }

    /** 성공했을 때 부른다. 이번 실행에서 처음이면 [talkBack] 상태의 횟수에 1을 더하고 true를 돌려준다. */
    suspend fun recordSuccess(talkBack: Boolean): Boolean = mutex.withLock {
        if (recordedThisLaunch) return@withLock false
        // 켤 때 횟수를 먼저 읽어 둬야 이번 성공이 이번 실행의 판단에 섞이지 않는다.
        loadLocked()
        recordedThisLaunch = true
        storage.increment(talkBack)
        true
    }

    private suspend fun loadLocked(): GuideCounts =
        snapshot ?: storage.load().also { snapshot = it }

    companion object {
        /** 성공한 실행이 이만큼 쌓이면 짧게 안내한다. */
        const val FAMILIAR_LAUNCHES = 3

        fun isFamiliar(counts: GuideCounts, talkBack: Boolean): Boolean = counts.of(talkBack) >= FAMILIAR_LAUNCHES
    }
}

private val Context.usageGuideDataStore: DataStore<Preferences> by preferencesDataStore(name = "usage_guide")

/** DataStore(Preferences)에 저장한다. 읽기/쓰기 실패는 로그만 남기고 넘어간다(읽기 실패면 처음 사용자로 본다). */
class DataStoreGuideFamiliarityStorage(context: Context) : GuideFamiliarityStorage {
    private val dataStore = context.applicationContext.usageGuideDataStore

    override suspend fun load(): GuideCounts = try {
        val prefs = dataStore.data.first()
        GuideCounts(plain = prefs[KEY_PLAIN] ?: 0, talkBack = prefs[KEY_TALKBACK] ?: 0)
    } catch (e: IOException) {
        Log.e(TAG, "성공한 실행 횟수 읽기 실패", e)
        GuideCounts()
    }

    override suspend fun increment(talkBack: Boolean) {
        val key = if (talkBack) KEY_TALKBACK else KEY_PLAIN
        try {
            dataStore.edit { it[key] = (it[key] ?: 0) + 1 }
        } catch (e: IOException) {
            Log.e(TAG, "성공한 실행 횟수 저장 실패", e)
        }
    }

    private companion object {
        const val TAG = "SEENARIO"
        val KEY_PLAIN = intPreferencesKey("successful_launches_plain")
        val KEY_TALKBACK = intPreferencesKey("successful_launches_talkback")
    }
}

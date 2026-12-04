package com.buzzerbeater.seenario.agent

import android.util.Log
import com.buzzerbeater.seenario.data.UserSettingsRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import kotlin.coroutines.cancellation.CancellationException

/**
 * 에이전트가 쌓은 사용자 기억을 지운다("기억 지워줘").
 *
 * - `memories`: 다녀간 곳(visit)과 들려준 이야기(story) 행을 모두 지운다(RLS로 본인 행만).
 * - `user_profile.summary`: 지우기 정책이 없어 빈 글로 바꾼다. 아직 테이블이 없는 DB거나 행이 없으면
 *   지울 것이 없으므로 실패해도 무시하고 로그만 남긴다.
 * 로그에는 기억 내용을 남기지 않는다.
 */
class MemoryStore(
    private val supabase: SupabaseClient,
    private val userRepository: UserSettingsRepository = UserSettingsRepository(supabase),
) {
    /** 기억을 모두 지운다. `memories` 삭제에 실패하면 예외를 던진다. */
    suspend fun clearAll() {
        val userId = userRepository.ensureSignedIn()
        supabase.from(MEMORIES).delete { filter { eq("user_id", userId) } }
        try {
            supabase.from(PROFILE).update(mapOf("summary" to "")) { filter { eq("user_id", userId) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "프로필 요약 비우기 실패(테이블이 아직 없을 수 있음): ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "SEENARIO_AGENT"
        const val MEMORIES = "memories"
        const val PROFILE = "user_profile"
    }
}

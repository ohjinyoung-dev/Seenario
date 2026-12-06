package com.buzzerbeater.seenario.share

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 엽서 파일을 만들고 안드로이드 공유 창을 연다.
 *
 * 엽서는 공유할 때만 앱 캐시의 `share/` 폴더에 한 장 쓰고, 갤러리에는 저장하지 않는다.
 * 받는 앱이 언제 다 읽을지 알 수 없어서 바로 지우지 않고, 다음 공유 전과 앱을 켤 때 [clear]로 지운다.
 * FileProvider 경로는 `res/xml/share_paths.xml`.
 */
class PostcardSharer(private val context: Context) {

    private val dir = File(context.cacheDir, DIR)

    /** 지난 엽서 파일을 지운다. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
        Unit
    }

    /** [share]의 결과. */
    enum class Result {
        /** 공유 창 또는 카카오톡을 열었다. */
        OPENED,

        /** 카카오톡을 열 수 없었다(설치 안 됨 등). 아무것도 열지 않았으므로 안내 뒤 [kakao] 없이 다시 부르면 된다. */
        KAKAO_UNAVAILABLE,

        /** 엽서를 만들거나 여는 데 실패했다. */
        FAILED,
    }

    /**
     * 엽서를 그려 파일로 쓰고 공유 창을 연다.
     * [kakao]면 공유 창 없이 카카오톡의 공유 화면(친구 고르기)을 바로 연다.
     * 패키지 공개 범위 때문에 카카오톡 설치 여부를 미리 알 수 없어서(매니페스트 `<queries>` 없음), 열어 보고 안 되면 [Result.KAKAO_UNAVAILABLE].
     */
    suspend fun share(activity: Activity, text: String, photoJpeg: ByteArray?, kakao: Boolean = false): Result {
        val file = try {
            withContext(Dispatchers.IO) {
                val bytes = PostcardRenderer.render(text, photoJpeg)
                dir.listFiles()?.forEach { it.delete() }
                dir.mkdirs()
                File(dir, FILE_NAME).apply { writeBytes(bytes) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "엽서 만들기 실패", e)
            return Result.FAILED
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            // 엽서 안의 글은 화면 낭독기가 읽을 수 없어서 같은 글을 함께 보낸다(받는 앱이 무시할 수도 있음).
            putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val photo = if (photoJpeg != null) "있음" else "없음"
        if (kakao) {
            return try {
                activity.startActivity(send.setPackage(KAKAO_PACKAGE))
                Log.d(TAG, "카카오톡 공유 열기 (사진 $photo)")
                Result.OPENED
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "카카오톡을 열 수 없음 → 공유 창으로 대신")
                Result.KAKAO_UNAVAILABLE
            } catch (e: Exception) {
                Log.e(TAG, "카카오톡 공유 열기 실패", e)
                Result.KAKAO_UNAVAILABLE
            }
        }
        return try {
            activity.startActivity(Intent.createChooser(send, CHOOSER_TITLE))
            Log.d(TAG, "공유 창 열기 (사진 $photo)")
            Result.OPENED
        } catch (e: Exception) {
            Log.e(TAG, "공유 창 열기 실패", e)
            Result.FAILED
        }
    }

    private companion object {
        const val TAG = "SEENARIO_SHARE"
        const val DIR = "share"
        const val FILE_NAME = "postcard.jpg"
        const val CHOOSER_TITLE = "엽서 보내기"
        const val KAKAO_PACKAGE = "com.kakao.talk"
    }
}

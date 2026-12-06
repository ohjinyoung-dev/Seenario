package com.buzzerbeater.seenario.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * 기기에서 [SceneEmbedder]가 돌아가는지, 사진 1장 계산 시간이 얼마인지 잰다(로그 태그 SEENARIO_CAMERA).
 * 그림으로 만든 장면이라 유사도 값은 임계값 맞추기에 쓰지 않는다(실제 카메라 사진으로 따로 맞춘다).
 */
@RunWith(AndroidJUnit4::class)
class SceneEmbedderDeviceTest {

    /** 카메라 사진 크기(긴 변 768)의 그림 장면. [person]이면 가운데에 사람만 한 어두운 모양을 넣는다. */
    private fun scene(shift: Int = 0, person: Boolean = false, other: Boolean = false, ts: Long = 0): CameraFrame {
        val bmp = Bitmap.createBitmap(768, 576, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (other) {
            c.drawColor(Color.rgb(30, 90, 40))
            p.color = Color.rgb(220, 200, 60)
            for (i in 0 until 12) c.drawCircle(60f + i * 60f, 300f + (i % 3) * 60f, 40f, p)
        } else {
            p.shader = LinearGradient(0f, 0f, 0f, 576f, Color.rgb(120, 170, 230), Color.rgb(200, 190, 170), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 768f, 576f, p)
            p.shader = null
            p.color = Color.rgb(90, 70, 50)
            c.drawRect(100f + shift, 250f, 300f + shift, 500f, p)
            p.color = Color.rgb(60, 110, 60)
            c.drawCircle(560f + shift, 280f, 110f, p)
            if (person) {
                p.color = Color.rgb(40, 40, 50)
                c.drawCircle(400f, 230f, 45f, p)
                c.drawRect(340f, 280f, 460f, 560f, p)
            }
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out)
        bmp.recycle()
        return CameraFrame(out.toByteArray(), 768, 576, ts)
    }

    @Test
    fun measure() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val t0 = SystemClock.elapsedRealtime()
        val embedder = SceneEmbedder(context)
        Log.d(TAG, "측정: 모델 읽기 ${SystemClock.elapsedRealtime() - t0}ms")
        embedder.use {
            val base = scene()
            // 처음 몇 번은 데우기, 그다음 20번을 잰다(매번 새 사진 객체라 캐시를 쓰지 않음).
            repeat(3) { i -> it.similarity(base, scene(shift = 1, ts = i.toLong())) }
            val times = (0 until 20).map { i ->
                val f = scene(shift = i % 5, ts = 100L + i)
                val s = SystemClock.elapsedRealtimeNanos()
                it.similarity(base, f)
                (SystemClock.elapsedRealtimeNanos() - s) / 1_000_000.0
            }.sorted()
            Log.d(TAG, "측정: 사진 1장(디코드+임베딩+비교) 평균 %.1fms, 중앙 %.1fms, 최대 %.1fms".format(times.average(), times[times.size / 2], times.last()))

            val same = it.similarity(base, scene(ts = 1))
            val shifted = it.similarity(base, scene(shift = 10, ts = 2))
            val person = it.similarity(base, scene(person = true, ts = 3))
            val other = it.similarity(base, scene(other = true, ts = 4))
            Log.d(TAG, "측정: 유사도 같은 장면 %.3f, 조금 밀림 %.3f, 사람 등장 %.3f, 다른 장면 %.3f".format(same, shifted, person, other))
            assertTrue(same > 0.99f)
            assertTrue(other < same)
        }
    }

    private companion object {
        const val TAG = "SEENARIO_CAMERA"
    }
}

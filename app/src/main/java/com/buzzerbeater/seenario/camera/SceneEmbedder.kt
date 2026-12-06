package com.buzzerbeater.seenario.camera

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Embedding
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder

/**
 * CNN(MobileNet-V3 Small 임베더, MediaPipe [ImageEmbedder])으로 사진을 벡터로 바꿔 코사인 유사도를 잰다.
 *
 * - 모델은 `assets/`[MODEL_ASSET](Google MediaPipe 공식 image_embedder 모델, float32)이다.
 * - 만들 때 모델을 읽으므로 지켜보기를 시작할 때 작업 스레드에서 만들고, 끝나면 [close]한다.
 * - 기준 사진은 여러 번 비교하므로 최근 몇 장의 벡터만 메모리에 들고 있는다(사진·벡터 모두 저장하지 않음).
 * - 한 사진의 계산 시간(디코드 포함)을 [TAG] 로그로 남긴다.
 */
class SceneEmbedder(context: Context) : SceneComparer {

    private val embedder: ImageEmbedder = ImageEmbedder.createFromOptions(
        context,
        ImageEmbedder.ImageEmbedderOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build())
            .setRunningMode(RunningMode.IMAGE)
            .setL2Normalize(true)
            .setQuantize(false)
            .build(),
    )

    /** 최근에 계산한 벡터(사진 객체 기준). 기준 사진과 지금 사진이면 충분하다. */
    private val cache = LinkedHashMap<CameraFrame, Embedding>()

    @Synchronized
    override fun similarity(a: CameraFrame, b: CameraFrame): Float =
        ImageEmbedder.cosineSimilarity(embed(a), embed(b)).toFloat()

    private fun embed(frame: CameraFrame): Embedding {
        cache[frame]?.let { return it }
        val start = SystemClock.elapsedRealtimeNanos()
        val bitmap = BitmapFactory.decodeByteArray(
            frame.jpeg, 0, frame.jpeg.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize(frame.width, frame.height) },
        ) ?: error("사진을 읽지 못했어요")
        val decoded = SystemClock.elapsedRealtimeNanos()
        val image = BitmapImageBuilder(bitmap).build()
        val embedding = try {
            embedder.embed(image).embeddingResult().embeddings().first()
        } finally {
            image.close()
            bitmap.recycle()
        }
        val done = SystemClock.elapsedRealtimeNanos()
        Log.d(TAG, "임베딩 ${(done - start) / 1_000_000}ms(디코드 ${(decoded - start) / 1_000_000}ms)")
        cache[frame] = embedding
        while (cache.size > CACHE_SIZE) cache.remove(cache.keys.first())
        return embedding
    }

    @Synchronized
    override fun close() {
        cache.clear()
        embedder.close()
    }

    companion object {
        const val MODEL_ASSET = "mobilenet_v3_small.tflite"

        /** 모델 입력이 224px이라, 짧은 변이 이보다 작아지지 않는 만큼만 줄여서 디코드한다. */
        private const val MODEL_INPUT_PX = 224
        private const val CACHE_SIZE = 3
        private const val TAG = "SEENARIO_CAMERA"

        internal fun sampleSize(width: Int, height: Int): Int {
            var sample = 1
            while (minOf(width, height) / (sample * 2) >= MODEL_INPUT_PX) sample *= 2
            return sample
        }
    }
}

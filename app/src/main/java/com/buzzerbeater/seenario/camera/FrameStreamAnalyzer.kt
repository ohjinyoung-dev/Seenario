package com.buzzerbeater.seenario.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Range
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * CameraX ImageAnalysis 프레임을 일정 간격(기본 1fps)으로 골라
 * 회전 보정 → 긴 변 [maxEdgePx]로 축소 → JPEG 인코딩한 뒤 [frames]로 내보낸다.
 *
 * Gemini Live API 권장 입력이 1fps·저해상도라서 기본값을 그에 맞췄다.
 * 소비자가 느리면 가장 최신 프레임만 남기고 버린다.
 *
 * [motion](자이로)을 주면 흔들리는 순간은 건너뛰고 덜 흔들릴 때 찍는다.
 * 다만 [intervalMs]의 [MAX_WAIT_FACTOR]배가 지나면 흔들려도 찍는다(사진이 너무 오래되지 않게).
 * 요청받은 프레임(절전 모드)은 [REQUEST_STEADY_WAIT_MS]까지만 덜 흔들릴 때를 기다린다.
 */
class FrameStreamAnalyzer(
    private val intervalMs: Long = 1_000L,
    private val maxEdgePx: Int = 768,
    private val jpegQuality: Int = 70,
) : ImageAnalysis.Analyzer {

    private val _frames = MutableSharedFlow<CameraFrame>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val frames: SharedFlow<CameraFrame> = _frames.asSharedFlow()

    @Volatile
    var enabled: Boolean = true

    /** true면(절전 모드) 1초마다 만들지 않고 [requestFrame]으로 요청받았을 때만 1장 만든다. */
    @Volatile
    var onDemand: Boolean = false

    /** 지금 폰 움직임(rad/s)을 알려 주는 함수. 없으면 움직임을 보지 않는다. */
    @Volatile
    var motion: (() -> Float?)? = null

    /** 지금 폰 방향과 걷는 정도를 알려 주는 함수(지켜보기 모드용). 없으면 사진에 적지 않는다. */
    @Volatile
    var pose: (() -> MotionPose)? = null

    @Volatile
    private var requested = false

    @Volatile
    private var requestedAtMs = 0L

    @Volatile
    private var lastEmitMs = 0L

    /** 다음 프레임을 바로 만들어 내보내게 한다(절전 모드에서 사진이 필요할 때). */
    fun requestFrame() {
        requestedAtMs = SystemClock.elapsedRealtime()
        requested = true
    }

    override fun analyze(image: ImageProxy) {
        image.use {
            val now = SystemClock.elapsedRealtime()
            if (!enabled || _frames.subscriptionCount.value == 0) return
            val moving = motion?.invoke()
            val shaky = moving != null && moving > FramePick.STEADY_MAX
            if (requested) {
                if (shaky && now - requestedAtMs < REQUEST_STEADY_WAIT_MS) return
                requested = false
            } else if (onDemand || now - lastEmitMs < intervalMs) {
                return
            } else if (shaky && now - lastEmitMs < intervalMs * MAX_WAIT_FACTOR) {
                return
            }
            lastEmitMs = now

            val frame = encode(it, now, moving, pose?.invoke())
            _frames.tryEmit(frame)
        }
    }

    private fun encode(image: ImageProxy, timestampMs: Long, motion: Float?, pose: MotionPose?): CameraFrame {
        val source = image.toBitmap()
        val rotation = image.imageInfo.rotationDegrees
        val scale = minOf(1f, maxEdgePx.toFloat() / max(source.width, source.height))

        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(rotation.toFloat())
        }
        val output = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)

        val bytes = ByteArrayOutputStream().use { out ->
            output.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            out.toByteArray()
        }
        val width = output.width
        val height = output.height
        if (output !== source) output.recycle()
        source.recycle()

        return CameraFrame(bytes, width, height, timestampMs, motion, pose?.orientation, pose?.accelSd)
    }

    companion object {
        /** 흔들려서 건너뛰는 것은 [intervalMs]의 이 배수까지(기본 1초 → 2초). */
        const val MAX_WAIT_FACTOR = 2

        /** 요청받은 프레임은 이 시간까지만 덜 흔들릴 때를 기다린다([LatestFrameProvider.fresh]는 1초까지 기다림). */
        const val REQUEST_STEADY_WAIT_MS = 400L

        /**
         * 이 분석기에 맞게 설정된 ImageAnalysis use case를 만든다.
         * [powerSave]면 YUV로 받는다. 프레임마다 RGBA로 바꾸는 일을 하지 않고, 필요할 때만 [ImageProxy.toBitmap]으로 바꾼다.
         */
        fun buildUseCase(powerSave: Boolean = false, fps: Range<Int>? = null): ImageAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(
                if (powerSave) ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888 else ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888,
            )
            .also { builder -> fps?.let { setTargetFps(builder, it) } }
            .build()

        /** 카메라 프레임 속도를 [fps] 범위로 요청한다(미리보기와 분석 모두 같은 값을 줘야 한다). */
        @OptIn(ExperimentalCamera2Interop::class)
        fun setTargetFps(builder: ExtendableBuilder<*>, fps: Range<Int>) {
            Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
        }
    }
}

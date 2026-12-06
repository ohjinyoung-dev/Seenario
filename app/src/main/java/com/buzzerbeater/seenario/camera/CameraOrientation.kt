package com.buzzerbeater.seenario.camera

import android.view.OrientationEventListener
import android.view.Surface

/**
 * 화면은 세로로 고정이라, 폰을 가로로 들고 찍어도 카메라는 세로 기준으로 사진을 돌린다.
 * 폰 기울기([OrientationEventListener]의 각도)를 ImageAnalysis의 targetRotation으로 바꿔
 * 사진(에이전트 요청·엽서)이 실제로 든 방향대로 바로 서게 한다.
 */
object CameraOrientation {

    /**
     * 기울기 [degrees](0~359, 시계 방향)를 Surface 회전 값으로 바꾼다. 평평하게 놓아 알 수 없으면 null(그대로 둠).
     * 각 방향의 가운데 ±45도를 그 방향으로 본다(CameraX 안내와 같은 구간).
     */
    fun surfaceRotation(degrees: Int): Int? = when {
        degrees == OrientationEventListener.ORIENTATION_UNKNOWN -> null
        degrees in 45 until 135 -> Surface.ROTATION_270
        degrees in 135 until 225 -> Surface.ROTATION_180
        degrees in 225 until 315 -> Surface.ROTATION_90
        else -> Surface.ROTATION_0
    }
}

package com.buzzerbeater.seenario.camera

/**
 * 지켜보기 모드에서 두 사진이 얼마나 같은 장면인지 휴대폰 안에서 재는 방법.
 * 구현을 바꿔도(CNN 임베딩 ↔ 픽셀 밝기 비교) [WatchMonitor]는 그대로 쓴다.
 *
 * 무거울 수 있으므로 카메라·메인 스레드가 아닌 곳에서 부른다. 사진은 메모리에서만 다룬다.
 */
interface SceneComparer : AutoCloseable {
    /** 두 사진의 유사도. 1에 가까울수록 같은 장면이다. */
    fun similarity(a: CameraFrame, b: CameraFrame): Float

    /** 모델 등 붙잡고 있는 자원을 놓는다. 지켜보기가 끝나면 부른다. */
    override fun close() {}
}

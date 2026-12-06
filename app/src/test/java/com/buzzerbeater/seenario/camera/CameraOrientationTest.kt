package com.buzzerbeater.seenario.camera

import android.view.OrientationEventListener
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraOrientationTest {

    @Test
    fun portrait_isRotation0() {
        assertEquals(Surface.ROTATION_0, CameraOrientation.surfaceRotation(0))
        assertEquals(Surface.ROTATION_0, CameraOrientation.surfaceRotation(44))
        assertEquals(Surface.ROTATION_0, CameraOrientation.surfaceRotation(315))
        assertEquals(Surface.ROTATION_0, CameraOrientation.surfaceRotation(359))
    }

    @Test
    fun landscapeAndUpsideDown() {
        // 오른쪽으로 돌림(시계 방향 90도)이면 화면 기준으로는 270
        assertEquals(Surface.ROTATION_270, CameraOrientation.surfaceRotation(45))
        assertEquals(Surface.ROTATION_270, CameraOrientation.surfaceRotation(90))
        assertEquals(Surface.ROTATION_180, CameraOrientation.surfaceRotation(180))
        assertEquals(Surface.ROTATION_90, CameraOrientation.surfaceRotation(270))
        assertEquals(Surface.ROTATION_90, CameraOrientation.surfaceRotation(314))
    }

    @Test
    fun flat_isUnknown() {
        assertNull(CameraOrientation.surfaceRotation(OrientationEventListener.ORIENTATION_UNKNOWN))
    }
}

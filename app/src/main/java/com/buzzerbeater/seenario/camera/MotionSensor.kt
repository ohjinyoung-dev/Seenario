package com.buzzerbeater.seenario.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * 자이로로 폰이 지금 얼마나 움직이는지 잰다. 흔들린 사진을 피하는 데 쓴다([FrameStreamAnalyzer], [FramePick]).
 * [motion]은 최근 [WINDOW_MS] 동안 가장 빠르게 돌아간 값(rad/s)이다. 자이로가 없는 기기는 늘 null.
 * 카메라 화면이 켜져 있는 동안만 [start]~[stop]으로 듣는다.
 */
class MotionSensor(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyro: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val window = MotionWindow(WINDOW_MS)

    fun start() {
        val sensor = gyro ?: return
        manager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        manager?.unregisterListener(this)
        window.clear()
    }

    /** 지금 움직임(rad/s). 자이로가 없거나 아직 값이 없으면 null. 어느 스레드에서 불러도 된다. */
    fun motion(): Float? = if (gyro == null) null else window.peak(SystemClock.elapsedRealtime())

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
        window.add(SystemClock.elapsedRealtime(), sqrt(x * x + y * y + z * z))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        const val WINDOW_MS = 250L
    }
}

/** 최근 [windowMs] 동안의 값 중 가장 큰 값을 돌려준다. 센서 스레드와 카메라 스레드가 함께 쓴다. */
class MotionWindow(private val windowMs: Long) {
    private val samples = ArrayDeque<Pair<Long, Float>>()

    @Synchronized
    fun add(timeMs: Long, value: Float) {
        samples.addLast(timeMs to value)
        trim(timeMs)
    }

    /** 값이 하나도 없으면 null. */
    @Synchronized
    fun peak(nowMs: Long): Float? {
        trim(nowMs)
        return samples.maxOfOrNull { it.second }
    }

    @Synchronized
    fun clear() = samples.clear()

    private fun trim(nowMs: Long) {
        while (samples.isNotEmpty() && nowMs - samples.first().first > windowMs) samples.removeFirst()
    }
}

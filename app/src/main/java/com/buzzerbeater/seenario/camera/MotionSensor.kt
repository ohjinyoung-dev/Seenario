package com.buzzerbeater.seenario.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * 폰 움직임 센서. 카메라 화면이 켜져 있는 동안만 [start]~[stop]으로 듣는다.
 * - [motion]: 자이로로 최근 [WINDOW_MS] 동안 가장 빠르게 돌아간 값(rad/s). 흔들린 사진을 피하는 데 쓴다([FrameStreamAnalyzer], [FramePick]).
 * - [pose]: 지금 폰 방향(게임 회전 벡터)과 최근 [ACCEL_WINDOW_MS] 동안 걸음처럼 되풀이된 가속도 봉우리 수([StepWindow]).
 *   지켜보기 모드에서 폰이 돌아갔는지·걷는 중인지 보는 데 쓴다([WatchPolicy]).
 * 센서가 없는 기기는 해당 값이 늘 null.
 */
class MotionSensor(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyro: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val rotation: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val accel: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val window = MotionWindow(WINDOW_MS)
    private val accelWindow = StepWindow(ACCEL_WINDOW_MS, ACCEL_MIN_SAMPLES)

    @Volatile
    private var orientation: FloatArray? = null

    fun start() {
        val m = manager ?: return
        listOfNotNull(gyro, rotation, accel).forEach { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        manager?.unregisterListener(this)
        window.clear()
        accelWindow.clear()
        orientation = null
    }

    /** 지금 움직임(rad/s). 자이로가 없거나 아직 값이 없으면 null. 어느 스레드에서 불러도 된다. */
    fun motion(): Float? = if (gyro == null) null else window.peak(SystemClock.elapsedRealtime())

    /** 지금 폰 방향과 걷는 정도. 어느 스레드에서 불러도 된다. */
    fun pose(): MotionPose = MotionPose(
        orientation = orientation?.copyOf(),
        steps = accelWindow.steps(SystemClock.elapsedRealtime()),
    )

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
                window.add(now, sqrt(x * x + y * y + z * z))
            }
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                val q = FloatArray(4)
                SensorManager.getQuaternionFromVector(q, event.values)
                orientation = q
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
                accelWindow.add(now, sqrt(x * x + y * y + z * z))
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        const val WINDOW_MS = 250L

        /** 한 걸음이 0.5초 안팎이라 여러 걸음을 덮는 4초 동안 본다. */
        const val ACCEL_WINDOW_MS = 4_000L

        /** 이보다 값이 적으면(센서가 막 켜짐) 걷는 정도를 모름(null)으로 둔다. */
        const val ACCEL_MIN_SAMPLES = 20
    }
}

/** 사진을 찍는 순간의 폰 방향(쿼터니언 w, x, y, z)과 최근 걸음 봉우리 수([StepWindow]). */
class MotionPose(val orientation: FloatArray?, val steps: Int?)

/**
 * 최근 [windowMs] 동안 가속도 크기에서 걸음처럼 되풀이된 봉우리 수를 센다. 센서 스레드와 카메라 스레드가 함께 쓴다.
 *
 * 지켜보기에서는 돌림과 걸음을 가르지 않고 "폰이 움직였다"로만 쓴다(앉아서 돌려도 봉우리가 3번까지 생기고,
 * 방 안에서 몸을 돌리며 걸으면 돌림으로 잡힌다. S21+ 실측). 걸음은 0.3초 넘는 간격으로 여러 번 되풀이되므로, 평균보다 [peakMs2]만큼 솟았다가 평균 아래로 내려오는 봉우리를 센다.
 * 봉우리 사이는 [minGapMs] 이상이어야 한다(손떨림처럼 빠른 진동은 세지 않음). 값이 [minSamples]보다 적으면 null.
 */
class StepWindow(
    private val windowMs: Long,
    private val minSamples: Int,
    private val peakMs2: Float = PEAK_MS2,
    private val minGapMs: Long = MIN_GAP_MS,
) {
    private val samples = ArrayDeque<Pair<Long, Float>>()

    @Synchronized
    fun add(timeMs: Long, value: Float) {
        samples.addLast(timeMs to value)
        trim(timeMs)
    }

    @Synchronized
    fun steps(nowMs: Long): Int? {
        trim(nowMs)
        if (samples.size < minSamples) return null
        val mean = samples.sumOf { it.second.toDouble() }.toFloat() / samples.size
        var count = 0
        var armed = true
        var lastPeakMs = Long.MIN_VALUE / 2
        for ((t, v) in samples) {
            if (armed && v > mean + peakMs2 && t - lastPeakMs >= minGapMs) {
                count++
                armed = false
                lastPeakMs = t
            } else if (v < mean) {
                armed = true
            }
        }
        return count
    }

    @Synchronized
    fun clear() = samples.clear()

    private fun trim(nowMs: Long) {
        while (samples.isNotEmpty() && nowMs - samples.first().first > windowMs) samples.removeFirst()
    }

    companion object {
        /** 손에 들고 걸을 때 걸음마다 가속도 크기가 2~4 m/s² 솟는다. */
        const val PEAK_MS2 = 1.5f
        const val MIN_GAP_MS = 300L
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

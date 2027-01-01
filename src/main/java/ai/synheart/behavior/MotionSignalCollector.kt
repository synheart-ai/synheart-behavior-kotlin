package ai.synheart.behavior

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Forwards raw 50 Hz accelerometer samples in 1 s batches, for a consumer that runs its own motion
 * classification. This SDK collects; it does not classify.
 *
 * Privacy: motion values and timing only, no location or content.
 *
 * Runs only while a session is running, [BehaviorConfig.emitRawMotionSamples] is on and a handler
 * is set, so the sensor never samples for nobody.
 */
internal class MotionSignalCollector(
        private val context: Context,
        private val config: BehaviorConfig
) : SensorEventListener {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val buffer = MotionSampleBuffer()

    private var sensorManager: SensorManager? = null
    private var handler: ((List<MotionSample>) -> Unit)? = null
    private var sessionRunning = false

    /** Epoch ms at boot: turns the sensor's own clock into wall time. */
    private var bootEpochMs = 0L

    private val flushTick =
            object : Runnable {
                override fun run() {
                    deliver()
                    mainHandler.postDelayed(this, BATCH_INTERVAL_MS)
                }
            }

    fun setHandler(newHandler: ((List<MotionSample>) -> Unit)?) =
            synchronized(lock) {
                handler = newHandler
                update()
            }

    fun startSession() =
            synchronized(lock) {
                sessionRunning = true
                update()
            }

    /** Stops sampling and delivers what is still buffered. */
    fun stopSession() =
            synchronized(lock) {
                sessionRunning = false
                update()
            }

    private fun update() {
        val shouldRun = sessionRunning && config.emitRawMotionSamples && handler != null
        if (shouldRun && sensorManager == null) start() else if (!shouldRun) stop()
    }

    private fun start() {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || accelerometer == null) {
            Log.w(TAG, "Accelerometer not available on this device")
            return
        }
        buffer.drain()
        bootEpochMs = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        // An explicit period, not a SENSOR_DELAY_* constant: those are hints whose real period
        // varies by device. Still a request; a sensor may deliver faster.
        if (!manager.registerListener(this, accelerometer, SAMPLING_PERIOD_US, mainHandler)) {
            Log.w(TAG, "The system refused the accelerometer listener")
            return
        }
        sensorManager = manager
        mainHandler.postDelayed(flushTick, BATCH_INTERVAL_MS)
    }

    private fun stop() {
        val manager = sensorManager ?: return
        manager.unregisterListener(this)
        sensorManager = null
        mainHandler.removeCallbacks(flushTick)
        // Captured now: the handler may be gone by the time the main thread runs this.
        val last = buffer.drain()
        val target = handler
        if (last.isNotEmpty() && target != null) mainHandler.post { target(last) }
    }

    private fun deliver() {
        val target = synchronized(lock) { handler } ?: return
        val batch = buffer.drain()
        // Outside the lock: the host's code may call back into the SDK.
        if (batch.isNotEmpty()) target(batch)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        // The sensor's own time. Samples can arrive in bursts, and stamping them on arrival would
        // bunch them together.
        buffer.add(
                MotionSample(
                        tsMs = bootEpochMs + event.timestamp / 1_000_000,
                        ax = event.values[0].toDouble(),
                        ay = event.values[1].toDouble(),
                        az = event.values[2].toDouble()
                )
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val TAG = "MotionSignalCollector"

        /** 20 ms, 50 Hz. */
        const val SAMPLING_PERIOD_US = 20_000
        const val BATCH_INTERVAL_MS = 1_000L
    }
}

/** Samples waiting for the next batch. Bounded, so a blocked main thread can't grow it. */
internal class MotionSampleBuffer(private val capacity: Int = DEFAULT_CAPACITY) {
    private val samples = ArrayDeque<MotionSample>()

    @Synchronized
    fun add(sample: MotionSample) {
        if (samples.size == capacity) samples.removeFirst()
        samples.addLast(sample)
    }

    /** Everything buffered, oldest first, each sample exactly once. */
    @Synchronized
    fun drain(): List<MotionSample> {
        val batch = samples.toList()
        samples.clear()
        return batch
    }

    private companion object {
        /** 10 s at 50 Hz. */
        const val DEFAULT_CAPACITY = 500
    }
}

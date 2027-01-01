package ai.synheart.behavior

/**
 * One raw accelerometer sample, in m/s² with gravity included.
 *
 * Delivered in batches to [SynheartBehavior.setRawMotionSampleHandler] while
 * [BehaviorConfig.emitRawMotionSamples] is on and a session runs.
 */
data class MotionSample(
        /** When the sensor measured it, epoch ms. */
        val tsMs: Long,
        val ax: Double,
        val ay: Double,
        val az: Double
)

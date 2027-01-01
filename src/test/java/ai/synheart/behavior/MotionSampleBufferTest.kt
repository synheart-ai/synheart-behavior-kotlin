package ai.synheart.behavior

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSampleBufferTest {

    private fun sample(ts: Long) = MotionSample(tsMs = ts, ax = 0.1, ay = 0.2, az = 9.8)

    @Test
    fun `drain returns samples oldest first`() {
        val buffer = MotionSampleBuffer()
        listOf(20L, 40L, 60L).forEach { buffer.add(sample(it)) }

        assertEquals(listOf(20L, 40L, 60L), buffer.drain().map { it.tsMs })
    }

    @Test
    fun `a sample is delivered once`() {
        val buffer = MotionSampleBuffer()
        buffer.add(sample(20))
        buffer.drain()
        buffer.add(sample(40))

        assertEquals(listOf(40L), buffer.drain().map { it.tsMs })
        assertTrue(buffer.drain().isEmpty())
    }

    @Test
    fun `a full buffer drops the oldest sample`() {
        val buffer = MotionSampleBuffer(capacity = 2)
        listOf(20L, 40L, 60L).forEach { buffer.add(sample(it)) }

        assertEquals(listOf(40L, 60L), buffer.drain().map { it.tsMs })
    }
}

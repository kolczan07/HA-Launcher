package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test
    fun reachesTargetWithoutBounce() {
        val motion = Motion().apply { target = 1f }
        var before = 0f
        var frames = 0
        while (!motion.resting && frames < 200) {
            motion.advance(1 / 60f)
            assertTrue(motion.value >= before && motion.value <= 1f)
            before = motion.value
            frames++
        }
        assertEquals(1f, motion.value, 0f)
        assertTrue("$frames", frames in 20..45)
    }

    @Test
    fun newTargetKeepsSpeed() {
        val motion = Motion().apply { target = 1f }
        repeat(5) { motion.advance(1 / 60f) }
        val value = motion.value
        val speed = motion.speed
        motion.target = 0f
        motion.advance(0.0001f)
        assertEquals(value, motion.value, 0.002f)
        assertEquals(speed, motion.speed, 0.1f)
    }

    @Test
    fun sameResultForAnyFrameRate() {
        val slow = Motion().apply { target = 1f }
        val fast = Motion().apply { target = 1f }
        repeat(6) { slow.advance(1 / 60f) }
        repeat(12) { fast.advance(1 / 120f) }
        assertEquals(slow.value, fast.value, 0.0001f)
    }
}

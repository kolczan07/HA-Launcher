package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class DuotoneTest {
    private val size = 60
    private val back = 0xFF101010.toInt()
    private val ink = 0xFFE0E0E0.toInt()

    /** Znak dostaje barwę [ink] niezależnie od tego, czy był jaśniejszy, czy ciemniejszy od tła. */
    @Test
    fun separatesSignFromGround() {
        listOf(0xFFFF5A00.toInt() to 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt() to 0xFF202020.toInt()).forEach { (ground, sign) ->
            val pixels = IntArray(size * size) {
                val x = it % size - 29.5
                val y = it / size - 29.5
                when {
                    x * x + y * y > 900 -> 0
                    Math.abs(x) < 10 && Math.abs(y) < 10 -> sign
                    else -> ground
                }
            }
            val out = Duotone.convert(pixels, size, back, ink)
            assertEquals(ink, out[30 * size + 30])
            assertEquals(back, out[30 * size + 5])
            assertEquals(0, out[0] ushr 24)
        }
    }
}

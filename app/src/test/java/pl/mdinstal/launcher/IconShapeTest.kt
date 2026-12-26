package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconShapeTest {
    private val size = 100

    private fun box(filled: Float, solid: (Int, Int) -> Boolean): List<Int>? {
        val pixels = IntArray(size * size) { if (solid(it % size, it / size)) 0xFF336699.toInt() else 0 }
        return IconShape.solidBox(pixels, size, filled)?.toList()
    }

    private fun circle(x: Int, y: Int) = (x - 49.5) * (x - 49.5) + (y - 49.5) * (y - 49.5) <= 46 * 46

    @Test
    fun findsTileWithMargin() {
        assertEquals(listOf(5, 5, 95, 95), box(0.88f) { x, y -> x in 5..94 && y in 5..94 })
    }

    @Test
    fun roundIconFillsOnlyRoundShape() {
        assertNull(box(0.88f, ::circle))
        assertEquals(listOf(4, 4, 96, 96), box(0.74f, ::circle))
    }

    @Test
    fun looseShapesStayOnPlate() {
        assertNull(box(0.74f) { x, y -> x in 5..94 && y in 30..69 })
        assertNull(box(0.74f) { x, y -> x in 40..59 && y in 40..59 })
        assertNull(box(0.74f) { x, y -> x + y in 60..140 && (x + y) % 3 == 0 })
        assertNull(box(0.74f) { _, _ -> false })
    }
}

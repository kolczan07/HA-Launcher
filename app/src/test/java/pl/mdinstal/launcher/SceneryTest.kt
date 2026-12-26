package pl.mdinstal.launcher

import org.junit.Assert.assertTrue
import org.junit.Test

class SceneryTest {
    /** Każda tapeta wypełnia cały obraz i nie jest jednolita. */
    @Test
    fun drawsEveryScene() = Scenery.entries.forEach { scene ->
        val out = IntArray(60 * 133)
        for (y in 0 until 133) scene.row(y, 60, 133, out)
        assertTrue(scene.title, out.all { it ushr 24 == 0xFF })
        assertTrue(scene.title, out.toSet().size > 100)
    }
}

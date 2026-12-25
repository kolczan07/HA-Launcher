package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeLayoutTest {
    @Test
    fun searchIgnoresCaseAndPolishLetters() {
        assertEquals(0, HomeLayout.rank("Żółw", "zolw"))
        assertEquals(1, HomeLayout.rank("Mapy Google", "GOO"))
        assertEquals(2, HomeLayout.rank("WhatsApp", "app"))
        assertNull(HomeLayout.rank("Aparat", "sms"))
    }

    @Test
    fun movesWithinBounds() {
        val keys = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), HomeLayout.move(keys, "b", -1))
        assertEquals(listOf("a", "c", "b"), HomeLayout.move(keys, "b", 1))
        assertEquals(keys, HomeLayout.move(keys, "a", -1))
        assertEquals(keys, HomeLayout.move(keys, "x", 1))
    }

    @Test
    fun addsUntilFullWithoutDuplicates() {
        assertEquals(listOf("a", "b"), HomeLayout.add(listOf("a"), "b", 2))
        assertEquals(listOf("a"), HomeLayout.add(listOf("a"), "a", 1))
        assertNull(HomeLayout.add(listOf("a"), "b", 1))
        assertEquals(listOf("a", "b"), HomeLayout.parse(HomeLayout.join(listOf("a", "b"))))
    }
}

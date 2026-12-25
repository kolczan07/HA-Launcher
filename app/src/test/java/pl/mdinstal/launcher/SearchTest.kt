package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTest {
    @Test
    fun ignoresCaseAndPolishLetters() {
        assertEquals(0, Search.rank("Żółw", "zolw"))
        assertEquals(1, Search.rank("Mapy Google", "GOO"))
        assertEquals(2, Search.rank("WhatsApp", "app"))
        assertNull(Search.rank("Aparat", "sms"))
    }
}

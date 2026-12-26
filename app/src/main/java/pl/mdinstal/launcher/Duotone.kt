package pl.mdinstal.launcher

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Kolorowa ikona zamieniona na znak w jednej barwie, dla aplikacji bez własnej wersji jednobarwnej. */
object Duotone {
    /**
     * Tło ikony odczytujemy z jej brzegu: im punkt bardziej się od niego różni, tym bliżej mu do barwy [ink].
     * [pixels] to kwadrat o boku [size], już przycięty do koła i nieprzezroczysty w środku.
     */
    fun convert(pixels: IntArray, size: Int, back: Int, ink: Int): IntArray {
        val center = (size - 1) / 2f
        val ground = ground(pixels, size, center)
        val away = FloatArray(pixels.size)
        val counts = IntArray(BINS)
        var total = 0
        for (index in pixels.indices) {
            if (pixels[index] ushr 24 < 128) continue
            away[index] = distance(pixels[index], ground)
            counts[(away[index] * (BINS - 1)).toInt().coerceIn(0, BINS - 1)]++
            total++
        }
        if (total == 0) return pixels
        // Najsilniejsze kilka procent punktów wyznacza pełną barwę znaku
        var top = BINS - 1
        var seen = 0
        while (top > 0 && seen + counts[top] < total * 0.04f) seen += counts[top--]
        val full = (top.toFloat() / BINS).coerceAtLeast(0.10f)
        return IntArray(pixels.size) { index ->
            val part = ((away[index] / full - 0.16f) / 0.62f).coerceIn(0f, 1f)
            (pixels[index] and (0xFF shl 24)) or (mix(back, ink, part * part * (3 - 2 * part)) and 0xFFFFFF)
        }
    }

    /** Najczęstsza barwa pierścienia tuż przy krawędzi koła; średnia mieszałaby tło ze znakiem. */
    private fun ground(pixels: IntArray, size: Int, center: Float): Int {
        val groups = HashMap<Int, IntArray>()
        for (y in 0 until size) for (x in 0 until size) {
            val far = sqrt((x - center) * (x - center) + (y - center) * (y - center)) / (size / 2f)
            val color = pixels[y * size + x]
            if (far < 0.80f || far > 0.95f || color ushr 24 < 200) continue
            val sum = groups.getOrPut((color shr 20 and 15 shl 8) or (color shr 12 and 15 shl 4) or (color shr 4 and 15)) { IntArray(4) }
            sum[0]++
            sum[1] += color shr 16 and 255
            sum[2] += color shr 8 and 255
            sum[3] += color and 255
        }
        val best = groups.values.maxByOrNull { it[0] } ?: return 0xFFFFFF
        return (best[1] / best[0] shl 16) or (best[2] / best[0] shl 8) or best[3] / best[0]
    }

    private fun distance(a: Int, b: Int): Float {
        val r = (a shr 16 and 255) - (b shr 16 and 255)
        val g = (a shr 8 and 255) - (b shr 8 and 255)
        val c = (a and 255) - (b and 255)
        // Oko najmocniej rozróżnia zieleń, najsłabiej błękit
        return sqrt(0.30f * r * r + 0.55f * g * g + 0.15f * c * c) / 255f
    }

    private fun mix(from: Int, to: Int, part: Float): Int {
        fun one(shift: Int): Int {
            val a = from shr shift and 255
            return (a + ((to shr shift and 255) - a) * part).roundToInt() shl shift
        }
        return one(16) or one(8) or one(0)
    }

    private const val BINS = 64
}

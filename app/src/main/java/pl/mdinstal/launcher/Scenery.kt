package pl.mdinstal.launcher

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Tapety launchera liczone punkt po punkcie, więc ostre na każdym ekranie; bez zależności od Androida. */
enum class Scenery(val title: String) {
    AURORA("Zorza"), WAVES("Fale"), MOUNTAINS("Góry"), SUNSET("Zachód"), NEBULA("Mgławica"), HEX("Plastry"),
    CONTOURS("Poziomice"), FOREST("Las"), GLOW("Czerń"), PASTEL("Pastele"), OCEAN("Głębia"), EMBER("Żar");

    /** Kolor jako trzy składowe od 0 do 1. */
    private class Rgb(val r: Float, val g: Float, val b: Float) {
        operator fun times(k: Float) = Rgb(r * k, g * k, b * k)
        operator fun plus(o: Rgb) = Rgb(r + o.r, g + o.g, b + o.b)
        fun mix(o: Rgb, k: Float): Rgb = k.coerceIn(0f, 1f).let { Rgb(r + (o.r - r) * it, g + (o.g - g) * it, b + (o.b - b) * it) }
    }

    /** Jeden wiersz obrazu, zapisany w [out] pod swoim miejscem. */
    fun row(py: Int, width: Int, height: Int, out: IntArray) {
        val tall = height.toFloat() / width
        for (px in 0 until width) {
            // x: 0..1 na szerokość, y w tej samej skali, v: 0..1 na wysokość
            val x = (px + 0.5f) / width
            val v = (py + 0.5f) / height
            val color = color(x, v * tall, v, 1f / width)
            // Szum o sile jednego stopnia usuwa pasy na ciemnych przejściach
            val grain = (hash(px, py) - 0.5f) / 255f * 1.6f
            fun part(value: Float) = ((value + grain) * 255).roundToInt().coerceIn(0, 255)
            out[py * width + px] = (0xFF shl 24) or (part(color.r) shl 16) or (part(color.g) shl 8) or part(color.b)
        }
    }

    private fun color(x: Float, y: Float, v: Float, pixel: Float): Rgb = when (this) {
        AURORA -> aurora(x, y, v)
        WAVES -> waves(x, v, pixel)
        MOUNTAINS -> mountains(x, v, pixel)
        SUNSET -> sunset(x, y, v, pixel)
        NEBULA -> nebula(x, y)
        HEX -> hex(x, y, v, pixel)
        CONTOURS -> contours(x, y, pixel)
        FOREST -> forest(x, v, pixel)
        GLOW -> glow(x, y, pixel)
        PASTEL -> pastel(x, y)
        OCEAN -> ocean(x, y, v)
        EMBER -> ember(x, y, v)
    }

    private fun aurora(x: Float, y: Float, v: Float): Rgb {
        var c = rgb(0x050B1E).mix(rgb(0x0C2238), v) + stars(x, y, 70f, 0.9f) * (1 - v)
        val tints = arrayOf(rgb(0x2BE39A), rgb(0x27B6C9), rgb(0x8A5BFF))
        for (i in 0..2) {
            val edge = 0.62f - i * 0.13f + 0.09f * sin(x * (3.1f + i) + i * 2.1f) + 0.10f * (fbm(x * 2.2f + i * 7, i * 3f) - 0.5f)
            val up = edge - v
            // Ostry dół i długie, promieniste wygasanie ku górze
            val body = if (up < 0) exp(up * 45) else exp(-up * 6.5f)
            val rays = 0.45f + 0.75f * fbm(x * 13 + i * 11, v * 0.8f + i)
            c += tints[i] * (body * rays * (0.62f - i * 0.1f))
        }
        return c
    }

    private fun waves(x: Float, v: Float, pixel: Float): Rgb {
        var c = rgb(0x0B1A33).mix(rgb(0x1D3F6E), v * 1.3f)
        val tones = arrayOf(0x24538A, 0x2C6FA8, 0x3A8FBF, 0xF7A64A, 0xF7941D, 0xD9731A)
        tones.forEachIndexed { i, tone ->
            val line = 0.40f + i * 0.098f + 0.055f * sin(x * (4.2f - i * 0.35f) + i * 1.35f) + 0.018f * sin(x * 9 + i * 2.4f)
            val depth = v - line
            // Miękki cień pod grzbietem poprzedniej fali
            if (depth < 0) c *= 1 - 0.34f * exp(depth * 34)
            c = c.mix(rgb(tone) * (1.10f - depth.coerceIn(0f, 1f) * 1.5f), edge(depth, pixel))
        }
        return c
    }

    private fun mountains(x: Float, v: Float, pixel: Float): Rgb {
        var c = rgb(0x1B2A52).mix(rgb(0x7D5A8C), v * 2.2f).mix(rgb(0xF2A37B), (v - 0.28f) * 3.6f)
        for (i in 0..5) {
            val far = i / 5f
            val line = 0.44f + i * 0.095f - (0.15f - 0.012f * i) * (ridge(x * (1.6f + i * 0.35f) + i * 5.3f, i) - 0.35f)
            val tone = rgb(0xB9758A).mix(rgb(0x0F1A33), 0.18f + far * 0.86f)
            // Mgła gromadzi się w dolinach
            val haze = ((v - line) * 4.2f).coerceIn(0f, 1f) * (1 - far) * 0.42f
            c = c.mix(tone.mix(rgb(0xE59A86), haze), edge(v - line, pixel))
        }
        return c
    }

    private fun sunset(x: Float, y: Float, v: Float, pixel: Float): Rgb {
        val horizon = 0.60f
        val away = hypot(x - 0.5f, y - y / v * 0.47f)
        val sky = rgb(0x2A1650).mix(rgb(0xB5386E), v * 1.9f).mix(rgb(0xFF9A4D), (v - 0.36f) * 4)
        if (v < horizon) {
            val sun = rgb(0xFFE9A8).mix(rgb(0xFF7A59), (v - 0.36f) * 4.4f)
            return (sky + rgb(0xFF8A50) * (0.38f * exp(-away * 4.2f))).mix(sun, edge(0.2f - away, pixel))
        }
        val depth = (v - horizon) / (1 - horizon)
        val water = rgb(0xC9546A).mix(rgb(0x1A1038), depth.pow(0.55f))
        // Odbicie słońca pocięte falami, szersze bliżej brzegu
        val ripple = sin(v * 900 / (1 + depth * 5) + 3 * sin(x * 14 + v * 60))
        val beam = exp(-((x - 0.5f) / (0.13f + 0.16f * depth)).pow(2)) * (0.5f + 0.5f * ripple)
        return water + rgb(0xFFB070) * (beam * 0.62f * (1 - depth * 0.75f))
    }

    private fun nebula(x: Float, y: Float): Rgb {
        val warp = fbm(x * 1.7f + 4, y * 1.7f)
        val dust = fbm(x * 2.1f + warp * 2.4f, y * 2.1f + 9 - warp)
        val veil = fbm(x * 2.6f - warp * 1.8f + 20, y * 2.6f + 3)
        var c = rgb(0x070717)
        c += rgb(0x7C35D8) * (smooth(0.42f, 0.82f, dust) * 0.75f)
        c += rgb(0xE04C8B) * (smooth(0.50f, 0.85f, veil) * 0.62f)
        c += rgb(0x2E7BE8) * (smooth(0.45f, 0.80f, 1 - warp) * 0.42f)
        return c + stars(x, y, 60f, 1f) + stars(x + 3, y + 5, 26f, 1.4f)
    }

    private fun hex(x: Float, y: Float, v: Float, pixel: Float): Rgb {
        val scale = 7f
        val root = 1.7320508f
        val px = x * scale
        val py = y * scale
        // Środek najbliższego sześciokąta z dwóch przesuniętych siatek
        val ax = px - floor(px + 0.5f)
        val ay = py - floor(py / root + 0.5f) * root
        val bx = px - floor(px) - 0.5f
        val by = py - (floor(py / root) + 0.5f) * root
        val first = ax * ax + ay * ay < bx * bx + by * by
        val dx = if (first) ax else bx
        val dy = if (first) ay else by
        val rim = 0.5f - max(abs(dx), abs(dx) * 0.5f + abs(dy) * root / 2)
        val id = hash(((px - dx) * 2).roundToInt() + 50, ((py - dy) * 4).roundToInt())
        val light = exp(-hypot(x - 0.85f, (v - 0.22f) * 1.9f) * 2.6f) + 0.75f * exp(-hypot(x - 0.1f, (v - 0.85f) * 1.9f) * 2.8f)
        val tint = rgb(0xF7941D).mix(rgb(0x2D8CFF), smooth(0.30f, 0.72f, v))
        val bevel = 0.6f + 0.4f * smooth(0f, 0.28f, rim)
        val cell = rgb(0x0C1220).mix(rgb(0x182338), id) * bevel + tint * (light * (0.10f + 0.34f * id * id))
        return cell.mix(rgb(0x05080F) + tint * (light * 0.85f), 1 - smooth(0.022f, 0.022f + pixel * scale * 2, rim))
    }

    private fun contours(x: Float, y: Float, pixel: Float): Rgb {
        fun level(x: Float, y: Float) = fbm(x * 1.5f + 2, y * 1.5f + 6, 3) * 17
        val here = level(x, y)
        // Nachylenie zamienia odległość w poziomach na odległość w punktach
        val slope = hypot(level(x + 0.004f, y) - here, level(x, y + 0.004f) - here) / 0.004f
        val near = abs(here - floor(here + 0.5f)) / max(slope, 0.6f)
        val main = floor(here + 0.5f).toInt() % 4 == 0
        val wide = if (main) 0.0028f else 0.0014f
        val line = 1 - smooth(wide, wide + pixel * 1.6f, near)
        val height = smooth(4f, 13f, here)
        val base = rgb(0x0B1F26).mix(rgb(0x14463F), height)
        return base.mix(rgb(0x4FD1A5).mix(rgb(0xF2C14E), height), line * if (main) 0.85f else 0.42f)
    }

    private fun forest(x: Float, v: Float, pixel: Float): Rgb {
        var c = rgb(0xA9C3C4).mix(rgb(0x5F8A8F), v * 1.5f)
        c += rgb(0xFFE7B8) * (0.30f * exp(-hypot(x - 0.72f, (v - 0.2f) * 2) * 4.5f))
        for (i in 0..4) {
            val count = 26f - i * 4.4f
            val ground = 0.46f + i * 0.125f + 0.03f * sin(x * (3 + i) + i * 1.9f)
            var top = 1f
            // Sąsiednie drzewa zachodzą na siebie
            for (n in -1..1) {
                val slot = floor(x * count) + n
                val center = (slot + 0.5f + 0.5f * (hash(slot.toInt() + 90, i) - 0.5f)) / count
                val size = (0.055f + 0.05f * hash(slot.toInt() + 90, i + 40)) * (0.75f + i * 0.30f)
                val side = abs(x - center) * count / 0.72f
                if (side > 1) continue
                // Piętra gałęzi: postrzępiony brzeg stożka
                val tier = (side * 5.5f) % 1f
                top = min(top, ground - size * (1 - side) + size * 0.10f * tier)
            }
            top = min(top, ground)
            val tone = rgb(0x6F9A9B).mix(rgb(0x0B2226), 0.12f + i * 0.215f)
            val mist = ((v - ground) * 7).coerceIn(0f, 1f) * (0.55f - i * 0.13f)
            c = c.mix(tone.mix(rgb(0x9DBBBC), mist.coerceAtLeast(0f)), edge(v - top, pixel))
        }
        return c
    }

    private fun glow(x: Float, y: Float, pixel: Float): Rgb {
        // Prawie cała czarna: na ekranie OLED oszczędza baterię
        var c = Rgb(0f, 0f, 0f)
        val tints = arrayOf(rgb(0xF7941D), rgb(0xE0483E), rgb(0x7B3FE4))
        for (i in 0..2) {
            val ring = abs(hypot(x - 1.05f, y - 2.05f) - (0.72f + i * 0.17f))
            val along = smooth(1.05f, 0.1f, x) * smooth(2.5f, 1.5f, y)
            c += tints[i] * ((exp(-ring * 26) * 0.34f + (1 - smooth(0.0018f, 0.0018f + pixel * 2, ring)) * 0.85f) * along)
        }
        return c
    }

    private fun pastel(x: Float, y: Float): Rgb {
        val shift = fbm(x * 1.1f + 8, y * 1.1f, 3) - 0.5f
        val spots = arrayOf(
            floatArrayOf(0.1f, 0.2f), floatArrayOf(0.95f, 0.55f), floatArrayOf(0.15f, 1.15f), floatArrayOf(0.9f, 1.75f),
            floatArrayOf(0.2f, 2.2f),
        )
        val tints = arrayOf(rgb(0x6FA8DC), rgb(0xE8A0B4), rgb(0x9A8FD8), rgb(0xF0B884), rgb(0x6EC1B8))
        var sum = Rgb(0f, 0f, 0f)
        var weight = 0f
        spots.forEachIndexed { i, spot ->
            val away = hypot(x - spot[0] + shift * 0.6f, y - spot[1] - shift * 0.6f)
            val near = exp(-away * away * 4.5f) + 0.002f
            sum += tints[i] * near
            weight += near
        }
        return sum * (1 / weight)
    }

    private fun ocean(x: Float, y: Float, v: Float): Rgb {
        val base = rgb(0x1FA3B8).mix(rgb(0x0A3A66), v * 1.8f).mix(rgb(0x040E24), (v - 0.4f) * 1.9f)
        // Smugi światła rozchodzą się od jednego punktu nad powierzchnią
        val angle = (x - 0.35f) / (y + 0.45f)
        val rays = smooth(0.42f, 0.78f, fbm(angle * 7 + 3, 1.5f, 3)) * exp(-v * 3.2f)
        // Bąble o losowym miejscu i rozmiarze
        var c = base + rgb(0x9FF0EA) * (rays * 0.55f)
        val size = 9f
        val cx = floor(x * size)
        val cy = floor(y * size)
        val id = hash(cx.toInt() + 7, cy.toInt() + 13)
        if (id > 0.80f) {
            val radius = 0.05f + 0.16f * hash(cx.toInt(), cy.toInt() + 99)
            val dx = x * size - cx - 0.25f - 0.5f * hash(cx.toInt() + 31, cy.toInt())
            val dy = y * size - cy - 0.25f - 0.5f * hash(cx.toInt(), cy.toInt() + 57)
            val far = hypot(dx, dy) / radius
            val shell = smooth(0.55f, 0.95f, far) * (1 - smooth(0.95f, 1.08f, far)) * 0.34f
            val spark = exp(-hypot(dx / radius + 0.4f, dy / radius + 0.4f) * 6) * 0.6f
            c += rgb(0xBFF6FF) * ((shell + spark) * (1 - v * 0.65f))
        }
        return c
    }

    private fun ember(x: Float, y: Float, v: Float): Rgb {
        val warp = fbm(x * 2 + 1, y * 2 + 5)
        val flow = fbm(x * 2.4f + warp * 3, y * 1.6f + warp * 2 + 11)
        // Wąskie, jasne żyły tam, gdzie szum przecina środek
        val vein = exp(-abs(flow - 0.5f) * 30)
        val heat = smooth(0.05f, 1f, v)
        val rock = rgb(0x0D0A0C).mix(rgb(0x2A1A1C), flow)
        return rock + rgb(0xFF5A1F) * (vein * (0.12f + 0.75f * heat)) + rgb(0xFFC36B) * (vein.pow(5) * heat * 0.6f) +
            rgb(0x7A1E10) * (heat * heat * 0.35f * (1 - flow))
    }

    companion object {
        private fun rgb(color: Int) = Rgb((color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f)

        private fun smooth(from: Float, to: Float, value: Float): Float {
            val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        /** Wygładzona krawędź: 1 po dodatniej stronie. */
        private fun edge(distance: Float, pixel: Float) = (distance / pixel + 0.5f).coerceIn(0f, 1f)

        private fun hash(x: Int, y: Int): Float {
            var h = x * 374761393 + y * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216f
        }

        private fun noise(x: Float, y: Float): Float {
            val fx = floor(x)
            val fy = floor(y)
            val ix = fx.toInt()
            val iy = fy.toInt()
            val u = (x - fx).let { it * it * (3 - 2 * it) }
            val w = (y - fy).let { it * it * (3 - 2 * it) }
            val top = hash(ix, iy) * (1 - u) + hash(ix + 1, iy) * u
            val low = hash(ix, iy + 1) * (1 - u) + hash(ix + 1, iy + 1) * u
            return top * (1 - w) + low * w
        }

        /** Szum z kilku warstw, od 0 do 1. */
        private fun fbm(x: Float, y: Float, layers: Int = 5): Float {
            var sum = 0f
            var size = 0.5f
            var total = 0f
            var px = x
            var py = y
            repeat(layers) {
                sum += noise(px, py) * size
                total += size
                size /= 2
                px = px * 2.03f + 17.1f
                py = py * 2.03f + 9.7f
            }
            return sum / total
        }

        /** Grzbiet górski: ostre szczyty z szumu. */
        private fun ridge(x: Float, seed: Int): Float {
            var sum = 0f
            var size = 0.55f
            var at = x
            repeat(6) {
                sum += (1 - abs(noise(at, seed * 13.7f) * 2 - 1)) * size
                size *= 0.46f
                at = at * 2.1f + 5.3f
            }
            return sum
        }

        private fun stars(x: Float, y: Float, density: Float, power: Float): Rgb {
            val cx = floor(x * density)
            val cy = floor(y * density)
            val id = hash(cx.toInt() + 3, cy.toInt() + 71)
            if (id < 0.90f) return Rgb(0f, 0f, 0f)
            val ox = 0.25f + 0.5f * hash(cx.toInt(), cy.toInt() + 7)
            val oy = 0.25f + 0.5f * hash(cx.toInt() + 7, cy.toInt())
            val away = sqrt((x * density - cx - ox).pow(2) + (y * density - cy - oy).pow(2))
            val light = exp(-away * 14) * power * (id - 0.90f) * 10
            return Rgb(light, light, light)
        }
    }
}

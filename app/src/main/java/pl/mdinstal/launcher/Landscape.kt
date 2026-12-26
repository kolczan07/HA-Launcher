package pl.mdinstal.launcher

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Krajobraz na cały ekran: niebo według wysokości słońca, pogoda, góry i las.
 * Wspólny dla żywej tapety i ekranu blokady. [unit]: piksele na dp.
 */
class Landscape(private val unit: Float) {
    private class Grain(val x: Float, val y: Float, val size: Float, val speed: Float)

    private val grains = Random(11).let { random ->
        List(90) { Grain(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat()) }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hills = List(LAYERS) { Path() }
    private val trees = Path()
    private var width = 0f
    private var height = 0f

    private var condition = ""
    private var sun = 30f
    private var course = 0.5f
    private var cover = 0f
    private var top = 0
    private var middle = 0
    private var bottom = 0
    private var sky: Shader? = null
    private var glow: Shader? = null
    private var puff: Shader? = null
    private var ground: List<Shader> = emptyList()

    fun size(width: Int, height: Int) {
        if (width.toFloat() == this.width && height.toFloat() == this.height) return
        this.width = width.toFloat()
        this.height = height.toFloat()
        shape()
        colors()
    }

    /** [condition]: stan pogody z Home Assistant; pusty: nieznana, więc samo niebo. */
    fun set(condition: String, time: ZonedDateTime) {
        this.condition = condition
        sun = elevation(time)
        course = ((time.hour + time.minute / 60f - 5f) / 14f).coerceIn(0f, 1f)
        cover = cover(condition)
        colors()
    }

    private fun shape() {
        hills.forEachIndexed { layer, path ->
            path.rewind()
            path.moveTo(0f, height)
            for (step in 0..STEPS) {
                val x = step.toFloat() / STEPS
                path.lineTo(x * width, ridge(layer, x) * height)
            }
            path.lineTo(width, height)
            path.close()
        }
        trees.rewind()
        val random = Random(5)
        var x = -unit * 10
        while (x < width + unit * 20) {
            val base = (ridge(LAYERS - 1, (x / width).coerceIn(0f, 1f)) * height) + unit * 10
            val tall = unit * (26 + 38 * random.nextFloat())
            val wide = tall * 0.21f
            // Trzy piętra gałęzi
            for (tier in 0..2) {
                val peak = base - tall + tier * tall * 0.24f
                val foot = base - tall + (tier + 1.55f) * tall * 0.29f
                val spread = wide * (0.5f + tier * 0.27f)
                trees.moveTo(x, peak)
                trees.lineTo(x + spread, foot)
                trees.lineTo(x - spread, foot)
                trees.close()
            }
            x += unit * (7 + 13 * random.nextFloat())
        }
    }

    /** Wysokość grzbietu jako część ekranu; dalsze pasma są wyższe i ostrzejsze. */
    private fun ridge(layer: Int, x: Float): Float {
        val base = 0.60f + layer * 0.085f
        val size = 0.085f - layer * 0.014f
        val seed = layer * 2.7f
        val wave = 0.55f * abs(sin(x * (4.1f + layer) + seed)) + 0.28f * abs(sin(x * (9.3f + layer * 2) + seed * 1.7f)) +
            0.12f * abs(sin(x * 23f + seed * 3.1f)) + 0.05f * abs(sin(x * 51f + seed))
        return base - size * wave
    }

    private fun colors() {
        if (width == 0f) return
        val index = STOPS.indexOfLast { it[0] <= sun }.coerceIn(0, STOPS.size - 2)
        val low = STOPS[index]
        val high = STOPS[index + 1]
        val part = ((sun - low[0]) / (high[0] - low[0])).coerceIn(0f, 1f)
        fun tone(which: Int): Int {
            val clear = mix(low[which].toInt(), high[which].toInt(), part)
            // Chmury zabierają niebu kolor i trochę światła
            val light = (clear shr 16 and 255) * 0.3f + (clear shr 8 and 255) * 0.55f + (clear and 255) * 0.15f
            val gray = (light * 0.82f).toInt().coerceIn(0, 255)
            return mix(clear, rgb(gray, gray + 5, gray + 14), cover)
        }
        top = tone(1)
        middle = tone(2)
        bottom = tone(3)
        sky = LinearGradient(
            0f, 0f, 0f, height * 0.72f, intArrayOf(top, middle, bottom), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP,
        )
        val night = sun < -5
        val tint = if (night) 0xC9D6FF else if (sun < 9) 0xFFC98A else 0xFFF3D0
        glow = RadialGradient(
            0f, 0f, 1f, intArrayOf(tint or (0xB0 shl 24), tint or (0x40 shl 24), tint), floatArrayOf(0f, 0.28f, 1f),
            Shader.TileMode.CLAMP,
        )
        val cloud = mix(mix(bottom, 0xFFFFFF, if (night) 0.10f else 0.62f), 0x39424F, if (stormy()) 0.45f else 0f) and 0xFFFFFF
        puff = RadialGradient(
            0f, 0f, 1f, intArrayOf(cloud or (0x9C shl 24), cloud or (0x58 shl 24), cloud), floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        val white = condition.startsWith("snowy")
        val deep = mix(0x0B1622, 0x1D3038, ((sun + 6) / 30).coerceIn(0f, 1f))
        ground = (0..LAYERS).map { layer ->
            // Najbliższe wzgórze ma barwę lasu, który na nim stoi
            val near = if (layer >= LAYERS - 1) 1f else 0.30f + 0.70f * layer / LAYERS
            val rock = mix(bottom, deep, near * near * 0.55f + near * 0.42f)
            val crest = if (white && layer < LAYERS) mix(rock, mix(0xE9F0F8, bottom, 0.35f), 0.55f - layer * 0.07f) else rock
            val from = height * (0.52f + layer * 0.085f)
            // Mgła w dolinach rozjaśnia dół każdego pasma
            val foot = if (layer < LAYERS - 1) mix(rock, bottom, 0.34f - layer * 0.07f) else mix(rock, 0x05090F, 0.45f)
            LinearGradient(
                0f, from, 0f, from + height * 0.16f, opaque(crest), opaque(foot), Shader.TileMode.CLAMP,
            )
        }
    }

    private fun stormy() = condition in setOf("pouring", "rainy", "hail") || condition.startsWith("lightning")

    /** [time]: sekundy ruchu; stojący czas daje nieruchomy obraz. */
    fun draw(canvas: Canvas, time: Float) {
        if (width == 0f) return
        fill(sky)
        canvas.drawRect(0f, 0f, width, height, paint)
        if (sun < -3) stars(canvas, time)
        light(canvas)
        if (cover > 0f) clouds(canvas, time)
        hills.forEachIndexed { layer, path ->
            fill(ground[layer])
            canvas.drawPath(path, paint)
        }
        fill(ground[LAYERS])
        canvas.drawPath(trees, paint)
        when {
            condition == "fog" -> fog(canvas, time)
            condition == "snowy-rainy" -> {
                rain(canvas, time, 40)
                snow(canvas, time, 40)
            }
            condition.startsWith("snowy") -> snow(canvas, time, 90)
            condition == "pouring" -> rain(canvas, time, 90)
            condition in setOf("rainy", "hail", "lightning-rainy") -> rain(canvas, time, 60)
        }
        if (condition.startsWith("lightning")) lightning(canvas, time)
    }

    private fun fill(shader: Shader?) {
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = shader
    }

    private fun white(alpha: Float) {
        paint.shader = null
        paint.color = 0xFFFFFFFF.toInt()
        paint.alpha = alpha.toInt().coerceIn(0, 255)
    }

    private fun stars(canvas: Canvas, time: Float) {
        val depth = ((-3 - sun) / 9).coerceIn(0f, 1f) * (1 - cover)
        grains.forEachIndexed { index, star ->
            white((70 + 150 * (0.5f + 0.5f * sin(time * (0.6f + star.speed) + index))) * depth)
            canvas.drawCircle(star.x * width, star.y * height * 0.56f, unit * (0.4f + 0.9f * star.size), paint)
        }
    }

    private fun light(canvas: Canvas) {
        val night = sun < -5
        val shine = 1 - cover * 0.85f
        // Słońce wędruje z lewej na prawą, a nocą na jego miejscu jest księżyc
        val x = if (night) width * 0.78f else width * (0.12f + 0.76f * course)
        val y = if (night) height * 0.33f else height * (0.61f - (sun / 62f).coerceIn(-0.05f, 0.9f) * 0.42f)
        fill(glow)
        paint.alpha = (255 * shine).toInt()
        val size = if (night) width * 0.34f else width * 0.72f
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(size, size)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restore()
        val radius = if (night) unit * 17 else unit * 25
        paint.shader = null
        paint.color = if (night) 0xFFF1F4FF.toInt() else if (sun < 9) 0xFFFFDFA8.toInt() else 0xFFFFFBEA.toInt()
        // Gęste chmury przepuszczają samą poświatę
        paint.alpha = (255 * shine * ((0.78f - cover) / 0.3f).coerceIn(0f, 1f)).toInt()
        canvas.drawCircle(x, y, radius, paint)
        if (night) {
            paint.color = 0xFFC3CBE4.toInt()
            paint.alpha = (110 * shine).toInt()
            canvas.drawCircle(x - radius * 0.32f, y - radius * 0.22f, radius * 0.22f, paint)
            canvas.drawCircle(x + radius * 0.28f, y + radius * 0.30f, radius * 0.28f, paint)
            canvas.drawCircle(x + radius * 0.30f, y - radius * 0.42f, radius * 0.13f, paint)
        }
    }

    private fun clouds(canvas: Canvas, time: Float) {
        val count = (3 + 8 * cover).toInt()
        fill(puff)
        for (index in 0 until count) {
            val cloud = grains[index]
            val size = width * (0.11f + 0.10f * cloud.size)
            val span = width + size * 8
            val fast = if (condition.startsWith("windy")) 5f else 1f
            val x = wrap(cloud.x * span + time * unit * fast * (3 + 5 * cloud.speed), span) - size * 4
            val y = height * (0.07f + 0.40f * ((index * 0.382f) % 1f))
            for (part in 0..6) {
                val away = part / 3f - 1
                val bump = 1 - away * away * 0.55f
                val lift = sin(index * 1.9f + part * 2.3f) * 0.16f
                canvas.save()
                canvas.translate(x + away * size * 2.1f, y + (lift - bump * 0.22f) * size)
                canvas.scale(size * bump * 1.05f, size * bump * 0.72f)
                canvas.drawCircle(0f, 0f, 1f, paint)
                canvas.restore()
            }
        }
    }

    private fun rain(canvas: Canvas, time: Float, count: Int) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (index in 0 until count) {
            val drop = grains[index]
            val near = 0.5f + drop.size
            val long = unit * 15 * near
            val span = height + long * 2
            val y = wrap(drop.y * span + time * unit * (520 + 340 * drop.speed) * near, span) - long
            val x = wrap(drop.x * width - y * 0.10f, width)
            white(46f + 60 * drop.size)
            paint.strokeWidth = unit * 1.1f * near
            canvas.drawLine(x, y, x - long * 0.10f, y + long, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun snow(canvas: Canvas, time: Float, count: Int) {
        for (index in 0 until count) {
            val flake = grains[index]
            val radius = unit * (1f + 2.4f * flake.size)
            val span = height + radius * 4
            val y = wrap(flake.y * span + time * unit * (20 + 42 * flake.size), span) - radius * 2
            val x = wrap(flake.x * width + sin(time * (0.4f + flake.speed * 0.7f) + index) * unit * 16, width)
            white(120f + 110 * flake.size)
            canvas.drawCircle(x, y, radius, paint)
        }
    }

    private fun fog(canvas: Canvas, time: Float) {
        for (index in 0..7) {
            val band = grains[index]
            val y = height * (0.42f + 0.07f * index)
            val shift = sin(time * 0.16f + index * 1.4f) * width * 0.16f
            fill(glow)
            paint.alpha = 78
            canvas.save()
            canvas.translate(width * band.x + shift, y)
            canvas.scale(width * 0.95f, height * 0.075f)
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }
    }

    private fun lightning(canvas: Canvas, time: Float) {
        // Podwójny błysk raz na dziewięć sekund
        val phase = time % 9f
        fun flash(at: Float) = if (phase < at) 0f else (1 - (phase - at) / 0.24f).coerceAtLeast(0f)
        val power = max(flash(2f), flash(2.3f) * 0.7f)
        if (power <= 0f) return
        white(105 * power)
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        private const val LAYERS = 4
        private const val STEPS = 220

        /** Wysokość słońca w stopniach i trzy barwy nieba od góry. */
        private val STOPS = listOf(
            stop(-14f, 0x070C1F, 0x101A3A, 0x22305A),
            stop(-7f, 0x101A3C, 0x3A3768, 0x8A5A78),
            stop(-1f, 0x24356E, 0x8A5E92, 0xF08E6C),
            stop(5f, 0x3A68AE, 0xA896B4, 0xFFC08A),
            stop(14f, 0x3575BE, 0x74A6D6, 0xD3DDE2),
            stop(45f, 0x2068BE, 0x5A9FE0, 0xB4DAF2),
        )

        private fun stop(sun: Float, top: Int, middle: Int, bottom: Int) =
            floatArrayOf(sun, top.toFloat(), middle.toFloat(), bottom.toFloat())

        private fun rgb(r: Int, g: Int, b: Int) =
            (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255) or (0xFF shl 24)

        private fun opaque(color: Int) = color or (0xFF shl 24)

        private fun mix(from: Int, to: Int, part: Float): Int {
            fun one(shift: Int): Int {
                val a = from shr shift and 255
                return (a + ((to shr shift and 255) - a) * part).toInt()
            }
            return rgb(one(16), one(8), one(0))
        }

        private fun wrap(value: Float, span: Float) = ((value % span) + span) % span

        /** Jaką część nieba zasłaniają chmury. */
        fun cover(condition: String): Float = when (condition) {
            "", "sunny", "clear-night", "exceptional" -> 0f
            "partlycloudy", "windy" -> 0.28f
            "cloudy", "windy-variant" -> 0.68f
            "fog" -> 0.62f
            "snowy", "snowy-rainy" -> 0.66f
            "rainy", "hail" -> 0.80f
            else -> 0.92f
        }

        /** Wysokość słońca nad środkiem Polski w stopniach. */
        fun elevation(time: ZonedDateTime): Float {
            val hours = time.hour + time.minute / 60.0 - time.offset.totalSeconds / 3600.0
            val day = time.dayOfYear + hours / 24
            val turn = 2 * PI * (day - 81) / 365
            val tilt = Math.toRadians(23.45) * sin(turn)
            // Równanie czasu w minutach
            val shift = 9.87 * sin(2 * turn) - 7.53 * cos(turn) - 1.5 * sin(turn)
            val angle = Math.toRadians(15 * (hours + shift / 60 + LONGITUDE / 15 - 12))
            val latitude = Math.toRadians(LATITUDE)
            return Math.toDegrees(asin(sin(latitude) * sin(tilt) + cos(latitude) * cos(tilt) * cos(angle))).toFloat()
        }

        private const val LATITUDE = 52.0
        private const val LONGITUDE = 19.4
    }
}

package pl.mdinstal.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.time.LocalTime
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Ruchome niebo pod zegarem i prognozą. Po pokazaniu gra przez [PLAY] ms, potem łagodnie
 * zwalnia i staje, żeby leżący na biurku telefon nie rysował bez końca.
 */
class WeatherScene(context: Context) : View(context) {
    enum class Layer { SUN, STARS, CLOUDS, RAIN, SNOW, LIGHTNING, FOG, WIND }

    private class Grain(val x: Float, val y: Float, val size: Float, val speed: Float)

    private var condition: String? = null
    private var night = false
    private var layers: Set<Layer> = emptySet()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val unit = Ui.dp(context, 1).toFloat()

    // Stałe ziarno: scena wygląda tak samo po każdym odtworzeniu widoku
    private val grains = Random(7).let { random ->
        List(60) { Grain(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat()) }
    }
    private var sky: Shader? = null
    private var glow: Shader? = null
    private var time = 40f
    private var last = 0L
    private var started = 0L

    fun set(next: String) {
        val dark = LocalTime.now().hour !in 7..18 || next == "clear-night"
        if (next == condition && dark == night) return
        condition = next
        night = dark
        layers = layers(next, dark)
        shaders()
        play()
    }

    fun play() {
        started = SystemClock.uptimeMillis()
        last = started
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) play()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = shaders()

    private fun shaders() {
        if (width == 0 || height == 0) return
        val (top, bottom) = colors(condition ?: return, night)
        sky = LinearGradient(0f, 0f, 0f, height.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        val tint = if (night) 0xB8C8FF else 0xFFD27A
        glow = RadialGradient(
            0f, 0f, height * 0.8f, intArrayOf(tint or (0x99 shl 24), tint or (0x33 shl 24), tint),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP,
        )
    }

    /** Tempo od 1 do 0; przy wyłączonych animacjach systemu scena stoi. */
    private fun pace(now: Long): Float {
        if (!ValueAnimator.areAnimatorsEnabled()) return 0f
        return ((PLAY + SLOW - (now - started)).toFloat() / SLOW).coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val pace = pace(now)
        // Po dłuższej przerwie ruch zaczyna się od miejsca, w którym stanął
        time += (now - last).coerceIn(0, 64) / 1000f * pace
        last = now
        paint.style = Paint.Style.FILL
        paint.shader = sky
        paint.alpha = 255
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        if (Layer.STARS in layers) stars(canvas)
        if (Layer.SUN in layers) sun(canvas)
        if (Layer.CLOUDS in layers) clouds(canvas)
        if (Layer.FOG in layers) fog(canvas)
        if (Layer.WIND in layers) wind(canvas)
        if (Layer.RAIN in layers) rain(canvas)
        if (Layer.SNOW in layers) snow(canvas)
        if (Layer.LIGHTNING in layers) lightning(canvas)
        when {
            pace <= 0f -> Unit
            paused -> postInvalidateDelayed(400)
            else -> postInvalidateOnAnimation()
        }
    }

    private fun white(alpha: Int) {
        paint.color = Color.WHITE
        paint.alpha = alpha.coerceIn(0, 255)
    }

    private fun sun(canvas: Canvas) {
        canvas.save()
        canvas.translate(width * 0.8f, height * 0.2f)
        val pulse = 1f + 0.06f * sin(time * 1.1f)
        canvas.scale(pulse, pulse)
        paint.shader = glow
        paint.alpha = 255
        canvas.drawCircle(0f, 0f, height * 0.8f, paint)
        paint.shader = null
        if (!night) {
            paint.color = 0xFFFFE2A6.toInt()
            paint.alpha = 40
            for (index in 0 until 12) {
                canvas.save()
                canvas.rotate(index * 30f + time * 5f)
                box.set(height * 0.24f, -unit * 2, height * (0.55f + 0.06f * sin(time + index)), unit * 2)
                canvas.drawRoundRect(box, unit * 2, unit * 2, paint)
                canvas.restore()
            }
        }
        canvas.restore()
    }

    private fun stars(canvas: Canvas) = grains.take(34).forEachIndexed { index, star ->
        white((90 + 130 * (0.5f + 0.5f * sin(time * (0.8f + star.speed) + index))).toInt())
        canvas.drawCircle(star.x * width, star.y * height * 0.8f, unit * (0.6f + star.size), paint)
    }

    private fun clouds(canvas: Canvas) = grains.take(5).forEachIndexed { index, cloud ->
        val size = height * (0.22f + 0.16f * cloud.size)
        val span = width + size * 6
        val x = wrap(cloud.x * span + time * unit * (5 + 7 * cloud.speed), span) - size * 3
        val y = height * (0.12f + 0.15f * index)
        white(20)
        canvas.drawCircle(x - size, y + size * 0.25f, size * 0.7f, paint)
        canvas.drawCircle(x, y, size, paint)
        canvas.drawCircle(x + size * 1.1f, y + size * 0.2f, size * 0.8f, paint)
    }

    private fun rain(canvas: Canvas) {
        val heavy = condition == "pouring"
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit * 1.3f
        paint.strokeCap = Paint.Cap.ROUND
        grains.take(if (heavy) 60 else 34).forEach { drop ->
            val length = unit * (9 + 9 * drop.size)
            val span = height + length * 2
            val y = wrap(drop.y * span + time * unit * (230 + 150 * drop.speed) * (if (heavy) 1.4f else 1f), span) - length
            val x = wrap(drop.x * width - y * 0.18f, width.toFloat())
            white((60 + 70 * drop.size).toInt())
            canvas.drawLine(x, y, x - length * 0.18f, y + length, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun snow(canvas: Canvas) = grains.take(44).forEachIndexed { index, flake ->
        val radius = unit * (1.2f + 2f * flake.size)
        val span = height + radius * 4
        val y = wrap(flake.y * span + time * unit * (16 + 24 * flake.speed), span) - radius * 2
        val x = wrap(flake.x * width + sin(time * (0.5f + flake.speed) + index) * unit * 9, width.toFloat())
        white((110 + 110 * flake.size).toInt())
        canvas.drawCircle(x, y, radius, paint)
    }

    private fun lightning(canvas: Canvas) {
        // Podwójny błysk raz na siedem sekund
        val phase = time % 7f
        val power = max(flash(phase, 1f), flash(phase, 1.25f) * 0.7f)
        if (power <= 0f) return
        white((110 * power).toInt())
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun flash(phase: Float, at: Float) = if (phase < at) 0f else (1 - (phase - at) / 0.22f).coerceAtLeast(0f)

    private fun fog(canvas: Canvas) = grains.take(6).forEachIndexed { index, band ->
        val y = height * (0.1f + 0.15f * index)
        val shift = sin(time * 0.25f + index * 1.3f) * width * 0.12f
        white((16 + 16 * band.size).toInt())
        box.set(-width * 0.2f + shift, y, width * (0.75f + 0.4f * band.x) + shift, y + height * 0.12f)
        canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, paint)
    }

    private fun wind(canvas: Canvas) = grains.take(9).forEachIndexed { index, gust ->
        val length = width * (0.18f + 0.22f * gust.size)
        val span = width + length * 2
        val x = wrap(gust.x * span + time * unit * (90 + 90 * gust.speed), span) - length
        val y = height * gust.y + sin(time * 2 + index) * unit * 3
        white(46)
        box.set(x, y, x + length, y + unit * 2)
        canvas.drawRoundRect(box, unit, unit, paint)
    }

    companion object {
        /** Podczas ruchu listy aplikacji scena czeka, żeby nie zabierać jej klatek. */
        var paused = false

        private const val PLAY = 20_000L
        private const val SLOW = 2_500L

        /** Reszta z dzielenia zawsze nieujemna. */
        fun wrap(value: Float, span: Float): Float = ((value % span) + span) % span

        fun layers(condition: String, night: Boolean): Set<Layer> = when (condition) {
            "sunny", "clear-night" -> if (night) setOf(Layer.STARS, Layer.SUN) else setOf(Layer.SUN)
            "partlycloudy" -> setOf(Layer.SUN, Layer.CLOUDS) + if (night) setOf(Layer.STARS) else emptySet()
            "rainy", "pouring", "hail" -> setOf(Layer.CLOUDS, Layer.RAIN)
            "snowy" -> setOf(Layer.CLOUDS, Layer.SNOW)
            "snowy-rainy" -> setOf(Layer.CLOUDS, Layer.SNOW, Layer.RAIN)
            "lightning" -> setOf(Layer.CLOUDS, Layer.LIGHTNING)
            "lightning-rainy" -> setOf(Layer.CLOUDS, Layer.RAIN, Layer.LIGHTNING)
            "fog" -> setOf(Layer.FOG)
            "windy", "windy-variant" -> setOf(Layer.CLOUDS, Layer.WIND)
            else -> setOf(Layer.CLOUDS)
        }

        /** Góra i dół nieba, na tyle ciemne, żeby biały tekst był zawsze czytelny. */
        fun colors(condition: String, night: Boolean): Pair<Int, Int> = when {
            condition.startsWith("lightning") -> 0xFF1F1D3A.toInt() to 0xFF3B3560.toInt()
            night -> 0xFF0B1530.toInt() to 0xFF24345E.toInt()
            condition == "sunny" || condition == "partlycloudy" -> 0xFF174F8C.toInt() to 0xFF2F74B5.toInt()
            condition.startsWith("snowy") -> 0xFF33506F.toInt() to 0xFF4C7093.toInt()
            condition in setOf("rainy", "pouring", "hail") -> 0xFF22364B.toInt() to 0xFF3A5069.toInt()
            condition == "fog" -> 0xFF48535E.toInt() to 0xFF5F6B77.toInt()
            else -> 0xFF35455A.toInt() to 0xFF53657B.toInt()
        }
    }
}

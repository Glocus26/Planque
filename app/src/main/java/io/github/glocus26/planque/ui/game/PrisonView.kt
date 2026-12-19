package io.github.glocus26.planque.ui.game

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.BounceInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import kotlin.math.ceil

/** Une grille de prison se referme sur l'écran, reste un instant, puis s'efface. Un appui l'efface tout de suite. */
class PrisonView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val barWidth = 16 * density
    private val barGap = 52 * density
    private val railHeight = 20 * density

    /** Un reflet au milieu de chaque barreau, décalé sur chacun. */
    private val steel = gradient(0f, 0f, barWidth, 0f)
    private val railSteel = gradient(0f, 0f, 0f, railHeight)
    private val place = Matrix()
    private val metal = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.surface) }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        color = context.getColor(R.color.hunter)
    }
    private val title = text(30f, R.color.text_primary)
    private val detail = text(16f, R.color.text_secondary)
    private val lock = checkNotNull(ContextCompat.getDrawable(context, R.drawable.ic_lock)).mutate()
        .apply { setTint(context.getColor(R.color.hunter)) }
    private val frame = RectF()

    private var message = ""
    private var explanation: String? = null

    /** De 0, ouverte, à 1, fermée. */
    private var closed = 0f
    private var animator: ValueAnimator? = null
    private val leave = Runnable { open() }

    init {
        setOnClickListener { open() }
    }

    fun close(message: String, explanation: String?) {
        this.message = message
        this.explanation = explanation
        contentDescription = listOfNotNull(message, explanation).joinToString(". ")
        alpha = 1f
        isVisible = true
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CLOSING_MILLIS
            interpolator = BounceInterpolator()
            addUpdateListener {
                closed = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        removeCallbacks(leave)
        postDelayed(leave, SHOWN_MILLIS)
    }

    private fun open() {
        removeCallbacks(leave)
        animate().alpha(0f).setDuration(LEAVING_MILLIS).withEndAction { isVisible = false }.start()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(leave)
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.argb((VEIL * closed).toInt(), 0, 0, 0))
        val half = width / 2f
        val away = (1 - closed) * half
        leaf(canvas, -away, 0f, half)
        leaf(canvas, half + away, 0f, half)
        sign(canvas)
    }

    /** Un battant, de [left] sur [size] de large. */
    private fun leaf(canvas: Canvas, left: Float, top: Float, size: Float) {
        val count = ceil(size / barGap).toInt()
        val step = size / count
        for (index in 0 until count) {
            val x = left + step * (index + 0.5f) - barWidth / 2
            metal.shader = steel.also { it.setLocalMatrix(place.apply { setTranslate(x, 0f) }) }
            canvas.drawRect(x, top, x + barWidth, height.toFloat(), metal)
        }
        for (part in RAILS) {
            val y = height * part
            metal.shader = railSteel.also { it.setLocalMatrix(place.apply { setTranslate(0f, y) }) }
            canvas.drawRect(left, y, left + size, y + railHeight, metal)
        }
    }

    /** N'apparaît qu'une fois la grille presque fermée. */
    private fun sign(canvas: Canvas) {
        val visible = ((closed - 0.8f) * 5).coerceIn(0f, 1f)
        if (visible == 0f) return
        val texts = maxOf(title.measureText(message), explanation?.let(detail::measureText) ?: 0f)
        val halfWidth = (texts / 2 + 28 * density).coerceAtMost(width / 2f - 12 * density)
        val halfHeight = (if (explanation == null) 68 else 82) * density
        val x = width / 2f
        val y = height / 2f
        frame.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
        val layer = canvas.saveLayerAlpha(frame.left - 4 * density, frame.top - 4 * density, frame.right + 4 * density, frame.bottom + 4 * density, (255 * visible).toInt())
        canvas.drawRoundRect(frame, 24 * density, 24 * density, plate)
        canvas.drawRoundRect(frame, 24 * density, 24 * density, border)
        val icon = (22 * density).toInt()
        val iconTop = (frame.top + 16 * density).toInt()
        lock.setBounds(x.toInt() - icon, iconTop, x.toInt() + icon, iconTop + 2 * icon)
        lock.draw(canvas)
        val baseline = iconTop + 2 * icon + 38 * density
        canvas.drawText(message, x, baseline, title)
        explanation?.let { canvas.drawText(it, x, baseline + 28 * density, detail) }
        canvas.restoreToCount(layer)
    }

    private fun gradient(x0: Float, y0: Float, x1: Float, y1: Float) = LinearGradient(
        x0, y0, x1, y1,
        intArrayOf(0xFF1B1F27.toInt(), 0xFF8C95A5.toInt(), 0xFF4A515E.toInt(), 0xFF14171D.toInt()),
        floatArrayOf(0f, 0.35f, 0.65f, 1f),
        Shader.TileMode.CLAMP,
    )

    private fun text(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = size * density
        typeface = ResourcesCompat.getFont(context, R.font.space_grotesk)
        this.color = context.getColor(color)
    }

    private companion object {
        const val CLOSING_MILLIS = 900L
        const val SHOWN_MILLIS = 4_000L
        const val LEAVING_MILLIS = 400L
        const val VEIL = 150
        val RAILS = floatArrayOf(0.14f, 0.82f)
    }
}

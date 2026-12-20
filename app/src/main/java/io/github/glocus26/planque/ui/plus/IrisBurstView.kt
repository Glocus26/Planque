package io.github.glocus26.planque.ui.plus

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import io.github.glocus26.planque.ui.common.irisColors
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Les éclats du déblocage, une seule fois : une onde, et des paillettes qui s'éteignent. */
class IrisBurstView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private class Spark(val angle: Float, val reach: Float, val size: Float, val color: Int)

    private val density = resources.displayMetrics.density
    private val colors = context.irisColors()
    private val sparks = Random(7).let { random ->
        List(SPARKS) {
            Spark(
                angle = random.nextFloat() * 2 * Math.PI.toFloat(),
                reach = 0.25f + random.nextFloat() * 0.75f,
                size = (2 + random.nextFloat() * 5) * density,
                color = colors[random.nextInt(colors.size)],
            )
        }
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var animator: ValueAnimator? = null
    private var progress = 1f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun play(delay: Long) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = delay
            duration = BURST_MILLIS
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (progress >= 1f || progress <= 0f) return
        val x = width / 2f
        val y = height * CENTER
        val far = maxOf(width, height) * 0.62f
        val left = 1 - progress
        wave.color = colors[1]
        wave.alpha = (left * 200).toInt()
        wave.strokeWidth = left * 22 * density
        canvas.drawCircle(x, y, far * progress, wave)
        for (spark in sparks) {
            val distance = far * spark.reach * progress
            fill.color = spark.color
            fill.alpha = (left * 255).toInt()
            canvas.drawCircle(
                x + cos(spark.angle) * distance,
                y + sin(spark.angle) * distance,
                spark.size * (0.4f + left * 0.6f),
                fill,
            )
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SPARKS = 70
        const val BURST_MILLIS = 1_900L

        /** À hauteur du badge. */
        const val CENTER = 0.34f
    }
}

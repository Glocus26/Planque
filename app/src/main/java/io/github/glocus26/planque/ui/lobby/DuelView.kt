package io.github.glocus26.planque.ui.lobby

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.R

/** Fond du salon : la lueur orange des chasseurs en haut, celle des fugitifs en bas. */
class DuelGlowView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val hunters = Paint()
    private val fugitives = Paint()
    private val veil = ColorUtils.setAlphaComponent(context.getColor(R.color.night), 0xB8)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        hunters.shader = glow(0f, h * 0.22f, h * 0.45f, R.color.hunter)
        fugitives.shader = glow(w.toFloat(), h * 0.74f, h * 0.45f, R.color.fugitive)
    }

    private fun glow(x: Float, y: Float, radius: Float, color: Int) = RadialGradient(
        x, y, radius,
        ColorUtils.setAlphaComponent(context.getColor(color), 0x52), Color.TRANSPARENT,
        Shader.TileMode.CLAMP,
    )

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(veil)
        canvas.drawPaint(hunters)
        canvas.drawPaint(fugitives)
    }
}

/** Le trait qui sépare les deux camps. */
class DuelLineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 3 * resources.displayMetrics.density }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        line.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(context.getColor(R.color.hunter), Color.WHITE, context.getColor(R.color.fugitive)),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) = canvas.drawLine(0f, height * 0.8f, width.toFloat(), height * 0.2f, line)
}

/** Plein écran du tirage au sort : les deux couleurs se disputent la place. */
class DuelSplitView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val top = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.hunter) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 4 * resources.displayMetrics.density
    }

    /** Part des chasseurs, de 0 à 1. */
    var split = 0.5f
        set(value) {
            field = value
            invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val middle = height * split
        val slope = width * SLOPE / 2
        canvas.drawColor(context.getColor(R.color.fugitive))
        top.rewind()
        top.lineTo(width.toFloat(), 0f)
        top.lineTo(width.toFloat(), middle - slope)
        top.lineTo(0f, middle + slope)
        top.close()
        canvas.drawPath(top, fill)
        canvas.drawLine(0f, middle + slope, width.toFloat(), middle - slope, edge)
    }

    private companion object {
        const val SLOPE = 0.26f
    }
}

package io.github.glocus26.planque.ui.plus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.R
import io.github.glocus26.planque.ui.common.irisColors

/** Le fond de la carte de membre. Ses reflets glissent avec [tilt], l'inclinaison du téléphone, de -1 à 1. */
class MemberCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val corner = 24 * density
    private val shape = Path()
    private val base = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lines = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val shine = Paint()
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5 * density
    }
    private val shift = Matrix()
    private var iris: Shader? = null
    private var light: Shader? = null

    var tilt = 0f
        set(value) {
            field = value.coerceIn(-1f, 1f)
            invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val width = w.toFloat()
        val height = h.toFloat()
        shape.rewind()
        shape.addRoundRect(0f, 0f, width, height, corner, corner, Path.Direction.CW)
        base.shader = LinearGradient(
            0f, 0f, width, height,
            context.getColor(R.color.plus_card_top), context.getColor(R.color.plus_card_bottom),
            Shader.TileMode.CLAMP,
        )
        // Répété : les reflets peuvent glisser sans jamais découvrir un bord.
        iris = LinearGradient(0f, 0f, width, height, context.irisColors(), null, Shader.TileMode.REPEAT)
        val clear = ColorUtils.setAlphaComponent(Color.WHITE, 0)
        light = LinearGradient(
            width * 0.3f, 0f, width * 0.7f, height * 0.4f,
            intArrayOf(clear, ColorUtils.setAlphaComponent(Color.WHITE, 0x3A), clear), null,
            Shader.TileMode.CLAMP,
        )
        lines.shader = iris
        border.shader = iris
        shine.shader = light
    }

    override fun onDraw(canvas: Canvas) {
        shift.setTranslate(width * tilt, 0f)
        iris?.setLocalMatrix(shift)
        light?.setLocalMatrix(shift)
        val saved = canvas.save()
        canvas.clipPath(shape)
        canvas.drawPaint(base)
        // Les cercles d'une révélation, comme en partie.
        for (ring in 1..RINGS) {
            lines.alpha = 150 - ring * 20
            canvas.drawCircle(width * 0.86f, height * 0.16f, ring * height * 0.2f, lines)
        }
        canvas.drawPaint(shine)
        canvas.drawPath(shape, border)
        canvas.restoreToCount(saved)
    }

    private companion object {
        const val RINGS = 6
    }
}

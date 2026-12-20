package io.github.glocus26.planque.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ComposePathEffect
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt

/** Case d'un joueur ou d'un agent. [dashed] : une place libre. [borderColors] : un bord à reflets (Planque+). */
class HexagonDrawable(
    context: Context,
    @param:ColorInt private val fillColor: Int,
    @param:ColorInt private val borderColor: Int = Color.TRANSPARENT,
    borderDp: Float = 3f,
    dashed: Boolean = false,
    private val borderColors: IntArray? = null,
) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val corners = CornerPathEffect(5 * density)
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        pathEffect = corners
    }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = borderColor
        strokeWidth = borderDp * density
        pathEffect = if (dashed) {
            ComposePathEffect(DashPathEffect(floatArrayOf(6 * density, 5 * density), 0f), corners)
        } else {
            corners
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        val inset = border.strokeWidth / 2
        val left = bounds.left + inset
        val right = bounds.right - inset
        val top = bounds.top + inset
        val bottom = bounds.bottom - inset
        val quarter = (bottom - top) / 4
        path.rewind()
        path.moveTo((left + right) / 2, top)
        path.lineTo(right, top + quarter)
        path.lineTo(right, bottom - quarter)
        path.lineTo((left + right) / 2, bottom)
        path.lineTo(left, bottom - quarter)
        path.lineTo(left, top + quarter)
        path.close()
        borderColors?.let { border.shader = SweepGradient(bounds.exactCenterX(), bounds.exactCenterY(), it, null) }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(path, fill)
        if (Color.alpha(borderColor) > 0) canvas.drawPath(path, border)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Sans effet depuis Android 10, mais encore demandé avant.")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

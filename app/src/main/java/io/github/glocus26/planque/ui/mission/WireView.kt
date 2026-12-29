package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils

/** Un fil de la bombe, tendu entre deux bornes. */
class WireView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    @ColorInt
    var color = 0
        set(value) {
            field = value
            invalidate()
        }

    private val ink = Instrument(context)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val middle = height / 2f
        val end = 7 * ink.unit
        path.rewind()
        path.moveTo(end, middle)
        path.cubicTo(width * 0.3f, middle - 9 * ink.unit, width * 0.7f, middle + 9 * ink.unit, width - end, middle)
        ink.stroke.color = color
        ink.stroke.strokeWidth = 9 * ink.unit
        canvas.drawPath(path, ink.stroke)
        // Un reflet sur la gaine.
        ink.stroke.color = ColorUtils.setAlphaComponent(ink.white, 0x59)
        ink.stroke.strokeWidth = 2 * ink.unit
        canvas.translate(0f, -2 * ink.unit)
        canvas.drawPath(path, ink.stroke)
        canvas.translate(0f, 2 * ink.unit)
        ink.fill.color = ink.muted
        canvas.drawCircle(end, middle, end, ink.fill)
        canvas.drawCircle(width - end, middle, end, ink.fill)
    }
}

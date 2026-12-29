package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View

/** Les étapes d'un mini-jeu : les réussies sont pleines, celle en cours est plus large. */
class PipsView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private var done = 0
    private var total = 0
    private val ink = Instrument(context)

    fun show(done: Int, total: Int) {
        if (done == this.done && total == this.total) return
        this.done = done
        this.total = total
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (total == 0) return
        val gap = 5 * ink.unit
        val small = minOf((width - gap * (total - 1)) / (total + 1f), 34 * ink.unit)
        val top = (height - THICKNESS * ink.unit) / 2
        var x = 0f
        for (step in 0 until total) {
            val current = step == done
            val length = if (current) small * 2 else small
            ink.fill.color = when {
                step < done -> ink.violet
                current -> ink.white
                else -> ink.track
            }
            val round = THICKNESS * ink.unit / 2
            canvas.drawRoundRect(x, top, x + length, top + THICKNESS * ink.unit, round, round, ink.fill)
            x += length + gap
        }
    }

    private companion object {
        const val THICKNESS = 6
    }
}

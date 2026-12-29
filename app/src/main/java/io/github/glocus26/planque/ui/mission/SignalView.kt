package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.SignalGame

/** Cible mouvante du mini-jeu Signal, entourée de la jauge. */
class SignalView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameView(context, attrs) {

    var game: SignalGame? = null
        set(value) {
            if (field !== value) {
                restart()
                finger = null
            }
            field = value
            invalidate()
        }

    private var finger: SignalGame.Spot? = null
    private val ink = Instrument(context)
    private val ground = context.getColor(R.color.map_ground)

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val on = game.advance(nextFrame(), finger)
        onAdvanced()

        val size = width.toFloat()
        val corner = 24 * ink.unit
        ink.fill.color = ground
        canvas.drawRoundRect(0f, 0f, size, size, corner, corner, ink.fill)
        ink.stroke.color = ColorUtils.setAlphaComponent(ink.white, 0x14)
        ink.stroke.strokeWidth = ink.unit
        for (line in 1 until LINES) {
            val at = size * line / LINES
            canvas.drawLine(at, 0f, at, size, ink.stroke)
            canvas.drawLine(0f, at, size, at, ink.stroke)
        }

        val target = game.target
        val x = target.x * size
        val y = target.y * size
        val radius = SignalGame.RADIUS * size
        ink.fill.color = ColorUtils.setAlphaComponent(if (on) ink.violet else ink.muted, 0x33)
        canvas.drawCircle(x, y, radius, ink.fill)
        ink.fill.color = if (on) ink.violet else ink.muted
        canvas.drawCircle(x, y, radius * 0.5f, ink.fill)
        canvas.translate(x - radius, y - radius)
        ink.arc(canvas, radius, radius, 0f, 360f, 6 * ink.unit, ink.track)
        ink.glowArc(canvas, radius, radius, -90f, game.progress * 360, 6 * ink.unit, ink.violet)
        canvas.translate(radius - x, radius - y)
        postInvalidateOnAnimation()
    }

    // Suivre une cible du doigt n'a pas d'équivalent en un appui.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                finger = SignalGame.Spot(event.x / width, event.y / height)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finger = null
        }
        return true
    }

    private companion object {
        const val LINES = 6
    }
}

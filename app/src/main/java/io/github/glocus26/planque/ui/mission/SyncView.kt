package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.SyncGame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Cadran du mini-jeu Synchronisation : toucher n'importe où arrête l'aiguille. */
class SyncView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : SquareView(context, attrs) {

    var game: SyncGame? = null
        set(value) {
            field = value
            invalidate()
        }
    var onChanged: () -> Unit = {}

    private val thickness = 18 * resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = thickness
    }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_primary)
        strokeWidth = thickness / 4
        strokeCap = Paint.Cap.ROUND
    }
    private val trackColor = context.getColor(R.color.surface_raised)
    private val targetColor = context.getColor(R.color.item)

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val center = width / 2f
        val radius = center - thickness
        ring.color = trackColor
        canvas.drawCircle(center, center, radius, ring)
        ring.color = targetColor
        canvas.drawArc(
            center - radius, center - radius, center + radius, center + radius,
            game.targetStart * 360 - 90, game.targetWidth * 360, false, ring,
        )
        val angle = (game.needleAt(SystemClock.uptimeMillis()) * 2 - 0.5f) * PI.toFloat()
        val tip = radius + thickness / 2
        val base = radius * 0.6f
        canvas.drawLine(
            center + base * cos(angle), center + base * sin(angle),
            center + tip * cos(angle), center + tip * sin(angle), needle,
        )
        postInvalidateOnAnimation()
    }

    // À l'appui et non au relâchement : c'est l'instant que vise le joueur.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) stop(event.eventTime)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        stop(SystemClock.uptimeMillis())
        return true
    }

    private fun stop(at: Long) {
        val hit = game?.stop(at) ?: return
        performHapticFeedback(if (hit) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS)
        onChanged()
    }
}

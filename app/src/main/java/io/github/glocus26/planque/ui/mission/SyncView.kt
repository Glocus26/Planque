package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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

    private val ink = Instrument(context)
    private var stoppedAt = 0L
    private var stoppedOnTarget = false

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val now = SystemClock.uptimeMillis()
        val center = width / 2f
        val thickness = 16 * ink.unit
        ink.face(canvas, center, center - ink.unit)
        val radius = center - thickness - 4 * ink.unit
        ink.arc(canvas, center, radius, 0f, 360f, thickness, ink.track)
        // Les bouts arrondis dépassent : le secteur montré est celui qui compte.
        val round = Math.toDegrees((thickness / 2 / radius).toDouble()).toFloat()
        ink.glowArc(
            canvas, center, radius, game.targetStart * 360 - 90 + round, game.targetWidth * 360 - 2 * round,
            thickness, ink.violet,
        )
        ink.ticks(canvas, center, radius - thickness, 60, 5)

        val angle = (game.needleAt(now) * 2 - 0.5f) * PI.toFloat()
        val tip = radius + thickness / 2
        // Le coup se voit un instant sur l'aiguille.
        val flash = now - stoppedAt < FLASH_MILLIS
        ink.stroke.color = if (!flash) ink.white else if (stoppedOnTarget) ink.good else ink.danger
        ink.stroke.strokeWidth = 5 * ink.unit
        val base = 26 * ink.unit
        canvas.drawLine(
            center + base * cos(angle), center + base * sin(angle),
            center + tip * cos(angle), center + tip * sin(angle), ink.stroke,
        )
        ink.fill.color = ink.stroke.color
        canvas.drawCircle(center, center, 7 * ink.unit, ink.fill)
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
        stoppedAt = at
        stoppedOnTarget = hit
        performHapticFeedback(if (hit) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS)
        onChanged()
    }

    private companion object {
        const val FLASH_MILLIS = 260
    }
}

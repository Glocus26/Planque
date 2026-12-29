package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.domain.TraceGame

/** Force du signal reçu dans la direction du téléphone. Il ne dit jamais de quel côté tourner. */
class TraceView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameView(context, attrs) {

    var motion: MotionReader? = null
    var game: TraceGame? = null
        set(value) {
            if (field !== value) restart()
            field = value
            invalidate()
        }

    private val ink = Instrument(context)
    private var lastTick = 0L

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val found = game.advance(nextFrame(), motion?.heading)
        if (found) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) else tick(game.strength)
        onAdvanced()

        val center = width / 2f
        val ring = center - 8 * ink.unit
        ink.arc(canvas, center, ring, 0f, 360f, 6 * ink.unit, ink.track)
        ink.glowArc(canvas, center, ring, -90f, game.lock * 360, 6 * ink.unit, ink.good)
        val radius = ring - 12 * ink.unit
        ink.face(canvas, center, radius)

        // L'antenne en bas, et ses ondes qui s'allument une à une.
        val foot = center + radius * 0.5f
        val lit = game.strength * WAVES
        for (wave in 1..WAVES) {
            val reach = radius * 0.24f * wave
            val shown = (lit - wave + 1).coerceIn(0f, 1f)
            ink.stroke.color = ColorUtils.blendARGB(ink.track, if (game.lock > 0) ink.good else ink.violet, shown)
            ink.stroke.strokeWidth = 9 * ink.unit
            canvas.drawArc(center - reach, foot - reach, center + reach, foot + reach, -130f, 80f, false, ink.stroke)
        }
        ink.fill.color = if (game.lock > 0) ink.good else ink.violet
        canvas.drawCircle(center, foot, 9 * ink.unit, ink.fill)
        postInvalidateOnAnimation()
    }

    /** Des coups de plus en plus rapprochés : on peut chercher sans regarder l'écran. */
    private fun tick(strength: Float) {
        val now = SystemClock.uptimeMillis()
        if (strength < 0.15f || now - lastTick < 720 - 620 * strength) return
        lastTick = now
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private companion object {
        const val WAVES = 5
    }
}

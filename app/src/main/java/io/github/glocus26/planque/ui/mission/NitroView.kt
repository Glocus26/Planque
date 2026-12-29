package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.domain.NitroGame
import kotlin.math.hypot

/** La fiole de nitroglycérine, vue de dessus. Elle rougit en approchant du bord. */
class NitroView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameView(context, attrs) {

    var motion: MotionReader? = null
    var game: NitroGame? = null
        set(value) {
            if (field !== value) restart()
            field = value
            invalidate()
        }

    private val ink = Instrument(context)

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val spilled = game.advance(nextFrame(), motion?.right ?: 0f, motion?.down ?: 0f)
        if (spilled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onAdvanced()

        val center = width / 2f
        val ring = center - 8 * ink.unit
        val radius = ring - 12 * ink.unit
        ink.arc(canvas, center, ring, 0f, 360f, 6 * ink.unit, ink.track)
        ink.glowArc(canvas, center, ring, -90f, game.progress * 360, 6 * ink.unit, ink.violet)
        ink.face(canvas, center, radius)
        ink.ticks(canvas, center, radius - 6 * ink.unit, 60, 15)

        val safe = NitroGame.SAFE_RADIUS * radius
        ink.fill.color = ColorUtils.setAlphaComponent(ink.violet, if (game.steady) 0x33 else 0x14)
        canvas.drawCircle(center, center, safe, ink.fill)
        ink.arc(canvas, center, safe, 0f, 360f, 2 * ink.unit, if (game.steady) ink.violet else ink.muted)

        val flask = 17 * ink.unit
        // La fiole touche le bord quand elle a fini de déborder.
        val x = center + game.x * (radius - flask)
        val y = center + game.y * (radius - flask)
        val risk = ((hypot(game.x, game.y) - NitroGame.SAFE_RADIUS) / (1 - NitroGame.SAFE_RADIUS)).coerceIn(0f, 1f)
        val color = ColorUtils.blendARGB(ink.good, ink.danger, risk)
        ink.fill.color = ColorUtils.setAlphaComponent(color, 0x40)
        canvas.drawCircle(x, y, flask * 1.6f, ink.fill)
        ink.fill.color = color
        canvas.drawCircle(x, y, flask, ink.fill)
        ink.fill.color = ColorUtils.setAlphaComponent(ink.white, 0xB3)
        canvas.drawCircle(x - flask * 0.32f, y - flask * 0.36f, flask * 0.24f, ink.fill)
        postInvalidateOnAnimation()
    }
}

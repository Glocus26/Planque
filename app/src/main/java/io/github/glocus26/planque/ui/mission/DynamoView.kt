package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.DynamoGame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Le compteur de la dynamo : l'aiguille monte quand on secoue, et la charge se lit au centre. */
class DynamoView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameView(context, attrs) {

    var motion: MotionReader? = null
    var game: DynamoGame? = null
        set(value) {
            if (field !== value) restart()
            field = value
            invalidate()
        }

    private val ink = Instrument(context)

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        game.advance(nextFrame(), motion?.shake ?: 0f)
        onAdvanced()

        val center = width / 2f
        ink.face(canvas, center, center - ink.unit)
        val gauge = center - 26 * ink.unit
        ink.arc(canvas, center, gauge, START, SWEEP, 14 * ink.unit, ink.track)
        val range = DynamoGame.RANGE
        val color = if (game.inRange) ink.good else ink.muted
        ink.arc(
            canvas, center, gauge, START + range.start * SWEEP, (range.endInclusive - range.start) * SWEEP,
            14 * ink.unit, color,
        )
        val angle = (START + game.power * SWEEP) / 180 * PI.toFloat()
        ink.stroke.color = ink.white
        ink.stroke.strokeWidth = 5 * ink.unit
        canvas.drawLine(
            center + gauge * 0.72f * cos(angle), center + gauge * 0.72f * sin(angle),
            center + (gauge + 9 * ink.unit) * cos(angle), center + (gauge + 9 * ink.unit) * sin(angle), ink.stroke,
        )

        val charge = gauge * 0.56f
        ink.arc(canvas, center, charge, 0f, 360f, 5 * ink.unit, ink.track)
        ink.glowArc(canvas, center, charge, -90f, game.progress * 360, 5 * ink.unit, ink.violet)
        ink.label(canvas, context.getString(R.string.percent, (game.progress * 100).toInt()), center, center, 34f)
        val advice = when {
            game.inRange -> R.string.mission_dynamo_good
            game.power < range.start -> R.string.mission_dynamo_more
            else -> R.string.mission_dynamo_less
        }
        ink.label(canvas, context.getString(advice), center, width - 40 * ink.unit, 15f, color)
        postInvalidateOnAnimation()
    }

    private companion object {
        /** Un tour ouvert vers le bas. */
        const val START = 140f
        const val SWEEP = 260f
    }
}

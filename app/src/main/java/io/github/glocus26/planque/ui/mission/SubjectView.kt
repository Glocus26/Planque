package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.CheckpointGame

/** La personne à contrôler : son manteau, son chapeau, son sac et ses papiers se voient d'un coup d'œil. */
class SubjectView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var subject: CheckpointGame.Subject? = null
        set(value) {
            field = value
            invalidate()
        }

    private val ink = Instrument(context)
    private val skin = context.getColor(R.color.subject_skin)
    private val leather = context.getColor(R.color.subject_leather)
    private val path = Path()

    @get:ColorInt
    private val CheckpointGame.Coat.color: Int
        get() = when (this) {
            CheckpointGame.Coat.RED -> context.getColor(R.color.wire_red)
            CheckpointGame.Coat.BLUE -> context.getColor(R.color.wire_blue)
            CheckpointGame.Coat.BLACK -> context.getColor(R.color.subject_black)
            CheckpointGame.Coat.YELLOW -> context.getColor(R.color.wire_yellow)
        }

    override fun onDraw(canvas: Canvas) {
        val subject = subject ?: return
        // Dessiné pour 200 × 200, au milieu.
        val scale = height / DESIGN
        canvas.withTranslation((width - DESIGN * scale) / 2, 0f) {
            scale(scale, scale)
            person(this, subject)
            papers(this, subject.papers)
        }
    }

    private fun person(canvas: Canvas, subject: CheckpointGame.Subject) {
        val coat = subject.coat.color
        ink.fill.color = ColorUtils.blendARGB(coat, ink.track, 0.35f)
        canvas.drawRoundRect(82f, 150f, 97f, 196f, 6f, 6f, ink.fill)
        canvas.drawRoundRect(103f, 150f, 118f, 196f, 6f, 6f, ink.fill)
        path.rewind()
        path.moveTo(78f, 84f)
        path.quadTo(100f, 74f, 122f, 84f)
        path.quadTo(138f, 90f, 141f, 112f)
        path.lineTo(148f, 160f)
        path.quadTo(100f, 174f, 52f, 160f)
        path.lineTo(59f, 112f)
        path.quadTo(62f, 90f, 78f, 84f)
        path.close()
        ink.fill.color = coat
        canvas.drawPath(path, ink.fill)
        // Un manteau noir se perdrait dans la nuit sans ce contour.
        ink.stroke.color = ColorUtils.setAlphaComponent(ink.white, 0x4D)
        ink.stroke.strokeWidth = 1.5f
        canvas.drawPath(path, ink.stroke)
        canvas.drawLine(100f, 84f, 100f, 166f, ink.stroke)
        ink.fill.color = ColorUtils.setAlphaComponent(ink.white, 0x8C)
        for (y in listOf(104f, 124f, 144f)) canvas.drawCircle(107f, y, 2.6f, ink.fill)

        ink.fill.color = skin
        canvas.drawRoundRect(92f, 66f, 108f, 86f, 6f, 6f, ink.fill)
        canvas.drawCircle(100f, 50f, 23f, ink.fill)
        ink.fill.color = ink.track
        canvas.drawCircle(92f, 51f, 2.6f, ink.fill)
        canvas.drawCircle(108f, 51f, 2.6f, ink.fill)

        if (subject.hat) {
            ink.fill.color = leather
            canvas.drawRoundRect(64f, 32f, 136f, 41f, 5f, 5f, ink.fill)
            canvas.drawRoundRect(80f, 10f, 120f, 38f, 9f, 9f, ink.fill)
            ink.fill.color = ink.track
            canvas.drawRect(80f, 28f, 120f, 33f, ink.fill)
        } else {
            ink.fill.color = leather
            canvas.drawArc(77f, 25f, 123f, 71f, 185f, 170f, false, ink.fill)
        }
        if (subject.bag) {
            ink.stroke.color = leather
            ink.stroke.strokeWidth = 5f
            canvas.drawArc(143f, 122f, 171f, 156f, 180f, 180f, false, ink.stroke)
            ink.fill.color = leather
            canvas.drawRoundRect(134f, 138f, 180f, 176f, 8f, 8f, ink.fill)
            ink.fill.color = ink.muted
            canvas.drawRoundRect(152f, 150f, 162f, 157f, 2f, 2f, ink.fill)
        }
    }

    /** Une carte, avec une coche, ou une croix s'il n'en a pas. */
    private fun papers(canvas: Canvas, valid: Boolean) {
        val color = if (valid) ink.good else ink.danger
        ink.fill.color = ColorUtils.setAlphaComponent(color, 0x33)
        canvas.drawRoundRect(2f, 104f, 46f, 136f, 6f, 6f, ink.fill)
        ink.stroke.color = color
        ink.stroke.strokeWidth = 2.5f
        canvas.drawRoundRect(2f, 104f, 46f, 136f, 6f, 6f, ink.stroke)
        ink.stroke.strokeWidth = 3.5f
        if (valid) {
            canvas.drawLine(16f, 120f, 22f, 127f, ink.stroke)
            canvas.drawLine(22f, 127f, 33f, 113f, ink.stroke)
        } else {
            canvas.drawLine(17f, 113f, 31f, 127f, ink.stroke)
            canvas.drawLine(31f, 113f, 17f, 127f, ink.stroke)
        }
    }

    private companion object {
        const val DESIGN = 200f
    }
}

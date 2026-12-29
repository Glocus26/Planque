package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.ColorInt
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Ce que les mini-jeux dessinent tous de la même façon : un cadran sombre, ses graduations, un trait lumineux. */
class Instrument(context: Context) {

    val unit = context.resources.displayMetrics.density
    val violet = context.getColor(R.color.item)
    val white = context.getColor(R.color.text_primary)
    val muted = context.getColor(R.color.text_secondary)
    val good = context.getColor(R.color.ready)
    val danger = context.getColor(R.color.wire_red)
    val track = context.getColor(R.color.surface_raised)
    private val faceTop = context.getColor(R.color.dial_center)
    private val faceEdge = context.getColor(R.color.map_ground)

    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private var faceRadius = 0f
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.space_grotesk)
        isFakeBoldText = true
        color = white
    }

    fun face(canvas: Canvas, center: Float, radius: Float) {
        if (faceRadius != radius) {
            faceRadius = radius
            face.shader = RadialGradient(center, center * 0.7f, radius * 1.3f, faceTop, faceEdge, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(center, center, radius, face)
        stroke.color = ColorUtils.setAlphaComponent(white, 0x24)
        stroke.strokeWidth = unit
        canvas.drawCircle(center, center, radius, stroke)
    }

    /** [count] graduations, une sur [every] plus longue. */
    fun ticks(canvas: Canvas, center: Float, radius: Float, count: Int, every: Int) {
        for (tick in 0 until count) {
            val long = tick % every == 0
            stroke.color = ColorUtils.setAlphaComponent(white, if (long) 0x80 else 0x33)
            stroke.strokeWidth = (if (long) 2f else 1.5f) * unit
            val angle = tick * 2 * PI.toFloat() / count
            val inner = radius - (if (long) 11 else 6) * unit
            canvas.drawLine(
                center + inner * cos(angle), center + inner * sin(angle),
                center + radius * cos(angle), center + radius * sin(angle), stroke,
            )
        }
    }

    /** Un arc de [sweep] degrés à partir de [start], entouré d'un halo. */
    fun glowArc(canvas: Canvas, center: Float, radius: Float, start: Float, sweep: Float, width: Float, @ColorInt color: Int) {
        if (sweep == 0f) return
        stroke.color = ColorUtils.setAlphaComponent(color, 0x38)
        stroke.strokeWidth = width * 2.4f
        canvas.drawArc(center - radius, center - radius, center + radius, center + radius, start, sweep, false, stroke)
        arc(canvas, center, radius, start, sweep, width, color)
    }

    fun arc(canvas: Canvas, center: Float, radius: Float, start: Float, sweep: Float, width: Float, @ColorInt color: Int) {
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawArc(center - radius, center - radius, center + radius, center + radius, start, sweep, false, stroke)
    }

    fun label(canvas: Canvas, text: String, x: Float, y: Float, sizeDp: Float, @ColorInt color: Int = white) {
        this.text.color = color
        this.text.textSize = sizeDp * unit
        canvas.drawText(text, x, y + this.text.textSize * 0.35f, this.text)
    }
}

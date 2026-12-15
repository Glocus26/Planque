package io.github.glocus26.planque.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import io.github.glocus26.planque.R

/** Décor des écrans hors partie : un quartier imaginaire, la nuit, avec sa zone de jeu. */
class MapBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val veil = Paint()
    private val zoneDashes = DashPathEffect(floatArrayOf(6f, 8f), 0f)

    private val water = Path().apply {
        moveTo(-20f, 600f)
        cubicTo(90f, 560f, 170f, 640f, 270f, 590f)
        cubicTo(370f, 540f, 420f, 520f, 420f, 520f)
        lineTo(420f, 690f)
        cubicTo(300f, 720f, 200f, 680f, 100f, 730f)
        cubicTo(0f, 780f, -20f, 750f, -20f, 750f)
        close()
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val night = context.getColor(R.color.night)
        veil.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            ColorUtils.setAlphaComponent(night, 0x00),
            ColorUtils.setAlphaComponent(night, 0x99),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(context.getColor(R.color.map_ground))
        val scale = maxOf(width / DESIGN_WIDTH, height / DESIGN_HEIGHT)
        canvas.withSave {
            translate((width - DESIGN_WIDTH * scale) / 2f, (height - DESIGN_HEIGHT * scale) / 2f)
            scale(scale, scale)
            drawMap(this)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), veil)
    }

    private fun drawMap(canvas: Canvas) {
        fill.color = context.getColor(R.color.map_water)
        canvas.drawPath(water, fill)
        fill.color = context.getColor(R.color.map_park)
        canvas.drawRoundRect(34f, 210f, 144f, 306f, 14f, 14f, fill)
        canvas.drawRoundRect(240f, 380f, 360f, 460f, 14f, 14f, fill)

        stroke.pathEffect = null
        stroke.color = context.getColor(R.color.map_road)
        stroke.strokeWidth = 11f
        canvas.drawLines(MAIN_ROADS, stroke)
        stroke.color = context.getColor(R.color.map_street)
        stroke.strokeWidth = 4f
        canvas.drawLines(STREETS, stroke)

        val orange = context.getColor(R.color.hunter)
        fill.color = ColorUtils.setAlphaComponent(orange, 0x0D)
        canvas.drawCircle(ZONE_X, ZONE_Y, ZONE_RADIUS, fill)
        stroke.color = ColorUtils.setAlphaComponent(orange, 0x8C)
        stroke.strokeWidth = 2f
        stroke.pathEffect = zoneDashes
        canvas.drawCircle(ZONE_X, ZONE_Y, ZONE_RADIUS, stroke)
    }

    private companion object {
        const val DESIGN_WIDTH = 390f
        const val DESIGN_HEIGHT = 844f
        const val ZONE_X = 200f
        const val ZONE_Y = 380f
        const val ZONE_RADIUS = 190f

        // Une ligne par rue : x1, y1, x2, y2.
        val MAIN_ROADS = floatArrayOf(
            -10f, 180f, 400f, 220f,
            -10f, 350f, 400f, 330f,
            -10f, 520f, 400f, 500f,
            110f, -10f, 80f, 860f,
            215f, -10f, 230f, 860f,
            320f, -10f, 350f, 860f,
        )
        val STREETS = floatArrayOf(
            -10f, 270f, 400f, 285f,
            -10f, 440f, 400f, 420f,
            165f, -10f, 170f, 860f,
            270f, -10f, 290f, 860f,
        )
    }
}

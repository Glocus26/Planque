package io.github.glocus26.planque.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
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

    private val parkCorners = CornerPathEffect(12f)

    private val river = Path().apply {
        moveTo(-40f, 668f)
        cubicTo(70f, 610f, 150f, 700f, 250f, 640f)
        cubicTo(330f, 592f, 350f, 520f, 440f, 500f)
    }

    private val parks = listOf(
        polygon(28f, 330f, 104f, 312f, 122f, 392f, 48f, 414f),
        polygon(262f, 118f, 336f, 134f, 322f, 206f, 250f, 188f),
        polygon(196f, 742f, 286f, 716f, 304f, 786f, 214f, 806f),
    )

    /** Les boulevards séparent des quartiers dont les rues n'ont pas la même orientation. */
    private val boulevards = listOf(
        curve(118f, -20f, 190f, 160f, 190f, 330f, 142f, 480f, 110f, 590f, 120f, 720f, 70f, 870f),
        curve(-20f, 262f, 100f, 250f, 250f, 270f, 420f, 236f),
        curve(-20f, 520f, 100f, 480f, 240f, 470f, 420f, 400f),
        curve(352f, -20f, 310f, 190f, 300f, 380f, 292f, 560f, 286f, 680f, 330f, 780f, 340f, 870f),
        curve(-20f, 800f, 120f, 740f, 260f, 710f, 420f, 700f),
    )

    private val districts = listOf(
        District(
            polygon(-20f, -20f, 118f, -20f, 176f, 200f, 172f, 370f, 124f, 560f, 118f, 660f, -20f, 680f),
            x = 60f, y = 300f, angle = -14f,
        ),
        District(
            polygon(118f, -20f, 420f, -20f, 420f, 520f, 262f, 650f, 118f, 660f, 124f, 560f, 172f, 370f, 176f, 200f),
            x = 270f, y = 300f, angle = 9f,
        ),
        District(
            polygon(-20f, 660f, 160f, 680f, 262f, 640f, 420f, 510f, 420f, 870f, -20f, 870f),
            x = 200f, y = 760f, angle = 27f,
        ),
    )

    private class District(val outline: Path, val x: Float, val y: Float, val angle: Float)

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
        val scale = scaleFor(width, height)
        canvas.withSave {
            translate((width - DESIGN_WIDTH * scale) / 2f, (height - DESIGN_HEIGHT * scale) / 2f)
            scale(scale, scale)
            drawMap(this)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), veil)
    }

    private fun drawMap(canvas: Canvas) {
        stroke.pathEffect = null
        stroke.color = context.getColor(R.color.map_street)
        stroke.strokeWidth = 2.6f
        for (district in districts) {
            canvas.withSave {
                clipPath(district.outline)
                translate(district.x, district.y)
                rotate(district.angle)
                drawLines(STREETS, stroke)
            }
        }
        fill.pathEffect = parkCorners
        fill.color = context.getColor(R.color.map_park)
        parks.forEach { canvas.drawPath(it, fill) }
        fill.pathEffect = null

        stroke.color = context.getColor(R.color.map_water)
        stroke.strokeWidth = 58f
        canvas.drawPath(river, stroke)

        // Un liseré sombre détache les boulevards des rues qu'ils coupent.
        for ((width, color) in listOf(11f to R.color.map_ground, 7f to R.color.map_road)) {
            stroke.strokeWidth = width
            stroke.color = context.getColor(color)
            boulevards.forEach { canvas.drawPath(it, stroke) }
        }

        val orange = context.getColor(R.color.hunter)
        fill.color = ColorUtils.setAlphaComponent(orange, 0x0D)
        canvas.drawCircle(ZONE_X, ZONE_Y, ZONE_RADIUS, fill)
        stroke.color = ColorUtils.setAlphaComponent(orange, 0x8C)
        stroke.strokeWidth = 2f
        stroke.pathEffect = zoneDashes
        canvas.drawCircle(ZONE_X, ZONE_Y, ZONE_RADIUS, stroke)
    }

    companion object {
        private const val DESIGN_WIDTH = 390f
        private const val DESIGN_HEIGHT = 844f
        private const val ZONE_X = 195f
        private const val ZONE_Y = 292f
        private const val ZONE_RADIUS = 172f

        /** Milieu de la zone dans un décor de cette taille. */
        fun zoneCenter(width: Int, height: Int): PointF {
            val scale = scaleFor(width, height)
            return PointF(
                (width - DESIGN_WIDTH * scale) / 2f + ZONE_X * scale,
                (height - DESIGN_HEIGHT * scale) / 2f + ZONE_Y * scale,
            )
        }

        private fun scaleFor(width: Int, height: Int) = maxOf(width / DESIGN_WIDTH, height / DESIGN_HEIGHT)

        private fun polygon(vararg points: Float) = Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            close()
        }

        /** Un départ, puis trois points par courbe. */
        private fun curve(vararg p: Float) = Path().apply {
            moveTo(p[0], p[1])
            for (i in 2 until p.size step 6) cubicTo(p[i], p[i + 1], p[i + 2], p[i + 3], p[i + 4], p[i + 5])
        }

        private const val REACH = 420f

        /** De longues rues à écarts inégaux, reliées par des rues courtes décalées : sinon, on voit un quadrillage. */
        private val STREETS: FloatArray = buildList {
            val gaps = listOf(30f, 42f, 26f, 48f, 34f)
            var y = -REACH
            var row = 0
            while (y < REACH) {
                val next = y + gaps[row % gaps.size]
                addAll(listOf(-REACH, y, REACH, y))
                var x = -REACH + row * 37 % 60
                var column = row
                while (x < REACH) {
                    addAll(listOf(x, y, x, next))
                    x += gaps[column++ % gaps.size] + 22f
                }
                y = next
                row++
            }
        }.toFloatArray()
    }
}

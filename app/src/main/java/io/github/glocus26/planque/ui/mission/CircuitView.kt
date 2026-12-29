package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import io.github.glocus26.planque.domain.CircuitGame

/** Le tableau électrique : toucher une case la tourne d'un quart de tour. */
class CircuitView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : SquareView(context, attrs) {

    var board: CircuitGame.Board? = null
        set(value) {
            if (field?.size != value?.size) turning = -1
            field = value
            invalidate()
        }
    var onTurn: (Int) -> Unit = {}

    private val ink = Instrument(context)
    private var turning = -1
    private var turnedAt = 0L

    /** Largeur des bornes, à gauche et à droite du tableau. */
    private val margin = 20 * ink.unit

    override fun onDraw(canvas: Canvas) {
        val board = board ?: return
        val cell = (width - 2 * margin) / board.size
        val top = (height - cell * board.size) / 2
        val gap = 3 * ink.unit
        val turn = ((SystemClock.uptimeMillis() - turnedAt) / TURN_MILLIS).coerceAtMost(1f)

        board.tiles.forEachIndexed { index, tile ->
            val x = margin + index % board.size * cell
            val y = top + index / board.size * cell
            val on = index in board.powered
            ink.fill.color = if (on) ColorUtils.blendARGB(ink.track, ink.violet, 0.28f) else ink.track
            canvas.drawRoundRect(x + gap, y + gap, x + cell - gap, y + cell - gap, 12 * ink.unit, 12 * ink.unit, ink.fill)
            val middleX = x + cell / 2
            val middleY = y + cell / 2
            canvas.withRotation(if (index == turning) (turn - 1) * 90 else 0f, middleX, middleY) {
                for (side in tile.sides) {
                    cable(
                        this, middleX, middleY,
                        middleX + side.column * (cell / 2 - gap), middleY + side.row * (cell / 2 - gap), on,
                    )
                }
            }
        }
        val middle = { row: Int -> top + (row + 0.5f) * cell }
        post(canvas, margin / 2, middle(board.entry), on = true)
        post(canvas, width - margin / 2, middle(board.exit), on = board.isLit)
        if (turning >= 0 && turn < 1) postInvalidateOnAnimation()
    }

    private fun cable(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float, on: Boolean) {
        ink.stroke.color = if (on) ink.violet else ink.muted
        ink.stroke.alpha = if (on) 0xFF else 0x8C
        ink.stroke.strokeWidth = 7 * ink.unit
        canvas.drawLine(fromX, fromY, toX, toY, ink.stroke)
    }

    private fun post(canvas: Canvas, x: Float, y: Float, on: Boolean) {
        ink.fill.color = if (on) ink.violet else ink.muted
        if (on) {
            ink.fill.alpha = 0x40
            canvas.drawCircle(x, y, margin * 0.5f, ink.fill)
            ink.fill.alpha = 0xFF
        }
        canvas.drawCircle(x, y, margin * 0.3f, ink.fill)
    }

    // Une case se choisit par sa place : elle n'a pas d'équivalent en un appui.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val board = board ?: return false
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return true
        val cell = (width - 2 * margin) / board.size
        val column = ((event.x - margin) / cell).toInt()
        val row = ((event.y - (height - cell * board.size) / 2) / cell).toInt()
        if (event.x < margin || row !in 0 until board.size || column !in 0 until board.size) return true
        turning = row * board.size + column
        turnedAt = SystemClock.uptimeMillis()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onTurn(turning)
        return true
    }

    private companion object {
        const val TURN_MILLIS = 140f
    }
}

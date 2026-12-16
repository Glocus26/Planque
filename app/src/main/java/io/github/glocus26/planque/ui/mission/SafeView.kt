package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.SafeGame
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Molette du coffre-fort, à tourner du doigt. L'arc du centre grandit et tremble près du bon nombre. */
class SafeView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : SquareView(context, attrs) {

    var game: SafeGame? = null
        set(value) {
            field = value
            invalidate()
        }
    var onTurned: () -> Unit = {}

    private var lastAngle: Float? = null

    private val unit = resources.displayMetrics.density
    private val violet = context.getColor(R.color.item)
    private val white = context.getColor(R.color.text_primary)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.surface_raised) }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_secondary)
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
    }
    private val digits = Paint(label).apply {
        color = white
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 40f, resources.displayMetrics)
        isFakeBoldText = true
    }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7 * unit
        strokeCap = Paint.Cap.ROUND
        color = violet
    }

    init {
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val center = width / 2f
        val radius = center - 14 * unit
        canvas.drawCircle(center, center, radius, face)
        for (number in 0 until SafeGame.NUMBERS) {
            val angle = (number - game.dial) / SafeGame.NUMBERS * 2 * PI.toFloat() - PI.toFloat() / 2
            val long = number % 5 == 0
            mark.color = if (number == game.number) violet else white
            mark.strokeWidth = (if (long) 3 else 2) * unit
            val inner = radius - (if (long) 16 else 10) * unit
            canvas.drawLine(
                center + inner * cos(angle), center + inner * sin(angle),
                center + (radius - 4 * unit) * cos(angle), center + (radius - 4 * unit) * sin(angle), mark,
            )
            if (long) {
                val at = radius - 30 * unit
                canvas.drawText("$number", center + at * cos(angle), center + at * sin(angle) + label.textSize / 3, label)
            }
        }
        // Repère fixe, en haut.
        mark.color = violet
        mark.strokeWidth = 4 * unit
        canvas.drawLine(center, 2 * unit, center, 18 * unit, mark)

        canvas.drawText("${game.number}", center, center + digits.textSize / 3, digits)
        val signal = game.signal
        if (signal > 0) {
            val shake = sin(SystemClock.uptimeMillis() / 25f) * 8 * signal
            val span = 30 + 250 * signal
            val ring = radius * 0.45f
            canvas.drawArc(center - ring, center - ring, center + ring, center + ring, 90 - span / 2 + shake, span, false, needle)
            postInvalidateOnAnimation()
        }
    }

    // Tourner une molette n'a pas d'équivalent en un appui ; un lecteur d'écran passe par les actions.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val angle = atan2(event.y - height / 2f, event.x - width / 2f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastAngle = angle
            }
            MotionEvent.ACTION_MOVE -> lastAngle?.let { last ->
                val turn = 2 * PI.toFloat()
                val moved = (angle - last + turn * 1.5f).mod(turn) - turn / 2
                lastAngle = angle
                // Le cadran suit le doigt : les nombres défilent donc en sens inverse.
                turnBy(-moved / turn * SafeGame.NUMBERS)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> lastAngle = null
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> true.also { turnBy(1f) }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> true.also { turnBy(-1f) }
        else -> super.performAccessibilityAction(action, arguments)
    }

    private fun turnBy(numbers: Float) {
        val game = game ?: return
        if (game.turn(numbers)) {
            val near = game.signal > 0.9f
            performHapticFeedback(if (near) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
            onTurned()
        }
        invalidate()
    }

    fun tryNumber() {
        val right = game?.tryNumber() ?: return
        performHapticFeedback(if (right) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }
}

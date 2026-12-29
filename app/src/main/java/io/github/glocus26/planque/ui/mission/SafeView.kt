package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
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

    private val ink = Instrument(context)

    init {
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val unit = ink.unit
        val center = width / 2f
        val radius = center - 12 * unit
        ink.face(canvas, center, radius)
        for (number in 0 until SafeGame.NUMBERS) {
            val angle = (number - game.dial) / SafeGame.NUMBERS * 2 * PI.toFloat() - PI.toFloat() / 2
            val long = number % 5 == 0
            val shown = number == game.number
            ink.stroke.color = if (shown) ink.violet else ink.white
            ink.stroke.alpha = if (shown) 0xFF else if (long) 0xCC else 0x59
            ink.stroke.strokeWidth = (if (long || shown) 3 else 2) * unit
            val inner = radius - (if (long) 17 else 11) * unit
            val outer = radius - 5 * unit
            canvas.drawLine(
                center + inner * cos(angle), center + inner * sin(angle),
                center + outer * cos(angle), center + outer * sin(angle), ink.stroke,
            )
            if (long) {
                val at = radius - 31 * unit
                ink.label(canvas, "$number", center + at * cos(angle), center + at * sin(angle), 14f, ink.muted)
            }
        }
        // Repère fixe, en haut.
        ink.fill.color = ink.violet
        canvas.drawRoundRect(center - 3 * unit, 0f, center + 3 * unit, 20 * unit, 3 * unit, 3 * unit, ink.fill)

        val ring = radius * 0.45f
        ink.arc(canvas, center, ring, 0f, 360f, 6 * unit, ink.track)
        val signal = game.signal
        if (signal > 0) {
            val shake = sin(SystemClock.uptimeMillis() / 25f) * 8 * signal
            val span = 30 + 250 * signal
            ink.glowArc(canvas, center, ring, 90 - span / 2 + shake, span, 6 * unit, ink.violet)
            postInvalidateOnAnimation()
        }
        ink.label(canvas, "${game.number}", center, center, 42f)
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

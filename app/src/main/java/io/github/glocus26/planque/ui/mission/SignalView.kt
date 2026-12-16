package io.github.glocus26.planque.ui.mission

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.SignalGame

/** Cible mouvante du mini-jeu Signal, entourée de la jauge. */
class SignalView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : SquareView(context, attrs) {

    var game: SignalGame? = null
        set(value) {
            if (field !== value) {
                lastFrame = 0
                finger = null
            }
            field = value
            invalidate()
        }

    /** Appelé à chaque image, pendant le dessin. */
    var onAdvanced: () -> Unit = {}

    private var finger: SignalGame.Spot? = null
    private var lastFrame = 0L

    private val thickness = 6 * resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = thickness
        strokeCap = Paint.Cap.ROUND
    }
    private val ground = context.getColor(R.color.map_ground)
    private val track = context.getColor(R.color.surface_raised)
    private val violet = context.getColor(R.color.item)
    private val idle = context.getColor(R.color.text_secondary)

    override fun onDraw(canvas: Canvas) {
        val game = game ?: return
        val now = SystemClock.uptimeMillis()
        // Après une interruption (appel, écran éteint), le jeu reprend où il en était.
        val step = if (lastFrame == 0L) 0 else (now - lastFrame).coerceAtMost(LONGEST_FRAME)
        lastFrame = now
        val on = game.advance(step, finger)
        onAdvanced()

        val size = width.toFloat()
        fill.color = ground
        canvas.drawRoundRect(0f, 0f, size, size, thickness * 4, thickness * 4, fill)
        val target = game.target
        val x = target.x * size
        val y = target.y * size
        val radius = SignalGame.RADIUS * size
        fill.color = if (on) violet else idle
        canvas.drawCircle(x, y, radius * 0.7f, fill)
        ring.color = track
        canvas.drawCircle(x, y, radius, ring)
        ring.color = violet
        canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90f, game.progress * 360, false, ring)
        postInvalidateOnAnimation()
    }

    // Suivre une cible du doigt n'a pas d'équivalent en un appui.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                finger = SignalGame.Spot(event.x / width, event.y / height)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finger = null
        }
        return true
    }

    private companion object {
        const val LONGEST_FRAME = 100L
    }
}

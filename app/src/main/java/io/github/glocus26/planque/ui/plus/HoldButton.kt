package io.github.glocus26.planque.ui.plus

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import android.widget.Button
import androidx.appcompat.widget.AppCompatTextView
import io.github.glocus26.planque.R
import io.github.glocus26.planque.ui.common.irisColors

/** Bouton à maintenir : il se remplit de reflets, et se vide si le doigt part trop tôt. */
class HoldButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatTextView(context, attrs) {

    var onHeld: () -> Unit = {}

    private val haptics = PlusHaptics(context)
    private val corner = 18 * resources.displayMetrics.density
    private val shape = Path()
    private val empty = Paint().apply { color = context.getColor(R.color.text_primary) }
    private val filled = Paint()
    private var animator: ValueAnimator? = null
    private var progress = 0f
    private var done = false

    init {
        isClickable = true
        isFocusable = true
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    /** Prêt pour un nouvel essai. */
    fun reset() {
        animator?.cancel()
        done = false
        progress = 0f
        invalidate()
    }

    // Le toucher ne passe pas par performClick, réservé ici aux lecteurs d'écran et au clavier.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (!done) {
                parent?.requestDisallowInterceptTouchEvent(true)
                val left = ((1 - progress) * HOLD_MILLIS).toLong()
                haptics.rise(left)
                fillTo(1f, left)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    /** Un lecteur d'écran ne sait pas maintenir : un appui suffit. */
    override fun performClick(): Boolean {
        super.performClick()
        finish()
        return true
    }

    private fun release() {
        if (done || progress == 0f && animator == null) return
        haptics.stop()
        fillTo(0f, EMPTY_MILLIS)
    }

    private fun fillTo(target: Float, millis: Long) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = millis
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
                if (target == 1f && progress >= 1f) finish()
            }
            start()
        }
    }

    private fun finish() {
        if (done) return
        done = true
        progress = 1f
        invalidate()
        onHeld()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shape.rewind()
        shape.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), corner, corner, Path.Direction.CW)
        filled.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, context.irisColors(), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.clipPath(shape)
        canvas.drawPaint(empty)
        canvas.drawRect(0f, 0f, width * progress, height.toFloat(), filled)
        canvas.restoreToCount(saved)
        super.onDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        if (!done) haptics.stop()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val HOLD_MILLIS = 1_200L
        const val EMPTY_MILLIS = 250L
    }
}

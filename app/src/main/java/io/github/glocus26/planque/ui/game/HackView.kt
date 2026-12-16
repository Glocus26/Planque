package io.github.glocus26.planque.ui.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import io.github.glocus26.planque.R
import kotlin.random.Random

/**
 * Carte brouillée par le Piratage de Prank. Posée sur la carte seulement : la pause et les boutons restent
 * utilisables. Les bandes changent lentement, sans clignoter, pour les joueurs photosensibles.
 */
class HackView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val ground = context.getColor(R.color.map_ground)
    private val colors = listOf(R.color.item, R.color.surface_raised, R.color.hunter, R.color.fugitive).map(context::getColor)
    private val paint = Paint()
    private val next = Runnable { invalidate() }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(ground and 0xFFFFFF or (VEIL shl 24))
        val band = height / BANDS.toFloat()
        repeat(BANDS) { index ->
            if (Random.nextFloat() > 0.45f) return@repeat
            paint.color = colors.random() and 0xFFFFFF or (Random.nextInt(30, 90) shl 24)
            val left = Random.nextFloat() * width * 0.7f
            canvas.drawRect(left, index * band, left + width * Random.nextFloat() * 0.6f, (index + 0.8f) * band, paint)
        }
        removeCallbacks(next)
        postDelayed(next, STEP)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(next)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val BANDS = 48
        const val VEIL = 0xE6
        const val STEP = 700L
    }
}

package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** Vue carrée aussi large que possible, qui tient toujours en hauteur dans l'écran. */
abstract class SquareView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val metrics = resources.displayMetrics
        val largest = min(metrics.heightPixels * 0.6f, LARGEST * metrics.density).toInt()
        val size = min(MeasureSpec.getSize(widthMeasureSpec), largest)
        setMeasuredDimension(size, size)
    }

    private companion object {
        const val LARGEST = 340
    }
}

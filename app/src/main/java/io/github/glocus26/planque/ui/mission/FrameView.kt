package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet

/** Un mini-jeu qui avance à chaque image, tant qu'il est à l'écran. */
abstract class FrameView(context: Context, attrs: AttributeSet?) : SquareView(context, attrs) {

    /** Appelé à chaque image, pendant le dessin. */
    var onAdvanced: () -> Unit = {}

    private var lastFrame = 0L

    protected fun restart() {
        lastFrame = 0
    }

    /** Durée depuis l'image précédente. Après une interruption (appel, écran éteint), le jeu reprend où il en était. */
    protected fun nextFrame(): Long {
        val now = SystemClock.uptimeMillis()
        val step = if (lastFrame == 0L) 0 else (now - lastFrame).coerceAtMost(LONGEST_FRAME)
        lastFrame = now
        return step
    }

    private companion object {
        const val LONGEST_FRAME = 100L
    }
}

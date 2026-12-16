package io.github.glocus26.planque.ui.voice

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import com.google.android.material.button.MaterialButton

/** Bouton à maintenir pour parler. Tout ce qui interrompt l'appui le relâche. */
class TalkButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : MaterialButton(context, attrs) {

    /** Rend faux si l'appui ne peut pas aboutir, par exemple sans accès au micro. */
    var onPress: () -> Boolean = { false }
    var onRelease: () -> Unit = {}

    private var held = false

    // Le toucher ne passe pas par performClick, réservé ici aux lecteurs d'écran.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isEnabled) return true
                // Le doigt peut glisser sans que la liste derrière ne défile et ne coupe le micro.
                parent?.requestDisallowInterceptTouchEvent(true)
                hold()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    /** Les lecteurs d'écran ne savent pas maintenir : un appui ouvre le micro, le suivant le ferme. */
    override fun performClick(): Boolean {
        super.performClick()
        if (held) release() else if (isEnabled) hold()
        return true
    }

    private fun hold() {
        if (held || !onPress()) return
        held = true
        isPressed = true
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun release() {
        if (!held) return
        held = false
        isPressed = false
        onRelease()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        if (!enabled) release()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) release()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }
}

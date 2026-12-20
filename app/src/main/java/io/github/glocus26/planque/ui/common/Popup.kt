package io.github.glocus26.planque.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isNotEmpty
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.glocus26.planque.R

/**
 * Une fenêtre posée dans l'activité. Un Dialog aurait sa propre fenêtre Android, d'où le verre ne
 * verrait pas l'écran derrière. Il faut donc refaire ici ce qu'un Dialog donne : le retour, les
 * lecteurs d'écran et le clavier ne doivent plus atteindre l'écran du dessous.
 */
class Popup(
    context: Context,
    private val root: View,
    private val veil: View,
    private val frame: View,
    private val card: View,
    var cancelable: Boolean,
    /** Monte du bas de l'écran au lieu de grandir au centre. */
    private val fromBottom: Boolean = false,
) {

    private val activity = context.componentActivity()
    private val host: ViewGroup = activity.findViewById(R.id.popups)
    private val screen: ViewGroup = activity.findViewById(R.id.screen)
    var closed = false
        private set

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (cancelable) dismiss()
        }
    }

    /** Remis à chaque retour dans l'app : ceux des écrans le sont aussi, et passeraient devant. */
    private val keepBackFirst = object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) {
            back.remove()
            activity.onBackPressedDispatcher.addCallback(back)
        }
    }

    fun show(title: CharSequence) {
        WindowCompat.getInsetsController(activity.window, screen).hide(WindowInsetsCompat.Type.ime())
        host.addView(root)
        frame.padForSystemBars()
        ViewCompat.requestApplyInsets(frame)
        frame.setOnClickListener { if (cancelable) dismiss() }
        // Toucher à côté n'est pas une action à annoncer : le bouton retour fait la même chose.
        frame.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        ViewCompat.setAccessibilityPaneTitle(card, title)
        coverScreen()
        activity.lifecycle.addObserver(keepBackFirst)

        veil.alpha = 0f
        veil.animate().alpha(1f).setDuration(ENTER_MILLIS).start()
        card.alpha = 0f
        if (fromBottom) {
            card.translationY = rise
        } else {
            card.scaleX = 0.9f
            card.scaleY = 0.9f
        }
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(ENTER_MILLIS)
            .setInterpolator(if (fromBottom) DecelerateInterpolator(2f) else OvershootInterpolator(1.4f)).start()
        card.requestFocus()
    }

    /** [then] ne s'exécute qu'une fois, même si un bouton est touché deux fois pendant la sortie. */
    fun dismiss(then: () -> Unit = {}) {
        if (closed) return
        closed = true
        back.remove()
        activity.lifecycle.removeObserver(keepBackFirst)
        veil.animate().alpha(0f).setDuration(EXIT_MILLIS).start()
        val leaving = card.animate().alpha(0f).setDuration(EXIT_MILLIS).setInterpolator(DecelerateInterpolator())
        if (fromBottom) leaving.translationY(rise) else leaving.scaleX(0.94f).scaleY(0.94f)
        leaving
            .withEndAction {
                host.removeView(root)
                coverScreen()
            }.start()
        then()
    }

    private val rise get() = RISE_DP * card.resources.displayMetrics.density

    private fun coverScreen() {
        val covered = host.isNotEmpty()
        screen.importantForAccessibility =
            if (covered) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        screen.descendantFocusability =
            if (covered) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        for (index in 0 until host.childCount) {
            host.getChildAt(index).importantForAccessibility = if (index == host.childCount - 1) {
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        }
    }

    private companion object {
        const val ENTER_MILLIS = 260L
        const val EXIT_MILLIS = 140L
        const val RISE_DP = 220
    }
}

private tailrec fun Context.componentActivity(): ComponentActivity = when (this) {
    is ComponentActivity -> this
    is Activity -> error("Activité sans retour géré")
    is ContextWrapper -> baseContext.componentActivity()
    else -> error("Une fenêtre a besoin d'une activité")
}

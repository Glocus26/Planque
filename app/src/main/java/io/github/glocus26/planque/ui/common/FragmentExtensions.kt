package io.github.glocus26.planque.ui.common

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.core.content.getSystemService
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import io.github.glocus26.planque.databinding.ViewHeaderBinding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Collecte [flow] tant que l'écran est visible. À appeler depuis onViewCreated. */
fun <T> Fragment.collectWhileStarted(flow: Flow<T>, action: (T) -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            flow.collect { action(it) }
        }
    }
}

/** Navigue seulement si [from] est encore l'écran courant : un double appui est sans effet. */
fun Fragment.navigateFrom(@IdRes from: Int, @IdRes action: Int, arguments: Bundle? = null) {
    val controller = findNavController()
    if (controller.currentDestination?.id == from) controller.navigate(action, arguments)
}

fun Fragment.setUpHeader(header: ViewHeaderBinding, @StringRes title: Int) {
    header.title.setText(title)
    header.back.setOnClickListener { findNavController().navigateUp() }
}

/** La page de l'app dans les paramètres d'Android, pour revenir sur un refus définitif. */
fun Fragment.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", requireContext().packageName, null)),
)

/** Ajoute les barres système, l'encoche et le clavier aux marges intérieures de la vue. */
fun View.padForSystemBars() {
    val left = paddingLeft
    val top = paddingTop
    val right = paddingRight
    val bottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, windowInsets ->
        val insets = windowInsets.getInsets(
            WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime(),
        )
        view.updatePadding(left + insets.left, top + insets.top, right + insets.right, bottom + insets.bottom)
        windowInsets
    }
}

fun View.focusWithKeyboard() {
    requestFocus()
    // Le clavier ne s'ouvre qu'une fois la vue affichée.
    post { context.getSystemService<InputMethodManager>()?.showSoftInput(this, 0) }
}

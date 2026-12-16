package io.github.glocus26.planque.ui.common

import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat

/** Icône devant un texte, à sa couleur. La taille du dessin serait trop grande pour une pastille. */
fun TextView.setLeadingIcon(@DrawableRes icon: Int, sizeDp: Int) {
    val size = (sizeDp * resources.displayMetrics.density).toInt()
    val drawable = ContextCompat.getDrawable(context, icon)?.mutate()?.apply {
        setBounds(0, 0, size, size)
        setTint(currentTextColor)
    }
    setCompoundDrawablesRelative(drawable, null, null, null)
}

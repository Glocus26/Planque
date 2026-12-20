package io.github.glocus26.planque.ui.common

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Shader
import android.widget.TextView
import io.github.glocus26.planque.R

/** Les couleurs de Planque+. La première revient à la fin, pour faire le tour d'un cadre sans cassure. */
fun Context.irisColors(): IntArray = intArrayOf(
    getColor(R.color.iris_sky),
    getColor(R.color.iris_violet),
    getColor(R.color.iris_pink),
    getColor(R.color.iris_cream),
    getColor(R.color.iris_mint),
    getColor(R.color.iris_sky),
)

/** À rappeler quand le texte change : les reflets couvrent toute sa largeur. */
fun TextView.setIris(enabled: Boolean) {
    paint.shader = if (enabled) {
        LinearGradient(0f, 0f, paint.measureText(text.toString()), 0f, context.irisColors(), null, Shader.TileMode.CLAMP)
    } else {
        null
    }
    invalidate()
}

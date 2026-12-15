package io.github.glocus26.planque.ui.map

import android.graphics.Rect
import android.view.View
import io.github.glocus26.planque.domain.GeoBounds

/** La France métropolitaine, tant qu'on ne sait pas où jouer. */
val FRANCE = GeoBounds(south = 42.3, west = -4.8, north = 51.1, east = 8.2)

/** Ce que l'en-tête et le panneau cachent de la carte. En paysage, le panneau est sur le côté. */
fun coveredArea(map: View, header: View, panel: View): Rect = if (panel.left > map.width / 4) {
    Rect(0, 0, map.width - panel.left, 0)
} else {
    Rect(0, header.bottom, 0, map.height - panel.top)
}

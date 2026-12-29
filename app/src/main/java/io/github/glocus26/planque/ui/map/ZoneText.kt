package io.github.glocus26.planque.ui.map

import android.content.Context
import android.text.format.Formatter
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.Zone
import java.text.NumberFormat

fun Context.distance(meters: Int): String =
    if (meters < 1000) getString(R.string.meters, meters) else getString(R.string.kilometers, decimal(meters / 1000.0))

fun Context.describe(zone: Zone): String = when (zone) {
    is Zone.Circle -> getString(R.string.zone_circle_summary, distance(zone.radiusMeters))
    is Zone.Polygon -> getString(R.string.zone_polygon_summary, decimal(zone.areaSquareMeters / 1_000_000))
}

/** La même en deux mots, pour une pastille. */
fun Context.shortly(zone: Zone): String = when (zone) {
    is Zone.Circle -> getString(R.string.zone_circle_short, distance(zone.radiusMeters))
    is Zone.Polygon -> getString(R.string.zone_polygon_short, decimal(zone.areaSquareMeters / 1_000_000))
}

/** Ce que le joueur peut faire tant que son téléphone ne sait pas où il est. */
fun Context.searchingText(satellites: Int): String =
    if (satellites == 0) getString(R.string.location_searching)
    else resources.getQuantityString(R.plurals.location_satellites, satellites, satellites)

/** null tant que l'état n'est pas connu. */
fun Context.describe(status: OfflineMapStatus): String? = when (status) {
    OfflineMapStatus.Unknown -> null
    OfflineMapStatus.WaitingForWifi -> getString(R.string.offline_map_waiting)
    is OfflineMapStatus.Downloading -> getString(R.string.offline_map_downloading, status.percent)
    is OfflineMapStatus.Ready -> getString(R.string.offline_map_ready, Formatter.formatShortFileSize(this, status.bytes))
    is OfflineMapStatus.Failed ->
        getString(if (status.offline) R.string.offline_map_offline else R.string.offline_map_failed)
}

private fun decimal(value: Double): String =
    NumberFormat.getInstance().apply { maximumFractionDigits = 2 }.format(value)

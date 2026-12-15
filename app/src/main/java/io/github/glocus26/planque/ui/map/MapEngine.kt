package io.github.glocus26.planque.ui.map

import android.content.Context
import okhttp3.Call
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

/** Prépare MapLibre, une seule fois et avant d'afficher la première carte. */
class MapEngine(private val context: Context, private val http: Call.Factory) {

    private val started by lazy {
        MapLibre.getInstance(context)
        HttpRequestUtil.setOkHttpClient(http)
        HttpRequestUtil.setLogEnabled(false)
        // Sinon MapLibre n'envoie aucune demande hors ligne, et les tuiles gardées ne serviraient pas.
        MapLibre.setConnected(true)
    }

    fun start() = started
}

package io.github.glocus26.planque.data.map

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Les deux méthodes lèvent une [IOException] si le réseau ou le serveur échoue. */
interface TileServer {
    /** Description des tuiles au format TileJSON. */
    suspend fun description(): String

    /** [template] : adresse tirée de la description, avec {z}, {x} et {y}. */
    suspend fun tile(template: String, tile: TileId): ByteArray
}

class OpenFreeMapServer(private val client: OkHttpClient) : TileServer {

    override suspend fun description(): String = get(DESCRIPTION_URL).decodeToString()

    override suspend fun tile(template: String, tile: TileId): ByteArray = get(
        template
            .replace("{z}", tile.zoom.toString())
            .replace("{x}", tile.x.toString())
            .replace("{y}", tile.y.toString()),
    )

    private suspend fun get(url: String): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        it.body.bytes()
                    }
                }
                result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }

    companion object {
        const val HOST = "tiles.openfreemap.org"
        const val DESCRIPTION_PATH = "/planet"
        private const val DESCRIPTION_URL = "https://$HOST$DESCRIPTION_PATH"
    }
}

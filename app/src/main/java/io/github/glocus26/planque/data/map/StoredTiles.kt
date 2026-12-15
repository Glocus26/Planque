package io.github.glocus26.planque.data.map

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Répond à la carte avec les tuiles gardées sur le téléphone. Elles passent avant le réseau, même
 * connecté : c'est ce qui économise les données mobiles.
 */
class StoredTiles(private val store: TileStore) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (url.host != OpenFreeMapServer.HOST) return chain.proceed(chain.request())
        if (url.encodedPath == OpenFreeMapServer.DESCRIPTION_PATH) return description(chain)
        val content = TileId.fromPath(url.encodedPath)?.let(store::read) ?: return chain.proceed(chain.request())
        return answer(chain, if (content.isEmpty()) NO_CONTENT else OK, content, "application/x-protobuf")
    }

    private fun description(chain: Interceptor.Chain): Response = try {
        chain.proceed(chain.request())
    } catch (e: IOException) {
        val stored = store.description ?: throw e
        answer(chain, OK, stored.encodeToByteArray(), "application/json")
    }

    private fun answer(chain: Interceptor.Chain, code: Int, content: ByteArray, type: String): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(content.toResponseBody(type.toMediaType()))
            .build()

    private companion object {
        const val OK = 200
        const val NO_CONTENT = 204
    }
}

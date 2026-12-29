package io.github.glocus26.planque.data.update

import io.github.glocus26.planque.domain.Release
import io.github.glocus26.planque.domain.ReleaseSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** La dernière version publiée sur la page GitHub du projet. */
class GithubReleases(client: OkHttpClient) : ReleaseSource {

    /** Le joueur attend cette réponse pour créer ou rejoindre une partie. */
    private val client = client.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()

    override suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()
        client.newCall(request).execute().use { response ->
            when {
                // Dépôt privé ou sans version publiée.
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("GitHub répond ${response.code}")
                else -> parseRelease(response.body.string())
            }
        }
    }

    private companion object {
        const val LATEST = "https://api.github.com/repos/Glocus26/Planque/releases/latest"
    }
}

@Serializable
private data class ReleaseDto(@SerialName("tag_name") val tag: String, val assets: List<AssetDto> = emptyList())

@Serializable
private data class AssetDto(
    val name: String,
    val size: Long,
    @SerialName("browser_download_url") val url: String,
    /** « sha256:… », calculée par GitHub à l'envoi du fichier. */
    val digest: String? = null,
)

private val json = Json { ignoreUnknownKeys = true }
private val SHA256 = Regex("sha256:([0-9a-f]{64})")

/** @throws IOException si la réponse est illisible, ou si l'APK n'a pas d'empreinte à vérifier. */
internal fun parseRelease(body: String): Release {
    val release = try {
        json.decodeFromString<ReleaseDto>(body)
    } catch (error: SerializationException) {
        throw IOException("Réponse de GitHub illisible", error)
    }
    val apk = release.assets.find { it.name.endsWith(".apk") } ?: throw IOException("Version sans APK")
    val sha256 = apk.digest?.let(SHA256::matchEntire)?.groupValues?.get(1) ?: throw IOException("APK sans empreinte")
    if (!apk.url.startsWith("https://github.com/Glocus26/Planque/")) throw IOException("Adresse inattendue")
    return Release(release.tag.removePrefix("v"), apk.url, apk.size, sha256)
}

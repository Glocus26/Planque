package io.github.glocus26.planque.domain

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** Une version publiée, avec l'empreinte de son APK. */
data class Release(val version: String, val apkUrl: String, val sizeBytes: Long, val sha256: String)

interface ReleaseSource {
    /** null si rien n'est publié. @throws IOException sans réseau ou si le serveur refuse. */
    suspend fun latest(): Release?
}

interface ReleaseInstaller {
    /**
     * Télécharge, vérifie l'empreinte, puis confie l'APK à Android, qui demande au joueur de confirmer.
     * @throws IOException si le téléchargement échoue ou ne correspond pas à l'empreinte.
     */
    suspend fun install(release: Release, onProgress: (Int) -> Unit)
}

sealed interface UpdateState {
    /** Version de développement, installée depuis un ordinateur. */
    data object Unavailable : UpdateState
    data object Unknown : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val percent: Int) : UpdateState

    /** Android demande au joueur de confirmer. */
    data class Confirming(val release: Release) : UpdateState

    /** [release] : celle qui n'a pas pu être installée, null si la recherche a échoué. */
    data class Failed(val release: Release?) : UpdateState

    /** Version plus récente, pas encore installée. */
    val pending: Release?
        get() = when (this) {
            is Available -> release
            is Downloading -> release
            is Confirming -> release
            is Failed -> release
            Unavailable, Unknown, Checking, UpToDate -> null
        }
}

class Updates(
    private val source: ReleaseSource,
    private val installer: ReleaseInstaller,
    private val currentVersion: String,
    private val enabled: Boolean,
    /** Millisecondes écoulées, sans lien avec l'heure du téléphone. */
    private val elapsed: () -> Long,
) {
    private var checkedAt: Long? = null

    private val _state = MutableStateFlow(if (enabled) UpdateState.Unknown else UpdateState.Unavailable)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val busy get() = _state.value.let { it is UpdateState.Checking || it is UpdateState.Downloading }

    suspend fun check() {
        if (!enabled || busy) return
        _state.value = UpdateState.Checking
        _state.value = attempt(null) {
            val latest = source.latest()
            checkedAt = elapsed()
            if (latest != null && isNewer(latest.version, currentVersion)) {
                UpdateState.Available(latest)
            } else {
                UpdateState.UpToDate
            }
        }
    }

    /**
     * Version à installer avant de créer ou de rejoindre une partie. null aussi si GitHub ne répond pas :
     * une panne chez lui ne doit empêcher personne de jouer.
     */
    suspend fun required(): Release? {
        state.first { it !is UpdateState.Checking }
        // GitHub limite les recherches par adresse, souvent partagée en 4G.
        val fresh = checkedAt?.let { elapsed() - it < FRESH } == true
        if (state.value.pending == null && !fresh) check()
        return state.value.pending
    }

    suspend fun install(release: Release) {
        if (!enabled || busy) return
        _state.value = UpdateState.Downloading(release, 0)
        _state.value = attempt(release) {
            installer.install(release) { _state.value = UpdateState.Downloading(release, it) }
            UpdateState.Confirming(release)
        }
    }

    /** Ne reste pas bloqué sur « en cours » si l'écran est quitté. */
    private suspend fun attempt(release: Release?, action: suspend () -> UpdateState): UpdateState = try {
        action()
    } catch (_: IOException) {
        UpdateState.Failed(release)
    } catch (cancelled: CancellationException) {
        _state.value = release?.let(UpdateState::Available) ?: UpdateState.Unknown
        throw cancelled
    }

    companion object {
        private const val FRESH = 10 * 60_000L

        /** Compare 0.10.0 et 0.9.2 nombre par nombre. Une version illisible n'est jamais plus récente. */
        fun isNewer(candidate: String, current: String): Boolean {
            val next = parts(candidate) ?: return false
            val now = parts(current) ?: return false
            for (i in 0 until maxOf(next.size, now.size)) {
                val difference = (next.getOrNull(i) ?: 0) - (now.getOrNull(i) ?: 0)
                if (difference != 0) return difference > 0
            }
            return false
        }

        private fun parts(version: String): List<Int>? =
            version.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
    }
}

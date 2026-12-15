package io.github.glocus26.planque.data.map

import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import io.github.glocus26.planque.data.NetworkStatus
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.OfflineMaps
import io.github.glocus26.planque.domain.Zone

class StoredOfflineMaps(
    private val store: TileStore,
    private val server: TileServer,
    private val networkStatus: NetworkStatus,
    dispatcher: CoroutineDispatcher,
) : OfflineMaps {

    private val _status = MutableStateFlow<OfflineMapStatus>(OfflineMapStatus.Unknown)
    override val status: StateFlow<OfflineMapStatus> = _status.asStateFlow()

    /** Survit aux écrans : on peut quitter le salon pendant le téléchargement. */
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var job: Job? = null
    private var currentZone: Zone? = null

    override fun prepare(zone: Zone) {
        if (zone == currentZone && _status.value !is OfflineMapStatus.WaitingForWifi) return
        start(zone, evenIfMetered = false)
    }

    override fun download(zone: Zone) = start(zone, evenIfMetered = true)

    @Synchronized
    private fun start(zone: Zone, evenIfMetered: Boolean) {
        if (zone == currentZone && job?.isActive == true) return
        val previous = job
        previous?.cancel()
        currentZone = zone
        job = scope.launch {
            previous?.join()
            val result = fetch(TileId.covering(zone.bounds), evenIfMetered)
            coroutineContext.ensureActive()
            _status.value = result
        }
    }

    private suspend fun fetch(tiles: List<TileId>, evenIfMetered: Boolean): OfflineMapStatus = try {
        val missing = tiles.filter { it !in store }
        if (missing.isNotEmpty() || store.description == null) {
            if (!evenIfMetered && networkStatus.isMetered()) {
                return if (networkStatus.isOnline()) OfflineMapStatus.WaitingForWifi else OfflineMapStatus.Failed(true)
            }
            _status.value = OfflineMapStatus.Downloading(0)
            fetchMissing(missing, total = tiles.size)
        }
        store.keepOnly(tiles)
        OfflineMapStatus.Ready(store.size())
    } catch (_: IOException) {
        // Les tuiles déjà reçues sont gardées : le prochain essai reprend où celui-ci s'arrête.
        OfflineMapStatus.Failed(offline = !networkStatus.isOnline())
    }

    private suspend fun fetchMissing(missing: List<TileId>, total: Int) {
        val description = server.description()
        val template = tileTemplate(description)
        val slots = Semaphore(PARALLEL_DOWNLOADS)
        val counter = Mutex()
        var done = total - missing.size
        coroutineScope {
            missing.forEach { tile ->
                launch {
                    slots.withPermit { store.write(tile, server.tile(template, tile)) }
                    counter.withLock { _status.value = OfflineMapStatus.Downloading(++done * 100 / total) }
                }
            }
        }
        store.description = description
    }

    private fun tileTemplate(description: String): String = try {
        Json.parseToJsonElement(description).jsonObject.getValue("tiles").jsonArray.first().jsonPrimitive.content
    } catch (e: IllegalArgumentException) {
        throw IOException("Description des tuiles illisible", e)
    } catch (e: NoSuchElementException) {
        throw IOException("Description des tuiles incomplète", e)
    }

    private companion object {
        const val PARALLEL_DOWNLOADS = 4
    }
}

package io.github.glocus26.planque.data.map

import io.github.glocus26.planque.data.NetworkStatus
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.Zone
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class StoredOfflineMapsTest {

    @get:Rule
    val folder = TemporaryFolder()
    private val paris = Zone.Circle(GeoPoint(48.8566, 2.3522), 500)
    private val lyon = Zone.Circle(GeoPoint(45.75, 4.85), 500)
    private val network = FakeNetwork()
    private val server = FakeTileServer()
    private lateinit var store: TileStore
    private lateinit var maps: StoredOfflineMaps

    @Before
    fun setUp() {
        store = TileStore(folder.root)
        maps = newMaps()
    }

    private fun newMaps() = StoredOfflineMaps(store, server, network, UnconfinedTestDispatcher())

    @Test
    fun `downloads the zone on wifi and not twice`() {
        maps.prepare(paris)
        assertTrue(maps.status.value is OfflineMapStatus.Ready)
        assertEquals(TileId.covering(paris.bounds).toSet(), server.served.toSet())

        val count = server.served.size
        newMaps().prepare(paris)
        assertEquals(count, server.served.size)
    }

    @Test
    fun `waits for the player on mobile data`() {
        network.metered = true
        maps.prepare(paris)
        assertEquals(OfflineMapStatus.WaitingForWifi, maps.status.value)
        assertTrue(server.served.isEmpty())

        maps.download(paris)
        assertTrue(maps.status.value is OfflineMapStatus.Ready)
    }

    @Test
    fun `starts alone once back on wifi`() {
        network.metered = true
        maps.prepare(paris)
        network.metered = false
        maps.prepare(paris)
        assertTrue(maps.status.value is OfflineMapStatus.Ready)
    }

    @Test
    fun `resumes after a failure without downloading again`() {
        server.failAfter = 3
        maps.prepare(paris)
        assertEquals(OfflineMapStatus.Failed(offline = false), maps.status.value)

        server.failAfter = Int.MAX_VALUE
        maps.download(paris)
        assertTrue(maps.status.value is OfflineMapStatus.Ready)
        assertEquals(server.served.size, server.served.toSet().size)
    }

    @Test
    fun `an unreadable description is a failure`() {
        listOf("<html>", "{}", """{"tiles":[]}""").forEach {
            server.description = it
            maps.download(paris)
            assertEquals(it, OfflineMapStatus.Failed(offline = false), maps.status.value)
        }
    }

    @Test
    fun `a new zone replaces the one being downloaded`() {
        server.gate = CompletableDeferred()
        maps.prepare(paris)
        assertEquals(OfflineMapStatus.Downloading(0), maps.status.value)
        server.gate = null
        maps.prepare(lyon)
        assertTrue(maps.status.value is OfflineMapStatus.Ready)
        assertTrue(TileId.covering(lyon.bounds).all { it in store })
        assertTrue(TileId.covering(paris.bounds).none { it in store })
    }
}

private class FakeNetwork : NetworkStatus {
    var metered = false
    override fun isOnline() = true
    override fun isMetered() = metered
}

private class FakeTileServer : TileServer {
    var description = """{"tiles":["https://example.com/{z}/{x}/{y}.pbf"]}"""
    var failAfter = Int.MAX_VALUE
    var gate: CompletableDeferred<Unit>? = null
    val served = mutableListOf<TileId>()

    override suspend fun description(): String {
        gate?.await()
        return description
    }

    override suspend fun tile(template: String, tile: TileId): ByteArray {
        if (served.size >= failAfter) throw IOException("coupure")
        served += tile
        return byteArrayOf(1)
    }
}

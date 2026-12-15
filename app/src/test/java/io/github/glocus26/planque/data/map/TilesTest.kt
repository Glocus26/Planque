package io.github.glocus26.planque.data.map

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Zone
import java.io.IOException
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TilesTest {

    @get:Rule
    val folder = TemporaryFolder()
    private lateinit var store: TileStore
    private val tile = TileId(14, 8299, 5636)

    @Before
    fun setUp() {
        store = TileStore(folder.root.resolve("map"))
    }

    @Test
    fun `covers the zone from region to street`() {
        val tiles = TileId.covering(Zone.Circle(GeoPoint(48.8566, 2.3522), 500).bounds)
        assertTrue(TileId(14, 8299, 5636) in tiles)
        assertEquals((10..14).toSet(), tiles.map { it.zoom }.toSet())
        assertEquals(tiles.size, tiles.toSet().size)
    }

    @Test
    fun `the largest zone stays a small download`() {
        val tiles = TileId.covering(Zone.Circle(GeoPoint(51.0, 2.35), Zone.MAX_RADIUS_METERS).bounds)
        assertTrue("${tiles.size} tuiles", tiles.size <= 80)
    }

    @Test
    fun `reads a tile address whatever the data version`() {
        assertEquals(tile, TileId.fromPath("/planet/20261214_190122_pt/14/8299/5636.pbf"))
        listOf("/planet", "/fonts/a/0-255.pbf", "/planet/v/14/8299.pbf").forEach { assertNull(TileId.fromPath(it)) }
    }

    @Test
    fun `keeps only the tiles of the current zone`() {
        val old = TileId(14, 1, 1)
        store.description = "{}"
        store.write(tile, byteArrayOf(1, 2, 3))
        store.write(old, byteArrayOf(4))
        store.keepOnly(listOf(tile))
        assertArrayEquals(byteArrayOf(1, 2, 3), store.read(tile))
        assertNull(store.read(old))
        assertEquals("{}", store.description)
        assertEquals(5L, store.size())
    }

    @Test
    fun `stored tiles are served without the network`() {
        store.write(tile, byteArrayOf(7))
        store.write(TileId(14, 0, 0), byteArrayOf())
        val offline = client { throw IOException("hors ligne") }
        offline.get("https://tiles.openfreemap.org/planet/v9/14/8299/5636.pbf").use {
            assertEquals(200, it.code)
            assertArrayEquals(byteArrayOf(7), it.body.bytes())
        }
        assertEquals(204, offline.get("https://tiles.openfreemap.org/planet/v9/14/0/0.pbf").use { it.code })
        assertThrows(IOException::class.java) { offline.get("https://tiles.openfreemap.org/planet/v9/14/5/5.pbf") }
        assertThrows(IOException::class.java) { offline.get("https://example.com/planet/v9/14/8299/5636.pbf") }
    }

    @Test
    fun `the stored description is only a fallback`() {
        val offline = client { throw IOException("hors ligne") }
        assertThrows(IOException::class.java) { offline.get("https://tiles.openfreemap.org/planet") }
        store.description = "ancienne"
        assertEquals("ancienne", offline.get("https://tiles.openfreemap.org/planet").use { it.body.string() })
        assertEquals("récente", client { "récente" }.get("https://tiles.openfreemap.org/planet").use { it.body.string() })
    }

    /** Client dont le dernier maillon remplace le réseau. */
    private fun client(network: () -> String) = OkHttpClient.Builder()
        .addInterceptor(StoredTiles(store))
        .addInterceptor { chain ->
            val body = network().toResponseBody()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        }
        .build()

    private fun Call.Factory.get(url: String): Response = newCall(Request.Builder().url(url).build()).execute()
}

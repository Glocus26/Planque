package io.github.glocus26.planque.data.map

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.domain.distanceTo
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StreetPlacesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val center = GeoPoint(48.85, 2.35)
    private val zone = Zone.Circle(center, 400)

    /** Toutes les tuiles de la zone reçoivent le même contenu. */
    private fun TestScope.places(tile: ByteArray?): StreetPlaces {
        val store = TileStore(folder.newFolder())
        if (tile != null) TileId.covering(zone.bounds).filter { it.zoom == 14 }.forEach { store.write(it, tile) }
        return StreetPlaces(store, StandardTestDispatcher(testScheduler), Random(1))
    }

    /** Des rues d'un bord à l'autre de la tuile, tous les seizièmes par défaut. */
    private fun grid(streetClass: String, gap: Int = 256) = tile(
        "transportation",
        mapOf("class" to streetClass),
        (0..4096 step gap).map { y -> listOf(0 to y, 4096 to y) },
    )

    @Test
    fun `reads the lines of a layer`() {
        val content = tile("transportation", mapOf("class" to "path"), listOf(listOf(0 to 0, 2048 to 4096, 1024 to 4096)))
        val line = VectorTile(content).lines("transportation").single()
        assertEquals(mapOf("class" to "path"), line.tags)
        assertEquals(
            listOf(VectorTile.Position(0.0, 0.0), VectorTile.Position(0.5, 1.0), VectorTile.Position(0.25, 1.0)),
            line.points,
        )
        assertTrue(VectorTile(content).lines("water").isEmpty())
        assertTrue(VectorTile(ByteArray(0)).lines("transportation").isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            VectorTile(content.copyOf(content.size - 3)).lines("transportation")
        }
    }

    @Test
    fun `a tile point lands back in its tile`() {
        val tile = TileId.covering(zone.bounds).first { it.zoom == 14 }
        val point = tile.locate(0.5, 0.5)
        val around = Zone.Circle(point, 100).bounds
        assertTrue(tile in TileId.covering(around))
        assertTrue(point.distanceTo(center) < 4_000)
    }

    @Test
    fun `spreads the places along the streets of the zone`() = runTest {
        val found = places(grid("minor")).find(zone, 12)
        assertEquals(12, found.size)
        assertTrue(found.all { it in zone })
        val closest = found.indices.minOf { i -> found.indices.filter { it != i }.minOf { found[i].distanceTo(found[it]) } }
        assertTrue("écart $closest", closest >= 80)
    }

    @Test
    fun `packs a small zone down to the smallest gap`() = runTest {
        val small = Zone.Circle(center, 100)
        val found = places(grid("minor", gap = 64)).find(small, 19)
        assertEquals(19, found.size)
        assertTrue(found.all { a -> found.all { b -> a == b || a.distanceTo(b) >= 30 } })
    }

    @Test
    fun `finds nothing on motorways, nor without a map`() = runTest {
        assertTrue(places(grid("motorway")).find(zone, 6).isEmpty())
        assertTrue(places(null).find(zone, 6).isEmpty())
        assertTrue(places(byteArrayOf(26, 120, 1)).find(zone, 6).isEmpty())
    }

    // Écrit une tuile vectorielle d'une seule couche.

    private fun tile(layer: String, tags: Map<String, String>, lines: List<List<Pair<Int, Int>>>): ByteArray {
        val tagIndexes = tags.keys.indices.flatMap { listOf(it.toLong(), it.toLong()) }
        val content = ByteArrayOutputStream()
        content.field(1, layer.encodeToByteArray())
        for (line in lines) {
            val feature = ByteArrayOutputStream()
            feature.field(2, packed(tagIndexes))
            feature.number(3, 2)
            feature.field(4, packed(commands(line)))
            content.field(2, feature.toByteArray())
        }
        tags.keys.forEach { content.field(3, it.encodeToByteArray()) }
        tags.values.forEach { value ->
            content.field(4, ByteArrayOutputStream().apply { field(1, value.encodeToByteArray()) }.toByteArray())
        }
        content.number(5, 4096)
        content.number(15, 2)
        return ByteArrayOutputStream().apply { field(3, content.toByteArray()) }.toByteArray()
    }

    private fun commands(line: List<Pair<Int, Int>>): List<Long> = buildList {
        var last = 0 to 0
        line.forEachIndexed { index, point ->
            if (index == 0) add(1L or (1L shl 3))
            if (index == 1) add(2L or ((line.size - 1).toLong() shl 3))
            add(zigzag(point.first - last.first))
            add(zigzag(point.second - last.second))
            last = point
        }
    }

    private fun zigzag(value: Int): Long = ((value shl 1) xor (value shr 31)).toLong()

    private fun packed(values: List<Long>): ByteArray =
        ByteArrayOutputStream().apply { values.forEach { varint(it) } }.toByteArray()

    private fun ByteArrayOutputStream.varint(value: Long) {
        var rest = value
        while (rest >= 0x80) {
            write((rest and 0x7F or 0x80).toInt())
            rest = rest shr 7
        }
        write(rest.toInt())
    }

    private fun ByteArrayOutputStream.number(field: Int, value: Long) {
        varint((field shl 3).toLong())
        varint(value)
    }

    private fun ByteArrayOutputStream.field(field: Int, content: ByteArray) {
        varint((field shl 3 or 2).toLong())
        varint(content.size.toLong())
        write(content)
    }
}

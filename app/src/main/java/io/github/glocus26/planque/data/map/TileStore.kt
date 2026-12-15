package io.github.glocus26.planque.data.map

import java.io.File
import java.io.IOException

/** Tuiles gardées sur le téléphone, une par fichier. */
class TileStore(private val directory: File) {

    /** Description des tuiles par le serveur, nécessaire à la carte même hors ligne. */
    var description: String?
        get() = File(directory, DESCRIPTION).takeIf { it.isFile }?.readText()
        set(value) = write(File(directory, DESCRIPTION), checkNotNull(value).encodeToByteArray())

    operator fun contains(tile: TileId): Boolean = file(tile).isFile

    /** null si la tuile n'est pas gardée ; vide si elle ne contient rien, en pleine mer par exemple. */
    fun read(tile: TileId): ByteArray? = file(tile).takeIf { it.isFile }?.readBytes()

    fun write(tile: TileId, content: ByteArray) = write(file(tile), content)

    /** Supprime les tuiles des zones précédentes. */
    fun keepOnly(tiles: Collection<TileId>) {
        val kept = tiles.mapTo(mutableSetOf(DESCRIPTION)) { file(it).name }
        directory.listFiles()?.filter { it.name !in kept }?.forEach { it.delete() }
    }

    fun size(): Long = directory.listFiles()?.sumOf { it.length() } ?: 0

    private fun file(tile: TileId) = File(directory, "${tile.zoom}-${tile.x}-${tile.y}.pbf")

    /** Une coupure en pleine écriture ne laisse jamais de fichier tronqué sous le nom final. */
    private fun write(target: File, content: ByteArray) {
        directory.mkdirs()
        val temporary = File(directory, target.name + ".tmp")
        temporary.writeBytes(content)
        if (!temporary.renameTo(target)) throw IOException("Écriture impossible : $target")
    }

    private companion object {
        const val DESCRIPTION = "planet.json"
    }
}

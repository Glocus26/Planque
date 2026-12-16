package io.github.glocus26.planque.data

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.TrackStep
import io.github.glocus26.planque.domain.TrackStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Une ligne par passage, ajoutée à mesure : rien n'est perdu si l'app est coupée. */
class FileTrackStore(private val folder: File, private val io: CoroutineDispatcher) : TrackStore {

    private val lock = Mutex()

    override suspend fun add(game: String, steps: List<TrackStep>) = withContext(io) {
        lock.withLock {
            try {
                val file = file(game)
                if (!file.exists()) folder.listFiles()?.forEach { it.delete() }
                folder.mkdirs()
                file.appendText(steps.joinToString("") { it.line() })
            } catch (_: IOException) {
                // Téléphone plein : la partie compte plus que son replay.
            }
        }
    }

    override suspend fun load(game: String): List<TrackStep> = withContext(io) {
        lock.withLock {
            try {
                file(game).takeIf { it.exists() }?.readLines().orEmpty().mapNotNull(::parse)
            } catch (_: IOException) {
                emptyList()
            }
        }
    }

    private fun file(game: String) = File(folder, "$game.csv")

    private fun TrackStep.line() = "$playerId;${role.name};$at;${point.latitude};${point.longitude}\n"

    /** null pour une ligne coupée par un arrêt du téléphone. */
    private fun parse(line: String): TrackStep? {
        val fields = line.split(';')
        if (fields.size != 5) return null
        return TrackStep(
            playerId = fields[0],
            role = Role.entries.find { it.name == fields[1] } ?: return null,
            at = fields[2].toLongOrNull() ?: return null,
            point = GeoPoint(fields[3].toDoubleOrNull() ?: return null, fields[4].toDoubleOrNull() ?: return null),
        )
    }
}

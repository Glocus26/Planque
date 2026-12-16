package io.github.glocus26.planque.data.map

/**
 * Lit les lignes d'une couche dans une tuile vectorielle (format Mapbox Vector Tile 2, en Protocol
 * Buffers). MapLibre ne donne accès à ces données qu'à travers une carte affichée.
 */
class VectorTile(private val content: ByteArray) {

    /** Coordonnées de 0 à 1 dans la tuile, depuis son coin nord-ouest. Elles peuvent déborder un peu. */
    data class Position(val x: Double, val y: Double)

    data class Line(val tags: Map<String, String>, val points: List<Position>)

    /** @throws IllegalArgumentException si la tuile est abîmée. */
    fun lines(layer: String): List<Line> = try {
        buildList {
            Reader(content).forEachField { number, reader ->
                if (number == TILE_LAYER) addAll(readLayer(reader.message(), layer)) else reader.skip()
            }
        }
    } catch (e: IndexOutOfBoundsException) {
        throw IllegalArgumentException("Tuile tronquée", e)
    }

    private fun readLayer(reader: Reader, wanted: String): List<Line> {
        var name = ""
        var extent = DEFAULT_EXTENT
        val keys = mutableListOf<String>()
        val values = mutableListOf<String>()
        val features = mutableListOf<Reader>()
        reader.forEachField { number, field ->
            when (number) {
                LAYER_NAME -> name = field.text()
                LAYER_FEATURE -> features += field.message()
                LAYER_KEY -> keys += field.text()
                LAYER_VALUE -> values += readValue(field.message())
                LAYER_EXTENT -> extent = field.varint().toInt()
                else -> field.skip()
            }
        }
        if (name != wanted) return emptyList()
        require(extent > 0) { "Étendue invalide" }
        return features.flatMap { readFeature(it, keys, values, extent.toDouble()) }
    }

    /** Seuls les textes et les nombres entiers servent ici. */
    private fun readValue(reader: Reader): String {
        var value = ""
        reader.forEachField { number, field ->
            when (number) {
                VALUE_TEXT -> value = field.text()
                VALUE_INT, VALUE_UINT, VALUE_BOOL -> value = field.varint().toString()
                VALUE_SINT -> value = zigzag(field.varint()).toString()
                else -> field.skip()
            }
        }
        return value
    }

    private fun readFeature(reader: Reader, keys: List<String>, values: List<String>, extent: Double): List<Line> {
        var type = 0L
        var tags = emptyList<Long>()
        var geometry = emptyList<Long>()
        reader.forEachField { number, field ->
            when (number) {
                FEATURE_TAGS -> tags = field.packed()
                FEATURE_TYPE -> type = field.varint()
                FEATURE_GEOMETRY -> geometry = field.packed()
                else -> field.skip()
            }
        }
        if (type != LINE_TYPE) return emptyList()
        val named = tags.chunked(2).filter { it.size == 2 }.associate { (key, value) ->
            keys[key.toInt()] to values[value.toInt()]
        }
        return readLines(geometry, extent).map { Line(named, it) }
    }

    /** Suite de commandes : déplacer le crayon (1) ou tracer (2), avec des coordonnées relatives. */
    private fun readLines(geometry: List<Long>, extent: Double): List<List<Position>> {
        val lines = mutableListOf<MutableList<Position>>()
        var x = 0L
        var y = 0L
        var index = 0
        while (index < geometry.size) {
            val command = geometry[index++]
            val action = command and 7
            if (action != MOVE && action != DRAW) continue
            repeat((command shr 3).toInt()) {
                x += zigzag(geometry[index++])
                y += zigzag(geometry[index++])
                if (action == MOVE) lines += mutableListOf<Position>()
                require(lines.isNotEmpty()) { "Ligne sans départ" }
                lines.last() += Position(x / extent, y / extent)
            }
        }
        return lines
    }

    private fun zigzag(value: Long): Long = (value ushr 1) xor -(value and 1)

    /** Lecture de Protocol Buffers : des champs numérotés, chacun suivi de sa valeur. */
    private class Reader(private val bytes: ByteArray, private var position: Int = 0, private val end: Int = bytes.size) {

        private var wireType = 0

        /** [action] doit lire la valeur du champ ou la passer. */
        fun forEachField(action: (number: Int, reader: Reader) -> Unit) {
            while (position < end) {
                val header = varint().toInt()
                wireType = header and 7
                action(header ushr 3, this)
            }
        }

        fun varint(): Long {
            var result = 0L
            for (shift in 0..63 step 7) {
                if (position >= end) throw IndexOutOfBoundsException()
                val byte = bytes[position++].toInt()
                result = result or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) return result
            }
            throw IllegalArgumentException("Nombre trop long")
        }

        fun message(): Reader {
            val length = varint()
            if (length < 0 || length > end - position) throw IndexOutOfBoundsException()
            val start = position
            position += length.toInt()
            return Reader(bytes, start, position)
        }

        fun text(): String = message().run { bytes.decodeToString(position, end) }

        fun packed(): List<Long> = message().run {
            buildList { while (this@run.position < this@run.end) add(this@run.varint()) }
        }

        fun skip() {
            when (wireType) {
                0 -> varint()
                1 -> position += 8
                2 -> message()
                5 -> position += 4
                else -> throw IllegalArgumentException("Type de champ inconnu : $wireType")
            }
        }
    }

    private companion object {
        const val TILE_LAYER = 3
        const val LAYER_NAME = 1
        const val LAYER_FEATURE = 2
        const val LAYER_KEY = 3
        const val LAYER_VALUE = 4
        const val LAYER_EXTENT = 5
        const val FEATURE_TAGS = 2
        const val FEATURE_TYPE = 3
        const val FEATURE_GEOMETRY = 4
        const val VALUE_TEXT = 1
        const val VALUE_INT = 4
        const val VALUE_UINT = 5
        const val VALUE_SINT = 6
        const val VALUE_BOOL = 7
        const val LINE_TYPE = 2L
        const val MOVE = 1L
        const val DRAW = 2L
        const val DEFAULT_EXTENT = 4096
    }
}

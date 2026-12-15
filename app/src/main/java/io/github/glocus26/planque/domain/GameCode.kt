package io.github.glocus26.planque.domain

/** Code d'une partie. Les caractères qui se confondent (0/O, 1/I/L) sont exclus. */
@JvmInline
value class GameCode private constructor(val value: String) {

    val qrContent: String get() = QR_PREFIX + value

    sealed interface ParseResult {
        data class Valid(val code: GameCode) : ParseResult
        data object Incomplete : ParseResult
        data object InvalidCharacter : ParseResult
    }

    companion object {
        const val LENGTH = 4
        private const val QR_PREFIX = "PLANQUE:"
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

        fun parse(raw: String): ParseResult {
            val clean = raw.filterNot { it.isWhitespace() || it == '-' }.uppercase()
            return when {
                clean.length != LENGTH -> ParseResult.Incomplete
                clean.any { it !in ALPHABET } -> ParseResult.InvalidCharacter
                else -> ParseResult.Valid(GameCode(clean))
            }
        }

        /** null si ce n'est pas le QR code d'une partie. */
        fun fromQr(content: String): GameCode? =
            if (content.startsWith(QR_PREFIX)) {
                (parse(content.removePrefix(QR_PREFIX)) as? ParseResult.Valid)?.code
            } else {
                null
            }
    }
}

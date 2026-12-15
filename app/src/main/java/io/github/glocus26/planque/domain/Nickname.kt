package io.github.glocus26.planque.domain

/** Pseudo valide : construit uniquement par [parse]. */
@JvmInline
value class Nickname private constructor(val value: String) {

    val initials: String get() = initialsOf(value)

    sealed interface ParseResult {
        data class Valid(val nickname: Nickname) : ParseResult
        data object TooShort : ParseResult
        data object TooLong : ParseResult
        data object InvalidCharacter : ParseResult
    }

    companion object {
        const val MIN_LENGTH = 2
        const val MAX_LENGTH = 16

        private val spaces = Regex("\\s+")
        private val punctuation = " -_.'".map { it.code }.toSet()

        fun parse(raw: String): ParseResult {
            val clean = raw.trim().replace(spaces, " ")
            val codePoints = clean.codePoints().toArray()
            return when {
                codePoints.size < MIN_LENGTH -> ParseResult.TooShort
                codePoints.size > MAX_LENGTH -> ParseResult.TooLong
                codePoints.any { !isAllowed(it) } -> ParseResult.InvalidCharacter
                codePoints.none { Character.isLetterOrDigit(it) } -> ParseResult.InvalidCharacter
                else -> ParseResult.Valid(Nickname(clean))
            }
        }

        /** Pour l'avatar : initiales des deux premiers mots, sinon les deux premières lettres. */
        fun initialsOf(nickname: String): String {
            val words = nickname.split(' ', '-', '_', '.', '\'').filter { it.isNotEmpty() }
            val letters = when (words.size) {
                0 -> nickname.firstCodePoints(1)
                1 -> words.first().firstCodePoints(2)
                else -> words.take(2).joinToString("") { it.firstCodePoints(1) }
            }
            return letters.uppercase()
        }

        private fun isAllowed(codePoint: Int): Boolean =
            Character.isLetterOrDigit(codePoint) ||
                codePoint in punctuation ||
                Character.getType(codePoint) == Character.NON_SPACING_MARK.toInt()

        private fun String.firstCodePoints(count: Int): String =
            substring(0, offsetByCodePoints(0, minOf(count, codePointCount(0, length))))
    }
}

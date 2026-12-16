package io.github.glocus26.planque.domain

/** Échange NFC : un téléphone se présente comme une carte, l'autre lit ce que son QR code montrerait. */
object PhoneCard {

    /** F0 (usage privé) puis PLANQUE. Le même que dans res/xml/phone_card.xml. */
    private val ID = byteArrayOf(0xF0.toByte()) + "PLANQUE".toByteArray(Charsets.US_ASCII)
    private val OK = byteArrayOf(0x90.toByte(), 0)

    /** Rien à donner pour le moment. */
    val refusal: ByteArray get() = byteArrayOf(0x6A, 0x82.toByte())

    val request: ByteArray get() = byteArrayOf(0, 0xA4.toByte(), 4, 0, ID.size.toByte()) + ID + byteArrayOf(0)

    /** Au salon, le code de la partie. En jeu, celui d'une capture, et seulement pendant un contact. */
    fun content(game: GameState, encounters: List<Encounter>, now: Long): String? {
        val lobby = (game as? GameState.Joined)?.lobby ?: return null
        if (lobby.startedAt == null) return lobby.code.qrContent
        return encounters.filter { it.expiresAt > now }.firstNotNullOfOrNull { it.code }?.qrContent
    }

    fun answer(command: ByteArray, content: String?): ByteArray =
        if (content != null && isRequest(command)) content.toByteArray(Charsets.US_ASCII) + OK else refusal

    /** Le dernier octet, la longueur attendue, varie selon les lecteurs. */
    private fun isRequest(command: ByteArray): Boolean {
        val start = request.dropLast(1)
        return command.size >= start.size && command.take(start.size) == start
    }

    /** null si l'autre téléphone n'a rien donné. */
    fun read(answer: ByteArray): String? {
        if (answer.size <= OK.size || !answer.takeLast(OK.size).toByteArray().contentEquals(OK)) return null
        return String(answer, 0, answer.size - OK.size, Charsets.US_ASCII)
    }
}

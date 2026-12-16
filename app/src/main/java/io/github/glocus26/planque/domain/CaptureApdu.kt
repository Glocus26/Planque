package io.github.glocus26.planque.domain

/** Échange NFC d'une capture : le chasseur demande, le téléphone du fugitif répond par son code. */
object CaptureApdu {

    /** F0 (usage privé) puis PLANQUE. Le même que dans res/xml/capture_card.xml. */
    private val ID = byteArrayOf(0xF0.toByte()) + "PLANQUE".toByteArray(Charsets.US_ASCII)
    private val OK = byteArrayOf(0x90.toByte(), 0)

    /** Personne à capturer sur ce téléphone. */
    val refusal: ByteArray get() = byteArrayOf(0x6A, 0x82.toByte())

    val request: ByteArray get() = byteArrayOf(0, 0xA4.toByte(), 4, 0, ID.size.toByte()) + ID + byteArrayOf(0)

    /** Le dernier octet, la longueur attendue, varie selon les lecteurs. */
    fun isRequest(command: ByteArray): Boolean {
        val start = request.dropLast(1)
        return command.size >= start.size && command.take(start.size) == start
    }

    fun answer(code: CaptureCode): ByteArray = code.value.toByteArray(Charsets.US_ASCII) + OK

    /** null si l'autre téléphone n'a pas donné de code. */
    fun readAnswer(answer: ByteArray): CaptureCode? {
        if (answer.size != CaptureCode.LENGTH + OK.size || !answer.takeLast(OK.size).toByteArray().contentEquals(OK)) return null
        return CaptureCode.parse(String(answer, 0, CaptureCode.LENGTH, Charsets.US_ASCII))
    }
}

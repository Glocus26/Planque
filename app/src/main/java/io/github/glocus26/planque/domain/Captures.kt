package io.github.glocus26.planque.domain

/** Un chasseur est assez près d'un fugitif pour le capturer, jusqu'à [expiresAt] (heure du serveur). */
data class Encounter(
    /** L'adversaire. */
    val playerId: String,
    val expiresAt: Long,
    /** À montrer au chasseur. null côté chasseur : il doit le lire sur le téléphone du fugitif. */
    val code: CaptureCode?,
)

/** Code à quatre chiffres d'une capture, saisi à la main ou lu dans un QR code. */
@JvmInline
value class CaptureCode private constructor(val value: String) {

    val qrContent: String get() = QR_PREFIX + value

    companion object {
        const val LENGTH = 4
        private const val QR_PREFIX = "PLANQUE-CAPTURE:"

        fun parse(raw: String): CaptureCode? {
            val clean = raw.filterNot { it.isWhitespace() }
            return if (clean.length == LENGTH && clean.all { it in '0'..'9' }) CaptureCode(clean) else null
        }

        /** null si ce n'est pas le QR code d'une capture. */
        fun fromQr(content: String): CaptureCode? =
            if (content.startsWith(QR_PREFIX)) parse(content.removePrefix(QR_PREFIX)) else null
    }
}

/** Les fugitifs gagnent en tenant la vraie zone. Le serveur ne dit pas laquelle c'est. */
data class ExtractionZone(
    val id: String,
    val point: GeoPoint,
    /** Le camp des fugitifs sait qu'elle est fausse. */
    val ruledOut: Boolean,
) {
    companion object {
        const val RADIUS_METERS = 40
    }
}

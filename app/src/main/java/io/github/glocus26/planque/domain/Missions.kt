package io.github.glocus26.planque.domain

data class Mission(val id: String, val kind: Kind, val challenge: Challenge, val point: GeoPoint) {

    enum class Kind {
        /** Seuls les fugitifs la voient. */
        QUIET,

        /** Le premier camp qui la réussit la gagne, et l'autre l'apprend. */
        PUBLIC,

        /** Chaque camp peut la réussir une fois. */
        RELAY,

        /** Coffre-fort, un par partie : le premier camp qui l'ouvre gagne gros. */
        VAULT,

        /** Pour les chasseurs. */
        PATROL,

        /** Préparée par l'hôte, qui ne peut pas la jouer. Même enjeu que [VAULT]. */
        SPECIAL,
    }

    enum class Challenge {
        SYNC, SEQUENCE, SIGNAL, DEFUSE, SAFE, ALIBI, CHECKPOINT, QUESTION,

        // Inconnues du serveur : voir [variantFor].
        NITRO, DYNAMO, TRACE, PULSE, CIRCUIT,
    }
}

/** Question dont la réponse se lit sur place. Seul le serveur garde [answer], et il la compare. */
data class SpecialMission(val point: GeoPoint, val question: String, val answer: String) {
    companion object {
        const val MAX_QUESTION = 120
        const val MAX_ANSWER = 30
        private const val MIN_QUESTION = 3

        /** null si la question est trop courte ou la réponse vide. */
        fun of(point: GeoPoint, question: String, answer: String): SpecialMission? {
            val asked = question.trim().replace(Regex("\\s+"), " ")
            val expected = answer.trim()
            // Le serveur ne compare que les lettres et les chiffres.
            val readable = expected.any { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
            val valid = asked.length in MIN_QUESTION..MAX_QUESTION && readable && expected.length <= MAX_ANSWER
            return if (valid) SpecialMission(point, asked, expected) else null
        }
    }
}

enum class MissionReward {
    /** Prochaine révélation deux fois moins précise, pour le joueur. */
    WIDE_CIRCLE,

    /** La même chose pour tout le camp. */
    TEAM_WIDE_CIRCLE,

    /** Les fugitifs apparaissent aussitôt dans des cercles. */
    SCAN,
    RADAR,
    COMPASS,

    /** Les fausses zones d'extraction sont toutes écartées. */
    EXIT,

    /** Tous les fugitifs sont repérés pendant un moment. */
    SPOT,
}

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
    }

    enum class Challenge { SYNC, SEQUENCE, SIGNAL, DEFUSE, SAFE }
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

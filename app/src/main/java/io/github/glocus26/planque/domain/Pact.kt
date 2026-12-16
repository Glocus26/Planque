package io.github.glocus26.planque.domain

/** Offre du QG à un fugitif, une fois par partie. Le serveur applique les deux côtés si le joueur accepte. */
data class Pact(
    val gain: Gain,
    val cost: Cost,
    /** L'offre tombe ensuite. */
    val until: Long,
) {
    enum class Gain {
        /** Aucune capture possible. */
        IMMUNITY,

        /** Invisible aux pouvoirs adverses. */
        GHOST,
        RECHARGE,

        /** Protège tous les fugitifs des pouvoirs adverses. */
        TRUCE,

        /** Les chasseurs apparaissent un moment. */
        SPOT,

        /** Écarte les fausses zones d'extraction. */
        EXIT,
        TALKIE,

        /** Un plus grand cercle à la prochaine révélation. */
        BLUR,
    }

    enum class Cost {
        /** Repéré à intervalles réguliers. */
        TRACER,

        /** Le prochain contact dure plus longtemps. */
        SLOW,

        /** Un cercle suit le joueur. */
        CAP,

        /** Chaque pouvoir utilisé le repère. */
        SNITCH,
        MUTE,

        /** Deux révélations plus précises. */
        BRIBE,

        /** Une seule. */
        PRECISE,

        /** Un équipier est repéré. */
        TRAITOR,
    }
}

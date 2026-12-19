package io.github.glocus26.planque.domain

enum class ItemKind {
    /** Ouvre le vocal à tout le camp dès le ramassage. Les autres objets s'utilisent quand on veut. */
    TALKIE,

    /** Montre à tout le camp les adversaires proches. */
    RADAR,

    /** Donne la direction de l'adversaire le plus proche. */
    COMPASS,

    /** Pour un fugitif : sa prochaine révélation tombe à côté. */
    JAMMER,

    /** Pour les chasseurs : des cercles deux fois plus petits à la prochaine révélation. */
    BEACON,

    /** Pour les chasseurs : dit si un fugitif se trouve dans un secteur choisi sur la carte. */
    CAMERA,

    /** Pour les chasseurs : montre un fugitif au hasard pendant un moment. */
    WANTED,

    /** En Rôle caché : montre à tous les joueurs qui se trouve autour d'un endroit, et leur camp. */
    FLARE,

    /** En Rôle caché : un rendez-vous que seuls les alliés voient. */
    RALLY,
    ;

    /** S'utilise sur un endroit choisi sur la carte. */
    val isAimed: Boolean get() = this == CAMERA || this == FLARE || this == RALLY
}

data class Item(val id: String, val kind: ItemKind, val point: GeoPoint)

/** Ce que le joueur sait des objets. Un ramassage par l'autre camp n'y apparaît pas. */
data class TeamItems(
    val voiceUnlocked: Boolean,
    val onMap: List<Item>,
    /** Ceux que le joueur porte et peut utiliser. */
    val owned: List<Item>,
    /** Celles que son camp peut encore réussir. */
    val missions: List<Mission> = emptyList(),
    val zones: List<ExtractionZone> = emptyList(),
    val encounters: List<Encounter> = emptyList(),
    val power: Power? = null,
    val sensors: List<Sensor> = emptyList(),
    val tracking: Tracking? = null,
    val traps: List<Trap> = emptyList(),
    /** L'autre camp brouille l'écran jusque-là. */
    val hackedUntil: Long? = null,
    /** Question de la mission spéciale. */
    val question: String? = null,
    /** Heure à laquelle le QG proposera un pacte à ce joueur. */
    val pactAt: Long? = null,
)

enum class ItemError {
    /** Le serveur n'a pas répondu. */
    NETWORK,
    NO_POSITION,
    NO_REVEAL_LEFT,

    /** Le même effet attend déjà la prochaine révélation. */
    ALREADY_ACTIVE,
    UNAVAILABLE,

    /** La capacité se recharge, ou l'ultime a déjà servi. */
    NOT_READY,
    POWER_UNAVAILABLE,

    /** Rien à faire exploser. */
    NO_TRAP,

    /** Le chasseur doit d'abord s'éloigner d'une explosion. */
    RETREAT,

    /** Le contact est rompu, ou trop de codes faux. */
    NO_CONTACT,
    WRONG_CODE,

    /** Une recherche de contact vient d'avoir lieu. */
    RADIO_BUSY,

    /** À la question de la mission spéciale. */
    WRONG_ANSWER,
    PACT_EXPIRED,
}

data class ItemAnswer(
    /** null si le serveur n'a pas répondu. */
    val items: TeamItems?,
    val picked: ItemKind? = null,
    /** L'autre camp était passé avant. */
    val gone: ItemKind? = null,
    val reward: MissionReward? = null,
    /** La mission a aussi écarté une fausse zone d'extraction. */
    val clue: Boolean = false,
    val pact: Pact? = null,
    val error: ItemError? = null,
)

interface ItemRepository {
    suspend fun load(): ItemAnswer
    suspend fun pick(itemId: String, position: GeoPoint): ItemAnswer

    /**
     * [probeId] identifie les réponses des adversaires. [position] : d'où part la recherche, ou l'endroit
     * choisi sur la carte.
     */
    suspend fun use(itemId: String, probeId: String, position: GeoPoint?): ItemAnswer

    suspend fun finishMission(missionId: String, position: GeoPoint): ItemAnswer

    /** Pour la mission spéciale. */
    suspend fun answerMission(missionId: String, answer: String, position: GeoPoint): ItemAnswer

    /** Pour une mission dont l'échec a une suite. */
    suspend fun failMission(missionId: String): ItemAnswer

    /** Découvre l'offre du QG, une fois l'heure venue. */
    suspend fun openPact(): ItemAnswer
    suspend fun answerPact(accept: Boolean): ItemAnswer

    /** En Rôle caché, cherche qui est à portée de main. [probeId] est choisi par le téléphone. */
    suspend fun startContact(probeId: String, position: GeoPoint): ItemAnswer
    suspend fun capture(code: CaptureCode): ItemAnswer

    /** Le serveur compare les camps et ouvre les contacts. Faux s'il n'a pas répondu. */
    suspend fun signalPresence(position: GeoPoint): Boolean

    /** Signale au serveur que le joueur est dans une zone d'extraction, pour la tenir ou la contester. */
    suspend fun holdZone(zoneId: String, position: GeoPoint): ItemAnswer

    /** Répond à une recherche adverse. Le serveur brouille [position] avant d'en dire quoi que ce soit. */
    suspend fun answerProbe(probeId: String, position: GeoPoint)

    /** [bearing] : seulement pour un pouvoir qui vise une direction. */
    suspend fun usePower(ultimate: Boolean, probeId: String, position: GeoPoint, bearing: Int?): ItemAnswer

    /** Pendant un [Tracking]. null si le serveur n'a pas répondu. */
    suspend fun reportPosition(position: GeoPoint, trail: List<PastPosition>): PositionAnswer?
}

/** Endroits de la zone où l'on peut aller à pied. */
fun interface ItemPlaces {

    /** Jusqu'à [count] endroits, espacés les uns des autres. Moins si la carte manque ou a peu de rues. */
    suspend fun find(zone: Zone, count: Int): List<GeoPoint>
}

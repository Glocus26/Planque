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
    val error: ItemError? = null,
)

interface ItemRepository {
    suspend fun load(): ItemAnswer
    suspend fun pick(itemId: String, position: GeoPoint): ItemAnswer

    /**
     * [probeId] identifie les réponses des adversaires. [position] : d'où part la recherche, ou l'endroit
     * que regarde une caméra.
     */
    suspend fun use(itemId: String, probeId: String, position: GeoPoint?): ItemAnswer

    suspend fun finishMission(missionId: String, position: GeoPoint): ItemAnswer

    /** Pour un chasseur : cherche un fugitif à portée de main. [probeId] est choisi par le téléphone. */
    suspend fun startContact(probeId: String, position: GeoPoint): ItemAnswer
    suspend fun capture(code: CaptureCode): ItemAnswer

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

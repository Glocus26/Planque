# Planque

Jeu de chasse à l'homme GPS entre amis, pour Android. Gratuit et libre.

## État

En développement. La version 0.22 permet de créer une partie, de la rejoindre par code, QR code ou NFC,
et de la préparer ensemble dans un salon en temps réel : rôles, réglages et zone de jeu dessinée sur
la carte, qui se télécharge pour fonctionner hors ligne. Une fois la partie lancée, chaque camp voit
ses équipiers en direct, et les fugitifs sont révélés à intervalles réguliers par un cercle de 150 m.
Le vocal relie tous les joueurs jusqu'au départ des chasseurs, que l'hôte peut avancer, puis chaque camp séparément : on maintient un bouton
pour parler. Des objets posés dans les rues se ramassent en passant à côté : le talkie ouvre le vocal
à son camp, le radar et la boussole cherchent les adversaires, le brouilleur et la balise modifient la
prochaine révélation. Les missions sont des mini-jeux à réussir sur place pour avantager son camp :
sur l'écran, ou en penchant, secouant ou tournant le téléphone.

Dès qu'un chasseur est à moins de 40 m d'un fugitif, les deux téléphones vibrent : le fugitif n'a plus le droit
de courir, et le chasseur a 60 s pour obtenir son code, à la main ou par QR code. En Classique, les fugitifs gagnent en tenant la vraie zone d'extraction parmi trois, les
chasseurs en capturant tout le monde ou au bout du temps. En Infecté, chaque capturé devient chasseur. En Rôle
caché, les camps sont secrets : une radio de proximité dit si le joueur d'à côté est un allié.
Deux téléphones avec NFC se capturent aussi dos à dos. À la fin, chacun peut revoir son trajet et ceux de
son camp, gardés sur son seul téléphone jusqu'à la partie suivante.

Au premier lancement, Planque demande la localisation précise, la batterie sans restriction et le droit
d'installer ses mises à jour, tous obligatoires, puis le micro et la caméra, facultatifs. Sans localisation allumée, on ne peut ni
créer, ni rejoindre, ni jouer.

La carte se remplit peu à peu : les objets au départ des chasseurs, les missions après un sixième de la
chasse, trois zones d'extraction fermées après un tiers. Elles ouvrent à la moitié, et aux trois quarts il
ne reste que la vraie.

Chaque joueur choisit un agent au salon, ou s'en remet au hasard : Fantom (détection), Eliott
(surveillance), Éclaireur (reconnaissance), Lapin (diversion),
Artificier (pièges) ou Prank (leurres). Chacun a une capacité qui se recharge
et un ultime par partie, différents pour un fugitif et pour un chasseur.

Une fois par partie, le QG propose un pacte secret à un fugitif : un avantage contre une contrepartie. L'hôte
peut aussi préparer une mission spéciale, un lieu et une question dont la réponse se lit sur place.

N'importe quel joueur peut mettre la partie en pause pour tous, en cas de problème : le temps s'arrête et tout
reprend où on en était. Les règles et les consignes de sécurité sont dans l'app. Planque+ ajoute trois
agents, les avatars, un cadre irisé au salon et une carte de membre. Son paiement est un jeu : Ddc Pay
débite un solde offert, jamais d'argent réel.

Dans ses réglages, l'hôte peut activer une pub, éteinte par défaut : une courte vidéo, contenue dans l'app, passe sur
les téléphones avant le lancement, sauf ceux des membres Planque+. La toucher propose de télécharger l'app qu'elle présente.

## Compiler

Il faut un JDK 21 et le SDK Android (plateforme 37).

```
./gradlew :app:assembleDebug
./gradlew testDebugUnitTest lintDebug
```

L'APK se trouve dans `app/build/outputs/apk/debug/`. Android 8 minimum ; l'effet Liquid Glass
demande Android 13, les versions plus anciennes affichent des surfaces opaques.

### Publier une version

1. Une seule fois : `scripts/creer-cle.ps1` crée la clé de signature. Elle reste hors du dépôt, et sa perte
   empêche toute mise à jour.
2. `scripts/publier.ps1` construit l'APK signé et le publie sur GitHub.

L'app publiée cherche elle-même la dernière version, vérifie son empreinte et propose de l'installer. Il faut
pour cela que le dépôt soit public.

## Serveur

L'app utilise un projet [Supabase](https://supabase.com) (l'offre gratuite suffit) :

1. Activer les connexions anonymes (Authentication) et désactiver l'accès public aux canaux (Realtime).
2. Exécuter les fichiers de `supabase/migrations` dans l'ordre, dans l'éditeur SQL.
3. Ajouter l'adresse et la clé publique du projet à `local.properties` :

```
supabase.url=https://xxxx.supabase.co
supabase.publishableKey=sb_publishable_xxxx
```

Sans ces deux lignes, l'app se compile mais ne peut ni créer ni rejoindre une partie. La clé secrète
ne doit jamais s'y trouver. Les règles du serveur se testent sans compte Supabase :

```
cd supabase/tests && npm ci && npm test
```

### Vocal

Le vocal passe par [LiveKit](https://livekit.io) (LiveKit Cloud ou un serveur LiveKit à soi). Sans
lui, le reste du jeu fonctionne et l'app dit que le vocal est indisponible.

1. Dans Supabase, ajouter trois secrets aux fonctions Edge : `LIVEKIT_URL` (`wss://…`),
   `LIVEKIT_API_KEY` et `LIVEKIT_API_SECRET`. Ils ne vont nulle part ailleurs.
2. Déployer `supabase/functions/voice/index.ts` sous le nom `voice`, en gardant la vérification du JWT.

Chaque joueur connecté consomme des minutes LiveKit, même en silence. Il peut couper le vocal.

## Organisation

- `app` : l'application (Kotlin, vues XML, MVVM, Hilt). Le paquet `domain` ne dépend pas d'Android.
- `supabase` : les tables, les fonctions SQL et la fonction Edge du vocal, avec leurs tests.
- `glass` : le moteur Liquid Glass (Java et AGSL).

## Carte

Données © les contributeurs d'[OpenStreetMap](https://www.openstreetmap.org/copyright), tuiles
[OpenMapTiles](https://www.openmaptiles.org) servies par [OpenFreeMap](https://openfreemap.org),
affichage par [MapLibre Native](https://maplibre.org). Le style est dans `app/src/main/assets/map`.

## Licence

[GPL-3.0](LICENSE). Le module `glass` contient du code adapté de
[AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) de Kyant0 (Apache 2.0) : voir
[glass/NOTICE](glass/NOTICE). Les polices Space Grotesk et Inter sont sous SIL Open Font License 1.1.

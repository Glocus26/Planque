# Planque

App Android de chasse à l'homme GPS. Kotlin, vues XML, MVVM, Hilt ; module `glass` en Java.

- Vérifier : `./gradlew testDebugUnitTest lintDebug :app:assembleDebug`
- Serveur : `cd supabase/tests && npm ci && npm test`. Une migration déjà exécutée ne se modifie plus : en ajouter une nouvelle.
- L'app ne lit jamais les tables : elle appelle des fonctions SQL qui vérifient l'appelant. Clé publique seulement, dans `local.properties`.
- L'app s'appelle `com.ddc.traque` pour Android (`applicationId`), le code reste dans `io.github.glocus26.planque`. Ne plus changer l'`applicationId` : les mises à jour et les comptes seraient perdus.
- Textes en français, tous dans `app/src/main/res/values/strings.xml`.
- Code et noms en anglais, commentaires en français et seulement s'ils expliquent un pourquoi.
- `domain` : Kotlin pur, sans import Android. Les ViewModel exposent un `StateFlow` et se testent avec de faux dépôts.
- Pas de faux contenu : une fonction absente n'a pas de bouton, ou l'app dit clairement qu'elle manque.
- Écran de partie : la carte d'abord. `GameHud` montre le temps en haut et une rangée d'icônes en bas ; une phrase passe quelques secondes dans la bulle (`explain`), elle ne reste pas. Seul ce qui demande une décision ouvre une carte.
- Fenêtres : toujours `showCard`, avec une icône, une phrase, et les chiffres en pastilles (`…_facts`, séparés par des barres).
- Verre partout : `GlassFrameLayout` pour un panneau, `GlassDrawable` (fonds `glass_*`) pour un bouton, une pastille ou un champ. Chaque verre prend la `GlassSource` la plus proche qui ne le contient pas. Les fenêtres (`Popup`) sont posées dans l'activité et non dans un `Dialog`, sinon leur verre ne verrait rien.
- Carte : les tuiles de la zone sont gardées par `TileStore` et passent avant le réseau (`StoredTiles`). Les crédits OpenStreetMap restent visibles sur chaque carte, sauf en partie (choix de l'utilisateur) : ils sont sur l'éditeur de zone, le replay et dans Licences.
- Partie en cours : `GameSession` (domaine, testé en temps virtuel) tourne dans `GameService`, écran éteint compris. Le serveur ne fixe que l'heure de départ, `Timeline` en déduit tout, à l'heure de `ServerClock`.
- La position exacte d'un fugitif ne sort que vers son camp. Les chasseurs ne reçoivent que le cercle brouillé par le serveur.
- Temps réel : toujours passer par `RealtimeConnection`, qui contourne un blocage de supabase-kt.
- Vocal : `VoiceChat` (domaine, testé) décide quand se connecter, `LiveKitVoiceLink` transporte. Le micro ne s'ouvre que bouton maintenu. Jusqu'au départ des chasseurs, tous partagent le salon `lobby:` ; ensuite un salon par camp. La fonction Edge `voice` signe l'accès au seul salon donné par `voice_access()`.
- Objets et missions : `GameItems` (domaine, testé) suit, ramasse et utilise, le serveur décide. Les mini-jeux (`MiniGames.kt`) sont purs et testés, les vues ne font que dessiner. Le téléphone de l'hôte propose des endroits lus dans les tuiles gardées (`StreetPlaces`). Un camp n'apprend jamais un ramassage de l'autre avant d'être sur place.
- Captures et extraction : le serveur décide de tout (contact, code, zone tenue, victoire). Au bout du temps, le gagnant se déduit du mode (`Lobby.result`). Un capturé du mode Classique est hors jeu (`Player.isOut`) et perd l'accès au canal de son camp. Le droit d'écoute n'est vérifié qu'à l'abonnement : le canal `team:<id>:<tour>:<rôle>` change à chaque changement de camp, capture ou départ (`Lobby.teamRound`).
- Salon : l'hôte passe d'abord par `PrepareFragment` (zone, règles, mission spéciale), puis `LobbyFragment` montre les deux camps. `Player.hasTeam` dit si un camp est décidé : `role` a toujours une valeur avant le lancement. `Lobby.obstacle` dit ce qui empêche de lancer.
- Tirage au sort : le serveur date le tirage (`drawn_at`), `TeamDraw` (domaine, testé) calcule chaque image à l'heure du serveur pour que tous les téléphones montrent la même.
- Autorisations : `DeviceAccess` dit ce qui est accordé, `AccessPanel` le demande. `canJoin` (localisation précise et allumée, installation) ouvre l'inscription, la création et l'entrée ; `canPlay` (localisation seule) bloque la partie en cours.
- Mises à jour : `Updates` (domaine, testé) lit la dernière version GitHub ; l'APK doit avoir une empreinte, et Android vérifie sa signature. Inactif en debug.
- Trajets : `TrackRecorder` note ce que le téléphone sait déjà, jamais envoyé, et seule la dernière partie est gardée.
- NFC : `PhoneCard` donne à l'autre téléphone le contenu du QR code, celui du salon ou d'une capture. Son identifiant et celui de `res/xml/phone_card.xml` doivent rester les mêmes.
- Pause : le serveur arrête tout (`private.is_out`), puis décale à la reprise `started_at` et chaque heure en cours. Une nouvelle colonne d'heure est à ajouter à `resume_game`. `launched_at` ne bouge pas. `skip_head_start` fait l'inverse : `paused_total` peut être négatif. Côté app, passer par `Timeline.gameTime`.
- Les sons sont éteints par défaut : ils trahiraient un fugitif.
- Étapes de la partie : `Timeline.stages` (app) et `private.stage_at` (serveur) donnent les mêmes heures ; changer l'un oblige à changer l'autre. Le serveur tait ce qui n'est pas encore apparu.
- Agents : le serveur (`use_power`, `report_position`) décide de tous les effets, l'app les demande et les dessine. Tant qu'un pouvoir concerne un joueur, `get_items` contient `track` et son téléphone envoie sa position à ce rythme, jamais autrement. Un joueur repéré n'apparaît en face que par un cercle brouillé de 40 m de rayon au moins. Une alarme ne dit rien à l'intrus.
- Écran éteint : tout doit marcher téléphone en poche. `enableLifecycleCallbacks = false` dans `SupabaseGameServer` est indispensable : sinon la session se fige dès que l'app quitte l'écran et les requêtes attendent.
- 4G et batterie : exigence forte. Pas d'animation ni d'envoi réseau en continu sans nécessité.
- Ne jamais versionner de secret (clés Supabase, LiveKit, keystore).
- Garder la notice Apache 2.0 du shader (`glass/NOTICE`).
- Ne rien reprendre du code ou des images d'un APK tiers.

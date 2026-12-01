# AGENTS.md — SoundLogger

Consignes pour tout agent (CLI ou autre) travaillant sur ce dépôt.

## Contexte
App Android qui mesure le bruit ambiant pendant toute la nuit (téléphone branché, écran verrouillé) et permet de consulter le lendemain la courbe de la nuit, les événements détectés, un historique multi-nuits et un export CSV. Motivation : Decibel X ne permet pas de consulter l'historique d'une nuit. Sources de vérité : `docs/SPECIFICATIONS.md` (spec v0.1) et `docs/CONTEXTE.md`.

## Invariants (ne jamais casser)
1. **Pas d'enregistrement du contenu audio** : seuls les niveaux (Leq par fenêtre, min/max) sont mesurés et stockés. Jamais de buffer PCM persisté.
2. **Foreground service type `microphone`** : la mesure doit survivre à l'écran verrouillé ; ne pas passer par `MediaRecorder.getMaxAmplitude()` (résolution trop grossière), toujours `AudioRecord` PCM.
3. **Détection d'événements, deux modes** (spec §3 / §4.1) :
   - seuil absolu fixe (ex. 55 dB) ;
   - seuil relatif différé (défaut) : +10 dB au-dessus de la **moyenne des niveaux entre t0+15 min et t0+30 min** (t0 = début de session). Tant que la référence n'est pas calculée, la détection est **suspendue** et signalée dans le rapport.
   - Paramètres communs : dépassement min 500 ms, retour au calme 10 s, fin d'événement sous seuil − 2 dB.
4. **Événement = heure de début, Leq moyen de l'événement, durée, dB max, écart au bruit moyen de la nuit.**
5. **Pas de comparaison superposée de plusieurs nuits** (retirée des specs) : l'historique est un résumé une ligne par nuit avec le nombre d'événements.
6. Tout est **local** (Room) + export CSV `night_YYYY-MM-DD.csv` (timestamp ISO-8601, dB) + rapport HTML autonome `night_YYYY-MM-DD.html` généré à l'arrêt (spec §4.2/§5). Pas de cloud par défaut, pas de télémétrie : l'export automatique (GitHub API Contents et/ou WebDAV Synology, `export/AutoExportWorker.kt`) est **opt-in, désactivé par défaut** ; aucune donnée ne quitte l'appareil sans configuration explicite dans les Réglages.
7. Historique conservé par défaut sans limite (~300 Ko/nuit max en CSV).

## Structure du dépôt
- `docs/` : CONTEXTE.md, SPECIFICATIONS.md, TEST_SMOKE.md — lire en premier.
- `app/src/main/java/com/polo/soundlogger/` :
  - `audio/SoundLevelMeter.kt` : AudioRecord 16 kHz/16 bits/mono, fenêtre 250 ms (réglable 100–1000 ms), pondération A appliquée en flux, RMS → dB + offset de calibration (`var`, appliqué en direct ; `floorDb` pour la mesure brute).
  - `audio/AWeightingFilter.kt` : pondération A IEC 61672 (filtres numériques, normalisée 0 dB à 1 kHz), pur JVM + tests.
  - `audio/AmbientMeasure.kt` : mesure du Leq brut sur N secondes pour la calibration automatique (`leqDb` pur JVM + test).
  - `detection/EventDetector.kt` : machine à états de détection, 2 modes (invariant 3), Leq/max de l'événement, écart à la moyenne de nuit, événements tronqués.
  - `service/RecordingService.kt` : service foreground microphone, notification permanente (compteur + niveau 1×/s), wake lock partiel, START_STICKY, clôture des nuits orphelines au redémarrage ; met à jour `RecordingServiceController` (StateFlows : isRecording, currentLevel, referenceDb, sessionStartMs) ; à l'arrêt, programme `AutoExportWorker` (rapport + export auto).
  - `service/NightScheduler.kt` : WorkManager auto start/stop + `StartNightWorker`/`StopNightWorker` + `BootReceiver` (reboot).
  - `data/` : Room DB v3 (Night avec `label`, Sample, Event, NightDao, AppDatabase — `fallbackToDestructiveMigration` en dev), `SettingsRepository` (SharedPreferences + StateFlow), `NightStats` (Leq, min/max, L10/L50/L90, heure la plus bruyante).
  - `export/CsvExporter.kt` : export CSV + intent de partage via FileProvider (déclaré : `res/xml/file_paths.xml` + manifest).
  - `export/HtmlReportGenerator.kt` : rapport HTML autonome à l'arrêt (stats, événements : heure/durée/Leq moyen/pic/écart, graphes PNG base64 embarqués, couleur par plage, un graphe par événement ± 60 s, partage FileProvider).
  - `export/ChartDownsampler.kt` : sous-échantillonnage 1 bucket/pixel pour les graphes PNG (pur JVM, testé).
  - `export/GithubUploader.kt` : API Contents GitHub (PUT, gestion SHA/422, PAT fine-grained).
  - `export/WebdavUploader.kt` : WebDAV Synology (MKCOL récursif + PUT, Basic auth).
  - `export/AutoExportWorker.kt` : CoroutineWorker unique par nuit (KEEP), régénère rapport HTML + CSV puis upload si activé (backoff exponentiel, reprise sur échec réseau) ; appelé par `RecordingService` à l'arrêt et pour les nuits orphelines.
  - `ui/` : Compose, 4 écrans (Nuit, Rapport, Historique, Réglages) + navigation (`SoundLoggerApp`), `NightChart` (courbe Canvas zoomable), `LiveLevel` (niveau ambiant en direct), `DetectionDialog` (paramétrage des événements), `HomeScreen` (chronomètre + horloge).
- Tests : `app/src/test/` — 18 tests JVM (`AWeightingFilterTest`, `EventDetectorTest`, `NightStatsTest`, `AmbientMeasureTest`, `ChartDownsamplerTest`) via `./gradlew testDebugUnitTest`.
- Stack : Kotlin, Compose, Room (KSP), WorkManager, OkHttp (uploads export auto), Gradle wrapper 8.7, AGP 8.5.2, Kotlin 1.9.24, minSdk 29, targetSdk 34. Build local : JDK 17+ (JDK 21 OK), `ANDROID_HOME` ou `local.properties` (`sdk.dir`, gitignoré).

## Conventions
- Kotlin, style officiel, MVVM.
- Toute modification de comportement doit d'abord mettre à jour `docs/SPECIFICATIONS.md` si elle change une spec, puis le code.
- Messages de commit : `docs:`, `build:`, `feat:`, `fix:` … en français ou anglais court.
- Après chaque étape : compiler (`./gradlew assembleDebug testDebugUnitTest`) et pousser. Release signé : `assembleRelease` avec keystore local hors dépôt (env `SOUNDLOGGER_KEYSTORE*`, voir README).

## Tests
- Tests unitaires en place (18) : nuits simulées → détection, timestamps, événements tronqués, Leq, pondération A vs table IEC 61672, sous-échantillonnage des graphes du rapport.
- Smoke test : procédure + résultats dans `docs/TEST_SMOKE.md` (émulateur 36 min écran verrouillé ; vérifs sur Fairphone 3 réel).
- Reste à faire sur device réel : ≥ 30 min en conditions réelles, test service tué → relance + discontinuité marquée, volume 30 nuits (mesuré ~7 Mo/nuit en Room, critère 6 corrigé en §8), rapport/export auto réel (test des deux cibles avec le bouton Réglages « Tester la connexion » puis « Générer / exporter la dernière nuit maintenant »).

## Critères d'acceptation (synthèse)
1. Session 8 h sans interruption, aucune donnée manquante non détectée.
2. Verrouiller l'écran n'interrompt pas la mesure.
3. Rapport du matin accessible en < 2 s.
4. Événement testé (ex. claquement de porte) détecté et horodaté à ±1 s.
5. CSV réimportable dans un tableur sans nettoyage.
6. 30 nuits < 5 Mo.

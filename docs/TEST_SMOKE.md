# Procédure de smoke test (ROADMAP étape 1 — acquisition de confiance)

Objectif : valider sur un **téléphone réel** (ou émulateur) qu'une session de nuit
écrit bien les samples en continu, écran verrouillé, avec notification permanente
et wake lock actif.

## Prérequis

- Téléphone en mode développeur, débogage USB actif, branché (chargeur).
- `adb` disponible. APK debug installé : `./gradlew assembleDebug` puis
  `adb install app/build/outputs/apk/debug/app-debug.apk`.
- Accorder les permissions runtime (le build debug est debuggable) :
  ```sh
  adb shell pm grant com.polo.soundlogger android.permission.RECORD_AUDIO
  adb shell pm grant com.polo.soundlogger android.permission.POST_NOTIFICATIONS
  ```

## Déroulement

1. Ouvrir l'app → écran « Nuit », appuyer sur **Démarrer la nuit**
   (ou, équivalent adb : `adb shell am start-foreground-service -n com.polo.soundlogger/.service.RecordingService`).
2. Vérifier la notification permanente :
   `adb shell dumpsys notification | grep -A3 soundlogger`
3. Verrouiller l'écran : `adb shell input keyevent KEYCODE_POWER`
   (ne pas toucher au téléphone, il reste branché).
4. Vérifier le service et le wake lock :
   ```sh
   adb shell dumpsys activity services | grep -i record
   adb shell dumpsys power | grep -i soundlogger
   ```
5. Laisser tourner **≥ 30 min**. Pendant la session, contrôler que les samples
   s'écrivent en continu (build debug, `run-as` autorisé) :
   ```sh
   adb shell run-as com.polo.soundlogger sqlite3 soundlogger.db \
     "SELECT COUNT(*), MIN(ts), MAX(ts) FROM Sample;"
   adb shell run-as com.polo.soundlogger sqlite3 soundlogger.db \
     "SELECT COUNT(*) FROM (SELECT ts, LAG(ts) OVER (ORDER BY ts) AS prev FROM Sample) WHERE ts - prev > 1000;"
   ```
   Le 2ᵉ query compte les discontinuités > 1 s : doit être 0 (critère d'acceptation 1).
6. Vérifier l'exemption Doze (optionnel, cf. réglage) :
   `adb shell dumpsys deviceidle | grep soundlogger`
7. Arrêter : `adb shell am stopservice -n com.polo.soundlogger/.service.RecordingService`
   ou bouton **Arrêter la nuit**, puis vérifier la nuit clôturée :
   `adb shell run-as com.polo.soundlogger sqlite3 soundlogger.db "SELECT id, startTime, endTime FROM Night;"`

## Critères de succès

- `COUNT(*)` ≈ durée_en_secondes × 1000 / 250 (fenêtre par défaut), aucune
  discontinuité > 1 s non marquée.
- Service toujours vivant après verrouillage de l'écran (critère 2).
- Notification permanente visible, wake lock `SoundLogger:night` held.
- Niveau courant cohérent (bruit ambiant typique d'une chambre : 25–45 dB(A)).

## Résultat constaté (27/11/2026, émulateur Android 16, émulation logicielle sans KVM)

- Session de **36 min** (20:47:52 → 21:23:48 UTC), écran verrouillé (`mWakefulness=Asleep`)
  pendant toute la session : **8063 échantillons écrits en continu** (~250 ms/échantillon),
  wake lock `PARTIAL_WAKE_LOCK 'SoundLogger:night'` held, notification foreground
  `ONGOING_EVENT|FOREGROUND_SERVICE` visible. Critère 2 validé.
- Quelques gaps > 1 s (max 6,7 s) constatés, imputables à la starvation CPU de
  l'émulation TCG (SystemUI en ANR) et non à l'app — à re-vérifier sur téléphone réel.
- Arrêt via le bouton : la nuit est clôturée avec ses stats (Leq, min/max, L10/L50/L90,
  heure la plus bruyante) et `eventCount`. 0 événement détecté (micro émulateur = silence,
  niveaux ~0 dB(A) ; la détection est couverte par les tests unitaires `EventDetectorTest`).
- Stockage mesuré : ~60 octets/échantillon en WAL Room → ~7 Mo par nuit de 8 h
  (115 200 points). Voir la note du critère 6 dans `docs/SPECIFICATIONS.md` §8.

## Vérifications sur Fairphone 3 réel (27/11/2026, Android 13, adb `A209Q5V10201`)

- Install debug OK, `pm grant` RECORD_AUDIO + POST_NOTIFICATIONS OK, app lancée sans crash.
- Écran Nuit : **niveau ambiant affiché en direct sans enregistrer** (« Niveau ambiant : 26.4 dB » à offset 120).
- Calibration appliquée en direct : offset 120 → 26,4 dB ; offset 133,5 → 40,1 dB (slider, sans relancer).
- **Calibration automatique** (réf sonomètre 38 dB, mesure 10 s) : Leq brut −74,4 dBFS →
  offset 112,4 dB appliqué → écran Nuit affiche « Niveau ambiant : **38.0 dB** » (coïncide
  avec le sonomètre Netatmo).
- Exemption optimisation batterie : « ignorée (OK) » dans Réglages.
- Reste à faire en conditions réelles de nuit : session ≥ 30 min téléphone branché, écran
  verrouillé, contrôle des discontinuités > 1 s (commande `run-as` ci-dessus).

## Vérifications PR #2 + PR #1 sur Fairphone 3 réel (01/12/2026, Android 13, adb `A209Q5V10201`)

Branches `fix/export-csv-crash` (PR #2) et `feat/rapport-export-auto` (PR #1), mergées
respectivement en `1af4e8a` et `1243da2`. Build `./gradlew assembleDebug testDebugUnitTest`
OK (13 puis 18 tests, 0 échec) avec JDK 21 (`org.gradle.java.home`, le JRE headless
système n'a pas `jlink`).

### PR #2 — crash export CSV (v0.1.0)
- **Cause réelle (logcat `AndroidRuntime:E` au tap) : PAS un OOM** —
  `java.lang.NoSuchMethodError: LocalDate.ofInstant(Instant, ZoneId)` dans
  `CsvExporter.create` (méthode API 34, FP3 = API 33). Le `catch (Exception)` ne
  couvrait pas cette `Error` → crash immédiat. Corrigé en `atZone().toLocalDate()`
  + `catch (Throwable)` (commit `3c9bf59`).
- Après fix, export sur la vraie nuit du 29/11 (8 h 52, **127 808 échantillons**) :
  **aucun crash**, processus vivant, `files/exports/night_2026-11-29.csv` =
  **4 984 548 octets (~5 Mo)**, 127 809 lignes, entête `timestamp,leq_db,min_db,max_db`,
  timestamps ISO-8601, décimales en `Locale.US` → **réimportable tel quel dans un
  tableur (critère 5)** ; fichier proposé dans la **feuille de partage**.
- Écran Historique fluide avec sparklines paginées (~500 pts/nuit), scroll OK, aucun crash.

### PR #1 — rapport HTML auto + export auto GitHub / WebDAV
- Fix compile/test : assertion erronée dans `ChartDownsamplerTest` (pic attendu 39.0,
  réel 40.0 = maxDb du dernier sample) ; `LocalDate.ofInstant` (API 34) remplacé dans
  `AutoExportWorker`/`HtmlReportGenerator`/`SettingsScreen` (même crash NoSuchMethodError
  sur API 33, confirmé par `WM-WorkerWrapper` à l'arrêt) ; `usesCleartextTraffic=true`
  ajouté (sinon `CLEARTEXT communication ... not permitted` bloque le WebDAV HTTP LAN).
- Arrêt d'un enregistrement de 1 min 22 s (985 échantillons) →
  **`files/reports/night_2026-12-01.html` (22 599 o) généré automatiquement** par
  `AutoExportWorker` (WorkManager, result SUCCESS). HTML autonome : 1 graphe PNG
  embarqué en base64, 0 script/lien externe ; rendu vérifié dans Chromium headless
  (stats Leq/min/max/L10/L50/L90, courbe, section événements).
- Écran Rapport : bouton **« Partager le rapport HTML »** → feuille de partage avec
  `night_2026-12-01.html`. OK.
- Export **GitHub** (dépôt privé `Polo0o/SoundLogger-data`, test connexion :
  « OK — dépôt accessible avec ce token ») → « Générer / exporter la dernière nuit
  maintenant » → `nights/2026-12-01/night_2026-12-01.html` (22 599 o) +
  `night_2026-12-01.csv` (12 862 o) présents via l'API Contents. OK.
  Note : PAT fine-grained non créable via l'API avec le token classique dispo
  (POST /user/personal-access-tokens → 404) ; test fait avec le PAT classique du
  compte, à remplacer par un fine-grained limité au dépôt (Contents read/write).
- Export **NAS Synology (WebDAV)** : aucun NAS joignable depuis ce réseau (scan
  10.153.39.0/24 ports 5000/5001/5005/5006 : rien) → test contre un serveur WebDAV
  local (python, port 5005) : test connexion OK (PUT `soundlogger_test.txt`),
  puis export → `MKCOL /SoundLogger/nights/2026-12-01` +
  `PUT night_2026-12-01.{html,csv}` (201). OK. À revalider sur un vrai DSM.
- Nuit réelle programmée 23 h → 7 h (auto start/stop) activée sur le FP3 pour
  valider le rapport auto du lendemain matin sans intervention.

## Note calibration (étape 1)

Placer le téléphone à côté d'un sonomètre de référence, lire les deux valeurs,
ajuster **Réglages → Calibration micro** pour les faire coïncider (spec §2.1).

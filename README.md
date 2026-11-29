# SoundLogger

**SoundLogger** est une app Android qui mesure le niveau de bruit ambiant pendant toute la nuit, détecte les événements sonores, et permet de consulter le lendemain un historique complet, exportable.

Motivation : les apps grand public (ex. Decibel X) ne permettent pas de consulter proprement l'historique d'une nuit complète. SoundLogger répond à ce besoin : courbe de la nuit, événements détectés, historique multi-nuits, export CSV.

## Documentation

- [AGENTS.md](AGENTS.md) — consignes pour tout agent travaillant sur le dépôt (invariants, structure, conventions)
- [ROADMAP.md](ROADMAP.md) — étapes 0–6 (toutes faites) et pistes restantes
- [docs/CONTEXTE.md](docs/CONTEXTE.md) — contexte et besoin
- [docs/SPECIFICATIONS.md](docs/SPECIFICATIONS.md) — spécifications fonctionnelles et techniques + critères d'acceptation (§8)
- [docs/TEST_SMOKE.md](docs/TEST_SMOKE.md) — procédure de smoke test adb + résultats constatés (émulateur + Fairphone 3)

## Fonctionnalités clés (implémentées)

- Mesure du niveau sonore **dB(A) calibré** (pondération A logicielle IEC 61672) toutes les 250 ms (réglable 100–1000 ms)
- **Niveau ambiant en direct sans enregistrer** (écran Nuit / Réglages) pour le réglage de calibration
- Calibration micro : offset réglable (60–150 dB, saisie exacte, appliqué en direct) + **calibration automatique** (niveau de référence externe → mesure Leq 10 s → offset calculé)
- Enregistrement toute la nuit via foreground service de type `microphone` (écran verrouillé OK), wake lock, notification avec **compteur de temps + niveau courant**, exemption Doze demandée
- Écran Nuit : chronomètre de session + heure actuelle pendant l'enregistrement
- Détection d'événements : seuil absolu, ou seuil relatif différé (+Δ dB au-dessus de la moyenne t0+15 → t0+30 min), avec hystérésis, événements tronqués marqués, persistés en Room
- Rapport du matin : courbe zoomable (Canvas Compose, couleur par plage, marqueurs d'événements), stats (Leq, min/max, L10/L50/L90, heure la plus bruyante), comparaison aux nuits précédentes
- Historique multi-nuits (sparkline, renommage, suppression) + **export CSV** par nuit (FileProvider + intent de partage)
- Sessions programmées (WorkManager auto start/stop) + relance après reboot (BOOT_COMPLETED)

## Stack

Kotlin, Jetpack Compose, MVVM, Room (KSP), AudioRecord (16 kHz / 16 bits / mono), WorkManager, Gradle wrapper 8.7, AGP 8.5.2, minSdk 29, targetSdk 34.

## Build

- Debug : `./gradlew assembleDebug` (APK non signé de dev dans `app/build/outputs/apk/debug/`).
- Tests unitaires : `./gradlew testDebugUnitTest`.
- Release signé : `./gradlew assembleRelease` avec un keystore local **non commité**, fourni
  par variables d'environnement :
  ```sh
  export SOUNDLOGGER_KEYSTORE=/chemin/soundlogger-release.jks \
         SOUNDLOGGER_KEYSTORE_PASSWORD=... SOUNDLOGGER_KEY_ALIAS=... SOUNDLOGGER_KEY_PASSWORD=...
  ./gradlew assembleRelease   # -> app/build/outputs/apk/release/app-release.apk
  ```

## Smoke test

Procédure complète (adb, téléphone réel ou émulateur) et résultats constatés :
[docs/TEST_SMOKE.md](docs/TEST_SMOKE.md).

## Statut

**v0.1.0 taguée** + améliorations post-tag (chronomètre, niveau ambiant en direct, calibration
automatique — voir `git log` et ROADMAP « Post-v0.1.0 »). Build debug + release OK, 13 tests
unitaires OK. Voir [ROADMAP.md](ROADMAP.md) et les critères d'acceptation dans
[docs/SPECIFICATIONS.md](docs/SPECIFICATIONS.md) §8.

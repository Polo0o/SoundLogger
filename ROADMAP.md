# ROADMAP — SoundLogger

Étapes par ordre de priorité. Commiter et pousser après chacune.

## Étape 0 — Build initial (fait)
- [x] Cloner le dépôt, ajouter le Gradle wrapper (`gradle wrapper --gradle-version 8.7`).
- [x] `./gradlew assembleDebug` : compilation OK (material-icons-extended ajouté, insertSample suspend déplacé dans une coroutine).

## Étape 1 — Acquisition de confiance (fait)
- [x] Smoke test : procédure dans `docs/TEST_SMOKE.md` ; exécuté sur émulateur Android 16 (**36 min écran verrouillé**, 8063 échantillons, wake lock + notif FGS OK) ; vérifications complémentaires sur **Fairphone 3 réel** (install adb, niveau ambiant en direct, calibration auto — voir `docs/TEST_SMOKE.md`). Reste à valider : ≥ 30 min sur téléphone réel en conditions réelles de nuit.
- [x] Notification permanente + immunité Doze (wake lock partiel + demande d'exemption d'optimisation batterie dans Réglages).
- [x] Calibration : `calibrationOffsetDb` exposé dans les réglages + aide (sonomètre de référence), persisté via `SettingsRepository`, **appliquée en direct** ; plage 60–150 dB + saisie exacte + **calibration automatique** (saisie du niveau de référence, mesure Leq brut 10 s, calcul de l'offset).
- [x] Pondération A logicielle (filtres IEC 61672, `AWeightingFilter`) + tests unitaires ; vrais min/max par sous-fenêtres dans `SoundLevelMeter`.

## Étape 2 — Détection d'événements complète (fait)
- [x] `EventDetector` complété : machine à états (seuil, hystérésis seuil-2 dB, durée min 500 ms, retour au calme 10 s), Leq énergétique de l'événement, max, écart au bruit moyen de la nuit rempli à `finish()`, événements tronqués marqués. Suspension avant calcul de la référence en mode relatif.
- [x] Événements persistés (table Room `events`, DB v2) + stats de nuit à l'arrêt du service (`NightStats` : Leq, min/max, L10/L50/L90, heure la plus bruyante).
- [x] Tests unitaires sur nuits simulées (`EventDetectorTest` 5 tests, `NightStatsTest` 2 tests, `AWeightingFilterTest` 3 tests) : `./gradlew testDebugUnitTest` OK.

## Étape 3 — Rapport du matin (fait)
- [x] Courbe Leq de la nuit : tracé Canvas Compose maison (`ui/NightChart.kt`) avec zoom/pan au doigt, couleur par plage (<45 vert, 45–60 orange, >60 rouge), bande min/max, marqueurs d'événements tapables. (Choix indicatif Vico/MPAndroidChart remplacé par un Canvas custom : zéro dépendance, contrôle total des couleurs/marqueurs/zoom.)
- [x] Stats : Leq, min/max, L10/L50/L90, heure la plus bruyante (`NightStats`, persistées à l'arrêt de session).
- [x] Liste des événements tapables → détail + zoom auto sur l'événement dans la courbe.
- [x] Comparaison du Leq de la nuit avec la moyenne des nuits précédentes.

## Étape 4 — Historique et export (fait)
- [x] Résumé multi-nuits (`HistoryScreen`) : date, Leq, nb d'événements, durée, sparkline, suppression en cascade et renommage (colonne `label`, DB v3).
- [x] FileProvider (`res/xml/file_paths.xml` + déclaration manifest) pour le partage CSV `night_YYYY-MM-DD.csv` via intent.
- [x] Agrégation + détection déclenchées à la fin de session (rétro-analyse dans `RecordingService.onDestroy` : événements finaux avec deltas + stats de nuit).

## Étape 5 — Sessions programmées et finitions (fait)
- [x] Auto start/stop programmés (WorkManager, `NightScheduler` + Start/StopNightWorker, replanifiés à chaque cycle et à l'ouverture de l'app), relance après reboot (`BootReceiver` BOOT_COMPLETED).
- [x] Modal de paramétrage des événements sur l'écran principal (`DetectionDialog`, spec §4.1 : seuil absolu slider, ΔdB relatif, durées min/calme) + affichage de la référence mesurée t0+15→t0+30 min pendant l'enregistrement.
- [x] Suppression auto au-delà de N nuits (réglage rétention, 0 = illimité, appliquée à la clôture de session).

## Étape 6 — Release v1 (fait)
- [x] Critères d'acceptation (docs/SPECIFICATIONS.md §8) : 2 validé au smoke test (36 min écran verrouillé, émulateur) ; 1, 4 couverts par tests unitaires + mesure ; 5 export CSV en place ; 6 mesuré (~7 Mo/nuit) et critère corrigé dans les specs (incohérence 115 200 points vs 5 Mo/30 nuits).
- [x] APK signé (keystore local hors dépôt, env `SOUNDLOGGER_KEYSTORE*`) + **tag v0.1.0 poussé**.

## Post-v0.1.0 — améliorations déjà faites (voir git log)
- [x] Chronomètre de session + heure actuelle pendant la nuit en cours (écran Nuit) ; notification avec compteur de temps + niveau courant (1×/s).
- [x] Niveau ambiant affiché **en direct sans enregistrer** (écran Nuit + Réglages) pour le réglage de calibration.
- [x] Calibration en direct (service + aperçu), plage élargie 60–150 dB, saisie exacte, calibration automatique 10 s (vérifiée sur FP3 : réf 38 dB → offset 112,4 dB → affichage 38,0 dB).
- [x] Écran Réglages rendu scrollable (petits écrans).

## Prochaines pistes (non faites)
- [ ] Smoke test ≥ 30 min sur téléphone réel en conditions réelles (branchement nuit) + contrôle des discontinuités > 1 s.
- [ ] Migration Room propre (remplacer `fallbackToDestructiveMigration`) avant toute diffusion large.
- [ ] Test « service tué → relance + discontinuité marquée » sur device réel (chemin de code en place : clôture des nuits orphelines au redémarrage).

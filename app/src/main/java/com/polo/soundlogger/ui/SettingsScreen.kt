package com.polo.soundlogger.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polo.soundlogger.data.AppDatabase
import com.polo.soundlogger.data.SettingsRepository
import com.polo.soundlogger.export.AutoExportWorker
import com.polo.soundlogger.export.GithubUploader
import com.polo.soundlogger.export.WebdavUploader
import com.polo.soundlogger.service.NightScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Paramètres (spec §4.4) : fréquence d'échantillonnage (100–1000 ms, défaut 250),
 * calibration du micro (offset 60–150 dB en direct + calibration automatique 10 s),
 * session programmée auto start/stop, rétention, exemption optimisation batterie,
 * rapport HTML auto + export opt-in GitHub/WebDAV (spec §4.2/§5).
 * TODO : thème clair (sombre par défaut).
 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val settings by SettingsRepository.get(context).settings.collectAsState()
    val repo = SettingsRepository.get(context)

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Réglages", fontSize = 22.sp)
        // Niveau ambiant en direct pour régler la calibration en la comparant à un sonomètre
        LiveLevelText()

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fréquence de mesure : ${settings.windowMs} ms")
                Text(
                    "Un point de niveau toutes les ${settings.windowMs} ms. " +
                        "250 ms par défaut (≈ 300 Ko/nuit de 8 h en CSV).",
                    fontSize = 12.sp
                )
                Slider(
                    value = settings.windowMs.toFloat(),
                    onValueChange = { repo.update { copy(windowMs = it.toInt().coerceIn(100, 1000).let { v -> if (v % 50 == 0) v else (v / 50) * 50 }) } },
                    valueRange = 100f..1000f,
                    steps = 17
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(String.format(Locale.US, "Calibration micro : %.1f dB", settings.calibrationOffsetDb))
                Text(
                    "Offset appliqué aux mesures (dB SPL approximatif). Aide : placez le téléphone " +
                        "à côté d'un sonomètre de référence, puis ajustez ce réglage pour que le niveau " +
                        "ambiant affiché en direct ci-dessus coïncide avec le sonomètre.",
                    fontSize = 12.sp
                )
                Slider(
                    value = settings.calibrationOffsetDb.toFloat(),
                    onValueChange = {
                        repo.update {
                            copy(calibrationOffsetDb = it.toDouble().let { v -> kotlin.math.round(v * 2) / 2 })
                        }
                    },
                    valueRange = 60f..150f,
                    steps = 179
                )
                // Saisie exacte de l'offset (calibration fine contre un sonomètre de référence)
                var calibText by remember(settings.calibrationOffsetDb) {
                    mutableStateOf(String.format(Locale.US, "%.1f", settings.calibrationOffsetDb))
                }
                OutlinedTextField(
                    value = calibText,
                    onValueChange = { t ->
                        calibText = t
                        t.toDoubleOrNull()?.let { v ->
                            if (v in 60.0..150.0) repo.update { copy(calibrationOffsetDb = v) }
                        }
                    },
                    label = { Text("Offset exact (60–150 dB)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Calibration automatique : on entre le niveau ambiant lu sur une source
                // externe (sonomètre), l'app mesure le Leq brut pendant 10 s et calcule
                // l'offset à appliquer (spec §2.1).
                var refText by remember { mutableStateOf("38") }
                var calibrating by remember { mutableStateOf(false) }
                var calibMsg by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()
                OutlinedTextField(
                    value = refText,
                    onValueChange = { refText = it },
                    label = { Text("Niveau ambiant lu sur le sonomètre (dB)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !calibrating,
                    onClick = {
                        val ref = refText.toDoubleOrNull()
                        if (ref == null) {
                            calibMsg = "Entrez un niveau de référence valide (ex. 38)."
                            return@Button
                        }
                        scope.launch {
                            calibrating = true
                            calibMsg = "Mesure du bruit ambiant sur 10 s…"
                            val raw = com.polo.soundlogger.audio.AmbientMeasure.measureRawLeqDb(context, 10_000)
                            calibrating = false
                            if (raw == null) {
                                calibMsg = "Mesure impossible (permission micro manquante ?)."
                            } else {
                                val offset = (ref - raw).coerceIn(60.0, 150.0)
                                repo.update { copy(calibrationOffsetDb = offset) }
                                calibMsg = String.format(
                                    Locale.US,
                                    "Leq brut mesuré : %.1f dBFS → offset appliqué : %.1f dB",
                                    raw, offset
                                )
                            }
                        }
                    }
                ) {
                    Text(if (calibrating) "Mesure en cours (10 s)…" else "Calibrer automatiquement (10 s)")
                }
                calibMsg?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, fontSize = 12.sp)
                }
            }
        }

        // Immunité Doze (spec §2.3) : le wake lock partiel est déjà pris par le service ;
        // demander en plus l'exemption d'optimisation batterie évite que le système
        // ne tue le service en mode Doze (téléphone branché la nuit).
        val pm = context.getSystemService(PowerManager::class.java)
        val exempt = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Optimisation batterie : ${if (exempt) "ignorée (OK)" else "active — risque en mode Doze"}")
                if (!exempt) {
                    OutlinedButton(onClick = {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }) {
                        Text("Autoriser SoundLogger à ignorer l'optimisation batterie")
                    }
                }
            }
        }

        // Session programmée (spec §4.4, étape 5) : auto start/stop via WorkManager.
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(
                        checked = settings.autoStartEnabled,
                        onCheckedChange = {
                            repo.update { copy(autoStartEnabled = it) }
                            NightScheduler.scheduleNext(context)
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Session programmée (auto start/stop)")
                }
                if (settings.autoStartEnabled) {
                    Text("Début : ${settings.autoStartMinutes / 60} h ${"%02d".format(settings.autoStartMinutes % 60)}")
                    Slider(
                        value = (settings.autoStartMinutes / 60).toFloat(),
                        onValueChange = {
                            repo.update { copy(autoStartMinutes = (it.toInt() * 60).coerceIn(0, 23 * 60 + 59)) }
                            NightScheduler.scheduleNext(context)
                        },
                        valueRange = 0f..23f, steps = 22
                    )
                    Text("Fin : ${settings.autoStopMinutes / 60} h ${"%02d".format(settings.autoStopMinutes % 60)}")
                    Slider(
                        value = (settings.autoStopMinutes / 60).toFloat(),
                        onValueChange = {
                            repo.update { copy(autoStopMinutes = (it.toInt() * 60).coerceIn(0, 23 * 60 + 59)) }
                            NightScheduler.scheduleNext(context)
                        },
                        valueRange = 0f..23f, steps = 22
                    )
                }
            }
        }

        // Rétention (spec §5) : 0 = illimité (défaut)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (settings.retentionNights == 0) "Rétention : illimitée" else "Rétention : ${settings.retentionNights} nuits max")
                Slider(
                    value = settings.retentionNights.toFloat(),
                    onValueChange = { repo.update { copy(retentionNights = it.toInt()) } },
                    valueRange = 0f..90f, steps = 89
                )
            }
        }

        // Rapport HTML automatique + export auto opt-in GitHub / WebDAV (spec §4.2/§5).
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Rapport et export automatiques", fontSize = 16.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(
                        checked = settings.reportEnabled,
                        onCheckedChange = { repo.update { copy(reportEnabled = it) } }
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Générer le rapport HTML à l'arrêt de l'enregistrement")
                        Text(
                            "Rapport autonome (graphes embarqués) : stats, événements " +
                                "(heure, durée, Leq moyen, pic, écart, graphe par événement).",
                            fontSize = 12.sp
                        )
                    }
                }

                Text("Export GitHub (rapport + CSV de chaque nuit)", fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(
                        checked = settings.githubEnabled,
                        onCheckedChange = { repo.update { copy(githubEnabled = it) } }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Pousser vers un dépôt GitHub (opt-in)")
                }
                if (settings.githubEnabled) {
                    OutlinedTextField(
                        value = settings.githubOwner,
                        onValueChange = { repo.update { copy(githubOwner = it) } },
                        label = { Text("Propriétaire (ex. Polo0o)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.githubRepo,
                        onValueChange = { repo.update { copy(githubRepo = it) } },
                        label = { Text("Dépôt (privé recommandé)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.githubBranch,
                        onValueChange = { repo.update { copy(githubBranch = it) } },
                        label = { Text("Branche (ex. main)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.githubToken,
                        onValueChange = { repo.update { copy(githubToken = it) } },
                        label = { Text("Personal Access Token (fine-grained, Contents read/write)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Token stocké uniquement sur cet appareil. Créez un PAT fine-grained " +
                            "limité à ce seul dépôt (droits Contents read/write).",
                        fontSize = 12.sp
                    )
                    var ghMsg by remember { mutableStateOf<String?>(null) }
                    val ghScope = rememberCoroutineScope()
                    OutlinedButton(onClick = {
                        ghScope.launch {
                            ghMsg = "Test en cours…"
                            val cfg = GithubUploader.Config(
                                settings.githubOwner.trim(), settings.githubRepo.trim(),
                                settings.githubBranch.trim(), settings.githubToken
                            )
                            ghMsg = withContext(Dispatchers.IO) {
                                runCatching { GithubUploader.test(cfg) }
                                    .getOrElse { "Erreur : ${it.message}" }
                            }
                        }
                    }) { Text("Tester la connexion GitHub") }
                    ghMsg?.let { Text(it, fontSize = 12.sp) }
                }

                Text("Export NAS Synology (WebDAV)", fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(
                        checked = settings.webdavEnabled,
                        onCheckedChange = { repo.update { copy(webdavEnabled = it) } }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Pousser vers le NAS (opt-in)")
                }
                if (settings.webdavEnabled) {
                    OutlinedTextField(
                        value = settings.webdavUrl,
                        onValueChange = { repo.update { copy(webdavUrl = it) } },
                        label = { Text("URL WebDAV (ex. http://192.168.1.10:5005/SoundLogger)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.webdavUser,
                        onValueChange = { repo.update { copy(webdavUser = it) } },
                        label = { Text("Utilisateur") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.webdavPassword,
                        onValueChange = { repo.update { copy(webdavPassword = it) } },
                        label = { Text("Mot de passe") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Activez le paquet « WebDAV Server » du DSM. http sur le réseau local " +
                            "ou https avec un certificat valide (un certificat auto-signé sera refusé).",
                        fontSize = 12.sp
                    )
                    var wdMsg by remember { mutableStateOf<String?>(null) }
                    val wdScope = rememberCoroutineScope()
                    OutlinedButton(onClick = {
                        wdScope.launch {
                            wdMsg = "Test en cours…"
                            val cfg = WebdavUploader.Config(
                                settings.webdavUrl.trim(), settings.webdavUser, settings.webdavPassword
                            )
                            wdMsg = withContext(Dispatchers.IO) {
                                runCatching { WebdavUploader.test(cfg) }
                                    .getOrElse { "Erreur : ${it.message}" }
                            }
                        }
                    }) { Text("Tester la connexion WebDAV") }
                    wdMsg?.let { Text(it, fontSize = 12.sp) }
                }

                // Export immédiat de la dernière nuit clôturée (test de bout en bout)
                var exportMsg by remember { mutableStateOf<String?>(null) }
                val exportScope = rememberCoroutineScope()
                OutlinedButton(onClick = {
                    exportScope.launch {
                        val last = withContext(Dispatchers.IO) {
                            AppDatabase.get(context).nightDao().allNights()
                                .firstOrNull { it.endTime != null }
                        }
                        if (last == null) {
                            exportMsg = "Aucune nuit clôturée à générer/exporter."
                        } else {
                            AutoExportWorker.enqueue(context, last.id)
                            val date = LocalDate.ofInstant(
                                Instant.ofEpochMilli(last.startTime), ZoneId.systemDefault()
                            )
                            exportMsg = "Tâche lancée pour la nuit du $date (rapport, puis export si activé)."
                        }
                    }
                }) { Text("Générer / exporter la dernière nuit maintenant") }
                exportMsg?.let { Text(it, fontSize = 12.sp) }
            }
        }
    }
}

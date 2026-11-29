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
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polo.soundlogger.data.SettingsRepository
import com.polo.soundlogger.service.NightScheduler
import java.util.Locale

/**
 * Paramètres (spec §4.4) : fréquence d'échantillonnage (100–1000 ms, défaut 250),
 * calibration du micro (offset 60–150 dB en direct + calibration automatique 10 s),
 * session programmée auto start/stop, rétention, exemption optimisation batterie.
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
    }
}

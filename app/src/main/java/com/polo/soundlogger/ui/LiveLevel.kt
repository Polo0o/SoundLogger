package com.polo.soundlogger.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.polo.soundlogger.audio.SoundLevelMeter
import com.polo.soundlogger.data.SettingsRepository
import com.polo.soundlogger.service.RecordingServiceController
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Niveau sonore ambiant affiché **en direct, sans lancer d'enregistrement**
 * (spec §4.4 : permet de régler la calibration en comparant à un sonomètre).
 *
 * Lance un [SoundLevelMeter] de prévisualisation tant que l'écran est composé,
 * que la permission micro est accordée et qu'aucune session n'est en cours
 * (le service a alors son propre meter). La calibration appliquée est celle des
 * réglages, mise à jour en direct quand le slider change.
 */
@Composable
fun LiveLevelText(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = SettingsRepository.get(context)
    val settings by repo.settings.collectAsState()
    val recording by RecordingServiceController.isRecording.collectAsState()
    var db by remember { mutableStateOf<Double?>(null) }
    val scope = rememberCoroutineScope()

    DisposableEffect(recording) {
        if (recording || !hasAllPermissions(context)) {
            onDispose { }
        } else {
            val meter = SoundLevelMeter(
                windowMs = settings.windowMs,
                calibrationOffsetDb = settings.calibrationOffsetDb
            )
            meter.onLevel = { level -> db = level.leqDb }
            // calibration en direct : le slider de réglage agit immédiatement
            val job = scope.launch {
                repo.settings.collect { s -> meter.calibrationOffsetDb = s.calibrationOffsetDb }
            }
            runCatching { meter.start() }
            onDispose {
                job.cancel()
                runCatching { meter.stop() }
            }
        }
    }

    if (recording) return
    if (!hasAllPermissions(context)) {
        Text("Niveau ambiant : accordez la permission micro pour voir le niveau en direct.",
            modifier = modifier, fontSize = 12.sp)
        return
    }
    Text(
        text = if (db != null)
            "Niveau ambiant : " + String.format(Locale.US, "%.1f", db!!) + " dB"
        else "Niveau ambiant : mesure…",
        modifier = modifier, fontSize = 16.sp
    )
}

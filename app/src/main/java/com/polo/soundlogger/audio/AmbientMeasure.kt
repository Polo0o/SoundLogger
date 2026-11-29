package com.polo.soundlogger.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.log10

/**
 * Mesure du niveau ambiant pour la **calibration automatique** (spec §2.1) :
 * Leq brut (pondéré A, sans offset de calibration) moyenné sur une durée donnée,
 * puis `offset = niveau_référence − Leq_brut`.
 */
object AmbientMeasure {

    /** Leq (moyenne énergétique) d'une liste de niveaux en dB. Pur JVM, testable. */
    fun leqDb(levelsDb: List<Double>): Double? {
        if (levelsDb.isEmpty()) return null
        var sumLin = 0.0
        for (db in levelsDb) sumLin += Math.pow(10.0, db / 10.0)
        return 10.0 * log10(sumLin / levelsDb.size)
    }

    /**
     * Mesure le Leq ambiant brut (dBFS pondéré A, sans offset, sans plancher) pendant
     * [durationMs]. Retourne null si la permission micro manque ou si aucune donnée.
     */
    suspend fun measureRawLeqDb(
        context: Context,
        durationMs: Long = 10_000,
        windowMs: Int = 250
    ): Double? = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) return@withContext null
        val meter = SoundLevelMeter(
            windowMs = windowMs,
            calibrationOffsetDb = 0.0, // brut : pas d'offset
            floorDb = -200.0           // pas de plancher : on veut le vrai dBFS
        )
        val levels = mutableListOf<Double>()
        val done = CompletableDeferred<Unit>()
        val t0 = System.currentTimeMillis()
        meter.onLevel = { level ->
            synchronized(levels) { levels.add(level.leqDb) }
            if (System.currentTimeMillis() - t0 >= durationMs) done.complete(Unit)
        }
        runCatching { meter.start() }.onFailure { return@withContext null }
        done.await()
        meter.stop()
        val snapshot = synchronized(levels) { levels.toList() }
        leqDb(snapshot)
    }
}

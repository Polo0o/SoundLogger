package com.polo.soundlogger.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.polo.soundlogger.data.Night
import com.polo.soundlogger.data.Sample
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Export CSV par nuit (spec §5) : night_YYYY-MM-DD.csv,
 * timestamp ISO-8601 + dB, partageable via intent (mail, Drive...).
 * FileProvider déclaré dans le manifest + res/xml/file_paths.xml.
 *
 * Correctif crash v0.1.0 (export d'une vraie nuit sur FP3) : la nuit entière
 * (~115 000 lignes) était chargée d'un bloc puis écrite via un String géant
 * construit en mémoire sur le thread principal → OutOfMemoryError / échec
 * d'allocation de fenêtre curseur. L'export est désormais **paginé**
 * (samplesOfNightPage, l'appelant fournit les pages) et **écrit en flux**
 * (tampon 4 Ko, jamais tout le CSV en mémoire).
 */
object CsvExporter {

    private const val HEADER = "timestamp,leq_db,min_db,max_db"

    /** Fichier CSV cible (écrasé s'il existe) + écriture de l'entête. */
    fun create(context: Context, night: Night): File {
        // LocalDate.ofInstant exige l'API 34 ; minSdk 29 -> atZone().toLocalDate().
        val date = Instant.ofEpochMilli(night.startTime).atZone(ZoneId.systemDefault()).toLocalDate()
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, "night_" + date + ".csv")
        file.writeText(HEADER + System.lineSeparator())
        return file
    }

    /**
     * Ajoute une page de samples au fichier (append). Écriture en flux,
     * mémoire bornée : chaque page de 5 000 lignes ≈ 200 Ko, jamais la nuit
     * entière en mémoire.
     */
    fun append(context: Context, file: File, samples: List<Sample>) {
        if (samples.isEmpty()) return
        val zone = ZoneId.systemDefault()
        BufferedWriter(FileWriter(file, true)).use { w ->
            for (s in samples) {
                val ts = Instant.ofEpochMilli(s.ts).atZone(zone).toLocalDateTime()
                w.append(ts.toString()).append(',')
                    .append(fmt1(s.leq)).append(',')
                    .append(fmt1(s.minDb)).append(',')
                    .append(fmt1(s.maxDb)).append(System.lineSeparator())
            }
        }
    }

    /** Commodité : export d'une liste déjà (petite) en mémoire. */
    fun export(context: Context, night: Night, samples: List<Sample>): File {
        val file = create(context, night)
        append(context, file, samples)
        return file
    }

    /** Intent de partage du fichier exporté. */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Partager la nuit"))
    }

    private fun fmt1(d: Double): String = String.format(Locale.US, "%.1f", d)
}

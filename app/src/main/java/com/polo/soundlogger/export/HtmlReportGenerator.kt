package com.polo.soundlogger.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.Base64 as AndroidBase64
import androidx.core.content.FileProvider
import com.polo.soundlogger.data.Event
import com.polo.soundlogger.data.Night
import com.polo.soundlogger.data.NightStats
import com.polo.soundlogger.data.Sample
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/**
 * Rapport HTML autonome généré automatiquement à l'arrêt de l'enregistrement
 * (spec §4.2/§5) : statistiques de la nuit, liste des événements (heure de
 * début, durée, Leq moyen, pic, écart au bruit moyen) et graphes PNG embarqués
 * en base64 (courbe de la nuit + un graphe par événement). Aucune ressource
 * externe : le fichier s'ouvre tel quel dans un navigateur. Nom :
 * night_YYYY-MM-DD.html (même convention que le CSV).
 */
object HtmlReportGenerator {

    private val dateTimeFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

    // Couleur par plage (spec §4.2) : vert < 45 dB, orange 45–60, rouge > 60
    private const val GREEN = 0xFF4CAF50.toInt()
    private const val ORANGE = 0xFFFF9800.toInt()
    private const val RED = 0xFFF44336.toInt()
    private const val CHART_BG = 0xFF11151B.toInt()
    private const val AXIS = 0xFF3A4550.toInt()
    private const val LABEL = 0xFF90A4AE.toInt()
    private const val EVENT_BAND = 0x33FFF176
    private const val EVENT_MARK = 0xFFECEFF1.toInt()

    private const val PAD_LEFT = 46f
    private const val PAD_RIGHT = 12f
    private const val PAD_TOP = 26f
    private const val PAD_BOTTOM = 26f

    /** Génère (ou régénère, idempotent) le rapport HTML de la nuit dans filesDir/reports. */
    fun generate(
        context: Context,
        night: Night,
        samples: List<Sample>,
        events: List<Event>,
        stats: NightStats.Stats?
    ): File {
        val date = LocalDate.ofInstant(Instant.ofEpochMilli(night.startTime), ZoneId.systemDefault())
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        val file = File(dir, "night_" + date + ".html")
        file.writeText(buildHtml(night, samples, events, stats))
        return file
    }

    /** Intent de partage du rapport HTML (FileProvider, cf. res/xml/file_paths.xml). */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/html"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Partager le rapport"))
    }

    // ---------------------------------------------------------------- HTML

    private fun buildHtml(night: Night, samples: List<Sample>, events: List<Event>, stats: NightStats.Stats?): String =
        buildString {
            append("<!DOCTYPE html>\n<html lang=\"fr\"><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
            append("<title>Rapport SoundLogger — nuit du ")
            append(htmlEscape(dateTimeFmt.format(Instant.ofEpochMilli(night.startTime))))
            append("</title><style>")
            append("body{font-family:system-ui,sans-serif;background:#11151b;color:#e0e0e0;margin:0;padding:16px;}")
            append("h1{font-size:1.4rem;margin:0 0 4px;}h2{font-size:1.1rem;margin:24px 0 8px;color:#90caf9;}")
            append("h3{font-size:1rem;margin:0 0 4px;}")
            append("table{border-collapse:collapse;width:100%;font-size:0.9rem;}")
            append("th,td{border:1px solid #37474f;padding:6px 8px;text-align:left;}")
            append("th{background:#1c222b;}img{max-width:100%;height:auto;border:1px solid #37474f;border-radius:6px;}")
            append(".sub{color:#9e9e9e;font-size:0.9rem;margin:0 0 8px;}")
            append(".ev{border:1px solid #37474f;border-radius:6px;padding:10px;margin:14px 0;background:#161b22;}")
            append("footer{margin-top:24px;color:#607d8b;font-size:0.75rem;}")
            append("</style></head><body>\n")

            // En-tête
            append("<h1>Rapport — nuit du ")
            append(htmlEscape(dateTimeFmt.format(Instant.ofEpochMilli(night.startTime))))
            append("</h1>\n<p class=\"sub\">")
            if (!night.label.isNullOrBlank()) append(htmlEscape(night.label)).append(" — ")
            append(htmlEscape(dateTimeFmt.format(Instant.ofEpochMilli(night.startTime))))
            night.endTime?.let { end ->
                append(" → ").append(htmlEscape(dateTimeFmt.format(Instant.ofEpochMilli(end))))
                append(" (").append(formatDuration(end - night.startTime)).append(")")
            }
            append(" — ").append(events.size)
            append(if (events.size > 1) " événements" else " événement")
            append("</p>\n")

            // Statistiques (spec §4.2)
            if (stats != null) {
                append("<h2>Statistiques de la nuit</h2>\n<table>")
                append("<tr><th>Leq global</th><td>").append(fmt1(stats.leqDb)).append(" dB</td></tr>")
                append("<tr><th>Min / Max</th><td>").append(fmt1(stats.minDb)).append(" / ")
                    .append(fmt1(stats.maxDb)).append(" dB</td></tr>")
                append("<tr><th>L10 / L50 / L90</th><td>").append(fmt1(stats.l10)).append(" / ")
                    .append(fmt1(stats.l50)).append(" / ").append(fmt1(stats.l90)).append(" dB</td></tr>")
                stats.loudestHourStartMs?.let {
                    append("<tr><th>Heure la plus bruyante</th><td>")
                        .append(timeFmt.format(Instant.ofEpochMilli(it))).append("</td></tr>")
                }
                append("</table>\n")
            }

            // Courbe de la nuit
            if (samples.isNotEmpty()) {
                append("<h2>Courbe de la nuit</h2>\n")
                append("<img alt=\"Courbe de la nuit\" src=\"")
                    .append(nightChartDataUri(samples, events)).append("\">\n")
            }

            // Événements (spec §3 : début, durée, Leq moyen, max, écart au bruit moyen)
            append("<h2>Événements (").append(events.size).append(")</h2>\n")
            if (events.isEmpty()) {
                append("<p class=\"sub\">Aucun événement détecté.</p>\n")
            } else {
                append("<table><tr><th>#</th><th>Heure de début</th><th>Durée</th>")
                    .append("<th>Leq moyen</th><th>Pic</th><th>Écart / moyenne nuit</th></tr>\n")
                events.forEachIndexed { i, ev ->
                    append("<tr><td>").append(i + 1).append("</td><td>")
                        .append(timeFmt.format(Instant.ofEpochMilli(ev.startMs))).append("</td><td>")
                        .append(formatDuration(ev.endMs - ev.startMs))
                        .append(if (ev.truncated) " (tronqué)" else "").append("</td><td>")
                        .append(fmt1(ev.leqDb)).append(" dB</td><td>")
                        .append(fmt1(ev.maxDb)).append(" dB</td><td>")
                        .append(String.format(Locale.US, "%+.1f dB", ev.deltaVsNightMeanDb))
                        .append("</td></tr>\n")
                }
                append("</table>\n")

                // Un graphe par événement (fenêtre événement ± 60 s)
                events.forEachIndexed { i, ev ->
                    append("<div class=\"ev\"><h3>Événement ").append(i + 1).append(" — ")
                        .append(timeFmt.format(Instant.ofEpochMilli(ev.startMs))).append("</h3>")
                    append("<p class=\"sub\">Durée : ").append(formatDuration(ev.endMs - ev.startMs))
                        .append(" — Leq moyen : ").append(fmt1(ev.leqDb)).append(" dB — pic : ")
                        .append(fmt1(ev.maxDb)).append(" dB — ")
                        .append(String.format(Locale.US, "%+.1f dB", ev.deltaVsNightMeanDb))
                        .append(" vs moyenne de la nuit</p>\n")
                    eventChartDataUri(samples, ev)?.let { uri ->
                        append("<img alt=\"Événement ").append(i + 1).append("\" src=\"").append(uri).append("\">\n")
                    }
                    append("</div>\n")
                }
            }

            append("<footer>Rapport généré automatiquement par SoundLogger le ")
                .append(dateTimeFmt.format(Instant.now())).append(" — mesures de niveau uniquement, aucun audio enregistré.</footer>\n")
            append("</body></html>\n")
        }

    // ------------------------------------------------------------- graphes

    private fun nightChartDataUri(samples: List<Sample>, events: List<Event>): String {
        if (samples.isEmpty()) return ""
        val t0 = samples.first().ts
        val t1 = max(samples.last().ts, t0 + 1)
        val bmp = createChart(1400, 460, samples, t0, t1, events, highlight = null, hourTicks = true)
        return pngDataUri(bmp)
    }

    /** Graphe zoomé sur l'événement (fenêtre événement ± 60 s), null si vide. */
    private fun eventChartDataUri(samples: List<Sample>, event: Event): String? {
        if (samples.isEmpty()) return null
        val first = samples.first().ts
        val last = samples.last().ts
        val from = max(event.startMs - 60_000L, first)
        val to = max(event.endMs + 60_000L, event.startMs + 1).coerceAtMost(last)
        if (to <= from) return null
        val window = samples.filter { it.ts in from..to }
        if (window.isEmpty()) return null
        val bmp = createChart(1200, 360, window, from, to, listOf(event), highlight = event, hourTicks = false)
        return pngDataUri(bmp)
    }

    /**
     * Rend un graphe de niveaux : barres verticales (1 bucket/pixel, couleur par
     * plage spec §4.2), enveloppe des pics, grille dB, ticks horaires, bandes et
     * marqueurs d'événements.
     */
    private fun createChart(
        width: Int, height: Int,
        samples: List<Sample>, t0: Long, t1: Long,
        events: List<Event>, highlight: Event?, hourTicks: Boolean
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(CHART_BG)

        val plotLeft = PAD_LEFT
        val plotRight = width - PAD_RIGHT
        val plotTop = PAD_TOP
        val plotBottom = height - PAD_BOTTOM

        val dbMin = 20.0
        val dbMax = max(90.0, (samples.maxOfOrNull { it.maxDb } ?: 60.0) + 5).coerceAtLeast(dbMin + 20)

        fun x(ts: Long): Float =
            plotLeft + (ts - t0).toFloat() / (t1 - t0).coerceAtLeast(1L) * (plotRight - plotLeft)
        fun y(db: Double): Float =
            (plotBottom - ((db - dbMin) / (dbMax - dbMin)).toFloat() * (plotBottom - plotTop))

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AXIS; strokeWidth = 1f }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LABEL; textSize = 13f }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
        val bandPaint = Paint().apply { color = EVENT_BAND }
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EVENT_MARK }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = EVENT_MARK; strokeWidth = 1f
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
        }

        // Bandes des événements (arrière-plan, avant la grille pour rester discret)
        events.forEach { ev ->
            val x0 = x(ev.startMs)
            val x1 = max(x(ev.endMs), x0 + 3f)
            canvas.drawRect(x0, plotTop, x1, plotBottom, bandPaint)
        }

        // Grille horizontale + labels dB (30, 45, 60, 75…)
        var db = 30.0
        while (db < dbMax) {
            val yy = y(db)
            canvas.drawLine(plotLeft, yy, plotRight, yy, gridPaint)
            canvas.drawText(String.format(Locale.US, "%.0f", db), 6f, yy + 4f, labelPaint)
            db += 15.0
        }

        // Ticks horaires (graphe de la nuit uniquement)
        if (hourTicks) {
            var hourStart = ceil(t0 / 3_600_000.0).toLong() * 3_600_000L
            while (hourStart < t1) {
                val xx = x(hourStart)
                canvas.drawLine(xx, plotTop, xx, plotBottom, gridPaint)
                canvas.drawText(timeFmt.format(Instant.ofEpochMilli(hourStart)).substring(0, 5),
                    xx - 14f, height - 8f, labelPaint)
                hourStart += 3_600_000L
            }
        }

        // Niveaux : un bucket par pixel (ChartDownsampler), barre Leq + trait de pic
        val buckets = ChartDownsampler.buckets(samples, t0, t1, (plotRight - plotLeft).toInt())
        buckets.forEach { b ->
            val cx = plotLeft + (b.startX + b.endX) / 2f
            barPaint.color = band(b.leqDb)
            canvas.drawLine(cx, y(b.leqDb), cx, plotBottom, barPaint)
            barPaint.color = band(b.peakDb)
            val yPeak = y(b.peakDb)
            canvas.drawLine(plotLeft + b.startX + 1f, yPeak, plotLeft + b.endX - 1f, yPeak, barPaint)
        }

        // Bornes de l'événement détaillé (graphe zoomé)
        highlight?.let { ev ->
            canvas.drawLine(x(ev.startMs), plotTop, x(ev.startMs), plotBottom, dashPaint)
            canvas.drawLine(x(ev.endMs), plotTop, x(ev.endMs), plotBottom, dashPaint)
        }

        // Marqueurs d'événements : petits triangles en haut du graphe
        events.forEach { ev ->
            val xx = x(ev.startMs)
            val path = Path()
            path.moveTo(xx, plotTop + 2f)
            path.lineTo(xx - 6f, plotTop + 12f)
            path.lineTo(xx + 6f, plotTop + 12f)
            path.close()
            canvas.drawPath(path, markPaint)
        }

        return bmp
    }

    private fun pngDataUri(bmp: Bitmap): String {
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        return "data:image/png;base64," +
            AndroidBase64.encodeToString(bos.toByteArray(), AndroidBase64.NO_WRAP)
    }

    private fun band(db: Double): Int = when {
        db < 45.0 -> GREEN
        db < 60.0 -> ORANGE
        else -> RED
    }

    // ------------------------------------------------------------- helpers

    private fun fmt1(d: Double): String = String.format(Locale.US, "%.1f", d)

    private fun formatDuration(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        return when {
            h > 0 -> "" + h + " h " + "%02d".format(m) + " min"
            m > 0 -> "" + m + " min " + "%02d".format(s % 60) + " s"
            else -> "" + s + " s"
        }
    }

    private fun htmlEscape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")
}

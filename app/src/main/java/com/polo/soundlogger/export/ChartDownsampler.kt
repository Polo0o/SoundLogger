package com.polo.soundlogger.export

import com.polo.soundlogger.data.Sample
import kotlin.math.log10

/**
 * Sous-échantillonnage des niveaux d'une nuit pour le rendu d'un graphe PNG
 * (spec §4.2 rapport HTML) : un « bucket » par pixel horizontal, avec Leq
 * moyen énergétique et pic du bucket. Pur JVM, testé unitairement
 * (ChartDownsamplerTest), sans dépendance Android.
 */
object ChartDownsampler {

    data class Bucket(
        val startX: Float,     // bord gauche du bucket (px, 0..widthPx)
        val endX: Float,        // bord droit
        val leqDb: Double,     // Leq énergétique moyen du bucket
        val peakDb: Double     // max des maxDb du bucket
    )

    /**
     * Réduit [samples] (triés par ts croissant) en [widthPx] buckets couvrant la
     * plage temporelle [t0, t1]. Les samples hors plage sont ignorés ; les pixels
     * sans mesure ne produisent pas de bucket.
     */
    fun buckets(samples: List<Sample>, t0: Long, t1: Long, widthPx: Int): List<Bucket> {
        if (samples.isEmpty() || widthPx <= 0 || t1 <= t0) return emptyList()
        val msPerPx = (t1 - t0).toDouble() / widthPx
        val result = ArrayList<Bucket>(widthPx)
        var i = 0
        for (px in 0 until widthPx) {
            val bucketStart = t0 + (px * msPerPx).toLong()
            val bucketEnd = bucketStart + Math.max(1L, msPerPx.toLong())
            var sumLin = 0.0
            var n = 0
            var peak = Double.NEGATIVE_INFINITY
            while (i < samples.size && samples[i].ts < bucketEnd) {
                val s = samples[i]
                if (s.ts >= bucketStart) {
                    sumLin += dbToLin(s.leq)
                    n++
                    if (s.maxDb > peak) peak = s.maxDb
                }
                i++
            }
            if (n > 0) {
                result += Bucket(px.toFloat(), (px + 1).toFloat(), linToDb(sumLin / n), peak)
            }
        }
        return result
    }

    private fun dbToLin(db: Double): Double = Math.pow(10.0, db / 10.0)
    private fun linToDb(lin: Double): Double = 10.0 * log10(lin)
}

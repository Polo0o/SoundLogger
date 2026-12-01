package com.polo.soundlogger.export

import com.polo.soundlogger.data.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests du sous-échantillonnage des graphes PNG du rapport HTML (spec §4.2) :
 * moyenne énergétique par bucket, pic du bucket, buckets vides.
 */
class ChartDownsamplerTest {

    private fun sample(ts: Long, leq: Double, max: Double) =
        Sample(nightId = 1, ts = ts, leq = leq, minDb = leq - 1, maxDb = max)

    @Test
    fun uneNuitVideNeProduitAucunBucket() {
        assertTrue(ChartDownsampler.buckets(emptyList(), 0, 1000, 100).isEmpty())
    }

    @Test
    fun leqEnergetiqueMoyenEtPicParBucket() {
        val t0 = 1_000L
        // 1 pixel = 300 ms -> un bucket contenant les 3 samples
        val samples = listOf(
            sample(t0, 40.0, 42.0),
            sample(t0 + 100, 60.0, 70.0),
            sample(t0 + 200, 50.0, 52.0)
        )
        val b = ChartDownsampler.buckets(samples, t0, t0 + 300, 1)
        assertEquals(1, b.size)
        // moyenne énergétique de 40, 60 et 50 dB (dominée par le 60 dB)
        val expected = 10.0 * Math.log10(
            (Math.pow(10.0, 4.0) + Math.pow(10.0, 6.0) + Math.pow(10.0, 5.0)) / 3.0
        )
        assertEquals(expected, b[0].leqDb, 0.01)
        assertEquals(70.0, b[0].peakDb, 0.01)
    }

    @Test
    fun sampleHorsPlageIgnoreAucunBucket() {
        val samples = listOf(sample(10_000, 40.0, 41.0))
        assertTrue(ChartDownsampler.buckets(samples, 0, 1000, 10).isEmpty())
    }

    @Test
    fun unPixelParSampleEnResolutionSuffisante() {
        val samples = (0 until 10).map { sample(it * 100L, 30.0 + it, 31.0 + it) }
        val b = ChartDownsampler.buckets(samples, 0, 1000, 10)
        assertEquals(10, b.size)
        // dernier sample (i=9) : leq 39.0, max 40.0 -> pic du bucket = 40.0
        assertEquals(40.0, b[9].peakDb, 0.01)
        assertEquals(39.0, b[9].leqDb, 0.01)
        assertEquals(0f, b[0].startX, 0.001f)
        assertEquals(10f, b[9].endX, 0.001f)
    }

    @Test
    fun deuxBucketsAvecMemesSamplesRepartisCorrectement() {
        val t0 = 0L
        // 2 pixels = 500 ms chacun : 2 samples dans le 1er, 1 dans le 2e
        val samples = listOf(
            sample(t0, 40.0, 45.0),
            sample(t0 + 400, 50.0, 55.0),
            sample(t0 + 600, 60.0, 65.0)
        )
        val b = ChartDownsampler.buckets(samples, t0, 1000, 2)
        assertEquals(2, b.size)
        assertEquals(55.0, b[0].peakDb, 0.01)
        assertEquals(65.0, b[1].peakDb, 0.01)
        // le Leq du 2e bucket (60 dB seul) = 60 dB
        assertEquals(60.0, b[1].leqDb, 0.01)
    }
}

package com.polo.soundlogger.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Test du Leq moyen utilisé par la calibration automatique (spec §2.1). */
class AmbientMeasureTest {

    @Test
    fun `leq vide`() {
        assertNull(AmbientMeasure.leqDb(emptyList()))
    }

    @Test
    fun `leq est une moyenne energetique pas arithmetique`() {
        // 40 dB et 60 dB -> 10log10((1e4 + 1e6)/2) = 57,03 dB (et pas 50 dB)
        assertEquals(57.03, AmbientMeasure.leqDb(listOf(40.0, 60.0))!!, 0.01)
    }

    @Test
    fun `leq de niveaux identiques`() {
        assertEquals(42.0, AmbientMeasure.leqDb(listOf(42.0, 42.0, 42.0))!!, 0.001)
    }
}

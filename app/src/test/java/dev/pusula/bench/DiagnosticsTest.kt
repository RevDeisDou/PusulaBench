package dev.pusula.bench

import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    private val cleanStart = Readiness(
        battery = 80,
        temp = 30.0,
        charging = false,
        powerSave = false,
        thermal = 0,
        busy = 5.0,
    )

    @Test fun readinessCleanHasNoWarningsAndNotBlocked() {
        assertFalse(cleanStart.blocked)
        assertTrue(cleanStart.warnings.isEmpty())
    }

    @Test fun readinessBlocksOnlyOnThermalThreeOrAbove() {
        val severeNotThermal = Readiness(
            battery = 5,
            temp = 45.0,
            charging = true,
            powerSave = true,
            thermal = 2,
            busy = 90.0,
        )
        assertFalse(severeNotThermal.blocked)
        assertEquals(6, severeNotThermal.warnings.size)

        val unknownThermal = severeNotThermal.copy(thermal = null)
        assertFalse(unknownThermal.blocked)
        assertEquals(5, unknownThermal.warnings.size)

        for (level in 3..6) {
            val hot = cleanStart.copy(thermal = level)
            assertTrue("thermal=$level should block", hot.blocked)
            assertTrue(hot.warnings.any { it.contains("soğumasını bekleyin") })
        }
    }

    @Test fun readinessIgnoresMissingAndInvalidValues() {
        val missing = Readiness(null, null, null, false, null, null)
        assertFalse(missing.blocked)
        assertTrue(missing.warnings.isEmpty())

        val invalid = Readiness(
            battery = -5,
            temp = Double.NaN,
            charging = false,
            powerSave = false,
            thermal = -1,
            busy = 150.0,
        )
        assertFalse(invalid.blocked)
        assertTrue(invalid.warnings.isEmpty())
    }

    @Test fun readinessTempAndBusyThresholds() {
        assertTrue(cleanStart.copy(temp = 35.0, busy = 10.0).warnings.isEmpty())

        val warm = cleanStart.copy(temp = 39.0)
        assertEquals(1, warm.warnings.size)
        assertFalse(warm.blocked)

        val busy = cleanStart.copy(busy = 20.0)
        assertEquals(1, busy.warnings.size)
        assertFalse(busy.blocked)
    }

    @Test fun stressComparesOnlyCommonCoresAcrossFirstAndLastFiveSeconds() {
        val samples = buildList {
            // First 5s: core 0 = 1000, core 1 = 2000, core 2 = 3000 (missing in late)
            for (s in 0..4) {
                add(CpuPoint(s * 1000L, listOf(1000, 2000, 3000), 0))
            }
            // Middle: ignored for first/last 5s comparison
            for (s in 5..24) {
                add(CpuPoint(s * 1000L, listOf(500, 500, 500), 1))
            }
            // Last 5s: core 0 = 1000, core 1 = 2000, core 2 = null, core 3 = 500 (missing in early)
            // Common cores = {0, 1}: early avg = 1500, late avg = 1500 (0% change)
            for (s in 25..29) {
                add(CpuPoint(s * 1000L, listOf(1000, 2000, null, 500), 2))
            }
        }
        val notes = RunTrace(cleanStart, samples, splitMs = null, durationMs = 30_000L).analysis(null)
        assertTrue(notes.any { it.contains("Normal → Orta") })
        assertTrue(notes.any { it.contains("2/4 ortak çekirdek") && it.contains("1500 MHz → 1500 MHz") })
        assertTrue(notes.any { it.contains("korundu") })
    }

    @Test fun stressFreqDropWithoutThermalRiseIsNotThermalProof() {
        val samples = buildList {
            for (s in 0..4) add(CpuPoint(s * 1000L, listOf(2000, 2000), 0))
            for (s in 5..9) add(CpuPoint(s * 1000L, listOf(1600, 1600), 0))
        }
        val notes = RunTrace(cleanStart, samples, splitMs = null, durationMs = 10_000L).analysis(null)
        assertTrue(notes.any { it.contains("Termal durum sabit: Normal") })
        assertTrue(notes.any { it.contains("-%20,0") })
        assertTrue(notes.any { it.contains("Android daha fazla ısınma bildirmedi") })
    }

    @Test fun stressFreqDropWithThermalRiseMentionsHeating() {
        val samples = buildList {
            for (s in 0..4) add(CpuPoint(s * 1000L, listOf(2000, 2000), 0))
            for (s in 5..9) add(CpuPoint(s * 1000L, listOf(1600, 1600), 3))
        }
        val notes = RunTrace(cleanStart, samples, splitMs = null, durationMs = 10_000L).analysis(null)
        assertTrue(notes.any { it.contains("Yüksek") })
        assertTrue(notes.any { it.contains("Isınma performansı sınırlamış olabilir") })
    }

    @Test fun normalModeDoesNotComparePhasesDirectly() {
        val samples = listOf(
            CpuPoint(0L, listOf(1000, 2800), 0),
            CpuPoint(1000L, listOf(1000, 3000), 0),
            CpuPoint(10_000L, listOf(1800, 2200), 1),
            CpuPoint(11_000L, listOf(1800, 2000), 2),
        )
        val notes = RunTrace(cleanStart, samples, splitMs = 10_000L, durationMs = 20_000L).analysis(core = 1)
        assertTrue(notes.any { it.contains("Tek çekirdek (CPU 1): ort. 2900 MHz (2800–3000 MHz)") })
        assertTrue(notes.any { it.contains("Çok çekirdek: ort. 1950 MHz (2 çekirdek)") })
        assertFalse(notes.any { it.contains("hız düşüşü") })
        assertTrue(notes.none { it.contains("İlk/son 5 sn") })
    }

    @Test fun stressHandlesShortTraceNoCommonCoresAndMissingThermal() {
        val emptyNotes = RunTrace(cleanStart, emptyList(), splitMs = null, durationMs = 30_000L).analysis(null)
        assertTrue(emptyNotes.any { it.contains("Ölçüm örneği yok") })

        val shortSamples = listOf(
            CpuPoint(0L, listOf(2000), null),
            CpuPoint(4000L, listOf(1500), 99),
        )
        val shortNotes = RunTrace(cleanStart.copy(thermal = null), shortSamples, splitMs = null, durationMs = 5_000L).analysis(null)
        assertTrue(shortNotes.any { it.contains("Termal durum verisi eksik") })
        assertTrue(shortNotes.any { it.contains("yetersiz") })

        val disjointCores = listOf(
            CpuPoint(0L, listOf(2000, null), 0),
            CpuPoint(10_000L, listOf(null, 1500), 0),
        )
        val disjointNotes = RunTrace(cleanStart, disjointCores, splitMs = null, durationMs = 10_000L).analysis(null)
        assertTrue(disjointNotes.any { it.contains("ortak çekirdek frekans verisi yok") })
    }

    @Test fun thermalPeakDiffersFromLastIsReported() {
        val samples = listOf(
            CpuPoint(0L, listOf(2000), 0),
            CpuPoint(5000L, listOf(1800), 2),
            CpuPoint(10_000L, listOf(1900), 1),
        )
        val notes = RunTrace(cleanStart, samples, splitMs = null, durationMs = 10_000L).analysis(null)
        assertTrue(notes.any { it.contains("Termal tepe Orta") && it.contains("Normal → Hafif") })
    }
}

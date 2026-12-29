package dev.pusula.bench

import java.util.Locale
import kotlin.math.abs

public data class Readiness(
    val battery: Int?,
    val temp: Double?,
    val charging: Boolean?,
    val powerSave: Boolean,
    val thermal: Int?,
    val busy: Double?,
) {
    public val blocked: Boolean
        get() = thermal != null && thermal >= 3

    public val warnings: List<String>
        get() = buildList {
            if (thermal != null && thermal >= 3) {
                add("Telefon çok sıcak. Test için soğumasını bekleyin.")
            } else if (thermal != null && thermal in 1..2) {
                add("Telefon ısınıyor. Puan etkilenebilir.")
            }

            if (temp != null && temp.isFinite()) {
                when {
                    temp >= 42.0 -> add("Pil sıcak. Testten önce biraz bekleyin.")
                    temp >= 38.0 -> add("Pil ılık. Telefonu soğutmak daha tutarlı sonuç verebilir.")
                }
            }

            if (battery != null && battery in 0..19) {
                add("Düşük pil seviyesi puanı etkileyebilir.")
            }

            if (powerSave) {
                add("Güç tasarrufu performansı sınırlayabilir.")
            }

            if (charging == true) {
                add("Güç tüketimini ölçmek için şarj bağlantısını kesin.")
            }

            if (busy != null && busy.isFinite() && busy in 0.0..100.0) {
                when {
                    busy >= 25.0 -> add("İşlemci yoğun. Testten önce biraz bekleyin.")
                    busy >= 15.0 -> add("Daha tutarlı bir sonuç için arka plandaki uygulamaları kapatın.")
                }
            }
        }
}

public data class CpuPoint(
    val ms: Long,
    val mhz: List<Int?>,
    val thermal: Int?,
)

public data class RunTrace(
    val start: Readiness,
    val samples: List<CpuPoint>,
    val splitMs: Long?,
    val durationMs: Long,
)

public fun RunTrace.analysis(core: Int?): List<String> = buildList {
    startCaveat(start)?.let(::add)

    val sorted = samples.sortedBy { it.ms }
    if (sorted.isEmpty()) {
        add("Ölçüm örneği yok. Termal ve frekans analizi yapılamadı.")
        return@buildList
    }

    val thermalInfo = analyzeThermal(start.thermal, sorted)
    add(thermalInfo.message)

    val split = splitMs
    if (split == null) {
        addAll(analyzeStress(sorted, thermalInfo, durationMs))
    } else {
        addAll(analyzeNormal(sorted, split, core))
    }
}

private const val STRESS_WINDOW_MS = 5_000L
private const val FREQ_CHANGE_THRESHOLD_PCT = 5.0
private val diagnosticLocale: Locale = Locale.forLanguageTag("tr-TR")

private data class ThermalInfo(
    val message: String,
    val hasData: Boolean,
    val rose: Boolean,
    val high: Boolean,
)

private fun analyzeThermal(startThermalRaw: Int?, sorted: List<CpuPoint>): ThermalInfo {
    val startThermal = startThermalRaw?.takeIf { it in 0..6 }
    val valid = sorted.mapNotNull { point -> point.thermal?.takeIf { it in 0..6 } }

    if (valid.isEmpty()) {
        val message = if (startThermal != null) {
            "Ölçüm boyunca termal durum verisi eksik (başlangıç: ${thermalLabel(startThermal)})."
        } else {
            "Termal durum verisi eksik. Isınma etkisi doğrulanamadı."
        }
        return ThermalInfo(
            message = message,
            hasData = false,
            rose = false,
            high = (startThermal ?: 0) >= 3,
        )
    }

    val baseline = startThermal ?: valid.first()
    val peak = valid.maxOrNull()!!
    val last = valid.last()
    val rose = peak > baseline
    val high = peak >= 3

    val summary = when {
        valid.all { it == baseline } ->
            "Termal durum sabit: ${thermalLabel(peak)}."
        last == peak && peak > baseline ->
            "Termal durum yükseldi: ${thermalLabel(baseline)} → ${thermalLabel(peak)}."
        last == peak && peak < baseline ->
            "Termal durum düştü: ${thermalLabel(baseline)} → ${thermalLabel(peak)}."
        else ->
            "Termal tepe ${thermalLabel(peak)}. Değişim ${thermalLabel(baseline)} → ${thermalLabel(last)}."
    }

    val message = if (high) {
        "$summary Yüksek termal seviye görüldü. Isınma kaynaklı kısıtlama olası."
    } else {
        summary
    }
    return ThermalInfo(message = message, hasData = true, rose = rose, high = high)
}

private fun analyzeStress(sorted: List<CpuPoint>, thermal: ThermalInfo, durationMs: Long): List<String> = buildList {
    val early = sorted.filter { it.ms < STRESS_WINDOW_MS }
    val late = sorted.filter { it.ms >= durationMs - STRESS_WINDOW_MS }

    if (durationMs < 2 * STRESS_WINDOW_MS || early.isEmpty() || late.isEmpty() || early.last().ms >= late.first().ms) {
        add("Süre ilk ve son 5 sn frekans kıyaslaması için yetersiz.")
        return@buildList
    }

    val earlyByCore = coreAverages(early)
    val lateByCore = coreAverages(late)
    val commonCores = (earlyByCore.keys intersect lateByCore.keys).sorted()
    val observedCores = earlyByCore.keys union lateByCore.keys

    if (commonCores.isEmpty()) {
        add("İlk ve son 5 sn'de ortak çekirdek frekans verisi yok. Kıyaslama yapılamadı.")
        return@buildList
    }

    val earlyAvg = commonCores.map { earlyByCore.getValue(it) }.average()
    val lateAvg = commonCores.map { lateByCore.getValue(it) }.average()
    val deltaPct = (lateAvg - earlyAvg) / earlyAvg * 100.0
    val coreText = if (commonCores.size < observedCores.size) {
        "${commonCores.size}/${observedCores.size} ortak çekirdek"
    } else {
        "${commonCores.size} ortak çekirdek"
    }
    val summary = "İlk/son 5 sn ($coreText): ${formatMhz(earlyAvg)} → ${formatMhz(lateAvg)} (${formatSignedPercent(deltaPct)})."

    when {
        deltaPct <= -FREQ_CHANGE_THRESHOLD_PCT -> {
            add(summary)
            add(
                when {
                    thermal.high || thermal.rose ->
                        "Test sırasında hem ısınma hem hız düşüşü görüldü. Isınma performansı sınırlamış olabilir."
                    !thermal.hasData ->
                        "Hız düştü. Isınma verisi olmadığı için nedeni bilinmiyor."
                    else ->
                        "Hız düştü. Android daha fazla ısınma bildirmedi."
                }
            )
        }
        deltaPct >= FREQ_CHANGE_THRESHOLD_PCT ->
            add("$summary Son bölümde saat hızı yükseldi.")
        else ->
            add("$summary Saat hızı büyük ölçüde korundu.")
    }
}

private fun analyzeNormal(sorted: List<CpuPoint>, splitMs: Long, core: Int?): List<String> = buildList {
    val singlePoints = sorted.filter { it.ms < splitMs }
    val multiPoints = sorted.filter { it.ms >= splitMs }

    val singleSummary = if (singlePoints.isEmpty()) {
        "Tek çekirdek için örnek yok."
    } else {
        phaseSummary(singlePoints, "Tek çekirdek", core)
    }
    val multiSummary = if (multiPoints.isEmpty()) {
        "Çok çekirdek için örnek yok."
    } else {
        phaseSummary(multiPoints, "Çok çekirdek", null)
    }

    add(singleSummary)
    add(multiSummary)


}

private fun phaseSummary(points: List<CpuPoint>, label: String, core: Int?): String {
    if (core != null && core >= 0) {
        val values = points.mapNotNull { point -> point.mhz.getOrNull(core)?.takeIf { it > 0 } }
        return if (values.isEmpty()) {
            "$label: CPU $core frekans verisi eksik."
        } else {
            "$label (CPU $core): ort. ${formatMhz(values.average())} (${values.minOrNull()}–${values.maxOrNull()} MHz)."
        }
    }

    val byCore = coreAverages(points)
    return if (byCore.isEmpty()) {
        "$label: frekans verisi eksik."
    } else {
        "$label: ort. ${formatMhz(byCore.values.average())} (${byCore.size} çekirdek)."
    }
}

private fun coreAverages(points: List<CpuPoint>): Map<Int, Double> {
    val buckets = mutableMapOf<Int, MutableList<Int>>()
    for (point in points) {
        for (index in point.mhz.indices) {
            val value = point.mhz[index]
            if (value != null && value > 0) {
                buckets.getOrPut(index) { mutableListOf() }.add(value)
            }
        }
    }
    return buckets.mapValues { (_, values) -> values.average() }
}

private fun startCaveat(start: Readiness): String? {
    val items = buildList {
        if (start.powerSave) add("güç tasarrufu açık")
        if (start.charging == true) add("şarjda")
        if (start.battery != null && start.battery in 0..19) add("düşük pil (%${start.battery})")
        if (start.temp != null && start.temp.isFinite() && start.temp >= 38.0) add("pil sıcaklığı ${diagnosticTemp(start.temp)}")
        if (start.busy != null && start.busy.isFinite() && start.busy in 15.0..100.0) add("sistem CPU ${diagnosticPercent(start.busy)}")
    }
    return if (items.isEmpty()) null else "Başlangıç koşulu kıyaslamayı etkileyebilir: ${items.joinToString(", ")}."
}

private fun thermalLabel(status: Int): String = when (status) {
    0 -> "Normal"
    1 -> "Hafif"
    2 -> "Orta"
    3 -> "Yüksek"
    4 -> "Kritik"
    5 -> "Acil"
    6 -> "Kapanma"
    else -> "Seviye $status"
}


private fun diagnosticTemp(value: Double): String = String.format(diagnosticLocale, "%.1f°C", value)

private fun diagnosticPercent(value: Double): String = String.format(diagnosticLocale, "%%%.0f", value)

private fun formatSignedPercent(value: Double): String {
    val safe = if (abs(value) < 0.05) 0.0 else value
    val sign = when {
        safe > 0.0 -> "+"
        safe < 0.0 -> "-"
        else -> ""
    }
    return String.format(diagnosticLocale, "%s%%%.1f", sign, abs(safe))
}

private fun formatMhz(value: Double): String = String.format(diagnosticLocale, "%.0f MHz", value)

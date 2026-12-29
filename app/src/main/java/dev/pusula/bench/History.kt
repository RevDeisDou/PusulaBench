package dev.pusula.bench

import android.content.Context
import org.json.JSONArray

internal object History {
    private fun prefs(context: Context) = context.getSharedPreferences("cpu_v1", Context.MODE_PRIVATE)
    fun read(context: Context) = decode(prefs(context).getString("runs", null) ?: "[]")
    fun save(context: Context, result: RunResult): List<RunResult> {
        val runs = (listOf(result) + read(context)).take(50)
        check(prefs(context).edit().putString("runs", encode(runs)).commit())
        return runs
    }
    fun modern(context: Context) = decode(prefs(context).getString("modern", null) ?: "[]")
    fun saveModern(context: Context, result: RunResult): List<RunResult> {
        val runs = (listOf(result) + modern(context)).take(50)
        check(prefs(context).edit().putString("modern", encode(runs)).commit())
        return runs
    }

    fun encode(runs: List<RunResult>) = JSONArray().apply {
        for (r in runs) put(JSONArray().put(r.time).put(r.threads)
            .put(JSONArray(r.single)).put(JSONArray(r.multi)).put(r.startTemp).put(r.endTemp).put(r.core).put(r.trace?.toJson()).put(r.power?.toJson()))
    }.toString()

    private fun PowerStats.toJson() = JSONArray().put(averageWatts).put(peakWatts)

    // Missing or malformed optional telemetry must not invalidate a score.
    private fun JSONArray.powerAt(index: Int): PowerStats? {
        val data = optJSONArray(index) ?: return null
        return runCatching { PowerStats(data.getDouble(0), data.getDouble(1)) }.getOrNull()
    }

    private fun JSONArray.rates(index: Int) = getJSONArray(index).let { arr ->
        List(arr.length()) { arr.getDouble(it) }
    }
    private fun JSONArray.temp(index: Int) = optDouble(index).takeIf { it.isFinite() }
    private fun <T> rows(raw: String, parse: JSONArray.() -> T): List<T> {
        val data = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            runCatching { data.getJSONArray(i).parse() }.getOrNull()
        }.take(50)
    }
    fun decode(raw: String) = rows(raw) {
        RunResult(getLong(0), getInt(1).also { require(it in 1..64) },
            rates(2), rates(3), temp(4), temp(5), optInt(6,-1).takeIf { it >= 0 }, traceAt(7), powerAt(8))
    }
    fun stress(context: Context) = decodeStress(prefs(context).getString("stress", null) ?: "[]")
    fun decodeStress(raw: String) = rows(raw) {
        StressResult(getLong(0), getInt(1), rates(2), temp(3), temp(4), optInt(5,-1).takeIf { it >= 0 }, traceAt(6), powerAt(7))
    }
    fun encodeStress(runs: List<StressResult>) = JSONArray().apply {
        for (r in runs) put(JSONArray().put(r.time).put(r.seconds).put(JSONArray(r.rates))
            .put(r.startTemp).put(r.endTemp).put(r.thermal).put(r.trace?.toJson()).put(r.power?.toJson()))
    }.toString()
    fun saveStress(context: Context, result: StressResult): List<StressResult> {
        val runs = (listOf(result) + stress(context)).take(50)
        check(prefs(context).edit().putString("stress", encodeStress(runs)).commit())
        return runs
    }
    fun gpu(context: Context) = decodeGpu(prefs(context).getString("gpu", null) ?: "[]")
    fun decodeGpu(raw: String) = rows(raw) {
        GpuResult(
            time = getLong(0),
            renderer = optString(1, ""),
            vendor = optString(2, ""),
            glVersion = optString(3, ""),
            rates = rates(4),
            startTemp = temp(5),
            endTemp = temp(6),
            thermal = optInt(7, -1).takeIf { it >= 0 },
            trace = traceAt(8),
            power = powerAt(9),
        )
    }
    fun encodeGpu(runs: List<GpuResult>) = JSONArray().apply {
        for (r in runs) put(
            JSONArray()
                .put(r.time)
                .put(r.renderer)
                .put(r.vendor)
                .put(r.glVersion)
                .put(JSONArray(r.rates))
                .put(r.startTemp)
                .put(r.endTemp)
                .put(r.thermal)
                .put(r.trace?.toJson())
                .put(r.power?.toJson())
        )
    }.toString()
    fun saveGpu(context: Context, result: GpuResult): List<GpuResult> {
        val runs = (listOf(result) + gpu(context)).take(50)
        check(prefs(context).edit().putString("gpu", encodeGpu(runs)).commit())
        return runs
    }
}

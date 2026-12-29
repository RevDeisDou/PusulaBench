package dev.pusula.bench

import org.json.JSONArray

// Append one optional field to each existing history row. Never discard the
// original score if its diagnostic data is absent or unreadable.
internal fun RunTrace.toJson(): JSONArray {
    val conditions = JSONArray().put(start.battery).put(start.temp).put(start.charging)
        .put(start.powerSave).put(start.thermal).put(start.busy)
    val points = JSONArray()
    for (sample in samples) {
        points.put(JSONArray().put(sample.ms).put(JSONArray(sample.mhz)).put(sample.thermal))
    }
    return JSONArray().put(1).put(conditions).put(splitMs).put(durationMs).put(points)
}

internal fun JSONArray.traceAt(index: Int): RunTrace? {
    val raw = optJSONArray(index) ?: return null
    return runCatching {
        require(raw.getInt(0) == 1)
        val conditions = raw.getJSONArray(1)
        fun JSONArray.status(i: Int) = optInt(i, -1).takeIf { it in 0..6 }
        val start = Readiness(
            conditions.optInt(0,-1).takeIf { it in 0..100 },
            conditions.optDouble(1).takeIf { it.isFinite() },
            if (conditions.isNull(2)) null else conditions.getBoolean(2),
            conditions.getBoolean(3), conditions.status(4),
            conditions.optDouble(5).takeIf { it in 0.0..100.0 }
        )
        val duration = raw.getLong(3).also { require(it > 0) }
        val split = if (raw.isNull(2)) null else raw.getLong(2).also { require(it in 1 until duration) }
        val rows = raw.getJSONArray(4)
        require(rows.length() in 1..512)
        var last = -1L
        val samples = List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            val ms = row.getLong(0)
            require(ms > last && ms <= duration)
            last = ms
            val freq = row.getJSONArray(1)
            require(freq.length() in 1..64)
            CpuPoint(ms, List(freq.length()) { freq.optInt(it, -1).takeIf { n -> n > 0 } }, row.status(2))
        }
        RunTrace(start, samples, split, duration)
    }.getOrNull()
}

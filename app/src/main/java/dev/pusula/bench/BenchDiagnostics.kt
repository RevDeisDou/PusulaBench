package dev.pusula.bench

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val ALL_CORES = -1

private val CorePalette = listOf(
    Turquoise,
    Apricot,
    Color(0xFF6EA8FF),
    Color(0xFFA78BFA),
    Color(0xFF5EEAD4),
    Color(0xFFFCD34D),
    Color(0xFFF472B6),
    Color(0xFF93C5FD),
)

private enum class ReadinessState {
    Pending,
    Missing,
    Ready,
    Caution,
    Blocked,
}

private fun classifyReadiness(readiness: Readiness?): ReadinessState {
    if (readiness == null) return ReadinessState.Pending
    if (readiness.blocked) return ReadinessState.Blocked
    if (readiness.warnings.isNotEmpty() || readiness.powerSave) return ReadinessState.Caution
    val hasSensor = readiness.battery != null ||
        readiness.temp?.isFinite() == true ||
        readiness.charging != null ||
        readiness.thermal != null ||
        readiness.busy?.isFinite() == true
    return if (hasSensor) ReadinessState.Ready else ReadinessState.Missing
}

private fun readinessAccent(state: ReadinessState): Color = when (state) {
    ReadinessState.Ready -> Turquoise
    ReadinessState.Caution -> Apricot
    ReadinessState.Blocked -> CoralAlert
    ReadinessState.Pending, ReadinessState.Missing -> InkSecondary
}

private fun readinessTint(state: ReadinessState): Color = when (state) {
    ReadinessState.Ready -> TurquoiseTint
    ReadinessState.Caution -> ApricotTint
    ReadinessState.Blocked -> CoralTint
    ReadinessState.Pending, ReadinessState.Missing -> NavySurfaceElevated
}

private fun readinessBadgeText(state: ReadinessState): String = when (state) {
    ReadinessState.Ready -> "Hazır"
    ReadinessState.Caution -> "Dikkat"
    ReadinessState.Blocked -> "Engelli"
    ReadinessState.Pending -> "Okunuyor"
    ReadinessState.Missing -> "Eksik veri"
}

@Composable
internal fun ReadinessCard(readiness: Readiness?) {
    if (readiness == null) return
    val state = classifyReadiness(readiness)
    if (state == ReadinessState.Missing) return

    if (state == ReadinessState.Ready) {
        ReadinessReadyStrip(readiness = readiness)
        return
    }

    ReadinessSummaryCard(
        title = if (state == ReadinessState.Blocked) "Ölçüm engelli" else "Test öncesi uyarı",
        readiness = readiness,
        compact = true,
    )
}

@Composable
private fun ReadinessReadyStrip(readiness: Readiness) {
    val parts = buildList {
        readiness.battery?.coerceIn(0, 100)?.let { add("Pil %$it") }
        readiness.temp?.takeIf { it.isFinite() }?.let { add(formatTemp(it)) }
        readiness.thermal?.let { add(thermalStatusLabel(it)) }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Turquoise),
                )
                Text(
                    text = "Teste hazır",
                    color = InkPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" · "),
                    color = InkSecondary,
                    fontSize = 11.5.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ReadinessSummaryCard(
    title: String,
    readiness: Readiness?,
    compact: Boolean,
) {
    val state = classifyReadiness(readiness)
    val accent = readinessAccent(state)
    val tint = readinessTint(state)
    val borderColor = when (state) {
        ReadinessState.Blocked -> CoralAlert.copy(alpha = 0.55f)
        ReadinessState.Caution -> Apricot.copy(alpha = 0.45f)
        else -> NavyBorder
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(if (compact) 14.dp else 16.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 12.dp else 14.dp,
                    vertical = if (compact) 10.dp else 11.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Text(
                        text = title,
                        color = InkPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (readiness?.powerSave == true) {
                        MiniBadge(
                            text = "Güç tasarrufu",
                            color = Apricot,
                            bg = ApricotTint,
                        )
                    }
                    MiniBadge(
                        text = readinessBadgeText(state),
                        color = accent,
                        bg = tint,
                    )
                }
            }

            if (readiness != null) {
                ReadinessMetricsStrip(readiness = readiness)

                if (state == ReadinessState.Missing) {
                    Text(
                        text = "Sensör verisi yok.",
                        color = InkMuted,
                        fontSize = 11.5.sp,
                    )
                } else if (readiness.warnings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        readiness.warnings.forEach { warning ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(4.5.dp)
                                        .clip(CircleShape)
                                        .background(if (readiness.blocked) CoralAlert else Apricot),
                                )
                                Text(
                                    text = warning,
                                    color = if (readiness.blocked) InkPrimary else InkSecondary,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.5.sp,
                                )
                            }
                        }
                    }
                } else if (readiness.blocked) {
                    Text(
                        text = "Cihaz koşulları test başlatmak için uygun değil.",
                        color = CoralAlert,
                        fontSize = 11.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadinessMetricsStrip(readiness: Readiness) {
    val batteryVal = readiness.battery?.coerceIn(0, 100)
    val tempVal = readiness.temp?.takeIf { it.isFinite() }
    val busyVal = readiness.busy?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)

    val batteryLabel = when {
        batteryVal != null && readiness.charging == true -> "PİL · ŞARJ"
        batteryVal == null && readiness.charging != null -> "GÜÇ"
        else -> "PİL"
    }
    val batteryText = when {
        batteryVal != null -> "%$batteryVal"
        readiness.charging == true -> "Şarjda"
        readiness.charging == false -> "Pilde"
        else -> "—"
    }
    val batteryColor = when {
        batteryVal != null && batteryVal <= 10 -> CoralAlert
        batteryVal != null && batteryVal <= 19 -> Apricot
        readiness.charging == true -> Apricot
        batteryVal != null || readiness.charging != null -> InkPrimary
        else -> InkMuted
    }

    val tempText = tempVal?.let { formatTemp(it) } ?: "—"
    val tempColor = when {
        tempVal == null -> InkMuted
        tempVal >= 42.0 -> CoralAlert
        tempVal >= 38.0 -> Apricot
        else -> Turquoise
    }

    val thermalText = thermalStatusLabel(readiness.thermal)
    val thermalColor = thermalStatusColor(readiness.thermal)

    val busyText = busyVal?.let { formatPercent(it, decimals = 0) } ?: "—"
    val busyColor = when {
        busyVal == null -> InkMuted
        busyVal >= 25.0 -> CoralAlert
        busyVal >= 15.0 -> Apricot
        else -> Turquoise
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompactMetricCell(
            modifier = Modifier.weight(1f),
            label = batteryLabel,
            value = batteryText,
            valueColor = batteryColor,
        )
        CompactMetricCell(
            modifier = Modifier.weight(1f),
            label = "SICAKLIK",
            value = tempText,
            valueColor = tempColor,
        )
        CompactMetricCell(
            modifier = Modifier.weight(1f),
            label = "ISIL",
            value = thermalText,
            valueColor = thermalColor,
        )
        CompactMetricCell(
            modifier = Modifier.weight(1f),
            label = "ARKA YÜK",
            value = busyText,
            valueColor = busyColor,
        )
    }
}

@Composable
private fun CompactMetricCell(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    valueColor: Color,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavyAbyss.copy(alpha = 0.58f))
            .border(1.dp, NavyBorder.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = label,
            color = InkMuted,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun RunTraceDiagnosticsSection(
    trace: RunTrace?,
    pinnedCore: Int?,
    isStress: Boolean,
) {
    if (trace == null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = NavySurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, NavyBorder),
        ) {
            Text(
                text = "Bu kayıtta frekans ve tanı verisi bulunmuyor.",
                color = InkMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            )
        }
        return
    }

    val analysisCore = if (isStress) null else pinnedCore
    val analysisLines = remember(trace, analysisCore) {
        trace.analysis(analysisCore)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CpuFrequencyHistoryCard(
            trace = trace,
            pinnedCore = if (isStress) null else pinnedCore,
            isStress = isStress,
        )

        ReadinessSummaryCard(
            title = "Başlangıç koşulları",
            readiness = trace.start,
            compact = true,
        )

        ThermalAnalysisCard(lines = analysisLines)
    }
}

@Composable
private fun CpuFrequencyHistoryCard(
    trace: RunTrace,
    pinnedCore: Int?,
    isStress: Boolean,
) {
    val sortedSamples = remember(trace) { trace.samples.sortedBy { it.ms } }
    val coreCount = remember(sortedSamples) {
        sortedSamples.maxOfOrNull { it.mhz.size } ?: 0
    }
    val defaultCore = remember(trace, pinnedCore, coreCount) {
        if (pinnedCore != null && pinnedCore in 0 until coreCount) pinnedCore else ALL_CORES
    }
    var selectedCore by remember(trace, defaultCore) { mutableIntStateOf(defaultCore) }
    var selectedSampleIndex by remember(trace) { mutableIntStateOf(-1) }

    val safeSelectedCore = if (selectedCore in 0 until coreCount) selectedCore else ALL_CORES
    val totalMs = remember(trace, sortedSamples) {
        maxOf(trace.durationMs, sortedSamples.lastOrNull()?.ms ?: 0L, 1000L)
    }
    val splitMs = trace.splitMs?.takeIf { !isStress && it > 0L && it < totalMs }

    val displayedValues = remember(sortedSamples, safeSelectedCore, coreCount) {
        if (coreCount <= 0) {
            emptyList()
        } else if (safeSelectedCore == ALL_CORES) {
            sortedSamples.flatMap { pt -> pt.mhz.mapNotNull { it?.takeIf { m -> m > 0 } } }
        } else {
            sortedSamples.mapNotNull { pt -> pt.mhz.getOrNull(safeSelectedCore)?.takeIf { m -> m > 0 } }
        }
    }

    val missingCount = remember(sortedSamples, safeSelectedCore, coreCount) {
        if (coreCount <= 0) {
            0
        } else if (safeSelectedCore == ALL_CORES) {
            sortedSamples.count { pt -> pt.mhz.none { it != null && it > 0 } }
        } else {
            sortedSamples.count { pt ->
                val v = pt.mhz.getOrNull(safeSelectedCore)
                v == null || v <= 0
            }
        }
    }

    val activeSample = sortedSamples.getOrNull(selectedSampleIndex)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CPU Frekans Geçmişi",
                        color = InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (displayedValues.isNotEmpty()) "MHz · İncelemek için dokunun" else "MHz",
                        color = InkMuted,
                        fontSize = 11.sp,
                    )
                }
                if (sortedSamples.isNotEmpty()) {
                    Text(
                        text = "${sortedSamples.size} örnek",
                        color = InkMuted,
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }

            if (coreCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CoreFilterChip(
                        label = "Tümü",
                        dotColor = if (isStress) Apricot else Turquoise,
                        selected = safeSelectedCore == ALL_CORES,
                        onClick = { selectedCore = ALL_CORES },
                    )
                    for (coreIdx in 0 until coreCount) {
                        val isPinned = pinnedCore == coreIdx
                        CoreFilterChip(
                            label = if (isPinned) "CPU $coreIdx · Tek" else "CPU $coreIdx",
                            dotColor = coreColor(coreIdx),
                            selected = safeSelectedCore == coreIdx,
                            onClick = { selectedCore = coreIdx },
                        )
                    }
                }
            }

            if (sortedSamples.isEmpty() || displayedValues.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = NavyAbyss.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, NavyBorder.copy(alpha = 0.7f)),
                ) {
                    Text(
                        text = if (safeSelectedCore == ALL_CORES) {
                            "Bu ölçümde okunabilir CPU frekans verisi kaydedilmedi."
                        } else {
                            "CPU $safeSelectedCore için geçerli frekans verisi yok."
                        },
                        color = InkMuted,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                    )
                }
            } else {
                val rawMin = displayedValues.minOrNull() ?: 0
                val rawMax = displayedValues.maxOrNull() ?: 1000
                val avgMhz = displayedValues.average().roundToInt()
                val padSpan = ((rawMax - rawMin) * 0.10).coerceAtLeast(120.0)
                val yMin = (floor((rawMin - padSpan) / 200.0) * 200.0).toInt().coerceAtLeast(0)
                val yMax = (ceil((rawMax + padSpan) / 200.0) * 200.0).toInt().coerceAtLeast(yMin + 200)
                val yMid = (yMin + yMax) / 2

                if (activeSample != null) {
                    SelectedPointReadoutBar(
                        sample = activeSample,
                        selectedCore = safeSelectedCore,
                        splitMs = splitMs,
                        onClear = { selectedSampleIndex = -1 },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FrequencyStatPill(
                            modifier = Modifier.weight(1f),
                            label = "Tepe",
                            value = "$rawMax MHz",
                            accent = if (safeSelectedCore == ALL_CORES) Turquoise else coreColor(safeSelectedCore),
                        )
                        FrequencyStatPill(
                            modifier = Modifier.weight(1f),
                            label = "Ortalama",
                            value = "$avgMhz MHz",
                            accent = InkPrimary,
                        )
                        FrequencyStatPill(
                            modifier = Modifier.weight(1f),
                            label = "En düşük",
                            value = "$rawMin MHz",
                            accent = Apricot,
                        )
                    }
                }

                val chartHeight = 144.dp
                val yAxisWidth = 42.dp

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .width(yAxisWidth)
                            .height(chartHeight)
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text(
                            text = "$yMax",
                            color = InkMuted,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                        Text(
                            text = "$yMid",
                            color = InkMuted,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                        Text(
                            text = "$yMin",
                            color = InkMuted,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(chartHeight)
                            .clip(RoundedCornerShape(12.dp))
                            .background(NavyAbyss.copy(alpha = 0.52f))
                            .border(1.dp, NavyBorder.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .pointerInput(sortedSamples, totalMs) {
                                detectTapGestures { offset ->
                                    val pad = 8.dp.toPx()
                                    val idx = nearestSampleIndex(
                                        touchX = offset.x,
                                        canvasWidth = size.width.toFloat(),
                                        pad = pad,
                                        samples = sortedSamples,
                                        totalMs = totalMs,
                                    )
                                    selectedSampleIndex = if (selectedSampleIndex == idx) -1 else idx
                                }
                            }
                            .pointerInput(sortedSamples, totalMs) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        val pad = 8.dp.toPx()
                                        selectedSampleIndex = nearestSampleIndex(
                                            touchX = offset.x,
                                            canvasWidth = size.width.toFloat(),
                                            pad = pad,
                                            samples = sortedSamples,
                                            totalMs = totalMs,
                                        )
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val pad = 8.dp.toPx()
                                        selectedSampleIndex = nearestSampleIndex(
                                            touchX = change.position.x,
                                            canvasWidth = size.width.toFloat(),
                                            pad = pad,
                                            samples = sortedSamples,
                                            totalMs = totalMs,
                                        )
                                    },
                                )
                            },
                    ) {
                        val hPad = 8.dp.toPx()
                        val topPad = 10.dp.toPx()
                        val bottomPad = 12.dp.toPx()
                        val chartW = (size.width - hPad * 2f).coerceAtLeast(1f)
                        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                        val yRange = (yMax - yMin).coerceAtLeast(1).toFloat()

                        fun xForMs(ms: Long): Float {
                            val frac = (ms.coerceIn(0L, totalMs).toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                            return hPad + chartW * frac
                        }

                        fun yForMhz(mhz: Int): Float {
                            val norm = ((mhz - yMin).toFloat() / yRange).coerceIn(0f, 1f)
                            return topPad + chartH * (1f - norm)
                        }

                        if (splitMs != null) {
                            val sx = xForMs(splitMs)
                            drawRect(
                                color = Turquoise.copy(alpha = 0.045f),
                                topLeft = Offset(hPad, topPad),
                                size = Size((sx - hPad).coerceAtLeast(0f), chartH),
                            )
                            drawRect(
                                color = Apricot.copy(alpha = 0.045f),
                                topLeft = Offset(sx, topPad),
                                size = Size((hPad + chartW - sx).coerceAtLeast(0f), chartH),
                            )
                        }

                        val gridDash = PathEffect.dashPathEffect(floatArrayOf(7f, 7f))
                        for (row in 0..2) {
                            val y = topPad + chartH * (row / 2f)
                            drawLine(
                                color = NavyBorder.copy(alpha = 0.55f),
                                start = Offset(hPad, y),
                                end = Offset(hPad + chartW, y),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = gridDash,
                            )
                        }

                        val stripY = topPad + chartH + 4.dp.toPx()
                        val stripH = 3.dp.toPx()
                        for (i in sortedSamples.indices) {
                            val th = sortedSamples[i].thermal ?: continue
                            if (th <= 0) continue
                            val startX = xForMs(sortedSamples[i].ms)
                            val endX = if (i + 1 < sortedSamples.size) {
                                xForMs(sortedSamples[i + 1].ms)
                            } else {
                                (startX + 4.dp.toPx()).coerceAtMost(hPad + chartW)
                            }
                            drawRect(
                                color = thermalStatusColor(th).copy(alpha = 0.78f),
                                topLeft = Offset(startX, stripY),
                                size = Size((endX - startX).coerceAtLeast(2.dp.toPx()), stripH),
                            )
                        }

                        if (splitMs != null) {
                            val sx = xForMs(splitMs)
                            drawLine(
                                color = Apricot.copy(alpha = 0.85f),
                                start = Offset(sx, topPad),
                                end = Offset(sx, topPad + chartH),
                                strokeWidth = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                            )
                        }

                        val coresToDraw = if (safeSelectedCore == ALL_CORES) {
                            (0 until coreCount).toList()
                        } else {
                            listOf(safeSelectedCore)
                        }

                        val singleSeries = coresToDraw.size == 1
                        coresToDraw.forEach { coreIdx ->
                            val baseColor = coreColor(coreIdx)
                            val isEmphasized = singleSeries || pinnedCore == coreIdx
                            val strokeColor = if (isEmphasized) baseColor else baseColor.copy(alpha = 0.72f)
                            val strokeW = if (isEmphasized) 2.2.dp.toPx() else 1.35.dp.toPx()

                            val segments = mutableListOf<MutableList<Offset>>()
                            var current = mutableListOf<Offset>()
                            for (sample in sortedSamples) {
                                val mhz = sample.mhz.getOrNull(coreIdx)?.takeIf { it > 0 }
                                if (mhz == null) {
                                    if (current.isNotEmpty()) {
                                        segments.add(current)
                                        current = mutableListOf()
                                    }
                                } else {
                                    current.add(Offset(xForMs(sample.ms), yForMhz(mhz)))
                                }
                            }
                            if (current.isNotEmpty()) {
                                segments.add(current)
                            }

                            segments.forEach { seg ->
                                if (seg.size >= 2) {
                                    val linePath = Path().apply {
                                        moveTo(seg.first().x, seg.first().y)
                                        for (i in 1 until seg.size) {
                                            lineTo(seg[i].x, seg[i].y)
                                        }
                                    }
                                    if (singleSeries) {
                                        val fillPath = Path().apply {
                                            addPath(linePath)
                                            lineTo(seg.last().x, topPad + chartH)
                                            lineTo(seg.first().x, topPad + chartH)
                                            close()
                                        }
                                        drawPath(
                                            path = fillPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(baseColor.copy(alpha = 0.22f), Color.Transparent),
                                                startY = topPad,
                                                endY = topPad + chartH,
                                            ),
                                        )
                                    }
                                    drawPath(
                                        path = linePath,
                                        color = strokeColor,
                                        style = Stroke(
                                            width = strokeW,
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round,
                                        ),
                                    )
                                } else if (seg.size == 1) {
                                    drawCircle(
                                        color = strokeColor,
                                        radius = if (isEmphasized) 3.dp.toPx() else 2.2.dp.toPx(),
                                        center = seg.first(),
                                    )
                                }
                            }
                        }

                        if (activeSample != null) {
                            val cx = xForMs(activeSample.ms)
                            drawLine(
                                color = InkPrimary.copy(alpha = 0.55f),
                                start = Offset(cx, topPad),
                                end = Offset(cx, topPad + chartH),
                                strokeWidth = 1.2.dp.toPx(),
                            )
                            coresToDraw.forEach { coreIdx ->
                                val mhz = activeSample.mhz.getOrNull(coreIdx)?.takeIf { it > 0 } ?: return@forEach
                                val pt = Offset(cx, yForMhz(mhz))
                                val c = coreColor(coreIdx)
                                drawCircle(
                                    color = c.copy(alpha = 0.32f),
                                    radius = if (singleSeries) 7.5.dp.toPx() else 5.dp.toPx(),
                                    center = pt,
                                )
                                drawCircle(
                                    color = InkPrimary,
                                    radius = if (singleSeries) 3.6.dp.toPx() else 2.4.dp.toPx(),
                                    center = pt,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = yAxisWidth + 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "0 sn",
                        color = InkMuted,
                        fontSize = 10.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = formatAxisSeconds(totalMs / 2L),
                        color = InkMuted,
                        fontSize = 10.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = formatAxisSeconds(totalMs),
                        color = InkMuted,
                        fontSize = 10.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (splitMs != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LegendChip(color = Turquoise, label = "Tek")
                            LegendChip(color = Apricot, label = "Çok · ${formatPreciseSeconds(splitMs)}")
                        }
                    } else {
                        Text(
                            text = if (safeSelectedCore == ALL_CORES) {
                                "$coreCount çekirdek"
                            } else {
                                "CPU $safeSelectedCore"
                            },
                            color = InkMuted,
                            fontSize = 10.5.sp,
                        )
                    }

                    if (missingCount > 0) {
                        Text(
                            text = "$missingCount eksik örnek",
                            color = InkMuted,
                            fontSize = 10.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoreFilterChip(
    label: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(role = Role.Tab, onClick = onClick),
        color = if (selected) dotColor.copy(alpha = 0.18f) else NavyAbyss.copy(alpha = 0.55f),
        shape = shape,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) dotColor.copy(alpha = 0.72f) else NavyBorder,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                color = if (selected) InkPrimary else InkSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SelectedPointReadoutBar(
    sample: CpuPoint,
    selectedCore: Int,
    splitMs: Long?,
    onClear: () -> Unit,
) {
    val phaseLabel = when {
        splitMs == null -> null
        sample.ms < splitMs -> "Tek çekirdek"
        else -> "Çok çekirdek"
    }
    val mhzSummary = if (selectedCore == ALL_CORES) {
        val valid = sample.mhz.mapNotNull { it?.takeIf { m -> m > 0 } }
        if (valid.isEmpty()) {
            "Veri yok"
        } else {
            val peak = valid.maxOrNull() ?: 0
            val avg = valid.average().roundToInt()
            "Tepe $peak · Ort $avg MHz"
        }
    } else {
        val v = sample.mhz.getOrNull(selectedCore)?.takeIf { it > 0 }
        if (v != null) "CPU $selectedCore: $v MHz" else "CPU $selectedCore: Veri yok"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurfaceElevated,
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, Turquoise.copy(alpha = 0.42f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = formatPreciseSeconds(sample.ms),
                        color = Turquoise,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    if (phaseLabel != null) {
                        Text(
                            text = "· $phaseLabel",
                            color = InkSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    if (sample.thermal != null) {
                        MiniBadge(
                            text = "Isıl: ${thermalStatusLabel(sample.thermal)}",
                            color = thermalStatusColor(sample.thermal),
                            bg = NavyAbyss.copy(alpha = 0.7f),
                        )
                    }
                }
                Text(
                    text = mhzSummary,
                    color = InkPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                color = NavyAbyss.copy(alpha = 0.65f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, NavyBorder),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onClear),
            ) {
                Text(
                    text = "Özet",
                    color = InkSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun FrequencyStatPill(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    accent: Color,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavyAbyss.copy(alpha = 0.55f))
            .border(1.dp, NavyBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = label,
            color = InkMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            text = value,
            color = accent,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ThermalAnalysisCard(lines: List<String>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = "Termal ve frekans analizi",
                color = Apricot,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )

            if (lines.isEmpty()) {
                Text(
                    text = "Bu kayıt için ek analiz notu bulunmuyor.",
                    color = InkMuted,
                    fontSize = 12.sp,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    lines.forEach { line ->
                        val bulletColor = analysisLineColor(line)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(5.5.dp)
                                    .clip(CircleShape)
                                    .background(bulletColor),
                            )
                            Text(
                                text = line,
                                color = InkPrimary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun analysisLineColor(line: String): Color {
    val lower = line.lowercase(TrLocale)
    return when {
        lower.contains("kritik") || lower.contains("acil") || lower.contains("yüksek termal") ||
            lower.contains("yüksek sıcaklık") -> CoralAlert
        lower.contains("düş") || lower.contains("kıs") || lower.contains("ısın") ||
            lower.contains("sıcak") || lower.contains("etkileyebilir") || lower.contains("yükseldi") -> Apricot
        lower.contains("eksik") || lower.contains("yetersiz") || lower.contains("örnek yok") ||
            lower.contains("kıyaslanmadı") || lower.contains("yapılamadı") -> InkSecondary
        else -> Turquoise
    }
}

private fun coreColor(coreIndex: Int): Color =
    CorePalette[coreIndex.coerceAtLeast(0) % CorePalette.size]

private fun nearestSampleIndex(
    touchX: Float,
    canvasWidth: Float,
    pad: Float,
    samples: List<CpuPoint>,
    totalMs: Long,
): Int {
    if (samples.isEmpty()) return -1
    val chartW = (canvasWidth - pad * 2f).coerceAtLeast(1f)
    val frac = ((touchX - pad) / chartW).coerceIn(0f, 1f)
    val targetMs = (frac * totalMs.toFloat()).toLong()
    var bestIdx = 0
    var bestDiff = Long.MAX_VALUE
    for (i in samples.indices) {
        val diff = abs(samples[i].ms - targetMs)
        if (diff < bestDiff) {
            bestDiff = diff
            bestIdx = i
        }
    }
    return bestIdx
}

private fun formatAxisSeconds(ms: Long): String {
    val sec = (ms.coerceAtLeast(0L) / 1000.0).roundToInt()
    return "$sec sn"
}

private fun formatPreciseSeconds(ms: Long): String {
    val sec = ms.coerceAtLeast(0L) / 1000.0
    return if (sec >= 100.0) {
        String.format(TrLocale, "%.0f sn", sec)
    } else {
        String.format(TrLocale, "%.1f sn", sec)
    }
}

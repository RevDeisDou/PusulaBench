package dev.pusula.bench

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun MonitoringStatusCard(
    monitoring: String,
    onMonitoring: () -> Unit,
    enabled: Boolean,
) {
    val statusText = monitoring.ifBlank { "Standart izleme" }
    val lowerStatus = monitoring.lowercase(TrLocale)
    val hasShizukuActive = lowerStatus == "shizuku etkin"
    val isDirectLegacy = lowerStatus == "doğrudan izleme"
    val dotColor = if (hasShizukuActive || isDirectLegacy) Turquoise else Apricot

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )

            Text(
                text = statusText,
                color = InkPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (enabled && !isDirectLegacy) {
                val buttonShape = RoundedCornerShape(9.dp)
                Surface(
                    color = if (hasShizukuActive) TurquoiseTint else NavySurfaceElevated,
                    shape = buttonShape,
                    border = BorderStroke(
                        1.dp,
                        if (hasShizukuActive) Turquoise.copy(alpha = 0.45f) else NavyBorder,
                    ),
                    modifier = Modifier
                        .clip(buttonShape)
                        .clickable(role = Role.Button, onClick = onMonitoring),
                ) {
                    Text(
                        text = "Shizuku",
                        color = if (hasShizukuActive) Turquoise else InkSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ModeSelectorCard(
    selectedMode: BenchMode,
    stressSeconds: Int,
    onSelectMode: (BenchMode) -> Unit,
    onSelectStressSeconds: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavyAbyss.copy(alpha = 0.72f))
                    .border(1.dp, NavyBorder.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ModeSegmentButton(
                    modifier = Modifier.weight(1f),
                    title = "Normal",
                    subtitle = "~60 sn",
                    selected = selectedMode == BenchMode.Normal,
                    accent = Turquoise,
                    accentTint = TurquoiseTint,
                    onClick = { onSelectMode(BenchMode.Normal) },
                )
                ModeSegmentButton(
                    modifier = Modifier.weight(1f),
                    title = "Modern",
                    subtitle = "~35 sn",
                    selected = selectedMode == BenchMode.Modern,
                    accent = IndigoModern,
                    accentTint = IndigoTint,
                    onClick = { onSelectMode(BenchMode.Modern) },
                )
                ModeSegmentButton(
                    modifier = Modifier.weight(1f),
                    title = "GPU",
                    subtitle = "~18 sn",
                    selected = selectedMode == BenchMode.Gpu,
                    accent = EmeraldGpu,
                    accentTint = EmeraldTint,
                    onClick = { onSelectMode(BenchMode.Gpu) },
                )
                ModeSegmentButton(
                    modifier = Modifier.weight(1f),
                    title = "Stres",
                    subtitle = "$stressSeconds sn",
                    selected = selectedMode == BenchMode.Stress,
                    accent = Apricot,
                    accentTint = ApricotTint,
                    onClick = { onSelectMode(BenchMode.Stress) },
                )
            }

            if (selectedMode == BenchMode.Stress) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Süre",
                        color = InkMuted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    StressDurations.forEach { sec ->
                        val active = sec == stressSeconds
                        val pillShape = RoundedCornerShape(10.dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(pillShape)
                                .clickable(role = Role.Button) { onSelectStressSeconds(sec) },
                            color = if (active) ApricotTint else NavyAbyss.copy(alpha = 0.55f),
                            shape = pillShape,
                            border = BorderStroke(
                                1.dp,
                                if (active) Apricot.copy(alpha = 0.75f) else NavyBorder,
                            ),
                        ) {
                            Text(
                                text = "$sec sn",
                                color = if (active) Apricot else InkSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    accentTint: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Surface(
        modifier = modifier
            .clip(shape)
            .clickable(role = Role.Tab, onClick = onClick),
        color = if (selected) accentTint else Color.Transparent,
        shape = shape,
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.55f)) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = title,
                color = if (selected) accent else InkPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = if (selected) accent.copy(alpha = 0.85f) else InkMuted,
                fontSize = 10.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun LiveTelemetryCard(
    live: LiveSample?,
    threads: Int,
    monitoring: String,
    compactHeader: Boolean,
) {
    val usageList = live?.usage.orEmpty()
    val mhzList = live?.mhz.orEmpty()
    val coreCount = maxOf(usageList.size, mhzList.size, threads.coerceAtLeast(1))
    val peakMhzRef = remember { intArrayOf(2400) }
    val currentMaxMhz = mhzList.mapNotNull { it?.takeIf { m -> m > 0 } }.maxOrNull() ?: 0
    if (currentMaxMhz > peakMhzRef[0]) {
        peakMhzRef[0] = currentMaxMhz
    }
    val freqScaleMhz = maxOf(peakMhzRef[0], currentMaxMhz, 1000).toFloat()
    val appPct = live?.appPercent?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)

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
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = "Canlı çekirdekler",
                        color = InkPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (compactHeader && monitoring.isNotBlank()) {
                        Text(
                            text = monitoring,
                            color = InkMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    color = NavySurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (appPct != null) Turquoise.copy(alpha = 0.4f) else NavyBorder,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "Uygulama",
                            color = InkSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = formatPercent(appPct, decimals = 1),
                            color = if (appPct != null) Turquoise else InkMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendChip(color = Turquoise, label = "Kullanım")
                    LegendChip(color = Apricot, label = "Frekans")
                }
                Text(
                    text = if (currentMaxMhz > 0) "Tepe ${peakMhzRef[0]} MHz" else "Frekans —",
                    color = InkMuted,
                    fontSize = 10.5.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp),
            ) {
                val topPad = 4.dp.toPx()
                val bottomPad = 4.dp.toPx()
                val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                for (step in 0..2) {
                    val y = topPad + chartH * (step / 2f)
                    drawLine(
                        color = NavyBorder.copy(alpha = 0.5f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val slotW = size.width / coreCount.toFloat()
                val slotPad = (slotW * 0.14f).coerceIn(2.dp.toPx(), 6.dp.toPx())
                val innerGap = (slotW * 0.08f).coerceIn(1.5.dp.toPx(), 3.dp.toPx())
                val barW = ((slotW - slotPad * 2f - innerGap) / 2f).coerceAtLeast(2.dp.toPx())
                val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())

                for (i in 0 until coreCount) {
                    val leftX = i * slotW + slotPad
                    val usageX = leftX
                    val freqX = leftX + barW + innerGap

                    drawRoundRect(
                        color = NavyTrack,
                        topLeft = Offset(usageX, topPad),
                        size = Size(barW, chartH),
                        cornerRadius = radius,
                    )
                    drawRoundRect(
                        color = NavyTrack,
                        topLeft = Offset(freqX, topPad),
                        size = Size(barW, chartH),
                        cornerRadius = radius,
                    )

                    val u = usageList.getOrNull(i)?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
                    if (u != null && u > 0.0) {
                        val h = (chartH * (u.toFloat() / 100f)).coerceAtLeast(2.dp.toPx())
                        drawRoundRect(
                            color = Turquoise,
                            topLeft = Offset(usageX, topPad + chartH - h),
                            size = Size(barW, h),
                            cornerRadius = radius,
                        )
                    }

                    val m = mhzList.getOrNull(i)?.takeIf { it > 0 }
                    if (m != null) {
                        val frac = (m.toFloat() / freqScaleMhz).coerceIn(0f, 1f)
                        val h = (chartH * frac).coerceAtLeast(2.dp.toPx())
                        drawRoundRect(
                            color = Apricot,
                            topLeft = Offset(freqX, topPad + chartH - h),
                            size = Size(barW, h),
                            cornerRadius = radius,
                        )
                    }
                }
            }

            val cols = if (coreCount <= 3) coreCount else 4
            val rowCount = (coreCount + cols - 1) / cols
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (r in 0 until rowCount) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        for (c in 0 until cols) {
                            val idx = r * cols + c
                            if (idx < coreCount) {
                                val u = usageList.getOrNull(idx)?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
                                val m = mhzList.getOrNull(idx)?.takeIf { it > 0 }
                                CoreLiveTile(
                                    modifier = Modifier.weight(1f),
                                    coreIndex = idx,
                                    usage = u,
                                    mhz = m,
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoreLiveTile(
    modifier: Modifier = Modifier,
    coreIndex: Int,
    usage: Double?,
    mhz: Int?,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(NavyAbyss.copy(alpha = 0.65f))
            .border(1.dp, NavyBorder.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
            .padding(horizontal = 5.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = "CPU $coreIndex",
            color = InkMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        Text(
            text = usage?.let { "%${it.roundToInt()}" } ?: "—",
            color = if (usage != null) Turquoise else InkMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        Text(
            text = mhz?.let { "$it MHz" } ?: "—",
            color = if (mhz != null) Apricot else InkMuted,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun EmptyStressReadyCard(
    selectedSeconds: Int,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IdleCompassDial(modifier = Modifier.size(72.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "Stres testine hazır",
                    color = InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
                Text(
                    text = "Tüm çekirdekleri $selectedSeconds saniye yük altında tutarak ısınma ve kararlılığı ölçer.",
                    color = InkSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun SelectedStressSection(
    result: StressResult,
    isLatest: Boolean,
) {
    var detailsExpanded by remember(result.time) { mutableStateOf(false) }

    val validRates = result.rates.filter { it.isFinite() && it >= 0.0 }
    val avgRate = if (validRates.isNotEmpty()) validRates.average() else null
    val peakRate = validRates.maxOrNull()
    val minRate = validRates.minOrNull()
    val firstRate = validRates.firstOrNull()
    val lastRate = validRates.lastOrNull()

    val startT = result.startTemp?.takeIf { it.isFinite() }
    val endT = result.endTemp?.takeIf { it.isFinite() }
    val tempDelta = if (startT != null && endT != null) endT - startT else null
    val hasTemp = startT != null || endT != null

    val retAccent = retentionColor(result.retention)
    val retTint = when {
        !result.retention.isFinite() -> NavySurfaceElevated
        result.retention >= 90.0 -> TurquoiseTint
        result.retention >= 75.0 -> ApricotTint
        else -> CoralTint
    }

    val tempAccent = when {
        tempDelta != null && tempDelta >= 5.0 -> CoralAlert
        tempDelta != null && tempDelta >= 2.0 -> Apricot
        hasTemp -> Turquoise
        else -> thermalStatusColor(result.thermal)
    }
    val tempTint = when (tempAccent) {
        CoralAlert -> CoralTint
        Apricot -> ApricotTint
        Turquoise -> TurquoiseTint
        else -> NavySurfaceElevated
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isLatest) "SON STRES SONUCU" else "STRES KAYDI",
                color = if (isLatest) Apricot else Turquoise,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(
                text = "${formatTimestamp(result.time)} · ${result.seconds} sn",
                color = InkSecondary,
                fontSize = 11.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StressHeroCard(
                modifier = Modifier.weight(1f),
                title = "Başarım Koruma",
                value = formatPercent(result.retention, decimals = 1),
                subtitle = "${result.seconds} sn kararlılık",
                accent = retAccent,
                accentTint = retTint,
            )
            if (hasTemp) {
                StressHeroCard(
                    modifier = Modifier.weight(1f),
                    title = "Pil Sıcaklığı",
                    value = when {
                        tempDelta != null -> formatTempDelta(tempDelta)
                        endT != null -> formatTemp(endT)
                        else -> formatTemp(startT!!)
                    },
                    subtitle = when {
                        startT != null && endT != null -> "${formatTemp(startT)} → ${formatTemp(endT)}"
                        else -> "Anlık ölçüm"
                    },
                    accent = tempAccent,
                    accentTint = tempTint,
                )
            } else {
                StressHeroCard(
                    modifier = Modifier.weight(1f),
                    title = "Isıl Durum",
                    value = thermalStatusLabel(result.thermal),
                    subtitle = "${result.seconds} sn yük",
                    accent = thermalStatusColor(result.thermal),
                    accentTint = tempTint,
                )
            }
        }

        PowerSummaryCard(power = result.power, isLive = false)

        if (hasTemp && result.thermal != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = NavySurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, NavyBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Isıl durum",
                        color = InkSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    MiniBadge(
                        text = thermalStatusLabel(result.thermal),
                        color = thermalStatusColor(result.thermal),
                        bg = when (thermalStatusColor(result.thermal)) {
                            CoralAlert -> CoralTint
                            Apricot -> ApricotTint
                            Turquoise -> TurquoiseTint
                            else -> NavySurfaceElevated
                        },
                    )
                }
            }
        }

        DetailsToggleCard(
            expanded = detailsExpanded,
            subtitle = if (result.trace != null) "Hız (iş/s), frekans ve tanı" else "Hız verileri (iş/s)",
            onToggle = { detailsExpanded = !detailsExpanded },
        )

        if (detailsExpanded) {
            StressThroughputDetailsCard(
                avgRate = avgRate,
                peakRate = peakRate,
                firstRate = firstRate,
                lastRate = lastRate,
                minRate = minRate,
            )

            StressRatesChartCard(
                rates = result.rates,
                seconds = result.seconds,
            )

            RunTraceDiagnosticsSection(
                trace = result.trace,
                pinnedCore = null,
                isStress = true,
            )
        }
    }
}

@Composable
private fun StressHeroCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    accentTint: Color,
) {
    Surface(
        modifier = modifier,
        color = NavySurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.36f)),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp),
            ) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(accentTint.copy(alpha = 0.55f), Color.Transparent),
                    ),
                )
                drawLine(
                    color = accent,
                    start = Offset(16.dp.toPx(), 0f),
                    end = Offset(size.width - 16.dp.toPx(), 0f),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Text(
                        text = title,
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = value,
                    color = InkPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = subtitle,
                    color = InkSecondary,
                    fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StressThroughputDetailsCard(
    avgRate: Double?,
    peakRate: Double?,
    firstRate: Double?,
    lastRate: Double?,
    minRate: Double?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Ham hız (iş/s)",
                color = InkPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StressRateMiniTile(
                    modifier = Modifier.weight(1f),
                    label = "Ortalama",
                    value = avgRate?.let { formatRateNumber(it) } ?: "—",
                    valueColor = Turquoise,
                )
                StressRateMiniTile(
                    modifier = Modifier.weight(1f),
                    label = "Tepe",
                    value = peakRate?.let { formatRateNumber(it) } ?: "—",
                    valueColor = Apricot,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StressRateMiniTile(
                    modifier = Modifier.weight(1f),
                    label = "İlk sn",
                    value = firstRate?.let { formatRateNumber(it) } ?: "—",
                )
                StressRateMiniTile(
                    modifier = Modifier.weight(1f),
                    label = "Son sn",
                    value = lastRate?.let { formatRateNumber(it) } ?: "—",
                )
                StressRateMiniTile(
                    modifier = Modifier.weight(1f),
                    label = "En düşük",
                    value = minRate?.let { formatRateNumber(it) } ?: "—",
                )
            }
        }
    }
}

@Composable
private fun StressRateMiniTile(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    valueColor: Color = InkPrimary,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavyAbyss.copy(alpha = 0.55f))
            .border(1.dp, NavyBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = InkMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun StressRatesChartCard(
    rates: List<Double>,
    seconds: Int,
) {
    val points = rates.mapIndexedNotNull { idx, v ->
        v.takeIf { it.isFinite() && it >= 0.0 }?.let { idx to it }
    }
    val totalSec = maxOf(seconds, rates.size, 1)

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
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Saniye Başı Hız",
                    color = InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (points.isNotEmpty()) {
                    Text(
                        text = "Tepe ${formatRateNumber(points.maxOf { it.second })} iş/s",
                        color = Turquoise,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }

            if (points.isEmpty()) {
                Text(
                    text = "Saniye başı ölçüm örneği bulunamadı.",
                    color = InkMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            } else {
                val minVal = points.minOf { it.second }
                val maxVal = points.maxOf { it.second }
                val avgVal = points.map { it.second }.average()
                val span = (maxVal - minVal).coerceAtLeast(maxVal * 0.12).coerceAtLeast(1.0)
                val yMin = (minVal - span * 0.15).coerceAtLeast(0.0)
                val yMax = maxVal + span * 0.15
                val maxIndex = (rates.size - 1).coerceAtLeast(1)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(124.dp),
                ) {
                    val leftPad = 4.dp.toPx()
                    val rightPad = 4.dp.toPx()
                    val topPad = 10.dp.toPx()
                    val bottomPad = 10.dp.toPx()
                    val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                    for (row in 0..2) {
                        val y = topPad + chartH * (row / 2f)
                        drawLine(
                            color = NavyBorder.copy(alpha = 0.6f),
                            start = Offset(leftPad, y),
                            end = Offset(size.width - rightPad, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect,
                        )
                    }

                    fun yFor(v: Double): Float {
                        val norm = ((v - yMin) / (yMax - yMin).coerceAtLeast(1e-9)).toFloat().coerceIn(0f, 1f)
                        return topPad + chartH * (1f - norm)
                    }

                    val avgY = yFor(avgVal)
                    drawLine(
                        color = Apricot.copy(alpha = 0.65f),
                        start = Offset(leftPad, avgY),
                        end = Offset(size.width - rightPad, avgY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)),
                    )

                    val offsets = points.map { (idx, v) ->
                        val x = if (points.size == 1) {
                            leftPad + chartW / 2f
                        } else {
                            leftPad + chartW * (idx.toFloat() / maxIndex.toFloat())
                        }
                        Offset(x, yFor(v))
                    }

                    if (offsets.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(offsets.first().x, offsets.first().y)
                            for (i in 1 until offsets.size) {
                                lineTo(offsets[i].x, offsets[i].y)
                            }
                        }
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(offsets.last().x, topPad + chartH)
                            lineTo(offsets.first().x, topPad + chartH)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(Turquoise.copy(alpha = 0.24f), Color.Transparent),
                                startY = topPad,
                                endY = topPad + chartH,
                            ),
                        )
                        drawPath(
                            path = linePath,
                            color = Turquoise,
                            style = Stroke(
                                width = 2.2.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    } else {
                        drawCircle(
                            color = Turquoise,
                            radius = 4.dp.toPx(),
                            center = offsets.first(),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "0 sn",
                        color = InkMuted,
                        fontSize = 10.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LegendChip(color = Turquoise, label = "Hız (iş/s)")
                        LegendChip(color = Apricot, label = "Ort. ${formatRateNumber(avgVal)}")
                    }
                    Text(
                        text = "$totalSec sn",
                        color = InkMuted,
                        fontSize = 10.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

@Composable
internal fun StressTrendCard(
    stressHistory: List<StressResult>,
    selectedIndex: Int,
) {
    val maxPoints = 10
    val recentSlice = stressHistory.take(maxPoints)
    val chronological = recentSlice.asReversed()
    val highlightedChronoIndex = if (selectedIndex < recentSlice.size) {
        (recentSlice.size - 1) - selectedIndex
    } else {
        -1
    }

    val retentions = chronological.map { it.retention.takeIf { r -> r.isFinite() } ?: 0.0 }
    val minRet = (retentions.minOrNull() ?: 0.0).coerceAtMost(70.0)
    val maxRet = (retentions.maxOrNull() ?: 100.0).coerceAtLeast(100.0)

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
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Koruma Eğilimi",
                    color = InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Son ${chronological.size} test",
                    color = InkMuted,
                    fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp),
            ) {
                val leftPad = 6.dp.toPx()
                val rightPad = 6.dp.toPx()
                val topPad = 10.dp.toPx()
                val bottomPad = 10.dp.toPx()
                val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                for (row in 0..2) {
                    val y = topPad + chartH * (row / 2f)
                    drawLine(
                        color = NavyBorder.copy(alpha = 0.6f),
                        start = Offset(leftPad, y),
                        end = Offset(size.width - rightPad, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                }

                val count = chronological.size
                val stepX = if (count > 1) chartW / (count - 1).toFloat() else 0f
                val pts = retentions.mapIndexed { i, r ->
                    val x = leftPad + stepX * i
                    val norm = ((r - minRet) / (maxRet - minRet).coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
                    Offset(x, topPad + chartH * (1f - norm))
                }

                if (pts.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(pts.first().x, pts.first().y)
                        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                    }
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(pts.last().x, topPad + chartH)
                        lineTo(pts.first().x, topPad + chartH)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(Apricot.copy(alpha = 0.22f), Color.Transparent),
                            startY = topPad,
                            endY = topPad + chartH,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = Apricot,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                pts.forEachIndexed { i, pt ->
                    val selected = i == highlightedChronoIndex
                    if (selected) {
                        drawCircle(Apricot.copy(alpha = 0.30f), radius = 8.dp.toPx(), center = pt)
                    }
                    drawCircle(
                        color = if (selected) InkPrimary else Apricot,
                        radius = if (selected) 4.dp.toPx() else 2.8.dp.toPx(),
                        center = pt,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "Eski", color = InkMuted, fontSize = 10.sp)
                LegendChip(color = Apricot, label = "Koruma (%)")
                Text(text = "Yeni", color = InkMuted, fontSize = 10.sp)
            }
        }
    }
}

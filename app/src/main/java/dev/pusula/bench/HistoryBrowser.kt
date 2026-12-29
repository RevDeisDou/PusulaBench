package dev.pusula.bench

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

internal enum class HistoryFilter(val label: String) {
    All("Tümü"),
    CpuV2("Normal"),
    Modern("Modern"),
    Gpu("GPU"),
    CpuV1("Eski profil"),
    Stress("Stres"),
}

internal sealed interface HistoryEntry {
    val key: String
    val time: Long

    data class Normal(override val key: String, val run: RunResult) : HistoryEntry {
        override val time: Long get() = run.time
    }

    data class Modern(override val key: String, val run: RunResult) : HistoryEntry {
        override val time: Long get() = run.time
    }

    data class Gpu(override val key: String, val result: GpuResult) : HistoryEntry {
        override val time: Long get() = result.time
    }

    data class Stress(override val key: String, val result: StressResult) : HistoryEntry {
        override val time: Long get() = result.time
    }
}

internal fun historyRows(
    history: List<RunResult>,
    stressHistory: List<StressResult>,
    selectedFilter: HistoryFilter,
    modernHistory: List<RunResult> = emptyList(),
    gpuHistory: List<GpuResult> = emptyList(),
): List<HistoryEntry> =
    buildList {
        if (selectedFilter == HistoryFilter.All || selectedFilter == HistoryFilter.CpuV2 || selectedFilter == HistoryFilter.CpuV1) {
            history.forEachIndexed { index, run ->
                val match = when (selectedFilter) {
                    HistoryFilter.All -> true
                    HistoryFilter.CpuV2 -> run.isV3()
                    HistoryFilter.CpuV1 -> run.isLegacy()
                    HistoryFilter.Modern, HistoryFilter.Gpu, HistoryFilter.Stress -> false
                }
                if (match) add(HistoryEntry.Normal("n_${run.time}_$index", run))
            }
        }
        if (selectedFilter == HistoryFilter.All || selectedFilter == HistoryFilter.Modern) {
            modernHistory.forEachIndexed { index, run ->
                add(HistoryEntry.Modern("m_${run.time}_$index", run))
            }
        }
        if (selectedFilter == HistoryFilter.All || selectedFilter == HistoryFilter.Gpu) {
            gpuHistory.forEachIndexed { index, result ->
                add(HistoryEntry.Gpu("g_${result.time}_$index", result))
            }
        }
        if (selectedFilter == HistoryFilter.All || selectedFilter == HistoryFilter.Stress) {
            stressHistory.forEachIndexed { index, result ->
                add(HistoryEntry.Stress("s_${result.time}_$index", result))
            }
        }
    }.sortedByDescending { it.time }

@Composable
internal fun HistoryBrowser(
    history: List<RunResult>,
    stressHistory: List<StressResult>,
    onBack: () -> Unit,
    onNormal: (RunResult) -> Unit,
    onStress: (StressResult) -> Unit,
    modernHistory: List<RunResult> = emptyList(),
    onModern: (RunResult) -> Unit = onNormal,
    gpuHistory: List<GpuResult> = emptyList(),
    onGpu: (GpuResult) -> Unit = {},
) {
    BackHandler(onBack = onBack)

    var selectedFilterOrdinal by rememberSaveable { mutableIntStateOf(HistoryFilter.All.ordinal) }
    val selectedFilter = HistoryFilter.entries.getOrElse(selectedFilterOrdinal) { HistoryFilter.All }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val counts = remember(history, modernHistory, gpuHistory, stressHistory) {
        val current = history.count { it.isV3() }
        val legacy = history.count { it.isLegacy() }
        val modern = modernHistory.size
        val gpu = gpuHistory.size
        val stress = stressHistory.size
        mapOf(
            HistoryFilter.All to (history.size + modern + gpu + stress),
            HistoryFilter.CpuV2 to current,
            HistoryFilter.Modern to modern,
            HistoryFilter.Gpu to gpu,
            HistoryFilter.CpuV1 to legacy,
            HistoryFilter.Stress to stress,
        )
    }

    val entries = remember(history, modernHistory, gpuHistory, stressHistory, selectedFilter) {
        historyRows(history, stressHistory, selectedFilter, modernHistory, gpuHistory)
    }

    val totalCount = history.size + modernHistory.size + gpuHistory.size + stressHistory.size
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    MaterialTheme(colorScheme = PusulaColorScheme) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(NavyAbyss),
        ) {
            AmbientNavyBackdrop(modifier = Modifier.fillMaxSize())

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                HistoryTopBar(
                    totalCount = entries.size,
                    onBack = onBack,
                )

                HistoryFilterRow(
                    selected = selectedFilter,
                    counts = counts,
                    onSelect = { filter ->
                        if (filter != selectedFilter) {
                            selectedFilterOrdinal = filter.ordinal
                            scope.launch { listState.scrollToItem(0) }
                        }
                    },
                )

                if (entries.isEmpty()) {
                    HistoryEmptyState(
                        hasAnyHistory = totalCount > 0,
                        filter = selectedFilter,
                        onResetFilter = {
                            selectedFilterOrdinal = HistoryFilter.All.ordinal
                            scope.launch { listState.scrollToItem(0) }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = navBottom),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = navBottom + 20.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        items(items = entries, key = { it.key }) { entry ->
                            when (entry) {
                                is HistoryEntry.Normal -> NormalHistoryRow(
                                    run = entry.run,
                                    onClick = { onNormal(entry.run) },
                                )
                                is HistoryEntry.Modern -> NormalHistoryRow(
                                    run = entry.run,
                                    isModern = true,
                                    onClick = { onModern(entry.run) },
                                )
                                is HistoryEntry.Gpu -> GpuHistoryRow(
                                    result = entry.result,
                                    onClick = { onGpu(entry.result) },
                                )
                                is HistoryEntry.Stress -> StressHistoryRow(
                                    result = entry.result,
                                    onClick = { onStress(entry.result) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTopBar(
    totalCount: Int,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onBack),
            color = NavySurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NavyBorder),
        ) {
            Box(contentAlignment = Alignment.Center) {
                BackArrowGlyph(
                    modifier = Modifier.size(18.dp),
                    color = InkPrimary,
                )
            }
        }

        Text(
            text = "Geçmiş",
            color = InkPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Surface(
            color = NavySurfaceElevated,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, NavyBorder),
        ) {
            Text(
                text = "$totalCount kayıt",
                color = InkSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun HistoryFilterRow(
    selected: HistoryFilter,
    counts: Map<HistoryFilter, Int>,
    onSelect: (HistoryFilter) -> Unit,
) {
    val visibleFilters = HistoryFilter.entries.filter { filter ->
        filter != HistoryFilter.CpuV1 || (counts[filter] ?: 0) > 0 || filter == selected
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        visibleFilters.forEach { filter ->
            val isSelected = filter == selected
            val accent = when (filter) {
                HistoryFilter.Modern -> IndigoModern
                HistoryFilter.Gpu -> EmeraldGpu
                HistoryFilter.Stress, HistoryFilter.CpuV1 -> Apricot
                HistoryFilter.All, HistoryFilter.CpuV2 -> Turquoise
            }
            val bg = when {
                !isSelected -> NavySurface
                filter == HistoryFilter.Modern -> IndigoTint
                filter == HistoryFilter.Gpu -> EmeraldTint
                filter == HistoryFilter.Stress || filter == HistoryFilter.CpuV1 -> ApricotTint
                else -> TurquoiseTint
            }
            val count = counts[filter] ?: 0
            val shape = RoundedCornerShape(999.dp)

            Surface(
                modifier = Modifier
                    .clip(shape)
                    .clickable(role = Role.Tab, onClick = { onSelect(filter) }),
                color = bg,
                shape = shape,
                border = BorderStroke(
                    width = if (isSelected) 1.2.dp else 1.dp,
                    color = if (isSelected) accent.copy(alpha = 0.65f) else NavyBorder,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = filter.label,
                        color = if (isSelected) accent else InkSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                    Text(
                        text = count.toString(),
                        color = if (isSelected) accent.copy(alpha = 0.85f) else InkMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun NormalHistoryRow(
    run: RunResult,
    isModern: Boolean = false,
    onClick: () -> Unit,
) {
    val isCurrent = !isModern && run.isV3()
    val accent = when {
        isModern -> IndigoModern
        isCurrent -> Turquoise
        else -> Apricot
    }
    val badgeBg = when {
        isModern -> IndigoTint
        isCurrent -> TurquoiseTint
        else -> ApricotTint
    }
    val badgeText = when {
        isModern -> "Modern"
        isCurrent -> "Normal"
        else -> "Eski profil"
    }
    val tempSummary = formatRowTemp(run.startTemp, run.endTemp)
    val shape = RoundedCornerShape(15.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        color = NavySurface,
        shape = shape,
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent.copy(alpha = 0.75f)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = formatTimestamp(run.time),
                        color = InkSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    MiniBadge(
                        text = badgeText,
                        color = accent,
                        bg = badgeBg,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineMetric(
                        label = "Tek",
                        value = formatScore(run.singleScore),
                        dotColor = Turquoise,
                    )
                    InlineMetric(
                        label = "Çok",
                        value = formatScore(run.multiScore),
                        dotColor = Apricot,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val meta = buildList {
                        add("${run.threads.coerceAtLeast(1)} çekirdek")
                        if (tempSummary != null) add(tempSummary)
                        run.power?.averageWatts?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                            add("Ort. ${formatWatts(it)}")
                        }
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        color = InkMuted,
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            ChevronGlyph(
                modifier = Modifier.size(16.dp),
                color = InkMuted,
            )
        }
    }
}

@Composable
private fun GpuHistoryRow(
    result: GpuResult,
    onClick: () -> Unit,
) {
    val tempSummary = formatRowTemp(result.startTemp, result.endTemp)
    val gpuPower = result.power?.averageWatts?.takeIf { it.isFinite() && it >= 0.0 }
        ?.let { "Ort. ${formatWatts(it)}" }
    val extras = listOfNotNull(tempSummary, gpuPower).joinToString(" · ")
    val renderer = result.renderer.trim()
    val shape = RoundedCornerShape(15.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        color = NavySurface,
        shape = shape,
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(EmeraldGpu.copy(alpha = 0.75f)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = formatTimestamp(result.time),
                        color = InkSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    MiniBadge(text = "GPU", color = EmeraldGpu, bg = EmeraldTint)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineMetric(
                        label = "Puan",
                        value = formatScore(result.score),
                        dotColor = EmeraldGpu,
                    )
                }

                if (renderer.isNotEmpty() || extras.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (renderer.isNotEmpty()) {
                            Text(
                                text = renderer,
                                color = InkMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (extras.isNotEmpty()) {
                            Text(
                                text = if (renderer.isNotEmpty()) "· $extras" else extras,
                                color = InkMuted,
                                fontSize = 11.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            ChevronGlyph(
                modifier = Modifier.size(16.dp),
                color = InkMuted,
            )
        }
    }
}

@Composable
private fun StressHistoryRow(
    result: StressResult,
    onClick: () -> Unit,
) {
    val retColor = retentionColor(result.retention)
    val tempSummary = formatRowTemp(result.startTemp, result.endTemp)
    val shape = RoundedCornerShape(15.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        color = NavySurface,
        shape = shape,
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Apricot.copy(alpha = 0.75f)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = formatTimestamp(result.time),
                        color = InkSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    MiniBadge(text = "Stres", color = Apricot, bg = ApricotTint)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineMetric(
                        label = "Süre",
                        value = "${result.seconds} sn",
                        dotColor = Apricot,
                    )
                    InlineMetric(
                        label = "Koruma",
                        value = formatPercent(result.retention, decimals = 1),
                        dotColor = retColor,
                        valueColor = retColor,
                    )
                }

                val stressPower = result.power?.averageWatts?.takeIf { it.isFinite() && it >= 0.0 }
                    ?.let { "Ort. ${formatWatts(it)}" }
                val stressExtras = listOfNotNull(tempSummary, stressPower)
                if (result.thermal != null || stressExtras.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (result.thermal != null) {
                            Text(
                                text = "Isıl: ${thermalStatusLabel(result.thermal)}",
                                color = thermalStatusColor(result.thermal),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                        if (stressExtras.isNotEmpty()) {
                            val extraText = stressExtras.joinToString(" · ")
                            Text(
                                text = if (result.thermal != null) "· $extraText" else extraText,
                                color = InkMuted,
                                fontSize = 11.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            ChevronGlyph(
                modifier = Modifier.size(16.dp),
                color = InkMuted,
            )
        }
    }
}

@Composable
private fun InlineMetric(
    label: String,
    value: String,
    dotColor: Color,
    valueColor: Color = InkPrimary,
) {
    Row(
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
            text = "$label:",
            color = InkMuted,
            fontSize = 12.sp,
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun HistoryEmptyState(
    hasAnyHistory: Boolean,
    filter: HistoryFilter,
    onResetFilter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = NavySurface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, NavyBorder),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text(
                    text = if (hasAnyHistory) "${filter.label} kaydı yok" else "Henüz geçmiş kaydı yok",
                    color = InkPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (hasAnyHistory) {
                        "Seçili filtrede ölçüm bulunamadı."
                    } else {
                        "Tamamlanan ölçümler burada tarih sırasıyla listelenir."
                    },
                    color = InkSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                )
                if (hasAnyHistory && filter != HistoryFilter.All) {
                    val chipShape = RoundedCornerShape(999.dp)
                    Surface(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clip(chipShape)
                            .clickable(role = Role.Button, onClick = onResetFilter),
                        color = TurquoiseTint,
                        shape = chipShape,
                        border = BorderStroke(1.dp, Turquoise.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = "Tümünü göster",
                            color = Turquoise,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackArrowGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val stroke = 2.dp.toPx()
        val cy = size.height * 0.5f
        val head = Path().apply {
            moveTo(size.width * 0.48f, size.height * 0.20f)
            lineTo(size.width * 0.18f, cy)
            lineTo(size.width * 0.48f, size.height * 0.80f)
        }
        drawPath(
            path = head,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.22f, cy),
            end = Offset(size.width * 0.84f, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

private fun formatRowTemp(startTemp: Double?, endTemp: Double?): String? {
    val startT = startTemp?.takeIf { it.isFinite() }
    val endT = endTemp?.takeIf { it.isFinite() }
    return when {
        startT != null && endT != null -> formatTempDelta(endT - startT)
        endT != null -> formatTemp(endT)
        startT != null -> formatTemp(startT)
        else -> null
    }
}

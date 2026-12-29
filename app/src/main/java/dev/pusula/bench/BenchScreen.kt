package dev.pusula.bench

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.roundToInt

private const val ARCHIVE_NORMAL = 0
private const val ARCHIVE_MODERN = 1
private const val ARCHIVE_STRESS = 2
private const val ARCHIVE_GPU = 3

@Composable
fun BenchScreen(
    device: String,
    soc: String,
    threads: Int,
    progress: Float?,
    stage: String,
    history: List<RunResult>,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    live: LiveSample?,
    stressHistory: List<StressResult>,
    monitoring: String,
    onMonitoring: () -> Unit,
    readiness: Readiness? = null,
    modernHistory: List<RunResult> = emptyList(),
    cpuFeatures: List<String> = emptyList(),
    gpuHistory: List<GpuResult> = emptyList(),
    gpuInfo: String = "",
) {
    val isRunning = progress != null
    val safeProgress = (progress?.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f)
    val safeThreads = threads.coerceAtLeast(1)
    val isBlocked = readiness?.blocked == true

    val scrollState = rememberScrollState()
    LaunchedEffect(isRunning) {
        if (isRunning) {
            scrollState.scrollTo(0)
        }
    }

    var selectedModeOrdinal by rememberSaveable { mutableIntStateOf(BenchMode.Normal.ordinal) }
    val selectedMode = BenchMode.entries.getOrElse(selectedModeOrdinal) { BenchMode.Normal }
    var stressSeconds by rememberSaveable { mutableIntStateOf(60) }

    // Separate current (6 workloads, CPU v3) and legacy (3/5 workloads) profiles
    val currentHistory = remember(history) { history.filter { it.isV3() } }
    val legacyHistory = remember(history) { history.filter { it.isLegacy() } }

    val latestCurrentTime = currentHistory.firstOrNull()?.time
    var normalHistoryVersion by remember(currentHistory.size, latestCurrentTime) { mutableIntStateOf(0) }
    val viewingLegacy = legacyHistory.isNotEmpty() && normalHistoryVersion == 1
    val activeNormalHistory = if (viewingLegacy) legacyHistory else currentHistory
    val selectedNormalRun = activeNormalHistory.firstOrNull()
    val selectedModernRun = modernHistory.firstOrNull()
    val selectedGpuRun = gpuHistory.firstOrNull()
    val selectedStressRun = stressHistory.firstOrNull()
    var browsing by rememberSaveable { mutableStateOf(false) }
    var chosenTime by rememberSaveable { mutableStateOf<Long?>(null) }
    var chosenKind by rememberSaveable { mutableIntStateOf(ARCHIVE_NORMAL) }
    val browserState = rememberSaveableStateHolder()

    val runningMode = remember(isRunning, stage, selectedMode) {
        if (!isRunning) {
            selectedMode
        } else {
            val lower = stage.lowercase(TrLocale)
            when {
                lower.contains("gpu") -> BenchMode.Gpu
                lower.contains("modern") -> BenchMode.Modern
                lower.contains("stres") -> BenchMode.Stress
                lower.contains("tek çekirdek") || lower.contains("çok çekirdek") -> BenchMode.Normal
                else -> selectedMode
            }
        }
    }

    MaterialTheme(colorScheme = PusulaColorScheme) {
        if (browsing && !isRunning) {
            val time = chosenTime
            if (time == null) {
                browserState.SaveableStateProvider("archive") {
                    HistoryBrowser(
                        history = history,
                        stressHistory = stressHistory,
                        onBack = { browsing = false },
                        onNormal = {
                            chosenKind = ARCHIVE_NORMAL
                            chosenTime = it.time
                        },
                        onStress = {
                            chosenKind = ARCHIVE_STRESS
                            chosenTime = it.time
                        },
                        modernHistory = modernHistory,
                        onModern = {
                            chosenKind = ARCHIVE_MODERN
                            chosenTime = it.time
                        },
                        gpuHistory = gpuHistory,
                        onGpu = {
                            chosenKind = ARCHIVE_GPU
                            chosenTime = it.time
                        },
                    )
                }
            } else {
                val normal = if (chosenKind == ARCHIVE_NORMAL) history.find { it.time == time } else null
                val modern = if (chosenKind == ARCHIVE_MODERN) modernHistory.find { it.time == time } else null
                val gpu = if (chosenKind == ARCHIVE_GPU) gpuHistory.find { it.time == time } else null
                val stress = if (chosenKind == ARCHIVE_STRESS) stressHistory.find { it.time == time } else null
                ArchivedResult(
                    run = normal ?: modern,
                    stress = stress,
                    gpu = gpu,
                    isModern = chosenKind == ARCHIVE_MODERN,
                ) { chosenTime = null }
            }
            return@MaterialTheme
        }

        Scaffold(
            containerColor = NavyAbyss,
            contentColor = InkPrimary,
            bottomBar = {
                BenchActionBar(
                    isRunning = isRunning,
                    isBlocked = isBlocked,
                    selectedMode = selectedMode,
                    stressSeconds = stressSeconds,
                    hasNormalV2History = currentHistory.isNotEmpty(),
                    hasModernHistory = modernHistory.isNotEmpty(),
                    hasGpuHistory = gpuHistory.isNotEmpty(),
                    hasStressHistory = stressHistory.isNotEmpty(),
                    onStart = {
                        when (selectedMode) {
                            BenchMode.Normal -> {
                                normalHistoryVersion = 0
                                onStart(0)
                            }
                            BenchMode.Modern -> onStart(-1)
                            BenchMode.Gpu -> onStart(-2)
                            BenchMode.Stress -> onStart(stressSeconds)
                        }
                    },
                    onCancel = onCancel,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NavyAbyss),
            ) {
                if (!isRunning) {
                    AmbientNavyBackdrop(modifier = Modifier.fillMaxSize())
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .verticalScroll(scrollState)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = innerPadding.calculateBottomPadding() + 18.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PusulaBrandHeader(isRunning = isRunning) { browsing = true }

                    DeviceInfoCard(
                        device = device.ifBlank { "Android Cihaz" },
                        soc = soc.ifBlank { "İşlemci bilgisi yok" },
                        threads = safeThreads,
                    )

                    if (!isRunning) {
                        MonitoringStatusCard(
                            monitoring = monitoring,
                            onMonitoring = onMonitoring,
                            enabled = true,
                        )

                        ModeSelectorCard(
                            selectedMode = selectedMode,
                            stressSeconds = stressSeconds,
                            onSelectMode = { selectedModeOrdinal = it.ordinal },
                            onSelectStressSeconds = { stressSeconds = it },
                        )

                        ReadinessCard(readiness = readiness)

                        if (stage.isNotBlank()) {
                            StageNoticeBanner(stage = stage)
                        }
                    }

                    if (isRunning) {
                        RunningBenchmarkCard(
                            progress = safeProgress,
                            stage = stage,
                            threads = safeThreads,
                            mode = runningMode,
                            stressSeconds = stressSeconds,
                        )

                        PowerSummaryCard(
                            power = live?.power,
                            isLive = true,
                            isPending = live == null,
                        )

                        LiveTelemetryCard(
                            live = live,
                            threads = safeThreads,
                            monitoring = monitoring,
                            compactHeader = true,
                        )
                    } else {
                        if (live != null) {
                            PowerSummaryCard(
                                power = live.power,
                                isLive = true,
                            )

                            LiveTelemetryCard(
                                live = live,
                                threads = safeThreads,
                                monitoring = monitoring,
                                compactHeader = false,
                            )
                        }

                        when (selectedMode) {
                            BenchMode.Normal -> {
                                if (legacyHistory.isNotEmpty()) {
                                    NormalVersionSwitcher(
                                        viewingLegacy = viewingLegacy,
                                        currentCount = currentHistory.size,
                                        legacyCount = legacyHistory.size,
                                        onSelectLegacy = { isLegacy ->
                                            normalHistoryVersion = if (isLegacy) 1 else 0
                                        },
                                    )
                                }

                                if (selectedNormalRun == null) {
                                    EmptyReadyCard(legacyCount = legacyHistory.size)
                                } else {
                                    SelectedRunSection(
                                        run = selectedNormalRun,
                                        isLatest = true,
                                    )
                                }

                                if (activeNormalHistory.size >= 2) {
                                    HistoryTrendCard(
                                        history = activeNormalHistory,
                                        selectedIndex = 0,
                                        isLegacy = viewingLegacy,
                                    )
                                }
                            }
                            BenchMode.Modern -> {
                                HardwareIsaStrip(cpuFeatures = cpuFeatures)

                                if (selectedModernRun == null) {
                                    EmptyModernReadyCard(cpuFeatures = cpuFeatures)
                                } else {
                                    SelectedRunSection(
                                        run = selectedModernRun,
                                        isLatest = true,
                                        isModern = true,
                                    )
                                }

                                if (modernHistory.size >= 2) {
                                    HistoryTrendCard(
                                        history = modernHistory,
                                        selectedIndex = 0,
                                        isLegacy = false,
                                        isModern = true,
                                    )
                                }
                            }
                            BenchMode.Gpu -> {
                                GpuRendererStrip(gpuInfo = gpuInfo)

                                if (selectedGpuRun == null) {
                                    EmptyGpuReadyCard(gpuInfo = gpuInfo)
                                } else {
                                    SelectedGpuSection(
                                        result = selectedGpuRun,
                                        isLatest = true,
                                    )
                                }

                                if (gpuHistory.size >= 2) {
                                    GpuTrendCard(
                                        gpuHistory = gpuHistory,
                                        selectedIndex = 0,
                                    )
                                }
                            }
                            BenchMode.Stress -> {
                                if (selectedStressRun == null) {
                                    EmptyStressReadyCard(selectedSeconds = stressSeconds)
                                } else {
                                    SelectedStressSection(
                                        result = selectedStressRun,
                                        isLatest = true,
                                    )
                                }

                                if (stressHistory.size >= 2) {
                                    StressTrendCard(
                                        stressHistory = stressHistory,
                                        selectedIndex = 0,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PusulaBrandHeader(isRunning: Boolean, onHistory: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceElevated)
                .border(1.dp, Turquoise.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            CompassEmblem(modifier = Modifier.size(26.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Pusula Bench",
                color = InkPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isRunning) {
                Text(
                    text = "Ölçüm sürüyor",
                    color = InkSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!isRunning) {
            val shape = RoundedCornerShape(999.dp)
            Surface(
                modifier = Modifier
                    .clip(shape)
                    .clickable(role = Role.Button, onClick = onHistory),
                color = TurquoiseTint,
                shape = shape,
                border = BorderStroke(1.dp, Turquoise.copy(alpha = 0.35f)),
            ) {
                Text(
                    text = "Geçmiş",
                    color = Turquoise,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun DeviceInfoCard(
    device: String,
    soc: String,
    threads: Int,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(15.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = device,
                    color = InkPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = soc,
                    color = InkSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                color = NavySurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, NavyBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    ChipGlyph(modifier = Modifier.size(13.dp), tint = Turquoise)
                    Text(
                        text = "$threads çekirdek",
                        color = InkPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun RunningBenchmarkCard(
    progress: Float,
    stage: String,
    threads: Int,
    mode: BenchMode,
    stressSeconds: Int,
) {
    val percent = (progress * 100f).roundToInt().coerceIn(0, 100)
    val accent = when (mode) {
        BenchMode.Normal -> Turquoise
        BenchMode.Modern -> IndigoModern
        BenchMode.Gpu -> EmeraldGpu
        BenchMode.Stress -> Apricot
    }
    val accentTint = when (mode) {
        BenchMode.Normal -> TurquoiseTint
        BenchMode.Modern -> IndigoTint
        BenchMode.Gpu -> EmeraldTint
        BenchMode.Stress -> ApricotTint
    }
    val activeStageIdx = when (mode) {
        BenchMode.Normal -> detectActiveStageIndexV3(stage, progress)
        BenchMode.Modern -> detectActiveStageIndexModern(stage, progress)
        BenchMode.Gpu -> detectActiveStageIndexGpu(stage, progress)
        BenchMode.Stress -> -1
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 15.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (mode) {
                        BenchMode.Normal -> "ÖLÇÜM SÜRÜYOR"
                        BenchMode.Modern -> "MODERN ÖLÇÜM"
                        BenchMode.Gpu -> "GPU ÖLÇÜMÜ"
                        BenchMode.Stress -> "STRES TESTİ"
                    },
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
                Text(
                    text = when (mode) {
                        BenchMode.Normal -> "~60 sn · $threads çekirdek"
                        BenchMode.Modern -> "~35 sn · $threads çekirdek"
                        BenchMode.Gpu -> "~18 sn · OpenGL ES 3.0"
                        BenchMode.Stress -> "$stressSeconds sn · $threads çekirdek"
                    },
                    color = InkSecondary,
                    fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "%$percent",
                    color = InkPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text(
                    text = stage.ifBlank { "Hazırlanıyor..." },
                    color = InkSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(NavyTrack),
            ) {
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent),
                    )
                }
            }

            val stageSpecs = when (mode) {
                BenchMode.Normal -> WorkloadsV3
                BenchMode.Modern -> WorkloadsModern
                BenchMode.Gpu -> WorkloadsGpu
                BenchMode.Stress -> null
            }
            if (stageSpecs != null) {
                val cols = if (stageSpecs.size == 4) 2 else 3
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (rowStart in stageSpecs.indices step cols) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            for (offset in 0 until cols) {
                                val idx = rowStart + offset
                                if (idx < stageSpecs.size) {
                                    WorkloadStageChip(
                                        modifier = Modifier.weight(1f),
                                        title = stageSpecs[idx].title,
                                        isDone = activeStageIdx >= 0 && idx < activeStageIdx,
                                        isCurrent = idx == activeStageIdx,
                                        currentAccent = accent,
                                        currentTint = accentTint,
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
}

@Composable
private fun WorkloadStageChip(
    modifier: Modifier = Modifier,
    title: String,
    isDone: Boolean,
    isCurrent: Boolean,
    currentAccent: Color = Turquoise,
    currentTint: Color = TurquoiseTint,
) {
    val borderColor = when {
        isCurrent -> currentAccent
        isDone -> Apricot.copy(alpha = 0.55f)
        else -> NavyBorder
    }
    val fillColor = when {
        isCurrent -> currentTint
        isDone -> ApricotTint.copy(alpha = 0.7f)
        else -> NavyAbyss.copy(alpha = 0.55f)
    }
    val textColor = when {
        isCurrent -> currentAccent
        isDone -> Apricot
        else -> InkMuted
    }
    Surface(
        modifier = modifier,
        color = fillColor,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Text(
            text = title,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun NormalVersionSwitcher(
    viewingLegacy: Boolean,
    currentCount: Int,
    legacyCount: Int,
    onSelectLegacy: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NavySurface)
            .border(1.dp, NavyBorder, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        VersionPill(
            modifier = Modifier.weight(1f),
            label = "Güncel ($currentCount)",
            selected = !viewingLegacy,
            accent = Turquoise,
            accentTint = TurquoiseTint,
            onClick = { onSelectLegacy(false) },
        )
        VersionPill(
            modifier = Modifier.weight(1f),
            label = "Eski profil ($legacyCount)",
            selected = viewingLegacy,
            accent = Apricot,
            accentTint = ApricotTint,
            onClick = { onSelectLegacy(true) },
        )
    }
}

@Composable
private fun VersionPill(
    modifier: Modifier = Modifier,
    label: String,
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
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.5f)) else null,
    ) {
        Text(
            text = label,
            color = if (selected) accent else InkSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun EmptyReadyCard(
    legacyCount: Int,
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
                    text = "Ölçüme hazır",
                    color = InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
                Text(
                    text = "Tek ve çok çekirdek başarımını 6 farklı testle yaklaşık 60 saniyede ölçer." +
                        if (legacyCount > 0) " Eski profil kayıtları ayrı sekmede korunur." else "",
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
private fun HardwareIsaStrip(
    cpuFeatures: List<String>,
) {
    val featureText = remember(cpuFeatures) {
        cpuFeatures
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
            .ifEmpty { "Standart SIMD (NEON)" }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, IndigoModern.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.5.dp)
                        .clip(CircleShape)
                        .background(IndigoModern),
                )
                Text(
                    text = "Donanım hızlandırma",
                    color = InkSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            Text(
                text = featureText,
                color = IndigoModern,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun EmptyModernReadyCard(
    cpuFeatures: List<String>,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, IndigoModern.copy(alpha = 0.28f)),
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
                    text = "Modern teste hazır",
                    color = InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
                val isaHint = if (cpuFeatures.any { it.isNotBlank() }) {
                    "donanım ISA hızlandırmalı"
                } else {
                    "standart SIMD tabanlı"
                }
                Text(
                    text = "Anlık tepe başarımı ve $isaHint 6 iş yükünü yaklaşık 35 saniyede ölçer.",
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
private fun GpuRendererStrip(
    gpuInfo: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, EmeraldGpu.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.5.dp)
                        .clip(CircleShape)
                        .background(EmeraldGpu),
                )
                Text(
                    text = "Grafik birimi",
                    color = InkSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            Text(
                text = gpuInfo.ifBlank { "OpenGL ES 3.0" },
                color = EmeraldGpu,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun EmptyGpuReadyCard(
    gpuInfo: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, EmeraldGpu.copy(alpha = 0.28f)),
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
                    text = "GPU testine hazır",
                    color = InkPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
                Text(
                    text = "Ekran dışı OpenGL ES 3.0 ile 4 grafik iş yükünü VSync sınırı olmadan yaklaşık 18 saniyede ölçer.",
                    color = InkSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                )
                if (gpuInfo.isNotBlank()) {
                    Text(
                        text = gpuInfo,
                        color = EmeraldGpu.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectedGpuSection(
    result: GpuResult,
    isLatest: Boolean,
) {
    var detailsExpanded by remember(result.time) { mutableStateOf(false) }

    val startT = result.startTemp?.takeIf { it.isFinite() }
    val endT = result.endTemp?.takeIf { it.isFinite() }
    val tempDelta = if (startT != null && endT != null) endT - startT else null
    val hasTemp = startT != null || endT != null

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
                text = if (isLatest) "SON GPU ÖLÇÜMÜ" else "GPU KAYDI",
                color = EmeraldGpu,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(
                text = formatTimestamp(result.time),
                color = InkSecondary,
                fontSize = 11.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GpuHeroCard(
                modifier = Modifier.weight(1.2f),
                title = "GPU Puanı",
                value = formatScore(result.score),
                subtitle = result.renderer.ifBlank { "OpenGL ES" },
                accent = EmeraldGpu,
                accentTint = EmeraldTint,
                valueFontSize = 30.sp,
            )
            if (hasTemp) {
                GpuHeroCard(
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
                    valueFontSize = 24.sp,
                )
            } else {
                GpuHeroCard(
                    modifier = Modifier.weight(1f),
                    title = "Isıl Durum",
                    value = thermalStatusLabel(result.thermal),
                    subtitle = "OpenGL ES 3.0",
                    accent = thermalStatusColor(result.thermal),
                    accentTint = tempTint,
                    valueFontSize = 24.sp,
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
            subtitle = if (result.trace != null) "Alt testler (kare/s), frekans ve tanı" else "Alt testler (kare/s)",
            onToggle = { detailsExpanded = !detailsExpanded },
        )

        if (detailsExpanded) {
            GpuWorkloadBreakdownCard(result = result)

            RunTraceDiagnosticsSection(
                trace = result.trace,
                pinnedCore = null,
                isStress = true,
            )
        }
    }
}

@Composable
private fun GpuHeroCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    accentTint: Color,
    valueFontSize: TextUnit,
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
                    .height(114.dp),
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
                    fontSize = valueFontSize,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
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
private fun GpuWorkloadBreakdownCard(
    result: GpuResult,
) {
    val maxRate = WorkloadsGpu.indices
        .maxOfOrNull { result.rates.getOrNull(it).safeRate() }
        ?.coerceAtLeast(1e-9) ?: 1e-9

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Alt Testler (${WorkloadsGpu.size})",
                    color = InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (result.glVersion.isNotBlank()) {
                    Surface(
                        modifier = Modifier.widthIn(max = 175.dp),
                        color = EmeraldTint,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = result.glVersion,
                            color = EmeraldGpu,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            WorkloadsGpu.forEachIndexed { index, spec ->
                if (index > 0) {
                    HorizontalDivider(color = NavyBorder.copy(alpha = 0.65f), thickness = 1.dp)
                }
                val rate = result.rates.getOrNull(index).safeRate()
                val frac = if (rate > 0.0) (rate / maxRate).toFloat().coerceIn(0.03f, 1f) else 0f

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        ) {
                            Text(
                                text = spec.title,
                                color = InkPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = spec.detail,
                                color = InkMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = formatFps(rate),
                            color = EmeraldGpu,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp),
                    ) {
                        val barH = 8.dp.toPx()
                        val topY = (size.height - barH) / 2f
                        val radius = CornerRadius(barH / 2f, barH / 2f)

                        for (q in 1..3) {
                            val x = size.width * (q / 4f)
                            drawLine(
                                color = NavyBorder.copy(alpha = 0.55f),
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        drawRoundRect(
                            color = NavyTrack,
                            topLeft = Offset(0f, topY),
                            size = Size(size.width, barH),
                            cornerRadius = radius,
                        )
                        if (frac > 0f) {
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    listOf(EmeraldGpu.copy(alpha = 0.65f), EmeraldGpu),
                                ),
                                topLeft = Offset(0f, topY),
                                size = Size(size.width * frac, barH),
                                cornerRadius = radius,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GpuTrendCard(
    gpuHistory: List<GpuResult>,
    selectedIndex: Int,
) {
    val maxPoints = 10
    val recentSlice = gpuHistory.take(maxPoints)
    val chronological = recentSlice.asReversed()
    val highlightedChronoIndex = if (selectedIndex < recentSlice.size) {
        (recentSlice.size - 1) - selectedIndex
    } else {
        -1
    }

    val scores = chronological.map { it.score.toFloat() }
    val minScore = scores.minOrNull() ?: 0f
    val maxScore = scores.maxOrNull() ?: 1f
    val span = (maxScore - minScore).coerceAtLeast(10f)
    val yMin = (minScore - span * 0.12f).coerceAtLeast(0f)
    val yMax = maxScore + span * 0.12f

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
                    text = "GPU Puan Eğilimi",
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
                val pts = scores.mapIndexed { i, s ->
                    val x = leftPad + stepX * i
                    val norm = ((s - yMin) / (yMax - yMin).coerceAtLeast(1f)).coerceIn(0f, 1f)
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
                            colors = listOf(EmeraldGpu.copy(alpha = 0.22f), Color.Transparent),
                            startY = topPad,
                            endY = topPad + chartH,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = EmeraldGpu,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                pts.forEachIndexed { i, pt ->
                    val selected = i == highlightedChronoIndex
                    if (selected) {
                        drawCircle(EmeraldGpu.copy(alpha = 0.30f), radius = 8.dp.toPx(), center = pt)
                    }
                    drawCircle(
                        color = if (selected) InkPrimary else EmeraldGpu,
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
                LegendChip(color = EmeraldGpu, label = "GPU Puanı")
                Text(text = "Yeni", color = InkMuted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun SelectedRunSection(
    run: RunResult,
    isLatest: Boolean,
    isModern: Boolean = false,
) {
    var detailsExpanded by remember(run.time, isModern) { mutableStateOf(false) }

    val isLegacy = !isModern && run.isLegacy()
    val scaling = run.scaling
    val runThreads = run.threads.coerceAtLeast(1)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isLegacy) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = ApricotTint,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Apricot.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = "Eski profil kaydı (${run.single.size} test). Güncel sonuçlarla doğrudan karşılaştırılmaz.",
                    color = InkPrimary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = when {
                    isModern && isLatest -> "SON MODERN ÖLÇÜM"
                    isModern -> "MODERN KAYIT"
                    isLegacy && isLatest -> "SON ESKİ PROFİL ÖLÇÜMÜ"
                    isLegacy -> "ESKİ PROFİL KAYDI"
                    isLatest -> "SON ÖLÇÜM"
                    else -> "KAYIT AYRINTISI"
                },
                color = when {
                    isModern -> IndigoModern
                    isLatest && !isLegacy -> Turquoise
                    else -> Apricot
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(
                text = formatTimestamp(run.time),
                color = InkSecondary,
                fontSize = 11.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ScoreHeroCard(
                modifier = Modifier.weight(1f),
                title = "Tek Çekirdek",
                score = run.singleScore,
                subtitle = "1 çekirdek",
                accent = Turquoise,
                accentTint = TurquoiseTint,
            )
            ScoreHeroCard(
                modifier = Modifier.weight(1f),
                title = "Çok Çekirdek",
                score = run.multiScore,
                subtitle = "$runThreads çekirdek",
                accent = Apricot,
                accentTint = ApricotTint,
            )
        }

        PowerSummaryCard(power = run.power, isLive = false)

        RunSummaryCard(
            run = run,
            scaling = scaling,
            runThreads = runThreads,
        )

        DetailsToggleCard(
            expanded = detailsExpanded,
            subtitle = if (run.trace != null) "Alt testler (iş/s), frekans ve tanı" else "Alt testler (iş/s)",
            onToggle = { detailsExpanded = !detailsExpanded },
        )

        if (detailsExpanded) {
            WorkloadBreakdownCard(run = run, isModern = isModern)

            RunTraceDiagnosticsSection(
                trace = run.trace,
                pinnedCore = run.core,
                isStress = false,
            )
        }
    }
}

@Composable
private fun ScoreHeroCard(
    modifier: Modifier = Modifier,
    title: String,
    score: Int,
    subtitle: String,
    accent: Color,
    accentTint: Color,
) {
    Surface(
        modifier = modifier,
        color = NavySurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.34f)),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(114.dp),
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
                    text = formatScore(score),
                    color = InkPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.7).sp,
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
private fun RunSummaryCard(
    run: RunResult,
    scaling: Double?,
    runThreads: Int,
) {
    val startT = run.startTemp?.takeIf { it.isFinite() }
    val endT = run.endTemp?.takeIf { it.isFinite() }
    val tempDelta = if (startT != null && endT != null) endT - startT else null
    val efficiencyPct = if (scaling != null && scaling.isFinite() && runThreads > 0) {
        ((scaling / runThreads.toDouble()) * 100.0).coerceIn(0.0, 100.0)
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricPillColumn(
                modifier = Modifier.weight(1f),
                label = "Çoklu artış",
                value = scaling?.takeIf { it.isFinite() }?.let { String.format(TrLocale, "%.2f×", it) } ?: "—",
                sub = efficiencyPct?.let {
                    String.format(TrLocale, "%%%.0f verim", it)
                } ?: "$runThreads çekirdek",
                valueColor = Apricot,
            )

            MetricPillColumn(
                modifier = Modifier.weight(1f),
                label = "Pil sıcaklığı",
                value = when {
                    startT != null && endT != null ->
                        "${formatTemp(startT)} → ${formatTemp(endT)}"
                    endT != null -> formatTemp(endT)
                    startT != null -> formatTemp(startT)
                    else -> "Sensör yok"
                },
                sub = when {
                    tempDelta != null -> "Fark: ${formatTempDelta(tempDelta)}"
                    startT != null || endT != null -> "Anlık ölçüm"
                    else -> "Okunamadı"
                },
                valueColor = when {
                    tempDelta != null && tempDelta >= 4.0 -> CoralAlert
                    tempDelta != null && tempDelta >= 1.5 -> Apricot
                    startT != null || endT != null -> Turquoise
                    else -> InkMuted
                },
            )
        }
    }
}

@Composable
private fun WorkloadBreakdownCard(
    run: RunResult,
    isModern: Boolean = false,
) {
    val specs = when {
        isModern -> WorkloadsModern
        run.isV3() -> WorkloadsV3
        run.isV2() -> WorkloadsV2
        else -> WorkloadsV1
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavySurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Alt Testler (${specs.size})",
                    color = InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (run.core != null) {
                    MiniBadge(
                        text = "Tek çekirdek: CPU ${run.core}",
                        color = Turquoise,
                        bg = TurquoiseTint,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendChip(color = Turquoise, label = "Tek çekirdek")
                LegendChip(color = Apricot, label = "Çok çekirdek")
            }

            specs.forEachIndexed { index, spec ->
                if (index > 0) {
                    HorizontalDivider(color = NavyBorder.copy(alpha = 0.65f), thickness = 1.dp)
                }
                val singleVal = run.single.getOrNull(index).safeRate()
                val multiVal = run.multi.getOrNull(index).safeRate()
                WorkloadBarRow(
                    spec = spec,
                    singleRate = singleVal,
                    multiRate = multiVal,
                )
            }
        }
    }
}

@Composable
private fun WorkloadBarRow(
    spec: WorkloadSpec,
    singleRate: Double,
    multiRate: Double,
) {
    val maxVal = max(singleRate, multiRate).coerceAtLeast(1e-9)
    val singleFrac = if (singleRate > 0.0) (singleRate / maxVal).toFloat().coerceIn(0.03f, 1f) else 0f
    val multiFrac = if (multiRate > 0.0) (multiRate / maxVal).toFloat().coerceIn(0.03f, 1f) else 0f
    val ratio = if (singleRate > 0.0 && multiRate > 0.0) multiRate / singleRate else null

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.title,
                    color = InkPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = spec.detail,
                    color = InkMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (ratio != null) {
                Surface(
                    color = NavySurfaceElevated,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, NavyBorder),
                ) {
                    Text(
                        text = String.format(TrLocale, "%.2f×", ratio),
                        color = Apricot,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
        ) {
            val barH = 8.dp.toPx()
            val gap = 5.dp.toPx()
            val topY = 2.dp.toPx()
            val bottomY = topY + barH + gap
            val radius = CornerRadius(barH / 2f, barH / 2f)

            for (q in 1..3) {
                val x = size.width * (q / 4f)
                drawLine(
                    color = NavyBorder.copy(alpha = 0.55f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            drawRoundRect(
                color = NavyTrack,
                topLeft = Offset(0f, topY),
                size = Size(size.width, barH),
                cornerRadius = radius,
            )
            if (singleFrac > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(TurquoiseDeep, Turquoise)),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width * singleFrac, barH),
                    cornerRadius = radius,
                )
            }

            drawRoundRect(
                color = NavyTrack,
                topLeft = Offset(0f, bottomY),
                size = Size(size.width, barH),
                cornerRadius = radius,
            )
            if (multiFrac > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(ApricotDeep, Apricot)),
                    topLeft = Offset(0f, bottomY),
                    size = Size(size.width * multiFrac, barH),
                    cornerRadius = radius,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WorkloadRateLabel(
                modifier = Modifier.weight(1f),
                prefix = "Tek",
                value = formatRate(singleRate),
                accent = Turquoise,
                alignEnd = false,
            )
            WorkloadRateLabel(
                modifier = Modifier.weight(1f),
                prefix = "Çok",
                value = formatRate(multiRate),
                accent = Apricot,
                alignEnd = true,
            )
        }
    }
}

@Composable
private fun WorkloadRateLabel(
    modifier: Modifier = Modifier,
    prefix: String,
    value: String,
    accent: Color,
    alignEnd: Boolean,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = prefix,
            color = accent.copy(alpha = 0.85f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            color = InkPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HistoryTrendCard(
    history: List<RunResult>,
    selectedIndex: Int,
    isLegacy: Boolean,
    isModern: Boolean = false,
) {
    val maxPoints = 10
    val recentSlice = history.take(maxPoints)
    val chronological = recentSlice.asReversed()
    val highlightedChronoIndex = if (selectedIndex < recentSlice.size) {
        (recentSlice.size - 1) - selectedIndex
    } else {
        -1
    }

    val allScores = chronological.flatMap { listOf(it.singleScore, it.multiScore) }
    val minScore = (allScores.minOrNull() ?: 0).toFloat()
    val maxScore = (allScores.maxOrNull() ?: 1).toFloat()
    val span = (maxScore - minScore).coerceAtLeast(10f)
    val yMin = (minScore - span * 0.12f).coerceAtLeast(0f)
    val yMax = maxScore + span * 0.12f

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
                    text = when {
                        isModern -> "Başarım Eğilimi (Modern)"
                        isLegacy -> "Başarım Eğilimi (Eski profil)"
                        else -> "Başarım Eğilimi"
                    },
                    color = InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Son ${chronological.size} ölçüm",
                    color = InkMuted,
                    fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(102.dp),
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

                fun pointFor(index: Int, score: Int): Offset {
                    val x = leftPad + stepX * index
                    val norm = ((score.toFloat() - yMin) / (yMax - yMin).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val y = topPad + chartH * (1f - norm)
                    return Offset(x, y)
                }

                val singlePts = chronological.mapIndexed { i, r -> pointFor(i, r.singleScore) }
                val multiPts = chronological.mapIndexed { i, r -> pointFor(i, r.multiScore) }

                fun drawSeries(points: List<Offset>, color: Color) {
                    if (points.size < 2) return
                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            lineTo(points[i].x, points[i].y)
                        }
                    }
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, topPad + chartH)
                        lineTo(points.first().x, topPad + chartH)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(color.copy(alpha = 0.22f), Color.Transparent),
                            startY = topPad,
                            endY = topPad + chartH,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = color,
                        style = Stroke(
                            width = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                drawSeries(multiPts, Apricot)
                drawSeries(singlePts, Turquoise)

                if (highlightedChronoIndex in chronological.indices) {
                    val hx = singlePts[highlightedChronoIndex].x
                    drawLine(
                        color = InkPrimary.copy(alpha = 0.22f),
                        start = Offset(hx, topPad),
                        end = Offset(hx, topPad + chartH),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                chronological.indices.forEach { i ->
                    val selected = i == highlightedChronoIndex
                    val mPt = multiPts[i]
                    val sPt = singlePts[i]
                    if (selected) {
                        drawCircle(Apricot.copy(alpha = 0.30f), radius = 8.dp.toPx(), center = mPt)
                        drawCircle(Turquoise.copy(alpha = 0.30f), radius = 8.dp.toPx(), center = sPt)
                    }
                    drawCircle(
                        color = if (selected) InkPrimary else Apricot,
                        radius = if (selected) 4.dp.toPx() else 2.8.dp.toPx(),
                        center = mPt,
                    )
                    drawCircle(
                        color = if (selected) InkPrimary else Turquoise,
                        radius = if (selected) 4.dp.toPx() else 2.8.dp.toPx(),
                        center = sPt,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "Eski", color = InkMuted, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendChip(color = Turquoise, label = "Tek")
                    LegendChip(color = Apricot, label = "Çok")
                }
                Text(text = "Yeni", color = InkMuted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun BenchActionBar(
    isRunning: Boolean,
    isBlocked: Boolean,
    selectedMode: BenchMode,
    stressSeconds: Int,
    hasNormalV2History: Boolean,
    hasModernHistory: Boolean,
    hasGpuHistory: Boolean,
    hasStressHistory: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    val startText = when {
        isBlocked && selectedMode == BenchMode.Stress -> "Stres Testi Engelli"
        isBlocked && selectedMode == BenchMode.Gpu -> "GPU Testi Engelli"
        isBlocked && selectedMode == BenchMode.Modern -> "Modern Test Engelli"
        isBlocked -> "Ölçüm Engelli"
        selectedMode == BenchMode.Normal ->
            if (hasNormalV2History) "Yeni Ölçüm Başlat (~60 sn)" else "Testi Başlat (~60 sn)"
        selectedMode == BenchMode.Modern ->
            if (hasModernHistory) "Yeni Modern Test (~35 sn)" else "Modern Testi Başlat (~35 sn)"
        selectedMode == BenchMode.Gpu ->
            if (hasGpuHistory) "Yeni GPU Testi (~18 sn)" else "GPU Testini Başlat (~18 sn)"
        else ->
            if (hasStressHistory) "Yeni Stres Testi ($stressSeconds sn)" else "Stres Testini Başlat ($stressSeconds sn)"
    }
    val startColor = when (selectedMode) {
        BenchMode.Normal -> Turquoise
        BenchMode.Modern -> IndigoModern
        BenchMode.Gpu -> EmeraldGpu
        BenchMode.Stress -> Apricot
    }

    Surface(
        color = NavyAbyss.copy(alpha = 0.96f),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            HorizontalDivider(color = NavyBorder.copy(alpha = 0.75f), thickness = 1.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (isRunning) {
                    Button(
                        onClick = onCancel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ApricotTint,
                            contentColor = Apricot,
                        ),
                        border = BorderStroke(1.2.dp, Apricot.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                    ) {
                        StopGlyph(modifier = Modifier.size(14.dp), color = Apricot)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Testi Durdur",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp,
                        )
                    }
                } else {
                    Button(
                        onClick = onStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isBlocked) CoralTint else startColor,
                            contentColor = if (isBlocked) CoralAlert else NavyAbyss,
                        ),
                        border = if (isBlocked) BorderStroke(1.2.dp, CoralAlert.copy(alpha = 0.6f)) else null,
                        contentPadding = PaddingValues(horizontal = 20.dp),
                    ) {
                        if (isBlocked) {
                            StatusGlyph(modifier = Modifier.size(16.dp), color = CoralAlert, isAlert = true)
                        } else {
                            PlayGlyph(modifier = Modifier.size(15.dp), color = NavyAbyss)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = startText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun detectActiveStageIndexV3(stage: String, progress: Float): Int {
    val lower = stage.lowercase(TrLocale)
    return when {
        lower.contains("tamsayı") || lower.contains("tamsayi") || lower.contains("int") -> 0
        lower.contains("matris") || lower.contains("matrix") -> 1
        lower.contains("görüntü") || lower.contains("goruntu") || lower.contains("image") -> 2
        lower.contains("sıkıştırma") || lower.contains("sikistirma") || lower.contains("compress") -> 3
        lower.contains("fizik") || lower.contains("physics") -> 4
        lower.contains("kripto") || lower.contains("bellek") || lower.contains("crypto") -> 5
        progress < 1f / 6f -> 0
        progress < 2f / 6f -> 1
        progress < 3f / 6f -> 2
        progress < 4f / 6f -> 3
        progress < 5f / 6f -> 4
        else -> 5
    }
}

private fun detectActiveStageIndexModern(stage: String, progress: Float): Int {
    val lower = stage.lowercase(TrLocale)
    return when {
        lower.contains("soğuma") || lower.contains("soguma") -> -1
        lower.contains("yapay") || lower.contains("zekâ") || lower.contains("zeka") -> 0
        lower.contains("kripto") || lower.contains("aes") || lower.contains("sha") -> 1
        lower.contains("veri") || lower.contains("metin") || lower.contains("crc") -> 2
        lower.contains("ışın") || lower.contains("isin") || lower.contains("izleme") || lower.contains("hdr") -> 3
        lower.contains("sıkıştırma") || lower.contains("sikistirma") || lower.contains("lz77") -> 4
        lower.contains("bellek") || lower.contains("graf") || lower.contains("önbellek") -> 5
        progress < 1f / 6f -> 0
        progress < 2f / 6f -> 1
        progress < 3f / 6f -> 2
        progress < 4f / 6f -> 3
        progress < 5f / 6f -> 4
        else -> 5
    }
}

private fun detectActiveStageIndexGpu(stage: String, progress: Float): Int {
    val lower = stage.lowercase(TrLocale)
    return when {
        lower.contains("soğuma") || lower.contains("soguma") -> -1
        lower.contains("ışın") || lower.contains("isin") || lower.contains("izleme") -> 0
        lower.contains("gölgelendirici") || lower.contains("golgelendirici") || lower.contains("alu") -> 1
        lower.contains("doku") || lower.contains("bellek") -> 2
        lower.contains("geometri") -> 3
        progress < 1f / 4f -> 0
        progress < 2f / 4f -> 1
        progress < 3f / 4f -> 2
        else -> 3
    }
}

@Composable
private fun ArchivedResult(
    run: RunResult?,
    stress: StressResult?,
    gpu: GpuResult? = null,
    isModern: Boolean = false,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .background(NavyAbyss)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹  Geçmiş",
                color = Turquoise,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onBack)
                    .padding(vertical = 14.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    gpu != null -> "GPU ölçümü"
                    stress != null -> "Stres · ${stress.seconds} sn"
                    isModern && run != null -> "Modern ölçüm"
                    run?.isLegacy() == true -> "Eski profil"
                    else -> "Normal ölçüm"
                },
                color = when {
                    gpu != null -> EmeraldGpu
                    isModern && run != null -> IndigoModern
                    else -> InkSecondary
                },
                fontSize = 13.5.sp,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (run != null) {
                SelectedRunSection(run = run, isLatest = false, isModern = isModern)
            } else if (gpu != null) {
                SelectedGpuSection(result = gpu, isLatest = false)
            } else if (stress != null) {
                SelectedStressSection(stress, isLatest = false)
            }
        }
    }
}

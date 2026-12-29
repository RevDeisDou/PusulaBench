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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val NavyAbyss = Color(0xFF070D1A)
internal val NavySurface = Color(0xFF0E182D)
internal val NavySurfaceElevated = Color(0xFF152340)
internal val NavyTrack = Color(0xFF1B2C4D)
internal val NavyBorder = Color(0xFF233860)

internal val Turquoise = Color(0xFF2DE2D4)
internal val TurquoiseDeep = Color(0xFF12A89D)
internal val TurquoiseTint = Color(0xFF103642)

internal val Apricot = Color(0xFFFFA96E)
internal val ApricotDeep = Color(0xFFE87846)
internal val ApricotTint = Color(0xFF3A2424)

internal val IndigoModern = Color(0xFF9A8CFF)
internal val IndigoTint = Color(0xFF1E2248)

internal val EmeraldGpu = Color(0xFF4ADE80)
internal val EmeraldTint = Color(0xFF103326)

internal val CoralAlert = Color(0xFFFF7A61)
internal val CoralTint = Color(0xFF3B1E24)

internal val InkPrimary = Color(0xFFF2F6FF)
internal val InkSecondary = Color(0xFFA2B4D0)
internal val InkMuted = Color(0xFF6B80A3)

internal val PusulaColorScheme = darkColorScheme(
    primary = Turquoise,
    onPrimary = NavyAbyss,
    secondary = Apricot,
    onSecondary = NavyAbyss,
    background = NavyAbyss,
    onBackground = InkPrimary,
    surface = NavySurface,
    onSurface = InkPrimary,
    surfaceVariant = NavySurfaceElevated,
    onSurfaceVariant = InkSecondary,
    outline = NavyBorder,
    error = CoralAlert,
    onError = NavyAbyss,
)

internal val TrLocale: Locale = Locale.forLanguageTag("tr-TR")

internal enum class BenchMode {
    Normal,
    Modern,
    Gpu,
    Stress,
}

internal val StressDurations = listOf(30, 60, 180)

internal data class WorkloadSpec(
    val title: String,
    val detail: String,
)

internal val WorkloadsV3 = listOf(
    WorkloadSpec("Tamsayı", "1 MB Introsort ve ikili arama"),
    WorkloadSpec("Matris", "256×256 FP32 bloklu vektör çarpımı"),
    WorkloadSpec("Görüntü", "1 MP bulanıklaştırma ve kenar filtresi"),
    WorkloadSpec("Sıkıştırma", "256 KB LZ77 sıkıştırma ve açma"),
    WorkloadSpec("Fizik", "256 cisimli 3B etkileşim simülasyonu"),
    WorkloadSpec("Kripto & Bellek", "ChaCha20, SHA-256 ve 2 MB önbellek gezisi"),
)

internal val WorkloadsModern = listOf(
    WorkloadSpec("Yapay Zekâ", "Int8 yapay zekâ matrisi (DotProd / I8MM)"),
    WorkloadSpec("Kriptografi", "2 MB AES-128 ve SHA-256 (Donanım ISA)"),
    WorkloadSpec("Veri & Metin", "1 MB yapısal ayrıştırma ve CRC32"),
    WorkloadSpec("Işın İzleme", "3B ışın izleme ve HDR bulanıklaştırma"),
    WorkloadSpec("Sıkıştırma", "1 MB LZ77 sıkıştırma ve doğrulama"),
    WorkloadSpec("Bellek & Graf", "8 MB rastgele önbellek ve graf gezisi"),
)

internal val WorkloadsGpu = listOf(
    WorkloadSpec("Işın İzleme", "512×512 3B SDF ışın izleme ve gölge"),
    WorkloadSpec("Gölgelendirici", "1024×1024 yoğun FP32 ALU hesaplama"),
    WorkloadSpec("Doku & Bellek", "1024×1024 çok geçişli doku bant genişliği"),
    WorkloadSpec("Geometri", "65B üçgenli 3B sahne ve derinlik"),
)

internal val WorkloadsV2 = listOf(
    WorkloadSpec("Tamsayı", "Aritmetik, dallanma ve bit akışı"),
    WorkloadSpec("Matris", "Yoğun çarpım ve önbellek erişimi"),
    WorkloadSpec("Görüntü", "Piksel filtreleme ve renk dönüşümü"),
    WorkloadSpec("Sıkıştırma", "Veri kodlama ve sözlük taraması"),
    WorkloadSpec("Fizik", "Kayan nokta simülasyon ve vektör"),
)

internal val WorkloadsV1 = WorkloadsV2.take(3)

internal fun RunResult.isV3(): Boolean = single.size == 6

internal fun RunResult.isV2(): Boolean = single.size == 5

internal fun RunResult.isV1(): Boolean = single.size == 3

internal fun RunResult.isLegacy(): Boolean = !isV3()

internal fun Double?.safeRate(): Double =
    this?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

internal fun formatScore(score: Int): String =
    NumberFormat.getIntegerInstance(TrLocale).format(score)

internal fun formatWatts(watts: Double): String {
    val safe = watts.takeIf { it.isFinite() && it >= 0.0 } ?: return "—"
    return String.format(TrLocale, "%.2f W", safe)
}

internal fun formatRateNumber(value: Double): String {
    val safe = value.safeRate()
    return when {
        safe >= 1_000_000_000.0 -> String.format(TrLocale, "%.2f Mr", safe / 1_000_000_000.0)
        safe >= 1_000_000.0 -> String.format(TrLocale, "%.2f M", safe / 1_000_000.0)
        safe >= 10_000.0 -> String.format(TrLocale, "%.1f B", safe / 1_000.0)
        safe >= 1_000.0 -> String.format(TrLocale, "%.2f B", safe / 1_000.0)
        safe >= 100.0 -> String.format(TrLocale, "%.0f", safe)
        safe >= 10.0 -> String.format(TrLocale, "%.1f", safe)
        else -> String.format(TrLocale, "%.2f", safe)
    }
}

internal fun formatRate(value: Double): String = "${formatRateNumber(value)} iş/s"

internal fun formatFps(value: Double): String {
    val safe = value.takeIf { it.isFinite() && it > 0.0 } ?: return "—"
    return when {
        safe >= 100.0 -> String.format(TrLocale, "%.0f kare/s", safe)
        safe >= 10.0 -> String.format(TrLocale, "%.1f kare/s", safe)
        else -> String.format(TrLocale, "%.2f kare/s", safe)
    }
}

internal fun formatPercent(value: Double?, decimals: Int = 1): String {
    val safe = value?.takeIf { it.isFinite() } ?: return "—"
    return if (decimals <= 0) {
        String.format(TrLocale, "%%%.0f", safe)
    } else {
        String.format(TrLocale, "%%%.${decimals}f", safe)
    }
}

internal fun formatTemp(temp: Double): String =
    String.format(TrLocale, "%.1f°C", temp)

internal fun formatTempDelta(delta: Double): String {
    val prefix = if (delta >= 0.05) "+" else ""
    return "$prefix${String.format(TrLocale, "%.1f°C", delta)}"
}

internal fun formatTimestamp(epochMs: Long): String {
    val formatter = SimpleDateFormat("d MMM · HH:mm", TrLocale)
    return formatter.format(Date(epochMs))
}

internal fun thermalStatusLabel(thermal: Int?): String = when (thermal) {
    null -> "—"
    0 -> "Normal"
    1 -> "Hafif"
    2 -> "Orta"
    3 -> "Yüksek"
    4 -> "Kritik"
    5 -> "Acil"
    6 -> "Kapanma"
    else -> "Seviye $thermal"
}

internal fun thermalStatusColor(thermal: Int?): Color = when (thermal) {
    null -> InkMuted
    0 -> Turquoise
    1, 2 -> Apricot
    else -> CoralAlert
}

internal fun retentionColor(retention: Double): Color = when {
    !retention.isFinite() -> InkMuted
    retention >= 90.0 -> Turquoise
    retention >= 75.0 -> Apricot
    else -> CoralAlert
}

internal fun isErrorStage(stage: String): Boolean {
    val lower = stage.lowercase(TrLocale)
    return lower.contains("hata") ||
        lower.contains("iptal") ||
        lower.contains("başarısız") ||
        lower.contains("basarisiz") ||
        lower.contains("durdurul") ||
        lower.contains("yüklenemedi") ||
        lower.contains("tamamlanamadı") ||
        lower.contains("error") ||
        lower.contains("fail")
}

@Composable
internal fun PowerSummaryCard(
    power: PowerStats?,
    isLive: Boolean = false,
    isPending: Boolean = false,
) {
    val avg = power?.averageWatts?.takeIf { it.isFinite() && it >= 0.0 }
    val peak = power?.peakWatts?.takeIf { it.isFinite() && it >= 0.0 }
    val hasPower = avg != null || peak != null
    if (!hasPower && !isLive) return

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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (hasPower) Turquoise else InkMuted),
                    )
                    Text(
                        text = "Pil gücü",
                        color = InkPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "Tahmini cihaz toplamı",
                    color = InkMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (hasPower) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PowerStatCell(
                        modifier = Modifier.weight(1f),
                        label = "Ortalama",
                        value = avg?.let { formatWatts(it) } ?: "—",
                        accent = Turquoise,
                    )
                    PowerStatCell(
                        modifier = Modifier.weight(1f),
                        label = "Tepe",
                        value = peak?.let { formatWatts(it) } ?: "—",
                        accent = Apricot,
                    )
                }
            } else {
                Text(
                    text = if (isPending) "Ölçülüyor..." else "Şarjda veya bu cihazda ölçülemiyor",
                    color = InkSecondary,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun PowerStatCell(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    accent: Color,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavyAbyss.copy(alpha = 0.58f))
            .border(1.dp, NavyBorder.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = InkSecondary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            text = value,
            color = accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
internal fun DetailsToggleCard(
    expanded: Boolean,
    subtitle: String,
    onToggle: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onToggle),
        color = NavySurface,
        shape = shape,
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) Turquoise.copy(alpha = 0.42f) else NavyBorder,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = "Ayrıntılar",
                    color = InkPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    color = InkMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = if (expanded) "Gizle" else "Göster",
                    color = Turquoise,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                ExpandChevronGlyph(
                    expanded = expanded,
                    modifier = Modifier.size(14.dp),
                    color = Turquoise,
                )
            }
        }
    }
}

@Composable
private fun ExpandChevronGlyph(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    color: Color,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val path = Path().apply {
            if (expanded) {
                moveTo(size.width * 0.20f, size.height * 0.64f)
                lineTo(size.width * 0.50f, size.height * 0.34f)
                lineTo(size.width * 0.80f, size.height * 0.64f)
            } else {
                moveTo(size.width * 0.20f, size.height * 0.36f)
                lineTo(size.width * 0.50f, size.height * 0.66f)
                lineTo(size.width * 0.80f, size.height * 0.36f)
            }
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
internal fun AmbientNavyBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF0B162C),
                    NavyAbyss,
                    Color(0xFF060B16),
                ),
            ),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Turquoise.copy(alpha = 0.13f), Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.06f),
                radius = size.width * 0.72f,
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.12f, size.height * 0.06f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Apricot.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.18f),
                radius = size.width * 0.65f,
            ),
            radius = size.width * 0.65f,
            center = Offset(size.width * 0.92f, size.height * 0.18f),
        )

        val arcCenter = Offset(size.width * 0.88f, size.height * 0.05f)
        val radii = listOf(size.width * 0.34f, size.width * 0.52f)
        radii.forEach { radius ->
            drawCircle(
                color = NavyBorder.copy(alpha = 0.25f),
                radius = radius,
                center = arcCenter,
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }
}

@Composable
internal fun CompassEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.45f

        drawCircle(
            color = Turquoise.copy(alpha = 0.28f),
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = 1.4.dp.toPx()),
        )

        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val inner = if (i % 2 == 0) r * 0.72f else r * 0.82f
            val sx = cx + (cos(angle) * inner).toFloat()
            val sy = cy + (sin(angle) * inner).toFloat()
            val ex = cx + (cos(angle) * r).toFloat()
            val ey = cy + (sin(angle) * r).toFloat()
            drawLine(
                color = if (i % 2 == 0) InkSecondary.copy(alpha = 0.7f) else InkMuted.copy(alpha = 0.45f),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        rotate(degrees = 32f, pivot = Offset(cx, cy)) {
            val north = Path().apply {
                moveTo(cx, cy - r * 0.76f)
                lineTo(cx + r * 0.22f, cy)
                lineTo(cx - r * 0.22f, cy)
                close()
            }
            val south = Path().apply {
                moveTo(cx, cy + r * 0.76f)
                lineTo(cx + r * 0.22f, cy)
                lineTo(cx - r * 0.22f, cy)
                close()
            }
            drawPath(north, color = Turquoise)
            drawPath(south, color = Apricot)
            drawCircle(color = NavyAbyss, radius = r * 0.12f, center = Offset(cx, cy))
        }
    }
}

@Composable
internal fun IdleCompassDial(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = size.minDimension * 0.46f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Turquoise.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(cx, cy),
                radius = outerR,
            ),
            radius = outerR,
            center = Offset(cx, cy),
        )

        drawCircle(
            color = NavyBorder,
            radius = outerR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5.dp.toPx()),
        )

        drawCircle(
            color = NavyBorder.copy(alpha = 0.55f),
            radius = outerR * 0.68f,
            center = Offset(cx, cy),
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            ),
        )

        for (i in 0 until 24) {
            val rad = i * (2.0 * PI / 24.0)
            val cardinal = i % 6 == 0
            val inner = if (cardinal) outerR * 0.78f else outerR * 0.88f
            drawLine(
                color = when {
                    i == 0 -> Turquoise
                    cardinal -> Apricot.copy(alpha = 0.8f)
                    else -> InkMuted.copy(alpha = 0.45f)
                },
                start = Offset(cx + (cos(rad) * inner).toFloat(), cy + (sin(rad) * inner).toFloat()),
                end = Offset(cx + (cos(rad) * outerR).toFloat(), cy + (sin(rad) * outerR).toFloat()),
                strokeWidth = if (cardinal) 2.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        rotate(degrees = 28f, pivot = Offset(cx, cy)) {
            val north = Path().apply {
                moveTo(cx, cy - outerR * 0.66f)
                lineTo(cx + outerR * 0.15f, cy)
                lineTo(cx - outerR * 0.15f, cy)
                close()
            }
            val south = Path().apply {
                moveTo(cx, cy + outerR * 0.66f)
                lineTo(cx + outerR * 0.15f, cy)
                lineTo(cx - outerR * 0.15f, cy)
                close()
            }
            drawPath(north, brush = Brush.verticalGradient(listOf(Turquoise, TurquoiseDeep)))
            drawPath(south, brush = Brush.verticalGradient(listOf(ApricotDeep, Apricot)))
            drawCircle(color = NavySurface, radius = outerR * 0.10f, center = Offset(cx, cy))
            drawCircle(color = InkPrimary, radius = outerR * 0.045f, center = Offset(cx, cy))
        }
    }
}

@Composable
internal fun ChipGlyph(modifier: Modifier = Modifier, tint: Color) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pad = w * 0.22f
        val stroke = 1.3.dp.toPx()

        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke),
        )
        drawRect(
            color = tint.copy(alpha = 0.4f),
            topLeft = Offset(w * 0.38f, h * 0.38f),
            size = Size(w * 0.24f, h * 0.24f),
        )
        val pins = listOf(0.36f, 0.64f)
        pins.forEach { frac ->
            drawLine(tint, Offset(w * frac, 0f), Offset(w * frac, pad), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(w * frac, h - pad), Offset(w * frac, h), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(0f, h * frac), Offset(pad, h * frac), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(w - pad, h * frac), Offset(w, h * frac), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

@Composable
internal fun StageNoticeBanner(stage: String) {
    val isAlert = isErrorStage(stage)
    val accent = if (isAlert) CoralAlert else Turquoise
    val bg = if (isAlert) CoralTint else TurquoiseTint

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusGlyph(
                modifier = Modifier.size(17.dp),
                color = accent,
                isAlert = isAlert,
            )
            Text(
                text = stage,
                color = InkPrimary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun StatusGlyph(modifier: Modifier = Modifier, color: Color, isAlert: Boolean) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.45f
        val stroke = 1.6.dp.toPx()

        drawCircle(
            color = color,
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = stroke),
        )
        if (isAlert) {
            drawLine(
                color = color,
                start = Offset(cx, cy - r * 0.42f),
                end = Offset(cx, cy + r * 0.12f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = color,
                radius = stroke * 0.65f,
                center = Offset(cx, cy + r * 0.42f),
            )
        } else {
            drawCircle(
                color = color,
                radius = stroke * 0.65f,
                center = Offset(cx, cy - r * 0.36f),
            )
            drawLine(
                color = color,
                start = Offset(cx, cy - r * 0.08f),
                end = Offset(cx, cy + r * 0.42f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
internal fun MetricPillColumn(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NavyAbyss.copy(alpha = 0.55f))
            .border(1.dp, NavyBorder.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = InkMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sub,
            color = InkSecondary,
            fontSize = 11.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun LegendChip(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 12.dp, height = 5.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(color),
        )
        Text(
            text = label,
            color = InkSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun MiniBadge(text: String, color: Color, bg: Color) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun ChevronGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(size.width * 0.34f, size.height * 0.22f)
            lineTo(size.width * 0.68f, size.height * 0.50f)
            lineTo(size.width * 0.34f, size.height * 0.78f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
internal fun PlayGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.20f, size.height * 0.14f)
            lineTo(size.width * 0.88f, size.height * 0.50f)
            lineTo(size.width * 0.20f, size.height * 0.86f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
internal fun StopGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.14f, size.height * 0.14f),
            size = Size(size.width * 0.72f, size.height * 0.72f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
        )
    }
}

package dev.pusula.bench

import android.os.Build
import java.io.File
import java.util.Locale

internal object DeviceInfo {
    private const val UNKNOWN_DEVICE = "Android Cihaz"
    private const val UNKNOWN_SOC = "İşlemci bilgisi yok"

    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val QUALCOMM_PREFIX_REGEX = Regex(
        """^Qualcomm\s+Technologies,?\s+Inc\.?\s+""",
        RegexOption.IGNORE_CASE,
    )
    private val IGNORED_SOC_VALUES = setOf("unknown", "default")
    private val GENERIC_SOC_NAMES = setOf("qcom", "mtk", "exynos", "android")

    private val systemPropertiesGet by lazy {
        runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
        }.getOrNull()
    }

    fun deviceName(): String = formatDeviceName(Build.MANUFACTURER, Build.MODEL)

    fun socName(): String {
        val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER
        } else {
            null
        }
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL
        } else {
            null
        }
        return resolveSocName(
            socManufacturer = socManufacturer,
            socModel = socModel,
            propManufacturer = systemProperty("ro.soc.manufacturer"),
            propModel = systemProperty("ro.soc.model"),
            boardPlatform = systemProperty("ro.board.platform"),
            mediatekPlatform = systemProperty("ro.mediatek.platform"),
            chipname = systemProperty("ro.hardware.chipname"),
            cpuinfoHardware = readCpuInfoHardware(),
            buildHardware = Build.HARDWARE,
        )
    }

    internal fun formatDeviceName(manufacturer: String?, model: String?): String {
        val rawManufacturer = manufacturer?.trim().orEmpty()
        val rawModel = model?.trim().orEmpty()
        if (rawManufacturer.isEmpty() && rawModel.isEmpty()) return UNKNOWN_DEVICE

        val cleanManufacturer = formatBrandName(rawManufacturer)
        if (rawModel.isEmpty()) return cleanManufacturer
        if (rawManufacturer.isEmpty()) return rawModel

        if (startsWithBrand(rawModel, rawManufacturer)) {
            return applyBrandPrefix(rawModel, rawManufacturer, cleanManufacturer)
        }
        return "$cleanManufacturer $rawModel"
    }

    internal fun resolveSocName(
        socManufacturer: String?,
        socModel: String?,
        propManufacturer: String?,
        propModel: String?,
        boardPlatform: String?,
        mediatekPlatform: String?,
        chipname: String?,
        cpuinfoHardware: String?,
        buildHardware: String?,
    ): String {
        val candidates = listOfNotNull(
            combineManufacturerAndModel(socManufacturer, socModel),
            combineManufacturerAndModel(propManufacturer, propModel),
            cleanCandidate(chipname),
            cleanCandidate(mediatekPlatform),
            cleanCpuInfoHardware(cpuinfoHardware),
            cleanCandidate(boardPlatform),
        )
        val hardwareFallback = cleanCandidate(buildHardware)

        candidates.firstOrNull { !isGenericSoc(it) }?.let { return it }
        hardwareFallback?.takeIf { !isGenericSoc(it) }?.let { return it }
        return hardwareFallback ?: candidates.firstOrNull() ?: UNKNOWN_SOC
    }

    internal fun parseCpuInfoHardware(cpuInfoText: String): String? {
        for (line in cpuInfoText.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            if (key.equals("Hardware", ignoreCase = true)) {
                val value = line.substring(colon + 1).trim()
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    private fun systemProperty(key: String): String? = runCatching {
        (systemPropertiesGet?.invoke(null, key, "") as? String)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun readCpuInfoHardware(): String? = runCatching {
        parseCpuInfoHardware(File("/proc/cpuinfo").readText())
    }.getOrNull()

    private fun combineManufacturerAndModel(manufacturer: String?, model: String?): String? {
        val cleanModel = cleanCandidate(model) ?: return null
        if (isGenericSoc(cleanModel)) return cleanModel

        val rawManufacturer = cleanCandidate(manufacturer) ?: return cleanModel
        val cleanManufacturer = formatBrandName(rawManufacturer)
        if (startsWithBrand(cleanModel, rawManufacturer)) {
            return applyBrandPrefix(cleanModel, rawManufacturer, cleanManufacturer)
        }
        return "$cleanManufacturer $cleanModel"
    }

    private fun cleanCpuInfoHardware(raw: String?): String? {
        val cleaned = cleanCandidate(raw) ?: return null
        val match = QUALCOMM_PREFIX_REGEX.find(cleaned)
        if (match != null) {
            val rest = cleanCandidate(cleaned.substring(match.value.length)) ?: return null
            return if (isGenericSoc(rest)) rest else "Qualcomm $rest"
        }
        return cleaned
    }

    private fun cleanCandidate(raw: String?): String? {
        val collapsed = raw?.trim()?.replace(WHITESPACE_REGEX, " ") ?: return null
        if (collapsed.isEmpty()) return null
        if (collapsed.lowercase(Locale.ROOT) in IGNORED_SOC_VALUES) return null
        return collapsed
    }

    private fun isGenericSoc(value: String): Boolean =
        value.lowercase(Locale.ROOT) in GENERIC_SOC_NAMES

    private fun formatBrandWord(word: String): String {
        val letters = word.filter { it.isLetter() }
        if (letters.isEmpty() || !letters.all { it.isLowerCase() }) return word
        return word.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
        }
    }

    private fun formatBrandName(raw: String): String =
        raw.split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
            .joinToString(" ") { formatBrandWord(it) }

    private fun startsWithBrand(text: String, brand: String): Boolean {
        if (!text.startsWith(brand, ignoreCase = true)) return false
        if (text.length == brand.length) return true
        return !text[brand.length].isLetterOrDigit()
    }

    private fun applyBrandPrefix(value: String, rawBrand: String, cleanBrand: String): String {
        val prefix = value.substring(0, rawBrand.length)
        val prefixLetters = prefix.filter { it.isLetter() }
        return if (prefixLetters.isNotEmpty() && prefixLetters.all { it.isLowerCase() }) {
            cleanBrand + value.substring(rawBrand.length)
        } else {
            value
        }
    }
}

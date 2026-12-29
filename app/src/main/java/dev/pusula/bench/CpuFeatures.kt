package dev.pusula.bench

import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

internal data class CpuFeatureSet(
    val mask: Int,
    val labels: List<String>,
)

/**
 * Detects ARM64 hardware instruction set extensions at runtime using Linux ELF
 * auxiliary vector (`/proc/self/auxv`) and `/proc/cpuinfo` (`Features`) so the
 * Modern benchmark mode can safely dispatch `AES`, `SHA2`, `CRC32`, `DotProd`,
 * and `I8MM` without ever risking `SIGILL` on older CPUs.
 */
internal object CpuFeatures {
    const val FEATURE_AES = 1 shl 0
    const val FEATURE_SHA2 = 1 shl 1
    const val FEATURE_CRC32 = 1 shl 2
    const val FEATURE_DOTPROD = 1 shl 3
    const val FEATURE_I8MM = 1 shl 4

    // Linux aarch64 UAPI elf.h / asm/hwcap.h constants.
    private const val AT_NULL = 0L
    private const val AT_HWCAP = 16L
    private const val AT_HWCAP2 = 26L

    private const val HWCAP_AES = 1L shl 3
    private const val HWCAP_SHA2 = 1L shl 6
    private const val HWCAP_CRC32 = 1L shl 7
    private const val HWCAP_ASIMDDP = 1L shl 20
    private const val HWCAP2_I8MM = 1L shl 13

    fun detect(): CpuFeatureSet {
        if (!isArm64Process()) return CpuFeatureSet(0, emptyList())
        val auxvMask = runCatching {
            parseAuxvAarch64(File("/proc/self/auxv").readBytes())
        }.getOrNull()
        val cpuinfoMask = runCatching {
            parseCpuInfoFeatures(File("/proc/cpuinfo").readText())
        }.getOrNull()

        // Prefer authoritative kernel auxv; when both exist take intersection to be 100% SIGILL-safe.
        val mask = when {
            auxvMask != null && cpuinfoMask != null -> auxvMask and cpuinfoMask
            auxvMask != null -> auxvMask
            cpuinfoMask != null -> cpuinfoMask
            else -> 0
        }
        return CpuFeatureSet(mask, labelsFor(mask))
    }

    internal fun labelsFor(mask: Int): List<String> = buildList {
        if ((mask and FEATURE_AES) != 0) add("AES")
        if ((mask and FEATURE_SHA2) != 0) add("SHA2")
        if ((mask and FEATURE_DOTPROD) != 0) add("DotProd")
        if ((mask and FEATURE_I8MM) != 0) add("I8MM")
        if ((mask and FEATURE_CRC32) != 0) add("CRC32")
    }

    internal fun parseAuxvAarch64(bytes: ByteArray): Int? {
        if (bytes.size < 16) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var hwcap: Long? = null
        var hwcap2 = 0L
        while (buf.remaining() >= 16) {
            val key = buf.long
            val value = buf.long
            if (key == AT_NULL) break
            when (key) {
                AT_HWCAP -> hwcap = value
                AT_HWCAP2 -> hwcap2 = value
            }
        }
        val cap = hwcap ?: return null
        var mask = 0
        if ((cap and HWCAP_AES) != 0L) mask = mask or FEATURE_AES
        if ((cap and HWCAP_SHA2) != 0L) mask = mask or FEATURE_SHA2
        if ((cap and HWCAP_CRC32) != 0L) mask = mask or FEATURE_CRC32
        if ((cap and HWCAP_ASIMDDP) != 0L) mask = mask or FEATURE_DOTPROD
        if ((hwcap2 and HWCAP2_I8MM) != 0L) mask = mask or FEATURE_I8MM
        return mask
    }

    internal fun parseCpuInfoFeatures(cpuInfoText: String): Int? {
        var foundLine = false
        var commonTokens: Set<String>? = null
        for (line in cpuInfoText.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            if (!key.equals("Features", ignoreCase = true)) continue
            foundLine = true
            val tokens = line.substring(colon + 1)
                .trim()
                .lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .toSet()
            // Intersect across heterogeneous cores so multi-core never hits an unsupported ISA.
            commonTokens = commonTokens?.intersect(tokens) ?: tokens
        }
        if (!foundLine) return null
        val tokens = commonTokens.orEmpty()
        var mask = 0
        if ("aes" in tokens) mask = mask or FEATURE_AES
        if ("sha2" in tokens) mask = mask or FEATURE_SHA2
        if ("crc32" in tokens) mask = mask or FEATURE_CRC32
        if ("asimddp" in tokens) mask = mask or FEATURE_DOTPROD
        if ("i8mm" in tokens) mask = mask or FEATURE_I8MM
        return mask
    }

    private fun isArm64Process(): Boolean {
        val arch = System.getProperty("os.arch")?.lowercase(Locale.ROOT).orEmpty()
        if (arch.contains("aarch64") || arch.contains("arm64")) return true
        return Build.SUPPORTED_64_BIT_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) } &&
            !arch.contains("x86") && !arch.contains("amd64") && !arch.contains("i686") &&
            !arch.startsWith("armv7")
    }
}

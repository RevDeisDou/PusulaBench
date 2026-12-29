package dev.pusula.bench

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CpuFeaturesTest {
    @Test fun parsesCpuInfoForFlagshipAndMidrangeDevices() {
        val flagship = """
            processor : 0
            Features  : fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm jscvt fcma lrcpc dcpop sha3 sm3 sm4 asimddp sha512 asimdfhm dit uscat ilrcpc flagm sb paca pacg dcpodp flagm2 frint i8mm bf16
            processor : 7
            Features  : fp asimd evtstrm aes pmull sha1 sha2 crc32 asimddp i8mm
        """.trimIndent()
        val fullMask = CpuFeatures.parseCpuInfoFeatures(flagship)!!
        assertEquals(
            listOf("AES", "SHA2", "DotProd", "I8MM", "CRC32"),
            CpuFeatures.labelsFor(fullMask),
        )

        val sd888 = "Features\t: fp asimd aes pmull sha1 sha2 crc32 asimddp"
        assertEquals(
            listOf("AES", "SHA2", "DotProd", "CRC32"),
            CpuFeatures.labelsFor(CpuFeatures.parseCpuInfoFeatures(sd888)!!),
        )

        val sd662 = "Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32"
        assertEquals(
            listOf("AES", "SHA2", "CRC32"),
            CpuFeatures.labelsFor(CpuFeatures.parseCpuInfoFeatures(sd662)!!),
        )

        assertNull(CpuFeatures.parseCpuInfoFeatures("processor : 0\nHardware : qcom"))
    }

    @Test fun intersectsHeterogeneousCoreFeatures() {
        val mixed = """
            Features : fp asimd aes sha2 crc32 asimddp i8mm
            Features : fp asimd aes sha2 crc32 asimddp
        """.trimIndent()
        assertEquals(
            listOf("AES", "SHA2", "DotProd", "CRC32"),
            CpuFeatures.labelsFor(CpuFeatures.parseCpuInfoFeatures(mixed)!!),
        )
    }

    @Test fun parsesAarch64AuxvVector() {
        val buf = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(16L).putLong((1L shl 3) or (1L shl 6) or (1L shl 7) or (1L shl 20)) // AT_HWCAP
        buf.putLong(26L).putLong(1L shl 13) // AT_HWCAP2 (I8MM)
        buf.putLong(0L).putLong(0L) // AT_NULL
        val mask = CpuFeatures.parseAuxvAarch64(buf.array())!!
        assertEquals(
            listOf("AES", "SHA2", "DotProd", "I8MM", "CRC32"),
            CpuFeatures.labelsFor(mask),
        )
        assertNull(CpuFeatures.parseAuxvAarch64(ByteArray(8)))
    }
}

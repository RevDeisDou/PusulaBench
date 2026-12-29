package dev.pusula.bench

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceInfoTest {
    @Test fun formatDeviceNameCapitalizesLowercaseBrandsWithRootLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("Samsung SM-S918B", DeviceInfo.formatDeviceName("samsung", "SM-S918B"))
            assertEquals("Realme RMX3311", DeviceInfo.formatDeviceName("realme", "RMX3311"))
            assertEquals("Xiaomi 2201116TG", DeviceInfo.formatDeviceName("xiaomi", "2201116TG"))
            assertEquals("Infinix X6833B", DeviceInfo.formatDeviceName("infinix", "X6833B"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun formatDeviceNamePreservesIntentionalBrandCasing() {
        assertEquals("OPPO CPH2195", DeviceInfo.formatDeviceName("OPPO", "CPH2195"))
        assertEquals("HTC U12+", DeviceInfo.formatDeviceName("HTC", "U12+"))
        assertEquals("LG LM-V600", DeviceInfo.formatDeviceName("LG", "LM-V600"))
        assertEquals("OnePlus CPH2449", DeviceInfo.formatDeviceName("OnePlus", "CPH2449"))
        assertEquals("iQOO I2217", DeviceInfo.formatDeviceName("iQOO", "I2217"))
    }

    @Test fun formatDeviceNameDeduplicatesPrefixedModelAndFixesLowercasePrefix() {
        assertEquals("Samsung SM-G991B", DeviceInfo.formatDeviceName("samsung", "samsung SM-G991B"))
        assertEquals("Realme GT Neo 2", DeviceInfo.formatDeviceName("realme", "realme GT Neo 2"))
        assertEquals("OPPO CPH2195", DeviceInfo.formatDeviceName("OPPO", "oppo CPH2195"))
        assertEquals("OnePlus 11", DeviceInfo.formatDeviceName("OnePlus", "OnePlus 11"))
        assertEquals("Samsung Galaxy S23", DeviceInfo.formatDeviceName("Samsung", "Samsung Galaxy S23"))
        assertEquals("Mi Mix 4", DeviceInfo.formatDeviceName("Mi", "Mix 4"))
    }

    @Test fun formatDeviceNameHandlesBlankAndPartialInputs() {
        assertEquals("Android Cihaz", DeviceInfo.formatDeviceName(null, null))
        assertEquals("Android Cihaz", DeviceInfo.formatDeviceName("   ", ""))
        assertEquals("Pixel 8", DeviceInfo.formatDeviceName(" ", "Pixel 8"))
        assertEquals("Samsung", DeviceInfo.formatDeviceName("samsung", "  "))
    }

    @Test fun resolveSocNamePrefersAndroid12SocFields() {
        assertEquals(
            "QTI SM8350",
            DeviceInfo.resolveSocName(
                socManufacturer = "QTI",
                socModel = "SM8350",
                propManufacturer = "Qualcomm",
                propModel = "SDM8350",
                boardPlatform = "lahaina",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = "Qualcomm Technologies, Inc LAHAINA",
                buildHardware = "qcom",
            ),
        )
        assertEquals(
            "Qualcomm SM8450",
            DeviceInfo.resolveSocName(
                socManufacturer = "Qualcomm",
                socModel = "Qualcomm SM8450",
                propManufacturer = null,
                propModel = null,
                boardPlatform = "taro",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = null,
                buildHardware = "qcom",
            ),
        )
        assertEquals(
            "Samsung s5e9925",
            DeviceInfo.resolveSocName(
                socManufacturer = "samsung",
                socModel = "s5e9925",
                propManufacturer = null,
                propModel = null,
                boardPlatform = "exynos",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = null,
                buildHardware = "exynos",
            ),
        )
        assertEquals(
            "SM6115",
            DeviceInfo.resolveSocName(
                socManufacturer = "unknown",
                socModel = "SM6115",
                propManufacturer = null,
                propModel = null,
                boardPlatform = "bengal",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = null,
                buildHardware = "qcom",
            ),
        )
    }

    @Test fun resolveSocNameUsesSystemPropertySocWhenBuildSocUnavailable() {
        assertEquals(
            "Mediatek MT6877",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = "unknown",
                propManufacturer = "Mediatek",
                propModel = "MT6877",
                boardPlatform = "mt6877",
                mediatekPlatform = "MT6877V/ZA",
                chipname = null,
                cpuinfoHardware = "MT6877",
                buildHardware = "mtk",
            ),
        )
    }

    @Test fun resolveSocNameHandlesOppoAndroid11QualcommCpuinfoAndQcom() {
        assertEquals(
            "Qualcomm SM6115",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = null,
                propManufacturer = null,
                propModel = null,
                boardPlatform = "bengal",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = "Qualcomm Technologies, Inc SM6115",
                buildHardware = "qcom",
            ),
        )
        assertEquals(
            "Qualcomm SM6115",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = null,
                propManufacturer = null,
                propModel = null,
                boardPlatform = "bengal",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = "Qualcomm Technologies, Inc. SM6115",
                buildHardware = "qcom",
            ),
        )
        assertEquals(
            "bengal",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = null,
                propManufacturer = null,
                propModel = null,
                boardPlatform = "bengal",
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = "qcom",
                buildHardware = "qcom",
            ),
        )
    }

    @Test fun resolveSocNameRespectsPriorityAndSkipsGenericNames() {
        assertEquals(
            "exynos2100",
            DeviceInfo.resolveSocName(
                socManufacturer = "samsung",
                socModel = "exynos",
                propManufacturer = null,
                propModel = "default",
                boardPlatform = "universal2100",
                mediatekPlatform = "mtk",
                chipname = "exynos2100",
                cpuinfoHardware = "android",
                buildHardware = "exynos",
            ),
        )
        assertEquals(
            "MT6769V/CZ",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = null,
                propManufacturer = null,
                propModel = null,
                boardPlatform = "mt6768",
                mediatekPlatform = "MT6769V/CZ",
                chipname = "mtk",
                cpuinfoHardware = "MT6768",
                buildHardware = "mtk",
            ),
        )
        assertEquals(
            "Exynos 990",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = null,
                propManufacturer = null,
                propModel = null,
                boardPlatform = "exynos",
                mediatekPlatform = null,
                chipname = "unknown",
                cpuinfoHardware = "Exynos 990",
                buildHardware = "exynos",
            ),
        )
    }

    @Test fun resolveSocNameFallsBackToBuildHardwareOrUnknownMessage() {
        assertEquals(
            "qcom",
            DeviceInfo.resolveSocName(
                socManufacturer = null,
                socModel = null,
                propManufacturer = null,
                propModel = null,
                boardPlatform = null,
                mediatekPlatform = null,
                chipname = null,
                cpuinfoHardware = null,
                buildHardware = "qcom",
            ),
        )
        assertEquals(
            "İşlemci bilgisi yok",
            DeviceInfo.resolveSocName(
                socManufacturer = "unknown",
                socModel = "DEFAULT",
                propManufacturer = "  ",
                propModel = "unknown",
                boardPlatform = "default",
                mediatekPlatform = "",
                chipname = null,
                cpuinfoHardware = "unknown",
                buildHardware = "  ",
            ),
        )
    }

    @Test fun parseCpuInfoHardwareExtractsTrimmedHardwareValue() {
        val oppoCpuInfo = """
            processor	: 0
            BogoMIPS	: 38.40
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32
            Hardware	: Qualcomm Technologies, Inc SM6115
        """.trimIndent()
        assertEquals(
            "Qualcomm Technologies, Inc SM6115",
            DeviceInfo.parseCpuInfoHardware(oppoCpuInfo),
        )

        val crlfAndEmptyHardware = "Processor\t: ARMv8\r\nHardware\t:   \r\nhardware :  MT6769V/CZ  \r\n"
        assertEquals("MT6769V/CZ", DeviceInfo.parseCpuInfoHardware(crlfAndEmptyHardware))

        assertNull(DeviceInfo.parseCpuInfoHardware("processor : 0\nBogoMIPS : 38.40\n"))
        assertNull(DeviceInfo.parseCpuInfoHardware("Hardware :   \n"))
        assertNull(DeviceInfo.parseCpuInfoHardware(""))
    }
}

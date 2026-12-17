package com.example.fastfilesearch.desktop.edition

/**
 * Per-edition color palette override structure for Phase B theming.
 */
data class DesktopEditionColorPaletteOverride(
    val lightScreenBackground: Long? = null,
    val lightSidebarBackground: Long? = null,
    val lightCardBackground: Long? = null,
    val lightSubCardBackground: Long? = null,
    val lightDivider: Long? = null,
    val lightControlActiveBackground: Long? = null,
    val lightControlActiveContent: Long? = null,
    val lightHighlightBg: Long? = null,
    val lightHighlightFg: Long? = null,
    val darkScreenBackground: Long? = null,
    val darkSidebarBackground: Long? = null,
    val darkCardBackground: Long? = null,
    val darkSubCardBackground: Long? = null,
    val darkDivider: Long? = null,
    val darkControlActiveBackground: Long? = null,
    val darkControlActiveContent: Long? = null,
    val darkHighlightBg: Long? = null,
    val darkHighlightFg: Long? = null,
    val statusSuccess: Long? = null
)

enum class DesktopEdition(
    val editionId: String,
    val appName: String,
    val sidebarTitle: String = appName,
    val sidebarSubtitle: String? = null,
    val exportFilePrefix: String,
    val qrFilePrefix: String,
    val storageFolderName: String,
    val dpapiEntropy: String,
    val dpapiDescription: String,
    val storagePropertiesComment: String,
    val keyEnvelopeComment: String,
    val databaseFileFilterLabel: String,
    val windowIconResource: String,
    val brandLogoResource: String?,
    val packageName: String,
    val upgradeUuid: String,
    val colorPaletteOverride: DesktopEditionColorPaletteOverride? = null
) {
    STANDARD(
        editionId = "standard",
        appName = "بحث آمن",
        exportFilePrefix = "بحث_آمن",
        qrFilePrefix = "safesearch",
        storageFolderName = "SafeSearch",
        dpapiEntropy = "SafeSearch-Desktop-Index-DEK-v1",
        dpapiDescription = "SafeSearch Index Encryption Key",
        storagePropertiesComment = "SafeSearch Desktop Local Storage",
        keyEnvelopeComment = "SafeSearch Index Key Envelope (v1)",
        databaseFileFilterLabel = "SafeSearch Database",
        windowIconResource = "icon.png",
        brandLogoResource = null,
        packageName = "SafeSearch",
        upgradeUuid = "8f4b2a9d-3e1c-4c7f-9b2a-5d6e7f8a9b0c"
    ),
    MILITARY_POLICE(
        editionId = "militaryPolice",
        appName = "الشرطة العسكرية م.ع.4",
        sidebarTitle = "الشرطة العسكرية",
        sidebarSubtitle = "المنطقة العسكرية الرابعة",
        exportFilePrefix = "الشرطة_العسكرية_م.ع.4",
        qrFilePrefix = "mp_safesearch",
        storageFolderName = "FastFileSearch_MP_v1",
        dpapiEntropy = "SafeSearch-MP-v1-Desktop-Index-DEK-v1",
        dpapiDescription = "Military Police Search Index Encryption Key",
        storagePropertiesComment = "Military Police Desktop Local Storage",
        keyEnvelopeComment = "Military Police Index Key Envelope (v1)",
        databaseFileFilterLabel = "Military Police Database",
        windowIconResource = "icon_mp.png",
        brandLogoResource = "brand_mp.png",
        packageName = "MilitaryPoliceSearch",
        upgradeUuid = "c7e3b4a1-9f28-4d62-a519-3b8e0d4f7c12",
        colorPaletteOverride = DesktopEditionColorPaletteOverride(
            lightControlActiveBackground = 0xFFB01C24,
            lightControlActiveContent = 0xFFFFFFFF,
            darkControlActiveBackground = 0xFFD62832,
            darkControlActiveContent = 0xFFFFFFFF,
            lightHighlightBg = 0xFFFFF3C4,
            lightHighlightFg = 0xFF3B2B00,
            darkHighlightBg = 0xFF4A3A0E,
            darkHighlightFg = 0xFFFFD54F,
            statusSuccess = 0xFF008040
        )
    );

    /**
     * Unified V2 signing key shared across editions so any activator edition can license any app edition.
     */
    fun assembleV2SigningKey(): ByteArray {
        val segs = arrayOf(
            stdKeySegment0(),
            stdKeySegment1(),
            stdKeySegment2(),
            stdKeySegment3()
        )
        val out = ByteArray(32)
        var idx = 0
        for (sIdx in segs.indices) {
            val seg = segs[sIdx]
            for (j in seg.indices) {
                val mixer = ((idx * 17) + (sIdx * 31) + 0x5A) and 0xFF
                out[idx] = (seg[j] xor mixer).toByte()
                idx++
            }
        }
        return out
    }

    companion object {
        fun fromId(id: String): DesktopEdition {
            return entries.firstOrNull { it.editionId == id }
                ?: error("Unsupported desktop edition id: '$id'")
        }

        private fun stdKeySegment0(): IntArray = intArrayOf(
            0xD4 xor 0x91, 0x2F xor 0x7A, 0xC1 xor 0x83, 0x5E xor 0x37,
            0xA8 xor 0x42, 0x19 xor 0x6F, 0xE7 xor 0xB5, 0x33 xor 0x5D
        )

        private fun stdKeySegment1(): IntArray = intArrayOf(
            0x72 + 0x19, 0xD3 - 0x4E, 0x44 xor 0x2B, 0x9E xor 0xE1,
            0x61 + 0x24, 0xC5 xor 0x98, 0x1A xor 0x4F, 0xB8 - 0x39
        )

        private fun stdKeySegment2(): IntArray = intArrayOf(
            (0x3C shl 1) xor 0x11, 0x8F xor 0x26, 0x51 + 0x47, 0xA9 xor 0x3F,
            0x22 xor 0x79, 0xE4 xor 0x52, 0x7B - 0x1D, 0x90 xor 0xC7
        )

        private fun stdKeySegment3(): IntArray = intArrayOf(
            0x4D xor 0xA3, 0x66 + 0x3B, 0xF1 xor 0x6C, 0x15 xor 0x88,
            0xC9 xor 0x7E, 0x3A + 0x55, 0x82 xor 0x29, 0xD7 xor 0x41
        )
    }
}

object DesktopEditionConfig {
    val current: DesktopEdition by lazy {
        DesktopEdition.fromId(ActiveDesktopEdition.ID)
    }
}

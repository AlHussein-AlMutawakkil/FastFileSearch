package com.example.fastfilesearch.edition

/**
 * Per-edition color palette overrides for Phase B theming.
 * Null fields keep the standard monochrome defaults.
 */
data class EditionColorPaletteOverride(
    val lightScreenBackground: Long? = null,
    val lightCardBackground: Long? = null,
    val lightElevatedSurface: Long? = null,
    val lightSubCardBackground: Long? = null,
    val lightDivider: Long? = null,
    val lightControlActiveBackground: Long? = null,
    val lightControlActiveContent: Long? = null,
    val lightSwitchInactiveTrack: Long? = null,
    val lightSegmentedContainer: Long? = null,
    val lightSegmentedActive: Long? = null,
    val lightHighlightBg: Long? = null,
    val lightHighlightFg: Long? = null,
    val darkScreenBackground: Long? = null,
    val darkCardBackground: Long? = null,
    val darkElevatedSurface: Long? = null,
    val darkSubCardBackground: Long? = null,
    val darkDivider: Long? = null,
    val darkControlActiveBackground: Long? = null,
    val darkControlActiveContent: Long? = null,
    val darkSwitchInactiveTrack: Long? = null,
    val darkSegmentedContainer: Long? = null,
    val darkSegmentedActive: Long? = null,
    val darkHighlightBg: Long? = null,
    val darkHighlightFg: Long? = null,
    val permissionGranted: Long? = null
)

object SharedEditionLicenseKeys {
    const val UNIFIED_ECDSA_PUBLIC_KEY_BASE64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAERt37fPahuYV+EG8Jr9zMBgYjxJdgjKaKq5CFNjVrFve5EL7N7lB1zDAqtyNniG2NkPGZbzWbLVBx1ZwjCaM5HQ=="

    // --- Split & masked shared secret key assembly (no plaintext single string) ---
    private fun keySegment0(): IntArray = intArrayOf(
        0xD4 xor 0x91, 0x2F xor 0x7A, 0xC1 xor 0x83, 0x5E xor 0x37,
        0xA8 xor 0x42, 0x19 xor 0x6F, 0xE7 xor 0xB5, 0x33 xor 0x5D
    )

    private fun keySegment1(): IntArray = intArrayOf(
        0x72 + 0x19, 0xD3 - 0x4E, 0x44 xor 0x2B, 0x9E xor 0xE1,
        0x61 + 0x24, 0xC5 xor 0x98, 0x1A xor 0x4F, 0xB8 - 0x39
    )

    private fun keySegment2(): IntArray = intArrayOf(
        (0x3C shl 1) xor 0x11, 0x8F xor 0x26, 0x51 + 0x47, 0xA9 xor 0x3F,
        0x22 xor 0x79, 0xE4 xor 0x52, 0x7B - 0x1D, 0x90 xor 0xC7
    )

    private fun keySegment3(): IntArray = intArrayOf(
        0x4D xor 0xA3, 0x66 + 0x3B, 0xF1 xor 0x6C, 0x15 xor 0x88,
        0xC9 xor 0x7E, 0x3A + 0x55, 0x82 xor 0x29, 0xD7 xor 0x41
    )

    fun assembleUnifiedV2SigningKey(): ByteArray {
        val out = ByteArray(32)
        val segs = arrayOf(keySegment0(), keySegment1(), keySegment2(), keySegment3())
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
}

interface AppEditionSpec {
    val editionId: String
    val appName: String
    val exportFilePrefix: String
    val qrFilePrefix: String
    val licensePublicKeyBase64: String
        get() = SharedEditionLicenseKeys.UNIFIED_ECDSA_PUBLIC_KEY_BASE64
    val colorPaletteOverride: EditionColorPaletteOverride?
    fun assembleV2SigningKey(): ByteArray = SharedEditionLicenseKeys.assembleUnifiedV2SigningKey()
}

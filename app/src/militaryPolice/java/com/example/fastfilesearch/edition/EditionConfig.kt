package com.example.fastfilesearch.edition

object EditionConfig : AppEditionSpec {
    override val editionId: String = "militaryPolice"
    override val appName: String = "الشرطة العسكرية م.ع.4"
    override val exportFilePrefix: String = "الشرطة_العسكرية_م.ع.4"
    override val qrFilePrefix: String = "mp_safesearch"
    override val colorPaletteOverride: EditionColorPaletteOverride = EditionColorPaletteOverride(
        lightControlActiveBackground = 0xFFB01C24,
        lightControlActiveContent = 0xFFFFFFFF,
        darkControlActiveBackground = 0xFFD62832,
        darkControlActiveContent = 0xFFFFFFFF,
        lightHighlightBg = 0xFFFFF3C4,
        lightHighlightFg = 0xFF3B2B00,
        darkHighlightBg = 0xFF4A3A0E,
        darkHighlightFg = 0xFFFFD54F,
        permissionGranted = 0xFF008040
    )
}

package com.example.fastfilesearch.licenseadmin.edition

object EditionConfig : AdminEditionSpec {
    override val editionId: String = "militaryPolice"
    override val appName: String = "الشرطة العسكرية - ترخيص"
    override val targetAppName: String = "الشرطة العسكرية م.ع.4"
    override val colorPaletteOverride: AdminEditionColorPaletteOverride = AdminEditionColorPaletteOverride(
        lightControlActiveBackground = 0xFFB01C24,
        lightControlActiveContent = 0xFFFFFFFF,
        darkControlActiveBackground = 0xFFD62832,
        darkControlActiveContent = 0xFFFFFFFF,
        statusSuccess = 0xFF008040
    )
}

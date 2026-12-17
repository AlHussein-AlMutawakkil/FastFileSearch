package com.example.fastfilesearch.edition

object EditionConfig : AppEditionSpec {
    override val editionId: String = "standard"
    override val appName: String = "بحث آمن"
    override val exportFilePrefix: String = "بحث_آمن"
    override val qrFilePrefix: String = "safesearch"
    override val colorPaletteOverride: EditionColorPaletteOverride? = null
}

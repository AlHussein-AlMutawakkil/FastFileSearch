package com.example.fastfilesearch.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.example.fastfilesearch.desktop.edition.ActiveDesktopEdition
import com.example.fastfilesearch.desktop.edition.DesktopEdition
import com.example.fastfilesearch.desktop.edition.DesktopEditionConfig
import com.example.fastfilesearch.desktop.edition.loadDesktopBrandBitmap
import com.example.fastfilesearch.desktop.ui.DesktopDesignTokens
import com.example.fastfilesearch.desktop.ui.ProvideDesktopTheme
import com.example.fastfilesearch.desktop.licensing.DesktopLicenseManager
import com.example.fastfilesearch.desktop.licensing.LicenseStatus
import com.example.fastfilesearch.desktop.licensing.V2LicenseCodec
import com.example.fastfilesearch.desktop.licensing.WindowsDeviceInfo
import com.example.fastfilesearch.desktop.storage.DesktopAppStorage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopEditionIsolationTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private fun sampleDeviceInfo(): WindowsDeviceInfo {
        val hash6 = byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x9A.toByte(), 0xBC.toByte())
        return WindowsDeviceInfo(
            digestPrefix6 = hash6,
            clientDeviceId = "WIN-123456789abc",
            manufacturer = "Dell Inc.",
            model = "Dell Latitude 5430",
            osVersionNumber = 11,
            osDisplayName = "Windows 11",
            abiCode = V2LicenseCodec.ABI_X64,
            abiDisplay = "x86_64"
        )
    }

    @Test
    fun testStandardAndMilitaryPoliceSpecsAreDistinctAndIconsExist() {
        val std = DesktopEdition.STANDARD
        val mp = DesktopEdition.MILITARY_POLICE

        assertEquals("standard", std.editionId)
        assertEquals("بحث آمن", std.appName)
        assertEquals("بحث آمن", std.sidebarTitle)
        assertNull(std.sidebarSubtitle)
        assertEquals("SafeSearch", std.storageFolderName)
        assertEquals("SafeSearch", std.packageName)
        assertEquals("8f4b2a9d-3e1c-4c7f-9b2a-5d6e7f8a9b0c", std.upgradeUuid)
        assertNull(std.brandLogoResource)

        assertEquals("militaryPolice", mp.editionId)
        assertEquals("الشرطة العسكرية م.ع.4", mp.appName)
        assertEquals("الشرطة العسكرية", mp.sidebarTitle)
        assertEquals("المنطقة العسكرية الرابعة", mp.sidebarSubtitle)
        assertEquals("8.0.0", DesktopDesignTokens.DESKTOP_APP_VERSION)
        assertEquals("FastFileSearch_MP_v1", mp.storageFolderName)
        assertEquals("MilitaryPoliceSearch", mp.packageName)
        assertEquals("brand_mp.png", mp.brandLogoResource)
        assertNotEquals(std.upgradeUuid, mp.upgradeUuid)
        assertNotEquals(std.storageFolderName, mp.storageFolderName)
        assertNotEquals(std.packageName, mp.packageName)
        assertNotEquals(std.dpapiEntropy, mp.dpapiEntropy)
        assertNotEquals(std.windowIconResource, mp.windowIconResource)

        // Verify storage paths resolve to isolated directories without side effects
        val stdDir = DesktopAppStorage.resolveAppDataDir(std.storageFolderName)
        val mpDir = DesktopAppStorage.resolveAppDataDir(mp.storageFolderName)
        assertNotEquals(stdDir.absolutePath, mpDir.absolutePath)
        assertEquals(std.storageFolderName, stdDir.name)
        assertEquals(mp.storageFolderName, mpDir.name)

        // Verify active edition matches generated Gradle edition constant and loads icons cleanly
        assertEquals(ActiveDesktopEdition.ID, DesktopEditionConfig.current.editionId)
        assertEquals(DesktopEditionConfig.current.storageFolderName, DesktopAppStorage.appFolderName)
        assertNotNull(
            Thread.currentThread().contextClassLoader.getResourceAsStream(DesktopEditionConfig.current.windowIconResource)
        )
        if (DesktopEditionConfig.current == DesktopEdition.MILITARY_POLICE) {
            assertNotNull(loadDesktopBrandBitmap(DesktopEditionConfig.current.brandLogoResource))
        }
    }

    @Test
    fun testUnifiedV2LicensingWorksAcrossStandardAndMilitaryPoliceEditions() {
        val stdKey = DesktopEdition.STANDARD.assembleV2SigningKey()
        val mpKey = DesktopEdition.MILITARY_POLICE.assembleV2SigningKey()
        assertArrayEquals(stdKey, mpKey)

        val baseDir = tempFolder.newFolder("edition_unified_licensing")
        val nowMs = 1_795_651_200_000L
        val deviceInfo = sampleDeviceInfo()
        val manager = DesktopLicenseManager(
            baseDir = baseDir,
            deviceInfoProvider = { deviceInfo },
            nowWallMillisProvider = { nowMs }
        )

        val nonce = manager.getOrCreateInstallNonce()
        val expiryDays = V2LicenseCodec.calculateExpiryDaysSince2025(30L, nowMs / 1000L)

        val code = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 0,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = deviceInfo.digestPrefix6,
            installNonce = nonce,
            signingKeyOverride = stdKey
        )

        assertNotNull(
            V2LicenseCodec.decodeAndVerifyShortLicenseCode(
                code, V2LicenseCodec.FP_TYPE_WIN, deviceInfo.digestPrefix6, nonce, mpKey
            )
        )
        assertEquals(LicenseStatus.ACTIVE, manager.activateLicense(code).status)
    }

    @Test
    fun testEditionColorPalettesPreserveStandardAndApplyProposalOneForMilitaryPolice() {
        val stdOverride = DesktopEdition.STANDARD.colorPaletteOverride
        assertNull(stdOverride)

        val mpOverride = DesktopEdition.MILITARY_POLICE.colorPaletteOverride
        assertNotNull(mpOverride)
        assertNull(mpOverride!!.lightScreenBackground)
        assertNull(mpOverride.lightDivider)
        assertNull(mpOverride.darkScreenBackground)
        assertNull(mpOverride.darkDivider)
        assertEquals(0xFFB01C24L, mpOverride.lightControlActiveBackground)
        assertEquals(0xFFFFFFFFL, mpOverride.lightControlActiveContent)
        assertEquals(0xFFD62832L, mpOverride.darkControlActiveBackground)
        assertEquals(0xFFFFFFFFL, mpOverride.darkControlActiveContent)
        assertEquals(0xFFFFF3C4L, mpOverride.lightHighlightBg)
        assertEquals(0xFF3B2B00L, mpOverride.lightHighlightFg)
        assertEquals(0xFF4A3A0EL, mpOverride.darkHighlightBg)
        assertEquals(0xFFFFD54FL, mpOverride.darkHighlightFg)
        assertEquals(0xFF008040L, mpOverride.statusSuccess)

        val light = DesktopDesignTokens.LightColors
        val dark = DesktopDesignTokens.DarkColors
        assertEquals(Color(0xFFF5F6F8), light.screenBackground)
        assertEquals(Color(0xFFE5E6EB), light.divider)
        assertEquals(Color(0xFF0E0F12), dark.screenBackground)
        assertEquals(Color(0xFF2A2C33), dark.divider)

        if (DesktopEditionConfig.current == DesktopEdition.MILITARY_POLICE) {
            assertEquals(Color(0xFFB01C24), light.controlActiveBackground)
            assertEquals(Color(0xFFFFFFFF), light.controlActiveContent)
            assertEquals(Color(0xFFD62832), dark.controlActiveBackground)
            assertEquals(Color(0xFFFFFFFF), dark.controlActiveContent)
            assertEquals(Color(0xFFFFF3C4), light.highlightBg)
            assertEquals(Color(0xFF3B2B00), light.highlightFg)
            assertEquals(Color(0xFF4A3A0E), dark.highlightBg)
            assertEquals(Color(0xFFFFD54F), dark.highlightFg)
            assertEquals(Color(0xFF008040), light.statusSuccess)
            assertEquals(Color(0xFF008040), dark.statusSuccess)
        } else {
            assertEquals(Color(0xFF1C1C1E), light.controlActiveBackground)
            assertEquals(Color(0xFFFFFFFF), light.controlActiveContent)
            assertEquals(Color(0xFFF4F5F7), dark.controlActiveBackground)
            assertEquals(Color(0xFF141416), dark.controlActiveContent)
            assertEquals(Color(0xFFFFECB3), light.highlightBg)
            assertEquals(Color(0xFF332600), light.highlightFg)
            assertEquals(Color(0xFF3D351A), dark.highlightBg)
            assertEquals(Color(0xFFFFE082), dark.highlightFg)
            assertEquals(Color(0xFF1E7E34), light.statusSuccess)
            assertEquals(Color(0xFF1E7E34), dark.statusSuccess)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun testDesktopSidebarHeaderFitsTitleAndSubtitleWithoutOverflowOrTruncation() {
        var titleLayout: TextLayoutResult? = null
        var subtitleLayout: TextLayoutResult? = null

        ImageComposeScene(
            width = 300,
            height = 100,
            density = Density(1f),
            layoutDirection = LayoutDirection.Rtl
        ) {
            ProvideDesktopTheme(isDark = false) {
                Box(modifier = Modifier.width(expandedSidebarWidth() - 24.dp)) {
                    DesktopSidebarHeader(
                        isNavExpanded = true,
                        onToggleNav = {},
                        onTitleLayout = { titleLayout = it },
                        onSubtitleLayout = { subtitleLayout = it }
                    )
                }
            }
        }.use { scene ->
            scene.render(100_000_000L)
        }

        assertNotNull(titleLayout)
        assertEquals(1, titleLayout!!.lineCount)
        assertFalse("Sidebar title overflowed or clipped!", titleLayout!!.hasVisualOverflow)

        if (DesktopEditionConfig.current == DesktopEdition.MILITARY_POLICE) {
            assertNotNull(subtitleLayout)
            assertEquals(1, subtitleLayout!!.lineCount)
            assertFalse("Sidebar subtitle overflowed or clipped!", subtitleLayout!!.hasVisualOverflow)
        }
    }
}

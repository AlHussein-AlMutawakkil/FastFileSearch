package com.example.fastfilesearch.desktop

import com.example.fastfilesearch.desktop.licensing.DesktopLicenseManager
import com.example.fastfilesearch.desktop.licensing.DesktopQrCodeHelper
import com.example.fastfilesearch.desktop.licensing.LicenseStatus
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.io.File
import javax.imageio.ImageIO
import com.example.fastfilesearch.desktop.licensing.ManufacturerDictionary
import com.example.fastfilesearch.desktop.licensing.V2LicenseCodec
import com.example.fastfilesearch.desktop.licensing.WindowsDeviceIdProvider
import com.example.fastfilesearch.desktop.licensing.WindowsDeviceInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopLicensingAndActivationTest {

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
    fun testManufacturerDictionaryIncludesMajorPcVendors() {
        assertTrue(ManufacturerDictionary.size() >= 60)
        assertEquals(19, ManufacturerDictionary.findId("DELL INC."))
        assertEquals(20, ManufacturerDictionary.findId("HP"))
        assertEquals(18, ManufacturerDictionary.findId("Lenovo"))
        assertEquals(21, ManufacturerDictionary.findId("ASUS"))
        assertEquals(22, ManufacturerDictionary.findId("Acer"))
    }

    @Test
    fun testWindowsVersionDetectionAndFingerprintHashing() {
        assertEquals(11, WindowsDeviceIdProvider.resolveWindowsMajorNumber("Microsoft Windows 11 Pro", "22631", "Windows 11", "10.0"))
        assertEquals(10, WindowsDeviceIdProvider.resolveWindowsMajorNumber("Microsoft Windows 10 Pro", "19045", "Windows 10", "10.0"))
        val p1 = WindowsDeviceIdProvider.formatWindowsFingerprintPrefix6("UUID-1|GUID-1")
        val p2 = WindowsDeviceIdProvider.formatWindowsFingerprintPrefix6("UUID-1|GUID-1")
        assertEquals(6, p1.size)
        assertArrayEquals(p1, p2)
    }

    @Test
    fun testFullWindowsR2GenerationAnd16CharLicenseRoundtrip() {
        val baseDir = tempFolder.newFolder("license_roundtrip")
        var currentNowMs = 1_795_651_200_000L // 2026-11-26 approx
        val deviceInfo = sampleDeviceInfo()
        val manager = DesktopLicenseManager(
            baseDir = baseDir,
            deviceInfoProvider = { deviceInfo },
            nowWallMillisProvider = { currentNowMs }
        )

        assertEquals(LicenseStatus.NOT_ACTIVATED, manager.checkCurrentLicense().status)

        val r2 = manager.buildR2ActivationRequest()
        assertTrue(r2.startsWith("R2"))
        assertTrue(r2.length in 22..32)

        val decodedR2 = V2LicenseCodec.decodeR2Request(r2)
        assertNotNull(decodedR2)
        decodedR2!!
        assertEquals(V2LicenseCodec.PLATFORM_WINDOWS, decodedR2.platform)
        assertEquals(V2LicenseCodec.FP_TYPE_WIN, decodedR2.fpType)
        assertEquals(V2LicenseCodec.ABI_X64, decodedR2.abiCode)
        assertEquals("Dell", decodedR2.manufacturer)
        assertEquals("LATITUDE 5", decodedR2.model)
        assertEquals("Windows 11", decodedR2.osVersion)
        assertEquals("x86_64", decodedR2.abi)
        assertEquals("WIN-123456789abc", decodedR2.clientDeviceId)
        assertEquals(manager.getInstallationId(), decodedR2.installationId)
        assertEquals(manager.getOrCreateInstallNonce(), decodedR2.installNonce)

        val expiryDays = V2LicenseCodec.calculateExpiryDaysSince2025(
            durationDays = 90L,
            nowSeconds = currentNowMs / 1000L
        )
        val shortCode = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_QUARTERLY,
            maxFolders = 3,
            allowExcel = true,
            allowAppLock = false,
            allowAccess = true,
            fpType = decodedR2.fpType,
            deviceHash6 = decodedR2.deviceHash6,
            installNonce = decodedR2.installNonce
        )
        assertEquals(19, shortCode.length)

        val activationResult = manager.activateLicense(shortCode)
        assertEquals(LicenseStatus.ACTIVE, activationResult.status)
        val payload = activationResult.payload!!
        assertEquals(3, payload.maxWorkspaces)
        assertTrue(payload.allowExcelExport)
        assertFalse(payload.allowAppLock)
        assertTrue(payload.allowAccess)
        assertEquals("quarterly", payload.planType)

        assertTrue(manager.canAddWorkspace(0))
        assertTrue(manager.canAddWorkspace(2))
        assertFalse(manager.canAddWorkspace(3))

        // Clock rollback tampering check
        currentNowMs -= 2 * 60 * 60 * 1000L
        assertEquals(LicenseStatus.CLOCK_TAMPERED, manager.checkCurrentLicense().status)

        // Restore clock and test expiry
        currentNowMs += 2 * 60 * 60 * 1000L
        assertEquals(LicenseStatus.ACTIVE, manager.checkCurrentLicense().status)

        currentNowMs = (payload.exp + 120L) * 1000L
        assertEquals(LicenseStatus.EXPIRED, manager.checkCurrentLicense().status)
    }

    @Test
    fun testRejectsAndroidOnlyWrongDeviceWrongNonceAndTamperedCode() {
        val baseDir = tempFolder.newFolder("license_rejections")
        val nowMs = 1_795_651_200_000L
        val deviceInfo = sampleDeviceInfo()
        val manager = DesktopLicenseManager(
            baseDir = baseDir,
            deviceInfoProvider = { deviceInfo },
            nowWallMillisProvider = { nowMs }
        )

        val nonce = manager.getOrCreateInstallNonce()
        val expiryDays = V2LicenseCodec.calculateExpiryDaysSince2025(30L, nowMs / 1000L)

        // 1. Android-only license must be rejected on Windows
        val androidOnly = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_ANDROID,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 2,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = deviceInfo.digestPrefix6,
            installNonce = nonce
        )
        assertEquals(LicenseStatus.INVALID, manager.activateLicense(androidOnly).status)

        // 2. Both-platforms license must be accepted on Windows
        val bothPlatforms = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_BOTH,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 2,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = deviceInfo.digestPrefix6,
            installNonce = nonce
        )
        assertEquals(LicenseStatus.ACTIVE, manager.activateLicense(bothPlatforms).status)

        // 3. Different device hash must be rejected
        val otherDeviceHash = byteArrayOf(1, 2, 3, 4, 5, 6)
        val wrongDevice = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 2,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = otherDeviceHash,
            installNonce = nonce
        )
        assertEquals(LicenseStatus.INVALID, manager.activateLicense(wrongDevice).status)

        // 4. Wrong install_nonce must be rejected
        val wrongNonce = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 2,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = deviceInfo.digestPrefix6,
            installNonce = (nonce + 1) and 0xFFFF
        )
        assertEquals(LicenseStatus.INVALID, manager.activateLicense(wrongNonce).status)

        // 5. Tampered character must be rejected
        val chars = bothPlatforms.toCharArray()
        chars[0] = if (chars[0] == '2') '3' else '2'
        assertEquals(LicenseStatus.INVALID, manager.activateLicense(String(chars)).status)
    }

    @Test
    fun testDesktopQrGenerateSaveAndActivateRoundtrip() {
        val baseDir = tempFolder.newFolder("license_qr_roundtrip")
        val nowMs = 1_795_651_200_000L
        val deviceInfo = sampleDeviceInfo()
        val manager = DesktopLicenseManager(
            baseDir = baseDir,
            deviceInfoProvider = { deviceInfo },
            nowWallMillisProvider = { nowMs }
        )

        val r2 = manager.buildR2ActivationRequest()
        val r2Png = File(baseDir, "r2_qr.png")
        assertTrue(DesktopQrCodeHelper.saveQrPng(r2, r2Png).isSuccess)
        assertTrue(r2Png.exists() && r2Png.length() > 100L)

        fun decodePngFile(file: File): String {
            val img = ImageIO.read(file)
            val pixels = IntArray(img.width * img.height)
            img.getRGB(0, 0, img.width, img.height, pixels, 0, img.width)
            val source = RGBLuminanceSource(img.width, img.height, pixels)
            val hints = mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
            )
            val reader = MultiFormatReader()
            for (bitmap in listOf(
                BinaryBitmap(HybridBinarizer(source)),
                BinaryBitmap(GlobalHistogramBinarizer(source))
            )) {
                try {
                    return reader.decode(bitmap, hints).text
                } catch (_: Exception) {
                    reader.reset()
                }
            }
            return reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        }

        val decodedR2Text = decodePngFile(r2Png)
        assertEquals(r2, decodedR2Text)

        val decodedR2 = V2LicenseCodec.decodeR2Request(decodedR2Text)!!
        val expiryDays = V2LicenseCodec.calculateExpiryDaysSince2025(30L, nowMs / 1000L)
        val licenseCode = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 5,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = decodedR2.fpType,
            deviceHash6 = decodedR2.deviceHash6,
            installNonce = decodedR2.installNonce
        )

        val licensePng = File(baseDir, "license_qr.png")
        assertTrue(DesktopQrCodeHelper.saveQrPng(licenseCode, licensePng).isSuccess)
        val decodedCode = decodePngFile(licensePng)
        assertEquals(licenseCode, decodedCode)

        val res = manager.activateLicense(decodedCode)
        assertEquals(LicenseStatus.ACTIVE, res.status)
        assertEquals(5, res.payload?.maxWorkspaces)
    }

    @Test
    fun testDesktopSeparateDatabasePermissionsAndLegacyV2Compatibility() {
        val deviceInfo = sampleDeviceInfo()
        val nowMs = 1_795_651_200_000L
        val expiryDays = V2LicenseCodec.calculateExpiryDaysSince2025(30L, nowMs / 1000L)

        // Legacy V2 code (version 2) must keep DB export & import allowed
        val baseDirLegacy = tempFolder.newFolder("db_perm_legacy")
        val legacyMgr = DesktopLicenseManager(baseDirLegacy, deviceInfoProvider = { deviceInfo }, nowWallMillisProvider = { nowMs })
        val legacyNonce = legacyMgr.getOrCreateInstallNonce()
        val legacyPayload4 = V2LicenseCodec.packLegacyV2Payload4Bytes(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 2,
            allowExcel = false,
            allowAppLock = true,
            allowAccess = true,
            reservedBit = false
        )
        val legacySig6 = V2LicenseCodec.computeHmacTruncated6(legacyPayload4, V2LicenseCodec.FP_TYPE_WIN, deviceInfo.digestPrefix6, legacyNonce)
        val legacyCombined = ByteArray(10).also {
            System.arraycopy(legacyPayload4, 0, it, 0, 4)
            System.arraycopy(legacySig6, 0, it, 4, 6)
        }
        val legacyCode = V2LicenseCodec.formatGroupedCode16(V2LicenseCodec.encodeBase32Unambiguous(legacyCombined))
        assertEquals(LicenseStatus.ACTIVE, legacyMgr.activateLicense(legacyCode).status)
        assertFalse(legacyMgr.canExportExcel())
        assertTrue(legacyMgr.canExportDatabase())
        assertTrue(legacyMgr.canImportDatabase())

        // New V3 code can restrict DB export & import independently from each other and Excel
        val baseDirV3 = tempFolder.newFolder("db_perm_v3")
        val v3Mgr = DesktopLicenseManager(baseDirV3, deviceInfoProvider = { deviceInfo }, nowWallMillisProvider = { nowMs })
        val v3Nonce = v3Mgr.getOrCreateInstallNonce()
        val v3Code = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_WINDOWS,
            expiryDaysSince2025 = expiryDays,
            planTypeCode = V2LicenseCodec.PLAN_MONTHLY,
            maxFolders = 2,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = deviceInfo.digestPrefix6,
            installNonce = v3Nonce,
            allowDbExport = true,
            allowDbImport = false
        )
        assertEquals(LicenseStatus.ACTIVE, v3Mgr.activateLicense(v3Code).status)
        assertTrue(v3Mgr.canExportExcel())
        assertTrue(v3Mgr.canExportDatabase())
        assertFalse(v3Mgr.canImportDatabase())
    }
}

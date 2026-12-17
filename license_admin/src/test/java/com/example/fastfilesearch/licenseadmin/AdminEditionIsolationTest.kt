package com.example.fastfilesearch.licenseadmin

import com.example.fastfilesearch.licenseadmin.edition.EditionConfig
import com.example.fastfilesearch.licenseadmin.edition.SharedAdminLicenseKeys
import com.example.fastfilesearch.licenseadmin.engine.AdminLicenseGenerator
import com.example.fastfilesearch.licenseadmin.engine.V2LicenseCodec
import com.example.fastfilesearch.licenseadmin.security.KeyStorageManager
import com.example.fastfilesearch.licenseadmin.ui.theme.AdminDesignTokens
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

class AdminEditionIsolationTest {

    private fun resolveToolFile(fileName: String): File {
        val possiblePaths = listOf(
            File("license_tools/$fileName"),
            File("../license_tools/$fileName"),
            File("../../license_tools/$fileName")
        )
        return possiblePaths.firstOrNull { it.exists() }
            ?: throw IllegalStateException("$fileName not found in license_tools/")
    }

    @Test
    fun testActiveAdminFlavorIdentityMatchesSpecification() {
        when (EditionConfig.editionId) {
            "standard" -> {
                assertEquals("com.example.fastfilesearch.licenseadmin", BuildConfig.APPLICATION_ID)
                assertEquals("بحث آمن - تفعيل", EditionConfig.appName)
                assertEquals("بحث آمن", EditionConfig.targetAppName)
                assertEquals(Color(0xFF1C1C1E), AdminDesignTokens.LightColors.controlActiveBackground)
                assertEquals(Color(0xFFFFFFFF), AdminDesignTokens.DarkColors.controlActiveBackground)
            }
            "militaryPolice" -> {
                assertEquals("com.alhussein.licenseadmin.mp.v1", BuildConfig.APPLICATION_ID)
                assertEquals("الشرطة العسكرية - ترخيص", EditionConfig.appName)
                assertEquals("الشرطة العسكرية م.ع.4", EditionConfig.targetAppName)
                assertEquals(Color(0xFFF5F6F8), AdminDesignTokens.LightColors.screenBackground)
                assertEquals(Color(0xFFEFEFF2), AdminDesignTokens.LightColors.divider)
                assertEquals(Color(0xFF000000), AdminDesignTokens.DarkColors.screenBackground)
                assertEquals(Color(0xFF262629), AdminDesignTokens.DarkColors.divider)
                assertEquals(Color(0xFFB01C24), AdminDesignTokens.LightColors.controlActiveBackground)
                assertEquals(Color(0xFFD62832), AdminDesignTokens.DarkColors.controlActiveBackground)
                assertEquals(Color(0xFF008040), AdminDesignTokens.LightColors.statusSuccess)
            }
            else -> throw AssertionError("Unexpected editionId: ${EditionConfig.editionId}")
        }
    }

    @Test
    fun testUnifiedPublicAndPrivateKeysAcrossBothAdminFlavors() {
        val officialPriv = KeyStorageManager.parsePrivateKeyFromPem(
            resolveToolFile("private_key.pem").readText(StandardCharsets.UTF_8)
        )
        assertEquals(
            SharedAdminLicenseKeys.UNIFIED_ECDSA_PUBLIC_KEY_BASE64,
            EditionConfig.embeddedPublicKeyBase64
        )
        assertEquals(true, KeyStorageManager.verifyKeyMatch(officialPriv, EditionConfig.embeddedPublicKeyBase64))

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val randomPriv = kpg.generateKeyPair().private
        assertFalse(KeyStorageManager.verifyKeyMatch(randomPriv, EditionConfig.embeddedPublicKeyBase64))
    }

    @Test
    fun testGeneratedV2CodeVerifiesWithUnifiedKeyAcrossEditions() {
        val unifiedKey = SharedAdminLicenseKeys.assembleUnifiedV2SigningKey()
        assertArrayEquals(unifiedKey, EditionConfig.assembleV2SigningKey())

        val hash6 = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50, 0x60)
        val nonce = 0x4321
        val code = AdminLicenseGenerator.generateV2License(
            fpType = V2LicenseCodec.FP_TYPE_WIN,
            deviceHash6 = hash6,
            installNonce = nonce,
            durationDays = 0L,
            platform = V2LicenseCodec.PLATFORM_WINDOWS
        ).getOrThrow()

        assertNotNull(
            V2LicenseCodec.decodeAndVerifyShortLicenseCode(
                rawCode = code,
                expectedFpType = V2LicenseCodec.FP_TYPE_WIN,
                expectedDeviceHash6 = hash6,
                expectedInstallNonce = nonce,
                signingKeyOverride = unifiedKey
            )
        )
        assertEquals("7.0.0", BuildConfig.VERSION_NAME)
        assertEquals(700, BuildConfig.VERSION_CODE)
    }
}

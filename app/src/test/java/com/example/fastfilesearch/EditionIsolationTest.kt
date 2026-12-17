package com.example.fastfilesearch

import com.example.fastfilesearch.edition.EditionConfig
import com.example.fastfilesearch.edition.SharedEditionLicenseKeys
import com.example.fastfilesearch.licensing.LicenseStatus
import com.example.fastfilesearch.licensing.LicenseVerifier
import com.example.fastfilesearch.licensing.V2LicenseCodec
import com.example.fastfilesearch.ui.designsystem.AppDesignTokens
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64

class EditionIsolationTest {

    private fun resolveToolFile(fileName: String): File {
        val f1 = File("license_tools/$fileName")
        if (f1.exists()) return f1
        val f2 = File("../license_tools/$fileName")
        if (f2.exists()) return f2
        throw IllegalStateException("$fileName not found in license_tools/ or ../license_tools/")
    }

    private fun loadPrivateKey(fileName: String): PrivateKey {
        val pem = String(Files.readAllBytes(resolveToolFile(fileName).toPath()), StandardCharsets.UTF_8)
        val clean = pem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s+".toRegex(), "")
        val spec = PKCS8EncodedKeySpec(Base64.getDecoder().decode(clean))
        return KeyFactory.getInstance("EC").generatePrivate(spec)
    }

    private fun signV1Code(privateKey: PrivateKey, installationId: String): String {
        val iat = Instant.now().epochSecond
        val json = """{"v":1,"id":"$installationId","iat":$iat,"exp":0,"mw":0,"ex":1,"lk":1,"bg":1}"""
        val payloadBytes = json.toByteArray(StandardCharsets.UTF_8)
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(payloadBytes)
        val sigBytes = signer.sign()
        val enc = Base64.getUrlEncoder().withoutPadding()
        return "BA1.${enc.encodeToString(payloadBytes)}.${enc.encodeToString(sigBytes)}"
    }

    @Test
    fun testActiveFlavorIdentityMatchesSpecification() {
        when (EditionConfig.editionId) {
            "standard" -> {
                assertEquals("com.example.fastfilesearch", BuildConfig.APPLICATION_ID)
                assertEquals("بحث آمن", EditionConfig.appName)
                assertEquals("بحث_آمن", EditionConfig.exportFilePrefix)
                assertEquals(Color(0xFF1C1C1E), AppDesignTokens.LightColors.controlActiveBackground)
                assertEquals(Color(0xFFFFFFFF), AppDesignTokens.DarkColors.controlActiveBackground)
            }
            "militaryPolice" -> {
                assertEquals("com.alhussein.fastfilesearch.mp.v1", BuildConfig.APPLICATION_ID)
                assertEquals("الشرطة العسكرية م.ع.4", EditionConfig.appName)
                assertEquals("الشرطة_العسكرية_م.ع.4", EditionConfig.exportFilePrefix)
                assertEquals(Color(0xFFF5F6F8), AppDesignTokens.LightColors.screenBackground)
                assertEquals(Color(0xFFEFEFF2), AppDesignTokens.LightColors.divider)
                assertEquals(Color(0xFF000000), AppDesignTokens.DarkColors.screenBackground)
                assertEquals(Color(0xFF262629), AppDesignTokens.DarkColors.divider)
                assertEquals(Color(0xFFB01C24), AppDesignTokens.LightColors.controlActiveBackground)
                assertEquals(Color(0xFFD62832), AppDesignTokens.DarkColors.controlActiveBackground)
                assertEquals(Color(0xFFFFF3C4), AppDesignTokens.LightColors.highlightBg)
                assertEquals(Color(0xFF008040), AppDesignTokens.LightColors.permissionGranted)
            }
            else -> throw AssertionError("Unexpected editionId: ${EditionConfig.editionId}")
        }
    }

    @Test
    fun testV2LicenseUsesUnifiedKeysAcrossEditionsAndRejectsInvalidKeys() {
        val hash6 = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66)
        val nonce = 0x2468
        val activeKey = EditionConfig.assembleV2SigningKey()
        val unifiedKey = SharedEditionLicenseKeys.assembleUnifiedV2SigningKey()
        assertArrayEquals(unifiedKey, activeKey)

        val validCode = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_ANDROID,
            expiryDaysSince2025 = 0,
            planTypeCode = V2LicenseCodec.PLAN_LIFETIME,
            maxFolders = 0,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WV,
            deviceHash6 = hash6,
            installNonce = nonce,
            signingKeyOverride = unifiedKey
        )

        val validResult = LicenseVerifier.verify(
            rawCode = validCode,
            expectedInstallationId = V2LicenseCodec.deriveInstallationId(V2LicenseCodec.FP_TYPE_WV, hash6, nonce),
            deviceFpType = V2LicenseCodec.FP_TYPE_WV,
            deviceHash6 = hash6,
            installNonce = nonce
        )
        assertEquals(LicenseStatus.ACTIVE, validResult.status)

        val wrongKey = unifiedKey.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val invalidCode = V2LicenseCodec.generateShortLicenseCode(
            platform = V2LicenseCodec.PLATFORM_ANDROID,
            expiryDaysSince2025 = 0,
            planTypeCode = V2LicenseCodec.PLAN_LIFETIME,
            maxFolders = 0,
            allowExcel = true,
            allowAppLock = true,
            allowAccess = true,
            fpType = V2LicenseCodec.FP_TYPE_WV,
            deviceHash6 = hash6,
            installNonce = nonce,
            signingKeyOverride = wrongKey
        )

        val rejectedResult = LicenseVerifier.verify(
            rawCode = invalidCode,
            expectedInstallationId = V2LicenseCodec.deriveInstallationId(V2LicenseCodec.FP_TYPE_WV, hash6, nonce),
            deviceFpType = V2LicenseCodec.FP_TYPE_WV,
            deviceHash6 = hash6,
            installNonce = nonce
        )
        assertEquals(LicenseStatus.INVALID, rejectedResult.status)
    }

    @Test
    fun testV1EcdsaLicenseUsesUnifiedOfficialKeyAcrossEditions() {
        val officialKey = loadPrivateKey("private_key.pem")
        val installId = "BA-EDTN-2345-6789"
        val officialCode = signV1Code(officialKey, installId)

        assertEquals(
            SharedEditionLicenseKeys.UNIFIED_ECDSA_PUBLIC_KEY_BASE64,
            EditionConfig.licensePublicKeyBase64
        )
        assertEquals(LicenseStatus.ACTIVE, LicenseVerifier.verify(officialCode, installId).status)

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val untrustedCode = signV1Code(kpg.generateKeyPair().private, installId)
        assertEquals(LicenseStatus.INVALID, LicenseVerifier.verify(untrustedCode, installId).status)
        assertTrue(EditionConfig.licensePublicKeyBase64.isNotBlank())
        assertEquals("8.0.0", BuildConfig.VERSION_NAME)
        assertEquals(800, BuildConfig.VERSION_CODE)
    }
}

package cz.fotometr.app.domain.billing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class PurchaseSignatureVerifierTest {

    private fun generateRsaKeyPair() = KeyPairGenerator.getInstance("RSA").apply {
        initialize(2048)
    }.generateKeyPair()

    private fun sign(data: String, privateKey: java.security.PrivateKey): String {
        val sig = Signature.getInstance("SHA1withRSA")
        sig.initSign(privateKey)
        sig.update(data.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(sig.sign())
    }

    @Test
    fun validRsaSignedReceiptPassesVerification() {
        val keyPair = generateRsaKeyPair()
        val publicKeyB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val receiptJson = """
            {
              "orderId": "GPA.1234-5678-9012-34567",
              "packageName": "cz.fotometr.app",
              "productId": "fotometr_pro_unlock",
              "purchaseTime": 1733490000000,
              "purchaseState": 0,
              "purchaseToken": "opaque-token"
            }
        """.trimIndent()
        val signature = sign(receiptJson, keyPair.private)

        assertTrue(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = publicKeyB64,
                signedData = receiptJson,
                signature = signature,
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK,
                allowBlankKeyInDebug = false
            )
        )
    }

    @Test
    fun tamperedJsonOrWrongKeyFailsVerification() {
        val keyPair = generateRsaKeyPair()
        val otherKeyPair = generateRsaKeyPair()
        val publicKeyB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val receiptJson = """{"packageName":"cz.fotometr.app","productId":"fotometr_pro_unlock","purchaseState":0}"""
        val validSig = sign(receiptJson, keyPair.private)
        val wrongKeySig = sign(receiptJson, otherKeyPair.private)

        // Tampered payload
        assertFalse(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = publicKeyB64,
                signedData = receiptJson.replace("0", "0 "),
                signature = validSig,
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK
            )
        )

        // Signed by attacker's key (e.g. Lucky Patcher)
        assertFalse(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = publicKeyB64,
                signedData = receiptJson,
                signature = wrongKeySig,
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK
            )
        )
    }

    @Test
    fun wrongPackageOrPendingStateFailsEvenWithValidSignature() {
        val keyPair = generateRsaKeyPair()
        val publicKeyB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        val wrongPkgJson = """{"packageName":"com.other.app","productId":"fotometr_pro_unlock","purchaseState":0}"""
        assertFalse(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = publicKeyB64,
                signedData = wrongPkgJson,
                signature = sign(wrongPkgJson, keyPair.private),
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK
            )
        )

        val pendingJson = """{"packageName":"cz.fotometr.app","productId":"fotometr_pro_unlock","purchaseState":1}"""
        assertFalse(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = publicKeyB64,
                signedData = pendingJson,
                signature = sign(pendingJson, keyPair.private),
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK
            )
        )
    }

    @Test
    fun blankPublicKeyFailsClosedInReleaseAndAllowsOnlyInDebug() {
        val receiptJson = """{"packageName":"cz.fotometr.app","productId":"fotometr_pro_unlock","purchaseState":0}"""

        assertFalse(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = "",
                signedData = receiptJson,
                signature = "",
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK,
                allowBlankKeyInDebug = false
            )
        )

        assertTrue(
            PurchaseSignatureVerifier.verifyPurchase(
                base64PublicKey = "",
                signedData = receiptJson,
                signature = "",
                expectedPackageName = "cz.fotometr.app",
                expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK,
                allowBlankKeyInDebug = true
            )
        )
    }
}

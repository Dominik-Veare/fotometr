package cz.fotometr.app.domain.billing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Verifies Google Play Billing purchase receipts locally using the app's RSA public key
 * from Google Play Console (SHA1withRSA) plus payload validation (packageName, productId,
 * purchaseState == 0). Blocks tampered/spoofed local billing responses (e.g. Lucky Patcher).
 */
object PurchaseSignatureVerifier {

    private const val KEY_FACTORY_ALGORITHM = "RSA"
    private const val SIGNATURE_ALGORITHM = "SHA1withRSA"
    private const val PLAY_STATE_PURCHASED = 0

    private val json = Json { ignoreUnknownKeys = true }

    fun verifyPurchase(
        base64PublicKey: String,
        signedData: String,
        signature: String,
        expectedPackageName: String,
        expectedProductId: String,
        allowBlankKeyInDebug: Boolean = false
    ): Boolean {
        if (signedData.isBlank()) return false

        // Always validate the receipt JSON payload matches this app and product.
        if (!verifyPayload(signedData, expectedPackageName, expectedProductId)) {
            return false
        }

        val cleanKey = base64PublicKey.replace("\\s".toRegex(), "")
        if (cleanKey.isBlank()) {
            // Fail-closed in release builds; optionally allow in debug before Play Console key is set.
            return allowBlankKeyInDebug
        }

        if (signature.isBlank()) return false

        return runCatching {
            val decodedKey = Base64.getDecoder().decode(cleanKey)
            val keyFactory = KeyFactory.getInstance(KEY_FACTORY_ALGORITHM)
            val publicKey = keyFactory.generatePublic(X509EncodedKeySpec(decodedKey))

            val decodedSignature = Base64.getDecoder().decode(signature.replace("\\s".toRegex(), ""))
            val sig = Signature.getInstance(SIGNATURE_ALGORITHM)
            sig.initVerify(publicKey)
            sig.update(signedData.toByteArray(Charsets.UTF_8))
            sig.verify(decodedSignature)
        }.getOrDefault(false)
    }

    private fun verifyPayload(
        signedData: String,
        expectedPackageName: String,
        expectedProductId: String
    ): Boolean = runCatching {
        val obj = json.parseToJsonElement(signedData).jsonObject
        val pkg = obj["packageName"]?.jsonPrimitive?.content ?: return false
        val productId = obj["productId"]?.jsonPrimitive?.content ?: return false
        val purchaseState = obj["purchaseState"]?.jsonPrimitive?.intOrNull ?: PLAY_STATE_PURCHASED
        pkg == expectedPackageName &&
            productId == expectedProductId &&
            purchaseState == PLAY_STATE_PURCHASED
    }.getOrDefault(false)
}

package cz.fotometr.app.data.billing

import android.content.Context
import cz.fotometr.app.BuildConfig
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.billing.FreeTierPolicy
import cz.fotometr.app.domain.billing.PurchaseSignatureVerifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local entitlement & free-export counter store.
 * - Free export counter is mirrored in SQLite and private SharedPreferences (max of both wins).
 * - Offline Pro cache stores the raw Play signed receipt (`originalJson` + `signature`) and
 *   re-verifies the RSA signature on every read, so flipping a plain boolean cannot unlock Pro.
 */
class EntitlementStore(
    context: Context,
    private val database: FotometrDatabase
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _freeExportsUsed = MutableStateFlow(readFreeExportsUsed())
    val freeExportsUsed: StateFlow<Int> = _freeExportsUsed.asStateFlow()

    @Synchronized
    private fun readFreeExportsUsed(): Int {
        val fromDb = database.getFreeExportsUsed()
        val fromPrefs = prefs.getInt(KEY_FREE_EXPORTS_USED, 0).coerceAtLeast(0)
        return maxOf(fromDb, fromPrefs)
    }

    @Synchronized
    fun recordFreeExport() {
        val next = readFreeExportsUsed() + 1
        database.setFreeExportsUsed(next)
        prefs.edit().putInt(KEY_FREE_EXPORTS_USED, next).apply()
        _freeExportsUsed.value = next
    }

    @Synchronized
    fun saveVerifiedReceipt(originalJson: String, signature: String) {
        prefs.edit()
            .putString(KEY_RECEIPT_JSON, originalJson)
            .putString(KEY_RECEIPT_SIG, signature)
            .apply()
    }

    @Synchronized
    fun clearCachedReceipt() {
        prefs.edit()
            .remove(KEY_RECEIPT_JSON)
            .remove(KEY_RECEIPT_SIG)
            .apply()
    }

    @Synchronized
    fun hasValidCachedProReceipt(): Boolean {
        val receiptJson = prefs.getString(KEY_RECEIPT_JSON, null) ?: return false
        val receiptSig = prefs.getString(KEY_RECEIPT_SIG, null) ?: return false
        return PurchaseSignatureVerifier.verifyPurchase(
            base64PublicKey = BuildConfig.PLAY_BILLING_PUBLIC_KEY,
            signedData = receiptJson,
            signature = receiptSig,
            expectedPackageName = appContext.packageName,
            expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK,
            allowBlankKeyInDebug = BuildConfig.DEBUG
        )
    }

    companion object {
        private const val PREFS_NAME = "fotometr_entitlement"
        private const val KEY_FREE_EXPORTS_USED = "free_exports_used"
        private const val KEY_RECEIPT_JSON = "receipt_json"
        private const val KEY_RECEIPT_SIG = "receipt_sig"
    }
}

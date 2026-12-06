package cz.fotometr.app.data.billing

import android.content.Context
import cz.fotometr.app.BuildConfig
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.billing.FreeTierPolicy
import cz.fotometr.app.domain.billing.PurchaseSignatureVerifier
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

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

    @OptIn(ExperimentalCoroutinesApi::class)
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) +
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "Entitlement storage failed", e) }
    )

    // Start from SharedPreferences (cheap) and merge in the SQLite mirror off the main thread,
    // so app start never waits on the database.
    private val _freeExportsUsed = MutableStateFlow(
        prefs.getInt(KEY_FREE_EXPORTS_USED, 0).coerceAtLeast(0)
    )
    val freeExportsUsed: StateFlow<Int> = _freeExportsUsed.asStateFlow()

    init {
        ioScope.launch {
            val fromDb = database.getFreeExportsUsed()
            _freeExportsUsed.update { maxOf(it, fromDb) }
        }
    }

    /** Safe to call from any thread. */
    fun recordFreeExport() {
        val next = _freeExportsUsed.updateAndGet { it + 1 }
        prefs.edit().putInt(KEY_FREE_EXPORTS_USED, next).apply()
        ioScope.launch {
            database.setFreeExportsUsed(maxOf(next, database.getFreeExportsUsed()))
        }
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
        private const val TAG = "EntitlementStore"
        private const val PREFS_NAME = "fotometr_entitlement"
        private const val KEY_FREE_EXPORTS_USED = "free_exports_used"
        private const val KEY_RECEIPT_JSON = "receipt_json"
        private const val KEY_RECEIPT_SIG = "receipt_sig"
    }
}

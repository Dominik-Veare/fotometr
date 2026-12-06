package cz.fotometr.app.data.billing

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import cz.fotometr.app.BuildConfig
import cz.fotometr.app.domain.billing.FreeTierPolicy
import cz.fotometr.app.domain.billing.PurchaseSignatureVerifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.min

data class BillingUiState(
    val isPro: Boolean = false,
    val formattedPrice: String? = null,
    val isConnecting: Boolean = true,
    val isPurchaseInProgress: Boolean = false,
    val isStoreAvailable: Boolean = true,
    val statusMessage: String? = null
)

/**
 * Manages the one-time non-consumable Play Billing unlock (`fotometr_pro_unlock`):
 * - Connects to Google Play Billing and fetches localized price.
 * - Verifies every purchase with local RSA signature validation + payload check.
 * - Acknowledges purchases immediately so Google Play does not auto-refund after 3 days.
 * - Supports automatic & manual purchase restoration across reinstalls/new devices.
 */
class BillingManager(
    context: Context,
    private val entitlementStore: EntitlementStore
) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var reconnectDelayMs = 1_500L
    private var isDestroyed = false

    @Volatile
    private var proProductDetails: ProductDetails? = null

    private val _state = MutableStateFlow(
        BillingUiState(
            isPro = entitlementStore.hasValidCachedProReceipt()
        )
    )
    val state: StateFlow<BillingUiState> = _state.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    fun startConnection() {
        if (isDestroyed || billingClient.isReady) return
        _state.update { it.copy(isConnecting = true) }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (isDestroyed) return
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    reconnectDelayMs = 1_500L
                    _state.update { it.copy(isConnecting = false, isStoreAvailable = true) }
                    queryProductDetails()
                    queryExistingPurchases(userInitiated = false)
                } else {
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            isStoreAvailable = false
                        )
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                if (isDestroyed) return
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        mainHandler.postDelayed({
            if (!isDestroyed && !billingClient.isReady) {
                startConnection()
            }
        }, reconnectDelayMs)
        reconnectDelayMs = min(reconnectDelayMs * 2L, 30_000L)
    }

    fun queryProductDetails() {
        if (!billingClient.isReady) return
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = queryProductDetailsResult.productDetailsList.firstOrNull {
                    it.productId == FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK
                }
                proProductDetails = details
                val price = details?.oneTimePurchaseOfferDetails?.formattedPrice
                _state.update { it.copy(formattedPrice = price) }
            }
        }
    }

    fun restorePurchases() {
        clearStatusMessage()
        if (!billingClient.isReady) {
            _state.update {
                it.copy(statusMessage = "Google Play není momentálně dostupný. Zkontroluj připojení a zkus to znovu.")
            }
            startConnection()
            return
        }
        queryExistingPurchases(userInitiated = true)
    }

    private fun queryExistingPurchases(userInitiated: Boolean) {
        if (!billingClient.isReady) return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                if (userInitiated) {
                    _state.update {
                        it.copy(statusMessage = "Nepodařilo se ověřit nákupy v Google Play.")
                    }
                }
                return@queryPurchasesAsync
            }

            val proPurchase = purchases.firstOrNull { purchase ->
                purchase.products.contains(FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK)
            }

            if (proPurchase != null) {
                handlePurchase(proPurchase, userInitiated)
            } else {
                // Play Store authoritatively reports no active purchase (e.g. refunded).
                entitlementStore.clearCachedReceipt()
                _state.update {
                    it.copy(
                        isPro = false,
                        isPurchaseInProgress = false,
                        statusMessage = if (userInitiated) {
                            "Pro tento Google účet nebyl nalezen žádný dřívější nákup."
                        } else {
                            it.statusMessage
                        }
                    )
                }
            }
        }
    }

    fun launchPurchaseFlow(activity: Activity) {
        clearStatusMessage()
        if (!billingClient.isReady) {
            _state.update {
                it.copy(statusMessage = "Google Play není připojen. Zkontroluj připojení k internetu a zkus to znovu.")
            }
            startConnection()
            return
        }

        val details = proProductDetails
        if (details == null) {
            queryProductDetails()
            _state.update {
                it.copy(statusMessage = "Načítám cenu z Google Play, zkus klepnout ještě jednou za okamžik.")
            }
            return
        }

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        _state.update { it.copy(isPurchaseInProgress = true) }
        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.update {
                it.copy(
                    isPurchaseInProgress = false,
                    statusMessage = "Nepodařilo se otevřít platbu Google Play (${result.responseCode})."
                )
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val proPurchase = purchases?.firstOrNull {
                    it.products.contains(FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK)
                }
                if (proPurchase != null) {
                    handlePurchase(proPurchase, userInitiated = true)
                } else {
                    _state.update { it.copy(isPurchaseInProgress = false) }
                }
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _state.update { it.copy(isPurchaseInProgress = false) }
            }

            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                queryExistingPurchases(userInitiated = true)
            }

            else -> {
                _state.update {
                    it.copy(
                        isPurchaseInProgress = false,
                        statusMessage = "Platba nebyla dokončena (kód ${billingResult.responseCode})."
                    )
                }
            }
        }
    }

    private fun handlePurchase(purchase: Purchase, userInitiated: Boolean) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> {
                val verified = PurchaseSignatureVerifier.verifyPurchase(
                    base64PublicKey = BuildConfig.PLAY_BILLING_PUBLIC_KEY,
                    signedData = purchase.originalJson,
                    signature = purchase.signature,
                    expectedPackageName = appContext.packageName,
                    expectedProductId = FreeTierPolicy.PRODUCT_ID_PRO_UNLOCK,
                    allowBlankKeyInDebug = BuildConfig.DEBUG
                )

                if (!verified) {
                    entitlementStore.clearCachedReceipt()
                    _state.update {
                        it.copy(
                            isPro = false,
                            isPurchaseInProgress = false,
                            statusMessage = "Nepodařilo se ověřit podpis nákupu z Google Play."
                        )
                    }
                    return
                }

                entitlementStore.saveVerifiedReceipt(purchase.originalJson, purchase.signature)
                _state.update {
                    it.copy(
                        isPro = true,
                        isPurchaseInProgress = false,
                        statusMessage = if (userInitiated) "Plná verze Fotometru je odemčená natrvalo!" else null
                    )
                }

                if (!purchase.isAcknowledged) {
                    val ackParams = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(purchase.purchaseToken)
                        .build()
                    billingClient.acknowledgePurchase(ackParams) { /* handled asynchronously */ }
                }
            }

            Purchase.PurchaseState.PENDING -> {
                _state.update {
                    it.copy(
                        isPurchaseInProgress = false,
                        statusMessage = "Platba čeká na dokončení v Google Play. Jakmile proběhne, plná verze se automaticky odemkne."
                    )
                }
            }

            else -> {
                _state.update { it.copy(isPurchaseInProgress = false) }
            }
        }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun destroy() {
        isDestroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        if (billingClient.isReady) {
            billingClient.endConnection()
        }
    }
}

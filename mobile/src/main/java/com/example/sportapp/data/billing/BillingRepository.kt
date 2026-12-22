package com.example.sportapp.data.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.config.StaticFeatureFlagProvider
import com.example.sportapp.presentation.settings.IconManager
import com.example.sportapp.presentation.settings.MobileSettingsManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BillingRepository internal constructor(
    private val context: Context,
    private val settingsManager: MobileSettingsManager,
    private val iconManager: IconManager,
    autoConnect: Boolean,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val featureFlagProvider: FeatureFlagProvider = StaticFeatureFlagProvider()
) : PurchasesUpdatedListener, BillingClientStateListener {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        settingsManager: MobileSettingsManager,
        iconManager: IconManager,
        featureFlagProvider: FeatureFlagProvider
    ) : this(
        context = context,
        settingsManager = settingsManager,
        iconManager = iconManager,
        autoConnect = true,
        ioDispatcher = Dispatchers.IO,
        featureFlagProvider = featureFlagProvider
    )

    private val repositoryScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val stateLock = Any()

    private var activeInappTiers: Set<Int> = emptySet()
    private var activeSubsTiers: Set<Int> = emptySet()
    private var inappLoaded: Boolean = false
    private var subsLoaded: Boolean = false
    private var isTestUnlocked: Boolean = false

    private val billingClient: BillingClient by lazy {
        BillingClient.newBuilder(context)
            .setListener(this)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
    }

    private val _isBillingReady = MutableStateFlow(false)
    val isBillingReady: StateFlow<Boolean> = _isBillingReady.asStateFlow()

    private val _purchasedTiers = MutableStateFlow<Set<Int>>(emptySet())
    val purchasedTiers: StateFlow<Set<Int>> = _purchasedTiers.asStateFlow()

    private val _productDetails = MutableStateFlow<Map<String, ProductDetails>>(emptyMap())
    val productDetails: StateFlow<Map<String, ProductDetails>> = _productDetails.asStateFlow()

    companion object {
        val ALL_TIERS: Set<Int> = (1..6).toSet()
        val SUBS_IDS = (1..6).map { "tier${it}_monthly" }
        val INAPP_IDS = (1..6).map { "tier${it}_lifetime" }
        val ALL_IDS = SUBS_IDS + INAPP_IDS

        internal fun extractTierFromProductId(productId: String): Int? {
            val tier = productId.filter { it.isDigit() }.toIntOrNull()
            return tier?.takeIf { it in ALL_TIERS }
        }
    }

    private val isTestUnlockAllowed: Boolean
        get() = featureFlagProvider.isSupportBillingEnabled && featureFlagProvider.isBillingTestUnlockEnabled

    init {
        repositoryScope.launch {
            if (!featureFlagProvider.isSupportBillingEnabled) {
                iconManager.setActiveTier(0)
                if (settingsManager.settingsFlow.first().activeIconTier != 0) {
                    settingsManager.updateActiveIconTier(0)
                }
                return@launch
            }
            val persistedTestUnlock = settingsManager.settingsFlow.first().testBillingUnlocked
            if (persistedTestUnlock && isTestUnlockAllowed) {
                synchronized(stateLock) {
                    isTestUnlocked = true
                    _purchasedTiers.value = ALL_TIERS
                }
            }
        }
        if (autoConnect && featureFlagProvider.isSupportBillingEnabled) {
            startConnection()
        }
    }

    fun startConnection() {
        if (!featureFlagProvider.isSupportBillingEnabled) return
        billingClient.startConnection(this)
    }

    override fun onBillingSetupFinished(billingResult: BillingResult) {
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            _isBillingReady.value = true
            queryProductDetails()
            queryPurchases()
        }
    }

    override fun onBillingServiceDisconnected() {
        _isBillingReady.value = false
    }

    private fun queryProductDetails() {
        val productList = ALL_IDS.map { productId ->
            val productType = if (productId.contains("monthly")) {
                BillingClient.ProductType.SUBS
            } else {
                BillingClient.ProductType.INAPP
            }
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(productType)
                .build()
        }

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, detailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                _productDetails.value = detailsResult.productDetailsList.associateBy { it.productId }
            }
        }
    }

    fun queryPurchases() {
        if (!billingClient.isReady) return

        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                handleQueriedPurchases(BillingClient.ProductType.INAPP, purchases)
            }
        }

        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        ) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                handleQueriedPurchases(BillingClient.ProductType.SUBS, purchases)
            }
        }
    }

    private fun handleQueriedPurchases(productType: String, purchases: List<Purchase>) {
        val activeProductIds = mutableListOf<String>()
        purchases.forEach { purchase ->
            if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                if (!purchase.isAcknowledged) {
                    acknowledgePurchase(purchase)
                }
                activeProductIds.addAll(purchase.products)
            }
        }
        onProductTypePurchasesLoaded(productType, activeProductIds)
    }

    internal fun onProductTypePurchasesLoaded(productType: String, purchasedProductIds: List<String>) {
        val tiers = purchasedProductIds.mapNotNull(::extractTierFromProductId).toSet()
        var shouldVerifyIcon = false
        val effectiveTiers: Set<Int>

        synchronized(stateLock) {
            when (productType) {
                BillingClient.ProductType.INAPP -> {
                    activeInappTiers = tiers
                    inappLoaded = true
                }
                BillingClient.ProductType.SUBS -> {
                    activeSubsTiers = tiers
                    subsLoaded = true
                }
            }
            val testUnlockedActive = isTestUnlocked && isTestUnlockAllowed
            effectiveTiers = if (testUnlockedActive) ALL_TIERS else (activeInappTiers + activeSubsTiers)
            _purchasedTiers.value = effectiveTiers
            shouldVerifyIcon = inappLoaded && subsLoaded && !testUnlockedActive
        }

        if (shouldVerifyIcon) {
            enforceEntitledActiveIcon(effectiveTiers)
        }
    }

    private fun enforceEntitledActiveIcon(entitledTiers: Set<Int>) {
        repositoryScope.launch {
            val state = settingsManager.settingsFlow.first()
            if (state.testBillingUnlocked && isTestUnlockAllowed) {
                synchronized(stateLock) {
                    isTestUnlocked = true
                    _purchasedTiers.value = ALL_TIERS
                }
                return@launch
            }
            val currentIconTier = state.activeIconTier
            if (currentIconTier > 0 && currentIconTier !in entitledTiers) {
                settingsManager.updateActiveIconTier(0)
                iconManager.setActiveTier(0)
            }
        }
    }

    private fun acknowledgePurchase(purchase: Purchase) {
        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient.acknowledgePurchase(params) { result ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                queryPurchases()
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: List<Purchase>?) {
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            val newInapp = mutableSetOf<Int>()
            val newSubs = mutableSetOf<Int>()
            purchases.forEach { purchase ->
                if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                    if (!purchase.isAcknowledged) {
                        acknowledgePurchase(purchase)
                    }
                    purchase.products.forEach { productId ->
                        val tier = extractTierFromProductId(productId) ?: return@forEach
                        if (productId in SUBS_IDS) {
                            newSubs.add(tier)
                        } else {
                            newInapp.add(tier)
                        }
                    }
                }
            }
            synchronized(stateLock) {
                activeInappTiers = activeInappTiers + newInapp
                activeSubsTiers = activeSubsTiers + newSubs
                _purchasedTiers.value = if (isTestUnlocked) ALL_TIERS else (activeInappTiers + activeSubsTiers)
            }
        }
    }

    fun purchaseProduct(activity: Activity, productId: String) {
        val details = _productDetails.value[productId] ?: return

        val productDetailsParamsList = listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .apply {
                    if (details.productType == BillingClient.ProductType.SUBS) {
                        details.subscriptionOfferDetails?.firstOrNull()?.offerToken?.let {
                            setOfferToken(it)
                        }
                    }
                }
                .build()
        )

        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(productDetailsParamsList)
            .build()

        billingClient.launchBillingFlow(activity, billingFlowParams)
    }

    fun debugUnlockAllTiers() {
        if (!isTestUnlockAllowed) return
        synchronized(stateLock) {
            isTestUnlocked = true
            _purchasedTiers.value = ALL_TIERS
        }
        repositoryScope.launch {
            settingsManager.updateTestBillingUnlocked(true)
        }
    }
}

package com.example.ads

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class AdLoadState {
    IDLE,
    LOADING,
    LOADED,
    FAILED,
    OFFLINE,
    NO_CONSENT
}

interface NetworkStatusChecker {
    fun isOnline(context: Context): Boolean
}

class AndroidNetworkStatusChecker : NetworkStatusChecker {
    override fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }
}

interface LoadedInterstitialHandle {
    fun show(
        activity: Activity,
        onDismissed: () -> Unit,
        onFailedToShow: (String) -> Unit
    )
}

interface AdsSdkGateway {
    fun initialize(context: Context, onComplete: () -> Unit)
    fun loadInterstitial(
        context: Context,
        adUnitId: String,
        nonPersonalizedOnly: Boolean,
        onLoaded: (LoadedInterstitialHandle) -> Unit,
        onFailed: (String) -> Unit
    )
}

object AdRequestFactory {
    fun build(nonPersonalizedOnly: Boolean): AdRequest {
        val builder = AdRequest.Builder()
        if (nonPersonalizedOnly) {
            val extras = Bundle().apply { putString("npa", "1") }
            builder.addNetworkExtrasBundle(AdMobAdapter::class.java, extras)
        }
        return builder.build()
    }
}

private class RealInterstitialHandle(
    private val ad: InterstitialAd
) : LoadedInterstitialHandle {
    override fun show(
        activity: Activity,
        onDismissed: () -> Unit,
        onFailedToShow: (String) -> Unit
    ) {
        val finished = AtomicBoolean(false)
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                if (finished.compareAndSet(false, true)) onDismissed()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                if (finished.compareAndSet(false, true)) onFailedToShow(adError.message)
            }
        }
        try {
            ad.show(activity)
        } catch (t: Throwable) {
            if (finished.compareAndSet(false, true)) {
                onFailedToShow(t.localizedMessage ?: "Failed to show interstitial")
            }
        }
    }
}

class GoogleMobileAdsGateway : AdsSdkGateway {
    override fun initialize(context: Context, onComplete: () -> Unit) {
        try {
            MobileAds.initialize(context) { onComplete() }
        } catch (t: Throwable) {
            Log.w(TAG, "MobileAds initialization skipped safely", t)
            onComplete()
        }
    }

    override fun loadInterstitial(
        context: Context,
        adUnitId: String,
        nonPersonalizedOnly: Boolean,
        onLoaded: (LoadedInterstitialHandle) -> Unit,
        onFailed: (String) -> Unit
    ) {
        val runLoad = {
            try {
                val request = AdRequestFactory.build(nonPersonalizedOnly)
                InterstitialAd.load(
                    context,
                    adUnitId,
                    request,
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            onLoaded(RealInterstitialHandle(ad))
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            onFailed(error.message)
                        }
                    }
                )
            } catch (t: Throwable) {
                onFailed(t.localizedMessage ?: "Interstitial load failed")
            }
        }
        val mainLooper = Looper.getMainLooper()
        if (mainLooper == null || Looper.myLooper() == mainLooper) {
            runLoad()
        } else {
            Handler(mainLooper).post(runLoad)
        }
    }

    companion object {
        private const val TAG = "AdMobManager"
    }
}

/**
 * Application-level AdMob manager keeping all ad state, UMP consent checks,
 * retry throttling, and post-match interstitial eligibility cleanly outside :combat-core.
 */
class AdMobManager(
    context: Context,
    val config: AdConfig = AdConfig.fromBuildConfig(),
    val consentManager: AdConsentManager = AdConsentManager(context.applicationContext),
    private val sdkGateway: AdsSdkGateway = GoogleMobileAdsGateway(),
    private val networkChecker: NetworkStatusChecker = AndroidNetworkStatusChecker(),
    private val eligibilityPolicy: InterstitialEligibilityPolicy = InterstitialEligibilityPolicy(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val minReloadCooldownMs: Long = 15_000L
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val initializing = AtomicBoolean(false)
    @Volatile
    private var sdkInitialized = false
    @Volatile
    private var loadedInterstitial: LoadedInterstitialHandle? = null
    @Volatile
    private var lastLoadFailureMs: Long = Long.MIN_VALUE / 2
    @Volatile
    private var isInActiveGameplay: Boolean = false

    private val _isSdkReady = MutableStateFlow(false)
    val isSdkReady: StateFlow<Boolean> = _isSdkReady.asStateFlow()

    private val _bannerState = MutableStateFlow(AdLoadState.IDLE)
    val bannerState: StateFlow<AdLoadState> = _bannerState.asStateFlow()

    private val _interstitialState = MutableStateFlow(AdLoadState.IDLE)
    val interstitialState: StateFlow<AdLoadState> = _interstitialState.asStateFlow()

    private val _lastInterstitialError = MutableStateFlow<String?>(null)
    val lastInterstitialError: StateFlow<String?> = _lastInterstitialError.asStateFlow()

    private val _lastEligibilityResult = MutableStateFlow<InterstitialEligibilityResult?>(null)
    val lastEligibilityResult: StateFlow<InterstitialEligibilityResult?> = _lastEligibilityResult.asStateFlow()

    val consentState: StateFlow<ConsentUiState> get() = consentManager.state

    fun setActiveGameplay(active: Boolean) {
        isInActiveGameplay = active
    }

    fun isOnline(): Boolean = networkChecker.isOnline(appContext)

    fun refreshConsentAndInitialize(activity: Activity) {
        consentManager.requestConsentInfoUpdate(activity) { consent ->
            if (consent.canRequestAds) {
                initializeSdkIfNeeded {
                    preloadInterstitial()
                }
            } else {
                _bannerState.value = AdLoadState.NO_CONSENT
                _interstitialState.value = AdLoadState.NO_CONSENT
            }
        }
    }

    fun showPrivacyOptions(activity: Activity, onComplete: (ConsentUiState) -> Unit = {}) {
        consentManager.showPrivacyOptionsForm(activity) { updated ->
            if (updated.canRequestAds) {
                initializeSdkIfNeeded {
                    preloadInterstitial()
                }
            } else {
                loadedInterstitial = null
                _bannerState.value = AdLoadState.NO_CONSENT
                _interstitialState.value = AdLoadState.NO_CONSENT
            }
            onComplete(updated)
        }
    }

    fun initializeSdkIfNeeded(onReady: () -> Unit = {}) {
        if (!consentManager.state.value.canRequestAds) {
            return
        }
        if (sdkInitialized) {
            onReady()
            return
        }
        if (!initializing.compareAndSet(false, true)) {
            return
        }
        scope.launch {
            sdkGateway.initialize(appContext) {
                sdkInitialized = true
                _isSdkReady.value = true
                initializing.set(false)
                onReady()
            }
        }
    }

    fun preloadInterstitial(force: Boolean = false) {
        val consent = consentManager.state.value
        if (!consent.canRequestAds) {
            _interstitialState.value = AdLoadState.NO_CONSENT
            return
        }
        if (!networkChecker.isOnline(appContext)) {
            _interstitialState.value = AdLoadState.OFFLINE
            return
        }
        if (!sdkInitialized) {
            initializeSdkIfNeeded { preloadInterstitial(force = force) }
            return
        }
        if (loadedInterstitial != null) {
            _interstitialState.value = AdLoadState.LOADED
            return
        }
        if (_interstitialState.value == AdLoadState.LOADING) {
            return
        }
        val now = clockMs()
        if (!force && now - lastLoadFailureMs < minReloadCooldownMs) {
            return
        }

        _interstitialState.value = AdLoadState.LOADING
        _lastInterstitialError.value = null
        sdkGateway.loadInterstitial(
            context = appContext,
            adUnitId = config.interstitialAdUnitId,
            nonPersonalizedOnly = consent.nonPersonalizedAdsOnly,
            onLoaded = { handle ->
                loadedInterstitial = handle
                _interstitialState.value = AdLoadState.LOADED
                _lastInterstitialError.value = null
            },
            onFailed = { message ->
                loadedInterstitial = null
                lastLoadFailureMs = clockMs()
                _interstitialState.value = AdLoadState.FAILED
                _lastInterstitialError.value = message
            }
        )
    }

    fun onBannerLoadStateChanged(state: AdLoadState) {
        _bannerState.value = state
    }

    /**
     * Attempts to show a post-match interstitial ONLY if the player is confirmed to have lost
     * a completed match outside active gameplay, hasn't already seen one for [outcome.matchId],
     * has valid consent, is online, and an interstitial is already preloaded.
     *
     * Never delays or blocks match completion: if ineligible or unavailable, [onComplete]
     * is called immediately and synchronously.
     */
    fun maybeShowLoserInterstitial(
        activity: Activity?,
        outcome: MatchAdOutcome,
        onComplete: (InterstitialEligibilityResult) -> Unit = {}
    ): InterstitialEligibilityResult {
        val effectiveOutcome = outcome.copy(
            isInActiveGameplay = outcome.isInActiveGameplay || isInActiveGameplay
        )
        val result = eligibilityPolicy.evaluate(
            outcome = effectiveOutcome,
            hasConsentToRequestAds = consentManager.state.value.canRequestAds,
            isNetworkAvailable = networkChecker.isOnline(appContext),
            isAdLoaded = loadedInterstitial != null && activity != null && !activity.isFinishing && !activity.isDestroyed
        )
        _lastEligibilityResult.value = result

        if (result != InterstitialEligibilityResult.ELIGIBLE || activity == null) {
            if (result == InterstitialEligibilityResult.SKIPPED_AD_UNAVAILABLE) {
                preloadInterstitial()
            }
            onComplete(result)
            return result
        }

        val adToShow = loadedInterstitial
        if (adToShow == null) {
            _lastEligibilityResult.value = InterstitialEligibilityResult.SKIPPED_AD_UNAVAILABLE
            onComplete(InterstitialEligibilityResult.SKIPPED_AD_UNAVAILABLE)
            return InterstitialEligibilityResult.SKIPPED_AD_UNAVAILABLE
        }

        // Consume reference and mark matchId BEFORE show() to eliminate double-show races.
        loadedInterstitial = null
        eligibilityPolicy.markMatchShown(effectiveOutcome.matchId)
        _interstitialState.value = AdLoadState.IDLE

        val completedOnce = AtomicBoolean(false)
        val finish: () -> Unit = {
            if (completedOnce.compareAndSet(false, true)) {
                preloadInterstitial()
                onComplete(InterstitialEligibilityResult.ELIGIBLE)
            }
        }

        adToShow.show(
            activity = activity,
            onDismissed = finish,
            onFailedToShow = { message ->
                _lastInterstitialError.value = message
                _interstitialState.value = AdLoadState.FAILED
                lastLoadFailureMs = clockMs()
                finish()
            }
        )
        return InterstitialEligibilityResult.ELIGIBLE
    }

    fun hasShownInterstitialForMatch(matchId: String): Boolean =
        eligibilityPolicy.hasShownMatch(matchId)

    companion object {
        @Volatile
        private var instance: AdMobManager? = null

        fun getInstance(context: Context): AdMobManager {
            return instance ?: synchronized(this) {
                instance ?: AdMobManager(context.applicationContext).also { instance = it }
            }
        }
    }
}

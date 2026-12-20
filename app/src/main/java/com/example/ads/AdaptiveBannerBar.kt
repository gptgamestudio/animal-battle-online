package com.example.ads

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.theme.ObsidianArena
import com.example.ui.theme.SteelBorder
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

/**
 * Pure helper determining whether the adaptive banner may render on the current screen.
 */
fun shouldShowAdaptiveBanner(
    inBattleRoute: Boolean,
    isSdkReady: Boolean,
    canRequestAds: Boolean,
    isOnline: Boolean,
    loadFailed: Boolean
): Boolean {
    if (inBattleRoute) return false
    if (!isSdkReady) return false
    if (!canRequestAds) return false
    if (!isOnline) return false
    if (loadFailed) return false
    return true
}

/**
 * Anchored adaptive banner placed strictly outside the active battle arena,
 * visually separated from navigation buttons with a hairline divider and subtle "Ad" label
 * to prevent accidental taps. Collapses cleanly to 0dp when offline, failed, or without consent.
 */
@Composable
fun AnchoredAdaptiveBannerBar(
    adMobManager: AdMobManager,
    inBattleRoute: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isSdkReady by adMobManager.isSdkReady.collectAsStateWithLifecycle()
    val consentState by adMobManager.consentState.collectAsStateWithLifecycle()
    var bannerFailed by remember(adMobManager.config.bannerAdUnitId, consentState.nonPersonalizedAdsOnly) {
        mutableStateOf(false)
    }
    var bannerLoaded by remember(adMobManager.config.bannerAdUnitId, consentState.nonPersonalizedAdsOnly) {
        mutableStateOf(false)
    }

    val isOnline = adMobManager.isOnline()
    val allowed = shouldShowAdaptiveBanner(
        inBattleRoute = inBattleRoute,
        isSdkReady = isSdkReady,
        canRequestAds = consentState.canRequestAds,
        isOnline = isOnline,
        loadFailed = bannerFailed
    )

    LaunchedEffect(allowed, inBattleRoute, consentState.canRequestAds, isOnline) {
        if (!allowed && !inBattleRoute) {
            if (!consentState.canRequestAds) {
                adMobManager.onBannerLoadStateChanged(AdLoadState.NO_CONSENT)
            } else if (!isOnline) {
                adMobManager.onBannerLoadStateChanged(AdLoadState.OFFLINE)
            }
        }
    }

    if (!allowed) {
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(ObsidianArena)
            .testTag("admob_banner_container")
    ) {
        val adWidthDp = maxWidth.value.toInt().coerceAtLeast(320)
        val bannerHeightDp = remember(context, adWidthDp) {
            computeAdaptiveBannerHeightDp(context, adWidthDp)
        }

        val adView = remember(
            context,
            adMobManager.config.bannerAdUnitId,
            adWidthDp,
            consentState.nonPersonalizedAdsOnly
        ) {
            createConfiguredAdView(
                context = context,
                adUnitId = adMobManager.config.bannerAdUnitId,
                adWidthDp = adWidthDp,
                nonPersonalizedOnly = consentState.nonPersonalizedAdsOnly,
                onLoaded = {
                    bannerLoaded = true
                    bannerFailed = false
                    adMobManager.onBannerLoadStateChanged(AdLoadState.LOADED)
                },
                onFailed = {
                    bannerLoaded = false
                    bannerFailed = true
                    adMobManager.onBannerLoadStateChanged(AdLoadState.FAILED)
                }
            )
        }

        DisposableEffect(lifecycleOwner, adView) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> runCatching { adView.resume() }
                    Lifecycle.Event.ON_PAUSE -> runCatching { adView.pause() }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                runCatching { adView.destroy() }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HorizontalDivider(thickness = 1.dp, color = SteelBorder.copy(alpha = 0.7f))
            // Visual buffer & clear "Ad" attribution to avoid accidental clicks near navigation controls.
            if (bannerLoaded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (adMobManager.config.isTestMode) {
                            "${stringResource(R.string.abo_ad_label)} • TEST"
                        } else {
                            stringResource(R.string.abo_ad_label)
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (bannerLoaded) bannerHeightDp.dp else 1.dp)
                    .padding(bottom = if (bannerLoaded) 2.dp else 0.dp)
                    .border(
                        width = if (bannerLoaded) 0.5.dp else 0.dp,
                        color = SteelBorder.copy(alpha = 0.35f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { adView },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun computeAdaptiveBannerHeightDp(context: Context, adWidthDp: Int): Int {
    return try {
        AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, adWidthDp).height.coerceAtLeast(50)
    } catch (_: Throwable) {
        50
    }
}

private fun createConfiguredAdView(
    context: Context,
    adUnitId: String,
    adWidthDp: Int,
    nonPersonalizedOnly: Boolean,
    onLoaded: () -> Unit,
    onFailed: () -> Unit
): AdView {
    return AdView(context).apply {
        this.adUnitId = adUnitId
        setAdSize(
            try {
                AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, adWidthDp)
            } catch (_: Throwable) {
                AdSize.BANNER
            }
        )
        adListener = object : AdListener() {
            override fun onAdLoaded() {
                onLoaded()
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                onFailed()
            }
        }
        try {
            loadAd(AdRequestFactory.build(nonPersonalizedOnly))
        } catch (_: Throwable) {
            onFailed()
        }
    }
}

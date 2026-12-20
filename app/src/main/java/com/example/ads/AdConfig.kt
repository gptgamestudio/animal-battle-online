package com.example.ads

import com.example.BuildConfig

/**
 * Centralized, configurable AdMob identifiers.
 *
 * The owner-authorized App ID is configured in AndroidManifest.xml.
 * Debug builds and automated tests strictly request Google's official test ad unit IDs;
 * release builds request the verified production ad unit IDs (overridable via Gradle properties/env).
 */
data class AdConfig(
    val publisherId: String = BuildConfig.ADMOB_PUBLISHER_ID,
    val appId: String = BuildConfig.ADMOB_APP_ID,
    val bannerAdUnitId: String = BuildConfig.ADMOB_BANNER_AD_UNIT_ID,
    val interstitialAdUnitId: String = BuildConfig.ADMOB_INTERSTITIAL_AD_UNIT_ID,
    val isTestMode: Boolean = BuildConfig.ADMOB_IS_TEST_MODE
) {
    companion object {
        const val VERIFIED_PUBLISHER_ID = "pub-9786472984542330"
        const val VERIFIED_APP_ID = "ca-app-pub-9786472984542330~9189990963"
        const val VERIFIED_BANNER_AD_UNIT_ID = "ca-app-pub-9786472984542330/3207549893"
        const val VERIFIED_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-9786472984542330/5474620589"

        const val OFFICIAL_TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"
        const val OFFICIAL_TEST_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/9214589741"
        const val OFFICIAL_TEST_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"

        fun fromBuildConfig(): AdConfig = AdConfig(
            publisherId = BuildConfig.ADMOB_PUBLISHER_ID,
            appId = BuildConfig.ADMOB_APP_ID,
            bannerAdUnitId = BuildConfig.ADMOB_BANNER_AD_UNIT_ID,
            interstitialAdUnitId = BuildConfig.ADMOB_INTERSTITIAL_AD_UNIT_ID,
            isTestMode = BuildConfig.ADMOB_IS_TEST_MODE
        )

        fun testDefault(): AdConfig = AdConfig(
            publisherId = VERIFIED_PUBLISHER_ID,
            appId = OFFICIAL_TEST_APP_ID,
            bannerAdUnitId = OFFICIAL_TEST_BANNER_AD_UNIT_ID,
            interstitialAdUnitId = OFFICIAL_TEST_INTERSTITIAL_AD_UNIT_ID,
            isTestMode = true
        )
    }
}

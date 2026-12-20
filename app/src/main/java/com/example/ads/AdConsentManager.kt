package com.example.ads

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConsentUiState(
    val canRequestAds: Boolean = false,
    val privacyOptionsRequired: Boolean = false,
    val nonPersonalizedAdsOnly: Boolean = false,
    val isUpdating: Boolean = false,
    val isInitialized: Boolean = false,
    val lastError: String? = null
)

data class ConsentSnapshot(
    val canRequestAds: Boolean,
    val privacyOptionsRequired: Boolean,
    val nonPersonalizedAdsOnly: Boolean,
    val errorMessage: String? = null
)

interface ConsentGateway {
    fun currentSnapshot(context: Context): ConsentSnapshot
    fun requestConsentInfoUpdate(
        activity: Activity,
        onComplete: (ConsentSnapshot) -> Unit
    )
    fun showPrivacyOptionsForm(
        activity: Activity,
        onComplete: (ConsentSnapshot) -> Unit
    )
}

/**
 * SharedPreferences-based helper evaluating IAB TCF v2 consent signals written by UMP.
 * If a TC string exists and advertising personalization purposes (3 & 4) are not explicitly
 * granted, requests fall back to non-personalized ads (npa=1).
 */
object TcfPrivacyEvaluator {
    const val KEY_TC_STRING = "IABTCF_TCString"
    const val KEY_PURPOSE_CONSENTS = "IABTCF_PurposeConsents"
    const val KEY_RESTRICTED_DATA_PROCESSING = "gad_rdp"

    fun shouldRequestNonPersonalizedAds(prefs: SharedPreferences): Boolean {
        val rdp = prefs.getInt(KEY_RESTRICTED_DATA_PROCESSING, 0)
        if (rdp == 1) return true

        val tcString = prefs.getString(KEY_TC_STRING, null)
        if (tcString.isNullOrBlank()) return false

        val purposeConsents = prefs.getString(KEY_PURPOSE_CONSENTS, null).orEmpty()
        // TCF Purpose 1 = storage/access, Purpose 3 = personalized ad profile, Purpose 4 = select personalized ads.
        if (purposeConsents.length < 4) return true
        return purposeConsents[0] != '1' || purposeConsents[2] != '1' || purposeConsents[3] != '1'
    }
}

class UmpConsentGateway : ConsentGateway {
    override fun currentSnapshot(context: Context): ConsentSnapshot {
        return try {
            val info = UserMessagingPlatform.getConsentInformation(context)
            val prefs = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
            ConsentSnapshot(
                canRequestAds = info.canRequestAds(),
                privacyOptionsRequired = info.privacyOptionsRequirementStatus ==
                    ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED,
                nonPersonalizedAdsOnly = TcfPrivacyEvaluator.shouldRequestNonPersonalizedAds(prefs)
            )
        } catch (t: Throwable) {
            ConsentSnapshot(
                canRequestAds = false,
                privacyOptionsRequired = false,
                nonPersonalizedAdsOnly = true,
                errorMessage = t.localizedMessage
            )
        }
    }

    override fun requestConsentInfoUpdate(
        activity: Activity,
        onComplete: (ConsentSnapshot) -> Unit
    ) {
        try {
            val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
            val params = ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent(false)
                .build()

            consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                        val base = currentSnapshot(activity)
                        onComplete(base.copy(errorMessage = formError?.message))
                    }
                },
                { requestError ->
                    // Respect any previously cached valid consent state on transient/offline failures
                    val base = currentSnapshot(activity)
                    onComplete(base.copy(errorMessage = requestError.message))
                }
            )
        } catch (t: Throwable) {
            val base = currentSnapshot(activity)
            onComplete(base.copy(errorMessage = t.localizedMessage))
        }
    }

    override fun showPrivacyOptionsForm(
        activity: Activity,
        onComplete: (ConsentSnapshot) -> Unit
    ) {
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
                val base = currentSnapshot(activity)
                onComplete(base.copy(errorMessage = formError?.message))
            }
        } catch (t: Throwable) {
            val base = currentSnapshot(activity)
            onComplete(base.copy(errorMessage = t.localizedMessage))
        }
    }
}

class AdConsentManager(
    private val context: Context,
    private val gateway: ConsentGateway = UmpConsentGateway()
) {
    private val _state = MutableStateFlow(ConsentUiState())
    val state: StateFlow<ConsentUiState> = _state.asStateFlow()

    fun refreshCachedState(): ConsentUiState {
        val snap = gateway.currentSnapshot(context)
        val updated = ConsentUiState(
            canRequestAds = snap.canRequestAds,
            privacyOptionsRequired = snap.privacyOptionsRequired,
            nonPersonalizedAdsOnly = snap.nonPersonalizedAdsOnly,
            isUpdating = false,
            isInitialized = true,
            lastError = snap.errorMessage
        )
        _state.value = updated
        return updated
    }

    fun requestConsentInfoUpdate(
        activity: Activity,
        onComplete: (ConsentUiState) -> Unit = {}
    ) {
        _state.value = _state.value.copy(isUpdating = true, lastError = null)
        gateway.requestConsentInfoUpdate(activity) { snap ->
            val updated = ConsentUiState(
                canRequestAds = snap.canRequestAds,
                privacyOptionsRequired = snap.privacyOptionsRequired,
                nonPersonalizedAdsOnly = snap.nonPersonalizedAdsOnly,
                isUpdating = false,
                isInitialized = true,
                lastError = snap.errorMessage
            )
            _state.value = updated
            onComplete(updated)
        }
    }

    fun showPrivacyOptionsForm(
        activity: Activity,
        onComplete: (ConsentUiState) -> Unit = {}
    ) {
        _state.value = _state.value.copy(isUpdating = true, lastError = null)
        gateway.showPrivacyOptionsForm(activity) { snap ->
            val updated = ConsentUiState(
                canRequestAds = snap.canRequestAds,
                privacyOptionsRequired = snap.privacyOptionsRequired,
                nonPersonalizedAdsOnly = snap.nonPersonalizedAdsOnly,
                isUpdating = false,
                isInitialized = true,
                lastError = snap.errorMessage
            )
            _state.value = updated
            onComplete(updated)
        }
    }
}

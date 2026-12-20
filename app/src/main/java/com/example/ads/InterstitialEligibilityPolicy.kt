package com.example.ads

import com.example.model.GameMode

/**
 * Outcome snapshot used to determine whether a post-match interstitial ad may be shown.
 *
 * Strictly kept in :app so :combat-core remains pure Kotlin with zero advertising dependencies.
 */
data class MatchAdOutcome(
    val matchId: String,
    val mode: GameMode,
    val isMatchCompleted: Boolean,
    val isWinner: Boolean,
    val isDrawOrDispute: Boolean,
    val isInActiveGameplay: Boolean
)

enum class InterstitialEligibilityResult {
    ELIGIBLE,
    SKIPPED_BLANK_MATCH_ID,
    SKIPPED_TRAINING_MODE,
    SKIPPED_NOT_COMPLETED,
    SKIPPED_ACTIVE_GAMEPLAY,
    SKIPPED_WINNER,
    SKIPPED_DRAW_OR_DISPUTE,
    SKIPPED_DUPLICATE_MATCH,
    SKIPPED_NO_CONSENT,
    SKIPPED_OFFLINE,
    SKIPPED_AD_UNAVAILABLE
}

/**
 * Enforces Animal Battle Online's interstitial policy:
 * - ONLY the confirmed losing player after a completed match may see an interstitial.
 * - Winners, draws, disputes, Training Mode, active gameplay, countdowns, and rounds are excluded.
 * - Each match ID may trigger at most one interstitial display attempt.
 * - Never blocks progression if consent is missing, device is offline, or ad is unavailable.
 */
class InterstitialEligibilityPolicy(
    private val maxTrackedMatchIds: Int = 200
) {
    private val shownMatchIds = LinkedHashSet<String>()

    @Synchronized
    fun evaluate(
        outcome: MatchAdOutcome,
        hasConsentToRequestAds: Boolean,
        isNetworkAvailable: Boolean,
        isAdLoaded: Boolean
    ): InterstitialEligibilityResult {
        if (outcome.matchId.isBlank()) return InterstitialEligibilityResult.SKIPPED_BLANK_MATCH_ID
        if (outcome.mode == GameMode.TRAINING) return InterstitialEligibilityResult.SKIPPED_TRAINING_MODE
        if (!outcome.isMatchCompleted) return InterstitialEligibilityResult.SKIPPED_NOT_COMPLETED
        if (outcome.isInActiveGameplay) return InterstitialEligibilityResult.SKIPPED_ACTIVE_GAMEPLAY
        if (outcome.isDrawOrDispute) return InterstitialEligibilityResult.SKIPPED_DRAW_OR_DISPUTE
        if (outcome.isWinner) return InterstitialEligibilityResult.SKIPPED_WINNER
        if (shownMatchIds.contains(outcome.matchId)) return InterstitialEligibilityResult.SKIPPED_DUPLICATE_MATCH
        if (!hasConsentToRequestAds) return InterstitialEligibilityResult.SKIPPED_NO_CONSENT
        if (!isNetworkAvailable) return InterstitialEligibilityResult.SKIPPED_OFFLINE
        if (!isAdLoaded) return InterstitialEligibilityResult.SKIPPED_AD_UNAVAILABLE
        return InterstitialEligibilityResult.ELIGIBLE
    }

    @Synchronized
    fun markMatchShown(matchId: String) {
        if (matchId.isBlank()) return
        if (shownMatchIds.size >= maxTrackedMatchIds) {
            val iterator = shownMatchIds.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        shownMatchIds.add(matchId)
    }

    @Synchronized
    fun hasShownMatch(matchId: String): Boolean = shownMatchIds.contains(matchId)

    @Synchronized
    fun clear() {
        shownMatchIds.clear()
    }
}

package com.example.data

import com.google.firebase.auth.FirebaseUser

/**
 * Identifies the single verified Google account authorized for app-level owner controls.
 *
 * NOTE: Client checks only control UI visibility. All actual authorization for writes
 * to `/appConfig/global` is enforced server-side in `firestore.rules` via verified email token.
 */
object OwnerAccess {
    const val OWNER_EMAIL: String = "gptgamestudioph@gmail.com"

    fun isAuthorizedOwner(email: String?, emailVerified: Boolean): Boolean {
        if (!emailVerified || email.isNullOrBlank()) return false
        return email.trim().equals(OWNER_EMAIL, ignoreCase = true)
    }

    fun isAuthorizedOwner(user: FirebaseUser?): Boolean {
        if (user == null) return false
        return isAuthorizedOwner(user.email, user.isEmailVerified)
    }
}

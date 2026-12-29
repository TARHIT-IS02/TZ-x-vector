package com.tzerone.tzphotoedit.expiry

/**
 * Validated Firestore field values from app_config/status.
 */
data class ExpirySnapshot(
    val enabled: Boolean,
    val minVersionCode: Long
)

/**
 * Pure result of evaluating remote expiry state.
 */
sealed class ExpiryDecision {
    data class Valid(val snapshot: ExpirySnapshot, val isExpired: Boolean) : ExpiryDecision()
    object Invalid : ExpiryDecision()
}

/**
 * Pure, side-effect-free decision logic for the remote App Expired kill switch.
 *
 * EXPIRED = (enabled == false) OR (appVersionCode < minVersionCode)
 * A result is valid only if the document exists and both fields have the exact required types:
 * - enabled: Boolean
 * - min_version_code: Long (Firestore 64-bit integer)
 */
object ExpiryEvaluator {

    fun parseAndEvaluate(
        documentExists: Boolean,
        rawEnabled: Any?,
        rawMinVersionCode: Any?,
        appVersionCode: Long = ExpiryConfig.APP_VERSION_CODE
    ): ExpiryDecision {
        if (!documentExists) return ExpiryDecision.Invalid
        val enabled = rawEnabled as? Boolean ?: return ExpiryDecision.Invalid
        val minVersionCode = rawMinVersionCode as? Long ?: return ExpiryDecision.Invalid
        val snapshot = ExpirySnapshot(enabled = enabled, minVersionCode = minVersionCode)
        return ExpiryDecision.Valid(
            snapshot = snapshot,
            isExpired = isExpired(snapshot, appVersionCode)
        )
    }

    fun isExpired(
        snapshot: ExpirySnapshot,
        appVersionCode: Long = ExpiryConfig.APP_VERSION_CODE
    ): Boolean {
        return (!snapshot.enabled) || (appVersionCode < snapshot.minVersionCode)
    }

    fun isExpired(
        enabled: Boolean,
        minVersionCode: Long,
        appVersionCode: Long = ExpiryConfig.APP_VERSION_CODE
    ): Boolean {
        return (!enabled) || (appVersionCode < minVersionCode)
    }
}

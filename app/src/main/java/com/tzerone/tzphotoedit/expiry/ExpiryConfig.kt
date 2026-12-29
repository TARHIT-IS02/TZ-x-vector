package com.tzerone.tzphotoedit.expiry

/**
 * Single place for remote app expiry configuration.
 *
 * Raise [APP_VERSION_CODE] in every new release independently of Gradle versionCode.
 */
object ExpiryConfig {
    const val APP_VERSION_CODE: Long = 1L
    const val DOWNLOAD_URL: String = "https://t.me/devtzerone"

    const val COLLECTION_APP_CONFIG: String = "app_config"
    const val DOCUMENT_STATUS: String = "status"
    const val FIELD_ENABLED: String = "enabled"
    const val FIELD_MIN_VERSION_CODE: String = "min_version_code"

    const val PREFS_NAME: String = "tz_expiry_prefs"
    const val KEY_SAVED_ENABLED: String = "saved_enabled"
    const val KEY_SAVED_MIN_VERSION_CODE: String = "saved_min_version_code"

    val RETRY_BACKOFF_MS: LongArray = longArrayOf(2_000L, 5_000L, 15_000L, 30_000L)
}

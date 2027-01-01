package com.gora.vpn.monetization

import com.example.BuildConfig

/**
 * Centralized build-time monetization & update configuration (FR-MON-09, §13.2.1).
 * Never hard-code checkout URLs, ad unit IDs, or public keys inside UI widgets.
 */
object AppConfig {
    val adsEnabled: Boolean get() = BuildConfig.ADS_ENABLED
    val bannerAdUnitId: String get() = BuildConfig.ADMOB_BANNER_UNIT_ID
    val checkoutUrl: String get() = BuildConfig.CHECKOUT_URL
    val priceLabel: String get() = BuildConfig.PRICE_LABEL
    val storeName: String get() = BuildConfig.STORE_NAME
    val licensePublicKeyBase64: String get() = BuildConfig.LICENSE_PUBLIC_KEY
    val licenseCheckUrl: String get() = BuildConfig.LICENSE_CHECK_URL
    val githubRepo: String get() = BuildConfig.GITHUB_REPO

    val isCheckoutConfigured: Boolean
        get() = checkoutUrl.startsWith("https://", ignoreCase = true)

    val isLicenseKeyConfigured: Boolean
        get() = licensePublicKeyBase64.isNotBlank()

    const val CLOUDFLARE_TERMS_URL = "https://www.cloudflare.com/application/terms/"
    const val CLOUDFLARE_PRIVACY_URL = "https://www.cloudflare.com/application/privacypolicy/"
    const val CLOUDFLARE_ZT_PRIVACY_URL = "https://www.cloudflare.com/privacypolicy/"
    const val GOOGLE_PRIVACY_URL = "https://policies.google.com/privacy"
    const val SOURCE_REPO_URL = "https://github.com/gora-vpn/gora-android"
}

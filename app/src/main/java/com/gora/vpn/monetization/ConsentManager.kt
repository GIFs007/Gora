package com.gora.vpn.monetization

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Google User Messaging Platform (UMP) consent gate (FR-MON-02, FR-MON-03, SEC-13).
 *
 * - Mobile Ads SDK is NEVER initialized during onboarding or before consent permits.
 * - Denial or unavailable Play services cleanly keeps `canRequestAds = false`.
 */
class ConsentManager(private val appContext: Context) {

    private val consentInformation: ConsentInformation? =
        runCatching { UserMessagingPlatform.getConsentInformation(appContext) }.getOrNull()

    private val adsSdkInitialized = AtomicBoolean(false)

    private val _canRequestAds = MutableStateFlow(false)
    val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    fun gatherConsentAndInitIfNeeded(activity: Activity, adsAllowedByApp: Boolean) {
        if (!AppConfig.adsEnabled || !adsAllowedByApp) {
            _canRequestAds.value = false
            return
        }
        val info = consentInformation ?: return

        val params = ConsentRequestParameters.Builder().build()
        runCatching {
            info.requestConsentInfoUpdate(
                activity,
                params,
                {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                        updateStatesAndInit(info)
                    }
                },
                {
                    // Consent info unavailable — fail closed (do not request ads if unknown)
                    updateStatesAndInit(info)
                }
            )
        }
    }

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit = {}) {
        runCatching {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) {
                consentInformation?.let { updateStatesAndInit(it) }
                onDismissed()
            }
        }.onFailure { onDismissed() }
    }

    private fun updateStatesAndInit(info: ConsentInformation) {
        val allowed = runCatching { info.canRequestAds() }.getOrDefault(false)
        _canRequestAds.value = allowed
        _privacyOptionsRequired.value = runCatching {
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        }.getOrDefault(false)

        if (allowed && AppConfig.adsEnabled && adsSdkInitialized.compareAndSet(false, true)) {
            runCatching { MobileAds.initialize(appContext) {} }
        }
    }
}

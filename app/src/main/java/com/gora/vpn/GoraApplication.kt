package com.gora.vpn

import android.app.Application
import com.gora.vpn.di.AppContainer

/**
 * Application entry point.
 * Per MY-APP-SPEC.md FR-MON-02/03, Mobile Ads SDK is NEVER initialized here —
 * initialization happens strictly inside ConsentManager after onboarding completes
 * and UMP consent permits.
 */
class GoraApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

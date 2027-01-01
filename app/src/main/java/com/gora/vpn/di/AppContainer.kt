package com.gora.vpn.di

import android.content.Context
import android.net.ConnectivityManager
import com.gora.vpn.data.network.WarpApiClient
import com.gora.vpn.data.preferences.GoraPreferences
import com.gora.vpn.data.preferences.SpecPreferences
import com.gora.vpn.data.repository.GoraRepository
import com.gora.vpn.data.scanner.EndpointScanner
import com.gora.vpn.monetization.AdMobManager
import com.gora.vpn.monetization.ConsentManager
import com.gora.vpn.monetization.EntitlementManager
import com.gora.vpn.security.SecureSecretStore
import com.gora.vpn.update.UpdateChecker

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val secretStore = SecureSecretStore(appContext)
    val preferences = GoraPreferences(appContext)
    val specPreferences = SpecPreferences(appContext)
    val warpApiClient = WarpApiClient()
    val endpointScanner = EndpointScanner(
        connectivityManager = appContext.getSystemService(ConnectivityManager::class.java)
    )
    val repository = GoraRepository(
        context = appContext,
        preferences = preferences,
        warpApi = warpApiClient,
        scanner = endpointScanner
    )
    val entitlementManager = EntitlementManager(secretStore)
    val consentManager = ConsentManager(appContext)
    val adMobManager = AdMobManager(appContext)
    val updateChecker = UpdateChecker()
}

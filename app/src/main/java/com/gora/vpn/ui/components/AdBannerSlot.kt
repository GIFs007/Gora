package com.gora.vpn.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.gora.vpn.monetization.AppConfig

/**
 * Anchored banner ad slot implementing FR-MON-01, FR-MON-02, FR-MON-11:
 *
 * - Renders ONLY when: build flag enabled, UMP consent granted, Gora Pro NOT active,
 *   not in an error state, and banner loaded successfully.
 * - Collapses cleanly to 0.dp otherwise (no empty placeholder, no layout jump).
 * - Never sends custom targeting from VPN state, profiles, endpoints, or license codes.
 */
@Composable
fun AdBannerSlot(
    canRequestAds: Boolean,
    isProActive: Boolean,
    suppressForError: Boolean = false,
    modifier: Modifier = Modifier
) {
    val unitId = AppConfig.bannerAdUnitId
    val eligible = AppConfig.adsEnabled &&
        canRequestAds &&
        !isProActive &&
        !suppressForError &&
        unitId.isNotBlank()

    if (!eligible) return

    val context = LocalContext.current
    var isLoaded by remember { mutableStateOf(false) }

    val adView = remember(unitId) {
        runCatching {
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = unitId
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        isLoaded = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        isLoaded = false
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
        }.getOrNull()
    } ?: return

    DisposableEffect(adView) {
        onDispose {
            runCatching { adView.destroy() }
        }
    }

    AnimatedVisibility(
        visible = isLoaded,
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier
    ) {
        AndroidView(
            factory = { adView },
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        )
    }
}

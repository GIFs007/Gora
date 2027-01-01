package com.gora.vpn.monetization

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Google AdMob initialization and ad loading using official TEST ad unit IDs.
 *
 * Replace the IDs in [AdUnitIds] with your production AdMob unit IDs before publishing.
 * See MONETIZATION.md for full setup instructions including app-ads.txt.
 */
class AdMobManager(private val context: Context) {

    object AdUnitIds {
        // Official Google AdMob TEST Ad Unit IDs (safe for development & testing)
        const val BANNER = "ca-app-pub-3940256099942544/6300978111"
        const val NATIVE = "ca-app-pub-3940256099942544/2247696110"
        const val REWARDED = "ca-app-pub-3940256099942544/5224354917"
    }

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _isRewardedLoading = MutableStateFlow(false)
    val isRewardedLoading: StateFlow<Boolean> = _isRewardedLoading.asStateFlow()

    private var cachedRewardedAd: RewardedAd? = null
    private val _nativeAd = MutableStateFlow<NativeAd?>(null)
    val nativeAd: StateFlow<NativeAd?> = _nativeAd.asStateFlow()

    fun initialize() {
        if (_isInitialized.value) return
        runCatching {
            MobileAds.initialize(context) {
                _isInitialized.value = true
                preloadRewardedAd()
            }
        }
    }

    fun preloadRewardedAd() {
        if (cachedRewardedAd != null || _isRewardedLoading.value) return
        _isRewardedLoading.value = true
        runCatching {
            RewardedAd.load(
                context,
                AdUnitIds.REWARDED,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        cachedRewardedAd = ad
                        _isRewardedLoading.value = false
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        cachedRewardedAd = null
                        _isRewardedLoading.value = false
                    }
                }
            )
        }.onFailure {
            _isRewardedLoading.value = false
        }
    }

    fun showRewardedAd(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onUnavailable: () -> Unit
    ) {
        val ad = cachedRewardedAd
        if (ad == null) {
            preloadRewardedAd()
            onUnavailable()
            return
        }
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                cachedRewardedAd = null
                preloadRewardedAd()
                if (earned) onRewardEarned()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                cachedRewardedAd = null
                preloadRewardedAd()
                onUnavailable()
            }
        }
        ad.show(activity) {
            earned = true
        }
    }

    fun loadNativeAd() {
        if (_nativeAd.value != null) return
        runCatching {
            val loader = AdLoader.Builder(context, AdUnitIds.NATIVE)
                .forNativeAd { ad ->
                    _nativeAd.value?.destroy()
                    _nativeAd.value = ad
                }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        _nativeAd.value = null
                    }
                })
                .withNativeAdOptions(
                    NativeAdOptions.Builder()
                        .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT)
                        .build()
                )
                .build()
            loader.loadAd(AdRequest.Builder().build())
        }
    }

    fun releaseNativeAd() {
        _nativeAd.value?.destroy()
        _nativeAd.value = null
    }
}

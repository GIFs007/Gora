package com.gora.vpn.ui.components

import android.widget.Button
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.gora.vpn.monetization.AdMobManager
import com.gora.vpn.ui.theme.LocalGoraColors

/**
 * AdMob Banner placed on the Settings screen for free-tier users.
 * Automatically hidden for Gora Pro subscribers.
 */
@Composable
fun AdMobBannerSlot(
    modifier: Modifier = Modifier
) {
    if (LocalInspectionMode.current) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .height(50.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.small
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${stringResource(R.string.ad_label)} • AdMob Banner (Test)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, LocalGoraColors.current.cardBorder)
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            factory = { ctx ->
                AdView(ctx).apply {
                    setAdSize(AdSize.BANNER)
                    adUnitId = AdMobManager.AdUnitIds.BANNER
                    loadAd(AdRequest.Builder().build())
                }
            }
        )
    }
}

/**
 * Compact Native Ad card embedded inside the Servers list for free users.
 * Renders a real Google [NativeAd] when loaded, or a non-intrusive labeled sponsor card while loading.
 */
@Composable
fun NativeAdCard(
    nativeAd: NativeAd?,
    modifier: Modifier = Modifier
) {
    if (nativeAd == null) return

    val colors = MaterialTheme.colorScheme
    val goraColors = LocalGoraColors.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        border = BorderStroke(1.dp, goraColors.cardBorder)
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            factory = { ctx ->
                val container = android.widget.LinearLayout(ctx).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                }
                val topRow = android.widget.LinearLayout(ctx).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val badgeView = TextView(ctx).apply {
                    text = ctx.getString(R.string.ad_label)
                    textSize = 10f
                    setPadding(12, 3, 12, 3)
                    setTextColor(android.graphics.Color.BLACK)
                    setBackgroundColor(android.graphics.Color.parseColor("#FFB74D"))
                }
                val headlineView = TextView(ctx).apply {
                    id = android.R.id.text1
                    textSize = 14f
                    setPadding(16, 0, 0, 0)
                    maxLines = 1
                    setTextColor(android.graphics.Color.WHITE)
                }
                topRow.addView(badgeView)
                topRow.addView(
                    headlineView,
                    android.widget.LinearLayout.LayoutParams(
                        0,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                )

                val bodyView = TextView(ctx).apply {
                    id = android.R.id.text2
                    textSize = 12f
                    setPadding(0, 10, 0, 10)
                    maxLines = 2
                    setTextColor(android.graphics.Color.parseColor("#9BB0C9"))
                }

                val ctaView = Button(ctx).apply {
                    id = android.R.id.button1
                    textSize = 12f
                }

                container.addView(topRow)
                container.addView(bodyView)
                container.addView(ctaView)

                NativeAdView(ctx).apply {
                    this.headlineView = headlineView
                    this.bodyView = bodyView
                    this.callToActionView = ctaView
                    addView(container)
                }
            },
            update = { adView ->
                (adView.headlineView as? TextView)?.text = nativeAd.headline
                (adView.bodyView as? TextView)?.text = nativeAd.body
                (adView.callToActionView as? Button)?.apply {
                    text = nativeAd.callToAction ?: context.getString(R.string.native_ad_cta)
                }
                adView.setNativeAd(nativeAd)
            }
        )
    }
}

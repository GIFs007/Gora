# Gora — Private WARP (WireGuard) VPN for Android

**Gora** is a clean, production-ready Android VPN application built with **Kotlin, Jetpack Compose, Material 3, MVVM, Coroutines/StateFlow, DataStore**, and **WireGuard (`com.wireguard.android:tunnel`)** backed by Cloudflare's WARP network.

- **Application ID:** `com.gora.vpn`
- **App Label:** `Gora`
- **Languages:** English (`en`) and Burmese / Myanmar (`my`)
- **Min SDK:** 24 (Android 7.0+)
- **Architecture:** Zero self-hosted VPN backend — runs 100% on-device with Cloudflare Anycast.

---

## About

**Gora** is an unofficial Android client for **Cloudflare WARP**.

It gives you fast and private internet with one tap. **Gora** uses real **TUN VPN**, **WireGuard**, **encrypted DNS**, and **custom routing rules**.

**Features**

- **One-tap connect** with **Cloudflare WARP**
- **Kill switch** and **always-on VPN**
- **Per-app split tunneling**
- **DNS modes**: **1.1.1.1**, **1.1.1.2**, **1.1.1.3**
- **IPv6 toggle** and **MTU presets**
- **Quick Settings Tile** and **auto-connect** on **untrusted Wi-Fi**

**Disclaimer:** **Gora** is **not affiliated** with, **sponsored** by, or **endorsed** by **Cloudflare, Inc.** **Cloudflare**, **WARP**, and **Cloudflare One** are **trademarks** of **Cloudflare, Inc.**

**Version:** 1.0.3

---

## Key Features

- **On-device WARP registration:** Generates a Curve25519 WireGuard keypair locally and registers anonymously with `api.cloudflareclient.com` (zero personal data, zero logging).
- **One-tap VpnService + WireGuard (`wireguard-go`):** Works on both Wi-Fi and Mobile Data (SIM) with seamless handover via `ConnectivityManager.NetworkCallback` and exponential backoff reconnection.
- **Parallel Endpoint Scanner:** Bounded-concurrency RTT probing across curated Cloudflare Anycast IP:port endpoints, auto-connecting to the fastest reachable entry, plus custom `IP:port` support and DataStore caching.
- **Honest Exit Verification:** Clearly labels endpoint selection as *"Preferred endpoint (best effort)"* and displays the **real** exit IP, country code, Cloudflare PoP (`colo`), and `warp=` state from `https://cloudflare.com/cdn-cgi/trace`.
- **Advanced Security & Controls:** Kill Switch, System Always-on VPN shortcut, Per-app Split Tunneling (Include / Exclude / Off), DNS modes (`1.1.1.1`, `1.1.1.2`, `1.1.1.3`), IPv6 toggle, MTU presets (`1280` mobile / `1380` balanced / `1420` Wi-Fi).
- **WARP+ License Activation:** Apply a WARP+ key via the client API and view account type.
- **System Integration:** Quick Settings Tile (`GoraTileService`), persistent foreground notification with Disconnect action, optional Auto-connect on Boot and Untrusted Wi-Fi, Battery Optimization exemption prompt.
- **Monetization Ready:** AdMob Banner (Settings), Native Ad (Servers list), Rewarded Ad (3-hour unlock for fastest pool), and Google Play Billing v7 ("Gora Pro" subscription) with graceful fallback.

---

## How to Import & Build in Android Studio

1. **Prerequisites**
   - Android Studio Ladybug / Meerkat or newer
   - JDK 17 (bundled with modern Android Studio)
   - Android SDK 24+ (and matching `compileSdk` configured in `app/build.gradle.kts`)

2. **Open the project**
   - Launch Android Studio → **Open** → select the root folder containing `settings.gradle.kts`.
   - Wait for Gradle Sync to finish downloading `com.wireguard.android:tunnel`, `play-services-ads`, `billing-ktx`, Compose BOM, and Desugar JDK libs.

3. **Run on a real device (recommended)**
   - WireGuard VPN testing works best on a physical Android phone (Wi-Fi and mobile SIM).
   - Enable **Developer Options → USB Debugging**, connect your phone, and press **Run (`▶`)**.
   - On first tap of the power button, approve Android's system VPN consent dialog and (on Android 13+) the notification permission prompt.

4. **Note on `targetSdk` & `namespace`**
   - In this template, `applicationId` is set to `com.gora.vpn` (your Play Store & OS package name), while `namespace` remains `com.example` so existing generated `R` / `BuildConfig` references compile cleanly out of the box.
   - If you want to target a specific Play Store SDK level (e.g., API 35), verify `targetSdk` in `app/build.gradle.kts` matches your installed SDK platform.

5. **Before Publishing**
   - Replace the **test AdMob App ID** in `app/src/main/AndroidManifest.xml` and the **test Ad Unit IDs** in `app/src/main/java/com/gora/vpn/monetization/AdMobManager.kt`. See [`MONETIZATION.md`](MONETIZATION.md).
   - Host `docs/endpoints.json` on Cloudflare Pages or GitHub Pages and update `DEFAULT_REMOTE_CONFIG_URL` in `EndpointDefaults.kt`. See [`FREE_HOSTING.md`](FREE_HOSTING.md).
   - Review [`PLAY_CHECKLIST.md`](PLAY_CHECKLIST.md) and publish your hosted version of [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md).

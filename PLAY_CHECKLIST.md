# Google Play Publishing Checklist — Gora (`com.gora.vpn`)

Use this checklist when preparing Gora for submission on Google Play Console.

---

## 1. `VpnService` Policy Declaration (Mandatory)

In **Play Console → App content → VpnService**:
- **Does your app use `VpnService`?** → **Yes**
- **Core functionality:** *"Gora is a user-initiated consumer VPN application that encrypts device internet traffic through a WireGuard tunnel backed by Cloudflare WARP and provides DNS-over-HTTPS protection (1.1.1.1 / 1.1.1.2 / 1.1.1.3), per-app split tunneling, and a kill switch."*
- **Do you redirect or manipulate user traffic for monetization?** → **No**
- **Encryption:** *"All device-to-server traffic inside the tunnel is encrypted using WireGuard (Noise_IK / ChaCha20-Poly1305)."*
- **Prominent disclosure / consent:** Android's built-in `VpnService.prepare()` system dialog is shown before the first connection.
- **No `QUERY_ALL_PACKAGES`:** Gora uses a scoped `<queries>` launcher intent declaration for Split Tunneling rather than requesting the restricted `QUERY_ALL_PACKAGES` permission.

---

## 2. Foreground Service Type Declaration (Android 14+ / API 34+)

In **Play Console → App content → Foreground service permissions**:
- **Declared type in `AndroidManifest.xml`:** `android:foregroundServiceType="systemExempted"`
- **Permission:** `android.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED`
- **Justification:** *"User-initiated active VPN tunnel (`android.net.VpnService`). System-exempted foreground service keeps the encrypted tunnel alive across Wi-Fi/mobile handovers and exposes a persistent notification with a one-tap Disconnect action."*
- Include a short screen recording showing: tapping Connect → approving VPN consent → active notification with Disconnect button → toggling Disconnect.

---

## 3. Data Safety Form Answers

Because Gora includes **Google AdMob** (free tier) and **Play Billing**, declare accurately:

| Data Category | Collected? | Shared? | Purpose | Notes |
|---|---|---|---|---|
| **App activity** (ad interactions) | Yes (via AdMob SDK) | Yes (Google) | Advertising, Analytics | Ephemeral; free tier only |
| **Device or other IDs** (Advertising ID) | Yes (via AdMob SDK) | Yes (Google) | Advertising, Fraud prevention | Users can reset Ad ID in OS settings |
| **Approximate location** (IP-derived by AdMob) | Yes (via AdMob SDK) | Yes (Google) | Advertising | Not requested via GPS/location permission |
| **Purchase history** | Yes (via Play Billing) | No | App functionality | Handled by Google Play |
| **Web browsing / traffic contents** | **No** | **No** | — | Zero-logs WireGuard tunnel |
| **Personal info (Name, Email, Phone)** | **No** | **No** | — | Anonymous WARP device registration only |

- **Is data encrypted in transit?** → **Yes** (HTTPS + WireGuard)
- **Can users request data deletion?** → **Yes** (Rotate Keys / Clear Storage / Uninstall removes all local keys; Gora holds no server-side personal data)
- **Privacy Policy URL:** Required — host `PRIVACY_POLICY.md` as HTML on Cloudflare Pages / GitHub Pages and paste the public HTTPS URL.

---

## 4. App Listing & Store Policy

- **App Title:** `Gora` (≤ 30 characters, no emojis, no buzzwords like "Free" / "Best" / "#1").
- **Short description example:** *"Fast, private WireGuard VPN powered by Cloudflare WARP with DNS protection."*
- **Do NOT claim guaranteed country switching:** Clearly describe endpoint selection as *"Preferred endpoint (best effort)"* matching the in-app UI.
- **Target Audience & Content:** Select **18+** or **13+** (do not target children if serving standard AdMob ads).
- **Ads Declaration:** Select **Yes, my app contains ads**.

---

## 5. Release Signing & App Bundle (`.aab`) Steps

1. **Generate an upload keystore (keep it backed up forever!):**
   ```bash
   keytool -genkey -v -keystore gora-upload.jks \
     -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   ```
2. **Build a signed App Bundle (`.aab`):**
   - In Android Studio: **Build → Generate Signed Bundle / APK → Android App Bundle → Release**.
   - Select `gora-upload.jks`, alias `upload`, and enter your passwords (or configure via CI environment variables `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`).
3. **Verify before uploading to Play Console:**
   - Replace test AdMob App ID and Ad Unit IDs with production IDs.
   - Verify `isMinifyEnabled = true` testing if you turn on R8 shrinking (keep rules are pre-configured in `app/proguard-rules.pro`).
   - Test on **both Wi-Fi and mobile data (SIM)**, test **Kill Switch + Always-on VPN**, test **Split Tunneling**, and test **Burmese (`my`) + English (`en`)** layouts.
4. **Upload** `app-release.aab` to **Internal testing** first, verify crashes & billing with license testers, then promote to **Closed/Production**.

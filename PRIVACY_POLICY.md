# Privacy Policy — Gora

**Effective Date:** December 30, 2026  
**App Name:** Gora (`com.gora.vpn`)  
**Contact:** `privacy@your-domain.example` *(replace before publishing)*

Gora is a privacy-focused VPN application built on the WireGuard protocol using Cloudflare's WARP network. We believe your browsing activity is your business, not ours.

---

## 1. Zero-Logs Commitment

Gora **does not** collect, store, sell, or log:
- Your browsing history, visited URLs, or DNS queries
- Your destination IP addresses or network traffic contents
- Your connection timestamps or bandwidth usage history
- Your name, email address, phone number, or physical location

We operate **no self-hosted VPN backend servers**. All WireGuard keys and device registrations are generated directly on your device and stored strictly in local app storage (`DataStore`), excluded from Android cloud backups.

---

## 2. Information Processed On-Device & by Third Parties

### A. Cloudflare WARP Network
When you connect, Gora sends an anonymous device registration request (a locally generated WireGuard public key and random install metadata) directly to Cloudflare (`api.cloudflareclient.com`). Your encrypted internet traffic is routed through Cloudflare's WARP network and governed by Cloudflare's privacy policy: [https://www.cloudflare.com/privacypolicy/](https://www.cloudflare.com/privacypolicy/).

### B. Exit IP Verification
When you tap Connect or Refresh IP, Gora queries `https://cloudflare.com/cdn-cgi/trace` to display your current exit IP address, country code, and Cloudflare PoP solely inside the app UI. This data is never uploaded to any Gora server.

### C. Advertising (Free Tier — Google AdMob)
If you use the free version of Gora, Google AdMob may process device identifiers (such as the Advertising ID), coarse IP-based location, and ad interaction metrics to serve Banner, Native, and Rewarded ads.
- You can reset or limit ad personalization in **Android Settings → Privacy → Ads**.
- Subscribers to **Gora Pro** have all ads disabled.
- Google's Privacy Policy: [https://policies.google.com/privacy](https://policies.google.com/privacy).

### D. Subscriptions (Google Play Billing)
Optional **Gora Pro** subscriptions are processed entirely by Google Play. Gora never sees or stores your credit card or payment details.

---

## 3. Permissions Used

- **VPN Service (`BIND_VPN_SERVICE`):** Required to establish the encrypted WireGuard tunnel.
- **Network State / Internet / Wi-Fi State:** Used to detect Wi-Fi vs. mobile data transitions and reconnect automatically.
- **Foreground Service (`FOREGROUND_SERVICE_SYSTEM_EXEMPTED`):** Keeps the VPN tunnel active and displays live status controls.
- **Notifications (`POST_NOTIFICATIONS`):** Displays connection status and a one-tap Disconnect button.
- **Boot Completed (`RECEIVE_BOOT_COMPLETED`):** Used only if you enable *Auto-connect on Boot*.
- **Ignore Battery Optimizations:** Optional user-initiated prompt to prevent Android from terminating the active VPN tunnel.
- **App Launcher Visibility (`<queries>`):** Used locally on-device to populate the Split Tunneling app list.

---

## 4. Data Deletion & Key Rotation

You can rotate your WireGuard keys and generate a fresh anonymous device ID anytime inside **Gora → Settings → Rotate Keys & Re-register**. Uninstalling Gora permanently deletes all locally stored keys and preferences.

---

## 5. Changes to This Policy

We may update this Privacy Policy as features evolve. Updates will be posted at this URL with a revised Effective Date.

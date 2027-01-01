# Gora — Free 24/7 Architecture ($0/Month Hosting)

Gora is engineered so **you never pay for VPS servers, bandwidth, or a backend database**, while running reliably 24/7.

---

## How It Works

```text
┌─────────────────────────────┐
│        Android Device       │
│  ┌───────────────────────┐  │
│  │       Gora App        │  │  1. Generates WireGuard keys locally
│  │  DataStore + Compose  │  │  2. Registers anonymously with WARP API
│  └───────────┬───────────┘  │  3. Scans Cloudflare Anycast endpoints
│              │              │  4. Connects WireGuard tunnel (VpnService)
└──────────────┼──────────────┘
               │
       ┌───────┴───────────────────────────────┐
       ▼                                       ▼
┌────────────────────────────┐   ┌───────────────────────────────┐
│   Cloudflare Pages / GH    │   │   Cloudflare Global Network   │
│   Pages (FREE static JSON) │   │   • api.cloudflareclient.com  │
│   • /endpoints.json        │   │   • Anycast WireGuard PoPs    │
│   • /app-ads.txt           │   │   • 1.1.1.1 / 1.1.1.2 / 1.1.1.3│
│   • /privacy.html          │   │   • cloudflare.com/cdn-cgi/trace
└────────────────────────────┘   └───────────────────────────────┘
```

1. **Zero VPN Servers to Rent:** Cloudflare's global Anycast network (`162.159.192.x`, `188.114.96.x–99.x`) handles all WireGuard encryption and egress on the free WARP tier.
2. **Zero Database:** Device keys, credentials, settings, and cached scan results live strictly inside Android **DataStore** on the user's device.
3. **24/7 Uptime on Device:** A persistent Android `VpnService` foreground service (`foregroundServiceType="systemExempted"`) maintains the tunnel with automatic Wi-Fi ↔ Mobile Data handover and exponential backoff reconnection.
4. **Remote Config Updates Without Releasing an APK:** Update endpoint IP:port lists anytime by pushing a commit to `docs/endpoints.json` on Cloudflare Pages or GitHub Pages.

---

## Deploying `endpoints.json` for Free (Cloudflare Pages)

1. Create a free account at [dash.cloudflare.com](https://dash.cloudflare.com).
2. Go to **Workers & Pages → Create → Pages → Connect to Git** (or **Direct Upload**).
3. Put these three static files in your site folder (`docs/`):
   - `endpoints.json` (already included in `/docs/endpoints.json` in this project!)
   - `app-ads.txt` (your AdMob publisher verification line)
   - `privacy.html` (rendered copy of `PRIVACY_POLICY.md`)
4. Deploy! Cloudflare gives you a free HTTPS URL like:
   ```text
   https://gora-vpn.pages.dev/endpoints.json
   ```
5. Update `DEFAULT_REMOTE_CONFIG_URL` in `app/src/main/java/com/gora/vpn/data/network/EndpointDefaults.kt` if you choose a different project name.

### Alternative: GitHub Pages

1. Push the `/docs` folder to a public GitHub repository.
2. Go to **Settings → Pages → Source: Deploy from a branch (`main` / `/docs`)**.
3. Your static endpoint JSON will be live at:
   ```text
   https://<your-username>.github.io/<repo-name>/endpoints.json
   ```

---

## Offline / Unreachable Fallback

If your static JSON URL is temporarily unreachable, blocked by an ISP, or not yet deployed, **Gora automatically falls back** to the built-in curated endpoint list in `EndpointDefaults.BUILT_IN_ENDPOINTS`. The app always stays functional offline or online.

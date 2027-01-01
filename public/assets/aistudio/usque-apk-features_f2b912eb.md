# Usque for Android — Complete Feature & Function Reference

> **Note (build your own app):** this file is the *reference appendix* describing the source APK.
> For building your own app, use **`MY-APP-SPEC.md`** (the build specification with FR/SEC/NFR IDs)
> and **`AI-STUDIO-PROMPTS.md`** (paste-ready prompts for Google AI Studio). This reference is only
> needed to look up how the original APK behaves.
>
> Compiled from the repository `GeorgeXie2333/usque-app` (cloned at `main`, commit `229ba9f7`, version **v0.4.1+34**).
> Sources read: `apps/usque_gui/android/.../AndroidManifest.xml`, the ~100 Kotlin files of the Android
> layer (~45 k lines incl. tests), the 286-file Flutter UI (`apps/usque_gui/lib`, ~124 k lines),
> the Rust `usque-android` JNI engine + its `nativeCapabilities` JSON, and the docs in `docs/`.
> The APK is the Android build of this repo (package `io.github.georgexie2333.usque`).

---

## 1. What the APK is

| Item | Value |
|---|---|
| App name | **Usque** |
| Package | `io.github.georgexie2333.usque` |
| Version | 0.4.1 (Flutter `versionName`, `versionCode 34`) |
| Min OS | **Android 8.0 (API 26)** and later; phones, tablets, **Android TV / Fire TV** |
| ABIs | `arm64-v8a`, `armeabi-v7a`, `x86_64`, plus a **universal** APK (~58 MB); arm64/x86_64 APKs ≈ 20 MB |
| UI | Flutter (Material 3 custom theme, light / dark / system, **21 languages** incl. 简体中文, 繁體中文 HK/TW, العربية, فارسی … RTL supported) |
| Engine | Rust MASQUE engine over JNI (`usque-android`), QUIC/HTTP-3, HTTP/2; BoringTun (WireGuard), OpenVPN 3 Core, mbedTLS, Proton SRP (all vendored / licensed) |
| Distribution | GitHub Releases only, sideloaded (self-signed release cert, registered for Android developer verification); **not** on Google Play |
| License | MIT (first-party), third-party notices in-app |
| Affiliation | **Unofficial** — not affiliated with or endorsed by Cloudflare, Inc. |

**Core purpose:** an unofficial client for Cloudflare **WARP® over MASQUE** (CONNECT-IP). It builds a
MASQUE (HTTP/3 preferred, HTTP/2 fallback) tunnel to Cloudflare WARP and lets apps on the device use it via
a **system VPN (Android VpnService)**, a local **SOCKS5 proxy**, or a local **HTTP proxy** — all sharing one
WARP connection. Optionally the traffic can leave WARP through a **chain exit** (OpenVPN, WireGuard,
WARP-over-WireGuard, Proton VPN, VPN Gate, HTTP, SOCKS5).

---

## 2. Manifest-level capabilities (permissions & components)

### Permissions requested

| Permission | Why |
|---|---|
| `INTERNET` | MASQUE tunnel, proxies, rule downloads, update checks |
| `ACCESS_NETWORK_STATE` | physical-network monitoring / reconnect logic |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | persistent VPN/proxy foreground service (type `specialUse`, subtype "Cloudflare WARP or experimental Zero Trust VPN tunnel or local proxy service") |
| `POST_NOTIFICATIONS` | optional; only the persistent VPN notification (requested in onboarding) |
| `RECEIVE_BOOT_COMPLETED` | start-on-boot auto-connect |
| `REQUEST_INSTALL_PACKAGES` | in-app APK update installer (`PackageInstaller`) |
| `QUERY_ALL_PACKAGES` | the **per-app proxy** app picker (lists installed apps + icons) |

`usesCleartextTraffic=false` + a network-security-config (only an internal loopback probe host
`usque-proton-proxy.invalid` may use cleartext). `allowBackup=false` and `data_extraction_rules.xml`
exclude **all** cloud backup / device transfer. `supportsRtl=true`; `uses-feature` touchscreen and
leanback are **not required** (TV friendly).

### App components

| Component | Function |
|---|---|
| `MainActivity` (FlutterFragmentActivity) | Flutter UI host; method/event channels to engine; VPN consent (`VpnService.prepare`); document pickers; deep link `com.cloudflare.warp://*.cloudflareaccess.com/auth` (Zero Trust login callback); `QS_TILE_PREFERENCES`; launcher + Leanback launcher; handles shortcut intents (`SHORTCUT_CONNECT` / `SHORTCUT_DISCONNECT` / `SHORTCUT_PROFILES`) |
| `UsqueVpnService` (process `:vpn`, `BIND_VPN_SERVICE`) | The Android `VpnService`: owns TUN, runs the Rust engine, foreground notification, Binder/Messenger control API, per-app UID filtering, route planner, kill switch, recovery |
| `UsqueTileService` (process `:vpn`) | **Quick Settings tile** (active + toggleable): shows real service state, toggles connection without opening the app, 1 s click debounce, opens app if service unreachable |
| `UsqueBootReceiver` | `BOOT_COMPLETED` → if "Start on boot" enabled, reconnects the active account profile after user unlock (8 s broadcast budget, fail-safe) |
| `UpdateInstallStatusReceiver` / `UpdatePackageReplacedReceiver` | in-app APK install result tracking (`MY_PACKAGE_REPLACED`) |
| `UsqueApplication` | installs UI-process reclamation |

Also on the manifest: Android TV **banner** (`tv_banner`), icon/round icon, `flutterEmbedding 2`.

---

## 3. Connection outputs (what apps can use)

Enabled per output in **Proxy → Proxy**, all sharing **one** WARP connection and able to run together:

1. **VPN** (Android `VpnService`/TUN) — system-wide traffic; default-on. Requires Android VPN consent the
   first time it connects (deferred until a connection actually needs VPN; cancelled → stays disconnected).
2. **SOCKS5 proxy** — local, loopback by default `127.0.0.1:1080` / `[::1]:1080`, remote DNS default,
   optional username/password auth.
3. **HTTP proxy** — local, loopback default `127.0.0.1:8080` / `[::1]:8080`, supports HTTPS via CONNECT,
   optional username/password auth.
4. **System proxy** — **desktop only** (Windows; Linux GNOME/KDE…; macOS with background service).
   Not offered on Android.

Proxy listeners: address/port edits are drafts until **Apply changes**; auth is a shared username/password
(applies to both SOCKS5 + HTTP); a **DNS leak warning** banner exists in the proxy page.
Turning off all outputs keeps the WARP connection alive; proxy-only mode never starts a VPN and has no
system-wide kill switch.

---

## 4. Accounts

* **Consumer WARP** — Free, or **WARP+** with a **License Key**.
  Actions: register device, **copy license key**, **update license key**, **unbind license**.
* **Zero Trust** (experimental) — organisation team name; login via browser → deep-link callback
  (`com.cloudflare.warp://<team>.cloudflareaccess.com/auth`); account holds its registered endpoints;
  optional private CIDRs, per-domain DNS, WARP-to-WARP **Mesh inbound** (off by default, per-device).
* Multiple accounts, stored under **Profiles → Manage accounts → Accounts**:
  **Add / repair (Set up WARP account) / rename / delete / set active**, one connected at a time,
  each account stores its own credentials; network settings are shared.
* **`config.json` import & export** — interoperable with upstream CLI `usque`:
  import into a new account or to repair a missing/invalid account (Consumer custom file endpoints become
  a new unselected scene bound to that account; Zero Trust imports apply the account's endpoints),
  export asks confirmation and writes plain-text credentials (`config.json`).
  Supports **P-256 or P-384** device keys (p384 capability).
* **Protected storage**: credentials sealed in **Android Keystore** (`SecureIdentityStore`),
  chain-profile secrets encrypted (`ChainProfileCipher`), excluded from backups and redacted from diagnostics/logs.
* Identity operations are journalled: interrupted enrollments can be checked with **Check result** /
  **Continue with saved account**; identity replacement is guarded (`IdentityReplacementAuthority`,
  `InitialIdentityCoordinator`, `ProtectedAccountHandoff`, `CurrentAccountProfile`).

---

## 5. Transport, endpoints & performance

* **Transport**: Auto (HTTP/3 → HTTP/2), or explicit; h3 path can migrate on supported network changes;
  IPv4 + IPv6 connection attempts race to find a reachable endpoint.
* **Endpoints**:
  * **Automatic selection** (races eligible account endpoints) vs **Custom** addresses;
  * saved custom defaults `162.159.198.2` (v4) / `2606:4700:103::2` (v6), port `443`, SNI `speed.cloudflare.com`;
  * **Endpoint presets** (incl. built-in IPv6 presets), manual IPv4/IPv6/port/SNI edit;
  * **Endpoint subscriptions** — import HTTPS plain-text MASQUE endpoint lists matched by tier
    (Free / WARP+ / Zero Trust), **real handshake latency probe**, switch endpoint quickly, bind to scenes;
  * Zero Trust endpoint editing behind a red warning acknowledgement; reset restores registered addresses.
* **HTTP/3 congestion control** (selectable): **Cubic** (default), **BBRv2**, **experimental BBRv3**, **Reno**.
* **MASQUE multiplexed connections**: 1–8 (default 1), applies to H2/H3 CONNECT-IP and L4.
* **TLS fingerprint** selection for H2/H3/L4 + optional require hybrid (post-quantum) key exchange.
* **QUIC migration**, **automatic PMTU**.
* **Performance**: batched UDP I/O (`sendmmsg`/`recvmmsg`), UDP **segmentation offload** (GSO,
  `UDP_SEGMENT` on Android), 2 MiB target send/receive socket buffers, batched TUN/proxy uploads.
* **WARP IP version**: dual-stack or **IPv4-only** exit option (notification if an IP version unavailable).
* **Disable application QUIC**: block tunneled UDP/443 (QUIC) to force apps to TCP; GEO-direct QUIC stays allowed.
* **Experimental L4 mode** (opt-in): TCP over HTTP/3 CONNECT (no ordinary UDP unless OpenVPN TCP chain);
  "Auto" never picks L4.
* **No bandwidth bonding** — Usque never combines paths.

---

## 6. WARP exit region

* Pick the **country WARP exits in** from **Home** (chip), **Proxy**, or a **scene**.
* **Smart** mode checks the final exit region and, if it differs, reconnects through another server.
* Temporary helper servers for region setup: **built-in IPv6**, **Proton VPN**, **VPN Gate** —
  used only to establish the connection then disconnected; traffic still exits via WARP.
* Manual mode lets you pick a helper server and shows its observed location.

---

## 7. Chain proxy (exit after WARP)

**Proxy → Chain proxy** — off by default; select one source and Apply:

| Source | Details |
|---|---|
| **OpenVPN** | import `.ovpn` profiles; UDP + TCP; **multi-endpoint** |
| **WireGuard** | import WireGuard configs (BoringTun) |
| **WARP via WireGuard** | generate a new free WARP WireGuard identity (registered through MASQUE tunnel) or import/paste an existing config; editable endpoint IP/port override with reset |
| **Proton VPN** (native) | account sign-in (incl. TOTP 2FA code), **guest registration with human verification** on Android, server browsing by city, server switching, token refresh; WireGuard UDP exit |
| **VPN Gate** | volunteer directory: search/list, **favorites**, country selection, epoch requests, TCP; shows used-server info; terminal failure ends the connection |
| **HTTP proxy** | custom server; DNS defaults to verified Cloudflare DoH through the proxy |
| **SOCKS5 proxy** | custom server; same encrypted-DNS defaults |

Extras: **chain profiles import** and **batch import**; chain-scoped encrypted DNS
(`chain_proxy_encrypted_dns`); explicit **direct rules still apply** to chained sessions; the chain exit
keeps its own DNS policy; VPN + SOCKS5 + HTTP all share the same exit.

---

## 8. Routing, blocking and DNS (Bypass settings)

* **Custom rules** — per target: **DIRECT**, **REJECT**, **PROXY (Through Usque)** for **domains** and
  **CIDRs**; most-specific rule wins (specific exceptions allowed); conflict/overlap checking before save;
  bulk paste by action; limits **4096 rules per kind** (routing limit settings in Advanced);
  edits apply to **new flows without reconnecting** (existing TCP streams keep their path; apply result
  reports pending/failed).
* **Ads blocking** — independent switch; rules auto-prepared on enable, checked every 7 days, retry after 1 h,
  manual update, **Rule details** (status/source/timestamps), applies to new requests without reconnect.
* **Country-based direct routing** — download **GeoIP** per country (checksum-verified) and a shared
  **GeoSite** catalog for domain matching; unknown destinations stay in the tunnel.
* **Direct DNS** (for DIRECT rules): **Current network DNS**, **DoH** (full HTTPS URL), or **DoT** (name+port);
  defaults prefill Cloudflare; failures never fall back to plaintext.
* **WARP DNS** (inside the tunnel): **Plain DNS**, **DoH**, or **DoT** — change reconnects the session.
* Apps using their own encrypted DNS hide hostnames → direct routing falls back to IP rules.

---

## 9. Scenes (Profiles)

* Save a local connection setup as a **scene**: account binding, chain exit, endpoints, endpoint IP
  preference, transport.
* Actions: **New scene / Edit / Duplicate / Delete / Use scene / Update from current settings /
  Revert to scene / Restore previous settings / Restore default settings**; state badges
  (Selected, Modified, Applied, pending/failed/unconfirmed + refresh).
* Scene switching never changes global TUN/VPN switches, routing or DNS; saving a scene does not
  change the running connection. Scene library has a size limit.
* **Accounts** management lives in the same **Profiles** hub.

---

## 10. Diagnostics & Network Quality

* **Diagnostics** (local, redacted): Standard checks (local state) and **Deep** checks (send test requests
  only after confirmation); connection timeline; **export diagnostic report** (via system document picker,
  redacted).
* **Network Quality** page: latency, packet-loss readings, availability, queues, **60-second trends**
  (in-memory only, not persisted). Some readings (H2 packet loss, PMTU) are unavailable by design.
* **Connection details** on Home: selectable exit IPv4/IPv6, enabled interfaces, protocol, session clock;
  **Start diagnostics** shortcut on connection failure; **Choose another exit** when the exit failed.
* **Logs**: `AndroidLogStore`; default INFO, retained 7 days or 20 MiB.
* Android-specific diagnosis helpers: `AndroidDiagnosticsCoordinator`, `NetworkDiagnosticChecks`,
  `ServiceDiagnosticProbes`.

---

## 11. Android platform integration (the Android-only functions)

| Feature | Behaviour / implementation |
|---|---|
| **VPN service** | `UsqueVpnService` in its own `:vpn` process, foreground service `specialUse`, TUN via `VpnService.Builder` (MTU 1280), per-app UID allow/disallow, `VpnRoutePlanner`; Binder/Messenger control API (`MSG_SNAPSHOT`, `MSG_REGISTER_EVENTS`, `MSG_EVENT`, `MSG_CLEAR_ALL_DATA`, tile snapshot) |
| **Persistent notification** | channel `usque_vpn` (low importance, no badge), ID 1048, phase text (preparing / connecting H3 / connecting H2 / connected / reconnecting / error …) + "IPvX unavailable" notices; only notification the app ever posts |
| **Quick Settings tile** | `UsqueTileService` (active+toggleable): reflect real VPN state; tap toggles; shows checking/working; taps during work allowed; falls back to opening app on permission/error; add tile prompt in Settings (StatusBarManager.requestAddTileService) |
| **Launcher shortcuts** | dynamic shortcuts: **Connect**, **Disconnect**, **Profiles** (click-action intents to MainActivity) |
| **Start on boot** | `UsqueBootReceiver` after `BOOT_COMPLETED` + user unlocked; requires setting on; reads saved profile catalog and boot-connects the active account (`BootConnectPolicy`) |
| **Auto-connect** | per-account `autoConnect` (connect when app starts) |
| **Continuous connection** | connection intent survives interruptions: retry WARP round every 1 s indefinitely up to ~14 candidates; re-select endpoints on network change; keeps proxies/TUN bound (`SessionNetworkRecovery`, `TunRestartPolicy`, `ConnectIpRecoveryPolicy`, `ContinuousConnectionIntent`) |
| **Kill Switch** | in-app Kill Switch blocks during connect/reconnect/chain switch while the VPN service runs; help text is Android-specific; *cannot* protect after the VPN process dies → guide to Android's **Always-on VPN + Block connections without VPN** |
| **Always-on VPN** | Settings → Connection & protection → **Open Always-on VPN settings** opens the system screen |
| **Per-app proxy** | 3 modes: **All apps use the VPN** / **Proxy only selected apps** (new apps must be selected) / **Bypass selected apps** (all others incl. new apps use VPN); each mode keeps its own list; **Select visible**; app list with icons via `QUERY_ALL_PACKAGES` + `getAppIcon`; shared across accounts; works with system blocking; Usque itself not listed (`PerAppProxy`, `PerAppProxyStore`, `InstalledAppCatalog`) |
| **Hide from recent tasks** | Settings → Application → **Hide from recent tasks** hides the task card (incl. Android TV recent tasks); off by default, takes effect immediately, persists across restarts, `Retry` to confirm; reset by **Clear all data** (`RecentsVisibilityController`) |
| **In-app updates** | check GitHub latest **stable** release (512 KiB limit), compare versions; verify asset name/platform/arch/size/SHA-256 + manifest metadata; download to cache; install via `PackageInstaller` session (`REQUEST_INSTALL_PACKAGES`), result + package-replaced receivers; no unattended install; manual errors distinguished (network/timeout, rate limit, unavailable, oversized, invalid); automatic check silent; `Check now` always live |
| **Zero Trust login** | Custom-tab/browser round trip with deep-link callback `com.cloudflare.warp://<team>.cloudflareaccess.com/auth`; `beginZeroTrustLogin` / `consumeZeroTrustCallback` / `cancelZeroTrustLogin` |
| **Proton guest verification** | embedded verification window (`ProtonVerificationWindow`, `ProtonVerificationSession`) for human verification during Proton guest signup |
| **Android TV / Fire TV** | Leanback launcher entry + banner; D-pad focus model (Home starts on connect button; rail focus from edge/Back; OK opens without animation; RTL mirrored); **D-pad text input adapter** — focus ≠ editing, Select/Enter/gamepad A starts editing, first Back ends editing and keeps draft; TV detection by television config / Leanback / Fire TV feature (`TvInputHost`, `TvInputPolicy`) |
| **Locale switching** | in-app language picker (21 languages) independent of system locale (`AndroidLocaleController`); RTL support; localized country names + flag SVG cache |
| **Physical network handling** | `PhysicalNetworkMonitor` / `PhysicalNetworkSelector` (reconcile list 1×/s, skip restricted/standby), sockets bound to the underlying network (`UnderlyingSocketBinding`), `PhysicalNetworkSelector`, `VpnReconfigure` for hot apply |
| **Network settings hot-apply** | changed proxy/route/DNS/routing settings applied to the running session where supported (`NetworkSettingsApplicationTracker/Executor/Observation/Publication/RuntimeFailure`), otherwise asked to reconnect |
| **VPN route planner** | builds routes/DNS/allowed-apps from profile + per-app mode; `EstablishedTunProtection` |
| **Shared proxy credentials** | `SharedProxyCredentials` — username/password shared across accounts (`shared_proxy_auth_application`) |
| **Data maintenance** | **About → Clear all data** (`AndroidMaintenance`, `finishClearAllData`), resets settings, recents-hide pref, profiles…; UI-process reclamation (`UiProcessReclaimer`, `UiProcessExitCoordinator`) |
| **Update/state plumbing** | `ServiceSnapshotPublisher/State`, `ServiceForegroundState`, `NativeSessionSnapshot`, `NativeStopTracker`, `NativeTimelineFields`, `StatusSamplingCadence`, `ConnectionFailure`, `VpnControlClient/Bindings`, `VpnPermissionRequestQueue`, `TileControlPolicy`, `QuickSettingsTileState`, `UpdateInstallOperationGate` |
| **No screenshot blocking** | no `FLAG_SECURE` found (screens can be captured) |

### Engine capabilities reported on Android (`nativeCapabilities`, all true once engine ready)

`network_settings_application`, `connection_scenarios`, `account_metadata_mutations`,
`shared_proxy_auth_application`, `l4_tcp`, `l4_tun_tcp`, `l4_dns_conversion`, `vpn_gate_tcp`,
`vpn_gate_pool_favorites`, `vpn_gate_epoch_requests`, `vpn_gate_country`, `chain_profile_import`,
`warp_config_import`, `p384_device_keys`, `chain_openvpn_udp`, `chain_wireguard`,
`chain_warp_wireguard`, `proton_account_warp_fallback`, `proton_server_switching`,
`chain_proton_vpn`, `continuous_connection`, `chain_http_proxy`, `chain_socks5_proxy`,
`chain_proxy_encrypted_dns`, `custom_bypass`, `automatic_endpoints`, `endpoint_presets`,
`zero_trust_endpoint_editing`, `zero_trust_private_network`, `mesh_inbound`, `exit_region`,
`endpoint_subscriptions`, `endpoint_subscription_domain_endpoints`, `endpoint_subscription_probe`,
`endpoint_subscription_connected_tun_probe`, `routing_rules`, `live_ads_rules`,
`chain_openvpn_multi_endpoint`, `application_quic_blocking`, `network_quality`,
`encrypted_direct_dns`, `warp_ipv4_only`, `encrypted_warp_dns`, `quic_migration`, `automatic_pmtu`,
`h3_congestion_control_algorithms`, `tls_fingerprints`, `max_masque_connections`,
`max_routing_rules_per_kind`, `max_routing_target_bytes`, `l4_masque_connections`

---

## 12. Screen-by-screen map (Flutter UI)

Four root sections via bottom bar (phone) / navigation rail (wide, TV): **Home · Profiles · Proxy · Settings**.

| Screen | What it does |
|---|---|
| **Onboarding** (first run) | 4 steps: welcome → system permissions (notifications only, optional) → Cloudflare terms → account setup (register / License Key / **Import config.json**); VPN consent is never requested in onboarding |
| **Home** | Account heading (opens Accounts), connection ring, status, **exit region** row (opens exit picker), session clock, traffic card (up/down), status card (Kill Switch, protocol, **Connection details**), scene switcher; banners: Zero Trust custom-endpoint risk (non-dismissible), connection error with **Start diagnostics** / **Choose another exit** |
| **Profiles** | Scene list + **Manage accounts**; scene editor (`ScenarioEditorScreen`) with account binding, chain exit, endpoints, IP preference, transport |
| **Accounts subpage** | list/add/repair/rename/delete/activate accounts; license key actions; export config.json |
| **Proxy** | Device traffic (VPN switch), **SOCKS5**, **HTTP** sections (switch, listener address/port, auth), **Chain proxy** summary + **Manage**; DNS-leak warning; apply bar; auth dialog |
| **Chain proxy screen** | pick source; per-source editors: OpenVPN, WireGuard, WARP via WireGuard (generate/import, endpoint override), Proton VPN (account / guest verification, servers by city), VPN Gate (directory, favorites, country), HTTP, SOCKS5; batch import; apply / apply-and-reconnect |
| **Exit region screen** | choose exit country (Smart/Manual), temporary helper source (built-in IPv6 / Proton / VPN Gate), verification state |
| **Bypass settings (Geo direct)** | custom DIRECT/REJECT/PROXY rules, Ads switch + Rule details, country presets; GeoIP/GeoSite downloads |
| **Per-app proxy** | 3 modes, per-mode app lists with icons, search, Select visible |
| **Advanced settings** | endpoints/automatic selection, port/SNI, transport & L4, congestion control, MASQUE connection count 1–8, TLS fingerprint, WARP DNS, QUIC blocking, WARP IP version, Zero Trust endpoints / private CIDRs / Mesh inbound, routing limits, reset defaults |
| **Diagnostics** | standard/deep checks, timeline, export report (document picker), copy text |
| **Network Quality** | latency, loss readings, availability, queues, 60-s trends |
| **Settings** | Connection & protection (Auto-connect, Kill Switch, Always-on VPN link, Advanced); Proxy & routing (Bypass settings, Per-app proxy); Tools (Network Quality, Diagnostics); Application (Theme, Language, Start on boot, Hide from recents, Add Quick Settings tile, Check updates + Check now, About Usque) |
| **About** | version, non-affiliation & trademark notices, Cloudflare terms/privacy links, source link, bundled OSS licenses, collapsed IPC API details, **Clear all data** panel |
| **VPN Gate chain editor** | VPN Gate-specific directory browsing, favorites, country pick, epoch requests (only relevant when chain source = VPN Gate) |
| **Tunnel hosts screen** | **desktop only** (Cloudflare Tunnel hosting) — not reachable on Android |

---

## 13. Privacy & security behaviour

* **Server public key must match the registered key** — mandatory, no "skip" option.
* Credentials in **Android Keystore**; dedicated `:vpn` process; no cloud backup (`allowBackup=false`,
  all backup/transfer domains excluded); secrets redacted from diagnostics and settings exports.
* **No analytics / no telemetry / no automatic upload.** Diagnostics generated locally & redacted; quality
  history in memory only.
* Proxies bind **loopback** by default; SOCKS5/HTTP optional username+password; proxy-only mode has no
  system-wide kill switch.
* Fail-closed behaviour on unconfirmed safety conditions; TLS not disabled; cleartext blocked by
  network security config (except internal Proton loopback probe host).
* Logs: INFO default, 7 days / 20 MiB cap; `AndroidLogStore` local only.
* First-party code MIT; notices for OpenVPN 3 Core (MPL-2.0), mbedTLS (Apache-2.0), BoringTun (BSD-3),
  flutter_svg, Proton SRP reference etc. exposed in-app license registry.

---

## 14. Limits / things the Android APK does **not** do

* **No system proxy** for Android (desktop only); **no Cloudflare Tunnel hosting** (desktop only);
  **no Windows per-app routing**, no tray/keyboard shortcuts (desktop only); no CLI; no iOS app (separate
  community port `huangyebiaoke/usque-ios`).
* The in-app **Kill Switch cannot protect after the VPN process dies** — use system **Always-on VPN** +
  **Block connections without VPN** for that. VPN Gate terminal failures also end the connection.
* **Proxy-only mode** has no system-wide kill switch.
* **No path combining / bandwidth bonding**; some quality readings (H2 packet loss, PMTU) unavailable;
  local diagnostics cannot detect traffic leaks.
* **Zero Trust enrollment is experimental** (not full Cloudflare One client compatibility);
  Mesh inbound off by default; ZT custom endpoint edits carry a non-dismissible risk notice.
* **L4 mode is experimental** and (without an OpenVPN TCP chain) does not forward normal UDP.
* Apps using their own encrypted DNS hide hostnames → direct routing only by IP rules.
* Android's traffic is not routed through Usque for **bypassed** apps (they skip DNS/Ads/routing rules).
* Distribution outside Play → sideloading warnings; self-signed cert; package+signer registered for
  Android developer verification only.

---

## 15. What the engine does under the hood (mapped to capabilities)

* MASQUE **CONNECT-IP** over **HTTP/3 (QUIC)** with HTTP/2 fallback; candidate racing (H3/H2 limits,
  timeouts, alternate address family delay, keepalives), automatic reconnection and network-change
  recovery; QUIC connection migration; PMTU; H3 congestion control; TLS fingerprints (H2/H3/L4) + hybrid
  key exchange; P-256/P-384 device keys.
* Data plane implementations: TUN (VpnService fd), local SOCKS5, local HTTP CONNECT, L4 TCP-over-H3
  (experimental); routing engine with DIRECT/REJECT/PROXY, per-app UID filtering, kill switch;
  DNS handling: WARP DNS (plain/DoH/DoT), direct DNS (system/DoH/DoT), chain DNS, geo direct.
* Chain transports: OpenVPN 3 (UDP/TCP, multi-endpoint), WireGuard (BoringTun), WARP-over-WireGuard,
  Proton native (SRP login, TOTP, certificate, WireGuard exit), VPN Gate (directory + TCP), HTTP/SOCKS5
  upstreams; chain retry policy and scoped DNS.
* Session/identity management, config schema & migration, scene storage, endpoint subscriptions,
  ads/geo rule downloads with checksum validation and 7-day refresh, network-quality counters,
  connection timeline, crash-safe journaling for identity/state changes, redacted diagnostics.
* Rust crates: `usque-core` (protocol/config), `usque-transport` (QUIC/H3/H2), `usque-engine`,
  `usque-android` (JNI runtime), `usque-openvpn`, `usque-geo`, `usque-ipc`, `usque-protocol`,
  `usque-platform`, `usque-update`, `usque-agent`, `usque-macos-runtime`, `usque-uninstall`,
  `usque-http-body` — with vendored third-party sources in `third_party/`.

---

## 16. Defaults worth knowing (Android)

| Setting | Default |
|---|---|
| Consumer endpoint selection | Automatic (existing configs keep Custom) |
| Custom endpoint v4 / v6 | `162.159.198.2` / `2606:4700:103::2` |
| Port / SNI | `443` / `speed.cloudflare.com` |
| Transport | Auto: HTTP/3 then HTTP/2 |
| H3 congestion control | `cubic` (BBRv2/BBRv3/Reno selectable) |
| MASQUE multiplexed connections | 1 (1–8) |
| QUIC UDP socket buffer target | 2 MiB (send+recv, OS-dependent) |
| TUN MTU | 1280 |
| Fallback DNS | `1.1.1.1`, `2606:4700:4700::1111` |
| SOCKS5 | `127.0.0.1:1080`, `[::1]:1080` |
| HTTP proxy | `127.0.0.1:8080`, `[::1]:8080` |
| Outputs on | VPN, SOCKS5, HTTP on; system proxy N/A |
| Hide from recent tasks | off |
| Start on boot | off |
| Update checks | user-configurable; auto check once per new app process |
| Retry after failed WARP round | 1 s, indefinitely |

---

*Full source references: `apps/usque_gui/android/app/src/main/AndroidManifest.xml`,
`.../kotlin/io/github/georgexie2333/usque/*.kt`, `apps/usque_gui/lib/**`, `crates/usque-android/src/lib.rs`
(`nativeCapabilities`), `docs/INSTALLATION.md#android-and-android-tv`, `docs/*.md`.*

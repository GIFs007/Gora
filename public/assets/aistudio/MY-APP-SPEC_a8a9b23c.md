# Gora — Android WARP MASQUE Client — Build Specification

**Version:** 1.1
**App name:** Gora · **Application id:** `com.example.gora` (switch to your own reverse-domain id before release)
**Target:** Android **phones only** (Android 8.0 / API 26+), single APK, **sideloaded** distribution (GitHub Releases / website — no Google Play)
**Stack:** Flutter (Dart UI) + Kotlin (Android platform layer) + Rust (MASQUE engine over JNI) + Google Mobile Ads SDK (AdMob) with UMP consent
**Monetization:** free tier shows banner ads; a one-time **Remove ads** purchase ("Gora Pro") unlocks ad-free use via an offline-verified license code
**Companion files:** `AI-STUDIO-PROMPTS.md` (paste-ready prompts, one per milestone) · `usque-apk-features.md` (source feature reference)
**Status:** Ready to hand to an AI coding assistant (Google AI Studio / Gemini) or a developer.

> **How to read this file.** It is the single source of truth for the app. Every requirement has an ID
> (`FR-…`, `SEC-…`, `NFR-…`). The prompts in `AI-STUDIO-PROMPTS.md` reference these IDs and section numbers.

---

## 0. Document notes

- **Original implementation.** This spec describes an original app that is *feature-compatible* with the reference Android app whose feature list is in `usque-apk-features.md`. Do **not** copy the reference app's name, logo, icons, screenshots, translations or branding. If you reuse MIT-licensed source code, keep its copyright and license notices, and keep all third-party notices (OpenVPN 3 Core MPL-2.0, mbedTLS Apache-2.0, BoringTun BSD-3, flutter_svg MIT, Proton SRP reference MIT, etc.).
- **Unofficial client.** The app must state that it is an unofficial client compatible with Cloudflare WARP services, with no affiliation, sponsorship or endorsement by Cloudflare, Inc. Cloudflare, WARP and Cloudflare One are trademarks of Cloudflare, Inc. Use of WARP is subject to Cloudflare's terms and privacy policy.
- **AI tool note.** Google AI Studio (Gemini) can only produce code text — it cannot compile, sign or publish an APK. You copy the generated files into a local repo and build with Flutter + Gradle + Cargo (Android NDK). `AI-STUDIO-PROMPTS.md` explains the copy workflow.
- **Monetization compliance.** Ads are delivered only through Google Mobile Ads (AdMob) behind the UMP consent flow (§3.M); the build is sideloaded so the "Remove ads" purchase uses **license codes sold via an external checkout** (no Google Play Billing). Follow Google's AdMob/UMP policies, Google Play policies where applicable, and consumer-protection rules in the countries you sell to. Never place ads in notifications, never intercept card data in-app.
- **Conventions.** "MUST" = required. "SHOULD" = strongly recommended. Values in §6 are normative defaults.

---

## 1. Product definition

### 1.1 Goal

Build an Android phone app that connects the device to Cloudflare's **WARP** service using **MASQUE (CONNECT-IP)**
over **HTTP/3 with HTTP/2 fallback**. Device and app traffic reaches the app through a **system VPN (Android
`VpnService`)**, a local **SOCKS5 proxy**, or a local **HTTP proxy** — all sharing **one** WARP connection.
Optionally, traffic can leave WARP through a **chain exit** (OpenVPN, WireGuard, WARP-via-WireGuard, Proton VPN,
VPN Gate, HTTP or SOCKS5). The app includes routing rules, ad blocking, DNS controls, connection scenes,
endpoint subscriptions, WARP exit-region selection, diagnostics, network quality, and the full set of Android
platform integrations described below.

**Monetization:** Gora is free with **banner ads** in the free tier. A one-time **"Remove ads"** purchase
("Gora Pro") removes all ads permanently. No other feature is gated — every feature in this spec is available
to every user.

### 1.2 Non-goals (out of scope for this build)

| Out of scope | Note |
|---|---|
| Android TV / Fire TV (Leanback, D-pad UI, TV text input) | phones only |
| Windows / macOS / Linux desktop apps | no system proxy, no Cloudflare Tunnel hosting, no desktop per-app routing, no tray, no keyboard shortcuts, no background service/Agent |
| iOS | none |
| CLI | none |
| Bandwidth bonding / multipath aggregation | never combines paths |
| Google Play distribution / Google Play Billing | Gora is **sideloaded only** in this build; "Remove ads" is sold through an external checkout and activated with a license code (Appendix C) |
| Traffic-leak detection, store analytics | not required |

### 1.3 Product principles

1. **Fail closed** — if a safety condition (server key, protection state, configuration validation) cannot be confirmed, refuse the operation or traffic rather than continue unsafely.
2. **Strict data boundaries** — no behavioral analytics of traffic or accounts, no automatic upload of diagnostics; quality history stays in memory only; logs are local and capped. Ads run only through the consent-gated ad SDK (§3.M) and never receive credentials, profiles, endpoints or traffic data.
3. **Explicit state** — anything that changes the running session is either applied live with a visible result, or is a draft that requires **Apply changes** / **Apply and reconnect**.
4. **Credentials are sacred** — Android Keystore-backed encryption, never in logs/diagnostics/backups/exports (except an explicit plaintext `config.json` export after confirmation).
5. **Honest UI** — show the real service/session state, never the state the user tapped.

---

## 2. Technology stack & architecture (mandated)

### 2.1 Stack

| Layer | Choice |
|---|---|
| UI | **Flutter** (Dart 3), Material 3, custom theme; light / dark / system; 21 languages; RTL support |
| Android platform | **Kotlin**, Gradle Kotlin DSL; `minSdk 26`; `VpnService` in a dedicated `:vpn` process; Android Keystore; `PackageInstaller` |
| Engine | **Rust** (stable), `cdylib` loaded via **JNI**; Tokio async runtime |
| QUIC / HTTP-3 | `quiche` (Cloudflare, BSD-2) or `quinn` + `h3`; `rustls` for TLS (registration HTTPS client) |
| HTTP/2 | `h2` or equivalent Rust crate |
| WireGuard | `boringtun` (BSD-3) |
| OpenVPN | OpenVPN 3 Core (vendored, MPL-2.0) |
| Crypto | audited crates only (`p256`, `x25519-dalek`, `aes-gcm`, `sha2`, `base64`, …); **no custom crypto** beyond protocol construction |
| Storage | app-private files; secrets sealed via **Android Keystore** (AES-GCM); JSON config catalog with schema version |
| Ads & consent | **Google Mobile Ads SDK (AdMob)** banners + **User Messaging Platform (UMP)** consent SDK; Google test ad units in debug builds only |
| Monetization | **Remove ads (Gora Pro)**: one-time purchase via an external checkout link (Paddle / Gumroad / Lemon Squeezy / Stripe Payment Link — build-config URL); unlock with an **Ed25519-signed license code** verified offline (embedded public key, Appendix C). **No Google Play Billing** in this build. |
| Build | Flutter 3.x, Android SDK + NDK (`cargo-ndk`), JDK 17; `flutter build apk --split-per-abi` |

### 2.2 Repository layout (recommended)

```
/
├─ app/                          # Flutter app (+ Android project inside app/android)
│  ├─ lib/
│  │  ├─ main.dart
│  │  ├─ app.dart
│  │  ├─ core/                   # theme, strings/l10n, presentation helpers
│  │  ├─ models/                 # Dart models (profile, scene, rules, capabilities...)
│  │  ├─ services/               # platform channels, engine client, updater client
│  │  ├─ monetization/           # ad slots, consent state, license activation, paywall helpers
│  │  ├─ state/                  # AppController (ChangeNotifier/ValueNotifier)
│  │  ├─ screens/                # one file per screen (see §4)
│  │  └─ widgets/                # reusable widgets
│  ├─ android/app/src/main/
│  │  ├─ AndroidManifest.xml
│  │  ├─ kotlin/.../             # MainActivity, VpnService, TileService, receivers, Keystore store, ...
│  │  └─ res/                    # strings (localized), xml (network security, backup rules), drawables
│  └─ pubspec.yaml
├─ engine/                       # Rust workspace
│  ├─ Cargo.toml
│  └─ crates/
│     ├─ app-core/               # config schema, profile/scene models, identity, registration client
│     ├─ transport/              # MASQUE H3/H2, candidates, migration, PMTU, congestion, TLS fingerprints
│     ├─ engine/                 # runtime: TUN I/O, routing, DNS, local proxies, diagnostics, net quality
│     ├─ chain/                  # WireGuard, WARP-via-WG, OpenVPN, HTTP/SOCKS upstream, Proton, VPN Gate
│     ├─ geo/                    # GeoIP/GeoSite + Ads rule downloads/validation
│     ├─ platform-android/       # JNI bridge (`Java_..._NativeEngine_*`)
│     └─ update/                 # update manifest parsing + asset verification helpers
├─ tool/                         # build scripts (cargo-ndk, release, checksum)
├─ docs/                         # ARCHITECTURE.md, PROTOCOL.md, TESTPLAN.md, PROGRESS.md
└─ README.md
```

### 2.3 Process & data-flow model

- **UI process** — Flutter UI, state controller, platform channels. Never blocks on engine work. Can be killed and restarted while a connection stays up.
- **`:vpn` process** — `AppVpnService` (`VpnService`), the foreground notification, the Rust engine, the local SOCKS5/HTTP listeners. Owns TUN and sockets. Authoritative for session state.
- **Native engine (Rust, in `:vpn`)** — MASQUE transport, TUN packet I/O, routing classifier, DNS intercept/resolution, chain transports, diagnostics counters; exposes snapshots and events; performs config/profile/identity operations requested over the JNI/control channel.
- **IPC** — UI process ↔ `:vpn` service via Binder/Messenger control messages (subscribe snapshot, register events, connect/disconnect/retry/toggle, tile snapshot, clear all data). Flutter ↔ Kotlin via `MethodChannel` + `EventChannel`. Kotlin ↔ Rust via JNI.
- **Persistence** — profile/scene/routing catalogs in app-private JSON files (no secrets); identity secrets in Keystore-sealed records; preferences; capped logs. All writes atomic (temp file + fsync + rename) and crash-safe.

Data path:

```
Apps / system  ──VPN(TUN)──┐
Apps           ──SOCKS5────┼──▶  engine classifier ──▶ DIRECT (current network, optional direct DNS)
Apps           ──HTTP──────┘            │
                                        ├──▶ REJECT
                                        └──▶ WARP over MASQUE (H3/H2) ──▶ optional chain exit ──▶ Internet
```

### 2.4 Channel & control contract (minimum)

Flutter ↔ Kotlin `MethodChannel` (`com.example.gora/engine`) methods (grouped):

| Group | Methods |
|---|---|
| Core | `getCapabilities`, `snapshot`, `connect`, `disconnect`, `retry`, `consumeLaunchTarget`, `clearAllData` |
| Onboarding / identity | `getOnboardingPermissions`, `prepareOnboardingPermissions`, `getInitialIdentityState`, `initializeIdentity`, `provisionIdentity`, `registerConsumerWarp`, `registerConsumerWarpWithLicense`, `unbindConsumerWarp`, `validateWarpSecret`, `copyLicenseKey`, `updateLicenseKey` |
| Profiles/accounts | `listProfiles`, `createProfileWithIdentity`, `importLegacyProfiles`, `upsertProfile`, `renameProfile`, `deleteProfile`, `setActiveProfile`, `reconfigureActiveProfile`, `copyLicenseKey`, `updateLicenseKey`, `unbindLicenseKey`, `exportWarpSecret` |
| Config transfer | `importUpstreamConfig`, `exportUpstreamConfig` |
| Zero Trust | `beginZeroTrustLogin`, `consumeZeroTrustCallback`, `cancelZeroTrustLogin` |
| Transport/settings | `scenarioCommand`, `endpointSubscriptionCommand`, `beginControlOperation`, `endControlOperation`, `platformPreferences` |
| Proxies/auth | `updateProxyAuth`, `chainProfile`, `warpWireguard`, `protonVpn` |
| Exit region / VPN Gate | `vpnGateNode`, `listVpnGate` |
| Routing/Geo/Ads | `listGeoRules`, `downloadGeoRules`, `updateAdsRules`, `updateAllGeoRules` |
| Diagnostics | `startDiagnostics`, `cancelDiagnostics`, `getDiagnostics`, `getConnectionTimeline` |
| Android integration | `setStartOnBoot`, `setHideFromRecents`, `requestAddQuickSettingsTile`, `openAlwaysOnVpnSettings`, `listInstalledApps`, `getAppIcon`, `perAppProxy`, `setPerAppProxy` |
| Updates | `checkForUpdates`, `getUpdateCacheDirectory`, `verifyUpdatePackage`, `installUpdatePackage` |
| Monetization | `monetizationState`, `activateLicenseCode`, `clearLicenseActivation`, `openCheckout`, `privacyOptions` |

`EventChannel` (`.../engine_events`): session snapshots + engine events (phase/status changes, errors, notices).

VPN service control (Binder/Messenger, integers chosen by you, e.g.):
`MSG_SNAPSHOT`, `MSG_REGISTER_EVENTS`, `MSG_UNREGISTER_EVENTS`, `MSG_EVENT`, `MSG_CLEAR_ALL_DATA`, tile snapshot/toggle messages;
intents: `ACTION_CONNECT`, `ACTION_DISCONNECT`, `ACTION_TOGGLE`, `ACTION_CONTROL`, extra `EXTRA_PROFILE_JSON`.

The exact signatures are yours to design — but they MUST be stable across milestones and documented in `docs/ARCHITECTURE.md`.

### 2.5 Native capability report (`nativeCapabilities` JSON)

The Android engine reports capabilities as JSON. With the engine ready, all of these are `true` (or arrays):

`network_settings_application`, `connection_scenarios`, `account_metadata_mutations`,
`shared_proxy_auth_application`, `l4_tcp`, `l4_tun_tcp`, `l4_dns_conversion`, `vpn_gate_tcp`,
`vpn_gate_pool_favorites`, `vpn_gate_epoch_requests`, `vpn_gate_country`, `chain_profile_import`,
`warp_config_import`, `p384_device_keys`, `chain_openvpn_udp`, `chain_wireguard`,
`chain_warp_wireguard`, `proton_account_warp_fallback`, `proton_server_switching`, `chain_proton_vpn`,
`continuous_connection`, `chain_http_proxy`, `chain_socks5_proxy`, `chain_proxy_encrypted_dns`,
`custom_bypass`, `automatic_endpoints`, `endpoint_presets`, `zero_trust_endpoint_editing`,
`zero_trust_private_network`, `mesh_inbound`, `exit_region`, `endpoint_subscriptions`,
`endpoint_subscription_domain_endpoints`, `endpoint_subscription_probe`,
`endpoint_subscription_connected_tun_probe`, `routing_rules`, `live_ads_rules`,
`chain_openvpn_multi_endpoint`, `application_quic_blocking`, `network_quality`,
`encrypted_direct_dns`, `warp_ipv4_only`, `encrypted_warp_dns`, `quic_migration`, `automatic_pmtu`,
`h3_congestion_control_algorithms` (`["cubic","bbrv2","bbrv3","reno"]`), `tls_fingerprints`,
`max_masque_connections` (8), `max_routing_rules_per_kind` (4096), `max_routing_target_bytes`,
`l4_masque_connections`.

Not in Android capabilities (desktop-only, do not add): `system_proxy`, desktop per-app
(`desktop_per_app_drafts/enforcement/sessions`), tunnel hosting, tray.

Gora-specific app-level state (separate from the engine capabilities JSON, exposed via `monetizationState`):
`adsEnabled` (build flag), `adsRemoved` (entitlement), `consentStatus` (UMP), `licenseFingerprint` (when active).

### 2.6 Lifecycle & threading rules

- Engine work is async; UI never awaits native work on the main thread beyond short channel calls.
- One session at a time; starting/stopping is serialized via a generation/epoch counter; stale callbacks from older generations are ignored.
- Snapshots coalesce; events are delivered at a bounded cadence (e.g. status sampling ~1 Hz) and immediately on phase change.
- The `:vpn` service can outlive the UI; on re-attach the UI reads the current snapshot.
- All mutating operations journal their intent before and after so a process death never leaves a half-written credential or profile.

---

## 3. Functional requirements

IDs are normative. Each milestone in §11 maps to the IDs it delivers.

### 3.A Onboarding & permissions

| ID | Requirement |
|---|---|
| FR-ONB-01 | First-run wizard has **4 steps**: Welcome → System permissions → Terms → Account setup. A progress line names the next step. Wide/narrow layouts adapt; primary action pinned at the bottom when there is room, otherwise scrolls after content. |
| FR-ONB-02 | Welcome identifies the app as an **unofficial client compatible with Cloudflare WARP**, with the non-affiliation notice and localized trademark attribution; it lists the remaining steps. |
| FR-ONB-03 | System permissions step requests **only** optional `POST_NOTIFICATIONS`, explaining that the persistent service notification helps background operation and that no other notifications are sent. Onboarding **never** requests VPN consent. |
| FR-ONB-04 | Terms step opens Cloudflare's application terms, WARP privacy policy and Zero Trust privacy policy in the system browser; user must acknowledge before continuing. |
| FR-ONB-05 | Account setup offers: register a Consumer WARP account (optionally with a License Key), Zero Trust sign-in, **Import config.json**. Editor shows the picked file's name, never its path. |
| FR-ONB-06 | Interrupted-identity handling: before allowing a new attempt, check the saved result; offer **Check result** / **Continue with saved account**. License keys and login callbacks are never replayed from a draft. |
| FR-ONB-07 | Completing setup is saved locally without credentials and plays one hand-off transition to Home (reduced motion respected). |

### 3.B Accounts & identities

| ID | Requirement |
|---|---|
| FR-ACC-01 | **Consumer WARP registration**: generate a device key pair (P-256 default; P-384 selectable), register with the WARP API, enroll the MASQUE key, parse and validate the response into an account record (device id, access token, peer public key/endpoint pin, assigned IPv4/IPv6, account type/entitlement, endpoint addresses). See Appendix B. |
| FR-ACC-02 | **License Key operations**: update/apply a WARP+ license to the active identity, copy the key from secure storage, unbind the license; invalid keys return clear errors; keys are never logged. |
| FR-ACC-03 | **Zero Trust (experimental)**: enter team name → open browser login (`https://<team>.cloudflareaccess.com/warp`) → receive the deep-link callback → exchange it for a device identity + MASQUE enrollment with the registered endpoints. Show an experimental warning; allow sign-out/re-auth; endpoints use `zt-masque.cloudflareclient.com`. |
| FR-ACC-04 | **Multiple accounts**: list, add, repair (re-run setup for an existing account), rename, delete, set active. Only one account connects at a time; each account stores its own credentials; network settings are shared. Accounts subpage is reachable from Profiles (`Manage accounts`) and from the Home account heading. |
| FR-ACC-05 | **config.json import/export**: import adds an account or repairs a missing/invalid one without replacing working login data. Consumer non-default file endpoints become a new **unselected scene** bound to that account; Zero Trust imports apply the account's registered endpoints. Import note explains the endpoint handling and that only trusted files should be imported. File bytes stay in memory until confirm/close and are discarded. Export asks confirmation (separate Consumer / Zero Trust wording) then opens the save dialog (suggested name `config.json`, overwrite confirmation) and writes plaintext credentials. |
| FR-ACC-06 | **Secrets at rest**: identities, keys, proxy passwords, chain profile secrets are encrypted with an Android Keystore-held AES-GCM key and stored app-private; never in logs, diagnostics, exports (except FR-ACC-05 export) or backups. |
| FR-ACC-07 | **Account metadata mutations** (rename, license change, entitlement refresh, etc.) persist atomically and can be recovered after interruption. |
| FR-ACC-08 | **Shared proxy credentials**: a single proxy username/password applies across all accounts (see FR-PRX-03). |
| FR-ACC-09 | **Identity replacement journal**: any operation that replaces an identity backs up the old record and deletes it only after the new one is committed; stale backups are cleaned; identity deletion also deletes its Keystore entry. |
| FR-ACC-10 | **Connection state survives UI restart**: account/session snapshot retrieved from the service; switching account while connected requires confirmation. |

### 3.C Transport, endpoints & performance

| ID | Requirement |
|---|---|
| FR-TRN-01 | **Transport selection**: Auto (HTTP/3 first, then HTTP/2), HTTP/3 only, HTTP/2 only. Saved per scene/profile; default Auto. |
| FR-TRN-02 | **MASQUE CONNECT-IP data plane**: IPv4 + IPv6; TUN MTU default 1280; tunnel carries both families to the WARP exit. |
| FR-TRN-03 | **Endpoint model**: IPv4 address, IPv6 address, port (default 443), SNI (default `speed.cloudflare.com`). Two modes: **Automatic selection** (race eligible account endpoints) and **Custom** (manual addresses). Existing configs keep Custom. |
| FR-TRN-04 | **Endpoint presets**: built-in selectable presets incl. IPv6 presets. |
| FR-TRN-05 | **Endpoint subscriptions**: import an HTTPS plain-text endpoint list, matched by WARP tier (Free / WARP+ / Zero Trust); manage subscriptions, select an endpoint, **probe real handshake latency**, bind subscriptions to scenes; endpoints may be domain names; list format validation with clear errors. |
| FR-TRN-06 | **Candidate racing & timeouts** (defaults in §6): H3/H2 candidate budgets, alternate-address-family delay, keepalives, ACK/PONG deadline; no persistent winner cache or blacklist; a new network generation retires old candidates. |
| FR-TRN-07 | **H3 congestion control**: `cubic` (default), `bbrv2`, `bbrv3` (experimental), `reno`. Saved setting; applied on next connection, not the current session. HTTP/2 uses system TCP. |
| FR-TRN-08 | **Multiplexed MASQUE connections**: 1–8 (default 1) for HTTP/2, HTTP/3 and L4; separate flows use different connections, each flow stays on one; changing the count reconnects the session. |
| FR-TRN-09 | **MASQUE TLS fingerprints** per H2/H3/L4 plus optional **require hybrid (post-quantum) key exchange**; UI explains choices. |
| FR-TRN-10 | **QUIC migration** on supported HTTP/3 network changes. |
| FR-TRN-11 | **Automatic PMTU** discovery/revalidation. |
| FR-TRN-12 | **WARP exit IP version**: dual/auto or **IPv4-only**; surface an "IPvX unavailable" notice when a family is unavailable. |
| FR-TRN-13 | **Disable application QUIC**: drop tunneled UDP/443 from apps while keeping GEO-direct QUIC; TCP/443, other UDP and the app's own HTTP/3 transport unaffected; live policy update without reconnect. |
| FR-TRN-14 | **Experimental L4 mode** (opt-in): TCP over HTTP/3 CONNECT; "Auto" never selects L4; without an OpenVPN TCP chain ordinary UDP is not forwarded — explain this in UI. |
| FR-TRN-15 | **Performance**: batched UDP I/O (`sendmmsg`/`recvmmsg`), UDP segmentation offload (GSO, `UDP_SEGMENT`) on Android, 2 MiB target send/receive socket buffers, batched TUN uploads, avoid per-packet allocations. |
| FR-TRN-16 | **Continuous connection**: Connect creates a cancellable intent; retry a failed WARP round every 1 s indefinitely (until success, user stop, or credential/config/protection failure requiring user action); chain retries 1 s apart started within 15 s; physical-event settling 100 ms; auto-H2 after H3 250 ms; candidate limits 14 total / H3 8 / H2 10; candidate timeouts H3 8 s / H2 2 s; alternate address family delay 250 ms; H3 keepalive 30 s; H2 PING 5 s; ACK/PONG deadline 4×RTT clamped 3–10 s; scheduling-pause grace 5 s; proxy remote-connect budget 10 s of ready time; UDP idle timer 60 s. During outages listeners stay bound and requests wait. |

### 3.D Android VPN service

| ID | Requirement |
|---|---|
| FR-VPN-01 | `VpnService` foreground service in its own `:vpn` process; TUN via `VpnService.Builder` (MTU 1280, IPv4+IPv6 when available, routes/DNS from the route planner). Foreground service type `specialUse` with the required subtype property. |
| FR-VPN-02 | VPN consent via `VpnService.prepare` the first time a connection needs VPN output; queue concurrent requests; **cancel = stays disconnected**; detect consent revoked between connections and re-request on connect. Proxy-only operation never starts a VPN. |
| FR-VPN-03 | **Single persistent notification** on channel `app_vpn` (low importance, no badge, ID fixed). Phase text reflects the engine snapshot (preparing / connecting H3 / connecting H2 / connected / reconnecting / disconnecting / error / "IPvX unavailable"); tapping opens the app. No other notifications exist. |
| FR-VPN-04 | **Kill Switch**: while the VPN service runs, block all traffic that is not explicit DIRECT/REJECT/proxy output during connecting, reconnecting and chain switching. UI text: **Engages when connected** while disconnected; **Inactive** only for a session up/failed without protection. Help text explains it cannot protect after the VPN process dies and links to Android **Always-on VPN + Block connections without VPN**. |
| FR-VPN-05 | **Per-app UID filtering** wires the per-app proxy mode (FR-AND-05) into the VPN builder's allowed/disallowed app lists. |
| FR-VPN-06 | **Route planner** derives routes, DNS servers and allowed/disallowed apps from the profile, per-app mode and endpoint family; the app's own sockets are never routed into its own tunnel. |
| FR-VPN-07 | **Recovery**: physical network monitor reconciles networks about once per second (skip restricted networks; on Android 9+ skip standby paths until allowed); outbound sockets are bound to the underlying physical network; TUN restart policy; CONNECT-IP recovery; network-change re-selection; proxies stay bound during recovery. |
| FR-VPN-08 | **Auto-connect** per account when the app starts; **Start on boot** (FR-AND-03) connects the active account's profile after reboot only when enabled. |
| FR-VPN-09 | **Always-on VPN guidance**: Settings row opens the system VPN settings (`Settings.ACTION_VPN_SETTINGS`). Help text explains Android's in-app Kill Switch limits and recommends Always-on + Block connections without VPN. |
| FR-VPN-10 | **Control API** between UI and VPN service (Binder/Messenger): snapshot subscription, event registration, connect/disconnect/retry/toggle, tile snapshot/toggle, clear-all-data. The service is authoritative; the tile never starts Flutter. |

### 3.E Local proxy outputs

| ID | Requirement |
|---|---|
| FR-PRX-01 | **SOCKS5 listener**: enable/disable immediately; default `127.0.0.1:1080` and `[::1]:1080`; TCP connect + UDP associate; DNS mode configurable (remote through tunnel — default; configured servers; system). |
| FR-PRX-02 | **HTTP proxy listener**: enable/disable immediately; default `127.0.0.1:8080` and `[::1]:8080`; plain HTTP + HTTPS via `CONNECT`; optional authentication. |
| FR-PRX-03 | **Shared proxy auth**: optional username/password for both listeners; set/replace/clear flows with validation; password stored encrypted; UI shows "password is set" without revealing it; invalid credentials are rejected. |
| FR-PRX-04 | **Draft/Apply**: listener address and port edits are drafts until **Apply changes**; immediate switches are not draft. Invalid address/port produce field errors. Non-loopback binding shows an exposure warning. |
| FR-PRX-05 | **DNS leak warning** banner on the Proxy page when DNS would leak (e.g. local proxy DNS using system resolver). |
| FR-PRX-06 | Turning off every output keeps the WARP connection open; VPN, SOCKS5 and HTTP share one WARP connection and one exit. |

### 3.F Routing, blocking, DNS

| ID | Requirement |
|---|---|
| FR-RTE-01 | **Rule model**: actions **DIRECT** (bypass WARP via the current network), **REJECT** (block), **PROXY** (force through the tunnel); targets: domains (exact/suffix) and CIDRs (v4/v6). Most-specific match wins; overlapping rows with different actions explain that the more specific rule wins. |
| FR-RTE-02 | **Rule editing**: individual edits + action-scoped bulk paste; per-line errors with line numbers; conflict check before saving; limits **4096 rules per kind** and a max target byte size; routes apply to **new flows** on a stable connection **without reconnect** (existing TCP/CONNECT streams and active UDP targets keep their path); the apply bar reports pending/failed rules by target. |
| FR-RTE-03 | **Ads blocking**: independent switch; rules are auto-prepared when enabled; while enabled the running app checks every 7 days, retries after 1 h, persists deadlines across restarts; manual update; **Rule details** (status, source, timestamps); status reflects the native loaded revision; on first download failure the switch shows not-ready with **Retry**; rules apply to new requests without reconnect. |
| FR-RTE-04 | **Country-based direct routing**: select countries/regions; download checksummed GeoIP data per country plus a shared GeoSite catalog; domain rules used when the hostname is visible, otherwise IP rules; countries without GeoSite still match IP; unknown destinations stay in the tunnel; downloads respect Android Lockdown / Kill Switch when disconnected. |
| FR-RTE-05 | **Direct DNS** (for DIRECT rules): modes **Current network DNS** (default), **DoH** (full HTTPS URL), **DoT** (server name + port); validated inputs; drafts prefill Cloudflare; failures never fall back to plaintext; applies to domain queries matched by direct rules. |
| FR-RTE-06 | **WARP DNS** (inside the tunnel): **Plain DNS**, **DoH**, or **DoT**; default fallback stub `1.1.1.1` / `2606:4700:4700::1111`; changing DNS reconnects an established session; UI lives in **Settings → Advanced network settings → WARP DNS**. |
| FR-RTE-07 | **Chain DNS**: HTTP/SOCKS5 chain exits default to verified Cloudflare DoH through that proxy; custom/inherited DNS keeps TCP DNS; app-selected UDP/53 queries are sent as TCP to that resolver; no physical DNS fallback. The final chain exit keeps its own DNS policy. |
| FR-RTE-08 | Apps using their own encrypted DNS hide hostnames → direct routing falls back to IP rules. |

### 3.G Chain proxy

| ID | Requirement |
|---|---|
| FR-CHN-01 | **Chain proxy page** (Proxy → Chain proxy): list sources, status, source/choice summary, **Manage**; chain is **off by default**; selecting a source edits the draft; **Apply changes** / **Apply and reconnect**; saved selection persists; the outer MASQUE tunnel is always established first. |
| FR-CHN-02 | **OpenVPN**: import `.ovpn` configs (and bundles), UDP and TCP, multi-endpoint profiles; store secrets encrypted; show source & exit; embedded OpenVPN 3 Core with notices. |
| FR-CHN-03 | **WireGuard**: import a WireGuard config (private key, address, peer, endpoint); UDP exit; stored encrypted; server selection. |
| FR-CHN-04 | **WARP via WireGuard**: generate a new free WARP WireGuard identity through the MASQUE tunnel, or import/paste an existing config; select a config (selecting also turns the chain on in the draft); optional **Endpoint IP** (v4/v6 literal) + **Port** (1–65535) override with **Reset**; the original private config is never rewritten. |
| FR-CHN-05 | **Proton VPN** (native, Android): account sign-in (incl. TOTP 2FA code), **guest registration with in-app human verification window**, server browsing by city, server switching, token refresh, owned-session revocation; exit is WireGuard via `WARP → Proton → Internet`; fall back to WARP account when needed. Preparing an account never selects it or starts the VPN. |
| FR-CHN-06 | **VPN Gate**: volunteer directory browsing/search, favorites, country selection, epoch requests; TCP transport; show the used server; terminal failure ends the connection; license/notices page accessible from the VPN Gate UI. |
| FR-CHN-07 | **HTTP upstream proxy**: address/port, optional auth; default DNS = verified Cloudflare DoH through that proxy. |
| FR-CHN-08 | **SOCKS5 upstream proxy**: address/port, optional auth; same DNS defaults. |
| FR-CHN-09 | **Chain profiles**: single import and **batch import**; chain profile fields (name, source, config, endpoint options); chain profile secrets encrypted. |
| FR-CHN-10 | **Chain protection**: traffic blocks during chain switching; on chain-node failure retry policy applies (FR-TRN-16); surface failures without leaking traffic. |
| FR-CHN-11 | **Explicit DIRECT rules still apply** while chained; VPN, SOCKS5 and HTTP share the exit; the chain status row shows source and current/saved exit. |

### 3.H WARP exit region

| ID | Requirement |
|---|---|
| FR-REG-01 | **Exit region row** on Home (a chip beside the session clock on phones) and in the Proxy/scene flows: opens the exit picker listing countries; shows saved target, setup attempt and time left; after a failure it names the saved choice, not the failed exit. |
| FR-REG-02 | **Smart** mode: combines eligible servers of all ready accounts (each logical server counted once); verifies the final WARP exit country and reconnects through another server if it differs. |
| FR-REG-03 | **Temporary helpers**: built-in IPv6 presets, Proton VPN (pick a server or automatic across the account's countries), VPN Gate; helpers only set up the connection then disconnect — traffic always exits through WARP; the long-lived chain preference stays intact. |
| FR-REG-04 | **Manual** mode lets the user pick a helper source/server and shows its observed country at setup. |

### 3.I Scenes (Profiles)

| ID | Requirement |
|---|---|
| FR-SCN-01 | **Scene fields**: name, bound account, chain exit selection, endpoints (incl. endpoint IP preference), transport. Scenes are local connection setups. |
| FR-SCN-02 | **Scene list** (Profiles): selected row marked **Selected** plus state (Modified / Applied / pending / failed / unconfirmed), selected account, current-connection difference; actions **Use scene**, **Edit**, **Duplicate**, **Delete**, **Update from current settings**, **Revert to scene**, **Restore previous settings**, **Restore default settings**; refresh for pending/failed/unconfirmed; library size limit with a clear error; unsaved-change guards when leaving the editor. |
| FR-SCN-03 | Applying a scene never toggles global switches (VPN/SOCKS5/HTTP, routing, DNS); saving a scene does not change the running connection; saved and applied states stay distinct. |

### 3.J Diagnostics, network quality & logs

| ID | Requirement |
|---|---|
| FR-DIA-01 | **Diagnostics screen**: Standard checks (local state only) and **Deep** checks (send test requests only after confirmation); run/cancel; grouped results; **connection timeline**; copy values; **export a redacted report** via the system document picker with a suggested filename; export never includes secrets. |
| FR-DIA-02 | **Network Quality page**: latency, packet-loss readings, availability, queues and **60-second trends**; history kept in memory only; no extra probes started by the view; missing samples stay gaps; unavailable/paused/disconnected states labeled explicitly. |
| FR-DIA-03 | **Connection details** on Home: selectable exit IPv4/IPv6 addresses, enabled interfaces, protocol while connected, session clock; "Not detected yet" while connected before detection; "—" when no address/disconnected. |
| FR-DIA-04 | **Logs**: local log store; default level INFO; capped at 7 days or 20 MiB; exported (redacted) through diagnostics; secrets never logged. |
| FR-DIA-05 | **Failure UX**: connection-failure banner with **Start diagnostics** (opens Diagnostics inside Settings and starts a Standard run) and **Choose another exit** when the exit rather than WARP failed; raw backend errors are never displayed. |

### 3.K Android platform integration

| ID | Requirement |
|---|---|
| FR-AND-01 | **Quick Settings tile** (active + toggleable): opening Quick Settings asks the VPN service for current state; tapping toggles the VPN frontend without opening the app; shows checking/working states; taps during those states are accepted (1 s debounce); if the service is unreachable it opens the app; Settings → **Add Quick Settings tile** requests adding it via `StatusBarManager.requestAddTileService`. Tile reflects the service's real state. |
| FR-AND-02 | **Launcher dynamic shortcuts**: **Connect**, **Disconnect**, **Profiles** (localized short/long labels, app icon); intents handled by `MainActivity` (clearing top / single top). |
| FR-AND-03 | **Boot receiver**: on `BOOT_COMPLETED` and user unlocked, if **Start on boot** is enabled, read the profile catalog and start a connection for the active account; bounded broadcast work (~8 s), no late start after timeout. |
| FR-AND-04 | **Hide from recent tasks**: Settings → Application toggle; hides the task card immediately; persists; on failure shows **Retry**; reset by **Clear all data**; does not change launcher icon, notification or connection; no effect on system usage records. |
| FR-AND-05 | **Per-app proxy**: three modes — **All apps use the VPN** (off), **Proxy only selected apps** (only checked apps use the VPN; newly installed apps must be selected), **Bypass selected apps** (checked apps connect directly outside the VPN; all others incl. new ones use it). Each mode keeps its own list. **Select visible** checks the apps currently shown without changing mode. List installed apps with icons (exclude the app itself), searchable. Shared across accounts; applies when the VPN is on; bypassed apps get no app DNS/Ads/routing. With system **Block connections without VPN**, apps outside the VPN are blocked. |
| FR-AND-06 | **Always-on VPN** row opens system settings (FR-VPN-09). |
| FR-AND-07 | **In-app updates**: update checks (enabled preference; auto check once per new app process; **Check now** always live); only non-prerelease GitHub releases; compare stable version with installed version; 512 KiB response cap; verify manifest metadata and asset name, platform, architecture, size and SHA-256; download to cache with progress; install via `PackageInstaller` session (`REQUEST_INSTALL_PACKAGES`), with user confirmation; result + `MY_PACKAGE_REPLACED` receivers; clean stale cache; gate concurrent installs; manual failures distinguish network/timeout, rate limit, unavailable release info, oversized response, invalid response; auto failures silent; raw backend errors never shown. |
| FR-AND-08 | **Zero Trust callback**: intent-filter for `com.cloudflare.warp://*.cloudflareaccess.com/auth` (and `/warp`); callback consumed once; cancel supported; assertion redacted in all logs. |
| FR-AND-09 | **App locale switch** independent of system locale: 21 languages + System (en, zh-CN, zh-HK, zh-TW, ja, ko, es, pt, fr, nl, tr, ru, fa, ar, de, id, it, pl, th, uk, vi); RTL; localized notification/tile/shortcut strings; localized country names and flags. |
| FR-AND-10 | **Clear all data** (About): confirmation; clears accounts (incl. Keystore secrets), scenes, settings (incl. hide-from-recents), chain configs, logs, update state; returns to onboarding. |
| FR-AND-11 | **Notification permission is optional**: the app works without it (the OS may suppress the FGS notification); no other notifications are sent. |
| FR-AND-12 | **No backup**: `allowBackup=false` + `dataExtractionRules` / `fullBackupContent=false` exclude all cloud backup and device transfer. |
| FR-AND-13 | **Own sockets never loop**: the app's own sockets (engine, updates, diagnostics) are excluded from its own VPN capture (via `protect()`/network binding). |

### 3.L UI & information architecture

| ID | Requirement |
|---|---|
| FR-UI-01 | **Navigation**: 4 root sections — **Home**, **Profiles**, **Proxy**, **Settings** — bottom navigation bar on phones; subpages hide the bottom bar; Back returns to section root; leaving an editor with unsaved changes asks first; choosing another section (or the same one again) returns to the root and first asks about unapplied edits. |
| FR-UI-02 | **Screens** (see §4): Onboarding, Home, Profiles (scenes), Accounts, Scene editor, Proxy, Chain proxy, VPN Gate editor, Exit region, Bypass settings, Per-app proxy, Advanced network settings, Diagnostics, Network Quality, Settings, About, Remove ads (Gora Pro). |
| FR-UI-03 | **Home layout**: account heading (opens Accounts), connection ring/status, exit-region row, session clock, traffic card (up/down), status card (Kill Switch, protocol or configured outputs, **Connection details**), scene switcher; banners: non-dismissible Zero Trust custom-endpoint risk, connection error with actions (FR-DIA-05). |
| FR-UI-04 | **Theme**: light / dark / system; Material 3; reduced-motion respected. |
| FR-UI-05 | **About**: version, non-affiliation & trademark notices, Cloudflare terms/privacy links, source-code link, bundled open-source licenses (license registry incl. Google Mobile Ads SDK / UMP), privacy disclosure (FR-MON-10), collapsed technical details (IPC API), **Clear all data** panel. |
| FR-UI-06 | **Language picker** lists System + 21 languages in the order given in FR-AND-09 (Chinese variants grouped); country strings localized. |
| FR-UI-07 | **Accessibility**: screen reader labels for controls, large text scaling, RTL mirroring, logical focus order, minimum touch targets. |

### 3.M Monetization — ads and "Remove ads" (Gora Pro)

**Model (fixed for this build):** Gora is free; the free tier shows **banner ads**; a one-time purchase
(**Gora Pro — Remove ads**) removes all ads permanently. **No other feature is gated.** Distribution is
sideloaded, so the purchase is **not** Google Play Billing: the user buys through an **external checkout**
(configurable URL) and receives a **license code** that the app verifies **offline** (Appendix C).

| ID | Requirement |
|---|---|
| FR-MON-01 | **Free-tier ads**: banner ads from Google Mobile Ads (AdMob) in designated slots only — an anchored adaptive banner at the bottom of **Home** content (above the bottom navigation) and at the bottom of the **Profiles** root list. **No ads** on Onboarding, Terms, Paywall, Diagnostics, Network Quality, any editor/subpage or system dialog; **no interstitials, no rewarded, no native ads, no video ads**. Slots collapse to zero height while loading, when unavailable, when consent is missing, or when the entitlement is active (no layout jump, no empty placeholder). |
| FR-MON-02 | **Consent (UMP)**: before any ad request, run Google User Messaging Platform (UMP) to obtain consent when required (EEA/UK/US state rules, or whenever the SDK reports a form is required); persist consent state. If consent is denied or not obtained, make **no ad requests**. Settings → **Privacy options** re-opens the UMP privacy form when required. |
| FR-MON-03 | **Ad SDK initialisation**: initialize the Mobile Ads SDK only after onboarding completes and consent permits; never during onboarding or before consent. Debug builds use Google's published **test ad unit IDs**; release IDs come from build config; the manifest carries the AdMob `com.google.android.gms.ads.APPLICATION_ID` meta-data. |
| FR-MON-04 | **Remove-ads entitlement**: a Keystore-sealed entitlement record (`remove_ads: true`, license id, source, activation time, code fingerprint) controls ad behaviour. When active: **no ad requests are made** and no ad slots render. Entitlement survives restart and app updates; never included in backups, diagnostics or config exports. |
| FR-MON-05 | **Remove ads (Gora Pro) purchase flow** (Settings → **Remove ads** → paywall screen): states the price, that it is a one-time purchase that removes all ads forever, and that every other feature is already free. Primary action **Continue to checkout** opens the configured external checkout URL (Paddle / Gumroad / Lemon Squeezy / Stripe Payment Link — build-config constant) in a Custom Tab; secondary action **I have a code** opens the activation field; a restore path re-verifies a re-entered code. The app never processes card data and embeds no store SDK. |
| FR-MON-06 | **License code activation**: input normalization (trim, strip whitespace); **offline Ed25519 verification** against the embedded public key; payload checks `v == 1`, `product == "remove_ads"`, bounded size, duplicate-key rejection (Appendix C). Success shows a thank-you state and enables FR-MON-04; failures show distinct localized messages for malformed code, bad signature, wrong product and unsupported version. The code is never logged; it is stored Keystore-sealed; the UI shows only its fingerprint (e.g. first 8 hex chars of SHA-256). |
| FR-MON-07 | **Optional online activation check**: if a validation endpoint URL is configured, `POST` the code fingerprint plus a random per-install device hash; `{"valid":true}` keeps the entitlement; network failure falls back to the offline result; an explicit `{"valid":false,"reason":"..."}` disables the entitlement with an explanation. **Offline verification alone is always sufficient to activate a valid code** — no mandatory server. |
| FR-MON-08 | **Entitlement state & Clear all data**: Settings shows the current state (**Free — ads shown** / **Gora Pro — ads removed**). **Clear all data** clears the local entitlement too; the user can re-activate with the same code offline. No entitlement state is written to backups. |
| FR-MON-09 | **Price/config**: checkout URL, price label, store name, ad unit IDs and the license public key are build-time config (`AppConfig` / `BuildConfig`), never hard-coded in widgets. Debug builds force test ad units; when no real checkout URL is configured the paywall shows a clearly labeled test state. |
| FR-MON-10 | **Privacy disclosure**: About / Privacy page names the ad SDK and consent SDK, what they may collect (Google's own disclosures), links to Google's privacy policy and the UMP privacy options, and states that tunnel traffic, credentials, profiles, endpoints, diagnostics and license codes are never sent to the ad SDK. |
| FR-MON-11 | **Ad UX rules**: ads never overlap or obscure the connect button, banners, dialogs or error banners; no ads while a connection is in an error state or while the paywall is open; no auto-refresh faster than the SDK default; ads never receive custom targeting from VPN/account state; ad loading never blocks the UI thread; slots collapse (FR-MON-01). |
| FR-MON-12 | **Analytics boundary**: the only third-party SDKs in this build are the ad and consent SDKs; no separate behavioral analytics SDK; event logging stays local. |

---

## 4. Screens & navigation (phone)

| Screen | Contents | Primary FRs |
|---|---|---|
| **Onboarding** | welcome, notifications permission, terms, account setup (register / license / import config.json) | FR-ONB-* |
| **Home** | account heading → Accounts; connection ring + status; exit region row → exit picker; session clock; traffic card; status card (Kill Switch, protocol/outputs, Connection details); scene row → scene switcher; risk/error banners; **banner ad slot at the bottom (free tier, collapses when Pro/unavailable)** | FR-UI-03, FR-VPN-04, FR-REG-01, FR-DIA-03, FR-MON-01 |
| **Profiles** | scene list, selected state, actions, restore previous/defaults, Manage accounts; scene editor; **banner ad slot at the bottom (free tier, collapses when Pro/unavailable)** | FR-SCN-*, FR-ACC-04, FR-MON-01 |
| **Accounts** (subpage) | account list, add / repair / rename / delete / set active; license actions; export config.json | FR-ACC-* |
| **Proxy** | Device traffic (VPN switch), SOCKS5 section, HTTP section (switches, listener address/port drafts, auth), Chain proxy summary + Manage, DNS leak warning, apply bar | FR-PRX-*, FR-CHN-01 |
| **Chain proxy** | source picker, per-source editors (OpenVPN, WireGuard, WARP via WireGuard, Proton VPN, VPN Gate, HTTP, SOCKS5), batch import, apply / apply and reconnect | FR-CHN-* |
| **VPN Gate editor** | directory, search, favorites, country, epoch request, used server | FR-CHN-06 |
| **Exit region** | exit country list, Smart/Manual, helper source, status | FR-REG-* |
| **Bypass settings** | custom DIRECT/REJECT/PROXY rules, Ads switch + Rule details, country presets + downloads | FR-RTE-* |
| **Per-app proxy** | 3 modes, per-mode app lists with icons, search, select visible | FR-AND-05 |
| **Advanced network settings** | endpoints (auto/custom, presets, edit), port/SNI, transport & L4, congestion control, multiplexed connections 1–8, TLS fingerprint, WARP DNS, QUIC blocking, WARP IP version, Zero Trust endpoints, ZT private CIDRs, Mesh inbound, routing limits, reset defaults | FR-TRN-*, FR-RTE-06, FR-ACC-03 |
| **Diagnostics** | standard/deep, timeline, export, copy | FR-DIA-01 |
| **Network Quality** | latency/loss/availability/queues, 60-s trends | FR-DIA-02 |
| **Settings** | Connection & protection (Auto-connect, Kill Switch, Always-on VPN, Advanced); Proxy & routing (Bypass settings, Per-app proxy); Tools (Network Quality, Diagnostics); Gora Pro (**Remove ads** status row → paywall, **Privacy options**); Application (Theme, Language, Start on boot, Hide from recents, Add Quick Settings tile, Check updates + Check now, About Gora) | FR-UI-01, FR-AND-*, FR-VPN-*, FR-MON-02/08 |
| **About** | notices, links, licenses, privacy disclosure (ad/consent SDK), IPC details, clear all data | FR-UI-05, FR-AND-10, FR-MON-10 |
| **Remove ads (Gora Pro)** | paywall: state (Free / Gora Pro), price, one-time note, **Continue to checkout**, **I have a code** activation field + errors, restore path, thank-you state, license fingerprint | FR-MON-05/06/08 |

---

## 5. Data model, config & persistence

### 5.1 Records (app-owned, schema versioned)

- **Profile (account)**: `id`, `provider` (`consumer` | `zero_trust`), display name, `device_id`, `access_token_ref` (secret), `endpoint_pin` (public key), assigned `ipv4`/`ipv6`, account type/entitlement, `team` (ZT), `auto_connect`, timestamps. Secrets referenced by id, not embedded.
- **Secret record** (Keystore-sealed): device private key (P-256/P-384), access token, license key, proxy password, chain secrets.
- **Network settings** (shared): endpoints (selection mode, ipv4, ipv6, port, sni, preset, subscription id), transport, L4, congestion control, multiplex count, TLS fingerprint, WARP DNS, direct DNS, QUIC block, WARP IP version, MTU, kill switch, auto_connect, routing rules, ads state, geo countries, per-app mode+lists, proxy listeners + auth ref, exit region, ZT private CIDRs/DNS, mesh inbound.
- **Scene**: `id`, `name`, bound profile id, endpoints, endpoint IP preference, transport, chain selection.
- **Route rule**: `id`, `kind` (`domain` | `cidr`), `target`, `action` (`direct` | `reject` | `proxy`), source (`user` | `ads` | `geo`).
- **Endpoint subscription**: `id`, `url`/source, tier, endpoints, probe results (in-memory ok), bound scenes.
- **Chain profile**: `id`, `source`, name, fields, encrypted secrets ref.
- **Entitlement (Gora Pro)**: `remove_ads` (bool), `license_id`, `source` (`license_code`), `activated_at`, `code_fingerprint`, `verified_at`, optional online-validation state. Keystore-sealed; never in backups/config exports.
- **Ad/consent state**: UMP consent status and ad-related preferences (not secret) stored locally by the consent layer.
- **Endpoint subscription / update / log records**: as above.

### 5.2 Persistence rules

- Config schema has an integer version. Migrations are **one-way** and atomic: write temp → fsync → rename; keep one backup of the previous schema file; a failed migration never destroys the original.
- Credentials/scenes/rules live in app-private storage (`noBackupFilesDir`-equivalent), excluded from backup.
- Secrets never appear in the profiles catalog JSON, logs, diagnostics, exported diagnostic bundles or crash messages.
- The entitlement record is Keystore-sealed; **Clear all data** removes it; it is never included in diagnostics, config.json exports or cloud backups.
- **Upstream `config.json` compatibility** (export fields, see Appendix B): `private_key` (base64 SEC1 DER), `endpoint_v4`, `endpoint_v6`, `endpoint_h2_v4`, `endpoint_h2_v6`, `endpoint_pub_key`, `id`, `access_token`, `ipv4`, `ipv6`, optional `zero_trust_team`.

---

## 6. Default values (normative)

| Setting | Default |
|---|---|
| Consumer endpoint selection | Automatic (existing configs keep Custom) |
| Saved custom endpoint IPv4 / IPv6 | `162.159.198.2` / `2606:4700:103::2` |
| Port / SNI | `443` / `speed.cloudflare.com` |
| Transport | Auto: HTTP/3, then HTTP/2 |
| HTTP/3 congestion control | `cubic`; `bbrv2`, `bbrv3` (experimental), `reno` selectable |
| MASQUE multiplexed connections | `1` (configurable 1–8) |
| QUIC UDP socket buffers | 2 MiB target send+receive on Android (OS-dependent) |
| TUN MTU | `1280` |
| Fallback DNS | `1.1.1.1`, `2606:4700:4700::1111` |
| SOCKS5 listener | `127.0.0.1:1080`, `[::1]:1080` |
| HTTP proxy listener | `127.0.0.1:8080`, `[::1]:8080` |
| Outputs enabled at start | VPN on, SOCKS5 on, HTTP on |
| Kill Switch / Auto-connect | off |
| Start on boot / Hide from recents | off |
| Proxy DNS | Remote (through tunnel) |
| Retry after failed WARP round | 1 s, indefinitely |
| Chain node retries | 1 s apart, started within 15 s |
| Physical event settling | 100 ms |
| Auto H2 start after H3 | 250 ms |
| Candidate limits | 14 total; H3 8; H2 10 |
| Candidate timeout | H3 8 s; H2 2 s |
| Alternate address family delay | 250 ms |
| H3 idle keepalive | 30 s |
| H2 PING interval | 5 s |
| ACK/PONG deadline | 4 × RTT, clamped 3–10 s |
| Scheduling-pause grace | 5 s |
| HTTP/SOCKS remote connect budget | 10 s of ready time |
| UDP idle timer | 60 s |
| Logs | INFO default, 7 days or 20 MiB cap |
| Update check response cap | 512 KiB |
| Ads (free tier) | on: anchored adaptive banner on Home + Profiles root only; no ads elsewhere |
| Ad SDK init | only after onboarding + UMP consent; Google test ad units in debug builds |
| Consent | UMP form shown whenever required, before any ad request; denial = no ad requests |
| Remove ads (Gora Pro) | one-time purchase; Ed25519 license code; offline verification required, online check optional |
| Checkout / price / ad units / public key | build-config constants (never in widgets) |

---

## 7. Android manifest, permissions & components

### 7.1 Permissions

| Permission | Purpose |
|---|---|
| `INTERNET` | tunnel, proxies, API calls, rule downloads, update checks |
| `ACCESS_NETWORK_STATE` | physical network monitoring / reconnect |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | persistent VPN/proxy foreground service (subtype property text: tunnel or local proxy service) |
| `POST_NOTIFICATIONS` | optional; only the persistent notification |
| `RECEIVE_BOOT_COMPLETED` | start-on-boot auto-connect |
| `REQUEST_INSTALL_PACKAGES` | in-app APK update installer |
| `QUERY_ALL_PACKAGES` | per-app proxy app picker |

Extra entries for monetization (added by the ad/consent SDKs; keep them):

| Declared / merged | Purpose |
|---|---|
| `com.google.android.gms.permission.AD_ID` | Advertising ID, used by the ad SDK only when consent permits |
| `<meta-data android:name="com.google.android.gms.ads.APPLICATION_ID" ...>` | AdMob application id (build config; Google's test app id in debug) |

`usesCleartextTraffic=false`; network security config allows cleartext only for an internal loopback probe host if needed. `allowBackup=false`; `dataExtractionRules` excludes everything. `supportsRtl=true`.
If Google Play services or the ad SDK is unavailable (no GMS devices), ad slots stay hidden and the app remains fully functional.

### 7.2 Components (phone only — **no** Leanback/TV)

| Component | Purpose |
|---|---|
| `MainActivity` (FlutterFragmentActivity) | Flutter host, channels, VPN consent, document pickers, Zero Trust deep link, shortcut intents, notification permission, add-tile request |
| `VpnService` (own process `:vpn`, `BIND_VPN_SERVICE`, `foregroundServiceType="specialUse"`) | the tunnel + engine + proxies |
| `TileService` (process `:vpn`, `BIND_QUICK_SETTINGS_TILE`, active+toggleable meta-data) | Quick Settings tile |
| `BootReceiver` (`BOOT_COMPLETED`) | start on boot |
| Update status / package-replaced receivers | in-app update lifecycle |
| `Application` class | UI-process cleanup hooks |

`<queries>` only for launcher intents (per-app list uses `QUERY_ALL_PACKAGES`).

---

## 8. Security & privacy requirements

| ID | Requirement |
|---|---|
| SEC-01 | **Mandatory server key verification**: the WARP server's public key MUST match the key registered for the account (endpoint pin). There is no setting or code path to skip it. A mismatch fails the connection. |
| SEC-02 | **Secret storage**: credentials in Android Keystore-sealed AES-GCM records; per-identity deletion wipes the secret; never written to plain files/logs/backups; zeroized in memory where practical. |
| SEC-03 | **Data boundaries**: no behavioral analytics of traffic/accounts; no automatic upload of diagnostics; diagnostics are generated locally and redacted; quality history in memory only; logs local and capped. Ads only via the consent-gated ad SDK (§3.M); the ad SDK never receives credentials, tokens, profile ids, endpoints, chain configs, traffic data or license codes. |
| SEC-04 | **Loopback by default**; optional proxy auth; warn on non-loopback binding. |
| SEC-05 | **No cleartext** for remote endpoints; TLS certificate validation enforced; DNS failures never downgrade to plaintext; `usesCleartextTraffic=false` + network security config. |
| SEC-06 | **Fail closed**: if protection state, server key, configuration or credentials cannot be confirmed, refuse the operation/traffic. |
| SEC-07 | **Reviewed crypto only**; no custom cryptographic primitives. Randomness from OS CSPRNG. |
| SEC-08 | **Untrusted input validation**: imported config.json, endpoint subscriptions, chain configs, GeoIP files and update packages are size-bounded, schema-checked, checksum-verified; never executed/parsed unsafely. |
| SEC-09 | **Update security**: manifest + asset metadata (name, platform, arch, size, SHA-256) verified before installation; mismatch is rejected; the release signing certificate is pinned. |
| SEC-10 | **IPC hygiene**: platform channels and Binder messages never carry credentials or user content; snapshot/events contain state only. |
| SEC-11 | **Sensitive UI**: copy actions for sensitive values use clear labels; no secrets in notifications, recents thumbnails, or crash/error messages. |
| SEC-12 | **Permissions minimal**: request only what the feature needs; notification permission optional; VPN consent only at connect. |
| SEC-13 | **Ad consent & policy**: honor UMP consent results; no ad request before consent where required; banner-only in the allowed slots; no ads in notifications, onboarding, paywall, diagnostics or error states; no interstitials/video/native ads; ad unit IDs and test mode per FR-MON-03/09. |
| SEC-14 | **License integrity**: license codes are verified with an Ed25519 signature against the pinned embedded public key (Appendix C); the payload is versioned and bounded; activation never trusts an invalid network response over a valid offline signature; entitlement is Keystore-sealed; codes are never logged and are sent to no server except an optional validation endpoint as a fingerprint. |
| SEC-15 | **Checkout safety**: the app only opens the configured external checkout URL (HTTPS, build constant) in a Custom Tab; no in-app card handling; no WebView HTML injection; no store SDK or Play Billing in this build. |

---

## 9. Non-functional requirements

| ID | Requirement |
|---|---|
| NFR-01 | **Reliability**: crash-safe journaled state; no half-written credentials; deterministic unit tests for policy logic; recovery from process death without losing accounts/settings. |
| NFR-02 | **Performance**: batched packet I/O, GSO, large socket buffers; avoid per-packet heap allocations in the hot path; UI smooth (no jank on status updates). |
| NFR-03 | **Battery**: no busy polling; network/timer-driven wakes; status sampling ~1 Hz; hidden/paused UI stops timers where possible. |
| NFR-04 | **Size**: arm64 APK target ≈ 20–25 MB (universal APK may be larger); strip release symbols; tree-shake Flutter icons. |
| NFR-05 | **Compatibility**: Android 8.0+ (API 26+); ABI-specific APKs `arm64-v8a`, `armeabi-v7a`, `x86_64` + universal; native libraries aligned for 16 KB page sizes (Android 15+). |
| NFR-06 | **i18n**: all user-facing strings localized in 21 languages; RTL support; no hard-coded English in UI beyond l10n keys. |
| NFR-07 | **Observability**: local capped logs + diagnostics; no network reporting. |
| NFR-08 | **Maintainability**: module boundaries per §2; no placeholder/TODO code in shipped paths; consistent style; `flutter analyze`, `cargo clippy`, `ktlint` clean. |
| NFR-09 | **Testing**: Rust unit/integration tests with mock HTTP server; Kotlin JVM tests for policy/state logic; Flutter widget tests for navigation/validation rules. |
| NFR-10 | **Graceful degradation**: missing feature capability → hide/disable the UI control, never crash. |
| NFR-11 | **Ads quality**: lazy/async SDK init, banner only, no blocking work on the UI thread, no layout shift, negligible battery impact; ad slots collapse when unavailable or when the entitlement is active. |
| NFR-12 | **Configurable builds**: `adsEnabled` flag, ad unit IDs, checkout URL, price and license public key come from build config so an ad-free build or a future Play build needs no code changes. |

---

## 10. Limits & expected failure behaviour (document in-app)

- In-app Kill Switch cannot protect traffic after the VPN process dies → instruct Android **Always-on VPN + Block connections without VPN**; VPN Gate terminal failures end the connection.
- Proxy-only mode has no system-wide kill switch.
- No bandwidth aggregation; some quality readings (HTTP/2 packet loss, PMTU) unavailable by design; diagnostics cannot detect leaks.
- Zero Trust enrollment, L4 mode, Proton guest verification are experimental; explain in UI.
- Apps using their own encrypted DNS hide hostnames → direct routing uses IP rules only.
- Bypassed apps (per-app) skip DNS, Ads and routing rules.
- Turning off all outputs keeps the WARP connection open but sends no app traffic through it.
- Backend error strings are never shown raw; map to localized messages with error codes.
- If Google Play services / the ad SDK is unavailable, ad slots stay hidden; the app stays fully functional (and ad-free on that device).
- License code activation works offline; online revocation only when a validation endpoint is configured.

---

## 11. Milestones & prompts

Build in order. Each milestone is one prompt in `AI-STUDIO-PROMPTS.md` (`P1`…`P16`). Definition of done: the listed deliverables exist, compile, pass their tests, and satisfy the referenced FR/SEC/NFR IDs.

| Milestone | Prompt | Scope | Primary IDs |
|---|---|---|---|
| **M0** | P1 | Repo skeleton: Flutter app (4 tabs), Android project (minSdk 26), Rust workspace + crates, JNI smoke (`nativeVersion`, `nativeCapabilities`), build scripts, `docs/ARCHITECTURE.md`, `PROGRESS.md`, `README.md` | §2, NFR-05/08 |
| **M1** | P2 | Engine core: config schema + atomic store, profile catalog, Consumer WARP registration client (P-256/P-384), license ops, Keystore secret store bridge, capabilities + snapshot, channel methods | FR-ACC-01/02/06/07/09, SEC-02/08 |
| **M2** | P3 | Transport: MASQUE HTTP/3 (quiche) + HTTP/2, CONNECT-IP capsules, candidate racing (auto endpoints), endpoint model/presets, TUN dataplane, connect/disconnect/snapshot/events | FR-TRN-01/02/03/06/10/11/15/16, FR-VPN-06 |
| **M3** | P4 | Android VPN service: `:vpn` process, VpnService + TUN, consent flow, foreground notification, control API, Kill Switch, route planner, recovery, start on boot receiver | FR-VPN-01..10, FR-AND-03, FR-AND-13 |
| **M4** | P5 | Local proxies: SOCKS5 + HTTP listeners, shared auth, DNS modes, draft/apply, exposure warning | FR-PRX-01..06, FR-ACC-08 |
| **M5** | P6 | Advanced network settings + transport options UI: endpoints (auto/custom/presets), port/SNI, transport, congestion control, multiplex 1–8, TLS fingerprints, IPv4-only, QUIC blocking, L4, WARP DNS | FR-TRN-04/05/07/08/09/12/13/14, FR-RTE-06, FR-UI-02 |
| **M6** | P7 | Routing/Ads/Geo/DNS: rule model + editor + live apply, Ads rules lifecycle, GeoIP/GeoSite downloads, direct DNS, chain DNS model, DNS leak warning | FR-RTE-01..08, FR-PRX-05 |
| **M7** | P8 | Accounts & transfer UI: Accounts subpage, register/repair/rename/delete/activate, license UI, config.json import/export, Zero Trust login flow + callback, endpoint subscriptions, prefs/settings persistence | FR-ACC-03/04/05/10, FR-TRN-05, FR-AND-08 |
| **M8** | P9 | Chain proxy: OpenVPN, WireGuard, WARP via WireGuard, Proton VPN, VPN Gate, HTTP, SOCKS5, batch import, chain retries/protection | FR-CHN-01..11, FR-TRN-16 (chain part) |
| **M9** | P10 | Exit region + Scenes: Smart verification, helper sources, picker UI; scene model, list, editor, actions, unsaved guards | FR-REG-01..04, FR-SCN-01..03 |
| **M10** | P11 | Diagnostics + Network Quality + logs + connection details + failure banners | FR-DIA-01..05 |
| **M11** | P12 | Android extras: Quick Settings tile, launcher shortcuts, hide from recents, per-app proxy (3 modes + app picker), always-on link, clear all data | FR-AND-01/02/04/05/06/10, FR-VPN-05 |
| **M12** | P13 | In-app updates: check, manifest/asset verification, download, PackageInstaller, receivers, error mapping | FR-AND-07, SEC-09 |
| **M13** | P14 | Onboarding, Settings, About, themes, 21 languages + RTL, accessibility polish | FR-ONB-01..07, FR-UI-01..07, FR-AND-09/11 |
| **M14** | P15 | **Monetization**: AdMob banner ads + UMP consent, ad slots, Remove-ads paywall, Ed25519 license-code verification, entitlement store, channel methods, privacy disclosure, tests | FR-MON-01..12, SEC-13..15, NFR-11/12, Appendix C |
| **M15** | P16 | Hardening, tests, release: security review, test plan execution, R8/size, 16 KB alignment, signing, SBOM/licenses, release manifest, ad/license config check | SEC-01..15, NFR-01..12 |

---

## 12. Acceptance checklist (run before v1.0)

**Accounts & secrets**
- [ ] Register Consumer WARP (Free) works end-to-end; account appears in Accounts and survives app restart.
- [ ] WARP+ license apply / copy / unbind works; invalid key shows a localized error; key never appears in logs.
- [ ] Zero Trust login round-trip via browser deep link returns to the app and enrolls; callback assertion appears in no log.
- [ ] `config.json` import adds/repairs; Consumer custom endpoints create a bound unselected scene; export asks confirmation and writes `config.json` with the fields from Appendix B.
- [ ] Keystore entries exist; wiping app data removes them; `adb backup` / cloud backup contains nothing.

**Tunnel**
- [ ] VPN connect asks consent once; cancel leaves Home disconnected; proxy-only never asks for consent.
- [ ] HTTP/3 is used when available, HTTP/2 fallback works when UDP/443 is blocked.
- [ ] Server-key mismatch fails the connection (test with a tampered pin) — no bypass exists.
- [ ] SOCKS5 and HTTP proxies work against the same WARP exit; auth rejects wrong password; non-loopback shows a warning.
- [ ] Kill Switch blocks traffic during connect/reconnect while the service runs; UI shows "Engages when connected" when disconnected.
- [ ] Network change (Wi-Fi ↔ mobile, airplane mode) recovers without user action and keeps listeners bound.
- [ ] Congestion control / multiplex / TLS fingerprint changes take effect on next connection only.

**Routing / DNS**
- [ ] DIRECT/REJECT/PROXY rules work per target; specificity precedence; 4096 limit enforced; new-flow apply without reconnect; existing stream keeps path.
- [ ] Ads switch prepares rules, status reflects loaded revision, manual update works, applies without reconnect.
- [ ] Country direct: downloads GeoIP/GeoSite, matches domains/IPs, unknown stays in tunnel.
- [ ] Direct DNS (system/DoH/DoT) works and never falls back to plaintext on failure.
- [ ] WARP DNS change reconnects; chain exit keeps its DNS policy.

**Chain**
- [ ] WireGuard import + exit works; WARP via WireGuard generates and connects; endpoint override + reset works.
- [ ] OpenVPN UDP and TCP profiles connect (at least a local test server).
- [ ] Proton sign-in (+ TOTP if possible) and guest verification window work; server list by city; switching works.
- [ ] VPN Gate directory/favorites/country work; terminal failure surfaces.
- [ ] HTTP and SOCKS5 upstream proxies work; explicit DIRECT rule still bypasses while chained.

**Exit region / scenes**
- [ ] Exit region picker shows countries; Smart verifies exit country and re-dials when different.
- [ ] Scene save/use/revert/restore/delete/duplicate all work; switching scene doesn't toggle global switches.

**Diagnostics**
- [ ] Standard + deep diagnostics; export is redacted; timeline populated; logs capped at 7 days/20 MiB.
- [ ] Network Quality shows latency/loss/availability/queues + 60 s trend; in-memory only.

**Android integration**
- [ ] Quick Settings tile: reflects real state; toggle works; tap during checking accepted; unreachable service opens app.
- [ ] Shortcuts Connect / Disconnect / Profiles work; labels localized.
- [ ] Start on boot reconnects active account after reboot.
- [ ] Hide from recents hides task card and persists; retry path works.
- [ ] Per-app proxy: all three modes verified with two probe apps (inside = WARP, outside = direct); mode lists independent; select visible works.
- [ ] In-app update: check, verify, download, installer prompt, post-install receiver.
- [ ] Onboarding 4 steps; notification permission optional; VPN consent only at connect.
- [ ] 21 languages selectable; RTL layout mirrors; large text usable.
- [ ] Clear all data resets everything and returns to onboarding.

**Monetization & consent**
- [ ] Free tier shows a banner ad on Home and Profiles only; no ads on onboarding, paywall, diagnostics, network quality, editors, dialogs or error states; no layout jump.
- [ ] Fresh install: no ad request before UMP consent; consent denied → no ad requests; **Privacy options** re-opens the UMP form when required.
- [ ] Debug build uses Google test ad units; release build uses the configured ad unit IDs.
- [ ] Paywall states the price + one-time nature; **Continue to checkout** opens the configured checkout URL in a Custom Tab; **I have a code** works.
- [ ] A valid test license code activates Gora Pro → ads stop, ad slots collapse, state persists across restart; invalid/wrong-product/expired codes show the right localized errors; the code never appears in logs.
- [ ] Tampered payload/signature rejected; optional online validation: unreachable server keeps the offline result; explicit `valid:false` disables the entitlement with an explanation.
- [ ] Clear all data removes the entitlement; re-entering the same code re-activates it offline.
- [ ] Ad SDK never receives credentials, profile ids, endpoints, traffic data or license codes (verify with a test harness / network log).
- [ ] No-Play-services device or ad SDK unavailable → ad slots hidden, app fully functional.

---

## 13. Local build, signing & release

### 13.1 Prerequisites
Flutter 3.x (with Android toolchain), Android SDK (compileSdk latest; minSdk 26) + NDK (r27+ for 16 KB pages), JDK 17, Rust stable + `cargo-ndk` + Android targets (`aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`).

### 13.2 Build commands
```
# Rust engine per ABI
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o app/android/app/src/main/jniLibs build --release

# Flutter
cd app
flutter pub get
flutter build apk --release --split-per-abi
flutter build apk --release            # universal
```

### 13.2.1 Monetization build config (set at build time, never hard-coded in widgets)
- AdMob: `ADMOB_APP_ID` + banner unit ID (Home, Profiles) — **debug defaults to Google's published test IDs** (e.g. test app id `ca-app-pub-3940256099942544~3347511713`, test adaptive banner `ca-app-pub-3940256099942544/9214589741` — verify current values on Google's docs); release uses your real IDs.
- `CHECKOUT_URL` (Paddle / Gumroad / Lemon Squeezy / Stripe Payment Link), `PRICE_LABEL`, `STORE_NAME`.
- `LICENSE_PUBLIC_KEY` (Ed25519 public key, base64, 32 bytes) and optional `LICENSE_CHECK_URL`.
- `ADS_ENABLED` build flag (false = ad-free build with no SDK init).
- Suggested: pass via `--dart-define` / Gradle properties and mirror into `BuildConfig` + `AndroidManifest` meta-data.

### 13.3 Signing & SBOM
- Release keystore kept out of the repo; sign with `apksigner`/Gradle signing config; publish certificate SHA-256 in release notes.
- **License keypair (Ed25519)**: generate offline; keep the private key out of the repo and CI; embed only the public key in the build. A non-shipped `tool/issue_license_code` script issues codes (Appendix C). Keep a debug-only test keypair for unit tests (clearly marked, never in release builds).
- Generate `SHA256SUMS`, per-release manifest (see §13.4), SBOM (CycloneDX) and license notices for third-party components (incl. Google Mobile Ads SDK, UMP).

### 13.4 Update manifest (define & freeze early, used by FR-AND-07)
Publish alongside the APK on your own release page/repo:
`release-manifest.json` with: `version`, `tag`, `published_at`, `notes_url`, `assets: [{ name, platform: "android", arch: "arm64-v8a|armeabi-v7a|x86_64|universal", size, sha256, url }]`.
The updater: fetch manifest + release JSON (≤512 KiB), compare stable version, pick asset by arch, download, verify size+SHA-256, then `PackageInstaller`. Reject anything mismatched.

### 13.5 Release checklist
- [ ] `flutter analyze`, Rust `clippy` + tests, Kotlin unit tests, `ktlint`.
- [ ] 16 KB page alignment check on `.so` files; stripped symbols archived separately.
- [ ] Proguard/R8 rules keep the JNI entry class (`@Keep` on all `NativeEngine` methods and channel handler classes) and the ad SDK's required rules.
- [ ] AdMob app id + real ad unit IDs configured (test IDs only in debug); UMP consent verified in a required region; license public key matches the issuing keypair; checkout URL set; price label correct.
- [ ] Privacy disclosure + license registry include AdMob, UMP; **Remove ads** copy is accurate (one-time, removes all ads, all features already free).
- [ ] `docs/` user guide: install, verify checksum, update, uninstall, recovery, per-app, always-on, **Remove ads / license activation**.
- [ ] No secrets in repo, build artifacts or logs (incl. license private key, ad account secrets); test the release APK with a clean device and a real test license code.

---

## 14. Glossary

- **MASQUE / CONNECT-IP** — IETF mechanism that carries IP packets inside HTTP/3 (or HTTP/2) `CONNECT` streams; used by WARP.
- **WARP** — Cloudflare's consumer VPN service; **Zero Trust** — Cloudflare's organization service the app supports experimentally.
- **Endpoint pin** — the WARP peer's public key registered for the account; must match the server key on every connection.
- **Profile / Account** — one WARP identity (consumer or Zero Trust) with its own credentials.
- **Scene** — a saved local connection setup (account binding, chain exit, endpoints, IP preference, transport).
- **Chain exit** — optional transport whose exit is reached through the WARP tunnel (OpenVPN, WireGuard, WARP-via-WG, Proton, VPN Gate, HTTP, SOCKS5).
- **GSO** — UDP segmentation offload; batches equal-size UDP datagrams into one syscall.
- **Kill Switch** — in-app traffic blocking while the tunnel is down/reconnecting (only while the VPN process runs).
- **Generation / epoch** — a version counter of network/session state; stale results are rejected.
- **Fail closed** — refuse an operation or traffic when safety conditions cannot be confirmed.
- **Gora Pro / Remove ads** — one-time entitlement (license code) that removes all ads; every other feature stays free.
- **License code** — Ed25519-signed, offline-verifiable token of the form `GORA1.<payload>.<signature>` (Appendix C).
- **UMP** — Google User Messaging Platform, the consent SDK used before any ad request.
- **AdMob** — Google Mobile Ads SDK, the only ad provider in this build.

---

## Appendix A — Feature coverage matrix (reference feature → this spec)

| Reference feature area | Where in this spec |
|---|---|
| Onboarding (4 steps, notifications only, terms, account setup, import) | FR-ONB-01…07 |
| Accounts (Consumer, WARP+, License Key, Zero Trust, multi-account, config.json, P-256/P-384, Keystore) | FR-ACC-01…10, Appendix B |
| Transport (H3/H2 auto, migration, PMTU, congestion, multiplex, TLS fingerprint, endpoints, presets, subscriptions, IPv4-only, QUIC block, L4, performance, continuous connection) | FR-TRN-01…16 |
| VPN/TUN, Kill Switch, recovery, per-app UID, notification, consent, auto-connect, start on boot, always-on | FR-VPN-01…10, FR-AND-03/06 |
| SOCKS5 / HTTP proxies, auth, DNS modes, leak warning | FR-PRX-01…06 |
| Routing DIRECT/REJECT/PROXY, Ads, GeoIP/GeoSite, direct DNS, WARP DNS, chain DNS | FR-RTE-01…08 |
| Chain proxy: OpenVPN, WireGuard, WARP-via-WG, Proton, VPN Gate, HTTP, SOCKS5, batch import | FR-CHN-01…11 |
| Exit region (Smart, helpers, manual) | FR-REG-01…04 |
| Scenes / Profiles | FR-SCN-01…03 |
| Diagnostics, Network Quality, timeline, connection details, logs, error actions | FR-DIA-01…05 |
| QS tile, shortcuts, boot, hide recents, per-app, always-on link, clear data, updates, ZT callback, locale, no backup | FR-AND-01…13 |
| Screens, themes, languages, About, accessibility | FR-UI-01…07 |
| Security & privacy (pin check, Keystore, data boundaries, loopback, fail-closed, validation, IPC hygiene, ad consent, license integrity) | SEC-01…15 |
| Non-functional (performance, battery, size, ABI, i18n, tests) | NFR-01…12 |
| **Monetization**: free-tier banner ads (AdMob), UMP consent, Remove-ads paywall, offline Ed25519 license code, entitlement storage | FR-MON-01…12, SEC-13…15, Appendix C |
| **Desktop-only features excluded** (system proxy, Cloudflare Tunnel hosting, Windows per-app routing, tray/keyboard shortcuts, background Agent) | §1.2 |
| **Android TV excluded** (Leanback, D-pad, TV text input) | §1.2 |

---

## Appendix B — Verified protocol facts (as observed in public open-source clients; re-verify before release)

> These notes exist so the AI generates working registration/MASQUE code instead of inventing API details. Treat the API as Cloudflare's and keep base URLs/configurable constants. Verify against the upstream open-source `usque`/`wgcf` references and Cloudflare's current WARP client behavior before shipping.

### B.1 Consumer WARP registration API
- API root: `https://api.cloudflareclient.com/` (fallback host: `https://api.devices.cloudflare.com/`; retry the same operation once on network error, 5xx or 429).
- API version segment: `v0a4471`; client version header: `CF-Client-Version: a-6.35-4471`; `User-Agent: WARP for Android`; `Content-Type: application/json; charset=UTF-8`.
- `POST /v0a4471/reg` — create registration. Body fields: `key` (base64 of a 32-byte placeholder WireGuard key), `install_id: ""`, `fcm_token: ""`, `tos` (RFC 3339 timestamp), `model` (device model string), `serial_number` (hex), `os_version: ""`, `key_type: "curve25519"`, `tunnel_type: "masque"` (or absent), `locale`. Response: `{ id, token, account: { account_type, warp_plus, premium_data, quota, license }, config: { peers: [{ public_key, endpoint: { v4, v6, host, ports } }], interface: { addresses: { v4, v6 } } } }`.
- MASQUE enrollment: `PATCH /v0a4471/reg/{device_id}` with `Authorization: Bearer <token>` and body `{ key: base64(SPKI DER of the device P-256/P-384 public key), key_type: "secp256r1" (label kept even for P-384), tunnel_type: "masque", name?: "<device name>" }`. Response has `config.peers[0].public_key` (this is the **endpoint pin** the server must present) and `config.interface.addresses.v4/v6` (assigned tunnel IPs).
- License: `PUT /v0a4471/reg/{device_id}/account` with `{ "license": "<key>" }`; unbind `DELETE /v0a4471/reg/{device_id}/account`; status `GET /v0a4471/reg/{device_id}/account`.
- Response limits: cap responses (≤1 MiB); validate every field; never trust `device_id` unsanitized (bounded ASCII graphic chars, ≤256 chars, not `.`/`..`, push as URL path segment).

### B.2 Zero Trust (experimental)
- Login URL: `https://<team>.cloudflareaccess.com/warp` (team normalized: trimmed, lowercase).
- Callback deep link: `com.cloudflare.warp://<team>.cloudflareaccess.com/warp?token=<assertion>` (also accept `/auth`).
- Use the assertion as `CF-Access-Jwt-Assertion` header for the organization registration call; redact the assertion everywhere; callback ≤64 KiB.
- Endpoint defaults after ZT enrollment: IPv4 in `162.159.197.0/24`, IPv6 in `2606:4700:102::/48`, port 443, SNI `zt-masque.cloudflareclient.com`.

### B.3 MASQUE transport
- **HTTP/3 CONNECT**: headers `:method CONNECT`, `:scheme https`, `:authority cloudflareaccess.com`, `:path /`, `:protocol cf-connect-ip`, `user-agent ""`, `capsule-protocol ?1`; capsules carry datagrams (`DATAGRAM_CAPSULE_TYPE`) per RFC 9484 / MASQUE.
- **HTTP/2 CONNECT**: `CONNECT https://cloudflareaccess.com/` with headers `user-agent ""`, `cf-connect-proto: cf-connect-ip`, `pq-enabled: false`.
- UDP payload handling: CONNECT-IP DATAGRAM capsules; IPv4 + IPv6 packets; MTU 1280.
- Default consumer SNI `speed.cloudflare.com:443`; default endpoint addresses `162.159.198.2` / `2606:4700:103::2`.
- Consumer L4 SNI: `consumer-masque-proxy.cloudflareclient.com`; Zero Trust L4 SNI: `zt-masque-proxy.cloudflareclient.com`.
- WARP via WireGuard registration uses `https://api.cloudflareclient.com/v0a5641/reg`.
- QUIC: `quiche` is a proven choice for this workload; enable datagrams, BBR/cubic/reno, connection migration; implement client-side keepalive as in §6.

### B.4 `config.json` (upstream `usque` compatibility)
Fields: `private_key` (base64 SEC1 DER of the device private key), `endpoint_v4`, `endpoint_v6`, `endpoint_h2_v4`, `endpoint_h2_v6`, `endpoint_pub_key` (PEM of the endpoint pin), `id` (device id), `access_token`, `ipv4`, `ipv6`, optional `zero_trust_team`. Two-space indent, trailing newline; import rejects non-objects, duplicate keys and trailing content, ignores unknown keys, accepts a UTF-8 BOM; max size bounded (e.g. 1 MiB). Export contains no license key.

---

## Appendix C — Gora Pro "Remove ads" license code (format & verification)

**Purpose:** an offline-verifiable one-time entitlement. No server is required to activate a valid code.

### C.1 Format

`GORA1.<payload_b64url>.<signature_b64url>`

- `GORA1` — literal prefix / format version.
- `payload_b64url` — base64url (unpadded) of UTF-8 JSON:
  `{"v":1,"id":"<uuid>","product":"remove_ads","iat":1735689600,"exp":null,"note":"optional"}`
  - required: `v` (integer 1), `id` (1–64 chars of `[A-Za-z0-9_-]`), `product` (`"remove_ads"`);
  - optional: `iat` (unix seconds), `exp` (`null` = lifetime, or unix seconds), `note` (≤120 chars, display-only).
- `signature_b64url` — Ed25519 signature (64 bytes) over the ASCII bytes `GORA1.<payload_b64url>` (prefix + dot + payload; does not include the signature part).
- Embedded build constant: Ed25519 **public key** (32 bytes, base64). The private key stays offline in the issuing tool and never ships in the app or the repo.

### C.2 Verification algorithm (app)

1. Normalize input: trim, strip whitespace/newlines; keep base64url case. Reject input longer than 4096 chars.
2. Split on `.` into exactly 3 parts; part 1 MUST be `GORA1`.
3. Base64url-decode the payload (unpadded; reject invalid); limit to 4 KiB; decode UTF-8.
4. Parse JSON rejecting duplicate keys and trailing content; require an object with `v == 1`, `product == "remove_ads"`, valid `id`; optional `iat`/`exp` integers.
5. Verify the Ed25519 signature over `GORA1.<payload_b64url>` with the pinned public key.
6. If `exp` is not null and `exp <= now` → `expired` error.
7. On success: store the entitlement (FR-MON-04) with `code_fingerprint = lower-hex(SHA-256(utf8(code)))[:16]`; show the thank-you state; never log the code.
8. Error codes (localized): `malformed`, `bad_signature`, `wrong_product`, `unsupported_version`, `expired`, `too_large`.

### C.3 Issuing tool (not shipped)

`tool/issue_license_code` (Rust or Python):

- reads the Ed25519 private key (32-byte seed) from a path/env outside the repo;
- generates `id` (UUID v4), `iat` (now), `exp` (null for lifetime), optional `note`;
- builds the payload JSON (sorted keys, compact), base64url-encodes it, signs, prints `GORA1.<payload>.<sig>`;
- also supports `--verify <code>` for support work.

### C.4 Tests (required)

Unit tests MUST include a **debug-only test keypair** (never used in release builds) and vectors for:

- valid lifetime code → success;
- valid code with future `exp` → success; past `exp` → `expired`;
- tampered payload (one byte changed) → `bad_signature`;
- wrong product → `wrong_product`;
- unknown prefix/version → `malformed` / `unsupported_version`;
- duplicate JSON keys, oversized payload, empty string, whitespace-wrapped valid code (normalization works).

### C.5 Optional online validation (FR-MON-07)

If `LICENSE_CHECK_URL` is configured:
`POST {"fingerprint":"<16 hex>","device":"<hash of a random per-install id + salt>"}` (UTF-8 JSON, ≤1 KiB, HTTPS only, 5 s timeout).
Response `{"valid":true}` → keep; `{"valid":false,"reason":"..."}` → disable the entitlement with an explanation; any network error/timeout/invalid response → keep the offline result.
The code itself is never sent. No other network traffic exists for monetization.

---

*End of specification.*

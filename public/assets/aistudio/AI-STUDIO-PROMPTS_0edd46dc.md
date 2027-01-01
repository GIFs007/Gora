# Google AI Studio Prompt Pack — `Gora` Android WARP MASQUE Client

This pack turns `MY-APP-SPEC.md` into a step-by-step build using **Google AI Studio (Gemini)**.

- **P0** — master prompt (paste once per chat, with the spec attached/read).
- **P1 – P16** — one prompt per milestone (M0 – M15). Paste them in order.
- **P17 – P19** — error-fix template, review template, planning prompt.

> App name: **Gora**; package id used throughout: `com.example.gora` (switch to your own reverse-domain id before release).
> Do not paste real credentials, license keys, ad-account secrets or real customer license codes into the chat.

---

## How to use this pack (read first)

1. **Model & settings** in Google AI Studio: choose the newest **Gemini Pro** model with the largest context window (1M tokens); temperature ≈ 0.2–0.4; keep "thinking" enabled if available.
2. **Attach the spec.** Start a new chat, attach `MY-APP-SPEC.md` with the file/paperclip control (or paste its whole text as the first message). Then paste **P0** in the next message. If the chat says the message is too long, paste the spec in 2–3 pieces and send `continue` after each.
3. **Go in order.** Paste **P1**, wait for the answer, save the files to your local repo using the `// path: …` header inside each code block, then do a quick local build. Then **P2**, and so on. Do not skip milestones — later prompts assume earlier files exist.
4. **Truncated answers.** If a reply stops mid-file, send: `Continue exactly where you stopped. Do not repeat files you already produced.`
5. **Build errors.** After each milestone, build locally (`flutter analyze`, `flutter test`, `cargo test`, `./gradlew testDebugUnitTest`) and paste the failure with **P17**.
6. **Long chats.** AI Studio has no persistent workspace. If answers get worse or the chat is very long, start a new chat: attach `MY-APP-SPEC.md` + `PROGRESS.md` (and the last milestone's key files, e.g. `docs/ARCHITECTURE.md`), say which milestone is done, and paste the next prompt.
7. **Keep a tracker.** Update `PROGRESS.md` after every milestone (the prompts ask the model to maintain it).
8. **AI Studio cannot compile or sign an APK.** You copy files into a local Flutter + Android SDK/NDK + Rust project and build with `flutter build apk` (see spec §13). AI Studio is your pair-programmer, not the build machine.
9. **Keep the app original.** Don't ask for the reference app's name, icons, translations or code dumps; the spec is written so you don't need them. Keep third-party license notices (spec §0).

### Prompt map

| Prompt | Milestone | What it produces |
|---|---|---|
| P0 | — | Master brief / behaviour rules (paste once per chat) |
| P1 | M0 | Project foundation (repo skeleton, 4-tab shell, JNI smoke, docs) |
| P2 | M1 | Engine core: config, profiles, Consumer WARP registration, Keystore secrets |
| P3 | M2 | MASQUE transport (H3/H2 CONNECT-IP), endpoint racing, TUN dataplane |
| P4 | M3 | Android VPN service, consent, notification, Kill Switch, recovery, boot |
| P5 | M4 | Local proxies: SOCKS5 + HTTP + auth + DNS modes + Proxy UI |
| P6 | M5 | Advanced network settings & transport options UI + engine wiring |
| P7 | M6 | Routing rules, Ads, GeoIP/GeoSite direct, DNS (direct/WARP/chain) |
| P8 | M7 | Accounts UI, config.json transfer, Zero Trust, endpoint subscriptions |
| P9 | M8 | Chain proxy: WG, WARP-via-WG, OpenVPN, Proton, VPN Gate, HTTP, SOCKS5 |
| P10 | M9 | WARP exit region + Scenes (Profiles) |
| P11 | M10 | Diagnostics, Network Quality, logs, connection details |
| P12 | M11 | Android extras: QS tile, shortcuts, hide recents, per-app proxy, clear data |
| P13 | M12 | In-app updates (check, verify, download, PackageInstaller) |
| P14 | M13 | Onboarding, Settings, About, themes, 21 languages, accessibility |
| P15 | M14 | Monetization: AdMob banner ads, UMP consent, Remove-ads paywall, Ed25519 license code, entitlement |
| P16 | M15 | Security hardening, tests, release build & artifacts |
| P17 | — | Build-error / fix template |
| P18 | — | Code-review template |
| P19 | — | Planning prompt (optional, before P1) |

---

## P0 — Master prompt (paste first, with `MY-APP-SPEC.md` attached)

```text
ROLE
You are a principal engineer (Android + Flutter + Rust) building an original Android application. I will give you milestones; you generate production-quality code, complete files, and concise verification steps.

PROJECT
Gora is an unofficial Android client compatible with Cloudflare WARP over MASQUE (CONNECT-IP). Target: Android phones only, Android 8.0+ (API 26+), sideloaded APK. Monetization: the free tier shows Google AdMob banner ads (consent-gated via Google UMP); a one-time "Remove ads" purchase ("Gora Pro") unlocks ad-free use through an offline-verified Ed25519 license code. No Google Play Billing. All other features are free. The build specification "MY-APP-SPEC.md" is attached to this chat — read it fully and treat it as the source of truth. Section numbers and requirement IDs (FR-*, SEC-*, NFR-*) refer to it.

STACK (fixed)
- Flutter (Dart 3) UI, Material 3.
- Kotlin Android platform layer: VpnService in a :vpn process, TileService, BootReceiver, Keystore-sealed secret store, PackageInstaller, per-app proxy.
- Rust engine over JNI: Tokio; quiche (or quinn + h3) for HTTP/3, h2 for HTTP/2, boringtun for WireGuard, OpenVPN 3 Core vendored.
- Google Mobile Ads SDK (AdMob) + User Messaging Platform (UMP) consent SDK; Google test ad units in debug builds only.
- Monetization: external checkout URL + Ed25519-signed license codes verified offline (spec Appendix C); no Play Billing.
- Config JSON with a schema version; secrets sealed with Android Keystore (AES-GCM).

TOP SECURITY RULES (never violate)
1. Mandatory WARP server public-key verification: a mismatch fails the connection; there is no skip option or setting.
2. Credentials live only in Android Keystore-sealed storage; never in logs, diagnostics, backups, channel messages or code comments.
3. Data boundaries: no behavioral analytics of traffic/accounts, no automatic diagnostic upload; local logs only (INFO default, 7 days / 20 MiB cap). The ad SDK must never receive credentials, tokens, profile ids, endpoints, chain configs, traffic data or license codes.
4. Local proxies listen on loopback by default; warn on non-loopback binding.
5. Fail closed: if a safety condition cannot be confirmed, refuse the operation or traffic.
6. Ads only after UMP consent (where required), banner-only on the allowed slots (Home + Profiles root), no ads on onboarding/paywall/diagnostics/error states, no ad requests while the "Remove ads" entitlement is active.
7. License codes are verified offline against the pinned Ed25519 public key; codes are never logged or sent to any server except as an optional fingerprint; the entitlement is stored Keystore-sealed.

OUTPUT CONTRACT (follow exactly)
- Produce complete, compiling-quality code. No "TODO", no pseudo-code, no ellipses.
- One fenced code block per file. The very first line inside the block is a path comment:
    Dart:   // path: app/lib/main.dart
    Kotlin: // path: app/android/app/src/main/kotlin/.../MainActivity.kt
    Rust:   // path: engine/crates/app-core/src/lib.rs
    XML/YAML/Markdown: <!-- path: ... -->  or  # path: ...
- Keep public API names stable across milestones. If an API must change, add an "API changes" section with old → new.
- Pin dependency versions you know are compatible; list them in a "Dependencies" section.
- End every response with exactly these three sections: **Files changed** (paths), **How to verify** (commands + manual checks), **Next milestone**.
- If the spec is ambiguous, pick the spec's default (spec §6) and state your choice under "Assumptions" — do not stop to ask unless it blocks you.
- Code comments and identifiers in English. All user-facing strings go through the localization layer.

FIRST STEP
Read the attached MY-APP-SPEC.md. Then reply with a ≤10-bullet acknowledgement: (a) target platform, stack and monetization model, (b) all 7 security rules, (c) your proposed module boundaries, (d) what you will generate for Milestone 0 when I send "P1". Do not generate code yet.
```

---

## P1 — Milestone 0: project foundation

```text
TASK — Milestone 0 (P1): project foundation.

Using MY-APP-SPEC.md (sections 2, 7, 13, NFR-05/08), deliver the complete buildable skeleton:

1. Flutter app in app/: pubspec.yaml; lib/main.dart; lib/app.dart; Material 3 theme (light/dark/system); a 4-tab shell — Home, Profiles, Proxy, Settings — with minimal starter screens (no business logic); localization scaffolding with English strings and a LocalePreference enum containing all 21 languages + system (FR-AND-09).
2. Android project in app/android/: Kotlin DSL Gradle; minSdk 26; application id com.example.gora; app label "Gora"; abiFilters arm64-v8a/armeabi-v7a/x86_64; MainActivity (FlutterFragmentActivity) with a MethodChannel "com.example.gora/engine" exposing getCapabilities and an EventChannel "com.example.gora/engine_events"; NativeEngine Kotlin object that loads the native library; AndroidManifest implementing spec §7.1 and only the components implemented so far (no TV entries, no backup; ad SDK entries are added in P15).
3. Rust workspace in engine/ with crates app-core, transport, engine, chain, geo, platform-android, update — compiling stubs with module docs. In platform-android: JNI functions nativeVersion(): String and nativeCapabilities(): String that returns the JSON capability object from spec §2.5 with all booleans false and arrays empty.
4. Build scripts in tool/: build_engine_android.sh (cargo-ndk for the three ABIs) and README snippets for flutter build apk --debug.
5. docs/ARCHITECTURE.md: process model, module boundaries, channel/control contract (spec §2.4), threading & lifecycle rules (spec §2.6), and a text data-flow diagram.
6. PROGRESS.md: checklist table for milestones M0–M15 (milestone, prompt, done, notes).
7. README.md: prerequisites (Flutter 3.x, Android SDK/NDK r27+, Rust + cargo-ndk + Android targets, JDK 17) and first-build steps.

Constraints: no feature logic; no placeholder comments inside generated files; everything must compile.
Acceptance: flutter analyze is clean; flutter build apk --debug succeeds; cargo check --workspace succeeds; the app shows 4 tabs and displays the version string from nativeVersion() plus the capabilities JSON.
```

---

## P2 — Milestone 1: engine core (config, profiles, Consumer WARP registration, Keystore secrets)

```text
TASK — Milestone 1 (P2): engine core — configuration, profiles, Consumer WARP identity, secret storage.

Using MY-APP-SPEC.md (FR-ACC-01/02/06/07/09, FR-ACC-10, §5, §6, SEC-02/08, Appendix B.1):

1. Rust crate app-core: typed Settings / Profile / Scene / RoutingRule records with serde; SCHEMA_VERSION constant; one-way migration scaffolding; atomic JSON store (temp + fsync + rename, one backup); validation helpers.
2. Rust registration client (rustls/reqwest or hyper): Consumer WARP registration exactly per Appendix B.1 — generate P-256 (default) or P-384 device key pair; POST /v0a4471/reg with the registration body; parse id, token, account entitlement (type/warp_plus/premium_data/quota), peer public_key (endpoint pin), assigned IPv4/IPv6; PATCH /v0a4471/reg/{id} enrollment with base64 SPKI DER key, key_type "secp256r1", tunnel_type "masque", optional name; PUT/DELETE/GET /v0a4471/reg/{id}/account for license bind/unbind/status; fallback host retry (one retry on network error, 5xx, 429); 1 MiB response cap; explicit error enum. Unit tests with a local mock HTTP server: success, license errors, 4xx/5xx, malformed JSON, oversize, retry on fallback.
3. Kotlin secret store: AndroidKeystore AES-GCM key; encrypted per-identity blobs in an app-private file; atomic write; operations put / getVerified / delete / deleteIdentity / clearAll; a small, stable JNI-facing bridge. JVM-test the pure policy parts.
4. Engine state + channel methods: getCapabilities (report TRUE only for capabilities whose code actually exists; spec §2.5), snapshot, registerConsumerWarp, registerConsumerWarpWithLicense, updateLicenseKey, copyLicenseKey, unbindLicenseKey, listProfiles / upsertProfile / renameProfile / deleteProfile / setActiveProfile, validateWarpSecret. Persist profile catalog without secrets (secrets referenced by profile id).
5. Update PROGRESS.md.

Constraints: never log or serialize secrets outside the sealed store; zeroize secret buffers where practical; strict validation of every API response (SEC-08).
Acceptance: a manual registration against the real API stores a profile whose endpoint pin and assigned IPv4/IPv6 match the response; the app lists it after restart; deleting the profile deletes its Keystore entry; all tests pass.
```

---

## P3 — Milestone 2: MASQUE transport + TUN dataplane

```text
TASK — Milestone 2 (P3): MASQUE transport (HTTP/3 + HTTP/2) and TUN dataplane.

Using MY-APP-SPEC.md (FR-TRN-01/02/03/06/10/11/15/16, FR-VPN-06, §2.6, §6, SEC-01, Appendix B.3):

1. Rust crate transport:
   - QUIC/HTTP-3 client (quiche) opening a CONNECT stream with :method CONNECT, :scheme https, :authority cloudflareaccess.com, :path /, :protocol cf-connect-ip, user-agent "", capsule-protocol ?1; DATAGRAM capsule framing per RFC 9484/MASQUE; peer certificate/public-key MUST equal the profile's endpoint pin (SEC-01) — mismatch fails the connection.
   - HTTP/2 CONNECT fallback: CONNECT https://cloudflareaccess.com/ with headers user-agent "", cf-connect-proto: cf-connect-ip, pq-enabled: false; same pin verification.
   - Keepalive/idle defaults from spec §6 (H3 idle 30 s, H2 PING 5 s, ACK/PONG 4×RTT clamped 3–10 s).
2. Endpoint model with defaults from §6 and modes Automatic (race candidates) / Custom; candidate limits and timeouts from FR-TRN-06/16 (14 total, H3 8, H2 10; 8 s/2 s; 250 ms alternate-family delay); endpoint presets list incl. built-in IPv6 presets; no persistent winner cache.
3. Engine runtime: start with a TUN file descriptor + profile → CONNECT-IP carrying IPv4/IPv6 packets; batched send/recv (sendmmsg/recvmmsg), UDP GSO where available, 2 MiB socket buffers; phase snapshot model (preparing, connectingH3, connectingH2, connected, degraded, reconnecting, disconnecting, error) + event emission; full continuous-connection loop (retry 1 s, cancellable intent, generation/epoch guard, network-change re-selection).
4. Implement PMTU probing state machine (automatic PMTU) and QUIC migration hooks with unit tests for their policy logic.
5. JNI: nativeStart(tunFd, profileJson, secretBytes, ...), nativeStop, nativeStatus/snapshot retrieval, nativeReportEvent.
6. Tests: capsule round-trip, candidate ordering/timeouts, pin mismatch rejection, keepalive scheduling, phase transitions.

Acceptance: with a registered profile the engine connects over H3 when UDP/443 is allowed and falls back to H2 when it is blocked; packets flow through TUN; a tampered pin fails the connection; phase events reach the UI.
```

---

## P4 — Milestone 3: Android VPN service + tunnel lifecycle

```text
TASK — Milestone 3 (P4): Android VPN service, consent, notification, Kill Switch, recovery, boot start.

Using MY-APP-SPEC.md (FR-VPN-01..10, FR-AND-03, FR-AND-13, §2.4, §6, §7):

1. AppVpnService in a dedicated :vpn process: foreground service type specialUse with the required subtype property and BIND_VPN_SERVICE; persistent notification on channel "app_vpn" (low importance, no badge, fixed ID) with localized phase text from the snapshot; tapping opens the app.
2. TUN builder: MTU 1280; IPv4/IPv6 addresses from the profile; routes and DNS from a VpnRoutePlanner (pure Kotlin, JVM-testable); allowed/disallowed packages from the per-app mode (default: all apps).
3. Consent flow: VpnService.prepare only when a connection needs VPN output; queue concurrent requests; cancel → stays disconnected; detect revoked consent; proxy-only connections never call prepare.
4. Binder/Messenger control API: snapshot subscribe, register/unregister events, events, clear-all-data, tile snapshot/toggle; intents ACTION_CONNECT / ACTION_DISCONNECT / ACTION_TOGGLE / ACTION_CONTROL with EXTRA_PROFILE_JSON (use a large-payload helper so big profile JSON never hits the Binder limit); Kotlin VpnControlClient used by MainActivity.
5. Kill Switch state machine (FR-VPN-04) wired into the engine packet policy: block non-DIRECT/REJECT traffic during connecting/reconnecting/chain switching while the service runs; expose UI state ("Engages when connected" / "Inactive" / active); never claim protection after the process dies.
6. Recovery modules: physical network monitor (~1 s reconcile; skip restricted networks; on Android 9+ skip standby paths until allowed), binding outbound sockets to the underlying physical network, TUN restart policy, CONNECT-IP recovery, session network recovery; listeners stay bound during outages.
7. BootReceiver + BootConnectPolicy + "Start on boot" preference: BOOT_COMPLETED + user unlocked → connect active account's profile within an 8 s budget; no late start after timeout.
8. Ensure the app's own sockets never pass through its own VPN (protect()/bindNetwork).
9. JVM unit tests: consent queue, route planner, boot policy, kill-switch transitions, control-message routing.

Acceptance: Home Connect brings up a working VPN; notification tracks the phase; Kill Switch blocks during reconnect; Wi-Fi ↔ mobile and airplane-mode changes recover automatically; Start on boot reconnects after reboot when enabled; nothing crashes when the UI process is killed.
```

---

## P5 — Milestone 4: local proxies (SOCKS5 + HTTP)

```text
TASK — Milestone 4 (P5): local proxy outputs — SOCKS5, HTTP, shared auth, Proxy page.

Using MY-APP-SPEC.md (FR-PRX-01..06, FR-ACC-08, §4, §6):

1. Rust engine::proxy:
   - SOCKS5 listener: no-auth and RFC 1929 username/password; TCP CONNECT and UDP ASSOCIATE; IPv4/IPv6; DNS modes remote (default) / configured servers / system.
   - HTTP proxy listener: plain HTTP and CONNECT; Basic auth; correct status codes; CONNECT to arbitrary hosts.
   - Both share the WARP connection and exit with the VPN; enable/disable at runtime without touching the tunnel.
2. Loopback defaults (127.0.0.1:1080 / [::1]:1080 and 127.0.0.1:8080 / [::1]:8080); address/port validation; non-loopback binding sets an exposure warning state.
3. Shared proxy credentials: username/password stored via the Keystore secret store; updateProxyAuth flow with set / replace / clear and validation; reject wrong credentials; never log the password.
4. Draft/apply lifecycle for listener address/port (FR-PRX-04) with field errors; immediate enable/disable switches.
5. Flutter Proxy page: Device traffic (VPN switch), SOCKS5 section, HTTP section (switches, listener address/port drafts, apply bar), proxy auth dialog, DNS leak warning banner (FR-PRX-05).
6. Tests: SOCKS5 handshake/auth/connect/UDP-associate, HTTP CONNECT + auth, DNS mode selection, draft/apply state machine (Rust tests + Flutter widget tests).

Acceptance: curl --socks5 127.0.0.1:1080 and curl -x http://127.0.0.1:8080 both exit through WARP; wrong password is rejected; disabling one output keeps the other running; proxy-only mode never requests VPN consent.
```

---

## P6 — Milestone 5: advanced network settings & transport options

```text
TASK — Milestone 5 (P6): Advanced network settings screen and transport options.

Using MY-APP-SPEC.md (FR-TRN-04/05/07/08/09/12/13/14, FR-RTE-06 UI entry, FR-UI-02, §6):

1. Advanced network settings (Flutter) wired to engine commands:
   - Endpoint selection Automatic / Custom; IPv4, IPv6, port, SNI fields with validation (defaults §6); endpoint presets picker; Zero Trust endpoint editing behind a red fullscreen warning + acknowledgement; Reset stages registered addresses.
   - Endpoint subscriptions UI: add/edit/remove subscription URL; list matched endpoints (tier Free/WARP+/Zero Trust); real handshake-latency probe; bind subscription to scenes; localized errors.
   - Transport: Auto / HTTP3 only / HTTP2 only; experimental L4 toggle with explanation ("Auto never selects L4; without an OpenVPN TCP chain UDP is not forwarded"); congestion control selector (cubic/bbrv2/bbrv3/reno) with "applies on next connection" copy; multiplexed connections 1–8 (reconnect note); TLS fingerprint selector + "require hybrid key exchange" toggle; WARP exit IP version Auto / IPv4-only; "Disable application QUIC" toggle; WARP DNS mode Plain / DoH / DoT with validation and reconnect note.
2. Engine wiring for every setting: persistence + application rule (live now / next connection / requires reconnect), with apply results returned to the UI. Values must match §6 defaults; "Reset defaults" resets the draft only.
3. Engine implementation for the settings whose logic is not yet present: congestion control selection, multiplexed connection count, TLS fingerprints + hybrid KEX requirement, IPv4-only exit with "IPvX unavailable" notice, application QUIC blocking (tunneled UDP/443; GEO-direct exempt; live policy update), L4 mode skeleton, WARP DNS change → reconnect.
4. Tests: validation rules; settings persistence; apply/reconnect prompts (widget tests); Rust tests for QUIC-block policy and IPv4-only selection.

Acceptance: every control persists across restart; HTTP2-only/HTTP3-only observable in diagnostics; congestion/multiplex/TLS/QUIC-block/IPv4-only behave as documented; a subscription probe returns a real latency or a clear error; WARP DNS change reconnects.
```

---

## P7 — Milestone 6: routing, Ads, Geo direct, DNS

```text
TASK — Milestone 6 (P7): routing rules, Ads blocking, country direct routing, DNS.

Using MY-APP-SPEC.md (FR-RTE-01..08, FR-PRX-05, FR-UI-02):

1. Rust router: matcher for domain (exact/suffix) and CIDR (v4/v6) targets with actions DIRECT / REJECT / PROXY; most-specific-wins precedence plus explanation data for overlaps; conflict detection; limits 4096 rules per kind and max target bytes; hot traffic policy so rule edits apply to NEW flows without reconnecting (existing TCP/CONNECT streams and active UDP targets keep their path); apply result reporting pending/failed rules by target.
2. Ads: independent switch; rule preparation/download with checksum validation on enable; 7-day periodic check, 1 h retry after failure, deadlines persisted across restarts; manual update; Rule details (status, loaded revision, source, timestamps); applies to new requests without reconnect; first failure = visibly not ready + Retry.
3. Geo direct: per-country GeoIP download (checksummed) + shared GeoSite catalog; per-country artifact handling; matcher uses domain rules when the hostname is visible else IP rules; unknown destinations stay in the tunnel; downloads while disconnected respect Android Lockdown / Kill Switch.
4. DNS: direct DNS resolver (Current network / DoH full URL / DoT name+port; strict validation; never falls back to plaintext); WARP DNS (Plain/DoH/DoT; change reconnects an established session); chain DNS defaults (verified Cloudflare DoH through HTTP/SOCKS exits; TCP DNS otherwise; UDP/53 apps → TCP to resolver; no physical fallback).
5. UI: Bypass settings screen (rule list, editor with action-scoped bulk paste and per-line errors, apply bar, Ads switch + status, Rule details, country presets with download states); DNS fields in Advanced; DNS leak warning on Proxy.
6. Tests: precedence/conflicts/limits; Ads lifecycle timers; DNS validation; widget tests for editor errors and apply bar.

Acceptance: DIRECT bypasses the tunnel, REJECT blocks, PROXY forces it; enabling Ads loads rules and blocks new requests; country direct works after download; DoH/DoT inputs validated; WARP DNS change reconnects; live rule edits do not reconnect.
```

---

## P8 — Milestone 7: accounts UI, config.json transfer, Zero Trust, subscriptions

```text
TASK — Milestone 7 (P8): Accounts subpage, config.json import/export, Zero Trust, endpoint subscriptions.

Using MY-APP-SPEC.md (FR-ACC-03/04/05/10, FR-TRN-05, FR-AND-08, §5, Appendix B.2/B.4):

1. Accounts subpage under Profiles (list, add, repair, rename, delete, set active) + Home account heading shortcut; add-account flow with methods: register Consumer (optional License Key), Zero Trust sign-in, Import config.json; repair locks the account kind and pre-fills the team name.
2. config.json import/export exactly per FR-ACC-05 and Appendix B.4:
   - SAF picker; show the file name only; bytes stay in memory until confirm/close and are discarded; size cap; reject non-objects, duplicate keys, trailing content; accept UTF-8 BOM; ignore unknown keys.
   - Consumer: non-default file endpoints → a new UNSELECTED scene bound to the account; a notice names the saved scene; scene-library-full warning.
   - Zero Trust: file endpoints apply to that account only; team name required; missing organization → import not offered.
   - Export: confirmation first (separate Consumer / Zero Trust wording), then save dialog suggesting config.json, overwrite confirmation, plaintext note.
3. Zero Trust: team input → browser login https://<team>.cloudflareaccess.com/warp → MainActivity intent-filter for com.cloudflare.warp://*.cloudflareaccess.com/auth and /warp → beginZeroTrustLogin / consumeZeroTrustCallback / cancelZeroTrustLogin; assertion redacted everywhere; experimental warning; endpoint defaults (zt-masque.cloudflareclient.com:443, 162.159.197.x / 2606:4700:102::); localized error codes.
4. Endpoint subscriptions engine (if not completed in M5): HTTPS plain-text list fetch, tier matching (Free / WARP+ / Zero Trust), domain endpoints, real probe, scene binding, list validation errors.
5. Metadata mutations atomic; interrupted identity operations surface as "Check result" / "Continue with saved account".
6. Tests: import/export dialog flows (widget tests); callback intent handling (JVM); parse rejection cases (Rust); export contents have no license key.

Acceptance: all account flows work; export → import round-trips and stays compatible with the upstream usque config.json format; ZT callback is consumed once; an import never clobbers working accounts.
```

---

## P9 — Milestone 8: chain proxy

```text
TASK — Milestone 8 (P9): chain proxy — WireGuard, WARP via WireGuard, OpenVPN, Proton VPN, VPN Gate, HTTP, SOCKS5.

Using MY-APP-SPEC.md (FR-CHN-01..11, FR-TRN-16 chain timing, FR-DIA-05, §4, §6):

1. Chain page + engine state machine: off by default; source list with status/summary; selecting a source edits the draft; Apply changes / Apply and reconnect; the outer MASQUE tunnel is always established first; explicit DIRECT rules still apply; VPN/SOCKS5/HTTP share the exit; chain DNS policy; failure surfacing in the main status.
2. WireGuard (boringtun): import/paste config; encrypted storage; connect after the outer tunnel; retries 1 s apart started within 15 s.
3. WARP via WireGuard: generate a new free identity via https://api.cloudflareclient.com/v0a5641/reg through the MASQUE tunnel; import/paste config; select a config (also enables the chain in the draft); Endpoint IP (v4/v6 literal) + Port (1–65535) override with Reset; never rewrite the original config.
4. OpenVPN 3 Core (vendored, MPL-2.0): import .ovpn/bundles; UDP + TCP; multi-endpoint profiles; encrypted storage; license notices screen.
5. HTTP upstream proxy and SOCKS5 upstream proxy: address/port, optional auth, verified Cloudflare DoH DNS by default through the proxy.
6. VPN Gate: directory fetch/parse, search, favorites, country filter, epoch request, TCP transport; show used server; terminal failure ends the connection; notices page.
7. Proton VPN (native): sign-in (incl. TOTP 2FA), guest registration with an in-app human-verification window (WebView; route through an authenticated loopback proxy), server list browse by city, server switching, token refresh, revoke owned sessions; WireGuard exit WARP → Proton → Internet; WARP account fallback.
8. Chain profiles: single + batch import; encrypted secrets; per-source editor screens.
9. Tests: per-source config parsing/validation; encryption round-trip; retry policy; widget tests for editors and apply bar.

Acceptance: WireGuard, WARP-via-WG, HTTP, SOCKS5 and VPN Gate verified live; OpenVPN verified against a local server; Proton sign-in and server list work (guest verification if an account is available); a failed chain never leaks traffic.
```

---

## P10 — Milestone 9: WARP exit region + Scenes

```text
TASK — Milestone 9 (P10): WARP exit region and Scenes (Profiles).

Using MY-APP-SPEC.md (FR-REG-01..04, FR-SCN-01..03, FR-UI-03):

1. Exit region engine: choose an exit country; Smart mode combines eligible servers of all ready accounts (each logical server once; helper sources: built-in IPv6 presets, Proton VPN, VPN Gate); helper connects over temporary MASQUE, the final WARP exit country is verified, and the connection re-dials through another server when it differs; Manual mode picks a helper server and shows its observed country; attempt/time-left state and error mapping; after failure name the saved choice, not the failed exit.
2. Exit region UI: Home chip beside the session clock + row; picker screen (countries, Smart/Manual, helper source/server, observed location, saved target, retry states).
3. Scenes: model + store (atomic, recoverable); Profiles list screen with state badges (Selected, Modified, Applied, pending/failed/unconfirmed + refresh), actions Use scene / Edit / Duplicate / Delete / Update from current settings / Revert to scene / Restore previous settings / Restore default settings; library size limit error; unsaved-change guards; scene editor screen (name, bound account, chain exit, endpoints/IP preference, transport).
4. Scene switching never toggles global switches (VPN/SOCKS5/HTTP, routing, DNS); saving a scene never changes the running connection; saved and applied states stay distinct; applying asks for confirmation where the app's policy requires it.
5. Tests: exit-region state machine; scene store recovery; widget tests for list states, editor and unsaved guard.

Acceptance: picking a country results in a connection exiting there (verify via exit IP/trace); Smart re-dials when the exit differs; all scene actions behave; switching a scene changes connection settings only after the confirmation flow.
```

---

## P11 — Milestone 10: diagnostics, network quality, logs, connection details

```text
TASK — Milestone 10 (P11): diagnostics, Network Quality, logs, connection details, failure banners.

Using MY-APP-SPEC.md (FR-DIA-01..05, FR-UI-03):

1. Engine diagnostics: check catalogue (IDs, groups, Standard vs Deep); Standard reads local state only; Deep sends test requests only after explicit confirmation; run/cancel; result model; connection timeline events; redaction pass; diagnostic bundle builder (text/JSON, bounded size); export through the system document picker (SAF) with suggested filename.
2. Network quality: availability, latency, packet-loss, queue and throughput counters; 60-second in-memory trend ring buffer; ~1 s sampling; no probes started by the view; gaps and unavailable/paused/disconnected readings labeled explicitly.
3. Log store: local rotating log (INFO default; 7 days / 20 MiB caps), redaction, export through diagnostics.
4. Home connection details: selectable exit IPv4/IPv6, enabled interfaces, protocol while connected, session clock; "Not detected yet" and "—" states.
5. UI: Diagnostics screen (checks, grouped results, timeline, copy, export); Network Quality screen (readings + 60 s trend charts); connection-failure banner with "Start diagnostics" (opens Diagnostics inside Settings and starts a Standard run) and "Choose another exit" when the exit failed; raw backend errors never displayed.
6. Tests: redaction (secrets never appear in exports/logs/diagnostics), ring-buffer time math, diagnostics state machine; widget tests for both screens and the failure banner.

Acceptance: Standard and Deep diagnostics run; the export file is redacted; Network Quality updates for 60 s; logs respect caps; failure banner actions work.
```

---

## P12 — Milestone 11: Android platform extras

```text
TASK — Milestone 11 (P12): Quick Settings tile, launcher shortcuts, hide from recents, per-app proxy, Always-on link, Clear all data.

Using MY-APP-SPEC.md (FR-AND-01/02/04/05/06/10, FR-VPN-05, §7):

1. Quick Settings tile (process :vpn, BIND_QUICK_SETTINGS_TILE, active + toggleable meta-data): onStartListening asks the VPN service for a snapshot; tapping toggles the VPN frontend without starting Flutter; shows checking/working states; taps during those states accepted (1 s debounce); service unreachable → open the app; Settings → "Add Quick Settings tile" via StatusBarManager.requestAddTileService; localized tile label.
2. Dynamic shortcuts: Connect / Disconnect / Profiles via ShortcutManager (localized short/long labels, app icon); MainActivity handles the shortcut intents (CLEAR_TOP | SINGLE_TOP).
3. Hide from recent tasks: Settings toggle + controller; hides the task card immediately; persists; on failure show Retry; reset by Clear all data; does not change launcher icon, notification or connection.
4. Per-app proxy: three modes (All apps use the VPN / Proxy only selected apps / Bypass selected apps) each with its own list; installed-app enumeration with icons (QUERY_ALL_PACKAGES; exclude the app itself); search; "Select visible"; shared across accounts; wired into VpnService.Builder (FR-VPN-05); explanatory copy incl. interaction with Block connections without VPN.
5. Always-on VPN row opens Settings.ACTION_VPN_SETTINGS.
6. Clear all data: confirmation; clears Keystore secrets, profiles, scenes, settings (incl. hide-from-recents), chain configs, logs, update state; returns to onboarding.
7. Tests: tile state machine, tile control policy, per-app mode↔VPN list policy, recents controller policy (JVM tests); per-app screen (widget tests).

Acceptance: the tile toggles without opening the app and reflects real state; shortcuts work; task card hidden when enabled; per-app verified with two probe apps (inside VPN = WARP, outside = direct); Clear all data returns to onboarding.
```

---

## P13 — Milestone 12: in-app updates

```text
TASK — Milestone 12 (P13): in-app update check, verification, download and install.

Using MY-APP-SPEC.md (FR-AND-07, SEC-09, §13.3, §13.4):

1. Update check: query the latest non-prerelease GitHub release for your repo (configurable owner/repo constant); 512 KiB response cap; compare stable version with the installed version; error mapping distinguishing network/timeout, rate limit, unavailable release info, oversized response, invalid response; automatic checks run once per new app process when the preference is enabled and stay silent on failure; "Check now" always live.
2. Release manifest per spec §13.4: parse and verify version, tag and assets (name, platform "android", arch, size, sha256, url); match the device ABI; reject mismatches.
3. Download to cache with progress and bounded size; stale-cache cleanup; concurrent-install gate; recover abandoned sessions.
4. Install via PackageInstaller session (REQUEST_INSTALL_PACKAGES), user confirmation; status receiver + MY_PACKAGE_REPLACED receiver; cleanup after install; explain the unknown-sources permission when needed.
5. UI: Settings → "Check updates" switch; "Check now"; available version, size, release-notes link; "Install update" button; progress and error states (localized).
6. Tests: manifest/asset verification (wrong sha, wrong size, wrong arch, missing asset), version comparison, error mapping, install gate.

Acceptance: with a test release published, check → download → verify → installer prompt → install works end-to-end; a tampered manifest or asset is rejected; auto-check failures are silent.
```

---

## P14 — Milestone 13: onboarding, settings, about, themes, 21 languages

```text
TASK — Milestone 13 (P14): onboarding, Settings, About, themes, 21 languages, accessibility.

Using MY-APP-SPEC.md (FR-ONB-01..07, FR-UI-01..07, FR-AND-09/11, §4):

1. Onboarding: 4 steps (welcome → system permissions → terms → account setup) with FR-ONB behaviour: welcome identifiers unofficial client + non-affiliation + localized trademark attribution; only optional POST_NOTIFICATIONS requested (explanation text); terms links open the system browser + acknowledgement; account setup offers register Consumer (optional license) / Zero Trust / Import config.json; interrupted-result handling; progress line naming the next step; hand-off transition to Home; reduced motion.
2. Settings screen: groups Connection & protection (Auto-connect, Kill Switch + Android help text, Always-on VPN link, Advanced), Proxy & routing (Bypass settings, Per-app proxy), Tools (Network Quality, Diagnostics), Application (Theme, Language, Start on boot, Hide from recents, Add Quick Settings tile, Check updates + Check now, an "About Gora" screen).
3. About: version, non-affiliation and trademark notices, Cloudflare terms/privacy links with external-link glyphs, source link, bundled open-source license registry (keep all third-party notices), collapsed IPC API details, Clear all data panel.
4. Theme system: light/dark/system, Material 3 tokens, consistent typography and motion.
5. Full localization: 21 languages + system (en, zh-CN, zh-HK, zh-TW, ja, ko, es, pt, fr, nl, tr, ru, fa, ar, de, id, it, pl, th, uk, vi); complete key catalog (no missing keys); RTL support; localized country names and flags; localized Android resources for notification phases, tile label and shortcuts.
6. Accessibility: semantics labels, text scaling up to large sizes, logical focus order, minimum touch targets.
7. Tests: onboarding steps (widget tests), settings rows, theme switching, RTL smoke test, localization completeness check (every key present in every catalog).

Acceptance: first-run shows the 4-step flow; all settings rows work; switching all 21 languages shows no missing strings; RTL mirrors layout; About links open the browser.
```

---

## P15 — Milestone 14: monetization — ads, consent, Remove ads (Gora Pro)

```text
TASK — Milestone 14 (P15): monetization — AdMob banner ads, UMP consent, Remove-ads paywall, license-code entitlement.

Using MY-APP-SPEC.md (FR-MON-01..12, SEC-13..15, NFR-11/12, §2.1, §2.4, §5, §6, §7.1, §13.2.1, Appendix C):

1. Build config & dependencies: add the Google Mobile Ads SDK (play-services-ads) and User Messaging Platform (UMP) consent SDK with pinned versions; create an AppConfig/BuildConfig layer for the AdMob app id meta-data, ad unit ids (Google's published test ids in debug builds only, e.g. test app id ca-app-pub-3940256099942544~3347511713 and test adaptive banner ca-app-pub-3940256099942544/9214589741 — verify current values), ADS_ENABLED flag, CHECKOUT_URL, PRICE_LABEL, STORE_NAME, LICENSE_PUBLIC_KEY (Ed25519, base64, 32 bytes) and optional LICENSE_CHECK_URL. Keep usesCleartextTraffic=false, allowBackup=false and the existing manifest permissions.
2. Consent (UMP): request consent info, load and show the form when required — always before any ad request; persist the consent state; Settings → Privacy options re-opens the UMP privacy form when required; if consent is denied or unavailable, make NO ad requests. Never initialize the Mobile Ads SDK during onboarding or before consent.
3. Ads UI: an AdBannerSlot widget (anchored adaptive banner) that collapses to zero height while loading, when unavailable, when consent is missing, or when the entitlement is active. Place it only on Home (bottom of content, above the bottom navigation) and the Profiles root list. No ads on Onboarding, paywall, Diagnostics, Network Quality, editors/subpages, dialogs or error banners; no interstitials, rewarded, native or video ads; never block the UI thread; no custom targeting from VPN/account state.
4. License code verifier (Appendix C): a pure module (single implementation, Kotlin or Rust) that parses GORA1.<payload_b64url>.<signature_b64url>, normalizes whitespace, decodes the base64url payload (≤4 KiB), parses JSON with duplicate-key rejection and trailing-content checks, validates v=1 / product="remove_ads" / id (1–64 chars [A-Za-z0-9_-]) / optional integer iat and exp, verifies the Ed25519 signature over "GORA1.<payload_b64url>" with the pinned public key, and returns structured errors (malformed, bad_signature, wrong_product, unsupported_version, expired, too_large). Never log the code.
5. Entitlement store: Keystore-sealed record {remove_ads, license_id, source, activated_at, code_fingerprint (lower-hex(SHA-256(code))[:16]), verified_at}; channel methods monetizationState, activateLicenseCode, clearLicenseActivation, openCheckout, privacyOptions; survives restart; cleared by Clear all data; excluded from backups, diagnostics and config exports.
6. Paywall screen (Settings → Gora Pro → Remove ads): free state shows the price, "one-time purchase — removes all ads forever — all other features are already free", primary button Continue to checkout (opens CHECKOUT_URL in a Custom Tab), secondary "I have a code" (field + Activate button + localized error messages), restore path; active state shows "Gora Pro — ads removed", the fingerprint and date, with no purchase CTA. Add Settings rows: a Gora Pro section with Remove ads (Free — ads shown / Gora Pro — ads removed) and Privacy options.
7. Optional online check (FR-MON-07): when LICENSE_CHECK_URL is set, POST {"fingerprint","device"} (device = hash of a random per-install id + salt) with a 5 s timeout; valid:true keeps the entitlement; network error/timeout/invalid response keeps the offline result; explicit valid:false disables it with an explanation. Offline verification alone must always activate a valid code.
8. Ad behaviour: entitlement active → no ad requests and slots hidden; inactive → requests only after consent; no Play services / ad SDK unavailable → slots hidden, app fully functional.
9. Privacy disclosure: update About/Privacy (name AdMob + UMP, Google privacy policy link, UMP privacy options, data-boundary statement per FR-MON-10) and the bundled license registry (Google Mobile Ads SDK, UMP).
10. Tests: license verifier unit tests with a debug-only test keypair (valid lifetime, future exp, expired, tampered payload, wrong product, unsupported version, malformed, duplicate keys, oversized, whitespace-wrapped valid code); entitlement store tests; consent gating tests with fake consent states; widget tests for the paywall, activation errors, ad slot collapse and Settings rows; update PROGRESS.md.

Acceptance: with test ad units and consent granted, Home and Profiles show a banner and no other screen does; denying consent removes all ad requests; a valid test license code activates Gora Pro, ads stop and the state survives restart; an invalid code shows the correct localized error; the code never appears in logs; Clear all data resets the entitlement and the same code re-activates offline.
```

---

## P16 — Milestone 15: security hardening, tests, release

```text
TASK — Milestone 15 (P16): security hardening, full test pass, release build and artifacts.

Using MY-APP-SPEC.md (SEC-01..15, NFR-01..12, FR-MON-*, §12, §13, Appendix C):

1. Security sweep (report + fixes): grep every log/error/channel path for secret leaks; prove the endpoint-pin check has no bypass; confirm backups excluded (allowBackup=false, data extraction rules); confirm secrets are Keystore-only; confirm untrusted-input validation (config.json, subscriptions, chain configs, update manifest, license payloads); confirm no cleartext remote endpoints; confirm diagnostics/log/export redaction tests exist and pass; confirm monetization boundaries: no ad request before consent, ad SDK receives no credentials/profile ids/endpoints/traffic/license codes, license signature verification has no bypass, codes never logged, entitlement Keystore-sealed and absent from backups/exports, checkout URL is HTTPS from build config.
2. Test plan: fill gaps in Rust unit/integration tests (registration mock, capsules, matcher, DNS, Ads, crypto), Kotlin JVM tests (policy modules), Flutter widget tests; write docs/TESTPLAN.md mapping tests → FR IDs; run everything and report results (pass/fail counts).
3. Release build config: R8/ProGuard keep rules for JNI entry points, channel handlers and the ad/consent SDK; resource shrinking; strip native symbols (archive separately); 16 KB page alignment check for .so files; split-per-ABI + universal APK; versionName/versionCode; signing config template with no secrets committed; verify release ad config: real AdMob app id + ad unit ids (test ids debug-only), ADS_ENABLED flag, UMP consent flow in a test region, LICENSE_PUBLIC_KEY matches the issuing keypair, CHECKOUT_URL set, price label correct.
4. Release artifacts: SHA256SUMS, release-manifest.json per spec §13.4, CycloneDX SBOM, third-party license notices, CHANGELOG.md.
5. Documentation: README (install/verify/uninstall/recovery), docs/TESTPLAN.md, final docs/ARCHITECTURE.md, docs/PROTOCOL.md (registration, MASQUE, chain notes), user guide covering permissions, Always-on, per-app proxy and updates.
6. Final pass: flutter analyze, flutter test, cargo clippy + cargo test, ktlint, gradle test/lint. List remaining risks in a "Known limits" section matching spec §10, and report which §12 acceptance items were manually verified vs not run.

Acceptance: all checks pass; a release APK builds, installs, connects, and the §12 checklist is filled in with verified / not-run notes.
```

---

## P17 — Build-error / fix template (paste with the failure output)

```text
TASK — Stabilization: fix the following failure.

Context: I am building Gora from MY-APP-SPEC.md. Milestone <N> is in progress; the attached/pasted files are the current versions.
The failing command and its full output are below.

Rules:
- Diagnose the root cause first in 1–3 sentences.
- Output the complete corrected files (one code block per file, path header first). Do not output only diffs unless I ask.
- If the failure comes from a design flaw, give the minimal fix — do not redesign the milestone.
- Do not change public APIs unless required; list any API change under "API changes".
- End with the three sections: Files changed, How to verify, Next milestone.

FAILING COMMAND + OUTPUT:
<paste here>

RELEVANT FILES:
<attach or paste here>
```

---

## P18 — Code-review template

```text
TASK — Code review (no code changes unless I ask).

Review the milestone output I attach against MY-APP-SPEC.md and the milestone's FR/SEC/NFR IDs (for monetization: FR-MON-*, SEC-13..15, Appendix C). Answer in this order:
1. Correctness bugs (file:line, what breaks, why).
2. Spec violations (ID, requirement, what is missing or wrong).
3. Security issues (secrets, validation, pin check, fail-closed, backup, logging, ad-consent gating, license signature bypass, code logging).
4. Simplification / duplication opportunities.
5. Missing tests.

Rate each finding blocker / major / minor. Do not rewrite code yet.
```

---

## P19 — Planning prompt (optional, run before P1)

```text
TASK — Produce an implementation plan (no code).

Read the attached MY-APP-SPEC.md. Produce a dependency-ordered plan for milestones M0–M15:
- for each milestone: modules/files to create, public APIs, data flow, risks, test strategy;
- the prompt order P1–P16 and where a milestone should be split across multiple messages because it is too large for one response;
- external dependencies (Rust crates, Flutter/Dart packages, Gradle deps) with versions;
- the top 10 technical risks and mitigations.

Reply in ≤400 lines. Do not write code.
```

---

## Quick troubleshooting

| Symptom | What to do |
|---|---|
| AI says it lost the spec | Re-attach `MY-APP-SPEC.md` (or paste §3 + §6 + §2.5) and resend the same prompt; add: `The spec is authoritative; keep the same file paths`. |
| Reply cut off | `Continue exactly where you stopped. Do not repeat files you already produced.` |
| AI invents APIs not in the spec | `Stop. Follow MY-APP-SPEC.md §<n> exactly; remove invented endpoints/fields; if unsure, use the spec defaults and add an Assumptions note.` |
| AI produces placeholder code | `Rewrite the file with complete implementations; no TODOs, no pseudo-code, no ellipses.` |
| Build fails after copying | Use **P17** with the full error output. |
| Chat feels degraded / long | Start a fresh chat: attach spec + `PROGRESS.md`, say "Milestones M0–M<N> are done", paste the next prompt. |
| Milestone too big for one reply | Send: `Split this milestone into part 1/2 (data/engine) and 2/2 (UI); generate part 1 now.` Then continue with `part 2`. |
| You only want a roadmap | Run **P19** and stop. |

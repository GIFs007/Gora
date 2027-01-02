# Gora MASQUE engine (experimental)

Step 2 of adding a Rust MASQUE engine to Gora (Android only).
**Status: minimal real transport implemented, NOT yet proven.** The Rust
side now implements a real QUIC + HTTP/3 CONNECT-IP transport
(`src/transport.rs`, `src/tun.rs`, `src/profile.rs`) and the Kotlin side
wires it into the connect flow (`GoraVpnService.startMasqueTunnel`, with
WireGuard fallback). **It has never been compiled or run** — there is no
build environment in this workspace — and **it cannot connect yet**:
the MASQUE connection authenticates with a P-256 client certificate
(`masque_identity` in the profile JSON), which is only issued during
MASQUE identity enrollment (step 3). Until enrollment lands, selecting
MASQUE returns `ERROR_NO_IDENTITY` and the app falls back to WireGuard.
WireGuard via sing-box (`libbox`) is still the default and only working
tunnel; the MASQUE toggle in Settings is off by default.

## Why MASQUE

## Why MASQUE

On the user's network, Gora's WARP registration to `api.cloudflareclient.com`
is reset, while Usque connects on the same phone/Wi-Fi. Usque uses MASQUE
(HTTP/3, QUIC) to Cloudflare instead of WireGuard UDP, which survives
networks that block or reset WireGuard/registration traffic. Adding MASQUE
as a second, experimental engine gives Gora the same escape hatch.

## What Usque's engine actually is (assessment)

Source (read-only): <https://github.com/GeorgeXie2333/usque-app>,
license MIT (Copyright (c) 2025 Diniboy1123, (c) 2026 GeorgeXie2333).
Workspace: `Cargo.toml` (Rust 1.97.1, edition 2024, workspace version
0.4.1), members include:

| Crate | Role |
| --- | --- |
| `crates/usque-transport` | MASQUE transports + user-space proxy data plane. `quiche` 0.30.2 (vendored in `third_party/quiche-0.30.2`), `tokio`, `boring`/`boringtun`, `smoltcp` 0.14.0 + `ts_netstack_smoltcp` 0.7.1 (vendored) for the TUN netstack, `usque-protocol` for CONNECT-IP capsules. Key files: `masque_runtime.rs`, `h3.rs`, `tun_pump.rs`, `netstack.rs`, `warp_wireguard.rs`. |
| `crates/usque-protocol` | MASQUE CONNECT-IP wire primitives (capsules). |
| `crates/usque-core` | Platform-independent state, config, registration, probing. |
| `crates/usque-engine` | Unprivileged engine process (desktop). |
| `crates/usque-android` | **JNI boundary for Android** — `libusque_android` (`cdylib` + `rlib`), `jni` 0.22.4. This is the crate Gora's step 2 must mirror. |

### JNI API (Usque `NativeEngine`, Kotlin side)

`apps/usque_gui/android/app/src/main/kotlin/.../usque/NativeEngine.kt`
loads `System.loadLibrary("usque_android")` and exposes:

- `start(tunFileDescriptor: Int, profileJson: String, warpSecret: ByteArray, proxyPassword: ByteArray, vpnService): Int` — the core call. Rust side: `Java_..._NativeEngine_nativeStart` in `crates/usque-android/src/lib.rs`.
- `stop(): Boolean`, `cancel()`, `startProxy(...)`, `notifyNetworkChanged(generation: Long)`, `resetExitSelection()`
- `isReady()`, `isLinked()`, `buildInfo(): String?`, `capabilities()`, `connectionTimeline()`, `validateWarpSecret(secret)`, plus diagnostic/probe and endpoint-subscription commands.

The Rust side takes the Android TUN fd, the profile as JSON, and the
opaque WARP secret bytes, then runs a tokio runtime that pumps packets
between TUN and the MASQUE stream. Gora's skeleton copies this *shape*
(JNI names adapted to `com.gora.vpn.vpn.MasqueEngine`) — **no Usque code
was copied in step 1**.

### Android build (Usque)

Usque builds the Rust `.so` with the Android NDK (pinned `ndk;29.0.14206865`,
`cmake;3.22.1` in its CI) and Rust 1.97.1, targeting `aarch64-linux-android`
(and other ABIs), then packages `libusque_android.so` into the Flutter
Android app. Gora will need the same: Rust toolchain + `cargo-ndk` +
NDK, wired into Gradle (see "Build wiring" below).

## What step 2 adds

- `rust/masque-engine/src/transport.rs` — minimal MASQUE transport
  (own code, protocol constants guided by Usque's public `h3.rs`, MIT
  reference, no Usque code copied): quiche QUIC to
  `engage.cloudflareclient.com:443` (mTLS client certificate from the
  profile), HTTP/3 extended CONNECT (`:authority cloudflareaccess.com`,
  `:path /`, `:protocol cf-connect-ip`, `capsule-protocol: ?1`, empty
  `user-agent`), ADDRESS_REQUEST capsule, IP packets as HTTP/3 datagrams
  (RFC 9297), 15s handshake deadline, clear error codes
  (`ERROR_NO_IDENTITY` -101, `ERROR_HANDSHAKE` -102, `ERROR_TUNNEL`
  -103, `ERROR_NO_NETWORK` -104, `ERROR_TIMEOUT` -105).
- `rust/masque-engine/src/tun.rs` — TUN pump: `dup()` of the Android TUN
  fd (Kotlin keeps the original), non-blocking reader thread, bounded
  channel to the transport thread, IP-version validation.
- `rust/masque-engine/src/profile.rs` — profile JSON model, including
  the optional `masque_identity` (PEM certificate + key).
- `rust/masque-engine/src/lib.rs` — real JNI entry points, including
  `nativeStartWithService(tunFd, profileJson, warpSecret, vpnService)`
  which calls `VpnService.protect(fd)` on the QUIC UDP socket before
  connecting (without this the QUIC packets route back into the TUN).
- `rust/masque-engine/Cargo.toml` — `quiche 0.30` + `boring 4` added.
- `app/src/main/java/com/gora/vpn/vpn/MasqueEngine.kt` — `startWithService`
  bridge + the step-2 error codes.
- `app/src/main/java/com/gora/vpn/vpn/GoraVpnService.kt` — when
  `settings.tunnelEngine == MASQUE`, the service establishes the TUN,
  calls the Rust engine, verifies with the same warp=on trace check as
  WireGuard, and falls back to WireGuard on ANY MASQUE failure.
- `app/src/main/res/values/strings.xml` — honest MASQUE strings.

## What step 2 does NOT do (read before testing)

- **Never compiled or run.** No `cargo check`, no APK build, no device
  test was possible here. Expect compile errors, most likely around
  `quiche`/`boring` versions and the BoringSSL CMake build on Android.
  Fix them against the first real build log, do not guess further.
- **Cannot connect yet.** The transport needs the P-256 client
  certificate (`masque_identity`). Gora's `WarpAccount` holds WireGuard
  Curve25519 keys only — those cannot authenticate a MASQUE connection.
  Until step 3 enrolls the identity, MASQUE always fails fast with
  `ERROR_NO_IDENTITY` and WireGuard takes over. This is by design, not
  a bug: the UI must never show a spinner for it.
- No endpoint selection for MASQUE (always `engage.cloudflareclient.com:443`),
  no chain proxy, no endpoint subscriptions, no scenes, no network
  handover for the MASQUE path (a network change restarts the whole
  connect, like the WireGuard failover path).
- No Gradle/NDK build wiring was added: it cannot be verified without
  building, and guessing it into the release workflow could break the
  working v1.0.x builds. See below.

## Build wiring (TODO — do this first in step 3, before identity work)

1. Install Rust 1.97.1 + `cargo-ndk` in CI and locally; pin Android NDK
   29.0.14206865 (Usque's version) — the release workflow currently
   installs SDK 36 only and must gain an NDK step. The workflow file
   cannot be written by the GitHub integration (403 on workflow files),
   so edit `.github/workflows/release.yml` in the web UI.
2. Run `cargo check` for the crate on the host first (catches API drift
   in `quiche 0.30` / `boring 4` cheaply), then:
   `cargo ndk -t aarch64-linux-android -t armv7-linux-androideabi -t x86_64-linux-android -o app/src/main/jniLibs build --release`
   producing `libgora_masque.so` per ABI. Commit a `Cargo.lock` for the
   crate so the `quiche`/`boring` versions are pinned.
3. Add a CI job that builds the `.so` and runs the Android build with
   it present; keep the release workflow green when the `.so` is absent
   (MASQUE falls back to WireGuard, but `System.loadLibrary` must not
   crash the app — it is already guarded in `MasqueEngine.kt`).

## Step 3: MASQUE identity enrollment (the missing piece)

Usque authenticates MASQUE with an mTLS client certificate: a P-256
keypair generated on-device, with a certificate issued for the WARP
account (see Usque `crates/usque-core/src/registration.rs` and
`identity.rs`, MIT reference — read them, do not copy wholesale).
Gora must add an enrollment step that, after WARP registration,
generates the P-256 keypair, obtains the client certificate from
Cloudflare, stores cert + key in the secure secret store
(`SecureSecretStore`), and passes them as `masque_identity` in the
profile JSON. Until that lands, MASQUE is a transport without
credentials. The enrollment request/response format is the main thing
step 3 must verify against Usque's registration code and, ideally, a
real device test.

## Biggest remaining risks

1. **Uncompiled code**: `quiche 0.30` / `boring 4` API drift and the
   BoringSSL CMake build on Android are the likeliest first failures.
2. **Identity enrollment (step 3)** is a whole second protocol flow;
   without it MASQUE can never connect, however good the transport is.
3. **TUN fd ownership**: Rust `dup()`s the fd and Kotlin closes the
   original — if either side closes twice or the engine outlives the
   service, the fd can leak or the pump can read a dead fd.
4. **QUIC socket protection**: Rust calls `VpnService.protect(fd)` via
   JNI; if that call ever fails, QUIC packets loop into the TUN and the
   handshake times out (15s) instead of connecting.
5. **Fallback discipline**: MASQUE stays experimental and WireGuard
   stays default until MASQUE is proven on the user's network.

# Gora MASQUE engine (experimental)

Step 1 of adding a Rust MASQUE engine to Gora (Android only).
**Status: assessment + skeleton only. Nothing here runs yet.**
The working tunnel is still WireGuard via sing-box (`libbox`); see
`app/src/main/java/com/gora/vpn/vpn/GoraVpnService.kt` and
`SingBoxConfigFactory.kt`. The MASQUE toggle in Settings is off by default
and the connect flow ignores it until step 2 lands.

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

## What step 1 adds

- `rust/masque-engine/Cargo.toml` — standalone crate `gora-masque-engine`,
  lib name `gora_masque` (`cdylib` + `rlib`). Deps are only the small,
  stable ones needed for the JNI boundary: `jni 0.22.4`, `libc`, `serde`,
  `serde_json`, `tokio`. The heavy transport deps (quiche, smoltcp,
  boring) are intentionally **not** declared yet — they arrive in step 2
  with the real transport code.
- `rust/masque-engine/src/lib.rs` — JNI stubs: `nativeIsReady` (false),
  `nativeBuildInfo`, `nativeStart` (returns `ERROR_NOT_IMPLEMENTED`),
  `nativeStop`, `nativeCancel`, `nativeGetStatus` ("not-implemented").
- `app/src/main/java/com/gora/vpn/vpn/MasqueEngine.kt` — Kotlin bridge
  mirroring Usque's `NativeEngine` shape: guarded `System.loadLibrary("gora_masque")`,
  `isReady()`, `start(tunFd, profileJson, warpSecret)`, `stop()`,
  `cancel()`, `buildInfo()`, `getStatus()`. **Not called by the connect
  flow.**
- `TunnelEngine` setting (`WIREGUARD` default, `MASQUE` experimental) in
  `AppSettings`/`GoraPreferences`/`GoraViewModel`, plus a disabled-by-default
  toggle in Settings. The toggle only records the preference for now.
- `rust/masque-engine/NOTICE.md` — attribution to Usque (MIT).

## What step 1 does NOT do

- No Usque Rust code copied. No real QUIC/MASQUE transport.
- `GoraVpnService` is untouched: it still registers via OkHttp and tunnels
  via sing-box/WireGuard. Selecting MASQUE in Settings changes nothing
  in the connect flow yet (the service does not read the setting).
- No Gradle/NDK build wiring. `cargo-ndk` config, NDK version pinning,
  ABI targets, and the GitHub Actions build step are a **documented TODO**
  (below) — they cannot be verified without actually building, and guessing
  them into the release workflow could break the working v1.0.x builds.

## Build wiring (TODO for step 2)

1. Install Rust 1.97.1 + `cargo-ndk` in CI and locally; pin Android NDK
   (Usque uses 29.0.14206865) — the release workflow currently installs
   SDK 36 only and must gain an NDK step.
2. `cargo ndk -t aarch64-linux-android -t armv7-linux-androideabi -t x86_64-linux-android -o app/src/main/jniLibs build --release` (or an
   equivalent Gradle `exec` task) producing `libgora_masque.so` per ABI.
3. Add `rust/masque-engine/` to a Cargo workspace (or keep it standalone
   with a lockfile) and vendor/pin `quiche`, `smoltcp`,
   `ts_netstack_smoltcp` the way Usque does (`third_party/` + `[patch]`).
4. Only then: port the transport — `masque_runtime.rs` equivalent
   (quiche QUIC + CONNECT-IP to `engage.cloudflareclient.com:443`),
   TUN pump, smoltcp netstack, WARP identity/registration reuse from
   Gora's existing `WarpAccount`, and wire `GoraVpnService` to call
   `MasqueEngine.start(tunFd, profileJson, warpSecret)` when
   `settings.tunnelEngine == MASQUE`, with WireGuard as fallback.

## Biggest risks for step 2

1. **Size/complexity**: Usque's transport is tens of thousands of lines
   across `usque-transport` + `usque-core` + vendored quiche/smoltcp.
   Porting it wholesale is weeks of work; a minimal MASQUE-only client
   (QUIC + CONNECT-IP + TUN pump) is the realistic scope.
2. **Vendored C/C++ deps**: quiche depends on BoringSSL (`boring-sys`),
   which needs NDK/CMake care on Android (Usque carries a patched
   vendored copy). Build failures here are likely.
3. **WARP identity**: MASQUE needs the same WARP account (keys,
   `client_id`, token) Gora already registers — reuse it, do not
   re-implement registration in Rust.
4. **TUN fd ownership**: the fd must be passed from `VpnService` to Rust
   exactly once and closed exactly once; Usque's `attach_tun`/`detach_tun`
   pattern should be followed.
5. **Fallback discipline**: MASQUE must stay experimental and WireGuard
   must stay default until MASQUE is proven on the user's network.

# Gora MASQUE engine (experimental)

Step 4 of adding a Rust MASQUE engine to Gora (Android only).
**Status: transport + identity enrollment + build wiring implemented,
NOT yet proven.** The Rust side implements a real QUIC + HTTP/3
CONNECT-IP transport (`src/transport.rs`, `src/tun.rs`, `src/profile.rs`),
the Kotlin side wires it into the connect flow
(`GoraVpnService.startMasqueTunnel`, with WireGuard fallback), step 3
enrolls the MASQUE identity the transport authenticates with
(`MasqueIdentityManager` + `WarpApiClient.enrollMasqueIdentity`,
profile `masque_identity`), and step 4 wires the Rust build into
Gradle (`buildMasqueEngine` task, `scripts/build-masque-android.sh`,
`rust-toolchain.toml`).
**It has never been compiled or run** — there is no build environment
in this workspace — so MASQUE is still unproven on a real device.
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

## Build wiring (step 4 — implemented, unproven)

1. **Toolchain:** `rust-toolchain.toml` at the repo root pins Rust
   1.97.1 (Usque's version) with the three Android targets
   (`aarch64-linux-android`, `armv7-linux-androideabi`,
   `x86_64-linux-android`). No `.cargo/config.toml` was needed:
   cargo-ndk sets the NDK linkers itself, so no linker config is
   guessed here.
2. **Build script:** `scripts/build-masque-android.sh` resolves the
   NDK (29.0.14206865, Usque's version) from `ANDROID_NDK_HOME` /
   `ANDROID_NDK_ROOT` / `$ANDROID_HOME/ndk/<version>` /
   `$ANDROID_SDK_ROOT/ndk/<version>`, then runs
   `cargo ndk -t aarch64-linux-android -t armv7-linux-androideabi -t x86_64-linux-android --platform 24 -o app/src/main/jniLibs build --release`
   (`--platform 24` matches the app's minSdk 24), producing
   `libgora_masque.so` per ABI. If `cargo`, `cargo-ndk`, or the NDK
   is missing it only warns and exits 0 (WireGuard-only APK);
   `GORA_MASQUE_STRICT=1` makes a missing toolchain a hard error.
   `GORA_MASQUE_ABIS` can limit the build to one ABI locally.
3. **Gradle:** `app/build.gradle.kts` registers a `buildMasqueEngine`
   (Exec) task that runs the script and hooks it into every
   `merge*NativeLibs` task, and declares `src/main/jniLibs` as the
   jniLibs source dir, so `./gradlew assembleRelease` builds the
   `.so` first when the toolchain is present. Note: the task calls
   `bash`, so a Windows-only local build would fail at this task —
   use WSL or CI for Rust builds on Windows.
4. **CI:** the workflow file cannot be written by the GitHub
   integration (403 on workflow files), so the exact YAML is prepared
   in `CI-WORKFLOW.md` — paste it into `.github/workflows/release.yml`
   in the web UI, after `Install Android SDK 36` and before
   `Grant execute permission for gradlew`. It installs NDK 29 +
   CMake 3.22.1, Rust 1.97.1 + cargo-ndk, then runs the script with
   `GORA_MASQUE_STRICT=1` and lists the three `.so` files.
5. **Not done yet:** no `Cargo.lock` is committed for the crate —
   commit the generated `rust/masque-engine/Cargo.lock` after the
   first green build so quiche/boring versions are pinned. No
   `cargo check` host gate in CI yet; run it locally first (it
   catches `quiche 0.30` / `boring 4` API drift cheaply).

## Step 4: endpoint pin enforcement (implemented)

The step-3 leftover is done: `transport.rs` `build_quic_config`
now enforces `endpoint_pin_spki_pem` when present. The peer
certificate is accepted only if its public key (SPKI DER) has the
same SHA-256 as the pinned enrolled key (`spki_sha256`, via
BoringSSL `hash`/`MessageDigest::sha256`); the chain check still
runs first, and a pin mismatch fails the handshake
(`ERROR_HANDSHAKE`) instead of connecting to a relay that is not
the enrolled one. When no pin is present (identity enrolled by an
older build), verification falls back to the chain only. This code
has never been compiled — the `boring` 4 verify-callback API
(`set_verify_callback`, `X509StoreContextRef::current_cert`,
`X509::public_key`, `PKey::public_key_to_der`) is the likeliest
compile risk in this step; fix against the first build log.

## Step 3: MASQUE identity enrollment (implemented)

Step 3 is done in Kotlin — no Usque code copied; the enrollment flow
was verified against Usque's code (see below) and adapted into Gora's
own classes.

**Confirmed enrollment flow** (Usque
`crates/usque-core/src/registration.rs` `RegistrationClient::enroll`,
`identity.rs` `MasqueKeyPair`, MIT reference):
- `PATCH https://api.cloudflareclient.com/v0a4471/reg/{device_id}`,
  fallback host `https://api.devices.cloudflare.com/v0a4471/reg/{device_id}`
- Bearer: the existing WARP account token (no new WARP registration)
- Headers: `User-Agent: WARP for Android`,
  `CF-Client-Version: a-6.35-4471` (Usque's confirmed pairing with API
  version v0a4471), `Content-Type: application/json; charset=UTF-8`
- Body: `{"key": base64(SPKI DER of the P-256 key),
  "key_type": "secp256r1", "tunnel_type": "masque", "name": "Gora Android"}`
- Response: `config.peers[0].public_key` is the PEM P-256 public key of
  the MASQUE endpoint (the endpoint pin);
  `config.interface.addresses` carries the assigned tunnel addresses.

**Important correction to the step-2 plan:** Cloudflare does NOT issue
a client certificate. Usque authenticates MASQUE with a **self-signed**
P-256 client certificate generated locally from the enrolled private
key (`h2.rs` `self_signed_certificate`: serial 0, empty subject/issuer,
1-day validity, SHA256-with-ECDSA), while the enrolled endpoint pin is
what authenticates the server side. Gora mirrors this:
`MasqueIdentityManager.buildClientCertificatePem` (BouncyCastle)
regenerates the self-signed cert fresh from the stored key on every
MASQUE start, so a stored cert can never go stale.

**Storage:** only the P-256 private key (PKCS#8 PEM) + endpoint pin +
assigned addresses + enrollment time are stored, AES-256-GCM encrypted
with a key held in the Android Keystore (`gora_masque_identity`), as
Base64 ciphertext in DataStore (`masque_identity_encrypted`). The
private key is never logged and never stored in plain text. (Note: the
WARP WireGuard account itself is still stored unencrypted in DataStore
by the pre-existing code — that is out of scope for this step.)

**Lifecycle:** `GoraRepository.ensureMasqueIdentity` returns the stored
identity when it belongs to the current WARP device id, and enrolls a
fresh one otherwise. No periodic re-enrollment: the endpoint pin does
not expire and the client cert is regenerated per start. The identity
is cleared when the WARP account is cleared or rotated
(`getOrRegisterWarpAccount` incomplete-account path,
`rotateKeysAndReregister`). `GoraVpnService.startMasqueTunnel` enrolls
first (log line "Enrolling MASQUE identity…", bounded by the
registration client's 15s call timeout × retries) and falls back to
WireGuard on any enrollment failure.

**Known limits / not done:**
- Enrollment talks to `api.cloudflareclient.com` — the same host the
  user's network resets for WARP registration. If that host stays
  reset, enrollment fails and MASQUE can never start on that network;
  WireGuard fallback applies. (Usque registers + enrolls on the same
  host, so this is a property of the protocol, not a Gora bug.)
- The endpoint pin is now enforced by the step-4 transport (see
  above) — but the pin code has never been compiled, so it is
  unproven until the first build.
- Never compiled or run: BouncyCastle cert building, the Keystore
  AES/GCM envelope, and the enrollment HTTP call are all unproven
  until the first real build + device test.

## Biggest remaining risks

1. **Uncompiled code**: `quiche 0.30` / `boring 4` API drift and the
   BoringSSL CMake build on Android are the likeliest first failures.
   New in step 4: the `boring` verify-callback API used for pin
   enforcement, and the Gradle `buildMasqueEngine` task wiring, are
   also unproven — the first CI run is expected to fail somewhere in
   this area. The CI YAML in `CI-WORKFLOW.md` still has to be pasted
   into `.github/workflows/release.yml` by hand before any of this
   runs in CI.
2. **Identity enrollment (step 3)** is implemented but unproven: the
   enrollment endpoint/fields were verified against Usque's code, but
   no real device has ever run the PATCH, and enrollment hits the same
   `api.cloudflareclient.com` host the user's network resets.
3. **TUN fd ownership**: Rust `dup()`s the fd and Kotlin closes the
   original — if either side closes twice or the engine outlives the
   service, the fd can leak or the pump can read a dead fd.
4. **QUIC socket protection**: Rust calls `VpnService.protect(fd)` via
   JNI; if that call ever fails, QUIC packets loop into the TUN and the
   handshake times out (15s) instead of connecting.
5. **Fallback discipline**: MASQUE stays experimental and WireGuard
   stays default until MASQUE is proven on the user's network.

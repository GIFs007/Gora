//! Gora MASQUE engine — JNI boundary (step 2: real transport).
//!
//! The native library is `libgora_masque.so`. The Kotlin side loads it
//! through `MasqueEngine` (see
//! `app/src/main/java/com/gora/vpn/vpn/MasqueEngine.kt`).
//!
//! Step 2 status: the Rust side now implements a real minimal MASQUE
//! (QUIC + HTTP/3 CONNECT-IP) transport (`transport.rs`, `tun.rs`,
//! `profile.rs`). It is NOT yet proven: it has never been compiled or run
//! (no build environment here), and it cannot connect until MASQUE
//! identity enrollment lands (step 3) — without a P-256 client
//! certificate in the profile, `nativeStart` returns ERROR_NO_IDENTITY
//! and Kotlin falls back to WireGuard. See README.md.
//!
//! JNI design (mirrors Usque's `usque-android` boundary, MIT reference,
//! no code copied): one global engine handle; `nativeStartWithService`
//! takes the TUN fd, the profile JSON, the opaque WARP secret bytes, and
//! the `VpnService` object so Rust can call `VpnService.protect(fd)` on
//! its QUIC UDP socket before connecting (otherwise QUIC packets route
//! back into the TUN and the handshake can never complete).
//!
//! JNI layer targets jni 0.22: native methods take `EnvUnowned` (the
//! FFI-safe environment pointer) and upgrade it with `with_env` to an
//! `Env`; `JNIEnv` is only a deprecated alias for `EnvUnowned` and has
//! no `Env` methods. Global references are `Global<JObject<'static>>`
//! (`GlobalRef` without a type argument no longer exists), and
//! `JavaVM::attach_current_thread` takes a closure instead of returning
//! an `Env`.

use jni::objects::{Global, JByteArray, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint};
use jni::vm::JavaVM;
use jni::{jni_sig, jni_str, EnvUnowned, Outcome};
use std::sync::Arc;

use crate::profile::MasqueProfile;
use crate::transport::{EngineError, EngineHandle};

mod profile;
mod transport;
mod tun;

/// Error codes returned by `nativeStart*` (mirrored in `MasqueEngine.kt`).
pub const OK: jint = 0;
pub const ERROR_NOT_IMPLEMENTED: jint = -100;
pub const ERROR_NO_IDENTITY: jint = -101;
pub const ERROR_HANDSHAKE: jint = -102;
pub const ERROR_TUNNEL: jint = -103;
pub const ERROR_NO_NETWORK: jint = -104;
pub const ERROR_TIMEOUT: jint = -105;
pub const ERROR_NOT_LINKED: jint = -1;

/// The single global engine handle. Only one MASQUE tunnel runs at a time;
/// starting again while one runs stops the old one first.
static ENGINE: std::sync::Mutex<Option<EngineHandle>> = std::sync::Mutex::new(None);

/// Last MASQUE start error (code + detail). After a failed start the
/// engine slot is empty, so `nativeGetStatus` would otherwise only say
/// "not-running" — v1.0.20 logged `MASQUE start failed (code=-102/-104):
/// not-running` with the real reason (e.g. "QUIC connect failed" or
/// "cannot resolve ...") discarded inside the dead transport thread.
/// Keeping it here lets Kotlin log the specific failing step.
static LAST_ERROR: std::sync::Mutex<Option<EngineError>> = std::sync::Mutex::new(None);

fn record_last_error(e: &EngineError) {
    if let Ok(mut slot) = LAST_ERROR.lock() {
        *slot = Some(e.clone());
    }
}

fn clear_last_error() {
    if let Ok(mut slot) = LAST_ERROR.lock() {
        *slot = None;
    }
}

fn err_code(e: &EngineError) -> jint {
    e.code
}

/// True once the real engine is linked. Step 2: true — the transport is
/// implemented (but it still needs an enrolled MASQUE identity to connect).
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeIsReady(
    _env: EnvUnowned,
    _class: JClass,
) -> jboolean {
    true // JNI_TRUE: the transport code is present (identity still required).
}

/// Build information as JSON.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeBuildInfo<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    let info = r#"{"engine":"gora-masque","version":"0.2.0","implemented":true,"identity_required":true,"origin":"usque-design-reference-mit"}"#;
    match unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'_>> { env.new_string(info) })
        .into_outcome()
    {
        Outcome::Ok(s) => s,
        _ => JString::null(),
    }
}

/// Start the MASQUE tunnel, with the VpnService so Rust can protect its
/// QUIC UDP socket.
///
/// * `tun_fd` — Android TUN fd from `VpnService.Builder.establish()`.
/// * `profile_json` — JSON config (see `profile::MasqueProfile`).
/// * `warp_secret` — opaque WARP identity bytes (WireGuard identity; kept
///   for API compatibility with Usque's `NativeEngine.start` — the MASQUE
///   connection itself authenticates with the P-256 client certificate in
///   the profile JSON, not with these bytes).
/// * `vpn_service` — the `VpnService` instance; Rust calls its
///   `protect(int): boolean` on the QUIC socket fd, then
///   `bindMasqueSocketToPhysicalNetwork(int)` to pin the socket to the
///   selected physical (non-VPN) network (see `protect_fd`/`bind_fd`).
///
/// Returns 0 on success (tunnel up, CONNECT-IP accepted), or a negative
/// error code. Blocks for at most ~15s waiting for the handshake; on
/// failure Kotlin falls back to WireGuard.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStartWithService<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    tun_fd: jint,
    profile_json: JString<'caller>,
    _warp_secret: JByteArray<'caller>,
    vpn_service: JObject<'caller>,
) -> jint {
    match unowned_env
        .with_env(|env| -> jni::errors::Result<jint> {
            let profile_text: String = profile_json.try_to_string(&*env)?;
            let profile: MasqueProfile = match serde_json::from_str(&profile_text) {
                Ok(p) => p,
                Err(_) => return Ok(ERROR_TUNNEL),
            };

            // `start_engine` moves `protect` into a spawned thread, so it
            // must be 'static. `vm` and `service_ref` therefore cannot be
            // borrowed from this stack frame: a closure borrowing these
            // locals is not 'static and does not compile. Share them by
            // `Arc` instead (`JavaVM` and `Global` are `Send + Sync`).
            let vm = Arc::new(env.get_java_vm()?);
            let service_ref: Arc<Global<JObject<'static>>> =
                Arc::new(env.new_global_ref(vpn_service)?);

            // Stop any previous engine before starting a new one.
            stop_engine_internal();

            // `&vm` / `&service_ref` deref-coerce from `&Arc<_>` to
            // `&JavaVM` / `&Global<_>` for `protect_fd` / `bind_fd`.
            let protect = move |fd: i32| -> bool {
                let ok = protect_fd(&vm, &service_ref, fd);
                if ok {
                    // Usque-style: after protect(), also bind the QUIC
                    // socket to the selected physical (non-VPN) network.
                    // A socket bound to the VPN's own TUN (which Android
                    // reports as the active network while a session
                    // exists) sends its handshake into the tunnel and
                    // never receives a reply. Binding is best-effort:
                    // it never fails the connect.
                    bind_fd(&vm, &service_ref, fd);
                }
                ok
            };

            let handle = match transport::start_engine(profile, tun_fd, protect) {
                Ok(h) => h,
                Err(e) => {
                    record_last_error(&e);
                    return Ok(err_code(&e));
                }
            };
            let code = match handle.wait_handshake() {
                Ok(()) => OK,
                Err(e) => {
                    let code = err_code(&e);
                    record_last_error(&e);
                    // Handshake failed: stop the engine so a retry starts clean
                    // (the transport thread would otherwise keep running).
                    handle.stop();
                    return Ok(code);
                }
            };
            if let Ok(mut slot) = ENGINE.lock() {
                *slot = Some(handle);
            }
            clear_last_error();
            Ok(code)
        })
        .into_outcome()
    {
        Outcome::Ok(code) => code,
        // Any JNI error (or panic) while setting up the start maps to a
        // generic tunnel error, exactly as before.
        _ => ERROR_TUNNEL,
    }
}

/// Legacy start without a VpnService (kept for API compatibility).
/// Without `protect()` the QUIC socket cannot bypass the TUN, so this
/// returns ERROR_NO_NETWORK immediately instead of hanging.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStart(
    _env: EnvUnowned,
    _class: JClass,
    _tun_fd: jint,
    _profile_json: JString,
    _warp_secret: JByteArray,
) -> jint {
    ERROR_NO_NETWORK
}

/// Stop the tunnel. Returns true when an engine was running.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStop(
    _env: EnvUnowned,
    _class: JClass,
) -> jboolean {
    if stop_engine_internal() {
        true
    } else {
        false
    }
}

/// Cancel a start that is in progress. The transport thread notices the
/// cancel flag on its next pump wakeup and stops.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeCancel(
    _env: EnvUnowned,
    _class: JClass,
) {
    if let Ok(slot) = ENGINE.lock() {
        if let Some(handle) = slot.as_ref() {
            handle.cancel_only();
        }
    }
}

/// One-line status for diagnostics: `state` + detail, or "not-running".
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeGetStatus<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    let text = match ENGINE.lock() {
        Ok(slot) => match slot.as_ref() {
            Some(handle) => {
                let s = handle.status();
                format!("{}: {}", s.state, s.detail)
            }
            // No engine running: report the last start error (if any) so
            // the Diagnostics log names the failing step instead of a
            // bare "not-running".
            None => match LAST_ERROR.lock() {
                Ok(err_slot) => match err_slot.as_ref() {
                    Some(e) => format!("not-running: {} (code {})", e.message, e.code),
                    None => "not-running".to_string(),
                },
                Err(_) => "not-running".to_string(),
            },
        },
        Err(_) => "unknown".to_string(),
    };
    match unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'_>> { env.new_string(text) })
        .into_outcome()
    {
        Outcome::Ok(s) => s,
        _ => JString::null(),
    }
}

fn stop_engine_internal() -> bool {
    let handle = match ENGINE.lock() {
        Ok(mut slot) => slot.take(),
        Err(_) => return false,
    };
    match handle {
        Some(h) => {
            h.stop();
            true
        }
        None => false,
    }
}

/// Call `VpnService.protect(int): boolean` on the given service object
/// from a non-JVM thread (attaches the thread first).
fn protect_fd(vm: &JavaVM, service: &Global<JObject<'static>>, fd: i32) -> bool {
    vm.attach_current_thread(|env| -> jni::errors::Result<bool> {
        let result = env.call_method(
            service.as_obj(),
            jni_str!("protect"),
            jni_sig!("(I)Z"),
            &[JValue::Int(fd)],
        )?;
        Ok(result.into_bool().unwrap_or(false))
    })
    .unwrap_or(false)
}

/// Call `GoraVpnService.bindMasqueSocketToPhysicalNetwork(int)` on the
/// given service object from a non-JVM thread (attaches the thread
/// first). Best-effort: any failure is logged Kotlin-side and the socket
/// stays protect-only; the result is ignored by design.
fn bind_fd(vm: &JavaVM, service: &Global<JObject<'static>>, fd: i32) {
    vm.attach_current_thread(|env| -> jni::errors::Result<()> {
        env.call_method(
            service.as_obj(),
            jni_str!("bindMasqueSocketToPhysicalNetwork"),
            jni_sig!("(I)V"),
            &[JValue::Int(fd)],
        )?;
        Ok(())
    })
    .ok();
}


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

use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JValue};
use jni::sys::{jboolean, jint, jobject, jstring};
use jni::{JNIEnv, JavaVM};

use crate::profile::MasqueProfile;
use crate::transport::{self, EngineError, EngineHandle};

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

fn err_code(e: &EngineError) -> jint {
    e.code
}

/// True once the real engine is linked. Step 2: true — the transport is
/// implemented (but it still needs an enrolled MASQUE identity to connect).
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeIsReady(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    1 // JNI_TRUE: the transport code is present (identity still required).
}

/// Build information as JSON.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeBuildInfo(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let info = r#"{"engine":"gora-masque","version":"0.2.0","implemented":true,"identity_required":true,"origin":"usque-design-reference-mit"}"#;
    env.new_string(info)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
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
///   `protect(int): boolean` on the QUIC socket fd.
///
/// Returns 0 on success (tunnel up, CONNECT-IP accepted), or a negative
/// error code. Blocks for at most ~15s waiting for the handshake; on
/// failure Kotlin falls back to WireGuard.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStartWithService(
    mut env: JNIEnv,
    _class: JClass,
    tun_fd: jint,
    profile_json: JString,
    _warp_secret: JByteArray,
    vpn_service: JObject,
) -> jint {
    let profile_text: String = match env.get_string(&profile_json) {
        Ok(s) => s.into(),
        Err(_) => return ERROR_TUNNEL,
    };
    let profile: MasqueProfile = match serde_json::from_str(&profile_text) {
        Ok(p) => p,
        Err(_) => return ERROR_TUNNEL,
    };

    let vm = match env.get_java_vm() {
        Ok(vm) => vm,
        Err(_) => return ERROR_TUNNEL,
    };
    let service_ref: GlobalRef = match env.new_global_ref(vpn_service) {
        Ok(r) => r,
        Err(_) => return ERROR_TUNNEL,
    };

    // Stop any previous engine before starting a new one.
    stop_engine_internal();

    let protect = move |fd: i32| -> bool {
        protect_fd(&vm, &service_ref, fd)
    };

    let handle = match transport::start_engine(profile, tun_fd, protect) {
        Ok(h) => h,
        Err(e) => return err_code(&e),
    };
    let code = match handle.wait_handshake() {
        Ok(()) => OK,
        Err(e) => {
            let code = err_code(&e);
            // Handshake failed: stop the engine so a retry starts clean
            // (the transport thread would otherwise keep running).
            handle.stop();
            return code;
        }
    };
    if let Ok(mut slot) = ENGINE.lock() {
        *slot = Some(handle);
    }
    code
}

/// Legacy start without a VpnService (kept for API compatibility).
/// Without `protect()` the QUIC socket cannot bypass the TUN, so this
/// returns ERROR_NO_NETWORK immediately instead of hanging.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStart(
    _env: JNIEnv,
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
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    if stop_engine_internal() {
        1
    } else {
        0
    }
}

/// Cancel a start that is in progress. The transport thread notices the
/// cancel flag on its next pump wakeup and stops.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeCancel(
    _env: JNIEnv,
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
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeGetStatus(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let text = match ENGINE.lock() {
        Ok(slot) => match slot.as_ref() {
            Some(handle) => {
                let s = handle.status();
                format!("{}: {}", s.state, s.detail)
            }
            None => "not-running".to_string(),
        },
        Err(_) => "unknown".to_string(),
    };
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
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
fn protect_fd(vm: &JavaVM, service: &GlobalRef, fd: i32) -> bool {
    let mut env = match vm.attach_current_thread() {
        Ok(env) => env,
        Err(_) => return false,
    };
    let service_obj: JObject = service.as_obj();
    match env.call_method(
        service_obj,
        "protect",
        "(I)Z",
        &[JValue::Int(fd)],
    ) {
        Ok(v) => v.z().unwrap_or(false),
        Err(_) => false,
    }
}

// Keep `jobject` referenced for the JNI signatures above.
#[allow(dead_code)]
fn _unused(_o: jobject) {}

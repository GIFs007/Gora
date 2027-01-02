//! Gora MASQUE engine — step 1 skeleton.
//!
//! The native library is `libgora_masque.so`. The Kotlin side loads it
//! through `MasqueEngine` (see `app/src/main/java/com/gora/vpn/vpn/MasqueEngine.kt`).
//!
//! STATUS: skeleton only. Every entry point below is a stub that reports
//! "not implemented yet" — the real MASQUE/QUIC transport (quiche, smoltcp
//! netstack, CONNECT-IP capsules, WARP identity) is step 2 work and is NOT
//! present here. The WireGuard/sing-box path remains the only working tunnel.
//!
//! Design reference (no code copied): Usque's `usque-android` crate
//! (`crates/usque-android/src/lib.rs`, MIT), whose JNI boundary exposes
//! `nativeStart(tunFd, profileJson, warpSecret, ...)`,
//! `nativeStop`, `nativeCancel`, `nativeBuildInfo` on the
//! `io.github.georgexie2333.usque.NativeEngine` class. Gora mirrors that
//! shape with its own `com.gora.vpn.vpn.MasqueEngine` class so the step-2
//! implementation can follow a proven layout.

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;

/// Error codes returned by `nativeStart`, mirroring Usque's convention
/// (`ERROR_NOT_LINKED` when the library is absent).
pub const ERROR_NOT_IMPLEMENTED: jint = -100;
pub const ERROR_NOT_LINKED: jint = -1;
pub const OK: jint = 0;

/// True once the real engine is linked. Step 1: always false.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeIsReady(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    0 // JNI_FALSE — skeleton has no transport yet
}

/// Build information as JSON. Step 1: reports the skeleton version only.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeBuildInfo(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let info = r#"{"engine":"gora-masque","version":"0.1.0-skeleton","implemented":false,"origin":"usque-design-reference-mit"}"#;
    env.new_string(info)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Start the MASQUE tunnel.
///
/// * `tun_fd` — Android TUN file descriptor from `VpnService.Builder.establish()`.
/// * `profile_json` — JSON config: WARP account (device id, keys, reserved
///   `client_id`), endpoint, MTU, DNS, exit region.
/// * `warp_secret` — opaque WARP identity bytes (same role as Usque's
///   `warpSecret` parameter).
///
/// Step 1: always returns `ERROR_NOT_IMPLEMENTED`. Step 2 will spawn the
/// tokio runtime, open a quiche QUIC connection to
/// `engage.cloudflareclient.com:443`, send a CONNECT-IP request, and pump
/// packets between the TUN fd and the MASQUE stream via smoltcp.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStart(
    _env: JNIEnv,
    _class: JClass,
    _tun_fd: jint,
    _profile_json: JString,
    _warp_secret: JByteArray,
) -> jint {
    ERROR_NOT_IMPLEMENTED
}

/// Stop the tunnel and release the TUN fd. Step 1: no-op, reports success
/// because there is nothing running.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeStop(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    1 // JNI_TRUE
}

/// Cancel a start that is in progress. Step 1: no-op.
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeCancel(
    _env: JNIEnv,
    _class: JClass,
) {
}

/// One-line status for diagnostics. Step 1: always "not-implemented".
#[no_mangle]
pub extern "system" fn Java_com_gora_vpn_vpn_MasqueEngine_nativeGetStatus(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    env.new_string("not-implemented")
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

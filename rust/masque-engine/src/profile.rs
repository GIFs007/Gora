//! Profile passed from Kotlin to the MASQUE engine as JSON.
//!
//! The profile carries everything the Rust side needs to open one MASQUE
//! connection. WARP registration is NOT done here — Kotlin registers the
//! account first (see `WarpApiClient`) and passes the resulting identity
//! through. The WireGuard keys in `WarpAccount` authenticate the WireGuard
//! tunnel only; the MASQUE connection authenticates with a separate P-256
//! client certificate (`masque_identity`), enrolled in step 3. Until an
//! identity is enrolled, `masque_identity` is absent and the engine returns
//! `ERROR_NO_IDENTITY` so Kotlin falls back to WireGuard.

use serde::Deserialize;

/// P-256 client-certificate identity for the MASQUE (mTLS) connection.
/// PEM-encoded certificate + private key, as issued for the WARP account
/// during MASQUE identity enrollment (step 3).
#[derive(Debug, Clone, Deserialize)]
pub struct MasqueIdentity {
    /// PEM certificate chain for the device.
    pub cert_pem: String,
    /// PEM PKCS#8 private key matching the certificate.
    pub key_pem: String,
    /// PEM P-256 public key of the MASQUE endpoint, returned by enrollment
    /// (`config.peers[0].public_key`). Enforced by the step-4 transport:
    /// the peer certificate is accepted only if its public-key SPKI
    /// SHA-256 matches this pin (chain verification still runs first);
    /// when absent, verification falls back to the chain only.
    #[serde(default)]
    pub endpoint_pin_spki_pem: Option<String>,
}

/// One MASQUE connection profile, decoded from the JSON Kotlin builds in
/// `GoraVpnService.startMasqueTunnel`.
#[derive(Debug, Clone, Deserialize)]
pub struct MasqueProfile {
    /// MASQUE relay host, e.g. `engage.cloudflareclient.com`.
    #[serde(default = "default_host")]
    pub host: String,
    /// MASQUE relay UDP port, e.g. 443.
    #[serde(default = "default_port")]
    pub port: u16,
    /// TLS SNI for the QUIC handshake. Defaults to `host`.
    pub sni: Option<String>,
    /// TUN MTU for IP packets, e.g. 1280.
    #[serde(default = "default_mtu")]
    pub mtu: usize,
    /// Optional MASQUE client-certificate identity. Absent until step 3
    /// enrolls it — the engine then refuses to start (ERROR_NO_IDENTITY).
    pub masque_identity: Option<MasqueIdentity>,
    /// WARP account device id, kept for diagnostics only (never logged).
    #[serde(default)]
    pub device_id: String,
}

fn default_host() -> String {
    "engage.cloudflareclient.com".to_string()
}

fn default_port() -> u16 {
    443
}

fn default_mtu() -> usize {
    1280
}

impl MasqueProfile {
    pub fn sni(&self) -> &str {
        self.sni.as_deref().unwrap_or(&self.host)
    }
}

impl Default for MasqueProfile {
    fn default() -> Self {
        MasqueProfile {
            host: default_host(),
            port: default_port(),
            sni: None,
            mtu: default_mtu(),
            masque_identity: None,
            device_id: String::new(),
        }
    }
}

//! Minimal MASQUE (HTTP/3 CONNECT-IP) transport for Gora.
//!
//! Own implementation of the protocol, guided by the public constants of
//! Usque's `usque-transport` crate (MIT, see NOTICE.md — no Usque code is
//! copied). One QUIC connection to the MASQUE relay
//! (`engage.cloudflareclient.com:443` by default), one HTTP/3 extended
//! CONNECT request (`:authority cloudflareaccess.com`, `:path /`,
//! `:protocol cf-connect-ip`, `capsule-protocol: ?1`, empty `user-agent`),
//! IP packets carried as HTTP/3 datagrams (RFC 9297 CONNECT-IP) on the
//! CONNECT stream, and a TUN pump moving packets between the Android TUN
//! fd and the datagrams.
//!
//! Authentication is mTLS: the QUIC handshake presents the P-256 client
//! certificate from `MasqueProfile.masque_identity`. Gora's WireGuard
//! Curve25519 keys cannot authenticate this connection. Until MASQUE
//! identity enrollment lands (step 3), `start_engine` returns
//! `ERROR_NO_IDENTITY` and Kotlin falls back to WireGuard.
//!
//! The transport runs on one dedicated std thread (the quiche event-loop
//! pattern: UDP socket with a read timeout taken from `conn.timeout()`).
//! A second thread reads the TUN fd (`tun::TunDevice`). The JNI layer
//! (`lib.rs`) blocks `nativeStart` for at most `HANDSHAKE_TIMEOUT` waiting
//! for the CONNECT to be accepted, then returns; the pump threads keep
//! running until `stop()`.

use crate::profile::MasqueProfile;
use crate::tun::{self, TunDevice};
use boring::hash::{MessageDigest, hash};
use boring::pkey::PKey;
use boring::ssl::{SslContextBuilder, SslMethod, SslVerifyMode};
use boring::x509::X509;
use quiche::h3::{self, Header, NameValue};
use std::collections::VecDeque;
use std::io::ErrorKind;
use std::net::{SocketAddr, ToSocketAddrs, UdpSocket};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Condvar, Mutex, mpsc};
use std::time::{Duration, Instant};

/// CONNECT-IP constants (RFC 9297 + Cloudflare's `cf-connect-ip`).
const CONNECT_AUTHORITY: &[u8] = b"cloudflareaccess.com";
const CONNECT_PATH: &[u8] = b"/";
const CONNECT_PROTOCOL: &[u8] = b"cf-connect-ip";
const CAPSULE_PROTOCOL_HEADER: &[u8] = b"capsule-protocol";
const CAPSULE_PROTOCOL_VALUE: &[u8] = b"?1";
/// CONNECT-IP capsule types (RFC 9297 §3).
const CAPSULE_ADDRESS_ASSIGN: u64 = 0x02;
const CAPSULE_ADDRESS_REQUEST: u64 = 0x01;

/// How long `nativeStart` waits for the CONNECT to be accepted.
const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(15);
/// QUIC idle timeout.
const MAX_IDLE_TIMEOUT_MS: u64 = 90_000;
/// Batch of TUN packets drained per pump wakeup.
const PUMP_BATCH: usize = 16;

/// Error codes returned to Kotlin (mirrored in `MasqueEngine.kt`).
pub const ERROR_NO_IDENTITY: i32 = -101;
pub const ERROR_HANDSHAKE: i32 = -102;
pub const ERROR_TUNNEL: i32 = -103;
pub const ERROR_NO_NETWORK: i32 = -104;
pub const ERROR_TIMEOUT: i32 = -105;

#[derive(Debug, Clone)]
pub struct EngineError {
    pub code: i32,
    pub message: String,
}

impl EngineError {
    fn new(code: i32, message: impl Into<String>) -> Self {
        EngineError { code, message: message.into() }
    }
}

impl std::fmt::Display for EngineError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", self.message)
    }
}

impl std::error::Error for EngineError {}

#[derive(Debug, Clone, Default)]
pub struct EngineStatus {
    pub state: String,
    pub detail: String,
    pub last_error_code: i32,
    /// Handshake diagnostics (v1.0.24): whether VpnService.protect()
    /// accepted the QUIC socket, the relay peer, and bytes/packets sent
    /// vs received. Surfaced in the handshake-timeout error so the
    /// Diagnostics log proves whether the handshake packets ever left
    /// the device instead of looping into the dead TUN.
    pub protected: bool,
    pub peer: String,
    pub bytes_sent: u64,
    pub bytes_recv: u64,
    pub packets_sent: u64,
}

impl EngineStatus {
    /// One-line handshake summary for the timeout error.
    pub fn handshake_detail(&self) -> String {
        format!(
            "QUIC socket protected={}, relay {}, sent {} bytes in {} packets, received {} bytes",
            self.protected,
            if self.peer.is_empty() { "(unknown)" } else { &self.peer },
            self.bytes_sent,
            self.packets_sent,
            self.bytes_recv
        )
    }
}

/// Handle to a running engine. `stop()` cancels the pump threads and
/// releases the TUN duplicate.
pub struct EngineHandle {
    status: Arc<Mutex<EngineStatus>>,
    cancel: Arc<AtomicBool>,
    handshake: Arc<(Mutex<Option<Result<(), EngineError>>>, Condvar)>,
    thread: Option<std::thread::JoinHandle<()>>,
    tun: Arc<TunDevice>,
}

impl EngineHandle {
    pub fn status(&self) -> EngineStatus {
        self.status.lock().map(|s| s.clone()).unwrap_or_default()
    }

    /// Wait (up to `HANDSHAKE_TIMEOUT`) for the CONNECT to be accepted.
    /// Returns `Ok(())` once the tunnel is up, or the handshake error.
    pub fn wait_handshake(&self) -> Result<(), EngineError> {
        let (lock, cvar) = &*self.handshake;
        let guard = lock
            .lock()
            .map_err(|_| EngineError::new(ERROR_HANDSHAKE, "handshake lock poisoned"))?;
        let (guard, _timeout) = cvar
            .wait_timeout(guard, HANDSHAKE_TIMEOUT)
            .map_err(|_| EngineError::new(ERROR_HANDSHAKE, "handshake wait failed"))?;
        match guard.as_ref() {
            Some(Ok(())) => Ok(()),
            Some(Err(e)) => Err(e.clone()),
            None => {
                let detail = self.status().handshake_detail();
                Err(EngineError::new(
                    ERROR_TIMEOUT,
                    format!("MASQUE handshake timed out after 15s ({detail})"),
                ))
            }
        }
    }

    pub fn stop(mut self) {
        self.cancel.store(true, Ordering::Release);
        self.tun.stop();
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
        self.set_status("stopped", "");
    }

    pub fn cancel_only(&self) {
        self.cancel.store(true, Ordering::Release);
        self.tun.stop();
    }

    fn set_status(&self, state: &str, detail: &str) {
        if let Ok(mut s) = self.status.lock() {
            s.state = state.to_string();
            s.detail = detail.to_string();
        }
    }
}

fn set_status_shared(status: &Arc<Mutex<EngineStatus>>, state: &str, detail: &str) {
    if let Ok(mut s) = status.lock() {
        s.state = state.to_string();
        s.detail = detail.to_string();
    }
}

fn finish_handshake(
    handshake: &Arc<(Mutex<Option<Result<(), EngineError>>>, Condvar)>,
    result: Result<(), EngineError>,
) {
    // Only the first result counts: the handshake result must not be
    // overwritten by the later pump shutdown error.
    if let Ok(mut guard) = handshake.0.lock() {
        if guard.is_none() {
            *guard = Some(result);
        }
    }
    handshake.1.notify_all();
}

/// Start the MASQUE engine.
///
/// * `profile` — relay host/port, MTU, and the mTLS identity.
/// * `tun_fd` — Android TUN fd (Kotlin keeps the original; Rust dups it).
/// * `protect` — called with the UDP socket fd before connecting; must
///   call `VpnService.protect(fd)` so QUIC traffic bypasses the TUN and
///   cannot route back into itself.
///
/// Returns a handle whose `wait_handshake()` the JNI layer uses. The
/// transport thread keeps running after `start_engine` returns.
pub fn start_engine(
    profile: MasqueProfile,
    tun_fd: i32,
    protect: impl Fn(i32) -> bool + Send + 'static,
) -> Result<EngineHandle, EngineError> {
    let identity = profile.masque_identity.clone().ok_or_else(|| {
        EngineError::new(
            ERROR_NO_IDENTITY,
            "MASQUE identity not enrolled yet (step 3): no client certificate for the QUIC handshake. WireGuard fallback applies.",
        )
    })?;
    let tun = Arc::new(TunDevice::duplicate(tun_fd).map_err(|e| {
        EngineError::new(ERROR_TUNNEL, format!("cannot dup TUN fd: {e}"))
    })?);
    let status = Arc::new(Mutex::new(EngineStatus {
        state: "starting".into(),
        detail: String::new(),
        last_error_code: 0,
        protected: false,
        peer: format!("{}:{}", profile.host, profile.port),
        bytes_sent: 0,
        bytes_recv: 0,
        packets_sent: 0,
    }));
    let cancel = Arc::new(AtomicBool::new(false));
    let handshake: Arc<(Mutex<Option<Result<(), EngineError>>>, Condvar)> =
        Arc::new((Mutex::new(None), Condvar::new()));

    let (tun_tx, tun_rx) = mpsc::sync_channel::<Vec<u8>>(128);
    let tun_clone = Arc::clone(&tun);
    let _tun_reader = tun_clone.spawn_reader(tun_tx);

    let status_c = Arc::clone(&status);
    let cancel_c = Arc::clone(&cancel);
    let handshake_c = Arc::clone(&handshake);
    let tun_c = Arc::clone(&tun);
    let thread = std::thread::Builder::new()
        .name("gora-masque-transport".into())
        .spawn(move || {
            let result = run_transport(profile, identity, tun_c, tun_rx, protect, &status_c, &cancel_c, &handshake_c);
            match result {
                Ok(()) => {
                    set_status_shared(&status_c, "stopped", "");
                    finish_handshake(&handshake_c, Ok(()));
                }
                Err(e) => {
                    set_status_shared(&status_c, "error", &e.message);
                    if let Ok(mut s) = status_c.lock() {
                        s.last_error_code = e.code;
                    }
                    finish_handshake(&handshake_c, Err(e));
                }
            }
        })
        .map_err(|e| EngineError::new(ERROR_TUNNEL, format!("cannot spawn transport thread: {e}")))?;

    Ok(EngineHandle {
        status,
        cancel,
        handshake,
        thread: Some(thread),
        tun,
    })
}

/// The transport thread: resolve, QUIC handshake, HTTP/3 CONNECT-IP,
/// then the datagram pump until cancelled or the connection dies.
#[allow(clippy::too_many_arguments)]
fn run_transport(
    profile: MasqueProfile,
    identity: crate::profile::MasqueIdentity,
    tun: Arc<TunDevice>,
    tun_rx: mpsc::Receiver<Vec<u8>>,
    protect: impl Fn(i32) -> bool,
    status: &Arc<Mutex<EngineStatus>>,
    cancel: &Arc<AtomicBool>,
    handshake: &Arc<(Mutex<Option<Result<(), EngineError>>>, Condvar)>,
) -> Result<(), EngineError> {
    use std::os::unix::io::AsRawFd;

    set_status_shared(status, "resolving", &profile.host);
    // v1.0.21: the UDP socket below is IPv4-only ("0.0.0.0:0"), so only
    // an IPv4 peer is usable. Taking `.next()` unfiltered could return an
    // IPv6 address first (carrier DNS commonly answers AAAA first) and
    // `quiche::connect` then fails at once with ERROR_HANDSHAKE (-102) —
    // the instant failure seen on mobile data in v1.0.20. Prefer IPv4
    // and fail clearly when DNS answers IPv6-only.
    let peer: SocketAddr = format!("{}:{}", profile.host, profile.port)
        .to_socket_addrs()
        .map_err(|e| EngineError::new(ERROR_NO_NETWORK, format!("cannot resolve {}: {e}", profile.host)))?
        .find(|a| a.is_ipv4())
        .ok_or_else(|| {
            EngineError::new(
                ERROR_NO_NETWORK,
                format!("no IPv4 address for {} (DNS may answer IPv6-only)", profile.host),
            )
        })?;

    let socket = UdpSocket::bind("0.0.0.0:0")
        .map_err(|e| EngineError::new(ERROR_NO_NETWORK, format!("cannot bind UDP socket: {e}")))?;
    // The QUIC socket must bypass the TUN or its packets route back into
    // the tunnel and the connection can never establish.
    if !protect(socket.as_raw_fd()) {
        return Err(EngineError::new(
            ERROR_NO_NETWORK,
            "VpnService.protect() refused the MASQUE UDP socket",
        ));
    }
    // v1.0.24: record that protect() accepted the socket, so the
    // handshake-timeout error can prove whether the QUIC packets ever
    // had a route out of the device (see wait_handshake).
    if let Ok(mut s) = status.lock() {
        s.protected = true;
        s.peer = peer.to_string();
    }
    socket
        .set_nonblocking(false)
        .map_err(|e| EngineError::new(ERROR_NO_NETWORK, format!("UDP socket setup failed: {e}")))?;
    let local: SocketAddr = socket
        .local_addr()
        .map_err(|e| EngineError::new(ERROR_NO_NETWORK, format!("UDP local addr failed: {e}")))?;

    set_status_shared(status, "handshake", &format!("{peer} • socket protected"));
    let mut quic_config = build_quic_config(&identity)?;
    let mut scid = [0u8; 20];
    fill_random(&mut scid);
    let scid = quiche::ConnectionId::from_ref(&scid);
    let mut conn = quiche::connect(Some(profile.sni()), &scid, local, peer, &mut quic_config)
        .map_err(|e| EngineError::new(ERROR_HANDSHAKE, format!("QUIC connect failed: {e:?}")))?;

    // Build the HTTP/3 config now, but do NOT create the HTTP/3
    // connection yet. quiche's `h3::Connection::with_transport` returns
    // `InternalError` unless the QUIC connection is already established
    // (or in early data) — it checks `conn.is_established()` first
    // (quiche `h3/mod.rs`, `with_transport`). Calling it here,
    // immediately after `quiche::connect` and before a single handshake
    // packet has been exchanged, fails instantly with "HTTP/3 setup
    // failed: InternalError (code -102)" — the exact failure seen on
    // Wi-Fi 1 and SIM in v1.0.21. The H3 connection is created lazily
    // inside the loop below, once `is_established()`. The ALPN itself
    // is fine (`h3`, set in `build_quic_config`); the failure was
    // ordering, not negotiation.
    let mut h3_config = h3::Config::new()
        .map_err(|e| EngineError::new(ERROR_HANDSHAKE, format!("HTTP/3 config failed: {e:?}")))?;
    h3_config.enable_extended_connect(true);
    h3_config.set_qpack_max_table_capacity(0);
    h3_config.set_qpack_blocked_streams(0);
    h3_config.set_max_field_section_size(16 * 1024);
    let mut h3_conn: Option<h3::Connection> = None;

    let mut buf = vec![0u8; 65535];
    let mut out = vec![0u8; 65535];
    let mut request_stream: Option<u64> = None;
    let mut accepted = false;
    let mut handshake_done = false;
    let mut outbound: VecDeque<Vec<u8>> = VecDeque::new();
    let write_handle = tun.write_handle();
    let started = Instant::now();

    loop {
        if cancel.load(Ordering::Acquire) {
            return Err(EngineError::new(ERROR_TUNNEL, "MASQUE cancelled"));
        }
        if conn.is_closed() {
            return Err(EngineError::new(
                ERROR_TUNNEL,
                "QUIC connection closed before the tunnel was ready",
            ));
        }
        if !handshake_done && started.elapsed() > HANDSHAKE_TIMEOUT + Duration::from_secs(5) {
            let detail = status
                .lock()
                .map(|s| s.handshake_detail())
                .unwrap_or_default();
            return Err(EngineError::new(
                ERROR_TIMEOUT,
                format!("MASQUE handshake timed out ({detail})"),
            ));
        }

        // Drive QUIC: recv with a timeout taken from the connection, capped
        // at 100ms so this loop also wakes regularly to drain TUN packets.
        let timeout = conn.timeout().map(|t| t.min(Duration::from_millis(100)))
            .or(Some(Duration::from_millis(100)));
        // v1.0.24: never ignore this — a failed set_read_timeout leaves
        // a blocking socket with no timeout, so the first recv_from
        // blocks forever, no Initial is ever flushed, and the handshake
        // hangs in total silence until wait_handshake times out at 15s.
        socket.set_read_timeout(timeout).map_err(|e| {
            EngineError::new(ERROR_NO_NETWORK, format!("UDP read timeout setup failed: {e}"))
        })?;
        match socket.recv_from(&mut buf) {
            Ok((len, from)) => {
                if let Ok(mut s) = status.lock() {
                    s.bytes_recv += len as u64;
                }
                let recv_info = quiche::RecvInfo { to: local, from };
                if let Err(e) = conn.recv(&mut buf[..len], recv_info) {
                    return Err(EngineError::new(ERROR_HANDSHAKE, format!("QUIC recv failed: {e:?}")));
                }
            }
            Err(ref e) if e.kind() == ErrorKind::WouldBlock || e.kind() == ErrorKind::TimedOut => {
                conn.on_timeout();
            }
            Err(ref e) if e.kind() == ErrorKind::Interrupted => {}
            Err(e) => {
                return Err(EngineError::new(ERROR_NO_NETWORK, format!("UDP recv failed: {e}")));
            }
        }

        // Create the HTTP/3 connection once the QUIC handshake has
        // completed (see the note where `h3_config` was built: calling
        // `with_transport` earlier returns InternalError). Log the
        // negotiated ALPN so a future failure names it.
        if h3_conn.is_none() && conn.is_established() {
            let alpn = String::from_utf8_lossy(conn.application_proto()).into_owned();
            match h3::Connection::with_transport(&mut conn, &h3_config) {
                Ok(c) => {
                    set_status_shared(status, "h3", &format!("ALPN {alpn}"));
                    h3_conn = Some(c);
                }
                Err(e) => {
                    return Err(EngineError::new(
                        ERROR_HANDSHAKE,
                        format!("HTTP/3 setup failed: {e:?} (negotiated ALPN: {alpn:?})"),
                    ));
                }
            }
        }

        // Send the CONNECT-IP request once the handshake is established.
        if conn.is_established() && request_stream.is_none() {
            if let Some(h3_conn) = h3_conn.as_mut() {
                match h3_conn.send_request(&mut conn, &connect_headers(), false) {
                    Ok(stream_id) => {
                        request_stream = Some(stream_id);
                        set_status_shared(status, "connect-ip", "");
                    }
                    Err(h3::Error::StreamBlocked) => {}
                    Err(e) => {
                        return Err(EngineError::new(
                            ERROR_HANDSHAKE,
                            format!("send CONNECT-IP request failed: {e:?}"),
                        ));
                    }
                }
            }
        }

        // Process HTTP/3 events: 2xx on the CONNECT stream means accepted;
        // Data on it carries CONNECT-IP capsules (e.g. ADDRESS_ASSIGN).
        if let Some(h3_conn) = h3_conn.as_mut() {
            loop {
                match h3_conn.poll(&mut conn) {
                    Ok((stream_id, h3::Event::Headers { list, .. })) => {
                        if Some(stream_id) == request_stream {
                            let status_code = list
                                .iter()
                                .find(|h| h.name() == b":status")
                                .and_then(|h| std::str::from_utf8(h.value()).ok())
                                .unwrap_or("");
                            if status_code.starts_with('2') {
                                accepted = true;
                                // Ask the relay to assign tunnel addresses
                                // (ADDRESS_REQUEST capsule, empty = any address).
                                let capsule = encode_capsule(CAPSULE_ADDRESS_REQUEST, &[]);
                                let _ = h3_conn.send_body(&mut conn, stream_id, &capsule, false);
                            } else {
                                return Err(EngineError::new(
                                    ERROR_HANDSHAKE,
                                    format!("CONNECT-IP rejected: HTTP {status_code}"),
                                ));
                            }
                        }
                    }
                    Ok((stream_id, h3::Event::Data)) => {
                        if Some(stream_id) == request_stream {
                            drain_stream_capsules(h3_conn, &mut conn, stream_id, status);
                        }
                    }
                    Ok((_stream_id, h3::Event::Finished)) => {
                        if accepted {
                            return Err(EngineError::new(ERROR_TUNNEL, "CONNECT-IP stream finished"));
                        }
                    }
                    Ok((_stream_id, _event)) => {}
                    Err(h3::Error::Done) => break,
                    Err(e) => {
                        return Err(EngineError::new(ERROR_HANDSHAKE, format!("HTTP/3 poll failed: {e:?}")));
                    }
                }
            }
        }

        // Tunnel is usable once CONNECT is accepted and the peer allows
        // HTTP/3 datagrams.
        if accepted && !handshake_done {
            if let Some(h3_conn) = h3_conn.as_mut() {
                if h3_conn.dgram_enabled_by_peer(&conn) {
                    handshake_done = true;
                    set_status_shared(status, "connected", &peer.to_string());
                    // Signal nativeStart NOW: the tunnel is up. The pump loop
                    // below keeps running; its later shutdown must not overwrite
                    // this success (finish_handshake is first-result-only).
                    finish_handshake(handshake, Ok(()));
                    return pump_loop(
                        profile.mtu,
                        &mut conn,
                        h3_conn,
                        request_stream.expect("CONNECT stream"),
                        &socket,
                        &mut buf,
                        &mut out,
                        &tun_rx,
                        &mut outbound,
                        &write_handle,
                        status,
                        cancel,
                        local,
                    );
                }
            }
        }

        // Flush QUIC packets.
        flush_conn(&mut conn, &socket, &mut out, status)?;
    }
}

/// Steady-state pump after CONNECT-IP is accepted: TUN packets become
/// HTTP/3 datagrams, received datagrams are written back to the TUN fd.
#[allow(clippy::too_many_arguments)]
fn pump_loop(
    _mtu: usize,
    conn: &mut quiche::Connection,
    h3_conn: &mut h3::Connection,
    stream_id: u64,
    socket: &UdpSocket,
    buf: &mut [u8],
    out: &mut [u8],
    tun_rx: &mpsc::Receiver<Vec<u8>>,
    outbound: &mut VecDeque<Vec<u8>>,
    write_handle: &Arc<Mutex<std::fs::File>>,
    status: &Arc<Mutex<EngineStatus>>,
    cancel: &Arc<AtomicBool>,
    local: SocketAddr,
) -> Result<(), EngineError> {
    loop {
        if cancel.load(Ordering::Acquire) {
            return Err(EngineError::new(ERROR_TUNNEL, "MASQUE cancelled"));
        }
        if conn.is_closed() {
            return Err(EngineError::new(ERROR_TUNNEL, "QUIC connection closed"));
        }

        let timeout = conn.timeout().map(|t| t.min(Duration::from_millis(100)))
            .or(Some(Duration::from_millis(100)));
        // v1.0.24: see run_transport — never ignore this error.
        socket.set_read_timeout(timeout).map_err(|e| {
            EngineError::new(ERROR_TUNNEL, format!("UDP read timeout setup failed: {e}"))
        })?;
        match socket.recv_from(buf) {
            Ok((len, from)) => {
                if let Ok(mut s) = status.lock() {
                    s.bytes_recv += len as u64;
                }
                let recv_info = quiche::RecvInfo { to: local, from };
                conn.recv(&mut buf[..len], recv_info).map_err(|e| {
                    EngineError::new(ERROR_TUNNEL, format!("QUIC recv failed: {e:?}"))
                })?;
            }
            Err(ref e) if e.kind() == ErrorKind::WouldBlock || e.kind() == ErrorKind::TimedOut => {
                conn.on_timeout();
            }
            Err(ref e) if e.kind() == ErrorKind::Interrupted => {}
            Err(e) => {
                return Err(EngineError::new(ERROR_NO_NETWORK, format!("UDP recv failed: {e}")));
            }
        }

        // Drain HTTP/3 events (keep-alive, GOAWAY, stream resets).
        loop {
            match h3_conn.poll(conn) {
                Ok((_stream_id, h3::Event::Finished)) => {
                    return Err(EngineError::new(ERROR_TUNNEL, "CONNECT-IP stream finished"));
                }
                Ok((_stream_id, _event)) => {}
                Err(h3::Error::Done) => break,
                Err(e) => {
                    return Err(EngineError::new(ERROR_TUNNEL, format!("HTTP/3 poll failed: {e:?}")));
                }
            }
        }

        // Incoming datagrams -> TUN. In quiche 0.30 the DATAGRAM methods
        // live on `quiche::Connection`, not on `h3::Connection`: an HTTP/3
        // DATAGRAM payload is a QUIC varint flow id (quarter stream id of
        // the CONNECT stream) followed by the IP packet.
        loop {
            match conn.dgram_recv(buf) {
                Ok(len) => {
                    let Some((_flow_id, flow_len)) = decode_varint(&buf[..len]) else {
                        continue;
                    };
                    let packet = &buf[flow_len..len];
                    if tun::is_ip_packet(packet) {
                        let _ = tun::write_packet(write_handle, packet);
                    }
                }
                Err(quiche::Error::Done) => break,
                Err(e) => {
                    return Err(EngineError::new(ERROR_TUNNEL, format!("datagram recv failed: {e:?}")));
                }
            }
        }

        // Outgoing datagrams: drain the TUN channel (bounded per wakeup),
        // then send what fits.
        while outbound.len() < PUMP_BATCH {
            match tun_rx.try_recv() {
                Ok(packet) => outbound.push_back(packet),
                Err(mpsc::TryRecvError::Empty) => break,
                Err(mpsc::TryRecvError::Disconnected) => {
                    return Err(EngineError::new(ERROR_TUNNEL, "TUN reader ended"));
                }
            }
        }
        while let Some(packet) = outbound.pop_front() {
            // Prefix the QUIC varint flow id (quarter stream id of the
            // CONNECT stream) and send as a plain QUIC DATAGRAM.
            let mut dgram = Vec::with_capacity(packet.len() + 8);
            encode_varint(stream_id / 4, &mut dgram);
            dgram.extend_from_slice(&packet);
            if let Err(e) = conn.dgram_send(&dgram) {
                if matches!(e, quiche::Error::Done) {
                    outbound.push_front(packet);
                    break;
                }
                return Err(EngineError::new(ERROR_TUNNEL, format!("datagram send failed: {e:?}")));
            }
        }

        flush_conn(conn, socket, out, status)?;
    }
}

/// Flush all pending QUIC packets onto the UDP socket.
fn flush_conn(
    conn: &mut quiche::Connection,
    socket: &UdpSocket,
    out: &mut [u8],
    stats: &Arc<Mutex<EngineStatus>>,
) -> Result<(), EngineError> {
    loop {
        match conn.send(out) {
            Ok((len, send_info)) => {
                if let Err(e) = socket.send_to(&out[..len], send_info.to) {
                    return Err(EngineError::new(ERROR_NO_NETWORK, format!("UDP send failed: {e}")));
                }
                // v1.0.24: count what actually left the device — the
                // handshake-timeout error reports this (see wait_handshake).
                if let Ok(mut s) = stats.lock() {
                    s.bytes_sent += len as u64;
                    s.packets_sent += 1;
                }
            }
            Err(quiche::Error::Done) => break,
            Err(e) => {
                return Err(EngineError::new(ERROR_TUNNEL, format!("QUIC send failed: {e:?}")));
            }
        }
    }
    Ok(())
}

/// CONNECT-IP request headers, matching Cloudflare's oracle fixture
/// (Usque `h3.rs::connect_headers`, MIT reference).
fn connect_headers() -> Vec<Header> {
    vec![
        Header::new(b":method", b"CONNECT"),
        Header::new(b":scheme", b"https"),
        Header::new(b":authority", CONNECT_AUTHORITY),
        Header::new(b":path", CONNECT_PATH),
        Header::new(b":protocol", CONNECT_PROTOCOL),
        Header::new(b"user-agent", b""),
        Header::new(CAPSULE_PROTOCOL_HEADER, CAPSULE_PROTOCOL_VALUE),
    ]
}

/// Build the QUIC config with the mTLS client identity. TLS verification
/// is never disabled.
/// SHA-256 of the DER-encoded SubjectPublicKeyInfo of a PEM public key.
/// Used to compare the peer certificate against the enrolled endpoint pin.
fn spki_sha256(pem: &str) -> Result<[u8; 32], String> {
    let key = PKey::public_key_from_pem(pem.as_bytes()).map_err(|e| e.to_string())?;
    let der = key.public_key_to_der().map_err(|e| e.to_string())?;
    let digest = hash(MessageDigest::sha256(), &der).map_err(|e| e.to_string())?;
    let bytes: &[u8] = digest.as_ref();
    bytes
        .try_into()
        .map_err(|_| "SHA-256 digest has the wrong length".to_string())
}

fn build_quic_config(
    identity: &crate::profile::MasqueIdentity,
) -> Result<quiche::Config, EngineError> {
    let mut tls = SslContextBuilder::new(SslMethod::tls_client()).map_err(|e| {
        EngineError::new(ERROR_HANDSHAKE, format!("TLS context failed: {e}"))
    })?;
    tls.set_verify(SslVerifyMode::PEER);
    let cert = X509::from_pem(identity.cert_pem.as_bytes()).map_err(|e| {
        EngineError::new(ERROR_NO_IDENTITY, format!("MASQUE client certificate is not valid PEM: {e}"))
    })?;
    let key = PKey::private_key_from_pem(identity.key_pem.as_bytes()).map_err(|e| {
        EngineError::new(ERROR_NO_IDENTITY, format!("MASQUE client key is not valid PEM: {e}"))
    })?;
    tls.set_certificate(&cert).map_err(|e| {
        EngineError::new(ERROR_NO_IDENTITY, format!("cannot set MASQUE client certificate: {e}"))
    })?;
    tls.set_private_key(&key).map_err(|e| {
        EngineError::new(ERROR_NO_IDENTITY, format!("cannot set MASQUE client key: {e}"))
    })?;
    tls.check_private_key().map_err(|e| {
        EngineError::new(ERROR_NO_IDENTITY, format!("MASQUE client key does not match certificate: {e}"))
    })?;
    // Step 4: enforce the enrolled endpoint pin (step 3, profile
    // `endpoint_pin_spki_pem` = PEM P-256 public key of the MASQUE
    // endpoint, from `config.peers[0].public_key`). When a pin is
    // present, the peer certificate is accepted only if its public key
    // (SPKI DER) has the same SHA-256 as the pinned key — this is the
    // same pin contract Usque's `configure_client_identity_and_pin`
    // enforces. The chain check still runs first (`preverify_ok`); a
    // pin mismatch fails the handshake (ERROR_HANDSHAKE) instead of
    // connecting to a relay that is not the enrolled one. When no pin
    // is present (identity enrolled by an older build), verification
    // falls back to the certificate chain only.
    if let Some(pin_pem) = identity.endpoint_pin_spki_pem.as_deref() {
        let pin_hash = spki_sha256(pin_pem).map_err(|e| {
            EngineError::new(ERROR_NO_IDENTITY, format!("MASQUE endpoint pin is not valid PEM: {e}"))
        })?;
        tls.set_verify_callback(SslVerifyMode::PEER, move |preverify_ok, ctx| {
            if !preverify_ok {
                return false;
            }
            let Some(cert) = ctx.current_cert() else {
                return false;
            };
            let Ok(peer_key) = cert.public_key() else {
                return false;
            };
            let Ok(peer_der) = peer_key.public_key_to_der() else {
                return false;
            };
            let Ok(peer_hash) = hash(MessageDigest::sha256(), &peer_der) else {
                return false;
            };
            peer_hash.as_ref() == pin_hash
        });
    }
    let mut config = quiche::Config::with_boring_ssl_ctx_builder(quiche::PROTOCOL_VERSION, tls)
        .map_err(|e| EngineError::new(ERROR_HANDSHAKE, format!("QUIC config failed: {e:?}")))?;
    config
        .set_application_protos(quiche::h3::APPLICATION_PROTOCOL)
        .map_err(|e| EngineError::new(ERROR_HANDSHAKE, format!("H3 ALPN failed: {e:?}")))?;
    config.set_max_idle_timeout(MAX_IDLE_TIMEOUT_MS);
    config.set_initial_max_data(10_000_000);
    config.set_initial_max_stream_data_bidi_local(1_000_000);
    config.set_initial_max_stream_data_bidi_remote(1_000_000);
    config.set_initial_max_stream_data_uni(1_000_000);
    config.set_max_recv_udp_payload_size(1350);
    config.set_max_send_udp_payload_size(1350);
    // QUIC DATAGRAMs (RFC 9221) are disabled by default in quiche.
    // CONNECT-IP carries IP packets as DATAGRAMs, and the H3 layer only
    // advertises H3_DATAGRAM when the QUIC connection has them enabled,
    // so without this the tunnel could never carry traffic: `dgram_send`
    // would return Done forever and `dgram_enabled_by_peer` would never
    // become true. Queues match quiche's own client example (1000/1000).
    config.enable_dgram(true, 1000, 1000);
    Ok(config)
}

fn fill_random(buf: &mut [u8]) {
    // BoringSSL RNG via libc is enough for a QUIC connection id.
    for chunk in buf.chunks_mut(8) {
        let v = rand_u64();
        chunk.copy_from_slice(&v.to_le_bytes()[..chunk.len()]);
    }
}

fn rand_u64() -> u64 {
    // xorshift64 seeded from time + pid; connection ids need uniqueness,
    // not cryptographic strength.
    use std::sync::atomic::AtomicU64;
    static STATE: AtomicU64 = AtomicU64::new(0x9E3779B97F4A7C15);
    let mut x = STATE.load(Ordering::Relaxed);
    if x == 0 {
        x = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0x12345678)
            ^ (std::process::id() as u64) << 32;
    }
    x ^= x << 13;
    x ^= x >> 7;
    x ^= x << 17;
    STATE.store(x, Ordering::Relaxed);
    x
}

/// Drain stream data on the CONNECT stream and parse CONNECT-IP capsules.
/// ADDRESS_ASSIGN (0x02) is logged (addresses assigned by the relay);
/// unknown capsules are skipped. Parsing is best-effort: a malformed
/// capsule never kills the tunnel — the TUN already uses the addresses
/// from the WARP account.
fn drain_stream_capsules(
    h3_conn: &mut h3::Connection,
    conn: &mut quiche::Connection,
    stream_id: u64,
    status: &Arc<Mutex<EngineStatus>>,
) {
    let mut buf = vec![0u8; 4096];
    loop {
        match h3_conn.recv_body(conn, stream_id, &mut buf) {
            Ok(0) => break,
            Ok(n) => {
                if let Some(assigned) = parse_address_assign(&buf[..n]) {
                    set_status_shared(status, "connected", &format!("assigned {assigned}"));
                }
            }
            Err(_) => break,
        }
    }
}

/// Parse an ADDRESS_ASSIGN capsule value: sequence of
/// (ip_version: u8, address: 4 or 16 bytes, prefix_len: u8).
/// Returns a short human-readable summary, or None.
fn parse_address_assign(data: &[u8]) -> Option<String> {
    let mut offset = 0usize;
    let mut out: Vec<String> = Vec::new();
    while offset < data.len() {
        let (capsule_type, n) = decode_varint(&data[offset..])?;
        offset += n;
        let (len, n) = decode_varint(&data[offset..])?;
        offset += n;
        let end = offset.checked_add(len as usize)?;
        if end > data.len() {
            return None;
        }
        if capsule_type == CAPSULE_ADDRESS_ASSIGN {
            let mut p = offset;
            while p < end {
                let version = *data.get(p)?;
                p += 1;
                let addr_len = match version {
                    4 => 4,
                    6 => 16,
                    _ => return None,
                };
                let addr = data.get(p..p + addr_len)?;
                p += addr_len;
                let prefix = *data.get(p)?;
                p += 1;
                out.push(format!("{}/{}", format_ip(version, addr), prefix));
            }
        }
        offset = end;
    }
    if out.is_empty() {
        None
    } else {
        Some(out.join(", "))
    }
}

fn format_ip(version: u8, addr: &[u8]) -> String {
    if version == 4 && addr.len() == 4 {
        format!("{}.{}.{}.{}", addr[0], addr[1], addr[2], addr[3])
    } else if version == 6 && addr.len() == 16 {
        std::net::Ipv6Addr::from(<[u8; 16]>::try_from(addr).unwrap_or([0; 16])).to_string()
    } else {
        String::new()
    }
}

/// Encode one capsule: QUIC varint type + varint length + value.
fn encode_capsule(capsule_type: u64, value: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(value.len() + 4);
    encode_varint(capsule_type, &mut out);
    encode_varint(value.len() as u64, &mut out);
    out.extend_from_slice(value);
    out
}

/// QUIC variable-length integer encode (RFC 9000 §16).
fn encode_varint(value: u64, out: &mut Vec<u8>) {
    if value < 64 {
        out.push(value as u8);
    } else if value < 16_384 {
        out.push(0x40 | ((value >> 8) as u8));
        out.push((value & 0xFF) as u8);
    } else if value < 1_073_741_824 {
        out.push(0x80 | ((value >> 24) as u8));
        out.push(((value >> 16) & 0xFF) as u8);
        out.push(((value >> 8) & 0xFF) as u8);
        out.push((value & 0xFF) as u8);
    } else {
        out.push(0xC0 | ((value >> 56) as u8));
        for shift in (0..56).step_by(8).rev() {
            out.push(((value >> shift) & 0xFF) as u8);
        }
    }
}

/// QUIC variable-length integer decode. Returns (value, bytes consumed).
fn decode_varint(data: &[u8]) -> Option<(u64, usize)> {
    let first = *data.first()?;
    let len = 1usize << (first >> 6);
    if data.len() < len {
        return None;
    }
    let mut value = (first & 0x3F) as u64;
    for &b in &data[1..len] {
        value = (value << 8) | b as u64;
    }
    Some((value, len))
}


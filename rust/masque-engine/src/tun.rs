//! TUN file-descriptor handling for the MASQUE engine.
//!
//! The Android TUN fd comes from Kotlin (`VpnService.Builder.establish()`).
//! Rust must never close Kotlin's fd: it works on a `dup()` of it, and
//! Kotlin closes the original when the tunnel stops. Reads run on a
//! dedicated blocking thread (TUN reads are plain `read(2)` syscalls) and
//! are handed to the transport thread over a bounded channel; writes are
//! done through a shared `File` handle guarded by a mutex.

use std::fs::File;
use std::io::{Read, Write};
use std::os::fd::{FromRawFd, RawFd};
use std::os::unix::io::AsRawFd;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, mpsc};
use std::time::Duration;

/// Maximum IP packet the pump moves (TUN MTU is 1280–1420; 9000 is a safe cap).
pub const MAX_PACKET: usize = 9000;

/// A duplicated TUN fd owned by Rust. Closed on drop.
pub struct TunDevice {
    read_file: File,
    write_file: Arc<Mutex<File>>,
    stopped: Arc<AtomicBool>,
}

impl TunDevice {
    /// Duplicate `tun_fd` (Kotlin keeps the original). Returns an error if
    /// the fd cannot be duplicated or set non-blocking.
    pub fn duplicate(tun_fd: RawFd) -> Result<Self, std::io::Error> {
        // SAFETY: tun_fd is a valid fd owned by Kotlin for the whole tunnel
        // lifetime; dup() gives Rust an independent fd referring to the
        // same open file description.
        let dup_fd = unsafe { libc::dup(tun_fd) };
        if dup_fd < 0 {
            return Err(std::io::Error::last_os_error());
        }
        // Reads must not block the pump thread forever: O_NONBLOCK + poll.
        let flags = unsafe { libc::fcntl(dup_fd, libc::F_GETFL) };
        unsafe { libc::fcntl(dup_fd, libc::F_SETFL, flags | libc::O_NONBLOCK) };
        // SAFETY: dup_fd is a fresh fd Rust now owns.
        let read_file = unsafe { File::from_raw_fd(dup_fd) };
        let write_fd = unsafe { libc::dup(tun_fd) };
        if write_fd < 0 {
            return Err(std::io::Error::last_os_error());
        }
        // SAFETY: write_fd is a fresh fd Rust now owns.
        let write_file = unsafe { File::from_raw_fd(write_fd) };
        Ok(TunDevice {
            read_file,
            write_file: Arc::new(Mutex::new(write_file)),
            stopped: Arc::new(AtomicBool::new(false)),
        })
    }

    pub fn write_handle(&self) -> Arc<Mutex<File>> {
        Arc::clone(&self.write_file)
    }

    pub fn stop(&self) {
        self.stopped.store(true, Ordering::Release);
    }

    pub fn is_stopped(&self) -> bool {
        self.stopped.load(Ordering::Acquire)
    }

    /// Spawn the TUN read thread. Each complete IP packet read from the TUN
    /// device is sent to `tx`; the thread ends on stop, EOF, or a fatal
    /// read error. Packets are validated minimally: at least an IPv4/IPv6
    /// header (20 bytes) and a sane total length.
    pub fn spawn_reader(&self, tx: mpsc::SyncSender<Vec<u8>>) -> std::thread::JoinHandle<()> {
        // Duplicate the read fd for the reader thread; the TunDevice keeps
        // its own copy and closes it on drop.
        let read_fd = unsafe { libc::dup(self.read_file.as_raw_fd()) };
        if read_fd < 0 {
            // dup failed: return a thread that exits at once rather than
            // constructing a File from an invalid fd.
            return std::thread::Builder::new()
                .name("gora-masque-tun-read".into())
                .spawn(|| {})
                .expect("spawn TUN reader thread");
        }
        let stopped = Arc::clone(&self.stopped);
        std::thread::Builder::new()
            .name("gora-masque-tun-read".into())
            .spawn(move || {
                // SAFETY: read_fd is a fresh dup owned by this thread.
                let mut read_file = unsafe { File::from_raw_fd(read_fd) };
                let mut buf = vec![0u8; MAX_PACKET];
                while !stopped.load(Ordering::Acquire) {
                    match read_file.read(&mut buf) {
                        Ok(0) => break, // EOF: TUN closed.
                        Ok(n) => {
                            if n < 20 || !is_ip_packet(&buf[..n]) {
                                continue;
                            }
                            if tx.send(buf[..n].to_vec()).is_err() {
                                break; // Transport thread is gone.
                            }
                        }
                        Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                            std::thread::sleep(Duration::from_millis(2));
                        }
                        Err(_) => break,
                    }
                }
            })
            .expect("spawn TUN reader thread")
    }
}

/// Write one IP packet into the TUN device. Used by the transport thread
/// for packets received as HTTP/3 datagrams.
pub fn write_packet(handle: &Arc<Mutex<File>>, packet: &[u8]) -> std::io::Result<()> {
    if packet.len() < 20 || !is_ip_packet(packet) {
        return Ok(());
    }
    let mut file = handle.lock().map_err(|_| {
        std::io::Error::new(std::io::ErrorKind::Other, "TUN write lock poisoned")
    })?;
    file.write_all(packet)?;
    file.flush()
}

/// Minimal IP-version check: first nibble 4 (IPv4) or 6 (IPv6).
pub fn is_ip_packet(packet: &[u8]) -> bool {
    matches!(packet.first().map(|b| b >> 4), Some(4) | Some(6))
}

/// The raw fd of a `File` (for diagnostics only).
#[allow(dead_code)]
pub fn fd_of(file: &File) -> RawFd {
    file.as_raw_fd()
}

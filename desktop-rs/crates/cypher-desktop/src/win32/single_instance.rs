use std::fs::{self, File, OpenOptions};
use std::io::{BufRead, BufReader, Write};
use std::net::{TcpListener, TcpStream};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

/// Ensures only a single Cypher Desktop instance runs per `data_dir`.
/// Secondary launches signal the primary instance to restore/focus and optionally pass a file path.
pub struct SingleInstance {
    _lock_file: File,
    running: Arc<AtomicBool>,
    rx: Mutex<Receiver<Option<String>>>,
}

impl SingleInstance {
    /// Returns `Some(SingleInstance)` if this process is the primary instance, or `None` if an
    /// existing instance was notified.
    pub fn acquire_or_notify(data_dir: &Path, pack_path: Option<&str>) -> Option<Self> {
        let _ = fs::create_dir_all(data_dir);
        let lock_path = data_dir.join("cypher.lock");
        let port_path = data_dir.join("cypher.port");

        let lock_file = OpenOptions::new()
            .create(true)
            .read(true)
            .write(true)
            .truncate(false)
            .open(&lock_path)
            .ok()?;

        if !try_lock_exclusive(&lock_file) {
            notify_existing_instance(&port_path, pack_path);
            return None;
        }

        let (tx, rx) = mpsc::channel();
        let running = Arc::new(AtomicBool::new(true));

        if let Ok(listener) = TcpListener::bind("127.0.0.1:0") {
            if let Ok(addr) = listener.local_addr() {
                let _ = fs::write(&port_path, addr.port().to_string());
            }
            let _ = listener.set_nonblocking(true);
            let run_flag = Arc::clone(&running);
            thread::Builder::new()
                .name("cypher-single-instance".into())
                .spawn(move || {
                    while run_flag.load(Ordering::Acquire) {
                        match listener.accept() {
                            Ok((mut stream, _)) => {
                                let _ = stream.set_read_timeout(Some(Duration::from_millis(1500)));
                                let mut line = String::new();
                                {
                                    let mut reader = BufReader::new(&stream);
                                    let _ = reader.read_line(&mut line);
                                }
                                let trimmed = line.trim();
                                let arg = trimmed
                                    .strip_prefix("OPEN:")
                                    .map(str::trim)
                                    .filter(|s| !s.is_empty())
                                    .map(String::from);
                                let _ = stream.write_all(b"OK\n");
                                let _ = stream.flush();
                                let _ = tx.send(arg);
                            }
                            Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                                thread::sleep(Duration::from_millis(100));
                            }
                            Err(_) => break,
                        }
                    }
                })
                .ok();
        }

        Some(Self {
            _lock_file: lock_file,
            running,
            rx: Mutex::new(rx),
        })
    }

    pub fn poll_restore_request(&self) -> Option<Option<String>> {
        self.rx.lock().ok()?.try_recv().ok()
    }
}

impl Drop for SingleInstance {
    fn drop(&mut self) {
        self.running.store(false, Ordering::Release);
    }
}

fn notify_existing_instance(port_path: &Path, pack_path: Option<&str>) {
    let Ok(port_str) = fs::read_to_string(port_path) else {
        return;
    };
    let Ok(port) = port_str.trim().parse::<u16>() else {
        return;
    };
    if let Ok(mut stream) = TcpStream::connect(("127.0.0.1", port)) {
        let _ = stream.set_read_timeout(Some(Duration::from_millis(1500)));
        let msg = match pack_path.filter(|s| !s.trim().is_empty()) {
            Some(p) => format!("OPEN:{p}\n"),
            None => "SHOW\n".to_string(),
        };
        let _ = stream.write_all(msg.as_bytes());
        let _ = stream.flush();
        let mut resp = String::new();
        let mut reader = BufReader::new(&stream);
        let _ = reader.read_line(&mut resp);
    }
}

#[cfg(windows)]
fn try_lock_exclusive(file: &File) -> bool {
    use std::os::windows::io::AsRawHandle;
    use windows::Win32::Foundation::HANDLE;
    use windows::Win32::Storage::FileSystem::{
        LockFileEx, LOCKFILE_EXCLUSIVE_LOCK, LOCKFILE_FAIL_IMMEDIATELY,
    };
    use windows::Win32::System::IO::OVERLAPPED;

    let handle = HANDLE(file.as_raw_handle());
    let mut overlapped = OVERLAPPED::default();
    unsafe {
        LockFileEx(
            handle,
            LOCKFILE_EXCLUSIVE_LOCK | LOCKFILE_FAIL_IMMEDIATELY,
            0,
            1,
            0,
            &mut overlapped,
        )
        .is_ok()
    }
}

#[cfg(not(windows))]
fn try_lock_exclusive(_file: &File) -> bool {
    true
}

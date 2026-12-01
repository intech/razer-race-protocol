//! kraken-rgb — controls the RGB lighting of the Razer Kraken V4 on Linux.
//!
//! Through the standard HID LampArray (Usage Page 0x59) on /dev/hidrawN.
//! Dependencies: `libc` only (raw HIDIOCSFEATURE/HIDIOCGFEATURE ioctls).
//! Confirmed physically: 9 RGB lamps, full color control. See README.md.

use std::fs;
use std::io;
use std::os::unix::io::RawFd;
use std::process::ExitCode;

const VID: u32 = 0x1532;
const PID: u32 = 0x056B;

// --- ioctl _IOC (linux/asm-generic/ioctl.h) ---
const IOC_WRITE: u64 = 1;
const IOC_READ: u64 = 2;

const fn ioc(dir: u64, typ: u8, nr: u64, size: u64) -> u64 {
    (dir << 30) | ((typ as u64) << 8) | (nr << 0) | (size << 16)
}

fn hidiocsfeature(size: usize) -> libc::c_ulong {
    ioc(IOC_WRITE | IOC_READ, b'H', 0x06, size as u64) as libc::c_ulong
}

fn hidiocgfeature(size: usize) -> libc::c_ulong {
    ioc(IOC_WRITE | IOC_READ, b'H', 0x07, size as u64) as libc::c_ulong
}

// Report IDs of the LampArray collection (page 0x59), all Feature
const RID_ATTRS: u8 = 0x31;
const RID_LAMP_REQ: u8 = 0x32;
const RID_LAMP_RESP: u8 = 0x33;
const RID_RANGE_UPDATE: u8 = 0x35;
const RID_CONTROL: u8 = 0x36;

const SZ_ATTRS: usize = 2 + 5 * 4; // 22
const SZ_LAMP_RESP: usize = 2 + 5 * 4 + 6; // 28

const LAMP_UPDATE_COMPLETE: u8 = 0x01;

/// RAII wrapper around a hidraw file descriptor.
struct Device {
    path: String,
    fd: RawFd,
}

impl Drop for Device {
    fn drop(&mut self) {
        unsafe { libc::close(self.fd) };
    }
}

impl Device {
    fn open(explicit: Option<&str>) -> io::Result<Device> {
        let path = match explicit {
            Some(p) => p.to_string(),
            None => find_hidraw()?,
        };
        let c_path = std::ffi::CString::new(path.clone()).unwrap();
        let fd = unsafe { libc::open(c_path.as_ptr(), libc::O_RDWR) };
        if fd < 0 {
            let e = io::Error::last_os_error();
            if e.raw_os_error() == Some(libc::EACCES) {
                return Err(io::Error::new(
                    io::ErrorKind::PermissionDenied,
                    format!(
                        "no access to {path}: install the udev rule \
                         (udev/99-razer-kraken-v4.rules) or run through sudo"
                    ),
                ));
            }
            return Err(e);
        }
        Ok(Device { path, fd })
    }

    fn get_feature(&self, report_id: u8, payload_size: usize) -> io::Result<Vec<u8>> {
        let mut buf = vec![0u8; 1 + payload_size];
        buf[0] = report_id;
        let rc = unsafe {
            libc::ioctl(self.fd, hidiocgfeature(buf.len()), buf.as_mut_ptr())
        };
        if rc < 0 {
            return Err(io::Error::last_os_error());
        }
        Ok(buf)
    }

    fn set_feature(&self, report_id: u8, payload: &[u8]) -> io::Result<()> {
        let mut buf = Vec::with_capacity(1 + payload.len());
        buf.push(report_id);
        buf.extend_from_slice(payload);
        let rc = unsafe {
            libc::ioctl(self.fd, hidiocsfeature(buf.len()), buf.as_mut_ptr())
        };
        if rc < 0 {
            return Err(io::Error::last_os_error());
        }
        Ok(())
    }

    fn lamp_count(&self) -> io::Result<u16> {
        let buf = self.get_feature(RID_ATTRS, SZ_ATTRS)?;
        Ok(u16::from_le_bytes([buf[1], buf[2]]))
    }

    /// on=true — the firmware is in control (its built-in effect); false — the host is.
    fn set_autonomous(&self, on: bool) -> io::Result<()> {
        self.set_feature(RID_CONTROL, &[on as u8])
    }

    /// Fill all lamps [0..count-1] with a single color.
    fn fill(&self, rgb: (u8, u8, u8), count: u16, intensity: u8) -> io::Result<()> {
        let (r, g, b) = rgb;
        let end = count.saturating_sub(1);
        let mut p = Vec::with_capacity(9);
        p.push(LAMP_UPDATE_COMPLETE);
        p.extend_from_slice(&0u16.to_le_bytes()); // start
        p.extend_from_slice(&end.to_le_bytes()); // end
        p.extend_from_slice(&[r, g, b, intensity]);
        self.set_feature(RID_RANGE_UPDATE, &p)
    }

    /// Write a raw OUTPUT report via write() (first byte = report id).
    fn write_out(&self, payload: &[u8]) -> io::Result<()> {
        let n = unsafe {
            libc::write(self.fd, payload.as_ptr() as *const libc::c_void, payload.len())
        };
        if n < 0 {
            return Err(io::Error::last_os_error());
        }
        Ok(())
    }

    fn info(&self) -> io::Result<()> {
        let b = self.get_feature(RID_ATTRS, SZ_ATTRS)?;
        let n = u16::from_le_bytes([b[1], b[2]]);
        let u32at = |o: usize| u32::from_le_bytes([b[o], b[o + 1], b[o + 2], b[o + 3]]);
        let (w, h, d, kind, interval) = (u32at(3), u32at(7), u32at(11), u32at(15), u32at(19));
        println!("LampCount={n} bbox={w}x{h}x{d}um kind={kind} min_interval={interval}us");
        for lid in 0..n {
            self.set_feature(RID_LAMP_REQ, &lid.to_le_bytes())?;
            let r = self.get_feature(RID_LAMP_RESP, SZ_LAMP_RESP)?;
            let rid = u16::from_le_bytes([r[1], r[2]]);
            let g = |o: usize| u32::from_le_bytes([r[o], r[o + 1], r[o + 2], r[o + 3]]);
            let (px, py, pz) = (g(3), g(7), g(11));
            let (rc, gc, bc, ic, prog) = (r[23], r[24], r[25], r[26], r[27]);
            println!(
                "  lamp[{rid}] pos=({px},{py},{pz}) levels R{rc}G{gc}B{bc}I{ic} programmable={prog}"
            );
        }
        Ok(())
    }
}

fn find_hidraw() -> io::Result<String> {
    for entry in fs::read_dir("/sys/class/hidraw")? {
        let name = entry?.file_name();
        let name = name.to_string_lossy();
        let uevent_path = format!("/sys/class/hidraw/{name}/device/uevent");
        let Ok(uevent) = fs::read_to_string(&uevent_path) else {
            continue;
        };
        for line in uevent.lines() {
            // HID_ID=0003:00001532:0000056B
            if let Some(rest) = line.strip_prefix("HID_ID=") {
                let parts: Vec<&str> = rest.split(':').collect();
                if parts.len() == 3 {
                    let vid = u32::from_str_radix(parts[1], 16).unwrap_or(0);
                    let pid = u32::from_str_radix(parts[2], 16).unwrap_or(0);
                    if vid == VID && pid == PID {
                        return Ok(format!("/dev/{name}"));
                    }
                }
            }
        }
    }
    Err(io::Error::new(
        io::ErrorKind::NotFound,
        "Kraken V4 (1532:056b) hidraw node not found",
    ))
}

fn parse_rgb(args: &[String]) -> Result<(u8, u8, u8), String> {
    if args.len() != 3 {
        return Err("expected three values: R G B (0-255)".into());
    }
    let mut v = [0u8; 3];
    for (i, a) in args.iter().enumerate() {
        v[i] = a
            .parse::<u8>()
            .map_err(|_| format!("R G B must be integers 0-255 (got {a})"))?;
    }
    Ok((v[0], v[1], v[2]))
}

const USAGE: &str = "\
kraken-rgb — RGB lighting for the Razer Kraken V4 (Linux, HID LampArray)

Usage:
  kraken-rgb off               turn the lighting off (fill black)
  kraken-rgb on [R G B]        turn it on (white by default)
  kraken-rgb color R G B       same as on with a color
  kraken-rgb auto              hand control back to the firmware (stock effect)
  kraken-rgb info              print lamp attributes
  --device /dev/hidrawN        use this node explicitly (otherwise auto-detect)

Rootless hidraw access: install udev/99-razer-kraken-v4.rules.";

fn run() -> Result<(), String> {
    let mut args: Vec<String> = std::env::args().skip(1).collect();

    let mut device: Option<String> = None;
    if let Some(i) = args.iter().position(|a| a == "--device") {
        if i + 1 >= args.len() {
            return Err("--device needs an argument".into());
        }
        device = Some(args[i + 1].clone());
        args.drain(i..i + 2);
    }

    if args.is_empty() {
        println!("{USAGE}");
        return Ok(());
    }
    let cmd = args[0].as_str();
    let rest = &args[1..];

    let dev = Device::open(device.as_deref()).map_err(|e| e.to_string())?;

    let result = match cmd {
        "info" => dev.info(),
        "off" => dev
            .set_autonomous(false)
            .and_then(|_| dev.lamp_count())
            .and_then(|n| dev.fill((0, 0, 0), n, 0xFF))
            .map(|_| println!("{}: lighting is off", dev.path)),
        "on" | "color" => {
            let rgb = if rest.is_empty() {
                (255, 255, 255)
            } else {
                parse_rgb(rest)?
            };
            dev.set_autonomous(false)
                .and_then(|_| dev.lamp_count())
                .and_then(|n| dev.fill(rgb, n, 0xFF))
                .map(|_| println!("{}: lighting is on with color {rgb:?}", dev.path))
        }
        "auto" => dev
            .set_autonomous(true)
            .map(|_| println!("{}: control handed back to the firmware", dev.path)),
        "raw-out" => {
            let hex: String = rest.join("").chars().filter(|c| !c.is_whitespace()).collect();
            if hex.len() % 2 != 0 || hex.is_empty() {
                return Err("raw-out: expected an even number of hex digits".into());
            }
            let bytes: Result<Vec<u8>, _> = (0..hex.len())
                .step_by(2)
                .map(|i| u8::from_str_radix(&hex[i..i + 2], 16))
                .collect();
            let bytes = bytes.map_err(|_| "raw-out: invalid hex".to_string())?;
            dev.write_out(&bytes)
                .map(|_| println!("{}: wrote {} bytes of the OUTPUT report", dev.path, bytes.len()))
        }
        other => return Err(format!("unknown command: {other}\n\n{USAGE}")),
    };
    result.map_err(|e| e.to_string())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("error: {e}");
            ExitCode::FAILURE
        }
    }
}

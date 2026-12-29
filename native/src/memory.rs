//! Fast freestanding `no_std` memory intrinsics for Android builds without libc.
//!
//! Uses 64-bit word-aligned unrolled volatile stores/loads so LLVM never lowers
//! these functions into recursive calls to themselves, while avoiding the 1-IPC
//! single-byte `strb` bottleneck.
use core::ffi::{c_int, c_void};

/// # Safety
/// The caller guarantees a writable region of at least `n` bytes at `dst`.
#[no_mangle]
pub unsafe extern "C" fn memset(dst: *mut c_void, value: c_int, n: usize) -> *mut c_void {
    let byte = value as u8;
    let mut p = dst.cast::<u8>();
    let mut rem = n;

    while rem > 0 && (p as usize & 7) != 0 {
        p.write_volatile(byte);
        p = p.add(1);
        rem -= 1;
    }

    if rem >= 8 {
        let word = (byte as u64).wrapping_mul(0x0101_0101_0101_0101u64);
        let mut wp = p.cast::<u64>();
        while rem >= 32 {
            wp.write_volatile(word);
            wp.add(1).write_volatile(word);
            wp.add(2).write_volatile(word);
            wp.add(3).write_volatile(word);
            wp = wp.add(4);
            rem -= 32;
        }
        while rem >= 8 {
            wp.write_volatile(word);
            wp = wp.add(1);
            rem -= 8;
        }
        p = wp.cast::<u8>();
    }

    while rem > 0 {
        p.write_volatile(byte);
        p = p.add(1);
        rem -= 1;
    }
    dst
}

/// # Safety
/// The caller guarantees disjoint `n`-byte regions, `src` readable and `dst` writable.
#[no_mangle]
pub unsafe extern "C" fn memcpy(dst: *mut c_void, src: *const c_void, n: usize) -> *mut c_void {
    let mut d = dst.cast::<u8>();
    let mut s = src.cast::<u8>();
    let mut rem = n;

    if ((d as usize) & 7) == ((s as usize) & 7) {
        while rem > 0 && (d as usize & 7) != 0 {
            d.write_volatile(s.read());
            d = d.add(1);
            s = s.add(1);
            rem -= 1;
        }
        let mut wd = d.cast::<u64>();
        let mut ws = s.cast::<u64>();
        while rem >= 32 {
            wd.write_volatile(ws.read());
            wd.add(1).write_volatile(ws.add(1).read());
            wd.add(2).write_volatile(ws.add(2).read());
            wd.add(3).write_volatile(ws.add(3).read());
            wd = wd.add(4);
            ws = ws.add(4);
            rem -= 32;
        }
        while rem >= 8 {
            wd.write_volatile(ws.read());
            wd = wd.add(1);
            ws = ws.add(1);
            rem -= 8;
        }
        d = wd.cast::<u8>();
        s = ws.cast::<u8>();
    }

    while rem > 0 {
        d.write_volatile(s.read());
        d = d.add(1);
        s = s.add(1);
        rem -= 1;
    }
    dst
}

/// # Safety
/// The caller guarantees `n`-byte readable `src` and writable `dst` (may overlap).
#[no_mangle]
pub unsafe extern "C" fn memmove(dst: *mut c_void, src: *const c_void, n: usize) -> *mut c_void {
    let d_addr = dst as usize;
    let s_addr = src as usize;
    if d_addr == s_addr || n == 0 {
        return dst;
    }
    if d_addr < s_addr || d_addr >= s_addr.wrapping_add(n) {
        return memcpy(dst, src, n);
    }
    let mut d = dst.cast::<u8>().add(n);
    let mut s = src.cast::<u8>().add(n);
    let mut rem = n;
    while rem > 0 {
        d = d.sub(1);
        s = s.sub(1);
        d.write_volatile(s.read());
        rem -= 1;
    }
    dst
}

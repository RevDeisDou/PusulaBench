//! Freestanding Android builds have no NDK C runtime at link time.
//! LLVM lowers short stack-array initialization/copies to these two intrinsics.
//! Volatile stores prevent the optimizer from making recursive intrinsic calls.
use core::ffi::{c_int, c_void};

/// # Safety
/// The caller guarantees a writable region of at least n bytes.
#[no_mangle]
pub unsafe extern "C" fn memset(dst: *mut c_void, value: c_int, n: usize) -> *mut c_void {
    for i in 0..n {
        dst.cast::<u8>().add(i).write_volatile(value as u8);
    }
    dst
}

/// # Safety
/// The caller guarantees disjoint n-byte regions, src readable and dst writable.
#[no_mangle]
pub unsafe extern "C" fn memcpy(dst: *mut c_void, src: *const c_void, n: usize) -> *mut c_void {
    for i in 0..n {
        dst.cast::<u8>()
            .add(i)
            .write_volatile(src.cast::<u8>().add(i).read());
    }
    dst
}

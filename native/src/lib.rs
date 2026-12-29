#![cfg_attr(target_os = "android", no_std)]
#[cfg(target_os = "android")]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! {
    // No unwinding across JNI. This path is unreachable for validated inputs.
    unsafe {
        #[cfg(target_arch = "aarch64")]
        core::arch::asm!("brk #0", options(noreturn));
        #[cfg(target_arch = "arm")]
        core::arch::asm!("udf #0", options(noreturn));
        #[cfg(any(target_arch = "x86", target_arch = "x86_64"))]
        core::arch::asm!("ud2", options(noreturn));
    }
}
#[cfg(target_os = "android")]
mod memory;
mod workloads;

#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_run(
    _: *mut core::ffi::c_void,
    _: *mut core::ffi::c_void,
    kind: i32,
    seed: i32,
) -> i32 {
    workloads::run(kind, seed as u32) as i32
}

// Restrict only the calling, short-lived single benchmark worker.
// Linux arm64 sched_setaffinity(pid=0, cpusetsize=8, mask).
#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_pin(
    _: *mut core::ffi::c_void,
    _: *mut core::ffi::c_void,
    cpu: i32,
) -> i32 {
    #[cfg(all(target_os = "android", target_arch = "aarch64"))]
    if (0..64).contains(&cpu) {
        let mask = 1u64 << cpu;
        let rc: isize;
        unsafe {
            core::arch::asm!("svc 0", in("x8") 122usize,
                inlateout("x0") 0usize => rc, in("x1") 8usize,
                in("x2") &mask, options(nostack));
        }
        if rc == 0 {
            return cpu;
        }
    }
    let _ = cpu;
    -1
}

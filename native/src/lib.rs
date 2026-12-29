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
mod modern;
mod workloads;

use core::ffi::c_void;

// Frozen JNI 1.4+ function table slots (verified against JDK jni.h).
const JNI_GET_DIRECT_BUFFER_ADDRESS: usize = 230;
const JNI_GET_DIRECT_BUFFER_CAPACITY: usize = 231;

type GetDirectBufferAddressFn = unsafe extern "system" fn(*mut c_void, *mut c_void) -> *mut c_void;
type GetDirectBufferCapacityFn = unsafe extern "system" fn(*mut c_void, *mut c_void) -> i64;

unsafe fn direct_buffer_slice<'a>(
    env: *mut c_void,
    buf: *mut c_void,
    min_bytes: usize,
) -> Option<&'a mut [u8]> {
    if env.is_null() || buf.is_null() {
        return None;
    }
    let vtable = *(env as *const *const *const c_void);
    if vtable.is_null() {
        return None;
    }
    let get_addr: GetDirectBufferAddressFn =
        core::mem::transmute(*vtable.add(JNI_GET_DIRECT_BUFFER_ADDRESS));
    let get_cap: GetDirectBufferCapacityFn =
        core::mem::transmute(*vtable.add(JNI_GET_DIRECT_BUFFER_CAPACITY));
    let ptr = get_addr(env, buf).cast::<u8>();
    let cap = get_cap(env, buf);
    if ptr.is_null() || cap < min_bytes as i64 {
        return None;
    }
    Some(core::slice::from_raw_parts_mut(ptr, cap as usize))
}

#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_workspaceBytes(
    _: *mut c_void,
    _: *mut c_void,
) -> i32 {
    workloads::WORKSPACE_BYTES as i32
}

#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_modernWorkspaceBytes(
    _: *mut c_void,
    _: *mut c_void,
) -> i32 {
    modern::MODERN_WORKSPACE_BYTES as i32
}

#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_runBatch(
    env: *mut c_void,
    _: *mut c_void,
    kind: i32,
    seed: i32,
    iterations: i32,
    workspace: *mut c_void,
) -> i32 {
    if iterations <= 0 {
        return 0;
    }
    let Some(buf) = (unsafe { direct_buffer_slice(env, workspace, workloads::WORKSPACE_BYTES) }) else {
        return 0;
    };
    let mut acc = 0u32;
    let mut s = seed as u32;
    for _ in 0..iterations {
        acc ^= workloads::run(kind, s, buf);
        s = s.wrapping_add(1);
    }
    acc as i32
}

#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_runModernBatch(
    env: *mut c_void,
    _: *mut c_void,
    kind: i32,
    seed: i32,
    features: i32,
    iterations: i32,
    workspace: *mut c_void,
) -> i32 {
    if iterations <= 0 {
        return 0;
    }
    let Some(buf) =
        (unsafe { direct_buffer_slice(env, workspace, modern::MODERN_WORKSPACE_BYTES) })
    else {
        return 0;
    };
    let mut acc = 0u32;
    let mut s = seed as u32;
    let feat = features as u32;
    for _ in 0..iterations {
        acc ^= modern::run(kind, s, feat, buf);
        s = s.wrapping_add(1);
    }
    acc as i32
}

#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_probe(
    _: *mut c_void,
    _: *mut c_void,
    seed: i32,
    rounds: i32,
) -> i32 {
    if rounds <= 0 {
        return 0;
    }
    workloads::probe_core(seed as u32, rounds as u32) as i32
}

// Restrict only the calling, short-lived single benchmark worker.
// Linux sched_setaffinity(pid=0, cpusetsize=8, mask).
#[no_mangle]
pub extern "system" fn Java_dev_pusula_bench_Workloads_pin(
    _: *mut c_void,
    _: *mut c_void,
    cpu: i32,
) -> i32 {
    #[cfg(target_os = "android")]
    if (0..64).contains(&cpu) {
        let mask = 1u64 << cpu;
        let rc: isize;
        #[cfg(target_arch = "aarch64")]
        unsafe {
            core::arch::asm!(
                "svc 0",
                in("x8") 122usize,
                inlateout("x0") 0usize => rc,
                in("x1") 8usize,
                in("x2") &mask,
                options(nostack),
            );
        }
        #[cfg(target_arch = "arm")]
        unsafe {
            // Save/restore r7 across syscall because LLVM reserves r7 as frame pointer on ARM.
            core::arch::asm!(
                "push {{r7}}",
                "mov r7, #241",
                "svc 0",
                "pop {{r7}}",
                inlateout("r0") 0usize => rc,
                in("r1") 8usize,
                in("r2") &mask,
            );
        }
        #[cfg(target_arch = "x86_64")]
        unsafe {
            core::arch::asm!(
                "syscall",
                inlateout("rax") 203usize => rc,
                in("rdi") 0usize,
                in("rsi") 8usize,
                in("rdx") &mask,
                lateout("rcx") _,
                lateout("r11") _,
                options(nostack),
            );
        }
        #[cfg(target_arch = "x86")]
        unsafe {
            // Save/restore ebx because PIC uses ebx as GOT base pointer on x86.
            core::arch::asm!(
                "xchg ebx, {pid}",
                "int 0x80",
                "xchg ebx, {pid}",
                pid = inout(reg) 0usize => _,
                inlateout("eax") 241usize => rc,
                in("ecx") 8usize,
                in("edx") &mask,
                options(nostack),
            );
        }
        if rc == 0 {
            return cpu;
        }
    }
    let _ = cpu;
    -1
}

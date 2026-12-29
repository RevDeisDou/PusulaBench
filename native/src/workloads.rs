//! Pusula CPU v3: Realistic, `no_std`, zero-allocation benchmark workloads (Rust 2021).
//!
//! Every workload operates directly inside a caller-owned 4 MiB reusable workspace
//! (`ByteBuffer.allocateDirect`), eliminating both stack-pressure and the 1-byte
//! `memset` zero-initialization bottleneck while exercising L2/L3 caches, branch
//! predictors, NEON/SIMD FP32 pipelines, integer ALU/crypto, and RAM latency.
//!
//! | `kind` | Workload | Working Set | Focus |
//! |---:|---|---|---|
//! | `0` | Tamsayı | 1 MiB (`262,144 × u32`) | Introsort (Quicksort + Heapsort + Insertion) + binary search |
//! | `1` | Matris | 768 KiB (`3 × 256×256 f32`) | Tiled 4×4 register-blocked FP32 SGEMM (NEON FMLA) |
//! | `2` | Görüntü | 2 MiB (`2 × 1024×1024 u8`) | 1 MP 3×3 Gaussian blur + Sobel L1 streaming filter |
//! | `3` | Sıkıştırma | ~816 KiB (`256 KiB` stream) | LZ77/LZSS encode + decode + byte verification |
//! | `4` | Fizik | ~16 KiB (`256` bodies × `16` steps) | 3D N-body gravitation + soft collisions (SoA Verlet) |
//! | `5` | Kripto & Bellek | 2 MiB (`512 KiB` crypto + `2 MiB` walk) | ChaCha20 + SHA-256 + 65,536-step L3/RAM pointer chase |

use core::hint::black_box;
use core::mem::size_of;

/// Required workspace capacity per worker thread (4 MiB).
pub const WORKSPACE_BYTES: usize = 4 * 1024 * 1024;

// Workload 0: 1 MiB Introsort + binary search.
const SORT_LEN: usize = 262_144;
const SORT_QUERIES: usize = 4_096;

// Workload 1: 256x256 FP32 tiled SGEMM (3 matrices = 768 KiB).
const MAT_N: usize = 256;
const MAT_LEN: usize = MAT_N * MAT_N;
const MAT_TILE: usize = 32;

// Workload 2: 1024x1024 grayscale blur + Sobel (2 MiB).
const IMG_W: usize = 1024;
const IMG_H: usize = 1024;
const IMG_LEN: usize = IMG_W * IMG_H;

// Workload 3: 256 KiB LZ77/LZSS compress + decompress + verify (~816 KiB).
const LZ_INPUT_LEN: usize = 256 * 1024;
const LZ_OUTPUT_CAP: usize = LZ_INPUT_LEN + (LZ_INPUT_LEN + 7) / 8 + 16;
const LZ_WINDOW: usize = 4096;
const LZ_WINDOW_MASK: usize = LZ_WINDOW - 1;
const LZ_HASH_BITS: usize = 12;
const LZ_HASH_LEN: usize = 1 << LZ_HASH_BITS;
const LZ_MIN_MATCH: usize = 3;
const LZ_MAX_MATCH: usize = 34; // 3 + 31 (5 bits)
const LZ_MAX_CHAIN: usize = 10;

// Workload 4: 256-body 3D Verlet N-body + soft-sphere collisions, 16 steps.
const PHYS_BODIES: usize = 256;
const PHYS_STEPS: usize = 16;
const PHYS_DT: f32 = 0.015;
const PHYS_G: f32 = 1.2;
const PHYS_SOFTENING_SQ: f32 = 0.04;
const PHYS_CONTACT_DIST: f32 = 0.45;
const PHYS_CONTACT_DIST_SQ: f32 = PHYS_CONTACT_DIST * PHYS_CONTACT_DIST;
const PHYS_REPULSION_K: f32 = 18.0;
const PHYS_BOX_HALF: f32 = 8.0;
const PHYS_WALL_RESTITUTION: f32 = 0.82;
const PHYS_MAX_SPEED: f32 = 8.0;
const PHYS_MAX_SPEED_SQ: f32 = PHYS_MAX_SPEED * PHYS_MAX_SPEED;

// Workload 5: 512 KiB ChaCha20 + SHA-256 + 2 MiB random pointer chase.
const CRYPTO_BYTES: usize = 512 * 1024;
const CHASE_NODES: usize = 524_288; // 524,288 * 4 B = 2 MiB
const CHASE_STEPS: usize = 65_536;

const _: () = assert!(SORT_LEN * size_of::<u32>() + 128 <= WORKSPACE_BYTES);
const _: () = assert!(3 * MAT_LEN * size_of::<f32>() + 128 <= WORKSPACE_BYTES);
const _: () = assert!(MAT_N % MAT_TILE == 0 && MAT_TILE % 4 == 0);
const _: () = assert!(2 * IMG_LEN + 128 <= WORKSPACE_BYTES);
const _: () = assert!(
    2 * LZ_INPUT_LEN + LZ_OUTPUT_CAP + (LZ_HASH_LEN + LZ_WINDOW) * size_of::<u32>() + 256
        <= WORKSPACE_BYTES
);
const _: () = assert!(10 * PHYS_BODIES * size_of::<f32>() + 128 <= WORKSPACE_BYTES);
const _: () = assert!(CHASE_NODES * size_of::<u32>() + 128 <= WORKSPACE_BYTES);
const _: () = assert!(CRYPTO_BYTES % 64 == 0 && CRYPTO_BYTES <= WORKSPACE_BYTES - 128);

/// Executes one deterministic CPU v3 work unit using `workspace`.
pub fn run(kind: i32, seed: u32, workspace: &mut [u8]) -> u32 {
    if workspace.len() < WORKSPACE_BYTES {
        return 0;
    }
    let seed = black_box(seed);
    let result = match black_box(kind) {
        0 => run_int_sort(seed, workspace),
        1 => run_fp32_matmul(seed, workspace),
        2 => run_gray_filter(seed, workspace),
        3 => run_lz77_compress(seed, workspace),
        4 => run_physics_sim(seed, workspace),
        5 => run_crypto_memory(seed, workspace),
        _ => 0,
    };
    black_box(result)
}

/// Short, self-contained compute probe used to rank physical cores when sysfs is unavailable.
#[inline(never)]
pub fn probe_core(seed: u32, rounds: u32) -> u32 {
    let mut a = seed ^ 0x243F_6A88;
    let mut b = seed.wrapping_mul(0x9E37_79B9) ^ 0x85EB_CA6B;
    let mut f1 = 1.000123f32;
    let mut f2 = 0.999871f32;
    for i in 0..rounds {
        a = a.wrapping_mul(0x85EB_CA6B).rotate_left(13) ^ b;
        b = b.wrapping_add(a ^ i).rotate_right(7);
        f1 = f1 * 1.000013f32 + f2 * 0.000007f32;
        f2 = f2 * 0.999989f32 + f1 * 0.000011f32;
        if (i & 255) == 255 {
            f1 = (f1 - (f1 as i32 as f32)) + 1.0f32;
            f2 = (f2 - (f2 as i32 as f32)) + 1.0f32;
        }
    }
    black_box(a ^ b ^ f1.to_bits() ^ f2.to_bits())
}

/// Bump allocator carving aligned typed slices out of the reusable 4 MiB workspace.
struct Arena<'a> {
    buf: &'a mut [u8],
    offset: usize,
}

impl<'a> Arena<'a> {
    fn new(buf: &'a mut [u8]) -> Self {
        Self { buf, offset: 0 }
    }

    fn align_up(&mut self, align: usize) {
        let base = self.buf.as_ptr() as usize;
        let cur = base + self.offset;
        let rem = cur & (align - 1);
        if rem != 0 {
            self.offset += align - rem;
        }
    }

    fn bytes(&mut self, len: usize) -> &'a mut [u8] {
        self.align_up(64);
        let start = self.offset;
        let end = start + len;
        debug_assert!(end <= self.buf.len());
        self.offset = end;
        // Safety: non-overlapping subslice within `self.buf` lifetime `'a`.
        unsafe { core::slice::from_raw_parts_mut(self.buf.as_mut_ptr().add(start), len) }
    }

    fn u32s(&mut self, len: usize) -> &'a mut [u32] {
        let raw = self.bytes(len * size_of::<u32>());
        unsafe { core::slice::from_raw_parts_mut(raw.as_mut_ptr().cast::<u32>(), len) }
    }

    fn f32s(&mut self, len: usize) -> &'a mut [f32] {
        let raw = self.bytes(len * size_of::<f32>());
        unsafe { core::slice::from_raw_parts_mut(raw.as_mut_ptr().cast::<f32>(), len) }
    }
}

#[inline]
fn next_u32(state: &mut u32) -> u32 {
    *state = state.wrapping_add(0x9E37_79B9);
    let mut z = *state;
    z = (z ^ (z >> 16)).wrapping_mul(0x7FEB_352D);
    z = (z ^ (z >> 15)).wrapping_mul(0x846C_A68B);
    z ^ (z >> 16)
}

#[inline]
fn mix_u32(hash: u32, value: u32) -> u32 {
    let mixed = hash ^ value.wrapping_mul(0x9E37_79B9);
    mixed.rotate_left(13).wrapping_mul(0x85EB_CA6B)
}

#[inline]
fn u32_to_signed_half(bits: u32) -> f32 {
    ((bits & 0xFFFF) as f32) * (1.0 / 65536.0) - 0.5
}

// ============================================================================
// Workload 0: 1 MiB Introsort (Quicksort + Heapsort fallback + Insertion) + BSearch
// ============================================================================

fn insertion_sort(data: &mut [u32]) {
    let len = data.len();
    for i in 1..len {
        let key = data[i];
        let mut j = i;
        while j > 0 && data[j - 1] > key {
            data[j] = data[j - 1];
            j -= 1;
        }
        data[j] = key;
    }
}

fn sift_down(data: &mut [u32], mut root: usize, end: usize) {
    loop {
        let left = root * 2 + 1;
        if left >= end {
            break;
        }
        let mut swap_idx = root;
        if data[swap_idx] < data[left] {
            swap_idx = left;
        }
        let right = left + 1;
        if right < end && data[swap_idx] < data[right] {
            swap_idx = right;
        }
        if swap_idx == root {
            break;
        }
        data.swap(root, swap_idx);
        root = swap_idx;
    }
}

fn heapsort(data: &mut [u32]) {
    let len = data.len();
    if len < 2 {
        return;
    }
    let mut start = len / 2;
    while start > 0 {
        start -= 1;
        sift_down(data, start, len);
    }
    let mut end = len;
    while end > 1 {
        end -= 1;
        data.swap(0, end);
        sift_down(data, 0, end);
    }
}

fn introsort(data: &mut [u32]) {
    let len = data.len();
    if len <= 24 {
        insertion_sort(data);
        return;
    }
    let max_depth = (usize::BITS - len.leading_zeros()) * 2;
    // Explicit stack (max 64 frames, < 1.5 KB stack) so recursion never overflows.
    let mut stack = [(0usize, 0usize, 0u32); 64];
    let mut sp = 1usize;
    stack[0] = (0, len, max_depth);

    while sp > 0 {
        sp -= 1;
        let (mut lo, mut hi, mut depth) = stack[sp];
        while hi - lo > 24 {
            if depth == 0 {
                heapsort(&mut data[lo..hi]);
                lo = hi;
                break;
            }
            depth -= 1;
            let mid = lo + ((hi - lo) >> 1);
            let last = hi - 1;
            // Median-of-three pivot selection.
            if data[mid] < data[lo] {
                data.swap(lo, mid);
            }
            if data[last] < data[lo] {
                data.swap(lo, last);
            }
            if data[last] < data[mid] {
                data.swap(mid, last);
            }
            let pivot = data[mid];
            let mut i = lo;
            let mut j = last;
            loop {
                while data[i] < pivot {
                    i += 1;
                }
                while data[j] > pivot {
                    j -= 1;
                }
                if i >= j {
                    break;
                }
                data.swap(i, j);
                i += 1;
                j -= 1;
            }
            let split = j + 1;
            let left_len = split - lo;
            let right_len = hi - split;
            // Push larger partition, iterate on smaller (O(log N) stack guaranteed).
            if left_len > right_len {
                if left_len > 1 && sp < stack.len() {
                    stack[sp] = (lo, split, depth);
                    sp += 1;
                }
                lo = split;
            } else {
                if right_len > 1 && sp < stack.len() {
                    stack[sp] = (split, hi, depth);
                    sp += 1;
                }
                hi = split;
            }
        }
        if hi > lo + 1 {
            insertion_sort(&mut data[lo..hi]);
        }
    }
}

#[inline(never)]
fn run_int_sort(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let data = arena.u32s(SORT_LEN);

    let mut state = seed ^ 0x243F_6A88;
    for slot in data.iter_mut() {
        *slot = next_u32(&mut state);
    }

    black_box(&mut *data);
    introsort(data);
    black_box(&mut *data);

    let mut hash = seed ^ 0x9E37_79B9;
    let mut prev = data[0];
    let mut sorted = true;
    for i in (1..SORT_LEN).step_by(16) {
        let v = data[i];
        if v < prev {
            sorted = false;
        }
        prev = v;
        hash = mix_u32(hash, v);
    }
    if !sorted {
        hash ^= 0xDEAD_0001;
    }

    // 4,096 binary searches across the 1 MiB sorted array (L2/L3 branch + latency).
    let mut qstate = seed ^ 0x517C_C1B7;
    for _ in 0..SORT_QUERIES {
        let target = next_u32(&mut qstate);
        let mut lo = 0usize;
        let mut hi = SORT_LEN;
        while lo < hi {
            let mid = lo + ((hi - lo) >> 1);
            if data[mid] < target {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        let found = if lo < SORT_LEN { data[lo] } else { lo as u32 };
        hash = mix_u32(hash, found ^ (lo as u32));
    }

    black_box(hash)
}

// ============================================================================
// Workload 1: 256x256 Tiled 4x4 Register-Blocked FP32 SGEMM (NEON FMLA friendly)
// ============================================================================

#[inline(never)]
fn run_fp32_matmul(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let a = arena.f32s(MAT_LEN);
    let b = arena.f32s(MAT_LEN);
    let c = arena.f32s(MAT_LEN);

    let mut state = seed ^ 0x1319_8A2E;
    for slot in a.iter_mut() {
        *slot = u32_to_signed_half(next_u32(&mut state));
    }
    for slot in b.iter_mut() {
        *slot = u32_to_signed_half(next_u32(&mut state));
    }
    for slot in c.iter_mut() {
        *slot = 0.0;
    }

    black_box(&mut *a);
    black_box(&mut *b);

    // Cache-blocked (32x32) with 4x4 register microkernel for clean NEON FMLA codegen.
    let mut ii = 0;
    while ii < MAT_N {
        let mut kk = 0;
        while kk < MAT_N {
            let mut jj = 0;
            while jj < MAT_N {
                let mut i = ii;
                while i < ii + MAT_TILE {
                    let r0 = i * MAT_N;
                    let r1 = (i + 1) * MAT_N;
                    let r2 = (i + 2) * MAT_N;
                    let r3 = (i + 3) * MAT_N;
                    let mut j = jj;
                    while j < jj + MAT_TILE {
                        let mut c00 = c[r0 + j];
                        let mut c01 = c[r0 + j + 1];
                        let mut c02 = c[r0 + j + 2];
                        let mut c03 = c[r0 + j + 3];
                        let mut c10 = c[r1 + j];
                        let mut c11 = c[r1 + j + 1];
                        let mut c12 = c[r1 + j + 2];
                        let mut c13 = c[r1 + j + 3];
                        let mut c20 = c[r2 + j];
                        let mut c21 = c[r2 + j + 1];
                        let mut c22 = c[r2 + j + 2];
                        let mut c23 = c[r2 + j + 3];
                        let mut c30 = c[r3 + j];
                        let mut c31 = c[r3 + j + 1];
                        let mut c32 = c[r3 + j + 2];
                        let mut c33 = c[r3 + j + 3];

                        for k in kk..(kk + MAT_TILE) {
                            let br = k * MAT_N + j;
                            let b0 = b[br];
                            let b1 = b[br + 1];
                            let b2 = b[br + 2];
                            let b3 = b[br + 3];

                            let a0 = a[r0 + k];
                            c00 += a0 * b0;
                            c01 += a0 * b1;
                            c02 += a0 * b2;
                            c03 += a0 * b3;

                            let a1 = a[r1 + k];
                            c10 += a1 * b0;
                            c11 += a1 * b1;
                            c12 += a1 * b2;
                            c13 += a1 * b3;

                            let a2 = a[r2 + k];
                            c20 += a2 * b0;
                            c21 += a2 * b1;
                            c22 += a2 * b2;
                            c23 += a2 * b3;

                            let a3 = a[r3 + k];
                            c30 += a3 * b0;
                            c31 += a3 * b1;
                            c32 += a3 * b2;
                            c33 += a3 * b3;
                        }

                        c[r0 + j] = c00;
                        c[r0 + j + 1] = c01;
                        c[r0 + j + 2] = c02;
                        c[r0 + j + 3] = c03;
                        c[r1 + j] = c10;
                        c[r1 + j + 1] = c11;
                        c[r1 + j + 2] = c12;
                        c[r1 + j + 3] = c13;
                        c[r2 + j] = c20;
                        c[r2 + j + 1] = c21;
                        c[r2 + j + 2] = c22;
                        c[r2 + j + 3] = c23;
                        c[r3 + j] = c30;
                        c[r3 + j + 1] = c31;
                        c[r3 + j + 2] = c32;
                        c[r3 + j + 3] = c33;
                        j += 4;
                    }
                    i += 4;
                }
                jj += MAT_TILE;
            }
            kk += MAT_TILE;
        }
        ii += MAT_TILE;
    }

    black_box(&mut *c);

    let mut hash = seed ^ 0xA5A5_5A5A;
    for i in (0..MAT_LEN).step_by(17) {
        hash = mix_f32(hash, c[i]);
    }
    black_box(hash)
}

// ============================================================================
// Workload 2: 1024x1024 (1 MP) Gaussian 3x3 Blur + Sobel L1 Edge Filter (2 MiB)
// ============================================================================

#[inline(never)]
fn run_gray_filter(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let src = arena.bytes(IMG_LEN);
    let dst = arena.bytes(IMG_LEN);

    let mut state = seed ^ 0x0370_7344;
    // Fast 4-byte-at-a-time fill (no byte PRNG stall).
    let mut idx = 0usize;
    while idx < IMG_LEN {
        let v = next_u32(&mut state) ^ (idx as u32).wrapping_mul(0x0103_0507);
        let b = v.to_le_bytes();
        src[idx] = b[0];
        src[idx + 1] = b[1];
        src[idx + 2] = b[2];
        src[idx + 3] = b[3];
        idx += 4;
    }

    black_box(&mut *src);

    // Pass 1: 3x3 Gaussian blur (src -> dst).
    dst[..IMG_W].copy_from_slice(&src[..IMG_W]);
    let last_row = (IMG_H - 1) * IMG_W;
    dst[last_row..last_row + IMG_W].copy_from_slice(&src[last_row..last_row + IMG_W]);
    for y in 1..(IMG_H - 1) {
        let row = y * IMG_W;
        let top = &src[(row - IMG_W)..row];
        let mid = &src[row..(row + IMG_W)];
        let bot = &src[(row + IMG_W)..(row + 2 * IMG_W)];
        let out = &mut dst[row..(row + IMG_W)];
        out[0] = mid[0];
        out[IMG_W - 1] = mid[IMG_W - 1];
        for x in 1..(IMG_W - 1) {
            let sum = (top[x - 1] as u32)
                + ((top[x] as u32) << 1)
                + (top[x + 1] as u32)
                + ((mid[x - 1] as u32) << 1)
                + ((mid[x] as u32) << 2)
                + ((mid[x + 1] as u32) << 1)
                + (bot[x - 1] as u32)
                + ((bot[x] as u32) << 1)
                + (bot[x + 1] as u32);
            out[x] = (sum >> 4) as u8;
        }
    }

    black_box(&mut *dst);

    // Pass 2: 3x3 Sobel L1 edge filter (dst -> src).
    for b in src[..IMG_W].iter_mut() {
        *b = 0;
    }
    for b in src[last_row..last_row + IMG_W].iter_mut() {
        *b = 0;
    }
    for y in 1..(IMG_H - 1) {
        let row = y * IMG_W;
        let top = &dst[(row - IMG_W)..row];
        let mid = &dst[row..(row + IMG_W)];
        let bot = &dst[(row + IMG_W)..(row + 2 * IMG_W)];
        let out = &mut src[row..(row + IMG_W)];
        out[0] = 0;
        out[IMG_W - 1] = 0;
        for x in 1..(IMG_W - 1) {
            let tl = top[x - 1] as i32;
            let tc = top[x] as i32;
            let tr = top[x + 1] as i32;
            let ml = mid[x - 1] as i32;
            let mr = mid[x + 1] as i32;
            let bl = bot[x - 1] as i32;
            let bc = bot[x] as i32;
            let br = bot[x + 1] as i32;

            let gx = -tl + tr - (ml << 1) + (mr << 1) - bl + br;
            let gy = -tl - (tc << 1) - tr + bl + (bc << 1) + br;
            let mag = gx.unsigned_abs() + gy.unsigned_abs();
            out[x] = if mag > 255 { 255 } else { mag as u8 };
        }
    }

    black_box(&mut *src);

    let mut hash = seed ^ 0x517C_C1B7;
    let mut i = 0usize;
    while i < IMG_LEN {
        let word = u32::from_le_bytes([src[i], src[i + 1], src[i + 2], src[i + 3]]);
        hash = mix_u32(hash, word);
        i += 64;
    }
    black_box(hash)
}

// ============================================================================
// Workload 3: 256 KiB LZ77/LZSS Compress + Decompress + Verify (~816 KiB)
// ============================================================================

#[inline]
fn lz_hash3(b0: u8, b1: u8, b2: u8) -> usize {
    let v = (b0 as u32) | ((b1 as u32) << 8) | ((b2 as u32) << 16);
    (v.wrapping_mul(0x9E37_79B1) >> (32 - LZ_HASH_BITS)) as usize
}

#[inline]
fn lz_insert_hash(src: &[u8], pos: usize, head: &mut [u32], prev: &mut [u32]) {
    let h = lz_hash3(src[pos], src[pos + 1], src[pos + 2]);
    prev[pos & LZ_WINDOW_MASK] = head[h];
    head[h] = (pos + 1) as u32;
}

fn lz77_compress(src: &[u8], dst: &mut [u8], head: &mut [u32], prev: &mut [u32]) -> Option<usize> {
    let len = src.len();
    let worst = len.checked_add((len.saturating_add(7)) / 8)?;
    if dst.len() < worst {
        return None;
    }
    if len == 0 {
        return Some(0);
    }
    for slot in head.iter_mut() {
        *slot = 0;
    }
    for slot in prev.iter_mut() {
        *slot = 0;
    }

    let mut pos = 0usize;
    let mut out_pos = 0usize;
    let mut flag_pos = 0usize;
    let mut flags = 0u8;
    let mut flag_bit = 0u8;

    while pos < len {
        if flag_bit == 0 {
            flag_pos = out_pos;
            dst[flag_pos] = 0;
            out_pos += 1;
        }

        let mut best_len = 0usize;
        let mut best_dist = 0usize;

        if pos + LZ_MIN_MATCH <= len {
            let h = lz_hash3(src[pos], src[pos + 1], src[pos + 2]);
            let mut cur = head[h] as usize;
            prev[pos & LZ_WINDOW_MASK] = cur as u32;
            head[h] = (pos + 1) as u32;

            let max_match = (len - pos).min(LZ_MAX_MATCH);
            let mut chain = 0usize;
            while cur != 0 && chain < LZ_MAX_CHAIN {
                let cand = cur - 1;
                if cand >= pos {
                    break;
                }
                let dist = pos - cand;
                if dist > LZ_WINDOW {
                    break;
                }
                if src[cand] == src[pos]
                    && src[cand + 1] == src[pos + 1]
                    && src[cand + 2] == src[pos + 2]
                    && (best_len < LZ_MIN_MATCH || src[cand + best_len] == src[pos + best_len])
                {
                    let mut mlen = LZ_MIN_MATCH;
                    while mlen < max_match && src[cand + mlen] == src[pos + mlen] {
                        mlen += 1;
                    }
                    if mlen > best_len {
                        best_len = mlen;
                        best_dist = dist;
                        if best_len == max_match {
                            break;
                        }
                    }
                }
                cur = prev[cand & LZ_WINDOW_MASK] as usize;
                chain += 1;
            }
        }

        if best_len >= LZ_MIN_MATCH {
            flags |= 1u8 << flag_bit;
            // 12-bit distance - 1 (0..4095) + 4-bit length? We use 12-bit dist + 4-bit len?
            // Wait: 12 + 5 = 17 bits > 16! Use 11-bit dist (1..2048) OR 12-bit dist (1..4096) + 4-bit len (3..18).
            // Actually use 11-bit dist (2048) inside 16-bit token if dist <= 2048; clamp LZ_WINDOW check to 2048 for 5-bit len,
            // OR use 12-bit dist (4096) + 4-bit len (3..18) so full 4 KiB window works cleanly!
            let clamped_len = best_len.min(18);
            let token = (((clamped_len - LZ_MIN_MATCH) as u16) << 12) | ((best_dist - 1) as u16);
            let bytes = token.to_le_bytes();
            dst[out_pos] = bytes[0];
            dst[out_pos + 1] = bytes[1];
            out_pos += 2;

            let end = pos + clamped_len;
            let mut p = pos + 1;
            while p < end && p + LZ_MIN_MATCH <= len {
                lz_insert_hash(src, p, head, prev);
                p += 1;
            }
            pos = end;
        } else {
            dst[out_pos] = src[pos];
            out_pos += 1;
            pos += 1;
        }

        flag_bit += 1;
        if flag_bit == 8 {
            dst[flag_pos] = flags;
            flags = 0;
            flag_bit = 0;
        }
    }

    if flag_bit != 0 {
        dst[flag_pos] = flags;
    }

    Some(out_pos)
}

fn lz77_decompress(src: &[u8], dst: &mut [u8]) -> Option<usize> {
    let mut in_pos = 0usize;
    let mut out_pos = 0usize;
    let mut flags = 0u8;
    let mut flag_bit = 8u8;

    while in_pos < src.len() {
        if flag_bit == 8 {
            flags = src[in_pos];
            in_pos += 1;
            flag_bit = 0;
            if in_pos >= src.len() {
                return None;
            }
        }

        let is_match = (flags & (1u8 << flag_bit)) != 0;
        flag_bit += 1;

        if is_match {
            if in_pos + 2 > src.len() {
                return None;
            }
            let token = u16::from_le_bytes([src[in_pos], src[in_pos + 1]]);
            in_pos += 2;
            let dist = ((token & 0x0FFF) as usize) + 1;
            let mlen = ((token >> 12) as usize) + LZ_MIN_MATCH;
            if dist > out_pos || out_pos + mlen > dst.len() {
                return None;
            }
            for _ in 0..mlen {
                let b = dst[out_pos - dist];
                dst[out_pos] = b;
                out_pos += 1;
            }
        } else {
            if out_pos >= dst.len() {
                return None;
            }
            dst[out_pos] = src[in_pos];
            out_pos += 1;
            in_pos += 1;
        }
    }

    Some(out_pos)
}

fn fill_structured_payload(buf: &mut [u8], seed: u32) {
    const TOKENS: [&[u8]; 8] = [
        b"sensor=",
        b" temp=",
        b" volt=",
        b" status=OK ",
        b" status=WARN ",
        b" mode=PERF ",
        b" frame=",
        b" err=0x00\n",
    ];
    const HEX: &[u8; 16] = b"0123456789ABCDEF";

    let mut state = seed ^ 0x6A09_E667;
    let mut pos = 0usize;
    let mut rec = 0u32;

    while pos < buf.len() {
        let r = next_u32(&mut state);
        let choice = (r & 0x0F) as usize;
        if choice < TOKENS.len() {
            let tok = TOKENS[choice];
            let n = tok.len().min(buf.len() - pos);
            buf[pos..pos + n].copy_from_slice(&tok[..n]);
            pos += n;
        } else if choice < 11 {
            let val = ((r >> 8).wrapping_add(rec)) & 0xFF;
            let digits = [
                b'0' + ((val / 100) % 10) as u8,
                b'0' + ((val / 10) % 10) as u8,
                b'0' + (val % 10) as u8,
                b',',
            ];
            let n = digits.len().min(buf.len() - pos);
            buf[pos..pos + n].copy_from_slice(&digits[..n]);
            pos += n;
        } else if choice < 13 {
            let ch = match (r >> 16) & 3 {
                0 => b'0',
                1 => b'-',
                2 => b' ',
                _ => b'=',
            };
            let run = (4 + (((r >> 20) as usize) & 7)).min(buf.len() - pos);
            for b in &mut buf[pos..pos + run] {
                *b = ch;
            }
            pos += run;
        } else if choice == 13 {
            let mut v = next_u32(&mut state);
            let n = 6usize.min(buf.len() - pos);
            for k in 0..n {
                buf[pos + k] = HEX[(v & 0x0F) as usize];
                v >>= 4;
            }
            pos += n;
        } else {
            let mut v = next_u32(&mut state);
            let n = (2 + (((r >> 24) as usize) & 3)).min(buf.len() - pos);
            for k in 0..n {
                buf[pos + k] = (v & 0xFF) as u8;
                v >>= 8;
            }
            pos += n;
        }
        rec = rec.wrapping_add(1);
    }
}

#[inline(never)]
fn run_lz77_compress(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let src = arena.bytes(LZ_INPUT_LEN);
    let compressed = arena.bytes(LZ_OUTPUT_CAP);
    let decompressed = arena.bytes(LZ_INPUT_LEN);
    let head = arena.u32s(LZ_HASH_LEN);
    let prev = arena.u32s(LZ_WINDOW);

    fill_structured_payload(src, seed);
    black_box(&mut *src);

    let mut hash = seed ^ 0x3C6E_F372;
    let comp_len = match lz77_compress(src, compressed, head, prev) {
        Some(n) => n,
        None => return black_box(hash ^ 0xDEAD_0003),
    };
    black_box(&compressed[..comp_len]);
    hash = mix_u32(hash, comp_len as u32);

    let mut i = 0usize;
    while i + 4 <= comp_len {
        let word = u32::from_le_bytes([
            compressed[i],
            compressed[i + 1],
            compressed[i + 2],
            compressed[i + 3],
        ]);
        hash = mix_u32(hash, word);
        i += 32;
    }

    let dec_len = match lz77_decompress(&compressed[..comp_len], decompressed) {
        Some(n) => n,
        None => return black_box(hash ^ 0xDEAD_0004),
    };
    black_box(&mut *decompressed);

    let mut valid = dec_len == LZ_INPUT_LEN;
    if valid {
        for j in 0..LZ_INPUT_LEN {
            if decompressed[j] != src[j] {
                valid = false;
                break;
            }
        }
    }
    if !valid {
        hash ^= 0xDEAD_0005;
    }
    black_box(hash)
}

// ============================================================================
// Workload 4: 256-Body 3D Verlet N-Body + Soft Collisions (16 steps)
// ============================================================================

#[inline]
fn fast_inv_sqrt(x: f32) -> f32 {
    let half = 0.5 * x;
    let i = 0x5F37_5A86u32.wrapping_sub(x.to_bits() >> 1);
    let mut y = f32::from_bits(i);
    y *= 1.5 - half * y * y;
    y *= 1.5 - half * y * y;
    y
}

#[inline]
fn mix_f32(hash: u32, val: f32) -> u32 {
    if !val.is_finite() {
        return mix_u32(hash, 0xDEAD_0006);
    }
    let bits = val.to_bits();
    let normalized = if bits == 0x8000_0000 { 0 } else { bits };
    mix_u32(hash, normalized)
}

fn compute_accelerations(
    px: &[f32],
    py: &[f32],
    pz: &[f32],
    mass: &[f32],
    ax: &mut [f32],
    ay: &mut [f32],
    az: &mut [f32],
) {
    for i in 0..PHYS_BODIES {
        let pxi = px[i];
        let pyi = py[i];
        let pzi = pz[i];
        let mut axi = 0.0f32;
        let mut ayi = 0.0f32;
        let mut azi = 0.0f32;

        // Full all-pairs loop per `i` is branch-light and auto-vectorizes cleanly with NEON.
        for j in 0..PHYS_BODIES {
            let dx = px[j] - pxi;
            let dy = py[j] - pyi;
            let dz = pz[j] - pzi;
            let r2 = dx * dx + dy * dy + dz * dz;
            let inv_r = fast_inv_sqrt(r2 + PHYS_SOFTENING_SQ);
            let inv_r3 = inv_r * inv_r * inv_r;
            let mut scalar = PHYS_G * inv_r3;
            if r2 < PHYS_CONTACT_DIST_SQ && r2 > 1e-6 {
                let r = r2 * inv_r;
                let overlap = PHYS_CONTACT_DIST - r;
                scalar -= PHYS_REPULSION_K * overlap * inv_r;
            }
            let w = scalar * mass[j];
            axi += dx * w;
            ayi += dy * w;
            azi += dz * w;
        }

        ax[i] = axi;
        ay[i] = ayi;
        az[i] = azi;
    }
}

#[inline(never)]
fn run_physics_sim(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let px = arena.f32s(PHYS_BODIES);
    let py = arena.f32s(PHYS_BODIES);
    let pz = arena.f32s(PHYS_BODIES);
    let vx = arena.f32s(PHYS_BODIES);
    let vy = arena.f32s(PHYS_BODIES);
    let vz = arena.f32s(PHYS_BODIES);
    let ax = arena.f32s(PHYS_BODIES);
    let ay = arena.f32s(PHYS_BODIES);
    let az = arena.f32s(PHYS_BODIES);
    let mass = arena.f32s(PHYS_BODIES);

    let mut state = seed ^ 0x9B05_688C;
    for i in 0..PHYS_BODIES {
        px[i] = u32_to_signed_half(next_u32(&mut state)) * 12.0;
        py[i] = u32_to_signed_half(next_u32(&mut state)) * 12.0;
        pz[i] = u32_to_signed_half(next_u32(&mut state)) * 12.0;
        vx[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
        vy[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
        vz[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
        mass[i] = 0.5 + ((next_u32(&mut state) & 0xFF) as f32) * (1.5 / 255.0);
    }

    black_box(&mut *px);
    compute_accelerations(px, py, pz, mass, ax, ay, az);
    let half_dt = 0.5 * PHYS_DT;

    for _ in 0..PHYS_STEPS {
        for i in 0..PHYS_BODIES {
            vx[i] += ax[i] * half_dt;
            vy[i] += ay[i] * half_dt;
            vz[i] += az[i] * half_dt;

            px[i] += vx[i] * PHYS_DT;
            py[i] += vy[i] * PHYS_DT;
            pz[i] += vz[i] * PHYS_DT;

            if px[i] > PHYS_BOX_HALF {
                px[i] = PHYS_BOX_HALF;
                vx[i] = -vx[i].abs() * PHYS_WALL_RESTITUTION;
            } else if px[i] < -PHYS_BOX_HALF {
                px[i] = -PHYS_BOX_HALF;
                vx[i] = vx[i].abs() * PHYS_WALL_RESTITUTION;
            }
            if py[i] > PHYS_BOX_HALF {
                py[i] = PHYS_BOX_HALF;
                vy[i] = -vy[i].abs() * PHYS_WALL_RESTITUTION;
            } else if py[i] < -PHYS_BOX_HALF {
                py[i] = -PHYS_BOX_HALF;
                vy[i] = vy[i].abs() * PHYS_WALL_RESTITUTION;
            }
            if pz[i] > PHYS_BOX_HALF {
                pz[i] = PHYS_BOX_HALF;
                vz[i] = -vz[i].abs() * PHYS_WALL_RESTITUTION;
            } else if pz[i] < -PHYS_BOX_HALF {
                pz[i] = -PHYS_BOX_HALF;
                vz[i] = vz[i].abs() * PHYS_WALL_RESTITUTION;
            }
        }

        compute_accelerations(px, py, pz, mass, ax, ay, az);

        for i in 0..PHYS_BODIES {
            vx[i] += ax[i] * half_dt;
            vy[i] += ay[i] * half_dt;
            vz[i] += az[i] * half_dt;

            let sp2 = vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i];
            if sp2 > PHYS_MAX_SPEED_SQ {
                let scale = PHYS_MAX_SPEED * fast_inv_sqrt(sp2);
                vx[i] *= scale;
                vy[i] *= scale;
                vz[i] *= scale;
            }
        }
    }

    let mut hash = seed ^ 0x1F83_D9AB;
    for i in 0..PHYS_BODIES {
        hash = mix_f32(hash, px[i]);
        hash = mix_f32(hash, py[i]);
        hash = mix_f32(hash, pz[i]);
    }
    black_box(hash)
}

// ============================================================================
// Workload 5: ChaCha20 + SHA-256 (512 KiB) + 2 MiB Random L3/RAM Pointer Chase
// ============================================================================

#[inline]
fn chacha_qr(s: &mut [u32; 16], a: usize, b: usize, c: usize, d: usize) {
    s[a] = s[a].wrapping_add(s[b]);
    s[d] = (s[d] ^ s[a]).rotate_left(16);
    s[c] = s[c].wrapping_add(s[d]);
    s[b] = (s[b] ^ s[c]).rotate_left(12);
    s[a] = s[a].wrapping_add(s[b]);
    s[d] = (s[d] ^ s[a]).rotate_left(8);
    s[c] = s[c].wrapping_add(s[d]);
    s[b] = (s[b] ^ s[c]).rotate_left(7);
}

fn chacha20_xor(data: &mut [u8], key: &[u32; 8], nonce: &[u32; 3]) {
    let mut counter = 1u32;
    let mut off = 0usize;
    while off < data.len() {
        let init = [
            0x6170_7865, 0x3320_646e, 0x7962_2d32, 0x6b20_6574,
            key[0], key[1], key[2], key[3],
            key[4], key[5], key[6], key[7],
            counter, nonce[0], nonce[1], nonce[2],
        ];
        let mut s = init;
        for _ in 0..10 {
            chacha_qr(&mut s, 0, 4, 8, 12);
            chacha_qr(&mut s, 1, 5, 9, 13);
            chacha_qr(&mut s, 2, 6, 10, 14);
            chacha_qr(&mut s, 3, 7, 11, 15);
            chacha_qr(&mut s, 0, 5, 10, 15);
            chacha_qr(&mut s, 1, 6, 11, 12);
            chacha_qr(&mut s, 2, 7, 8, 13);
            chacha_qr(&mut s, 3, 4, 9, 14);
        }
        for i in 0..16 {
            let ks = s[i].wrapping_add(init[i]).to_le_bytes();
            let base = off + i * 4;
            data[base] ^= ks[0];
            data[base + 1] ^= ks[1];
            data[base + 2] ^= ks[2];
            data[base + 3] ^= ks[3];
        }
        counter = counter.wrapping_add(1);
        off += 64;
    }
}

const SHA256_K: [u32; 64] = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
];

fn sha256_blocks(data: &[u8]) -> [u32; 8] {
    let mut h: [u32; 8] = [
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
        0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    ];
    let mut w = [0u32; 64];
    let mut off = 0usize;
    while off + 64 <= data.len() {
        for i in 0..16 {
            let b = off + i * 4;
            w[i] = u32::from_be_bytes([data[b], data[b + 1], data[b + 2], data[b + 3]]);
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16].wrapping_add(s0).wrapping_add(w[i - 7]).wrapping_add(s1);
        }
        let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut hh] = h;
        for i in 0..64 {
            let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
            let ch = (e & f) ^ ((!e) & g);
            let t1 = hh.wrapping_add(s1).wrapping_add(ch).wrapping_add(SHA256_K[i]).wrapping_add(w[i]);
            let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
            let maj = (a & b) ^ (a & c) ^ (b & c);
            let t2 = s0.wrapping_add(maj);

            hh = g;
            g = f;
            f = e;
            e = d.wrapping_add(t1);
            d = c;
            c = b;
            b = a;
            a = t1.wrapping_add(t2);
        }
        h[0] = h[0].wrapping_add(a);
        h[1] = h[1].wrapping_add(b);
        h[2] = h[2].wrapping_add(c);
        h[3] = h[3].wrapping_add(d);
        h[4] = h[4].wrapping_add(e);
        h[5] = h[5].wrapping_add(f);
        h[6] = h[6].wrapping_add(g);
        h[7] = h[7].wrapping_add(hh);
        off += 64;
    }
    h
}

#[inline(never)]
fn run_crypto_memory(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    // 2 MiB pointer-chase table; reuse its first 512 KiB as crypto buffer first!
    let nodes = arena.u32s(CHASE_NODES);

    // Part A: ChaCha20 encryption + SHA-256 digest over 512 KiB (integer ARX + ILP).
    let mut state = seed ^ 0x5BE0_CD19;
    let mut key = [0u32; 8];
    for k in &mut key {
        *k = next_u32(&mut state);
    }
    let nonce = [next_u32(&mut state), next_u32(&mut state), next_u32(&mut state)];

    let crypto_words = CRYPTO_BYTES / 4;
    for i in 0..crypto_words {
        nodes[i] = next_u32(&mut state);
    }
    let crypto_bytes = unsafe {
        core::slice::from_raw_parts_mut(nodes.as_mut_ptr().cast::<u8>(), CRYPTO_BYTES)
    };
    chacha20_xor(crypto_bytes, &key, &nonce);
    let digest = sha256_blocks(crypto_bytes);

    let hash = seed ^ digest[0] ^ digest[3] ^ digest[7];

    // Part B: 2 MiB single-cycle LCG permutation pointer-chase (L2/L3/RAM latency!).
    // Multiplier 1664525 (1 mod 4) + odd increment guarantees a single full-period cycle
    // over power-of-two CHASE_NODES = 524,288, touching distinct cache lines non-sequentially.
    let mask = (CHASE_NODES - 1) as u32;
    let inc = (digest[1] | 1) ^ 0x3C6E_F35F;
    let mut cur = (digest[2] & mask) as usize;
    // Build permutation: each node points to its LCG successor (dependent chase).
    for i in 0..CHASE_NODES {
        let next_idx = ((i as u32).wrapping_mul(1_664_525).wrapping_add(inc)) & mask;
        nodes[i] = next_idx;
    }
    black_box(&mut *nodes);

    let mut acc = hash;
    for _ in 0..CHASE_STEPS {
        cur = nodes[cur] as usize;
        acc = acc.wrapping_add(cur as u32);
    }
    black_box(mix_u32(hash, acc))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn workspace() -> Vec<u8> {
        vec![0xAAu8; WORKSPACE_BYTES]
    }

    #[test]
    fn deterministic_results_for_all_kinds() {
        let mut ws = workspace();
        for kind in 0..=5 {
            let a = run(kind, 42, &mut ws);
            let b = run(kind, 42, &mut ws);
            assert_eq!(a, b, "kind {kind} must be deterministic across workspace reuse");
            assert_ne!(a, 0, "kind {kind} returned zero");
        }
    }

    #[test]
    fn seed_changes_output_for_all_kinds() {
        let mut ws = workspace();
        for kind in 0..=5 {
            let a = run(kind, 42, &mut ws);
            let b = run(kind, 43, &mut ws);
            assert_ne!(a, b, "kind {kind} did not depend on seed");
        }
    }

    #[test]
    fn distinct_kinds_produce_different_outputs() {
        let mut ws = workspace();
        let vals: Vec<u32> = (0..=5).map(|k| run(k, 123, &mut ws)).collect();
        for i in 0..vals.len() {
            for j in (i + 1)..vals.len() {
                assert_ne!(vals[i], vals[j], "kinds {i} and {j} collided");
            }
        }
    }

    #[test]
    fn unknown_kind_and_small_workspace_return_zero() {
        let mut ws = workspace();
        assert_eq!(run(-1, 1, &mut ws), 0);
        assert_eq!(run(6, 1, &mut ws), 0);
        let mut small = vec![0u8; 1024];
        assert_eq!(run(0, 1, &mut small), 0);
    }

    #[test]
    fn introsort_sorts_edge_and_random_inputs() {
        let mut empty: [u32; 0] = [];
        introsort(&mut empty);
        let mut rev: Vec<u32> = (0..1024).rev().collect();
        introsort(&mut rev);
        assert!(rev.windows(2).all(|w| w[0] <= w[1]));

        let mut dup = vec![7u32; 500];
        introsort(&mut dup);
        assert!(dup.iter().all(|&v| v == 7));
    }

    #[test]
    fn lz77_round_trips_and_compresses() {
        let mut src = vec![0u8; LZ_INPUT_LEN];
        fill_structured_payload(&mut src, 99);
        let mut comp = vec![0u8; LZ_OUTPUT_CAP];
        let mut dec = vec![0u8; LZ_INPUT_LEN];
        let mut head = vec![0u32; LZ_HASH_LEN];
        let mut prev = vec![0u32; LZ_WINDOW];
        let clen = lz77_compress(&src, &mut comp, &mut head, &mut prev).expect("compress");
        assert!(clen < LZ_INPUT_LEN * 8 / 10, "expected real compression, got {clen}");
        let dlen = lz77_decompress(&comp[..clen], &mut dec).expect("decompress");
        assert_eq!(dlen, LZ_INPUT_LEN);
        assert_eq!(dec, src);
    }

    #[test]
    fn chacha20_is_self_inverse() {
        let key = [1, 2, 3, 4, 5, 6, 7, 8];
        let nonce = [9, 10, 11];
        let orig = [0x42u8; 256];
        let mut buf = orig;
        chacha20_xor(&mut buf, &key, &nonce);
        assert_ne!(buf, orig);
        chacha20_xor(&mut buf, &key, &nonce);
        assert_eq!(buf, orig);
    }

    #[test]
    fn core_probe_is_deterministic_and_seed_sensitive() {
        assert_eq!(probe_core(42, 5000), probe_core(42, 5000));
        assert_ne!(probe_core(42, 5000), probe_core(43, 5000));
    }
}

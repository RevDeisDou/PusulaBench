//! Pusula Modern CPU Engine (v0.7): Geekbench-6-inspired workloads with runtime
//! ARM64 hardware ISA acceleration (`AES`, `SHA2`, `CRC32C`, `DotProd`, `I8MM`)
//! and bit-identical portable fallbacks.
//!
//! Operates inside a caller-allocated 8 MiB reusable workspace (`DirectByteBuffer`),
//! zero heap allocations, 100% `no_std` Android 6.0–16 compatible.

use core::hint::black_box;
use core::mem::size_of;

/// Required workspace capacity per worker thread for Modern mode (8 MiB + 128 B align pad).
pub const MODERN_WORKSPACE_BYTES: usize = 8 * 1024 * 1024 + 256;

/// Hardware ISA feature bitmask passed from runtime detection (`/proc/self/auxv` + `/proc/cpuinfo`).
pub const FEATURE_AES: u32 = 1 << 0;
pub const FEATURE_SHA2: u32 = 1 << 1;
pub const FEATURE_CRC32: u32 = 1 << 2;
pub const FEATURE_DOTPROD: u32 = 1 << 3;
pub const FEATURE_I8MM: u32 = 1 << 4;

// Workload 0: Quantized Int8 GEMM (256x256, 4 rounds = 134M Int8 MACs).
const AI_N: usize = 256;
const AI_LEN: usize = AI_N * AI_N;
const AI_ROUNDS: usize = 4;

// Workload 1: 2 MiB AES-128-CTR + SHA-256.
const CRYPTO_LEN: usize = 2 * 1024 * 1024;

// Workload 2: 1 MiB structured JSON-like document parsing + CRC32C.
const DOC_LEN: usize = 1024 * 1024;

// Workload 3: 192x192 3D ray tracing (16 spheres, shadows + reflections) + HDR blur.
const RT_W: usize = 192;
const RT_H: usize = 192;
const RT_SPHERES: usize = 16;
const HDR_W: usize = 512;
const HDR_H: usize = 512;
const HDR_LEN: usize = HDR_W * HDR_H;

// Workload 4: 1 MiB LZ77/LZSS compress + decompress + verify (~3.15 MiB total).
const MLZ_LEN: usize = 1024 * 1024;
const MLZ_CAP: usize = MLZ_LEN + (MLZ_LEN + 7) / 8 + 32;
const MLZ_WINDOW: usize = 4096;
const MLZ_WINDOW_MASK: usize = MLZ_WINDOW - 1;
const MLZ_HASH_BITS: usize = 12;
const MLZ_HASH_LEN: usize = 1 << MLZ_HASH_BITS;

// Workload 5: 8 MiB random graph / L3+RAM pointer chase (exceeds 1-4 MB mobile L3).
const GRAPH_NODES: usize = 2 * 1024 * 1024; // 2,097,152 * 4 B = 8 MiB
const GRAPH_STEPS: usize = 131_072;

const _: () = assert!(2 * AI_LEN + AI_LEN * size_of::<i32>() + 256 <= MODERN_WORKSPACE_BYTES);
const _: () = assert!(CRYPTO_LEN + 256 <= MODERN_WORKSPACE_BYTES);
const _: () = assert!(DOC_LEN + 256 <= MODERN_WORKSPACE_BYTES);
const _: () = assert!(2 * HDR_LEN * size_of::<f32>() + 256 <= MODERN_WORKSPACE_BYTES);
const _: () = assert!(
    2 * MLZ_LEN + MLZ_CAP + (MLZ_HASH_LEN + MLZ_WINDOW) * size_of::<u32>() + 256
        <= MODERN_WORKSPACE_BYTES
);
const _: () = assert!(GRAPH_NODES * size_of::<u32>() + 128 <= MODERN_WORKSPACE_BYTES);

pub fn run(kind: i32, seed: u32, features: u32, workspace: &mut [u8]) -> u32 {
    if workspace.len() < MODERN_WORKSPACE_BYTES {
        return 0;
    }
    let seed = black_box(seed);
    let result = match black_box(kind) {
        0 => run_ai_int8_gemm(seed, features, workspace),
        1 => run_hw_crypto(seed, features, workspace),
        2 => run_json_parse_crc(seed, features, workspace),
        3 => run_raytrace_hdr(seed, workspace),
        4 => run_large_lz77(seed, workspace),
        5 => run_large_graph_memory(seed, workspace),
        _ => 0,
    };
    black_box(result)
}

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
        let rem = (base + self.offset) & (align - 1);
        if rem != 0 {
            self.offset += align - rem;
        }
    }

    fn bytes(&mut self, len: usize) -> &'a mut [u8] {
        self.align_up(64);
        let start = self.offset;
        self.offset = start + len;
        unsafe { core::slice::from_raw_parts_mut(self.buf.as_mut_ptr().add(start), len) }
    }

    fn i8s(&mut self, len: usize) -> &'a mut [i8] {
        let raw = self.bytes(len);
        unsafe { core::slice::from_raw_parts_mut(raw.as_mut_ptr().cast::<i8>(), len) }
    }

    fn i32s(&mut self, len: usize) -> &'a mut [i32] {
        let raw = self.bytes(len * size_of::<i32>());
        unsafe { core::slice::from_raw_parts_mut(raw.as_mut_ptr().cast::<i32>(), len) }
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

// ============================================================================
// Workload 0: Quantized Int8 AI GEMM (I8MM smmla -> DotProd sdot -> Portable)
// Computes C[i, j] = sum_k A[i, k] * BT[j, k] where A and BT are 256x256 i8.
// ============================================================================

fn gemm_i8_scalar(a: &[i8], bt: &[i8], c: &mut [i32]) {
    for i in 0..AI_N {
        let ar = &a[i * AI_N..(i + 1) * AI_N];
        let cr = &mut c[i * AI_N..(i + 1) * AI_N];
        for j in 0..AI_N {
            let br = &bt[j * AI_N..(j + 1) * AI_N];
            let mut acc = 0i32;
            for k in 0..AI_N {
                acc = acc.wrapping_add((ar[k] as i32) * (br[k] as i32));
            }
            cr[j] = acc;
        }
    }
}

#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "dotprod")]
unsafe fn gemm_i8_dotprod(a: &[i8], bt: &[i8], c: &mut [i32]) {
    use core::arch::aarch64::*;
    for i in 0..AI_N {
        let a_ptr = a.as_ptr().add(i * AI_N);
        let c_ptr = c.as_mut_ptr().add(i * AI_N);
        let mut j = 0usize;
        while j < AI_N {
            let b0 = bt.as_ptr().add(j * AI_N);
            let b1 = bt.as_ptr().add((j + 1) * AI_N);
            let b2 = bt.as_ptr().add((j + 2) * AI_N);
            let b3 = bt.as_ptr().add((j + 3) * AI_N);

            let mut acc0 = vdupq_n_s32(0);
            let mut acc1 = vdupq_n_s32(0);
            let mut acc2 = vdupq_n_s32(0);
            let mut acc3 = vdupq_n_s32(0);

            let mut k = 0usize;
            while k < AI_N {
                let va = vld1q_s8(a_ptr.add(k));
                acc0 = vdotq_s32(acc0, va, vld1q_s8(b0.add(k)));
                acc1 = vdotq_s32(acc1, va, vld1q_s8(b1.add(k)));
                acc2 = vdotq_s32(acc2, va, vld1q_s8(b2.add(k)));
                acc3 = vdotq_s32(acc3, va, vld1q_s8(b3.add(k)));
                k += 16;
            }

            *c_ptr.add(j) = vaddvq_s32(acc0);
            *c_ptr.add(j + 1) = vaddvq_s32(acc1);
            *c_ptr.add(j + 2) = vaddvq_s32(acc2);
            *c_ptr.add(j + 3) = vaddvq_s32(acc3);
            j += 4;
        }
    }
}

#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "i8mm")]
unsafe fn gemm_i8_i8mm(a: &[i8], bt: &[i8], c: &mut [i32]) {
    use core::arch::aarch64::*;
    let mut i = 0usize;
    while i < AI_N {
        let a0 = a.as_ptr().add(i * AI_N);
        let a1 = a.as_ptr().add((i + 1) * AI_N);
        let c0 = c.as_mut_ptr().add(i * AI_N);
        let c1 = c.as_mut_ptr().add((i + 1) * AI_N);

        let mut j = 0usize;
        while j < AI_N {
            let b0 = bt.as_ptr().add(j * AI_N);
            let b1 = bt.as_ptr().add((j + 1) * AI_N);
            let b2 = bt.as_ptr().add((j + 2) * AI_N);
            let b3 = bt.as_ptr().add((j + 3) * AI_N);

            let mut acc01 = vdupq_n_s32(0);
            let mut acc23 = vdupq_n_s32(0);

            let mut k = 0usize;
            while k < AI_N {
                let va = vcombine_s8(vld1_s8(a0.add(k)), vld1_s8(a1.add(k)));
                let vb01 = vcombine_s8(vld1_s8(b0.add(k)), vld1_s8(b1.add(k)));
                let vb23 = vcombine_s8(vld1_s8(b2.add(k)), vld1_s8(b3.add(k)));
                core::arch::asm!(
                    "smmla {acc0:v}.4s, {va:v}.16b, {vb0:v}.16b",
                    "smmla {acc1:v}.4s, {va:v}.16b, {vb1:v}.16b",
                    acc0 = inout(vreg) acc01,
                    acc1 = inout(vreg) acc23,
                    va = in(vreg) va,
                    vb0 = in(vreg) vb01,
                    vb1 = in(vreg) vb23,
                    options(pure, nomem, nostack),
                );
                k += 8;
            }

            let mut out01 = [0i32; 4];
            let mut out23 = [0i32; 4];
            vst1q_s32(out01.as_mut_ptr(), acc01);
            vst1q_s32(out23.as_mut_ptr(), acc23);
            *c0.add(j) = out01[0];
            *c0.add(j + 1) = out01[1];
            *c0.add(j + 2) = out23[0];
            *c0.add(j + 3) = out23[1];
            *c1.add(j) = out01[2];
            *c1.add(j + 1) = out01[3];
            *c1.add(j + 2) = out23[2];
            *c1.add(j + 3) = out23[3];
            j += 4;
        }
        i += 2;
    }
}

#[inline(never)]
fn run_ai_int8_gemm(seed: u32, features: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let a = arena.i8s(AI_LEN);
    let bt = arena.i8s(AI_LEN);
    let c = arena.i32s(AI_LEN);

    let mut state = seed ^ 0x1319_8A2E;
    let mut idx = 0usize;
    while idx < AI_LEN {
        let v = next_u32(&mut state);
        a[idx] = (v & 0xFF) as i8;
        a[idx + 1] = ((v >> 8) & 0xFF) as i8;
        a[idx + 2] = ((v >> 16) & 0xFF) as i8;
        a[idx + 3] = ((v >> 24) & 0xFF) as i8;
        let w = next_u32(&mut state);
        bt[idx] = (w & 0xFF) as i8;
        bt[idx + 1] = ((w >> 8) & 0xFF) as i8;
        bt[idx + 2] = ((w >> 16) & 0xFF) as i8;
        bt[idx + 3] = ((w >> 24) & 0xFF) as i8;
        idx += 4;
    }

    let mut hash = seed ^ 0xA5A5_5A5A;
    for r in 0..AI_ROUNDS {
        #[cfg(target_arch = "aarch64")]
        unsafe {
            if (features & FEATURE_I8MM) != 0 {
                gemm_i8_i8mm(a, bt, c);
            } else if (features & FEATURE_DOTPROD) != 0 {
                gemm_i8_dotprod(a, bt, c);
            } else {
                gemm_i8_scalar(a, bt, c);
            }
        }
        #[cfg(not(target_arch = "aarch64"))]
        {
            let _ = features;
            gemm_i8_scalar(a, bt, c);
        }
        black_box(&mut *c);

        // Quantize output back into A (ReLU + shift) to create genuine cross-layer data dependency.
        for i in 0..AI_N {
            let v = c[i * AI_N + ((i + r) & (AI_N - 1))];
            hash = mix_u32(hash, v as u32);
            let q = ((v >> 8).clamp(-127, 127)) as i8;
            a[i * AI_N + ((i + r * 7) & (AI_N - 1))] = q;
        }
    }
    black_box(hash)
}

// ============================================================================
// Workload 1: 2 MiB AES-128-CTR + SHA-256 (ARM64 HW AES/SHA2 -> Software)
// ============================================================================

const AES_SBOX: [u8; 256] = [
    0x63,0x7c,0x77,0x7b,0xf2,0x6b,0x6f,0xc5,0x30,0x01,0x67,0x2b,0xfe,0xd7,0xab,0x76,
    0xca,0x82,0xc9,0x7d,0xfa,0x59,0x47,0xf0,0xad,0xd4,0xa2,0xaf,0x9c,0xa4,0x72,0xc0,
    0xb7,0xfd,0x93,0x26,0x36,0x3f,0xf7,0xcc,0x34,0xa5,0xe5,0xf1,0x71,0xd8,0x31,0x15,
    0x04,0xc7,0x23,0xc3,0x18,0x96,0x05,0x9a,0x07,0x12,0x80,0xe2,0xeb,0x27,0xb2,0x75,
    0x09,0x83,0x2c,0x1a,0x1b,0x6e,0x5a,0xa0,0x52,0x3b,0xd6,0xb3,0x29,0xe3,0x2f,0x84,
    0x53,0xd1,0x00,0xed,0x20,0xfc,0xb1,0x5b,0x6a,0xcb,0xbe,0x39,0x4a,0x4c,0x58,0xcf,
    0xd0,0xef,0xaa,0xfb,0x43,0x4d,0x33,0x85,0x45,0xf9,0x02,0x7f,0x50,0x3c,0x9f,0xa8,
    0x51,0xa3,0x40,0x8f,0x92,0x9d,0x38,0xf5,0xbc,0xb6,0xda,0x21,0x10,0xff,0xf3,0xd2,
    0xcd,0x0c,0x13,0xec,0x5f,0x97,0x44,0x17,0xc4,0xa7,0x7e,0x3d,0x64,0x5d,0x19,0x73,
    0x60,0x81,0x4f,0xdc,0x22,0x2a,0x90,0x88,0x46,0xee,0xb8,0x14,0xde,0x5e,0x0b,0xdb,
    0xe0,0x32,0x3a,0x0a,0x49,0x06,0x24,0x5c,0xc2,0xd3,0xac,0x62,0x91,0x95,0xe4,0x79,
    0xe7,0xc8,0x37,0x6d,0x8d,0xd5,0x4e,0xa9,0x6c,0x56,0xf4,0xea,0x65,0x7a,0xae,0x08,
    0xba,0x78,0x25,0x2e,0x1c,0xa6,0xb4,0xc6,0xe8,0xdd,0x74,0x1f,0x4b,0xbd,0x8b,0x8a,
    0x70,0x3e,0xb5,0x66,0x48,0x03,0xf6,0x0e,0x61,0x35,0x57,0xb9,0x86,0xc1,0x1d,0x9e,
    0xe1,0xf8,0x98,0x11,0x69,0xd9,0x8e,0x94,0x9b,0x1e,0x87,0xe9,0xce,0x55,0x28,0xdf,
    0x8c,0xa1,0x89,0x0d,0xbf,0xe6,0x42,0x68,0x41,0x99,0x2d,0x0f,0xb0,0x54,0xbb,0x16,
];

const AES_RCON: [u8; 10] = [0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36];

fn aes128_expand_key(key: &[u8; 16]) -> [[u8; 16]; 11] {
    let mut rk = [[0u8; 16]; 11];
    rk[0] = *key;
    for r in 1..=10 {
        let prev = rk[r - 1];
        let mut cur = [0u8; 16];
        cur[0] = prev[0] ^ AES_SBOX[prev[13] as usize] ^ AES_RCON[r - 1];
        cur[1] = prev[1] ^ AES_SBOX[prev[14] as usize];
        cur[2] = prev[2] ^ AES_SBOX[prev[15] as usize];
        cur[3] = prev[3] ^ AES_SBOX[prev[12] as usize];
        for i in 4..16 {
            cur[i] = prev[i] ^ cur[i - 4];
        }
        rk[r] = cur;
    }
    rk
}

#[inline]
fn xtime(x: u8) -> u8 {
    (x << 1) ^ (((x >> 7) & 1).wrapping_mul(0x1B))
}

fn aes128_encrypt_block_sw(block: [u8; 16], rk: &[[u8; 16]; 11]) -> [u8; 16] {
    let mut s = [0u8; 16];
    for i in 0..16 {
        s[i] = block[i] ^ rk[0][i];
    }
    for r in 1..=10 {
        // SubBytes + ShiftRows
        let t = [
            AES_SBOX[s[0] as usize],  AES_SBOX[s[5] as usize],  AES_SBOX[s[10] as usize], AES_SBOX[s[15] as usize],
            AES_SBOX[s[4] as usize],  AES_SBOX[s[9] as usize],  AES_SBOX[s[14] as usize], AES_SBOX[s[3] as usize],
            AES_SBOX[s[8] as usize],  AES_SBOX[s[13] as usize], AES_SBOX[s[2] as usize],  AES_SBOX[s[7] as usize],
            AES_SBOX[s[12] as usize], AES_SBOX[s[1] as usize],  AES_SBOX[s[6] as usize],  AES_SBOX[s[11] as usize],
        ];
        if r < 10 {
            for col in 0..4 {
                let c = col * 4;
                let a0 = t[c];
                let a1 = t[c + 1];
                let a2 = t[c + 2];
                let a3 = t[c + 3];
                let x = a0 ^ a1 ^ a2 ^ a3;
                s[c] = a0 ^ x ^ xtime(a0 ^ a1) ^ rk[r][c];
                s[c + 1] = a1 ^ x ^ xtime(a1 ^ a2) ^ rk[r][c + 1];
                s[c + 2] = a2 ^ x ^ xtime(a2 ^ a3) ^ rk[r][c + 2];
                s[c + 3] = a3 ^ x ^ xtime(a3 ^ a0) ^ rk[r][c + 3];
            }
        } else {
            for i in 0..16 {
                s[i] = t[i] ^ rk[10][i];
            }
        }
    }
    s
}

fn aes128_ctr_sw(data: &mut [u8], rk: &[[u8; 16]; 11], nonce: &[u8; 12]) {
    let mut ctr = 0u32;
    let mut off = 0usize;
    while off + 16 <= data.len() {
        let mut blk = [0u8; 16];
        blk[..12].copy_from_slice(nonce);
        blk[12..16].copy_from_slice(&ctr.to_be_bytes());
        let ks = aes128_encrypt_block_sw(blk, rk);
        for i in 0..16 {
            data[off + i] ^= ks[i];
        }
        ctr = ctr.wrapping_add(1);
        off += 16;
    }
}

#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "aes")]
unsafe fn aes128_ctr_hw(data: &mut [u8], rk: &[[u8; 16]; 11], nonce: &[u8; 12]) {
    use core::arch::aarch64::*;
    let k0 = vld1q_u8(rk[0].as_ptr());
    let k1 = vld1q_u8(rk[1].as_ptr());
    let k2 = vld1q_u8(rk[2].as_ptr());
    let k3 = vld1q_u8(rk[3].as_ptr());
    let k4 = vld1q_u8(rk[4].as_ptr());
    let k5 = vld1q_u8(rk[5].as_ptr());
    let k6 = vld1q_u8(rk[6].as_ptr());
    let k7 = vld1q_u8(rk[7].as_ptr());
    let k8 = vld1q_u8(rk[8].as_ptr());
    let k9 = vld1q_u8(rk[9].as_ptr());
    let k10 = vld1q_u8(rk[10].as_ptr());

    let mut ctr = 0u32;
    let mut off = 0usize;
    let ptr = data.as_mut_ptr();
    while off + 64 <= data.len() {
        let mut b0 = [0u8; 16];
        let mut b1 = [0u8; 16];
        let mut b2 = [0u8; 16];
        let mut b3 = [0u8; 16];
        b0[..12].copy_from_slice(nonce);
        b1[..12].copy_from_slice(nonce);
        b2[..12].copy_from_slice(nonce);
        b3[..12].copy_from_slice(nonce);
        b0[12..16].copy_from_slice(&ctr.to_be_bytes());
        b1[12..16].copy_from_slice(&ctr.wrapping_add(1).to_be_bytes());
        b2[12..16].copy_from_slice(&ctr.wrapping_add(2).to_be_bytes());
        b3[12..16].copy_from_slice(&ctr.wrapping_add(3).to_be_bytes());

        let mut s0 = vld1q_u8(b0.as_ptr());
        let mut s1 = vld1q_u8(b1.as_ptr());
        let mut s2 = vld1q_u8(b2.as_ptr());
        let mut s3 = vld1q_u8(b3.as_ptr());

        macro_rules! aes_round {
            ($k:expr) => {
                s0 = vaesmcq_u8(vaeseq_u8(s0, $k));
                s1 = vaesmcq_u8(vaeseq_u8(s1, $k));
                s2 = vaesmcq_u8(vaeseq_u8(s2, $k));
                s3 = vaesmcq_u8(vaeseq_u8(s3, $k));
            };
        }
        aes_round!(k0);
        aes_round!(k1);
        aes_round!(k2);
        aes_round!(k3);
        aes_round!(k4);
        aes_round!(k5);
        aes_round!(k6);
        aes_round!(k7);
        aes_round!(k8);

        s0 = veorq_u8(vaeseq_u8(s0, k9), k10);
        s1 = veorq_u8(vaeseq_u8(s1, k9), k10);
        s2 = veorq_u8(vaeseq_u8(s2, k9), k10);
        s3 = veorq_u8(vaeseq_u8(s3, k9), k10);

        vst1q_u8(ptr.add(off), veorq_u8(vld1q_u8(ptr.add(off)), s0));
        vst1q_u8(ptr.add(off + 16), veorq_u8(vld1q_u8(ptr.add(off + 16)), s1));
        vst1q_u8(ptr.add(off + 32), veorq_u8(vld1q_u8(ptr.add(off + 32)), s2));
        vst1q_u8(ptr.add(off + 48), veorq_u8(vld1q_u8(ptr.add(off + 48)), s3));

        ctr = ctr.wrapping_add(4);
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

fn sha256_sw(data: &[u8]) -> [u32; 8] {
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

#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "sha2")]
unsafe fn sha256_hw(data: &[u8]) -> [u32; 8] {
    use core::arch::aarch64::*;
    let mut h: [u32; 8] = [
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
        0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    ];
    let mut h0 = vld1q_u32(h.as_ptr());
    let mut h1 = vld1q_u32(h.as_ptr().add(4));
    let k_ptr = SHA256_K.as_ptr();

    let mut off = 0usize;
    let ptr = data.as_ptr();
    while off + 64 <= data.len() {
        let mut m0 = vreinterpretq_u32_u8(vrev32q_u8(vld1q_u8(ptr.add(off))));
        let mut m1 = vreinterpretq_u32_u8(vrev32q_u8(vld1q_u8(ptr.add(off + 16))));
        let mut m2 = vreinterpretq_u32_u8(vrev32q_u8(vld1q_u8(ptr.add(off + 32))));
        let mut m3 = vreinterpretq_u32_u8(vrev32q_u8(vld1q_u8(ptr.add(off + 48))));

        let mut s0 = h0;
        let mut s1 = h1;

        macro_rules! sha_quad {
            ($k_idx:expr, $msg:expr) => {{
                let t = vaddq_u32($msg, vld1q_u32(k_ptr.add($k_idx)));
                let prev0 = s0;
                s0 = vsha256hq_u32(s0, s1, t);
                s1 = vsha256h2q_u32(s1, prev0, t);
            }};
        }
        macro_rules! sha_sched {
            ($a:expr, $b:expr, $c:expr, $d:expr) => {
                $a = vsha256su1q_u32(vsha256su0q_u32($a, $b), $c, $d);
            };
        }

        sha_quad!(0, m0);  sha_sched!(m0, m1, m2, m3);
        sha_quad!(4, m1);  sha_sched!(m1, m2, m3, m0);
        sha_quad!(8, m2);  sha_sched!(m2, m3, m0, m1);
        sha_quad!(12, m3); sha_sched!(m3, m0, m1, m2);
        sha_quad!(16, m0); sha_sched!(m0, m1, m2, m3);
        sha_quad!(20, m1); sha_sched!(m1, m2, m3, m0);
        sha_quad!(24, m2); sha_sched!(m2, m3, m0, m1);
        sha_quad!(28, m3); sha_sched!(m3, m0, m1, m2);
        sha_quad!(32, m0); sha_sched!(m0, m1, m2, m3);
        sha_quad!(36, m1); sha_sched!(m1, m2, m3, m0);
        sha_quad!(40, m2); sha_sched!(m2, m3, m0, m1);
        sha_quad!(44, m3); sha_sched!(m3, m0, m1, m2);
        sha_quad!(48, m0);
        sha_quad!(52, m1);
        sha_quad!(56, m2);
        sha_quad!(60, m3);

        h0 = vaddq_u32(h0, s0);
        h1 = vaddq_u32(h1, s1);
        off += 64;
    }
    vst1q_u32(h.as_mut_ptr(), h0);
    vst1q_u32(h.as_mut_ptr().add(4), h1);
    h
}

#[inline(never)]
fn run_hw_crypto(seed: u32, features: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let data = arena.bytes(CRYPTO_LEN);

    let mut state = seed ^ 0x5BE0_CD19;
    let mut key = [0u8; 16];
    let mut nonce = [0u8; 12];
    for c in key.chunks_exact_mut(4) {
        c.copy_from_slice(&next_u32(&mut state).to_le_bytes());
    }
    for c in nonce.chunks_exact_mut(4) {
        c.copy_from_slice(&next_u32(&mut state).to_le_bytes());
    }

    // Fast 4-byte-at-a-time fill of 2 MiB plaintext.
    let mut off = 0usize;
    while off < CRYPTO_LEN {
        let v = next_u32(&mut state);
        let b = v.to_le_bytes();
        data[off] = b[0];
        data[off + 1] = b[1];
        data[off + 2] = b[2];
        data[off + 3] = b[3];
        off += 4;
    }

    let rk = aes128_expand_key(&key);
    #[cfg(target_arch = "aarch64")]
    unsafe {
        if (features & FEATURE_AES) != 0 {
            aes128_ctr_hw(data, &rk, &nonce);
        } else {
            aes128_ctr_sw(data, &rk, &nonce);
        }
    }
    #[cfg(not(target_arch = "aarch64"))]
    {
        let _ = features;
        aes128_ctr_sw(data, &rk, &nonce);
    }

    black_box(&mut *data);

    #[cfg(target_arch = "aarch64")]
    let digest = unsafe {
        if (features & FEATURE_SHA2) != 0 {
            sha256_hw(data)
        } else {
            sha256_sw(data)
        }
    };
    #[cfg(not(target_arch = "aarch64"))]
    let digest = sha256_sw(data);

    let mut hash = seed ^ 0x6A09_E667;
    for &d in &digest {
        hash = mix_u32(hash, d);
    }
    black_box(hash)
}

// ============================================================================
// Workload 2: 1 MiB Structured JSON/Document Parser + CRC32C (HW CRC32 -> SW)
// ============================================================================

const fn make_crc32c_table() -> [u32; 256] {
    let mut table = [0u32; 256];
    let mut i = 0usize;
    while i < 256 {
        let mut crc = i as u32;
        let mut j = 0;
        while j < 8 {
            if (crc & 1) != 0 {
                crc = (crc >> 1) ^ 0x82F6_3B78;
            } else {
                crc >>= 1;
            }
            j += 1;
        }
        table[i] = crc;
        i += 1;
    }
    table
}

const CRC32C_TABLE: [u32; 256] = make_crc32c_table();

fn crc32c_sw(data: &[u8]) -> u32 {
    let mut crc = !0u32;
    for &b in data {
        crc = CRC32C_TABLE[((crc ^ (b as u32)) & 0xFF) as usize] ^ (crc >> 8);
    }
    !crc
}

#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "crc")]
unsafe fn crc32c_hw(data: &[u8]) -> u32 {
    use core::arch::aarch64::*;
    let mut crc = !0u32;
    let mut i = 0usize;
    let len = data.len();
    let ptr = data.as_ptr();
    while i + 8 <= len {
        let word = ptr.add(i).cast::<u64>().read_unaligned();
        crc = __crc32cd(crc, word);
        i += 8;
    }
    while i < len {
        crc = __crc32cb(crc, *ptr.add(i));
        i += 1;
    }
    !crc
}

fn fill_json_doc(buf: &mut [u8], seed: u32) -> usize {
    const KEYS: [&[u8]; 6] = [
        b"\"id\":",
        b",\"val\":",
        b",\"tag\":\"",
        b"\",\"ok\":",
        b",\"arr\":[",
        b"]}",
    ];
    const TAGS: [&[u8]; 4] = [b"alpha", b"beta\\n1", b"gamma_9", b"delta"];
    let mut state = seed ^ 0x3C6E_F372;
    let mut pos = 0usize;
    buf[pos] = b'[';
    pos += 1;

    while pos + 96 < buf.len() {
        if pos > 1 {
            buf[pos] = b',';
            pos += 1;
        }
        buf[pos] = b'{';
        pos += 1;
        let r = next_u32(&mut state);
        // "id":<num>
        let k0 = KEYS[0];
        buf[pos..pos + k0.len()].copy_from_slice(k0);
        pos += k0.len();
        pos += write_u32_ascii(&mut buf[pos..], r & 0xFFFF);

        // ,"val":<signed>
        let k1 = KEYS[1];
        buf[pos..pos + k1.len()].copy_from_slice(k1);
        pos += k1.len();
        if (r & 0x10000) != 0 {
            buf[pos] = b'-';
            pos += 1;
        }
        pos += write_u32_ascii(&mut buf[pos..], (r >> 17) & 0x3FFF);

        // ,"tag":"<tag>"
        let k2 = KEYS[2];
        buf[pos..pos + k2.len()].copy_from_slice(k2);
        pos += k2.len();
        let tag = TAGS[((r >> 2) & 3) as usize];
        buf[pos..pos + tag.len()].copy_from_slice(tag);
        pos += tag.len();

        // ,"ok":true/false
        let k3 = KEYS[3];
        buf[pos..pos + k3.len()].copy_from_slice(k3);
        pos += k3.len();
        let bval: &[u8] = if (r & 1) != 0 { b"true" } else { b"false" };
        buf[pos..pos + bval.len()].copy_from_slice(bval);
        pos += bval.len();

        // ,"arr":[n1,n2,n3]}
        let k4 = KEYS[4];
        buf[pos..pos + k4.len()].copy_from_slice(k4);
        pos += k4.len();
        let r2 = next_u32(&mut state);
        pos += write_u32_ascii(&mut buf[pos..], r2 & 0xFF);
        buf[pos] = b',';
        pos += 1;
        pos += write_u32_ascii(&mut buf[pos..], (r2 >> 8) & 0xFF);
        buf[pos] = b',';
        pos += 1;
        pos += write_u32_ascii(&mut buf[pos..], (r2 >> 16) & 0xFF);

        let k5 = KEYS[5];
        buf[pos..pos + k5.len()].copy_from_slice(k5);
        pos += k5.len();
    }
    buf[pos] = b']';
    pos += 1;
    pos
}

#[inline]
fn write_u32_ascii(dst: &mut [u8], mut n: u32) -> usize {
    let mut tmp = [0u8; 10];
    let mut len = 0usize;
    loop {
        tmp[len] = b'0' + (n % 10) as u8;
        len += 1;
        n /= 10;
        if n == 0 {
            break;
        }
    }
    for i in 0..len {
        dst[i] = tmp[len - 1 - i];
    }
    len
}

#[inline(never)]
fn run_json_parse_crc(seed: u32, features: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let doc = arena.bytes(DOC_LEN);
    let len = fill_json_doc(doc, seed);
    let slice = &doc[..len];
    black_box(slice);

    // Full state-machine JSON scanner/evaluator (branches, escapes, integer parsing, depth tracking).
    let mut i = 0usize;
    let mut depth = 0i32;
    let mut objects = 0u32;
    let mut strings = 0u32;
    let mut num_sum = 0i64;
    let mut str_hash = seed ^ 0x243F_6A88;

    while i < len {
        match slice[i] {
            b'{' | b'[' => {
                depth += 1;
                if slice[i] == b'{' {
                    objects += 1;
                }
                i += 1;
            }
            b'}' | b']' => {
                depth -= 1;
                i += 1;
            }
            b'"' => {
                i += 1;
                let mut h = 2166136261u32;
                while i < len {
                    let b = slice[i];
                    if b == b'\\' && i + 1 < len {
                        h = (h ^ (slice[i + 1] as u32)).wrapping_mul(16777619);
                        i += 2;
                    } else if b == b'"' {
                        i += 1;
                        break;
                    } else {
                        h = (h ^ (b as u32)).wrapping_mul(16777619);
                        i += 1;
                    }
                }
                strings += 1;
                str_hash ^= h;
            }
            b'-' | b'0'..=b'9' => {
                let neg = slice[i] == b'-';
                if neg {
                    i += 1;
                }
                let mut v = 0i64;
                while i < len && slice[i].is_ascii_digit() {
                    v = v * 10 + (slice[i] - b'0') as i64;
                    i += 1;
                }
                num_sum = num_sum.wrapping_add(if neg { -v } else { v });
            }
            b't' => {
                num_sum = num_sum.wrapping_add(1);
                i += 4;
            }
            b'f' => {
                num_sum = num_sum.wrapping_sub(1);
                i += 5;
            }
            _ => i += 1,
        }
    }

    #[cfg(target_arch = "aarch64")]
    let crc = unsafe {
        if (features & FEATURE_CRC32) != 0 {
            crc32c_hw(slice)
        } else {
            crc32c_sw(slice)
        }
    };
    #[cfg(not(target_arch = "aarch64"))]
    let crc = {
        let _ = features;
        crc32c_sw(slice)
    };

    let mut hash = mix_u32(str_hash, crc);
    hash = mix_u32(hash, objects ^ strings ^ (depth as u32));
    hash = mix_u32(hash, num_sum as u32);
    black_box(hash)
}

// ============================================================================
// Workload 3: 3D Ray Tracing (192x192, 16 spheres, shadows + reflections) + HDR Blur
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
fn fast_sqrt(x: f32) -> f32 {
    if x <= 0.0 {
        0.0
    } else {
        x * fast_inv_sqrt(x)
    }
}

#[inline(never)]
fn run_raytrace_hdr(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let img_a = arena.f32s(HDR_LEN);
    let img_b = arena.f32s(HDR_LEN);

    let mut state = seed ^ 0x9B05_688C;
    let mut sx = [0.0f32; RT_SPHERES];
    let mut sy = [0.0f32; RT_SPHERES];
    let mut sz = [0.0f32; RT_SPHERES];
    let mut sr = [0.0f32; RT_SPHERES];
    let mut salb = [0.0f32; RT_SPHERES];

    for i in 0..RT_SPHERES {
        let a = ((next_u32(&mut state) & 0xFFFF) as f32) * (1.0 / 65536.0) - 0.5;
        let b = ((next_u32(&mut state) & 0xFFFF) as f32) * (1.0 / 65536.0) - 0.5;
        let c = ((next_u32(&mut state) & 0xFFFF) as f32) * (1.0 / 65536.0);
        sx[i] = a * 6.0;
        sy[i] = b * 4.0;
        sz[i] = 3.0 + c * 6.0;
        sr[i] = 0.45 + (c * 0.65);
        salb[i] = 0.35 + (c * 0.55);
    }

    let lx = 0.57735f32;
    let ly = 0.57735f32;
    let lz = -0.57735f32;

    let mut hash = seed ^ 0x1F83_D9AB;
    let inv_w = 2.0 / (RT_W as f32);
    let inv_h = 2.0 / (RT_H as f32);

    // Part A: 192x192 Ray Tracing with 3 reflection bounces + shadow rays.
    for py in 0..RT_H {
        let ny = 1.0 - (py as f32) * inv_h;
        for px in 0..RT_W {
            let nx = (px as f32) * inv_w - 1.0;
            let mut ox = 0.0f32;
            let mut oy = 0.0f32;
            let mut oz = 0.0f32;
            let inv_len = fast_inv_sqrt(nx * nx + ny * ny + 1.0);
            let mut dx = nx * inv_len;
            let mut dy = ny * inv_len;
            let mut dz = inv_len;

            let mut energy = 1.0f32;
            let mut accum = 0.0f32;

            for _bounce in 0..3 {
                let mut best_t = 1e9f32;
                let mut hit = -1i32;
                for s in 0..RT_SPHERES {
                    let ocx = ox - sx[s];
                    let ocy = oy - sy[s];
                    let ocz = oz - sz[s];
                    let b = ocx * dx + ocy * dy + ocz * dz;
                    let c = ocx * ocx + ocy * ocy + ocz * ocz - sr[s] * sr[s];
                    let disc = b * b - c;
                    if disc > 0.0 {
                        let t = -b - fast_sqrt(disc);
                        if t > 0.001 && t < best_t {
                            best_t = t;
                            hit = s as i32;
                        }
                    }
                }
                if hit < 0 {
                    accum += energy * (0.2 + 0.3 * (dy + 1.0));
                    break;
                }
                let h = hit as usize;
                let hx = ox + dx * best_t;
                let hy = oy + dy * best_t;
                let hz = oz + dz * best_t;
                let inv_r = 1.0 / sr[h];
                let nrmx = (hx - sx[h]) * inv_r;
                let nrmy = (hy - sy[h]) * inv_r;
                let nrmz = (hz - sz[h]) * inv_r;

                // Shadow ray
                let mut shadowed = false;
                for s in 0..RT_SPHERES {
                    if s == h {
                        continue;
                    }
                    let ocx = hx - sx[s];
                    let ocy = hy - sy[s];
                    let ocz = hz - sz[s];
                    let b = ocx * lx + ocy * ly + ocz * lz;
                    let c = ocx * ocx + ocy * ocy + ocz * ocz - sr[s] * sr[s];
                    let disc = b * b - c;
                    if disc > 0.0 && (-b - fast_sqrt(disc)) > 0.001 {
                        shadowed = true;
                        break;
                    }
                }
                let ndl = (nrmx * lx + nrmy * ly + nrmz * lz).max(0.0);
                let light = if shadowed { 0.12 } else { 0.12 + 0.88 * ndl };
                accum += energy * salb[h] * light;

                // Reflect
                let dot = dx * nrmx + dy * nrmy + dz * nrmz;
                dx -= 2.0 * dot * nrmx;
                dy -= 2.0 * dot * nrmy;
                dz -= 2.0 * dot * nrmz;
                ox = hx + nrmx * 0.002;
                oy = hy + nrmy * 0.002;
                oz = hz + nrmz * 0.002;
                energy *= 0.45;
            }
            img_a[py * HDR_W + px] = accum;
            if ((px + py) & 15) == 0 {
                hash = mix_u32(hash, accum.to_bits());
            }
        }
    }

    // Part B: Fill remaining 512x512 HDR buffer and run separable 5-tap FP32 Gaussian blur (2 MiB).
    for i in 0..HDR_LEN {
        if (i % HDR_W) >= RT_W || (i / HDR_W) >= RT_H {
            img_a[i] = ((i.wrapping_mul(2654435761) >> 20) as f32) * (1.0 / 4096.0);
        }
    }
    // Horizontal pass (img_a -> img_b)
    for y in 0..HDR_H {
        let row = y * HDR_W;
        img_b[row] = img_a[row];
        img_b[row + 1] = img_a[row + 1];
        img_b[row + HDR_W - 2] = img_a[row + HDR_W - 2];
        img_b[row + HDR_W - 1] = img_a[row + HDR_W - 1];
        for x in 2..(HDR_W - 2) {
            img_b[row + x] = img_a[row + x - 2] * 0.0625
                + img_a[row + x - 1] * 0.25
                + img_a[row + x] * 0.375
                + img_a[row + x + 1] * 0.25
                + img_a[row + x + 2] * 0.0625;
        }
    }
    // Vertical pass (img_b -> img_a)
    for y in 2..(HDR_H - 2) {
        let row = y * HDR_W;
        let r_m2 = row - 2 * HDR_W;
        let r_m1 = row - HDR_W;
        let r_p1 = row + HDR_W;
        let r_p2 = row + 2 * HDR_W;
        for x in 0..HDR_W {
            img_a[row + x] = img_b[r_m2 + x] * 0.0625
                + img_b[r_m1 + x] * 0.25
                + img_b[row + x] * 0.375
                + img_b[r_p1 + x] * 0.25
                + img_b[r_p2 + x] * 0.0625;
        }
    }

    for i in (0..HDR_LEN).step_by(257) {
        hash = mix_u32(hash, img_a[i].to_bits());
    }
    black_box(hash)
}

// ============================================================================
// Workload 4: 1 MiB LZ77/LZSS Compress + Decompress + Verify (~3.15 MiB)
// ============================================================================

#[inline]
fn mlz_hash3(b0: u8, b1: u8, b2: u8) -> usize {
    let v = (b0 as u32) | ((b1 as u32) << 8) | ((b2 as u32) << 16);
    (v.wrapping_mul(0x9E37_79B1) >> (32 - MLZ_HASH_BITS)) as usize
}

#[inline(never)]
fn run_large_lz77(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let src = arena.bytes(MLZ_LEN);
    let comp = arena.bytes(MLZ_CAP);
    let dec = arena.bytes(MLZ_LEN);
    let head = arena.u32s(MLZ_HASH_LEN);
    let prev = arena.u32s(MLZ_WINDOW);

    // Fill 1 MiB realistic mixed JSON/log data.
    let filled = fill_json_doc(src, seed ^ 0x428A_2F98);
    for i in filled..MLZ_LEN {
        src[i] = src[i - filled];
    }
    for h in head.iter_mut() {
        *h = 0;
    }
    for p in prev.iter_mut() {
        *p = 0;
    }

    let mut pos = 0usize;
    let mut out_pos = 0usize;
    let mut flag_pos = 0usize;
    let mut flags = 0u8;
    let mut flag_bit = 0u8;

    while pos < MLZ_LEN {
        if flag_bit == 0 {
            flag_pos = out_pos;
            comp[flag_pos] = 0;
            out_pos += 1;
        }
        let mut best_len = 0usize;
        let mut best_dist = 0usize;

        if pos + 3 <= MLZ_LEN {
            let h = mlz_hash3(src[pos], src[pos + 1], src[pos + 2]);
            let mut cur = head[h] as usize;
            prev[pos & MLZ_WINDOW_MASK] = cur as u32;
            head[h] = (pos + 1) as u32;

            let max_match = (MLZ_LEN - pos).min(18);
            let mut chain = 0usize;
            while cur != 0 && chain < 8 {
                let cand = cur - 1;
                if cand >= pos {
                    break;
                }
                let dist = pos - cand;
                if dist > MLZ_WINDOW {
                    break;
                }
                if src[cand] == src[pos]
                    && src[cand + 1] == src[pos + 1]
                    && src[cand + 2] == src[pos + 2]
                    && (best_len < 3 || src[cand + best_len] == src[pos + best_len])
                {
                    let mut mlen = 3;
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
                cur = prev[cand & MLZ_WINDOW_MASK] as usize;
                chain += 1;
            }
        }

        if best_len >= 3 {
            flags |= 1u8 << flag_bit;
            let token = (((best_len - 3) as u16) << 12) | ((best_dist - 1) as u16);
            let tb = token.to_le_bytes();
            comp[out_pos] = tb[0];
            comp[out_pos + 1] = tb[1];
            out_pos += 2;
            let end = pos + best_len;
            let mut p = pos + 1;
            while p < end && p + 3 <= MLZ_LEN {
                let h = mlz_hash3(src[p], src[p + 1], src[p + 2]);
                prev[p & MLZ_WINDOW_MASK] = head[h];
                head[h] = (p + 1) as u32;
                p += 1;
            }
            pos = end;
        } else {
            comp[out_pos] = src[pos];
            out_pos += 1;
            pos += 1;
        }
        flag_bit += 1;
        if flag_bit == 8 {
            comp[flag_pos] = flags;
            flags = 0;
            flag_bit = 0;
        }
    }
    if flag_bit != 0 {
        comp[flag_pos] = flags;
    }

    // Decompress and verify
    let mut in_p = 0usize;
    let mut dec_p = 0usize;
    let mut dflags = 0u8;
    let mut dbit = 8u8;
    while in_p < out_pos {
        if dbit == 8 {
            dflags = comp[in_p];
            in_p += 1;
            dbit = 0;
            if in_p >= out_pos {
                break;
            }
        }
        let is_m = (dflags & (1u8 << dbit)) != 0;
        dbit += 1;
        if is_m {
            let tok = u16::from_le_bytes([comp[in_p], comp[in_p + 1]]);
            in_p += 2;
            let dist = ((tok & 0x0FFF) as usize) + 1;
            let mlen = ((tok >> 12) as usize) + 3;
            for _ in 0..mlen {
                dec[dec_p] = dec[dec_p - dist];
                dec_p += 1;
            }
        } else {
            dec[dec_p] = comp[in_p];
            dec_p += 1;
            in_p += 1;
        }
    }

    let mut hash = mix_u32(seed ^ 0x510E_527F, out_pos as u32);
    if dec_p != MLZ_LEN {
        hash ^= 0xDEAD_0010;
    } else {
        for i in (0..MLZ_LEN).step_by(64) {
            if dec[i] != src[i] {
                hash ^= 0xDEAD_0011;
                break;
            }
            hash = mix_u32(hash, dec[i] as u32);
        }
    }
    black_box(hash)
}

// ============================================================================
// Workload 5: 8 MiB Random Graph / L3+RAM Pointer Chase (exceeds 1-4 MB L3)
// ============================================================================

#[inline(never)]
fn run_large_graph_memory(seed: u32, workspace: &mut [u8]) -> u32 {
    let mut arena = Arena::new(workspace);
    let nodes = arena.u32s(GRAPH_NODES);
    let mask = (GRAPH_NODES - 1) as u32;
    let inc = (seed.wrapping_mul(0x9E37_79B9) | 1) ^ 0x243F_6A88;

    // Build full-period 8 MiB permutation graph in memory.
    for i in 0..GRAPH_NODES {
        nodes[i] = ((i as u32).wrapping_mul(1_664_525).wrapping_add(inc)) & mask;
    }
    black_box(&mut *nodes);

    // 131,072 dependent pointer-chase steps + neighbor degree mix across 8 MiB.
    let mut cur = (seed ^ 0xA54F_F53A) & mask;
    let mut acc = seed ^ 0xBB67_AE85;
    for _ in 0..GRAPH_STEPS {
        let nxt = nodes[cur as usize];
        let nbr = nodes[((nxt ^ 0x5A5A) & mask) as usize];
        acc = acc.wrapping_add(nxt ^ nbr);
        cur = nxt;
    }
    black_box(mix_u32(acc, cur))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn workspace() -> Vec<u8> {
        vec![0x55u8; MODERN_WORKSPACE_BYTES]
    }

    #[test]
    fn all_six_modern_workloads_are_deterministic_and_seed_sensitive() {
        let mut ws = workspace();
        for kind in 0..=5 {
            let a = run(kind, 42, 0, &mut ws);
            let b = run(kind, 42, 0, &mut ws);
            let c = run(kind, 43, 0, &mut ws);
            assert_eq!(a, b, "modern kind {kind} not deterministic");
            assert_ne!(a, 0, "modern kind {kind} returned 0");
            assert_ne!(a, c, "modern kind {kind} ignored seed");
        }
    }

    #[test]
    fn aes128_matches_fips197_test_vector() {
        // FIPS 197 Appendix B test vector.
        let key: [u8; 16] = [
            0x2b, 0x7e, 0x15, 0x16, 0x28, 0xae, 0xd2, 0xa6,
            0xab, 0xf7, 0x15, 0x88, 0x09, 0xcf, 0x4f, 0x3c,
        ];
        let pt: [u8; 16] = [
            0x32, 0x43, 0xf6, 0xa8, 0x88, 0x5a, 0x30, 0x8d,
            0x31, 0x31, 0x98, 0xa2, 0xe0, 0x37, 0x07, 0x34,
        ];
        let expected: [u8; 16] = [
            0x39, 0x25, 0x84, 0x1d, 0x02, 0xdc, 0x09, 0xfb,
            0xdc, 0x11, 0x85, 0x97, 0x19, 0x6a, 0x0b, 0x32,
        ];
        let rk = aes128_expand_key(&key);
        assert_eq!(aes128_encrypt_block_sw(pt, &rk), expected);
    }

    #[test]
    fn crc32c_matches_standard_check_value() {
        assert_eq!(crc32c_sw(b"123456789"), 0xE306_9283);
    }

    #[test]
    fn modern_rejects_unknown_kind_and_small_workspace() {
        let mut ws = workspace();
        assert_eq!(run(-1, 1, 0, &mut ws), 0);
        assert_eq!(run(6, 1, 0, &mut ws), 0);
        let mut small = vec![0u8; 4096];
        assert_eq!(run(0, 1, 0, &mut small), 0);
    }
}

//! Sabit iş birimli, `no_std` uyumlu benchmark iş yükleri (Rust 2021).
//!
//! Bu modül yığın (heap) ayırmaz ve `std`, `libc`, `memmove`, `sqrt` veya
//! harici bağımlılık kullanmaz. Bellek kopyalama ve sıfırlama için derleyicinin
//! üretebileceği `memcpy` ve `memset` sembollerinin bağlı olduğu varsayılır.
//!
//! # İş yükleri ve tahmini iş miktarı
//!
//! Her `run(kind, seed)` çağrısı sabit boyutlu tek bir iş birimi çalıştırır ve
//! ölü kod elemeyi (DCE) önlemek için `core::hint::black_box` ile korunmuş
//! deterministik bir `u32` doğrulama değeri döndürür.
//!
//! Hedef süre: tek çekirdekli ARM64 işlemcide release derlemesinde çağrı başına
//! yaklaşık `0.1–2 ms` (çekirdek sınıfına ve saat hızına göre değişir).
//! Tüm iş yükleri ayrı `#[inline(never)]` fonksiyonlarda çalışır ve her biri
//! `< 64 KB` stack kullanır (ARM32/ARM64 ABI güvenli):
//!
//! | `kind` | İş yükü | Boyut / Tekrar | Yaklaşık İş Miktarı | Stack |
//! |---:|---|---|---|---|
//! | `0` | Tamsayı sıralama (Shell sort, Ciura boşlukları) | `4096 x u32`, 1 tur | ~75K–110K karşılaştırma/kaydırma + sıra doğrulama | ~16 KB |
//! | `1` | FP32 matris çarpımı (`ikj`, geri beslemeli) | `64 x 64 f32`, 3 tur | `3 x 64^3 = 786,432` çarp-topla (~1.57M FLOP) | ~32.25 KB |
//! | `2` | Gri görüntü filtresi (3x3 Gaussian + 3x3 Sobel L1) | `128 x 128 u8`, 2 tur | 4 geçiş, `~63.5K` iç piksel (~570K 3x3 örnek) | ~32 KB |
//! | `3` | Gerçek veri sıkıştırma (LZ77/LZSS encode + decode) | `8192 B` giriş, 2 tur | Hash zincirli sıkıştırma + açma + doğrulama | ~31 KB |
//! | `4` | 3B fizik simülasyonu (N-body + çarpışma, Verlet) | `96` cisim, `10` adım | `45.6K` çift etkileşimi (~1.1M FLOP, `sqrt` yok) | ~3.75 KB |
//!
//! Bilinmeyen `kind` değerleri panik üretmeden deterministik olarak `0` döner.
//! Tüm dizin ve karma (hash) aritmetiği ARM32 (32-bit `usize`) taşma ve alt
//! taşma güvenliğine uygun biçimde sınırlandırılmıştır.

use core::hint::black_box;
use core::mem::size_of;

/// İş yükü 0: Shell sort dizi boyutu (`4096 * 4 = 16,384` bayt).
const INT_LEN: usize = 4096;

/// İş yükü 1: Kare FP32 matris kenar boyutu ve tekrar sayısı.
/// Stack: `2 * 64 * 64 * 4 + 64 * 4 = 33,024` bayt (~32.25 KB).
const MAT_N: usize = 64;
const MAT_LEN: usize = MAT_N * MAT_N;
const MAT_REPEATS: usize = 3;

/// İş yükü 2: Gri görüntü boyutları ve blur+Sobel tur sayısı.
/// Stack: `2 * 128 * 128 = 32,768` bayt (32 KB).
const IMG_W: usize = 128;
const IMG_H: usize = 128;
const IMG_LEN: usize = IMG_W * IMG_H;
const IMG_ROUNDS: usize = 2;

/// İş yükü 3: LZ77/LZSS veri sıkıştırma ve geri açma parametreleri.
/// En kötü durumda (tüm literal) her 8 bayt için 1 bayrak baytı eklenir:
/// `8192 + (8192 + 7) / 8 = 9216` bayt.
/// Stack üst sınırı: `8192 + 9216 + 8192 + 1024*2 + 2048*2 = 31,744` bayt (~31 KB).
const LZ_INPUT_LEN: usize = 8192;
const LZ_OUTPUT_CAP: usize = LZ_INPUT_LEN + (LZ_INPUT_LEN + 7) / 8;
const LZ_WINDOW: usize = 2048;
const LZ_WINDOW_MASK: usize = LZ_WINDOW - 1;
const LZ_HASH_BITS: usize = 10;
const LZ_HASH_LEN: usize = 1 << LZ_HASH_BITS;
const LZ_MIN_MATCH: usize = 3;
const LZ_MAX_MATCH: usize = 34; // 3 + 31 (5 bit)
const LZ_MAX_CHAIN: usize = 12;
const LZ_ROUNDS: usize = 2;

/// İş yükü 4: 3B N-body çekim + yumuşak çarpışma fizik simülasyonu (Velocity Verlet).
/// Stack: `10 * 96 * 4 = 3,840` bayt (~3.75 KB).
const PHYS_BODIES: usize = 96;
const PHYS_STEPS: usize = 10;
const PHYS_DT: f32 = 0.02;
const PHYS_G: f32 = 1.2;
const PHYS_SOFTENING_SQ: f32 = 0.04;
const PHYS_CONTACT_DIST: f32 = 0.45;
const PHYS_CONTACT_DIST_SQ: f32 = PHYS_CONTACT_DIST * PHYS_CONTACT_DIST;
const PHYS_REPULSION_K: f32 = 18.0;
const PHYS_BOX_HALF: f32 = 8.0;
const PHYS_WALL_RESTITUTION: f32 = 0.82;
const PHYS_MAX_SPEED: f32 = 8.0;
const PHYS_MAX_SPEED_SQ: f32 = PHYS_MAX_SPEED * PHYS_MAX_SPEED;

const STACK_BUDGET_BYTES: usize = 64 * 1024;

// Derleme zamanı boyut ve taşma güvenliği doğrulamaları (ARM32/ARM64).
const _: () = assert!(INT_LEN >= 1);
const _: () = assert!(INT_LEN * size_of::<u32>() < STACK_BUDGET_BYTES);
const _: () = assert!(MAT_N.is_power_of_two());
const _: () = assert!(MAT_N * MAT_N == MAT_LEN);
const _: () =
    assert!(2 * MAT_LEN * size_of::<f32>() + MAT_N * size_of::<f32>() < STACK_BUDGET_BYTES);
const _: () = assert!(IMG_W >= 3 && IMG_H >= 3);
const _: () = assert!(IMG_W * IMG_H == IMG_LEN);
const _: () = assert!(IMG_LEN % 4 == 0);
const _: () = assert!(2 * IMG_LEN * size_of::<u8>() < STACK_BUDGET_BYTES);
const _: () = assert!(LZ_INPUT_LEN >= 1 && LZ_INPUT_LEN < u16::MAX as usize);
const _: () = assert!(LZ_WINDOW.is_power_of_two() && LZ_WINDOW == 2048);
const _: () = assert!(LZ_HASH_LEN.is_power_of_two());
const _: () = assert!(LZ_MAX_MATCH - LZ_MIN_MATCH == 31);
const _: () = assert!(
    2 * LZ_INPUT_LEN * size_of::<u8>()
        + LZ_OUTPUT_CAP * size_of::<u8>()
        + (LZ_HASH_LEN + LZ_WINDOW) * size_of::<u16>()
        < STACK_BUDGET_BYTES
);
const _: () = assert!(PHYS_BODIES >= 2);
const _: () = assert!(PHYS_STEPS >= 1);
const _: () = assert!(10 * PHYS_BODIES * size_of::<f32>() < STACK_BUDGET_BYTES);

/// Seçilen sabit iş yükünü `seed` ile deterministik olarak çalıştırır.
///
/// - `kind == 0`: `4096` elemanlı deterministik `u32` Shell sort ve doğrulama.
/// - `kind == 1`: `64x64` FP32 matris çarpımı (`3` bağımlı tur, `ikj` düzeni).
/// - `kind == 2`: `128x128` gri görüntüde `2` tur 3x3 Gaussian + Sobel L1 (`sqrt` yok).
/// - `kind == 3`: `8192 B` yapısal veride `2` tur LZ77/LZSS sıkıştırma + geri açma.
/// - `kind == 4`: `96` cisimli 3B N-body + yumuşak çarpışma simülasyonu (`10` adım, Verlet).
/// - Diğer değerler: `0`.
pub fn run(kind: i32, seed: u32) -> u32 {
    let seed = black_box(seed);
    let result = match black_box(kind) {
        0 => run_int_sort(seed),
        1 => run_fp32_matmul(seed),
        2 => run_gray_filter(seed),
        3 => run_lz77_compress(seed),
        4 => run_physics_sim(seed),
        _ => 0,
    };
    black_box(result)
}

/// SplitMix32 tarzı taşma-güvenli deterministik PRNG (`seed == 0` dahil).
#[inline]
fn next_u32(state: &mut u32) -> u32 {
    *state = state.wrapping_add(0x9E37_79B9);
    let mut z = *state;
    z = (z ^ (z >> 16)).wrapping_mul(0x7FEB_352D);
    z = (z ^ (z >> 15)).wrapping_mul(0x846C_A68B);
    z ^ (z >> 16)
}

/// 32-bit doğrulama karma karıştırıcısı (sadece sarılan aritmetik).
#[inline]
fn mix_u32(hash: u32, value: u32) -> u32 {
    let mixed = hash ^ value.wrapping_mul(0x9E37_79B9);
    mixed.rotate_left(13).wrapping_mul(0x85EB_CA6B)
}

/// Genişletilmiş Ciura boşluk dizisiyle yerinde, özyinelemesiz Shell sort.
///
/// Yalnızca skaler dizi okuma/yazma kullanır; `memmove` veya yığın ayırma üretmez.
fn shell_sort(data: &mut [u32]) {
    const GAPS: [usize; 9] = [1750, 701, 301, 132, 57, 23, 10, 4, 1];
    let len = data.len();

    for &gap in &GAPS {
        if gap >= len {
            continue;
        }
        let mut i = gap;
        while i < len {
            let value = data[i];
            let mut j = i;
            while j >= gap && data[j - gap] > value {
                data[j] = data[j - gap];
                j -= gap;
            }
            data[j] = value;
            i += 1;
        }
    }
}

/// `kind == 0`: Deterministik `u32` dizi doldurma, Shell sort ve sıra doğrulama.
#[inline(never)]
fn run_int_sort(seed: u32) -> u32 {
    let mut data = [0u32; INT_LEN];
    let mut state = seed;

    for slot in &mut data {
        *slot = next_u32(&mut state);
    }

    black_box(&mut data);
    shell_sort(&mut data);
    black_box(&mut data);

    let mut hash = seed ^ 0x243F_6A88;
    let mut prev = data[0];
    let mut sorted = true;
    hash = mix_u32(hash, prev);

    for &val in &data[1..] {
        if val < prev {
            sorted = false;
        }
        prev = val;
        hash = mix_u32(hash, val);
    }

    if !sorted {
        hash ^= 0xDEAD_0001;
    }

    black_box(hash)
}

/// `u32` bitlerini `[-0.5, 0.5)` aralığında sınırlı `f32` değerine dönüştürür.
#[inline]
fn u32_to_signed_half(bits: u32) -> f32 {
    ((bits & 0xFFFF) as f32) * (1.0 / 65536.0) - 0.5
}

/// `kind == 1`: `64x64` FP32 matris çarpımı (`3` bağımlı tur, `ikj` döngü düzeni).
///
/// Sonuç matrisi tek satırlık `row_c` tamponunda toplanır; böylece stack kullanımı
/// 3 tam matris (48 KB) yerine ~32.25 KB seviyesinde tutulur.
/// Her satır sonunda `|a[row, col]| <= 0.5` sınırını koruyan tek bir değer
/// `a` matrisine geri beslenir; böylece turlar arasında gerçek veri bağımlılığı
/// oluşur ve `NaN`/`Inf` oluşumu engellenir.
#[inline(never)]
fn run_fp32_matmul(seed: u32) -> u32 {
    let mut a = [0.0f32; MAT_LEN];
    let mut b = [0.0f32; MAT_LEN];
    let mut row_c = [0.0f32; MAT_N];
    let mut state = seed ^ 0x1319_8A2E;

    for slot in &mut a {
        *slot = u32_to_signed_half(next_u32(&mut state));
    }
    for slot in &mut b {
        *slot = u32_to_signed_half(next_u32(&mut state));
    }

    black_box(&mut a);
    black_box(&mut b);

    let mut hash = seed ^ 0xA5A5_5A5A;

    for r in 0..MAT_REPEATS {
        for i in 0..MAT_N {
            let row_offset = i * MAT_N;
            for item in &mut row_c {
                *item = 0.0;
            }
            for k in 0..MAT_N {
                let a_ik = a[row_offset + k];
                let b_row_offset = k * MAT_N;
                for j in 0..MAT_N {
                    row_c[j] += a_ik * b[b_row_offset + j];
                }
            }
            for &val in &row_c {
                let bits = val.to_bits();
                let normalized = if bits == 0x8000_0000 { 0 } else { bits };
                hash = mix_u32(hash, normalized);
            }
            // Satır i tamamlandığı için `a[i, col]` güncellemesi bir sonraki turu
            // mevcut tura bağımlı kılar. `|row_c| <= 64 * 0.25 = 16` => `/32 <= 0.5`.
            let col = (i + r) & (MAT_N - 1);
            a[row_offset + col] = row_c[col] * (1.0 / 32.0);
        }
        black_box(&mut a);
    }

    black_box(hash)
}

/// İç piksel `(x, y)` için 3x3 Gaussian bulanıklaştırma (`[1,2,1; 2,4,2; 1,2,1] >> 4`).
/// Çağıran `1 <= x < w - 1` ve `1 <= y < h - 1` koşulunu sağlamalıdır.
#[inline]
fn gaussian_3x3_pixel(src: &[u8], w: usize, x: usize, y: usize) -> u8 {
    let mid = y * w + x;
    let top = mid - w;
    let bot = mid + w;

    let sum = (src[top - 1] as u32)
        + ((src[top] as u32) << 1)
        + (src[top + 1] as u32)
        + ((src[mid - 1] as u32) << 1)
        + ((src[mid] as u32) << 2)
        + ((src[mid + 1] as u32) << 1)
        + (src[bot - 1] as u32)
        + ((src[bot] as u32) << 1)
        + (src[bot + 1] as u32);

    (sum >> 4) as u8
}

/// İç piksel `(x, y)` için `sqrt` kullanmayan 3x3 Sobel L1 kenar büyüklüğü.
/// Çağıran `1 <= x < w - 1` ve `1 <= y < h - 1` koşulunu sağlamalıdır.
#[inline]
fn sobel_l1_pixel(src: &[u8], w: usize, x: usize, y: usize) -> u8 {
    let mid = y * w + x;
    let top = mid - w;
    let bot = mid + w;

    let tl = src[top - 1] as i32;
    let tc = src[top] as i32;
    let tr = src[top + 1] as i32;
    let ml = src[mid - 1] as i32;
    let mr = src[mid + 1] as i32;
    let bl = src[bot - 1] as i32;
    let bc = src[bot] as i32;
    let br = src[bot + 1] as i32;

    let gx = -tl + tr - (ml << 1) + (mr << 1) - bl + br;
    let gy = -tl - (tc << 1) - tr + bl + (bc << 1) + br;
    let mag = gx.unsigned_abs() + gy.unsigned_abs();

    if mag > 255 {
        255
    } else {
        mag as u8
    }
}

/// `src` görüntüsüne 3x3 Gaussian bulanıklaştırma uygular, sonucu `dst`ye yazar.
fn gaussian_blur_pass(src: &[u8; IMG_LEN], dst: &mut [u8; IMG_LEN]) {
    let last_x = IMG_W - 1;
    let last_y = IMG_H - 1;

    for x in 0..IMG_W {
        dst[x] = src[x];
        let bottom = last_y * IMG_W + x;
        dst[bottom] = src[bottom];
    }

    for y in 1..last_y {
        let row = y * IMG_W;
        dst[row] = src[row];
        dst[row + last_x] = src[row + last_x];
        for x in 1..last_x {
            dst[row + x] = gaussian_3x3_pixel(src, IMG_W, x, y);
        }
    }
}

/// `src` görüntüsüne 3x3 Sobel L1 kenar filtresi uygular, sonucu `dst`ye yazar.
fn sobel_l1_pass(src: &[u8; IMG_LEN], dst: &mut [u8; IMG_LEN]) {
    let last_x = IMG_W - 1;
    let last_y = IMG_H - 1;

    for x in 0..IMG_W {
        dst[x] = 0;
        let bottom = last_y * IMG_W + x;
        dst[bottom] = 0;
    }

    for y in 1..last_y {
        let row = y * IMG_W;
        dst[row] = 0;
        dst[row + last_x] = 0;
        for x in 1..last_x {
            dst[row + x] = sobel_l1_pixel(src, IMG_W, x, y);
        }
    }
}

/// `kind == 2`: `128x128` gri görüntüde 2 tur Gaussian bulanıklaştırma + Sobel L1.
#[inline(never)]
fn run_gray_filter(seed: u32) -> u32 {
    let mut src = [0u8; IMG_LEN];
    let mut dst = [0u8; IMG_LEN];
    let mut state = seed ^ 0x0370_7344;

    for y in 0..IMG_H {
        let row = y * IMG_W;
        let gy = (y as u32).wrapping_mul(5);
        for x in 0..IMG_W {
            let pattern = (x as u32).wrapping_mul(3) ^ gy;
            let noise = next_u32(&mut state);
            src[row + x] = (pattern.wrapping_add(noise) & 0xFF) as u8;
        }
    }

    black_box(&mut src);

    for _ in 0..IMG_ROUNDS {
        gaussian_blur_pass(&src, &mut dst);
        sobel_l1_pass(&dst, &mut src);
    }

    black_box(&mut src);

    let mut hash = seed ^ 0x517C_C1B7;
    let mut i = 0;
    while i < IMG_LEN {
        let word = u32::from_le_bytes([src[i], src[i + 1], src[i + 2], src[i + 3]]);
        hash = mix_u32(hash, word);
        i += 4;
    }

    black_box(hash)
}

/// 3 baytlık LZ77 pencere özeti (hash tablosu indeksi).
#[inline]
fn lz_hash3(b0: u8, b1: u8, b2: u8) -> usize {
    let v = (b0 as u32) | ((b1 as u32) << 8) | ((b2 as u32) << 16);
    (v.wrapping_mul(0x9E37_79B1) >> (32 - LZ_HASH_BITS)) as usize
}

/// `pos` konumundaki 3 baytı hash zincirine ekler (`pos < u16::MAX`).
#[inline]
fn lz_insert_hash(
    src: &[u8],
    pos: usize,
    head: &mut [u16; LZ_HASH_LEN],
    prev: &mut [u16; LZ_WINDOW],
) {
    let h = lz_hash3(src[pos], src[pos + 1], src[pos + 2]);
    prev[pos & LZ_WINDOW_MASK] = head[h];
    head[h] = (pos + 1) as u16;
}

/// Hash zincirli LZ77/LZSS sıkıştırma.
///
/// Akış biçimi: her en fazla 8 belirteç (token) için 1 bayrak baytı (LSB ilk).
/// - Bit `0`: 1 baytlık ham veri (literal).
/// - Bit `1`: 2 baytlık küçük-endian `u16` eşleşme:
///   alt 11 bit `distance - 1` (`1..=2048`), üst 5 bit `length - 3` (`3..=34`).
///
/// En fazla `u16::MAX - 1` baytlık girdi desteklenir. Yeterli çıktı alanı yoksa
/// veya girdi sınırı aşılırsa `None` döner. `memcmp`/`memmove` üretmez.
fn lz77_compress(src: &[u8], dst: &mut [u8]) -> Option<usize> {
    let len = src.len();
    if len >= u16::MAX as usize {
        return None;
    }
    let worst_case = len.checked_add((len.saturating_add(7)) / 8)?;
    if dst.len() < worst_case {
        return None;
    }
    if len == 0 {
        return Some(0);
    }

    let mut head = [0u16; LZ_HASH_LEN];
    let mut prev = [0u16; LZ_WINDOW];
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
            prev[pos & LZ_WINDOW_MASK] = cur as u16;
            head[h] = (pos + 1) as u16;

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
                // Hızlı uç-bayt elemesi: mevcut en iyi uzunluğu uzatamayacak adayı atla.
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
            let token = (((best_len - LZ_MIN_MATCH) as u16) << 11) | ((best_dist - 1) as u16);
            let bytes = token.to_le_bytes();
            dst[out_pos] = bytes[0];
            dst[out_pos + 1] = bytes[1];
            out_pos += 2;

            let end = pos + best_len;
            let mut p = pos + 1;
            while p < end && p + LZ_MIN_MATCH <= len {
                lz_insert_hash(src, p, &mut head, &mut prev);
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

/// `lz77_compress` çıktısını `dst` tamponuna açar.
///
/// Örtüşen (RLE benzeri) eşleşmeleri bayt-bayt kopyalar; bozuk veya taşan
/// akışlarda panik üretmeden `None` döner.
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
            let dist = ((token & 0x07FF) as usize) + 1;
            let mlen = ((token >> 11) as usize) + LZ_MIN_MATCH;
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

/// Gerçekçi sıkıştırılabilir telemetri/kayıt benzeri veri tamponu üretir.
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
            let mut k = 0usize;
            while k < tok.len() && pos < buf.len() {
                buf[pos] = tok[k];
                pos += 1;
                k += 1;
            }
        } else if choice < 11 {
            // Küçük sayısal alan + tekrarlı ayraç (kısa/örtüşen eşleşmeler için).
            let val = ((r >> 8).wrapping_add(rec)) & 0xFF;
            let digits = [
                b'0' + ((val / 100) % 10) as u8,
                b'0' + ((val / 10) % 10) as u8,
                b'0' + (val % 10) as u8,
                b',',
            ];
            let mut k = 0usize;
            while k < digits.len() && pos < buf.len() {
                buf[pos] = digits[k];
                pos += 1;
                k += 1;
            }
        } else if choice < 13 {
            // RLE tarzı tekrarlı bayt koşusu.
            let ch = match (r >> 16) & 3 {
                0 => b'0',
                1 => b'-',
                2 => b' ',
                _ => b'=',
            };
            let run = 4 + (((r >> 20) as usize) & 7);
            let mut k = 0usize;
            while k < run && pos < buf.len() {
                buf[pos] = ch;
                pos += 1;
                k += 1;
            }
        } else if choice == 13 {
            // Yarı-rastgele hex alanı.
            let mut v = next_u32(&mut state);
            let mut k = 0usize;
            while k < 6 && pos < buf.len() {
                buf[pos] = HEX[(v & 0x0F) as usize];
                v >>= 4;
                pos += 1;
                k += 1;
            }
        } else {
            // Literal çeşitliliği için ham gürültü baytları.
            let mut v = next_u32(&mut state);
            let count = 2 + (((r >> 24) as usize) & 3);
            let mut k = 0usize;
            while k < count && pos < buf.len() {
                buf[pos] = (v & 0xFF) as u8;
                v >>= 8;
                pos += 1;
                k += 1;
            }
        }

        rec = rec.wrapping_add(1);
    }
}

/// `kind == 3`: `8192 B` yapısal veride `2` tur LZ77/LZSS sıkıştırma, açma ve doğrulama.
#[inline(never)]
fn run_lz77_compress(seed: u32) -> u32 {
    let mut src = [0u8; LZ_INPUT_LEN];
    let mut compressed = [0u8; LZ_OUTPUT_CAP];
    let mut decompressed = [0u8; LZ_INPUT_LEN];

    fill_structured_payload(&mut src, seed);
    black_box(&mut src);

    let mut hash = seed ^ 0x3C6E_F372;
    let mut state = seed ^ 0xBB67_AE85;

    for round in 0..LZ_ROUNDS {
        let comp_len = match lz77_compress(&src, &mut compressed) {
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
            i += 4;
        }
        while i < comp_len {
            hash = mix_u32(hash, compressed[i] as u32);
            i += 1;
        }

        let dec_len = match lz77_decompress(&compressed[..comp_len], &mut decompressed) {
            Some(n) => n,
            None => return black_box(hash ^ 0xDEAD_0004),
        };
        black_box(&mut decompressed);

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

        // Sonraki turu önceki tur çıktısına bağımlı kıl; ölü kod ve tekrar hesap önlenir.
        if round + 1 < LZ_ROUNDS {
            let mut k = 0usize;
            while k < LZ_INPUT_LEN {
                let delta = (next_u32(&mut state) ^ hash) as u8;
                src[k] = decompressed[k].wrapping_add(delta & 0x07);
                k += 17;
            }
            black_box(&mut src);
        }
    }

    black_box(hash)
}

/// `libm::sqrt` kullanmadan pozitif, sonlu `f32` için deterministik `1 / sqrt(x)`.
///
/// İki Newton-Raphson iterasyonu ile ~20+ bit doğruluk sağlar; `unsafe` içermez.
#[inline]
fn fast_inv_sqrt(x: f32) -> f32 {
    let half = 0.5 * x;
    let i = 0x5F37_5A86u32.wrapping_sub(x.to_bits() >> 1);
    let mut y = f32::from_bits(i);
    y *= 1.5 - half * y * y;
    y *= 1.5 - half * y * y;
    y
}

/// `-0.0` değerini `+0.0` bitlerine normalleştirip karmaya ekler.
#[inline]
fn mix_f32(hash: u32, val: f32) -> u32 {
    if !val.is_finite() {
        return mix_u32(hash, 0xDEAD_0006);
    }
    let bits = val.to_bits();
    let normalized = if bits == 0x8000_0000 { 0 } else { bits };
    mix_u32(hash, normalized)
}

/// 3B N-body çekim + kısa menzilli yumuşak küre itmesi için ivmeleri hesaplar.
///
/// Newton'un 3. yasası simetrisiyle her `(i, j)` çifti yalnızca bir kez işlenir.
fn compute_accelerations(
    px: &[f32; PHYS_BODIES],
    py: &[f32; PHYS_BODIES],
    pz: &[f32; PHYS_BODIES],
    mass: &[f32; PHYS_BODIES],
    ax: &mut [f32; PHYS_BODIES],
    ay: &mut [f32; PHYS_BODIES],
    az: &mut [f32; PHYS_BODIES],
) {
    for i in 0..PHYS_BODIES {
        ax[i] = 0.0;
        ay[i] = 0.0;
        az[i] = 0.0;
    }

    for i in 0..PHYS_BODIES {
        let pxi = px[i];
        let pyi = py[i];
        let pzi = pz[i];
        let mi = mass[i];
        let mut axi = ax[i];
        let mut ayi = ay[i];
        let mut azi = az[i];

        for j in (i + 1)..PHYS_BODIES {
            let dx = px[j] - pxi;
            let dy = py[j] - pyi;
            let dz = pz[j] - pzi;
            let r2 = dx * dx + dy * dy + dz * dz;
            let inv_r = fast_inv_sqrt(r2 + PHYS_SOFTENING_SQ);
            let inv_r3 = inv_r * inv_r * inv_r;

            let mut scalar = PHYS_G * inv_r3;
            if r2 < PHYS_CONTACT_DIST_SQ {
                let r = r2 * inv_r;
                let overlap = PHYS_CONTACT_DIST - r;
                if overlap > 0.0 {
                    scalar -= PHYS_REPULSION_K * overlap * inv_r;
                }
            }

            let mj = mass[j];
            let s_i = scalar * mj;
            axi += s_i * dx;
            ayi += s_i * dy;
            azi += s_i * dz;

            let s_j = scalar * mi;
            ax[j] -= s_j * dx;
            ay[j] -= s_j * dy;
            az[j] -= s_j * dz;
        }

        ax[i] = axi;
        ay[i] = ayi;
        az[i] = azi;
    }
}

/// Tek eksenli sönümlü elastik kutu duvarı yansıması.
#[inline]
fn reflect_axis(pos: &mut f32, vel: &mut f32) {
    if *pos > PHYS_BOX_HALF {
        let reflected = 2.0 * PHYS_BOX_HALF - *pos;
        *pos = if reflected < -PHYS_BOX_HALF {
            PHYS_BOX_HALF
        } else {
            reflected
        };
        *vel = -*vel * PHYS_WALL_RESTITUTION;
    } else if *pos < -PHYS_BOX_HALF {
        let reflected = -2.0 * PHYS_BOX_HALF - *pos;
        *pos = if reflected > PHYS_BOX_HALF {
            -PHYS_BOX_HALF
        } else {
            reflected
        };
        *vel = -*vel * PHYS_WALL_RESTITUTION;
    }
}

/// `kind == 4`: `96` cisimli 3B N-body çekim ve çarpışma simülasyonu (`10` Verlet adımı).
#[inline(never)]
fn run_physics_sim(seed: u32) -> u32 {
    let mut px = [0.0f32; PHYS_BODIES];
    let mut py = [0.0f32; PHYS_BODIES];
    let mut pz = [0.0f32; PHYS_BODIES];
    let mut vx = [0.0f32; PHYS_BODIES];
    let mut vy = [0.0f32; PHYS_BODIES];
    let mut vz = [0.0f32; PHYS_BODIES];
    let mut ax = [0.0f32; PHYS_BODIES];
    let mut ay = [0.0f32; PHYS_BODIES];
    let mut az = [0.0f32; PHYS_BODIES];
    let mut mass = [0.0f32; PHYS_BODIES];

    let mut state = seed ^ 0xA54F_F53A;
    for i in 0..PHYS_BODIES {
        px[i] = u32_to_signed_half(next_u32(&mut state)) * (PHYS_BOX_HALF * 1.5);
        py[i] = u32_to_signed_half(next_u32(&mut state)) * (PHYS_BOX_HALF * 1.5);
        pz[i] = u32_to_signed_half(next_u32(&mut state)) * (PHYS_BOX_HALF * 1.5);
        vx[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
        vy[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
        vz[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
        mass[i] = 0.5 + (((next_u32(&mut state) & 0xFFFF) as f32) * (1.5 / 65536.0));
    }

    black_box(&mut px);
    black_box(&mut py);
    black_box(&mut pz);
    black_box(&mut vx);
    black_box(&mut vy);
    black_box(&mut vz);
    black_box(&mut mass);

    compute_accelerations(&px, &py, &pz, &mass, &mut ax, &mut ay, &mut az);

    let half_dt = 0.5 * PHYS_DT;
    for _ in 0..PHYS_STEPS {
        for i in 0..PHYS_BODIES {
            vx[i] += ax[i] * half_dt;
            vy[i] += ay[i] * half_dt;
            vz[i] += az[i] * half_dt;

            px[i] += vx[i] * PHYS_DT;
            py[i] += vy[i] * PHYS_DT;
            pz[i] += vz[i] * PHYS_DT;

            reflect_axis(&mut px[i], &mut vx[i]);
            reflect_axis(&mut py[i], &mut vy[i]);
            reflect_axis(&mut pz[i], &mut vz[i]);
        }

        compute_accelerations(&px, &py, &pz, &mass, &mut ax, &mut ay, &mut az);

        for i in 0..PHYS_BODIES {
            vx[i] += ax[i] * half_dt;
            vy[i] += ay[i] * half_dt;
            vz[i] += az[i] * half_dt;

            let speed_sq = vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i];
            if speed_sq > PHYS_MAX_SPEED_SQ {
                let scale = PHYS_MAX_SPEED * fast_inv_sqrt(speed_sq);
                vx[i] *= scale;
                vy[i] *= scale;
                vz[i] *= scale;
            }
        }

        black_box(&mut px);
        black_box(&mut vx);
    }

    let mut hash = seed ^ 0x9B05_688C;
    let mut kinetic = 0.0f32;
    for i in 0..PHYS_BODIES {
        hash = mix_f32(hash, px[i]);
        hash = mix_f32(hash, py[i]);
        hash = mix_f32(hash, pz[i]);
        hash = mix_f32(hash, vx[i]);
        hash = mix_f32(hash, vy[i]);
        hash = mix_f32(hash, vz[i]);
        kinetic += 0.5 * mass[i] * (vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i]);
    }
    hash = mix_f32(hash, kinetic);

    black_box(hash)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deterministic_results_for_all_kinds() {
        let seeds = [0u32, 1, 42, 0xDEAD_BEEF, u32::MAX];
        for kind in 0..=4 {
            for &seed in &seeds {
                let first = run(kind, seed);
                let second = run(kind, seed);
                assert_eq!(first, second, "kind={kind}, seed={seed}");
            }
        }
    }

    #[test]
    fn seed_changes_output_for_all_kinds() {
        for kind in 0..=4 {
            let a = run(kind, 0);
            let b = run(kind, 1);
            let c = run(kind, 0x1234_5678);
            assert_ne!(a, b, "kind={kind} seed 0 vs 1");
            assert_ne!(b, c, "kind={kind} seed 1 vs 0x1234_5678");
            assert_ne!(a, c, "kind={kind} seed 0 vs 0x1234_5678");
        }
    }

    #[test]
    fn distinct_kinds_produce_different_outputs() {
        let seed = 0xCAFE_BABEu32;
        let results = [
            run(0, seed),
            run(1, seed),
            run(2, seed),
            run(3, seed),
            run(4, seed),
        ];
        for i in 0..results.len() {
            for j in (i + 1)..results.len() {
                assert_ne!(results[i], results[j], "kind {i} vs {j}");
            }
        }
    }

    #[test]
    fn unknown_kind_returns_zero_without_panic() {
        assert_eq!(run(-1, 123), 0);
        assert_eq!(run(5, 123), 0);
        assert_eq!(run(i32::MIN, 0), 0);
        assert_eq!(run(i32::MAX, u32::MAX), 0);
    }

    #[test]
    fn shell_sort_handles_edge_and_prng_inputs() {
        let mut empty: [u32; 0] = [];
        shell_sort(&mut empty);

        let mut single = [7u32];
        shell_sort(&mut single);
        assert_eq!(single, [7]);

        let mut reverse = [9u32, 7, 5, 5, 3, 2, 1, 0];
        shell_sort(&mut reverse);
        assert_eq!(reverse, [0, 1, 2, 3, 5, 5, 7, 9]);

        let mut all_same = [42u32; 32];
        shell_sort(&mut all_same);
        for &val in &all_same {
            assert_eq!(val, 42);
        }

        let mut prng = [0u32; 256];
        let mut state = 0xABCD_1234u32;
        for slot in &mut prng {
            *slot = next_u32(&mut state);
        }
        shell_sort(&mut prng);
        for window in prng.windows(2) {
            assert!(window[0] <= window[1]);
        }
    }

    #[test]
    fn gray_filters_match_expected_kernel_behavior() {
        // Sabit görüntüde Gaussian aynı değeri, Sobel ise 0 döndürmelidir.
        let flat = [120u8; 9];
        assert_eq!(gaussian_3x3_pixel(&flat, 3, 1, 1), 120);
        assert_eq!(sobel_l1_pixel(&flat, 3, 1, 1), 0);

        // Dikey keskin kenar: sol sütun 0, orta 0, sağ sütun 100.
        let edge = [0u8, 0, 100, 0, 0, 100, 0, 0, 100];
        // Gaussian: (100 + 200 + 100) >> 4 = 400 >> 4 = 25.
        assert_eq!(gaussian_3x3_pixel(&edge, 3, 1, 1), 25);
        // Sobel L1: gx = 100 + 200 + 100 = 400, gy = 0 => 255'e doyurulur.
        assert_eq!(sobel_l1_pixel(&edge, 3, 1, 1), 255);
    }

    #[test]
    fn prng_handles_zero_and_max_seeds() {
        let mut s0 = 0u32;
        let a = next_u32(&mut s0);
        let b = next_u32(&mut s0);
        assert_ne!(a, b);

        let mut sm = u32::MAX;
        let c = next_u32(&mut sm);
        let d = next_u32(&mut sm);
        assert_ne!(c, d);
    }

    #[test]
    fn lz77_round_trips_edge_and_random_inputs() {
        let mut comp = [0u8; LZ_OUTPUT_CAP];
        let mut dec = [0u8; LZ_INPUT_LEN];

        // Boş girdi.
        assert_eq!(lz77_compress(&[], &mut comp), Some(0));
        assert_eq!(lz77_decompress(&[], &mut dec), Some(0));

        // Tek bayt ve tam 8'li grup sınırları.
        let sample = [1u8, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16];
        for &n in &[1usize, 7, 8, 9, 16] {
            let clen = lz77_compress(&sample[..n], &mut comp).unwrap();
            let dlen = lz77_decompress(&comp[..clen], &mut dec).unwrap();
            assert_eq!(dlen, n);
            assert_eq!(&dec[..n], &sample[..n]);
        }

        // Örtüşen (RLE benzeri) tekrarlar güçlü biçimde sıkışmalı.
        let rle = [b'A'; 512];
        let clen = lz77_compress(&rle, &mut comp).unwrap();
        assert!(clen < 64, "expected tight RLE compression, got {clen}");
        let dlen = lz77_decompress(&comp[..clen], &mut dec).unwrap();
        assert_eq!(dlen, rle.len());
        assert_eq!(&dec[..rle.len()], &rle[..]);

        // Yüksek entropili sözde rastgele veri en kötü durum tamponuna sığmalı.
        let mut noise = [0u8; 4096];
        let mut state = 0x1357_9BDFu32;
        for slot in &mut noise {
            *slot = (next_u32(&mut state) & 0xFF) as u8;
        }
        let clen = lz77_compress(&noise, &mut comp).unwrap();
        assert!(clen <= noise.len() + (noise.len() + 7) / 8);
        let dlen = lz77_decompress(&comp[..clen], &mut dec).unwrap();
        assert_eq!(dlen, noise.len());
        assert_eq!(&dec[..noise.len()], &noise[..]);
    }

    #[test]
    fn lz77_compresses_structured_payload_with_real_savings() {
        let mut src = [0u8; LZ_INPUT_LEN];
        let mut comp = [0u8; LZ_OUTPUT_CAP];
        let mut dec = [0u8; LZ_INPUT_LEN];

        fill_structured_payload(&mut src, 0x2026_0042);
        let clen = lz77_compress(&src, &mut comp).unwrap();
        assert!(
            clen < (LZ_INPUT_LEN * 3) / 4,
            "expected meaningful compression, got {clen} / {LZ_INPUT_LEN}"
        );
        let dlen = lz77_decompress(&comp[..clen], &mut dec).unwrap();
        assert_eq!(dlen, LZ_INPUT_LEN);
        assert_eq!(&dec[..], &src[..]);
    }

    #[test]
    fn lz77_decompress_rejects_malformed_streams() {
        let mut dec = [0u8; 32];
        // Yalnızca bayrak baytı, belirteç yok.
        assert_eq!(lz77_decompress(&[0x00], &mut dec), None);
        // Kesik eşleşme belirteci (1 bayt eksik).
        assert_eq!(lz77_decompress(&[0x01, 0x00], &mut dec), None);
        // Geçersiz uzaklık (out_pos == 0 iken dist >= 1).
        assert_eq!(lz77_decompress(&[0x01, 0x00, 0x00], &mut dec), None);
        // Çıktı tamponu taşması.
        let mut tiny = [0u8; 2];
        assert_eq!(lz77_decompress(&[0x00, b'a', b'b', b'c'], &mut tiny), None);
    }

    #[test]
    fn fast_inv_sqrt_is_accurate_on_positive_range() {
        let inputs = [0.04f32, 0.25, 1.0, 2.0, 10.0, 64.0, 1000.0];
        for &x in &inputs {
            let approx = fast_inv_sqrt(x);
            let exact = 1.0 / x.sqrt();
            let rel_err = ((approx - exact) / exact).abs();
            assert!(
                rel_err < 1.0e-5,
                "x={x}, approx={approx}, exact={exact}, rel_err={rel_err}"
            );
        }
    }

    #[test]
    fn physics_simulation_is_bounded_and_symmetric() {
        let mut px = [0.0f32; PHYS_BODIES];
        let mut py = [0.0f32; PHYS_BODIES];
        let mut pz = [0.0f32; PHYS_BODIES];
        let mut vx = [0.0f32; PHYS_BODIES];
        let mut vy = [0.0f32; PHYS_BODIES];
        let mut vz = [0.0f32; PHYS_BODIES];
        let mut ax = [0.0f32; PHYS_BODIES];
        let mut ay = [0.0f32; PHYS_BODIES];
        let mut az = [0.0f32; PHYS_BODIES];
        let mut mass = [0.0f32; PHYS_BODIES];

        // Eşit kütleli simetrik iki cismin ivmeleri eşit ve zıt yönlü olmalıdır.
        px[0] = -1.0;
        px[1] = 1.0;
        mass[0] = 2.0;
        mass[1] = 2.0;
        compute_accelerations(&px, &py, &pz, &mass, &mut ax, &mut ay, &mut az);
        assert!(ax[0] > 0.0);
        assert!((ax[0] + ax[1]).abs() < 1.0e-6);
        assert!((ay[0] + ay[1]).abs() < 1.0e-6);
        assert!((az[0] + az[1]).abs() < 1.0e-6);

        // Duvar yansıması konumu kutu sınırında tutmalıdır.
        let mut p = PHYS_BOX_HALF + 0.5;
        let mut v = 3.0f32;
        reflect_axis(&mut p, &mut v);
        assert!(p <= PHYS_BOX_HALF && p >= -PHYS_BOX_HALF);
        assert!(v < 0.0);

        let mut p_neg = -PHYS_BOX_HALF - 100.0;
        let mut v_neg = -3.0f32;
        reflect_axis(&mut p_neg, &mut v_neg);
        assert_eq!(p_neg, -PHYS_BOX_HALF);
        assert!(v_neg > 0.0);

        // Tam simülasyon sonlu ve hız sınırı içinde kalmalıdır.
        let mut state = 0x55AA_1234u32;
        for i in 0..PHYS_BODIES {
            px[i] = u32_to_signed_half(next_u32(&mut state)) * (PHYS_BOX_HALF * 1.5);
            py[i] = u32_to_signed_half(next_u32(&mut state)) * (PHYS_BOX_HALF * 1.5);
            pz[i] = u32_to_signed_half(next_u32(&mut state)) * (PHYS_BOX_HALF * 1.5);
            vx[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
            vy[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
            vz[i] = u32_to_signed_half(next_u32(&mut state)) * 2.0;
            mass[i] = 0.5 + (((next_u32(&mut state) & 0xFFFF) as f32) * (1.5 / 65536.0));
        }
        compute_accelerations(&px, &py, &pz, &mass, &mut ax, &mut ay, &mut az);
        for _ in 0..PHYS_STEPS {
            for i in 0..PHYS_BODIES {
                vx[i] += ax[i] * (0.5 * PHYS_DT);
                vy[i] += ay[i] * (0.5 * PHYS_DT);
                vz[i] += az[i] * (0.5 * PHYS_DT);
                px[i] += vx[i] * PHYS_DT;
                py[i] += vy[i] * PHYS_DT;
                pz[i] += vz[i] * PHYS_DT;
                reflect_axis(&mut px[i], &mut vx[i]);
                reflect_axis(&mut py[i], &mut vy[i]);
                reflect_axis(&mut pz[i], &mut vz[i]);
            }
            compute_accelerations(&px, &py, &pz, &mass, &mut ax, &mut ay, &mut az);
            for i in 0..PHYS_BODIES {
                vx[i] += ax[i] * (0.5 * PHYS_DT);
                vy[i] += ay[i] * (0.5 * PHYS_DT);
                vz[i] += az[i] * (0.5 * PHYS_DT);
                let speed_sq = vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i];
                if speed_sq > PHYS_MAX_SPEED_SQ {
                    let scale = PHYS_MAX_SPEED * fast_inv_sqrt(speed_sq);
                    vx[i] *= scale;
                    vy[i] *= scale;
                    vz[i] *= scale;
                }
            }
        }
        for i in 0..PHYS_BODIES {
            assert!(px[i].is_finite() && px[i].abs() <= PHYS_BOX_HALF);
            assert!(py[i].is_finite() && py[i].abs() <= PHYS_BOX_HALF);
            assert!(pz[i].is_finite() && pz[i].abs() <= PHYS_BOX_HALF);
            assert!(vx[i].is_finite() && vy[i].is_finite() && vz[i].is_finite());
        }
    }
}

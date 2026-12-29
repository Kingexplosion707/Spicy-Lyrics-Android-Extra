//! A picture of the screen, read straight from the memory it was taken into and made small on the
//! way. Android's own way to those pixels copies all of them through the thread that draws the
//! app's windows, which holds up whatever is moving just then.

/// A picture as it lies in memory: 8 bits each of red, green, blue and alpha to a pixel, and
/// `stride` pixels from the start of one row to the next.
pub struct Screen<'a> {
    pub pixels: &'a [u32],
    pub width: usize,
    pub height: usize,
    pub stride: usize,
}

/// A point between two neighbouring pixels, `second` parts in 256 of the way to the later one.
#[derive(Clone, Copy, Debug, PartialEq)]
struct Tap {
    first: usize,
    next: usize,
    second: u64,
}

/// Two points for each of the `to` small pixels, all spread evenly over the `from` large ones:
/// where Android's filter looks when it halves a picture on the way to its last size.
fn taps(from: usize, to: usize) -> Vec<Tap> {
    (0..2 * to)
        .map(|k| {
            let at = ((2 * k + 1) * from * 256 / (4 * to)).saturating_sub(128).min((from - 1) * 256);
            let first = at / 256;
            Tap { first, next: (first + 1).min(from - 1), second: (at % 256) as u64 }
        })
        .collect()
}

/// The four channels, two to a number, each with 32 bits to add up in.
#[inline(always)]
fn spread(px: u32) -> [u64; 2] {
    let px = px as u64;
    [(px & 0xFF) | (px & 0xFF_0000) << 16, (px >> 8 & 0xFF) | (px & 0xFF00_0000) << 8]
}

/// Makes `screen` `width` by `height` pixels in `out`: each the even mix of four points on the
/// large picture, itself mixed from the pixels around it. False when the sizes don't fit.
pub fn shrink(screen: &Screen, out: &mut [u32], width: usize, height: usize) -> bool {
    let (w, h) = (screen.width, screen.height);
    if w == 0 || h == 0 || width == 0 || height == 0 || screen.stride < w {
        return false;
    }
    // The last row may end with its last pixel.
    let needed = (h - 1).checked_mul(screen.stride).and_then(|n| n.checked_add(w));
    if !needed.is_some_and(|n| screen.pixels.len() >= n) || !width.checked_mul(height).is_some_and(|n| out.len() >= n) {
        return false;
    }
    let row = |y: usize| &screen.pixels[y * screen.stride..y * screen.stride + w];
    let across = taps(w, width);
    let down = taps(h, height);
    for (line, down) in out.chunks_exact_mut(width).zip(down.chunks_exact(2)) {
        let rows = [
            (row(down[0].first), 256 - down[0].second),
            (row(down[0].next), down[0].second),
            (row(down[1].first), 256 - down[1].second),
            (row(down[1].next), down[1].second),
        ];
        for (small, across) in line.iter_mut().zip(across.chunks_exact(2)) {
            // Every pixel counts for 2^18 parts in all; half of one rounds to the nearest.
            let mut sums = [1u64 << 17 | 1 << 49; 2];
            for tap in across {
                for (row, part) in rows {
                    let (a, b) = (spread(row[tap.first]), spread(row[tap.next]));
                    for i in 0..2 {
                        sums[i] += (a[i] * (256 - tap.second) + b[i] * tap.second) * part;
                    }
                }
            }
            let [rb, ga] = sums.map(|s| s >> 18 & 0xFF_0000_00FF);
            *small = (rb | rb >> 16 | (ga | ga >> 16) << 8) as u32;
        }
    }
    true
}

/// Reading an `android.hardware.HardwareBuffer`. Its functions came with Android 8, later than the
/// oldest phone this library runs on, so they're looked up by name when they're first wanted.
#[cfg(target_os = "android")]
pub mod buffer {
    use super::{shrink, Screen};
    use jni_sys::{jobject, JNIEnv};
    use std::ffi::{c_char, c_int, c_void, CStr};
    use std::sync::OnceLock;
    use std::{mem, ptr, slice};

    /// `AHardwareBuffer_Desc`.
    #[repr(C)]
    #[derive(Default)]
    struct Desc {
        width: u32,
        height: u32,
        layers: u32,
        format: u32,
        usage: u64,
        stride: u32,
        rfu0: u32,
        rfu1: u64,
    }

    /// 8 bits a channel, with alpha and with nothing in its place.
    const RGBA: u32 = 1;
    const RGBX: u32 = 2;
    /// The part of a buffer's usage that says whether the processor may read it.
    const CPU_READ: u64 = 0xF;
    const READ_RARELY: u64 = 2;
    const READ_OFTEN: u64 = 3;

    struct Functions {
        of: unsafe extern "C" fn(*mut JNIEnv, jobject) -> *mut c_void,
        describe: unsafe extern "C" fn(*const c_void, *mut Desc),
        lock: unsafe extern "C" fn(*mut c_void, u64, i32, *const c_void, *mut *mut c_void) -> c_int,
        unlock: unsafe extern "C" fn(*mut c_void, *mut i32) -> c_int,
    }

    #[link(name = "dl")]
    extern "C" {
        fn dlopen(name: *const c_char, flags: c_int) -> *mut c_void;
        fn dlsym(library: *mut c_void, name: *const c_char) -> *mut c_void;
    }

    fn functions() -> Option<&'static Functions> {
        static FOUND: OnceLock<Option<Functions>> = OnceLock::new();
        FOUND.get_or_init(|| unsafe { find() }).as_ref()
    }

    unsafe fn find() -> Option<Functions> {
        const LAZY: c_int = 1;
        let library = dlopen(c"libandroid.so".as_ptr(), LAZY);
        if library.is_null() {
            return None;
        }
        let named = |name: &CStr| {
            let found = dlsym(library, name.as_ptr());
            (!found.is_null()).then_some(found)
        };
        Some(Functions {
            of: mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut JNIEnv, jobject) -> *mut c_void>(named(c"AHardwareBuffer_fromHardwareBuffer")?),
            describe: mem::transmute::<*mut c_void, unsafe extern "C" fn(*const c_void, *mut Desc)>(named(c"AHardwareBuffer_describe")?),
            lock: mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut c_void, u64, i32, *const c_void, *mut *mut c_void) -> c_int>(named(
                c"AHardwareBuffer_lock",
            )?),
            unlock: mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut c_void, *mut i32) -> c_int>(named(c"AHardwareBuffer_unlock")?),
        })
    }

    /// What's in `picture` (a `HardwareBuffer`), `width` by `height`; None where it isn't kept in a
    /// way that can be read here.
    ///
    /// # Safety
    /// `env` is this thread's, and `picture` a `HardwareBuffer` that's open and not being drawn into.
    pub unsafe fn small(env: *mut JNIEnv, picture: jobject, width: usize, height: usize) -> Option<Vec<u32>> {
        let f = functions()?;
        let buffer = (f.of)(env, picture);
        if buffer.is_null() {
            return None;
        }
        let mut desc = Desc::default();
        (f.describe)(buffer, &mut desc);
        let reads = desc.usage & CPU_READ;
        if desc.layers != 1 || desc.height == 0 || !matches!(desc.format, RGBA | RGBX) || !matches!(reads, READ_RARELY | READ_OFTEN) {
            return None;
        }
        let mut out = vec![0u32; width.checked_mul(height)?];
        let mut at = ptr::null_mut();
        if (f.lock)(buffer, reads, -1, ptr::null(), &mut at) != 0 {
            return None;
        }
        let (w, h, stride) = (desc.width as usize, desc.height as usize, desc.stride as usize);
        let done = !at.is_null() && stride >= w && {
            let pixels = slice::from_raw_parts(at as *const u32, (h - 1) * stride + w);
            shrink(&Screen { pixels, width: w, height: h, stride }, &mut out, width, height)
        };
        (f.unlock)(buffer, ptr::null_mut());
        if desc.format == RGBX {
            out.iter_mut().for_each(|px| *px |= 0xFF00_0000);
        }
        done.then_some(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn shrunk(pixels: &[u32], width: usize, height: usize, stride: usize, w: usize, h: usize) -> Vec<u32> {
        let mut out = vec![0; w * h];
        assert!(shrink(&Screen { pixels, width, height, stride }, &mut out, w, h));
        out
    }

    #[test]
    fn an_even_colour_stays_itself() {
        for px in [0u32, 0xFFFF_FFFF, 0xFF12_3456, 0x80FE_01FF] {
            for (w, h) in [(135, 303), (1, 1), (97, 41)] {
                assert!(shrunk(&vec![px; 270 * 606], 270, 606, 270, w, h).iter().all(|&p| p == px), "{px:x} at {w} by {h}");
            }
        }
    }

    #[test]
    fn an_eighth_is_the_mix_of_the_sixteen_pixels_it_looks_at() {
        // 8 by 8 to one pixel: the second, third, sixth and seventh of each row and column.
        let pixels: Vec<u32> = (0..64u32).map(|i| (i * 4) | (255 - i) << 8 | (i % 8 * 30) << 16 | 0xFF00_0000).collect();
        let looks = [1usize, 2, 5, 6];
        let mean = |shift: u32| {
            let sum: u32 = looks.iter().flat_map(|y| looks.iter().map(move |x| y * 8 + x)).map(|i| pixels[i] >> shift & 0xFF).sum();
            (sum + 8) / 16
        };
        assert_eq!(shrunk(&pixels, 8, 8, 8, 1, 1), vec![mean(0) | mean(8) << 8 | mean(16) << 16 | mean(24) << 24]);
    }

    #[test]
    fn what_lies_past_the_end_of_a_row_is_left_alone() {
        let (w, h, stride) = (80usize, 48usize, 96usize);
        let at = |x: usize, y: usize| 0xFF00_0000 | (x * 3) as u32 | (y * 5) as u32 * 256;
        let tight: Vec<u32> = (0..w * h).map(|i| at(i % w, i / w)).collect();
        let padded: Vec<u32> = (0..stride * (h - 1) + w).map(|i| if i % stride < w { at(i % stride, i / stride) } else { 0x7777_7777 }).collect();
        assert_eq!(shrunk(&tight, w, h, w, 10, 6), shrunk(&padded, w, h, stride, 10, 6));
    }

    #[test]
    fn sizes_that_do_not_divide_still_cover_the_whole_picture() {
        // A ramp from edge to edge stays a ramp, with its ends near the picture's own.
        let (w, h) = (1080usize, 2340usize);
        let pixels: Vec<u32> = (0..w * h).map(|i| (i / w * 255 / (h - 1)) as u32).collect();
        let small = shrunk(&pixels, w, h, w, 135, 292);
        let column: Vec<u32> = small.iter().step_by(135).copied().collect();
        assert!(column.windows(2).all(|p| p[0] <= p[1]), "never backwards");
        assert!(column[0] <= 1 && column[291] >= 254, "{} to {}", column[0], column[291]);
        // Larger than the picture works too: a cover smaller than what it's made for.
        assert_eq!(shrunk(&[1, 3], 2, 1, 2, 8, 1).first(), Some(&1));
    }

    #[test]
    fn sizes_that_do_not_fit_are_refused() {
        let pixels = [0u32; 64];
        let mut out = [0u32; 4];
        let mut no = |width, height, stride, w, h| assert!(!shrink(&Screen { pixels: &pixels, width, height, stride }, &mut out, w, h));
        no(8, 9, 8, 2, 2);
        no(8, 8, 7, 2, 2);
        no(8, 8, 9, 2, 2);
        no(8, 8, 8, 3, 2);
        no(0, 8, 8, 2, 2);
        no(8, 8, 8, 0, 2);
        no(8, usize::MAX, 8, 2, 2);
    }
}

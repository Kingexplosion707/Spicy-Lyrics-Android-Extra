//! The box blur the backgrounds use to soften small pictures: the same passes, sums and
//! rounding as `StackBlur` in Kotlin, so the pixels come out identical, only faster.

#[inline(always)]
fn channels(px: u32) -> [u32; 4] {
    [px >> 24, (px >> 16) & 0xFF, (px >> 8) & 0xFF, px & 0xFF]
}

/// `div[sum]` is `sum / window` (at most 255): a lookup instead of four divisions a pixel.
#[inline(always)]
fn pack(sums: &[u32; 4], div: &[u32]) -> u32 {
    (div[sums[0] as usize] << 24) | (div[sums[1] as usize] << 16) | (div[sums[2] as usize] << 8) | div[sums[3] as usize]
}

#[inline(always)]
fn add(sums: &mut [u32; 4], px: u32) {
    let c = channels(px);
    for i in 0..4 {
        sums[i] += c[i];
    }
}

#[inline(always)]
fn sub(sums: &mut [u32; 4], px: u32) {
    let c = channels(px);
    for i in 0..4 {
        sums[i] -= c[i];
    }
}

/// Blurs `pixels` (ARGB, `width` by `height`, row by row) in place: `iterations` passes of a
/// box `2 * radius + 1` wide, across then down, edges repeating. False when the sizes don't fit.
pub fn box_blur(pixels: &mut [u32], width: usize, height: usize, radius: usize, iterations: usize) -> bool {
    if width == 0 || height == 0 || pixels.len() < width * height {
        return false;
    }
    if radius == 0 || iterations == 0 {
        return true;
    }
    let (w, h, r) = (width, height, radius);
    let pixels = &mut pixels[..w * h];
    let window = (2 * r + 1) as u32;
    let div: Vec<u32> = (0..=255 * window).map(|sum| (sum / window).min(255)).collect();
    let mut buffer = vec![0u32; w * h];
    for _ in 0..iterations {
        // Across: pixels into buffer.
        for y in 0..h {
            let row = &pixels[y * w..(y + 1) * w];
            let out = &mut buffer[y * w..(y + 1) * w];
            let mut sums = [0u32; 4];
            for ix in -(r as isize)..=(r as isize) {
                add(&mut sums, row[ix.clamp(0, w as isize - 1) as usize]);
            }
            for x in 0..w {
                out[x] = pack(&sums, &div);
                sub(&mut sums, row[x.saturating_sub(r).min(w - 1)]);
                add(&mut sums, row[(x + r + 1).min(w - 1)]);
            }
        }
        // Down: buffer back into pixels, a whole row at a time (every column's sums side by side),
        // so memory is read in order rather than a column at a time.
        let mut sums = vec![0u32; 4 * w];
        for iy in -(r as isize)..=(r as isize) {
            let row = &buffer[iy.clamp(0, h as isize - 1) as usize * w..][..w];
            for x in 0..w {
                let c = channels(row[x]);
                for i in 0..4 {
                    sums[4 * x + i] += c[i];
                }
            }
        }
        for y in 0..h {
            let out = &mut pixels[y * w..(y + 1) * w];
            let gone = &buffer[y.saturating_sub(r).min(h - 1) * w..][..w];
            let next = &buffer[(y + r + 1).min(h - 1) * w..][..w];
            for x in 0..w {
                let s = &mut sums[4 * x..4 * x + 4];
                out[x] = pack(&[s[0], s[1], s[2], s[3]], &div);
                let (g, n) = (channels(gone[x]), channels(next[x]));
                for i in 0..4 {
                    s[i] = s[i] - g[i] + n[i];
                }
            }
        }
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_flat_picture_stays_flat() {
        let mut px = vec![0xFF336699u32; 12 * 7];
        assert!(box_blur(&mut px, 12, 7, 3, 3));
        assert!(px.iter().all(|&p| p == 0xFF336699));
    }

    #[test]
    fn a_dot_spreads_evenly() {
        let (w, h) = (9, 9);
        let mut px = vec![0u32; w * h];
        px[4 * w + 4] = 0xFF_FF_FF_FF;
        assert!(box_blur(&mut px, w, h, 1, 1));
        // One pass of a 3-wide box each way: the dot becomes a 3 by 3 square of 255/9 each.
        for y in 0..h {
            for x in 0..w {
                let inside = (3..=5).contains(&x) && (3..=5).contains(&y);
                let want = if inside { (255 / 3) / 3 } else { 0 };
                assert_eq!(px[y * w + x] & 0xFF, want, "at {x},{y}");
            }
        }
    }

    #[test]
    fn wrong_sizes_are_refused() {
        let mut px = vec![0u32; 10];
        assert!(!box_blur(&mut px, 4, 4, 1, 1));
        assert!(!box_blur(&mut px, 0, 4, 1, 1));
    }
}

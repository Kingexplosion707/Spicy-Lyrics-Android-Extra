//! The per-frame measurements behind the haptics heard from a song's own audio: the same
//! numbers as `AudioOnsetAnalyzer.features` in Kotlin, computed the same way, only faster.
//!
//! Every `HOP` samples a `FRAME`-sample Hann-windowed slice is transformed; from its spectrum
//! come the frame's loudness and centroid, how the spectrum rose since the frame before (where
//! the new energy sits, how much of it is in the lows, how much in its top few bins), and per
//! band its flux (the rise in log magnitude) and level.

pub const FRAME: usize = 1024;
pub const HOP: usize = 256;
/// Band edges in Hz: lows, low mids, mids, highs.
const BAND_HZ: [f32; 6] = [25.0, 150.0, 600.0, 3_000.0, 5_000.0, 11_000.0];
/// How many arrays [`Features::packed`] holds.
pub const ARRAYS: usize = 14;

/// The frames measured in `samples` samples.
pub fn frame_count(samples: usize) -> usize {
    if samples < FRAME {
        0
    } else {
        (samples - FRAME) / HOP + 1
    }
}

/// Where the samples come from: all at once, or a piece at a time (from the Java heap).
pub trait Samples {
    fn len(&self) -> usize;
    /// Copies `out.len()` samples starting at `from` into `out`; false if it couldn't.
    fn read(&mut self, from: usize, out: &mut [f32]) -> bool;
}

impl Samples for &[f32] {
    fn len(&self) -> usize {
        <[f32]>::len(self)
    }

    fn read(&mut self, from: usize, out: &mut [f32]) -> bool {
        match self.get(from..from + out.len()) {
            Some(src) => {
                out.copy_from_slice(src);
                true
            }
            None => false,
        }
    }
}

/// An in-place radix-2 FFT of a fixed power-of-two size, the same steps as the Kotlin one.
struct Fft {
    n: usize,
    levels: u32,
    cos_t: Vec<f32>,
    sin_t: Vec<f32>,
}

impl Fft {
    fn new(n: usize) -> Fft {
        let cos_t = (0..n / 2).map(|i| (2.0 * std::f64::consts::PI * i as f64 / n as f64).cos() as f32).collect();
        let sin_t = (0..n / 2).map(|i| (2.0 * std::f64::consts::PI * i as f64 / n as f64).sin() as f32).collect();
        Fft { n, levels: n.trailing_zeros(), cos_t, sin_t }
    }

    fn transform(&self, re: &mut [f32], im: &mut [f32]) {
        let n = self.n;
        let (re, im) = (&mut re[..n], &mut im[..n]);
        for i in 0..n {
            let j = (i as u32).reverse_bits() as usize >> (32 - self.levels);
            if j > i {
                re.swap(i, j);
                im.swap(i, j);
            }
        }
        let mut size = 2;
        while size <= n {
            let half = size / 2;
            let step = n / size;
            let mut i = 0;
            while i < n {
                let mut k = 0;
                for j in i..i + half {
                    let l = j + half;
                    let (c, s) = (self.cos_t[k], self.sin_t[k]);
                    let tr = re[l] * c + im[l] * s;
                    let ti = -re[l] * s + im[l] * c;
                    re[l] = re[j] - tr;
                    im[l] = im[j] - ti;
                    re[j] += tr;
                    im[j] += ti;
                    k += step;
                }
                i += size;
            }
            size *= 2;
        }
    }
}

/// The spectrum of `FRAME` real samples from a complex FFT half the size: the samples packed
/// two to a point (even ones real, odd ones imaginary), transformed, then unpacked into the
/// first `FRAME / 2` bins. The same bins a full complex FFT gives, for half the work.
pub(crate) struct RealFft {
    half: Fft,
    wr: Vec<f32>,
    wi: Vec<f32>,
    zr: Vec<f32>,
    zi: Vec<f32>,
}

impl RealFft {
    pub(crate) fn new(n: usize) -> RealFft {
        let m = n / 2;
        let wr = (0..m).map(|k| (2.0 * std::f64::consts::PI * k as f64 / n as f64).cos() as f32).collect();
        let wi = (0..m).map(|k| (2.0 * std::f64::consts::PI * k as f64 / n as f64).sin() as f32).collect();
        RealFft { half: Fft::new(m), wr, wi, zr: vec![0.0; m], zi: vec![0.0; m] }
    }

    /// Bins `0..x.len() / 2` of `x`'s spectrum into `re` and `im`.
    pub(crate) fn transform(&mut self, x: &[f32], re: &mut [f32], im: &mut [f32]) {
        let m = self.zr.len();
        for i in 0..m {
            self.zr[i] = x[2 * i];
            self.zi[i] = x[2 * i + 1];
        }
        self.half.transform(&mut self.zr, &mut self.zi);
        let (zr, zi) = (&self.zr, &self.zi);
        for k in 0..m {
            let j = if k == 0 { 0 } else { m - k };
            // The even samples' spectrum, and the odd ones', from the packed one.
            let (er, ei) = (0.5 * (zr[k] + zr[j]), 0.5 * (zi[k] - zi[j]));
            let (or, oi) = (0.5 * (zi[k] + zi[j]), -0.5 * (zr[k] - zr[j]));
            let (c, s) = (self.wr[k], self.wi[k]);
            re[k] = er + c * or + s * oi;
            im[k] = ei + c * oi - s * or;
        }
    }
}

/// The sum of the `k` largest of `a`'s values (which it reorders).
fn sum_of_largest(a: &mut [f32], k: usize) -> f64 {
    let n = a.len();
    if n == 0 {
        return 0.0;
    }
    let want = n.saturating_sub(k).min(n - 1);
    a.select_nth_unstable_by(want, |x, y| x.total_cmp(y));
    a[want..].iter().map(|&x| x as f64).sum()
}

/// What `features` measured: `ARRAYS` runs of `frames` values each (loudness, centroid,
/// rise centroid, rise low share, rise tonal share, rise energy, four bands' flux, four bands'
/// level), the layout `AudioOnsetAnalyzer.Features.unpack` reads.
pub struct Features {
    pub frames: usize,
    pub packed: Vec<f32>,
}

/// The measurements of `pcm` (mono, -1..1) at `sample_rate`; None if the samples couldn't be read.
pub fn features(pcm: &mut dyn Samples, sample_rate: u32) -> Option<Features> {
    let frames = frame_count(pcm.len());
    let mut packed = vec![0f32; ARRAYS * frames];
    if frames == 0 {
        return Some(Features { frames, packed });
    }
    let window: Vec<f32> =
        (0..FRAME).map(|i| (0.5 - 0.5 * (2.0 * std::f64::consts::PI * i as f64 / (FRAME - 1) as f64).cos()) as f32).collect();
    let bin_hz = sample_rate as f32 / FRAME as f32;
    let band_bins: Vec<usize> =
        BAND_HZ.iter().map(|hz| ((hz / bin_hz) as i64).clamp(1, (FRAME / 2) as i64) as usize).collect();
    let bands = [(band_bins[0], band_bins[1]), (band_bins[1], band_bins[2]), (band_bins[2], band_bins[3]), (band_bins[4], band_bins[5])];

    // The samples, a block at a time: frames overlap, so each block keeps a frame's worth of the last.
    const BLOCK: usize = 1 << 16;
    let mut block = vec![0f32; BLOCK + FRAME];
    let mut block_start = 0usize;
    let mut block_len = 0usize;

    let mut fft = RealFft::new(FRAME);
    let mut windowed = vec![0f32; FRAME];
    let mut re = vec![0f32; FRAME / 2];
    let mut im = vec![0f32; FRAME / 2];
    let mut rises = vec![0f32; FRAME / 2];
    let mut last = vec![0f32; FRAME / 2];
    let mut now = vec![0f32; FRAME / 2];
    let mut last_mag = vec![0f32; FRAME / 2];
    let mut now_mag = vec![0f32; FRAME / 2];

    let (loudness, rest) = packed.split_at_mut(frames);
    let (centroid, rest) = rest.split_at_mut(frames);
    let (rise_centroid, rest) = rest.split_at_mut(frames);
    let (rise_low_share, rest) = rest.split_at_mut(frames);
    let (rise_tonal, rest) = rest.split_at_mut(frames);
    let (rise_energy, rest) = rest.split_at_mut(frames);
    let (flux, band_db) = rest.split_at_mut(4 * frames);

    for f in 0..frames {
        let start = f * HOP;
        if start + FRAME > block_start + block_len {
            // The next block: from this frame's start, as much as there is up to the block's size.
            let len = (pcm.len() - start).min(BLOCK + FRAME);
            if !pcm.read(start, &mut block[..len]) {
                return None;
            }
            block_start = start;
            block_len = len;
        }
        let slice = &block[start - block_start..start - block_start + FRAME];
        let mut energy = 0f64;
        for i in 0..FRAME {
            let x = slice[i];
            energy += (x * x) as f64;
            windowed[i] = x * window[i];
        }
        loudness[f] = (10.0 * (energy / FRAME as f64 + 1e-10).log10()) as f32;
        fft.transform(&windowed, &mut re, &mut im);
        let mut weighted = 0f64;
        let mut total = 0f64;
        for k in 0..FRAME / 2 {
            let power = re[k] * re[k] + im[k] * im[k];
            let mag = power.sqrt();
            now_mag[k] = mag;
            now[k] = (1.0 + 100.0 * mag).ln();
            weighted += (k as f32 * power) as f64;
            total += power as f64;
        }
        centroid[f] = if total > 0.0 { (weighted / total * bin_hz as f64) as f32 } else { 0.0 };
        if f > 0 {
            let mut rise_total = 0f64;
            let mut rise_weighted = 0f64;
            let mut rise_low = 0f64;
            let mut upper = 0usize;
            for k in 1..FRAME / 2 {
                let r = (now_mag[k] - last_mag[k]).max(0.0);
                let p = (r * r) as f64;
                rise_total += p;
                rise_weighted += k as f64 * p;
                if k < band_bins[1] {
                    rise_low += p;
                } else {
                    rises[upper] = p as f32;
                    upper += 1;
                }
            }
            rise_energy[f] = rise_total as f32;
            if rise_total > 0.0 {
                rise_centroid[f] = (rise_weighted / rise_total * bin_hz as f64) as f32;
                rise_low_share[f] = (rise_low / rise_total) as f32;
                let upper_sum: f64 = rises[..upper].iter().map(|&x| x as f64).sum();
                let top_sum = sum_of_largest(&mut rises[..upper], (upper / 20).max(1));
                rise_tonal[f] = if upper_sum > 0.0 { (top_sum / upper_sum) as f32 } else { 0.0 };
            }
        }
        for (b, &(lo, hi)) in bands.iter().enumerate() {
            let mut power = 0f64;
            for k in lo..hi {
                power += (re[k] * re[k] + im[k] * im[k]) as f64;
            }
            band_db[b * frames + f] = (10.0 * (power + 1e-12).log10()) as f32;
        }
        if f > 0 {
            for (b, &(lo, hi)) in bands.iter().enumerate() {
                let mut rise = 0f32;
                for k in lo..hi {
                    rise += (now[k] - last[k]).max(0.0);
                }
                // The mean over the band's bins (never empty at the rates decoded; one at least).
                flux[b * frames + f] = rise / (hi - lo).max(1) as f32;
            }
        }
        std::mem::swap(&mut last, &mut now);
        std::mem::swap(&mut last_mag, &mut now_mag);
    }
    Some(Features { frames, packed })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_fft_finds_a_tone_in_its_bin() {
        let fft = Fft::new(FRAME);
        let mut re: Vec<f32> = (0..FRAME).map(|i| (2.0 * std::f32::consts::PI * 64.0 * i as f32 / FRAME as f32).cos()).collect();
        let mut im = vec![0f32; FRAME];
        fft.transform(&mut re, &mut im);
        let peak = (0..FRAME / 2).max_by(|&a, &b| (re[a].hypot(im[a])).total_cmp(&re[b].hypot(im[b]))).unwrap();
        assert_eq!(peak, 64);
        assert!((re[64].hypot(im[64]) - FRAME as f32 / 2.0).abs() < 0.01);
    }

    #[test]
    fn the_half_size_fft_gives_the_full_ones_bins() {
        let x: Vec<f32> = (0..FRAME).map(|i| ((i as f32 * 0.37).sin() + 0.3 * (i as f32 * 1.91).cos()) * (1.0 + i as f32 / 900.0)).collect();
        let full = Fft::new(FRAME);
        let (mut re, mut im) = (x.clone(), vec![0f32; FRAME]);
        full.transform(&mut re, &mut im);
        let mut half = RealFft::new(FRAME);
        let (mut hr, mut hi) = (vec![0f32; FRAME / 2], vec![0f32; FRAME / 2]);
        half.transform(&x, &mut hr, &mut hi);
        for k in 0..FRAME / 2 {
            assert!((re[k] - hr[k]).abs() < 2e-3 && (im[k] - hi[k]).abs() < 2e-3, "bin {k}: {} {} vs {} {}", re[k], im[k], hr[k], hi[k]);
        }
    }

    #[test]
    fn the_largest_are_summed() {
        let mut a = [5.0, 1.0, 9.0, 3.0, 7.0, 2.0];
        assert_eq!(sum_of_largest(&mut a, 2), 16.0);
        assert_eq!(sum_of_largest(&mut [4.0], 1), 4.0);
        assert_eq!(sum_of_largest(&mut [], 1), 0.0);
    }

    #[test]
    fn frames_are_counted_like_the_kotlin() {
        assert_eq!(frame_count(1023), 0);
        assert_eq!(frame_count(1024), 1);
        assert_eq!(frame_count(1024 + 255), 1);
        assert_eq!(frame_count(1024 + 256), 2);
    }

    #[test]
    fn blocks_cover_every_frame_the_same_as_reading_it_all() {
        // A signal longer than one block, read whole and a piece at a time, measures the same.
        let pcm: Vec<f32> = (0..200_000).map(|i| ((i as f32 * 0.013).sin() * (i as f32 * 0.0007).cos()) * 0.5).collect();
        struct Pieces<'a>(&'a [f32]);
        impl Samples for Pieces<'_> {
            fn len(&self) -> usize {
                self.0.len()
            }
            fn read(&mut self, from: usize, out: &mut [f32]) -> bool {
                out.copy_from_slice(&self.0[from..from + out.len()]);
                true
            }
        }
        let whole = features(&mut &pcm[..], 22_050).unwrap();
        let pieces = features(&mut Pieces(&pcm), 22_050).unwrap();
        assert_eq!(whole.frames, frame_count(pcm.len()));
        assert_eq!(whole.packed, pieces.packed);
    }
}

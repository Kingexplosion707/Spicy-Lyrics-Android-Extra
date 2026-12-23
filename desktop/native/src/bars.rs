//! Sound into bars: a spectrum on a musical (logarithmic) scale, evened out so quiet and loud
//! songs both fill the bars, rising at once and falling softly.

use std::f32::consts::PI;

pub const BANDS: usize = 64;
const SIZE: usize = 2048;
const LOW_HZ: f32 = 50.0;
const HIGH_HZ: f32 = 14_000.0;
/// How far below the loudest recent sound a band reads as nothing.
const RANGE_DB: f32 = 38.0;
/// The loudest is never taken as quieter than this, so hiss in a silence stays down.
const FLOOR_DB: f32 = -52.0;
/// Music carries less and less energy going up: lifted by this much an octave to look even.
const TILT_DB_PER_OCTAVE: f32 = 3.5;

pub struct Bars {
    ring: Vec<f32>,
    at: usize,
    window: Vec<f32>,
    rate: f32,
    loudest: f32,
    levels: [f32; BANDS],
}

impl Bars {
    pub fn new(rate: u32) -> Self {
        Self {
            ring: vec![0.0; SIZE],
            at: 0,
            window: (0..SIZE).map(|i| 0.5 - 0.5 * (2.0 * PI * i as f32 / SIZE as f32).cos()).collect(),
            rate: rate.max(8_000) as f32,
            loudest: FLOOR_DB,
            levels: [0.0; BANDS],
        }
    }

    pub fn push(&mut self, sample: f32) {
        self.ring[self.at] = if sample.is_finite() { sample } else { 0.0 };
        self.at = (self.at + 1) % SIZE;
    }

    /// Nothing has come in: forgets the sound so the bars fall.
    pub fn silence(&mut self) {
        self.ring.fill(0.0);
    }

    pub fn levels(&self) -> &[f32; BANDS] {
        &self.levels
    }

    /// Moves the bars on by `dt` seconds to the sound heard so far.
    pub fn step(&mut self, dt: f32) {
        let dt = dt.clamp(0.0, 0.1);
        let mut re: Vec<f32> = (0..SIZE).map(|i| self.ring[(self.at + i) % SIZE] * self.window[i]).collect();
        let mut im = vec![0.0; SIZE];
        fft(&mut re, &mut im);
        // A full-scale tone reads as 1 (the window halves it, the two sides halve it again).
        let mag: Vec<f32> = (0..SIZE / 2).map(|i| (re[i] * re[i] + im[i] * im[i]).sqrt() * 4.0 / SIZE as f32).collect();

        let mut db = [0.0f32; BANDS];
        for (i, out) in db.iter_mut().enumerate() {
            let (lo, hi) = (edge(i), edge(i + 1));
            let octaves = ((lo * hi).sqrt() / LOW_HZ).log2();
            *out = 20.0 * peak_between(&mag, lo / self.rate * SIZE as f32, hi / self.rate * SIZE as f32).max(1e-7).log10()
                + octaves * TILT_DB_PER_OCTAVE;
        }
        let top = db.iter().copied().fold(FLOOR_DB, f32::max);
        // Up to a louder sound quickly, down to a quieter part slowly.
        let speed = if top > self.loudest { 12.0 } else { 0.35 };
        self.loudest += (top - self.loudest) * (1.0 - (-speed * dt).exp());

        for (level, db) in self.levels.iter_mut().zip(db) {
            let to = (1.0 + (db - self.loudest) / RANGE_DB).clamp(0.0, 1.0).powf(1.6);
            let speed = if to > *level { 45.0 } else { 9.0 };
            *level += (to - *level) * (1.0 - (-speed * dt).exp());
            if *level < 1e-4 { *level = 0.0 }
        }
    }
}

fn edge(band: usize) -> f32 {
    LOW_HZ * (HIGH_HZ / LOW_HZ).powf(band as f32 / BANDS as f32)
}

/// The strongest of the spectrum between two places in it, read between bins where a band is
/// narrower than one (the lowest are).
fn peak_between(mag: &[f32], lo: f32, hi: f32) -> f32 {
    let last = mag.len() - 1;
    let read = |x: f32| {
        let x = x.clamp(0.0, last as f32);
        let i = x as usize;
        mag[i] + (mag[(i + 1).min(last)] - mag[i]) * (x - i as f32)
    };
    let mut peak = read(lo).max(read(hi));
    for bin in (lo.ceil() as usize)..=(hi.floor() as usize).min(last) {
        peak = peak.max(mag[bin]);
    }
    peak
}

/// In-place radix-2 FFT; the length is a power of two.
fn fft(re: &mut [f32], im: &mut [f32]) {
    let n = re.len();
    let mut j = 0;
    for i in 1..n {
        let mut bit = n >> 1;
        while j & bit != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j |= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }
    let mut len = 2;
    while len <= n {
        let half = len / 2;
        for k in 0..half {
            let (s, c) = (-2.0 * PI * k as f32 / len as f32).sin_cos();
            for a in (k..n).step_by(len) {
                let b = a + half;
                let (r, i) = (re[b] * c - im[b] * s, re[b] * s + im[b] * c);
                re[b] = re[a] - r;
                im[b] = im[a] - i;
                re[a] += r;
                im[a] += i;
            }
        }
        len *= 2;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn play(bars: &mut Bars, seconds: f32, sound: impl Fn(f32) -> f32) {
        let hop = 480;
        for step in 0..(seconds * 100.0) as usize {
            for i in 0..hop {
                bars.push(sound((step * hop + i) as f32 / 48_000.0));
            }
            bars.step(0.01);
        }
    }

    fn tone(hz: f32, volume: f32) -> impl Fn(f32) -> f32 {
        move |t| (2.0 * PI * hz * t).sin() * volume
    }

    fn highest(bars: &Bars) -> usize {
        (0..BANDS).max_by(|a, b| bars.levels()[*a].total_cmp(&bars.levels()[*b])).unwrap()
    }

    #[test]
    fn a_tone_raises_the_bar_it_belongs_to() {
        for hz in [60.0, 250.0, 1_000.0, 6_000.0] {
            let mut bars = Bars::new(48_000);
            play(&mut bars, 0.5, tone(hz, 0.5));
            let want = ((hz / LOW_HZ).ln() / (HIGH_HZ / LOW_HZ).ln() * BANDS as f32) as i32;
            assert!((highest(&bars) as i32 - want).abs() <= 3, "{hz} Hz lit bar {} not {want}", highest(&bars));
            assert!(bars.levels()[highest(&bars)] > 0.8);
        }
    }

    #[test]
    fn quiet_music_still_fills_the_bars() {
        let mut bars = Bars::new(48_000);
        play(&mut bars, 1.0, tone(440.0, 0.02));
        assert!(bars.levels()[highest(&bars)] > 0.8);
    }

    #[test]
    fn silence_stays_down_and_bars_fall_after_sound() {
        let mut bars = Bars::new(48_000);
        play(&mut bars, 0.5, |_| 0.0);
        assert!(bars.levels().iter().all(|l| *l == 0.0));
        play(&mut bars, 0.5, tone(440.0, 0.5));
        bars.silence();
        play(&mut bars, 1.5, |_| 0.0);
        assert!(bars.levels().iter().all(|l| *l < 0.01));
    }

    #[test]
    fn bad_samples_do_no_harm() {
        let mut bars = Bars::new(0);
        play(&mut bars, 0.1, |_| f32::NAN);
        assert!(bars.levels().iter().all(|l| l.is_finite()));
    }
}

//! Finding the place in a song that a microphone hears: the music round the phone lined up with
//! the song's own audio, for the lyrics of music playing nearby.
//!
//! Both are boiled down to their spectral peaks ([`peaks`]): the points louder than everything
//! near them in time and pitch, which a loudspeaker, a room and people talking leave standing
//! more than anything else. Pairs of peaks (two pitches and the time between them) are then
//! looked up in the song's own; the pairs that agree on where in the song the recording began
//! give the place ([`place`]). Only the peaks are ever kept, and no sound can be made from them.

use crate::audio::{RealFft, Samples};

/// The rate everything is measured at: nothing a small loudspeaker does well is above half this.
pub const RATE: f64 = 11_025.0;
const FRAME: usize = 1024;
const HOP: usize = 256;
/// The bins looked at: about 150 Hz to 5 kHz.
const LOW_BIN: usize = 14;
const HIGH_BIN: usize = 465;
/// A peak is the loudest within this many frames and bins each way.
const NEAR_FRAMES: usize = 6;
const NEAR_BINS: usize = 10;
/// At most this many peaks are kept in each second or so ([`SLICE`] frames), the ones that stand out most.
const SLICE: usize = 43;
const PER_SLICE: usize = 34;
/// A peak stands at least this far (in natural log of magnitude) over its frame's own middle.
const STANDS_OUT: f32 = 1.2;
/// A peak's bin takes the low bits of its packed form, its frame the rest.
const BIN_BITS: u32 = 10;
/// Each peak is paired with up to this many after it, within these many frames and bins.
const PAIRS: usize = 12;
const MAX_GAP: usize = 63;
const MAX_LEAP: i32 = 110;
/// A pair this common in the song (a drum machine's, a held chord's) says nothing of where it is.
const TOO_COMMON: usize = 60;

/// How long a frame's step is, in milliseconds.
pub const STEP_MS: f64 = HOP as f64 * 1000.0 / RATE;

/// Where a recording began in a song, as [`place`] finds it.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Place {
    /// The song's position when the recording began.
    pub offset_ms: f32,
    /// How many of the recording's pairs agree on it.
    pub score: f32,
    /// The best place elsewhere in the song (a repeated chorus, or chance), and its score.
    pub second_ms: f32,
    pub second_score: f32,
    /// How many pairs the recording had.
    pub pairs: f32,
}

/// `samples` at `rate`, at [`RATE`]: through a windowed sinc, so nothing above half the new rate folds back.
fn resample(samples: &mut dyn Samples, rate: u32) -> Option<Vec<f32>> {
    let step = rate as f64 / RATE;
    let len = samples.len();
    let count = (len as f64 * RATE / rate as f64) as usize;
    if step < 0.5 {
        return None;
    }
    const PHASES: usize = 32;
    const LOBES: f64 = 6.0;
    // Below both rates' halves, with a little room for the filter's slope.
    let cutoff = 0.92 / step.max(1.0);
    let half = (LOBES / cutoff).ceil() as i64;
    let taps = 2 * half as usize;
    let mut table = vec![0f32; PHASES * taps];
    for p in 0..PHASES {
        let row = &mut table[p * taps..(p + 1) * taps];
        let mut sum = 0f64;
        for (t, w) in row.iter_mut().enumerate() {
            let x = (t as i64 - half + 1) as f64 - p as f64 / PHASES as f64;
            let sinc = if x == 0.0 { 1.0 } else { (std::f64::consts::PI * x * cutoff).sin() / (std::f64::consts::PI * x * cutoff) };
            let hann = 0.5 + 0.5 * (std::f64::consts::PI * (x / (half as f64)).clamp(-1.0, 1.0)).cos();
            *w = (sinc * hann) as f32;
            sum += *w as f64;
        }
        row.iter_mut().for_each(|w| *w = (*w as f64 / sum) as f32);
    }
    // Read a block at a time, so a whole song never needs a second copy at its first rate.
    const BLOCK: usize = 1 << 16;
    let mut block = vec![0f32; BLOCK];
    let mut block_start = 0usize;
    let mut block_len = 0usize;
    let mut out = Vec::with_capacity(count);
    for i in 0..count {
        let at = i as f64 * step;
        let whole = at as i64;
        let phase = (((at - whole as f64) * PHASES as f64) as usize).min(PHASES - 1);
        let first = whole - half + 1;
        let (from, to) = (first.max(0) as usize, ((first + taps as i64) as usize).min(len));
        if to > block_start + block_len {
            block_start = from;
            block_len = BLOCK.min(len - from);
            if !samples.read(block_start, &mut block[..block_len]) {
                return None;
            }
        }
        let row = &table[phase * taps..(phase + 1) * taps];
        let skip = (from as i64 - first) as usize;
        let piece = &block[from - block_start..to - block_start];
        out.push(piece.iter().zip(&row[skip..]).map(|(a, b)| a * b).sum());
    }
    Some(out)
}

/// The largest value within `reach` each way of every place in `line`, into `out`.
fn spread_max(line: &[f32], reach: usize, out: &mut [f32]) {
    // The candidates still able to be the largest, largest first (each later and smaller than the one before).
    let mut queue: std::collections::VecDeque<usize> = std::collections::VecDeque::new();
    let n = line.len();
    let mut next = 0usize;
    for (i, largest) in out.iter_mut().enumerate().take(n) {
        while next < n && next <= i + reach {
            while queue.back().is_some_and(|&b| line[b] <= line[next]) {
                queue.pop_back();
            }
            queue.push_back(next);
            next += 1;
        }
        while queue.front().is_some_and(|&f| f + reach < i) {
            queue.pop_front();
        }
        *largest = line[queue[0]];
    }
}

/// The spectral peaks of `samples` (mono, -1..1) at `rate`, in time order, each packed as its
/// frame and its bin; None if the samples couldn't be read.
pub fn peaks(samples: &mut dyn Samples, rate: u32) -> Option<Vec<i32>> {
    let pcm = resample(samples, rate)?;
    let frames = if pcm.len() < FRAME { 0 } else { (pcm.len() - FRAME) / HOP + 1 };
    let bins = HIGH_BIN - LOW_BIN;
    if frames == 0 {
        return Some(Vec::new());
    }
    let window: Vec<f32> =
        (0..FRAME).map(|i| (0.5 - 0.5 * (2.0 * std::f64::consts::PI * i as f64 / FRAME as f64).cos()) as f32).collect();
    let mut fft = RealFft::new(FRAME);
    let mut windowed = vec![0f32; FRAME];
    let (mut re, mut im) = (vec![0f32; FRAME / 2], vec![0f32; FRAME / 2]);
    let mut spread = vec![0f32; bins];
    let mut sorted = vec![0f32; bins];

    // The last few frames' magnitudes and their largest-nearby, enough to judge the frame in the middle.
    let span = 2 * NEAR_FRAMES + 1;
    let mut levels = vec![f32::NEG_INFINITY; span * bins];
    let mut largest = vec![f32::NEG_INFINITY; span * bins];
    let mut middles = vec![0f32; span];
    let mut found: Vec<(i32, f32)> = Vec::new();
    let mut out = Vec::new();
    let mut slice = 0usize;
    let keep = |found: &mut Vec<(i32, f32)>, out: &mut Vec<i32>| {
        if found.len() > PER_SLICE {
            found.select_nth_unstable_by(PER_SLICE, |a, b| b.1.total_cmp(&a.1));
            found.truncate(PER_SLICE);
        }
        found.sort_unstable_by_key(|p| p.0);
        out.extend(found.drain(..).map(|p| p.0));
    };
    for f in 0..frames + NEAR_FRAMES {
        let row = f % span;
        let level = &mut levels[row * bins..(row + 1) * bins];
        if f < frames {
            let piece = &pcm[f * HOP..f * HOP + FRAME];
            for i in 0..FRAME {
                windowed[i] = piece[i] * window[i];
            }
            fft.transform(&windowed, &mut re, &mut im);
            for (k, l) in level.iter_mut().enumerate() {
                let b = k + LOW_BIN;
                *l = 0.5 * (re[b] * re[b] + im[b] * im[b] + 1e-9).ln();
            }
            sorted.copy_from_slice(level);
            middles[row] = *sorted.select_nth_unstable_by(bins / 2, |a, b| a.total_cmp(b)).1;
            spread_max(level, NEAR_BINS, &mut spread);
            largest[row * bins..(row + 1) * bins].copy_from_slice(&spread);
        } else {
            level.fill(f32::NEG_INFINITY);
            largest[row * bins..(row + 1) * bins].fill(f32::NEG_INFINITY);
        }
        if f < NEAR_FRAMES {
            continue;
        }
        let at = f - NEAR_FRAMES;
        if at / SLICE != slice {
            slice = at / SLICE;
            keep(&mut found, &mut out);
        }
        let mid = at % span;
        for k in 0..bins {
            let v = levels[mid * bins + k];
            let over = v - middles[mid];
            if v < largest[mid * bins + k] || over < STANDS_OUT {
                continue;
            }
            if (0..span).all(|r| r == mid || largest[r * bins + k] < v) {
                found.push((((at as i32) << BIN_BITS) | (k + LOW_BIN) as i32, over));
            }
        }
    }
    keep(&mut found, &mut out);
    Some(out)
}

/// Each peak paired with the ones after it, in order: the pair (two bins and the gap) and the
/// first's frame, for those `keep` says yes to; and how many there were in all.
fn pairs(peaks: &[i32], keep: impl Fn(u32) -> bool) -> (Vec<(u32, u32)>, usize) {
    let bin = |p: i32| p & ((1 << BIN_BITS) - 1);
    let frame = |p: i32| (p >> BIN_BITS) as usize;
    let mut out = Vec::new();
    let mut all = 0;
    for (i, &a) in peaks.iter().enumerate() {
        let mut made = 0;
        for &b in &peaks[i + 1..] {
            let gap = frame(b).saturating_sub(frame(a));
            if gap > MAX_GAP || made == PAIRS {
                break;
            }
            if gap < 2 || (bin(b) - bin(a)).abs() > MAX_LEAP {
                continue;
            }
            let pair = ((bin(a) as u32) << 16) | ((bin(b) as u32) << 6) | gap as u32;
            if keep(pair) {
                out.push((pair, frame(a) as u32));
            }
            made += 1;
        }
        all += made;
    }
    (out, all)
}

/// The song's pairs that a heard one counts for: its own, first, and those a bin off either way,
/// since a peak between two bins falls either side.
fn wanted(pair: u32) -> [u32; 7] {
    [(0i64, 0i64), (1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1)].map(|(da, db)| (pair as i64 + (da << 16) + (db << 6)) as u32)
}

/// Remembers pairs in a few bits each: it never says no to one it was given, and seldom yes to another.
struct Sieve(Vec<u64>);

impl Sieve {
    const BITS: u32 = 18;

    fn new() -> Self {
        Sieve(vec![0; 1 << (Self::BITS - 6)])
    }

    fn place(pair: u32) -> (usize, u64) {
        let at = pair.wrapping_mul(0x9E37_79B1) >> (32 - Self::BITS);
        ((at >> 6) as usize, 1 << (at & 63))
    }

    fn add(&mut self, pair: u32) {
        let (word, bit) = Self::place(pair);
        self.0[word] |= bit;
    }

    fn may_have(&self, pair: u32) -> bool {
        let (word, bit) = Self::place(pair);
        self.0[word] & bit != 0
    }
}

/// Where in the song (its [`peaks`]) the recording (its own) began; None when either has too
/// little in it to say. The caller judges the scores: a true place stands far over the second.
pub fn place(recording: &[i32], song: &[i32]) -> Option<Place> {
    let (heard, _) = pairs(recording, |_| true);
    // Most of a song's pairs come up nowhere in a few seconds of sound: only the others are sorted and looked through.
    let mut asked = Sieve::new();
    heard.iter().flat_map(|h| wanted(h.0)).for_each(|w| asked.add(w));
    let (mut known, all) = pairs(song, |pair| asked.may_have(pair));
    if heard.is_empty() || all == 0 {
        return None;
    }
    known.sort_unstable();
    let mut there = Sieve::new();
    known.iter().for_each(|k| there.add(k.0));
    let last = |peaks: &[i32]| peaks.last().map_or(0, |p| (p >> BIN_BITS) as usize);
    // How often each shift between the two comes up; a recording may begin before the song does.
    let lead = last(recording) + 1;
    let mut votes = vec![0f32; lead + last(song) + 3];
    for &(pair, at) in &heard {
        for (n, wanted) in wanted(pair).into_iter().enumerate() {
            if !there.may_have(wanted) {
                continue;
            }
            let from = known.partition_point(|k| k.0 < wanted);
            let same = known[from..].iter().take(TOO_COMMON + 1).take_while(|k| k.0 == wanted).count();
            if same == 0 || same > TOO_COMMON {
                continue;
            }
            // The rarer the pair, the more it says; an exact one says more than one a bin off.
            let weight = (if n == 0 { 1.0 } else { 0.5 }) / (same as f32).sqrt();
            for k in &known[from..from + same] {
                votes[(k.1 as usize + lead) - at as usize] += weight;
            }
        }
    }
    // The true shift falls between two steps, so its votes are spread over them.
    let around = |i: usize| {
        let (a, b, c) = (votes[i.wrapping_sub(1).min(votes.len() - 1)] * (i > 0) as u8 as f32, votes[i], votes.get(i + 1).copied().unwrap_or(0.0));
        a + b + c
    };
    let best = (0..votes.len()).max_by(|&a, &b| around(a).total_cmp(&around(b)))?;
    let second = (0..votes.len()).filter(|i| i.abs_diff(best) > 6).max_by(|&a, &b| around(a).total_cmp(&around(b)))?;
    let centre = |i: usize| {
        let (a, b, c) = (if i > 0 { votes[i - 1] } else { 0.0 }, votes[i], votes.get(i + 1).copied().unwrap_or(0.0));
        let total = a + b + c;
        let nudge = if total > 0.0 { (c - a) / total } else { 0.0 };
        ((i as f64 - lead as f64 + nudge as f64) * STEP_MS) as f32
    };
    Some(Place {
        offset_ms: centre(best),
        score: around(best),
        second_ms: centre(second),
        second_score: around(second),
        pairs: heard.len() as f32,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A made-up tune: notes with overtones at pseudo-random times and pitches, at `rate`.
    fn tune(seed: u32, seconds: usize, rate: u32) -> Vec<f32> {
        let mut state = seed;
        let mut roll = move |n: u32| {
            state = state.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            (state >> 16) % n
        };
        let mut out = vec![0f32; seconds * rate as usize];
        for _ in 0..seconds * 9 {
            let start = roll(seconds as u32 * 100) as f64 / 100.0;
            let hz = 110.0 * 2f64.powf(roll(44) as f64 / 12.0);
            let from = (start * rate as f64) as usize;
            for (i, sample) in out.iter_mut().skip(from).take(rate as usize / 2).enumerate() {
                let t = i as f64 / rate as f64;
                let tone: f64 = (1..6).map(|h| (2.0 * std::f64::consts::PI * hz * h as f64 * t).sin() / h as f64).sum();
                *sample += (0.08 * tone * (-6.0 * t).exp()) as f32;
            }
        }
        out
    }

    /// `song` from `from_s` for `seconds`, as a phone across the room hears it: quieter, echoing, with a hiss.
    fn heard(song: &[f32], rate: u32, from_s: f64, seconds: f64, hiss: f32) -> Vec<f32> {
        let from = (from_s * rate as f64) as usize;
        let echo = rate as usize * 37 / 1000;
        let mut state = 99u32;
        (from..from + (seconds * rate as f64) as usize)
            .map(|i| {
                state = state.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                let noise = ((state >> 16) as f32 / 32_768.0 - 1.0) * hiss;
                0.2 * (song[i] + 0.5 * song[i - echo]) + noise
            })
            .collect()
    }

    #[test]
    fn a_recording_is_placed_in_its_song() {
        let song = tune(7, 60, 22_050);
        let known = peaks(&mut &song[..], 22_050).unwrap();
        // The phone hears at another rate than the song was decoded at.
        let song16 = tune(7, 60, 16_000);
        for from in [3.21, 17.5, 48.013] {
            let mic = heard(&song16, 16_000, from, 6.0, 0.01);
            let place = place(&peaks(&mut &mic[..], 16_000).unwrap(), &known).unwrap();
            let error = place.offset_ms as f64 - from * 1000.0;
            assert!(error.abs() < 40.0, "{from}: off by {error} ms, {place:?}");
            assert!(place.score > 22.0 && place.score > 2.0 * place.second_score, "{from}: {place:?}");
        }
    }

    #[test]
    fn another_song_never_looks_sure() {
        let known = peaks(&mut &tune(7, 120, 22_050)[..], 22_050).unwrap();
        for seed in 20..26 {
            let mic = peaks(&mut &tune(seed, 12, 16_000)[..], 16_000).unwrap();
            if let Some(place) = place(&mic, &known) {
                assert!(place.score < 22.0 || place.score < 2.0 * place.second_score, "{seed}: {place:?}");
            }
        }
    }

    #[test]
    fn a_recording_from_before_the_song_is_placed_before_it() {
        let song = tune(3, 30, 16_000);
        let known = peaks(&mut &song[..], 16_000).unwrap();
        let mut mic = vec![0f32; 2 * 16_000];
        mic.extend_from_slice(&song[..6 * 16_000]);
        let place = place(&peaks(&mut &mic[..], 16_000).unwrap(), &known).unwrap();
        assert!((place.offset_ms + 2_000.0).abs() < 30.0, "{place:?}");
    }

    /// [`place`]'s votes worked out the plain way, over every pair there is.
    fn plain_place(recording: &[i32], song: &[i32]) -> Option<[f32; 5]> {
        let ((heard, _), (known, _)) = (pairs(recording, |_| true), pairs(song, |_| true));
        let last = |peaks: &[i32]| (peaks[peaks.len() - 1] >> BIN_BITS) as usize;
        let lead = last(recording) + 1;
        let mut votes = vec![0f32; lead + last(song) + 3];
        for &(pair, at) in &heard {
            for (n, w) in wanted(pair).into_iter().enumerate() {
                let same: Vec<u32> = known.iter().filter(|k| k.0 == w).map(|k| k.1).collect();
                if same.is_empty() || same.len() > TOO_COMMON {
                    continue;
                }
                let weight = (if n == 0 { 1.0 } else { 0.5 }) / (same.len() as f32).sqrt();
                same.iter().for_each(|&s| votes[(s as usize + lead) - at as usize] += weight);
            }
        }
        let near = |i: usize| [if i > 0 { votes[i - 1] } else { 0.0 }, votes[i], *votes.get(i + 1).unwrap_or(&0.0)];
        let around = |i: usize| near(i).iter().sum::<f32>();
        let best = (0..votes.len()).max_by(|&a, &b| around(a).total_cmp(&around(b)))?;
        let second = (0..votes.len()).filter(|i| i.abs_diff(best) > 6).max_by(|&a, &b| around(a).total_cmp(&around(b)))?;
        let ms = |i: usize| {
            let nudge = if around(i) > 0.0 { (near(i)[2] - near(i)[0]) / around(i) } else { 0.0 };
            ((i as f64 - lead as f64 + nudge as f64) * STEP_MS) as f32
        };
        Some([ms(best), around(best), ms(second), around(second), heard.len() as f32])
    }

    #[test]
    fn looking_through_part_of_the_pairs_finds_the_same_place() {
        let song = tune(7, 40, 16_000);
        let known = peaks(&mut &song[..], 16_000).unwrap();
        let sounds = [heard(&song, 16_000, 12.3, 4.0, 0.01), heard(&song, 16_000, 30.0, 6.0, 0.05), tune(31, 5, 16_000)];
        for (i, sound) in sounds.iter().enumerate() {
            let recording = peaks(&mut &sound[..], 16_000).unwrap();
            let found = place(&recording, &known).map(|p| [p.offset_ms, p.score, p.second_ms, p.second_score, p.pairs]);
            assert_eq!(found, plain_place(&recording, &known), "{i}");
        }
    }

    #[test]
    fn silence_and_scraps_have_no_place() {
        let known = peaks(&mut &tune(7, 20, 22_050)[..], 22_050).unwrap();
        assert_eq!(peaks(&mut &[0f32; 100][..], 16_000).unwrap(), Vec::<i32>::new());
        let silence = peaks(&mut &vec![0f32; 80_000][..], 16_000).unwrap();
        assert!(silence.is_empty());
        assert_eq!(place(&silence, &known), None);
        assert_eq!(place(&known, &[]), None);
    }

    #[test]
    fn peaks_are_in_order_and_not_too_many() {
        let found = peaks(&mut &tune(5, 30, 44_100)[..], 44_100).unwrap();
        assert!(found.windows(2).all(|w| w[0] < w[1]));
        assert!(found.len() > 200 && found.len() < 30 * 40, "{}", found.len());
    }

    #[test]
    fn a_tone_keeps_its_pitch_through_the_new_rate() {
        // 1 kHz at 48 kHz is in the bin 1 kHz belongs in at RATE.
        let tone: Vec<f32> = (0..48_000).map(|i| (2.0 * std::f32::consts::PI * 1_000.0 * i as f32 / 48_000.0).sin()).collect();
        let out = resample(&mut &tone[..], 48_000).unwrap();
        assert_eq!(out.len(), RATE as usize);
        let crossings = out.windows(2).filter(|w| w[0] < 0.0 && w[1] >= 0.0).count();
        assert!((998..=1001).contains(&crossings), "{crossings}");
        let middle = &out[2_000..9_000];
        assert!(middle.iter().fold(0f32, |a, x| a.max(x.abs())) > 0.97);
    }
}

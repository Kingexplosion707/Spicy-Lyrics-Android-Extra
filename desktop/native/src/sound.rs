//! Listens to what the computer plays (WASAPI loopback) while the screen saver shows. Apps can
//! each play to their own output, so it follows whichever output has sound.

use crate::bars::{Bars, BANDS};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::{sleep, JoinHandle};
use std::time::{Duration, Instant};
use windows::core::Result;
use windows::Win32::Media::Audio::Endpoints::IAudioMeterInformation;
use windows::Win32::Media::Audio::*;
use windows::Win32::System::Com::*;

const QUIET: f32 = 1e-4;
/// After this long without a sound it stops recording, which keeps Windows from sleeping, and
/// only watches the outputs' meters until there is one.
const LET_GO: Duration = Duration::from_secs(20);
static LEVELS: Mutex<[f32; BANDS]> = Mutex::new([0.0; BANDS]);
static LISTENER: Mutex<Option<(Arc<AtomicBool>, JoinHandle<()>)>> = Mutex::new(None);

#[no_mangle]
pub extern "C" fn sl_sound_start() {
    let Ok(mut listener) = LISTENER.lock() else { return };
    if listener.is_some() { return }
    let run = Arc::new(AtomicBool::new(true));
    let running = run.clone();
    *listener = std::thread::Builder::new().name("spicy-sound".into()).spawn(move || listen(&running)).ok().map(|t| (run, t));
}

#[no_mangle]
pub extern "C" fn sl_sound_stop() {
    let Some((run, thread)) = LISTENER.lock().ok().and_then(|mut l| l.take()) else { return };
    run.store(false, Ordering::Relaxed);
    let _ = thread.join();
    if let Ok(mut levels) = LEVELS.lock() { levels.fill(0.0) }
}

/// Fills `out` with up to `len` bars, 0 to 1, lowest sounds first; how many there are.
///
/// # Safety
/// `out` must have room for `len` floats.
#[no_mangle]
pub unsafe extern "C" fn sl_sound_bars(out: *mut f32, len: i32) -> i32 {
    if out.is_null() || len <= 0 { return 0 }
    let Ok(levels) = LEVELS.lock() else { return 0 };
    let n = BANDS.min(len as usize);
    std::ptr::copy_nonoverlapping(levels.as_ptr(), out, n);
    n as i32
}

fn listen(run: &AtomicBool) {
    unsafe {
        if CoInitializeEx(None, COINIT_MULTITHREADED).is_err() { return }
        while run.load(Ordering::Relaxed) {
            // An output unplugged or changed ends the round; the next one finds what there is now.
            if matches!(follow(run), Ok(Ended::Silent)) {
                wait_for_sound(run);
                continue;
            }
            for _ in 0..25 {
                if run.load(Ordering::Relaxed) { sleep(Duration::from_millis(20)) }
            }
        }
        CoUninitialize();
    }
}

enum Ended { Moved, Silent }

/// Until any output has sound (or, on an error, for a moment: [`follow`] then looks again).
unsafe fn wait_for_sound(run: &AtomicBool) {
    let Ok(outputs) = CoCreateInstance::<_, IMMDeviceEnumerator>(&MMDeviceEnumerator, None, CLSCTX_ALL) else { return };
    while run.load(Ordering::Relaxed) && matches!(loudest(&outputs), Ok(None)) {
        sleep(Duration::from_millis(100));
    }
}

unsafe fn follow(run: &AtomicBool) -> Result<Ended> {
    let outputs: IMMDeviceEnumerator = CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
    let output = match loudest(&outputs)? {
        Some(d) => d,
        None => outputs.GetDefaultAudioEndpoint(eRender, eMultimedia)?,
    };
    let mut tap = Tap::open(&output)?;
    let mut bars = Bars::new(tap.rate);
    let mut last = Instant::now();
    let mut heard = Instant::now();
    let mut looked = Instant::now();
    while run.load(Ordering::Relaxed) {
        sleep(Duration::from_millis(8));
        let peak = tap.read(&mut bars)?;
        if peak > QUIET {
            heard = Instant::now();
        } else if heard.elapsed() > Duration::from_millis(120) {
            // Loopback gives nothing at all in a silence.
            bars.silence();
        }
        bars.step(last.elapsed().as_secs_f32());
        last = Instant::now();
        if let Ok(mut levels) = LEVELS.lock() { *levels = *bars.levels() }
        if heard.elapsed() > Duration::from_secs(1) && looked.elapsed() > Duration::from_secs(1) {
            looked = Instant::now();
            // Quiet here: is it playing somewhere else?
            if let Some(other) = loudest(&outputs)? {
                if id(&other)? != id(&output)? { return Ok(Ended::Moved) }
            } else if heard.elapsed() > LET_GO {
                return Ok(Ended::Silent);
            }
        }
    }
    Ok(Ended::Moved)
}

unsafe fn id(device: &IMMDevice) -> Result<String> {
    let raw = device.GetId()?;
    let text = raw.to_string().unwrap_or_default();
    CoTaskMemFree(Some(raw.0 as *const _));
    Ok(text)
}

/// The output with the most sound right now, or none when all are quiet.
unsafe fn loudest(outputs: &IMMDeviceEnumerator) -> Result<Option<IMMDevice>> {
    let all = outputs.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE)?;
    let mut best = (QUIET, None);
    for i in 0..all.GetCount()? {
        let device = all.Item(i)?;
        let peak = device.Activate::<IAudioMeterInformation>(CLSCTX_ALL, None).and_then(|m| m.GetPeakValue()).unwrap_or(0.0);
        if peak > best.0 { best = (peak, Some(device)) }
    }
    Ok(best.1)
}

struct Tap {
    client: IAudioClient,
    capture: IAudioCaptureClient,
    rate: u32,
    channels: usize,
    bytes: usize,
}

impl Tap {
    unsafe fn open(device: &IMMDevice) -> Result<Self> {
        let client: IAudioClient = device.Activate(CLSCTX_ALL, None)?;
        let format = client.GetMixFormat()?;
        let (rate, channels, bits) = ((*format).nSamplesPerSec, (*format).nChannels as usize, (*format).wBitsPerSample as usize);
        let opened = client.Initialize(AUDCLNT_SHAREMODE_SHARED, AUDCLNT_STREAMFLAGS_LOOPBACK, 2_000_000, 0, format, None);
        CoTaskMemFree(Some(format as *const _));
        opened?;
        let capture = client.GetService()?;
        client.Start()?;
        Ok(Self { client, capture, rate, channels: channels.max(1), bytes: bits / 8 })
    }

    /// Takes in what has played since the last read; its loudest sample.
    unsafe fn read(&mut self, bars: &mut Bars) -> Result<f32> {
        let mut peak = 0.0f32;
        while self.capture.GetNextPacketSize()? > 0 {
            let (mut data, mut frames, mut flags) = (std::ptr::null_mut(), 0u32, 0u32);
            self.capture.GetBuffer(&mut data, &mut frames, &mut flags, None, None)?;
            let silent = flags & AUDCLNT_BUFFERFLAGS_SILENT.0 as u32 != 0 || data.is_null();
            for frame in 0..frames as usize {
                let mut mix = 0.0;
                if !silent {
                    for channel in 0..self.channels {
                        let at = frame * self.channels + channel;
                        // Windows mixes in 32-bit float; 16-bit is the only other it hands out.
                        mix += match self.bytes {
                            4 => (data as *const f32).add(at).read_unaligned(),
                            2 => (data as *const i16).add(at).read_unaligned() as f32 / 32768.0,
                            _ => 0.0,
                        };
                    }
                    mix /= self.channels as f32;
                }
                peak = peak.max(mix.abs());
                bars.push(mix);
            }
            self.capture.ReleaseBuffer(frames)?;
        }
        Ok(peak)
    }
}

impl Drop for Tap {
    fn drop(&mut self) {
        unsafe { let _ = self.client.Stop(); }
    }
}

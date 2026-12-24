//! Prints what the library sees on this computer for a few seconds: `cargo run --example probe`.
use std::{thread::sleep, time::Duration};

#[link(name = "spicy_desktop", kind = "raw-dylib")]
extern "C" {
    fn sl_sound_start();
    fn sl_sound_stop();
    fn sl_sound_bars(out: *mut f32, len: i32) -> i32;
    fn sl_idle_ms() -> i32;
    fn sl_on_battery() -> i32;
    fn sl_blocked() -> i32;
}

fn main() {
    unsafe {
        println!("idle {} ms, battery {}, blocked {}", sl_idle_ms(), sl_on_battery(), sl_blocked());
        sl_sound_start();
        for _ in 0..10 {
            sleep(Duration::from_millis(300));
            let mut bars = [0f32; 64];
            let n = sl_sound_bars(bars.as_mut_ptr(), 64) as usize;
            println!("{}", bars[..n].iter().map(|b| [' ', '.', ':', '-', '=', '+', '*', '#', '%', '@'][(b * 9.0) as usize]).collect::<String>());
        }
        sl_sound_stop();
    }
}

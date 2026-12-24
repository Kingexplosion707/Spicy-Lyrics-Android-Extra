//! The Windows side of Spicy Lyrics Plus's screen saver, called from
//! `com.tx24.spicyplayer.desktop.saver.SaverNative` through JNA.

pub mod bars;
pub mod screen;

#[cfg(windows)]
mod computer;
#[cfg(windows)]
mod sound;

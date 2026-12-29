//! Spicy Lyrics Plus's native library: the number crunching that is worth doing outside the
//! Java runtime, called from `com.tx24.spicyplayer.nativecore.SpicyNative`. Each function has a
//! Kotlin twin that gives the same results, used wherever this library isn't loaded; except
//! [`nearby`], whose feature is only offered where the library is, and [`screen`], where
//! Android's own copy and filter stand in.

pub mod audio;
pub mod blur;
pub mod nearby;
pub mod screen;

use jni_sys::{jarray, jboolean, jclass, jfloat, jfloatArray, jint, jintArray, jobject, jsize, JNIEnv, JNI_FALSE, JNI_TRUE};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr;

/// The functions of `env`'s table, which the JVM always fills in.
unsafe fn table(env: *mut JNIEnv) -> &'static jni_sys::JNINativeInterface_ {
    &**env
}

/// A Java `float[]`, read a piece at a time so the whole song never needs a second copy.
struct JavaFloats {
    env: *mut JNIEnv,
    array: jfloatArray,
    len: usize,
}

impl audio::Samples for JavaFloats {
    fn len(&self) -> usize {
        self.len
    }

    fn read(&mut self, from: usize, out: &mut [f32]) -> bool {
        unsafe {
            let t = table(self.env);
            (t.GetFloatArrayRegion.unwrap())(self.env, self.array, from as jsize, out.len() as jsize, out.as_mut_ptr() as *mut jfloat);
            (t.ExceptionCheck.unwrap())(self.env) == JNI_FALSE
        }
    }
}

/// `SpicyNative.features(pcm, sampleRate)`: the song-audio measurements, packed as
/// `AudioOnsetAnalyzer.Features.unpack` reads them, or null when they couldn't be made.
#[no_mangle]
pub unsafe extern "system" fn Java_com_tx24_spicyplayer_nativecore_SpicyNative_features(
    env: *mut JNIEnv,
    _class: jclass,
    pcm: jfloatArray,
    sample_rate: jint,
) -> jfloatArray {
    if pcm.is_null() || sample_rate <= 0 {
        return ptr::null_mut();
    }
    let t = table(env);
    let len = (t.GetArrayLength.unwrap())(env, pcm);
    if len < 0 {
        return ptr::null_mut();
    }
    let mut samples = JavaFloats { env, array: pcm, len: len as usize };
    let measured = catch_unwind(AssertUnwindSafe(|| audio::features(&mut samples, sample_rate as u32)));
    let Ok(Some(features)) = measured else {
        return ptr::null_mut();
    };
    if (t.ExceptionCheck.unwrap())(env) != JNI_FALSE {
        return ptr::null_mut();
    }
    let Ok(size) = jsize::try_from(features.packed.len()) else {
        return ptr::null_mut();
    };
    let out = (t.NewFloatArray.unwrap())(env, size);
    if out.is_null() {
        // Out of memory: the JVM has an OutOfMemoryError pending for the caller.
        return ptr::null_mut();
    }
    (t.SetFloatArrayRegion.unwrap())(env, out, 0, size, features.packed.as_ptr() as *const jfloat);
    out
}

/// `SpicyNative.boxBlur(pixels, width, height, radius, iterations)`: blurs the ARGB pixels in
/// place, exactly as `StackBlur` does; false when it couldn't (and the pixels are unchanged).
#[no_mangle]
pub unsafe extern "system" fn Java_com_tx24_spicyplayer_nativecore_SpicyNative_boxBlur(
    env: *mut JNIEnv,
    _class: jclass,
    pixels: jintArray,
    width: jint,
    height: jint,
    radius: jint,
    iterations: jint,
) -> jboolean {
    if pixels.is_null() || width <= 0 || height <= 0 || radius < 0 || iterations < 0 {
        return JNI_FALSE;
    }
    let t = table(env);
    let len = (t.GetArrayLength.unwrap())(env, pixels);
    let Some(count) = (width as usize).checked_mul(height as usize) else {
        return JNI_FALSE;
    };
    if len < 0 || (len as usize) < count {
        return JNI_FALSE;
    }
    let mut buf = vec![0u32; count];
    (t.GetIntArrayRegion.unwrap())(env, pixels, 0, count as jsize, buf.as_mut_ptr() as *mut jint);
    if (t.ExceptionCheck.unwrap())(env) != JNI_FALSE {
        return JNI_FALSE;
    }
    let done = catch_unwind(AssertUnwindSafe(|| {
        blur::box_blur(&mut buf, width as usize, height as usize, radius as usize, iterations as usize)
    }));
    if !matches!(done, Ok(true)) {
        return JNI_FALSE;
    }
    (t.SetIntArrayRegion.unwrap())(env, pixels, 0, count as jsize, buf.as_ptr() as *const jint);
    if (t.ExceptionCheck.unwrap())(env) != JNI_FALSE {
        return JNI_FALSE;
    }
    JNI_TRUE
}

/// The numbers in a Java `int[]`, or None when they couldn't be read.
unsafe fn ints(env: *mut JNIEnv, array: jintArray) -> Option<Vec<i32>> {
    if array.is_null() {
        return None;
    }
    let t = table(env);
    let len = (t.GetArrayLength.unwrap())(env, array as jarray);
    let mut out = vec![0i32; usize::try_from(len).ok()?];
    (t.GetIntArrayRegion.unwrap())(env, array, 0, len, out.as_mut_ptr());
    ((t.ExceptionCheck.unwrap())(env) == JNI_FALSE).then_some(out)
}

/// `SpicyNative.peaksOf(pcm, sampleRate)`: a sound's spectral peaks ([`nearby::peaks`]), or
/// null when they couldn't be made.
#[no_mangle]
pub unsafe extern "system" fn Java_com_tx24_spicyplayer_nativecore_SpicyNative_peaksOf(
    env: *mut JNIEnv,
    _class: jclass,
    pcm: jfloatArray,
    sample_rate: jint,
) -> jintArray {
    if pcm.is_null() || sample_rate <= 0 {
        return ptr::null_mut();
    }
    let t = table(env);
    let Ok(len) = usize::try_from((t.GetArrayLength.unwrap())(env, pcm)) else {
        return ptr::null_mut();
    };
    let mut samples = JavaFloats { env, array: pcm, len };
    let found = catch_unwind(AssertUnwindSafe(|| nearby::peaks(&mut samples, sample_rate as u32)));
    let Ok(Some(peaks)) = found else {
        return ptr::null_mut();
    };
    let Ok(size) = jsize::try_from(peaks.len()) else {
        return ptr::null_mut();
    };
    let out = (t.NewIntArray.unwrap())(env, size);
    if !out.is_null() {
        (t.SetIntArrayRegion.unwrap())(env, out, 0, size, peaks.as_ptr());
    }
    out
}

/// `SpicyNative.placeOf(recording, song)`: where in the song the recording began
/// ([`nearby::Place`], its fields in order), or null when there's too little to say.
#[no_mangle]
pub unsafe extern "system" fn Java_com_tx24_spicyplayer_nativecore_SpicyNative_placeOf(
    env: *mut JNIEnv,
    _class: jclass,
    recording: jintArray,
    song: jintArray,
) -> jfloatArray {
    let (Some(recording), Some(song)) = (ints(env, recording), ints(env, song)) else {
        return ptr::null_mut();
    };
    let found = catch_unwind(AssertUnwindSafe(|| nearby::place(&recording, &song)));
    let Ok(Some(place)) = found else {
        return ptr::null_mut();
    };
    let packed = [place.offset_ms, place.score, place.second_ms, place.second_score, place.pairs];
    let t = table(env);
    let out = (t.NewFloatArray.unwrap())(env, packed.len() as jsize);
    if !out.is_null() {
        (t.SetFloatArrayRegion.unwrap())(env, out, 0, packed.len() as jsize, packed.as_ptr());
    }
    out
}

/// `SpicyNative.shrinkScreen(picture, width, height)`: what's in a `HardwareBuffer`, made that
/// small ([`screen::shrink`]), or null when it can't be read here.
#[no_mangle]
pub unsafe extern "system" fn Java_com_tx24_spicyplayer_nativecore_SpicyNative_shrinkScreen(
    env: *mut JNIEnv,
    _class: jclass,
    picture: jobject,
    width: jint,
    height: jint,
) -> jintArray {
    if picture.is_null() || width <= 0 || height <= 0 {
        return ptr::null_mut();
    }
    let read = catch_unwind(AssertUnwindSafe(|| small_screen(env, picture, width as usize, height as usize)));
    let Ok(Some(small)) = read else {
        return ptr::null_mut();
    };
    let Ok(size) = jsize::try_from(small.len()) else {
        return ptr::null_mut();
    };
    let t = table(env);
    let out = (t.NewIntArray.unwrap())(env, size);
    if !out.is_null() {
        (t.SetIntArrayRegion.unwrap())(env, out, 0, size, small.as_ptr() as *const jint);
    }
    out
}

#[cfg(target_os = "android")]
unsafe fn small_screen(env: *mut JNIEnv, picture: jobject, width: usize, height: usize) -> Option<Vec<u32>> {
    screen::buffer::small(env, picture, width, height)
}

/// Only a phone has such pictures.
#[cfg(not(target_os = "android"))]
unsafe fn small_screen(_env: *mut JNIEnv, _picture: jobject, _width: usize, _height: usize) -> Option<Vec<u32>> {
    None
}

/// `SpicyNative.version()`: this library's version, to tell it loaded and which one.
#[no_mangle]
pub unsafe extern "system" fn Java_com_tx24_spicyplayer_nativecore_SpicyNative_version(_env: *mut JNIEnv, _class: jclass) -> jint {
    VERSION
}

/// Bumped whenever a function's results or arguments change, so the Kotlin side can refuse a
/// stale library.
pub const VERSION: jint = 3;

//! What the computer is doing: how long nobody has touched it, whether it's on battery, locked or
//! showing something full screen; and keeping it awake.

use crate::screen::{is_full_screen, Area, Seen};
use std::sync::atomic::{AtomicIsize, Ordering};
use std::sync::Mutex;
use windows::core::{BOOL, PWSTR};
use windows::Win32::Foundation::*;
use windows::Win32::Graphics::Dwm::{DwmGetWindowAttribute, DWMWA_CLOAKED};
use windows::Win32::Graphics::Gdi::{GetMonitorInfoW, MonitorFromWindow, MONITORINFO, MONITOR_DEFAULTTONEAREST};
use windows::Win32::System::Power::*;
use windows::Win32::System::StationsAndDesktops::{CloseDesktop, OpenInputDesktop, DESKTOP_CONTROL_FLAGS, DESKTOP_READOBJECTS};
use windows::Win32::System::SystemServices::POWER_REQUEST_CONTEXT_VERSION;
use windows::Win32::System::Threading::{AttachThreadInput, GetCurrentProcessId, GetCurrentThreadId, POWER_REQUEST_CONTEXT_SIMPLE_STRING, REASON_CONTEXT, REASON_CONTEXT_0};
use windows::Win32::UI::Input::KeyboardAndMouse::{GetLastInputInfo, LASTINPUTINFO};
use windows::Win32::UI::Shell::{SHQueryUserNotificationState, QUNS_PRESENTATION_MODE, QUNS_RUNNING_D3D_FULL_SCREEN};
use windows::Win32::UI::WindowsAndMessaging::*;

/// Windows' clock (in ms, wrapping) at the last key, click or mouse movement.
#[no_mangle]
pub extern "C" fn sl_last_input() -> u32 {
    let mut info = LASTINPUTINFO { cbSize: size_of::<LASTINPUTINFO>() as u32, dwTime: 0 };
    unsafe {
        // Unknown reads as just now, so the screen saver never starts on a guess.
        if GetLastInputInfo(&mut info).as_bool() { info.dwTime } else { ticks() }
    }
}

#[no_mangle]
pub extern "C" fn sl_idle_ms() -> i32 {
    ticks().wrapping_sub(sl_last_input()).min(i32::MAX as u32) as i32
}

fn ticks() -> u32 {
    unsafe { windows::Win32::System::SystemInformation::GetTickCount() }
}

/// Where the mouse is: x in the high half, y in the low.
#[no_mangle]
pub extern "C" fn sl_mouse() -> i64 {
    let mut p = POINT::default();
    unsafe { let _ = GetCursorPos(&mut p); }
    ((p.x as i64) << 32) | (p.y as u32 as i64)
}

#[no_mangle]
pub extern "C" fn sl_on_battery() -> i32 {
    let mut power = SYSTEM_POWER_STATUS::default();
    unsafe { (GetSystemPowerStatus(&mut power).is_ok() && power.ACLineStatus == 0) as i32 }
}

/// Why a screen saver mustn't start: 1 locked, 2 a full-screen game, video or presentation; else 0.
#[no_mangle]
pub extern "C" fn sl_blocked() -> i32 {
    unsafe {
        match OpenInputDesktop(DESKTOP_CONTROL_FLAGS(0), false, DESKTOP_READOBJECTS) {
            Ok(desktop) => { let _ = CloseDesktop(desktop); }
            Err(_) => return 1,
        }
        if let Ok(state) = SHQueryUserNotificationState() {
            if state == QUNS_RUNNING_D3D_FULL_SCREEN || state == QUNS_PRESENTATION_MODE { return 2 }
        }
        let mut found = false;
        let _ = EnumWindows(Some(look), LPARAM(&mut found as *mut bool as isize));
        if found { 2 } else { 0 }
    }
}

unsafe extern "system" fn look(window: HWND, found: LPARAM) -> BOOL {
    if full_screen(window) {
        *(found.0 as *mut bool) = true;
        return false.into();
    }
    true.into()
}

unsafe fn full_screen(window: HWND) -> bool {
    if !IsWindowVisible(window).as_bool() || IsIconic(window).as_bool() { return false }
    let mut owner = 0;
    GetWindowThreadProcessId(window, Some(&mut owner));
    if owner == GetCurrentProcessId() { return false }
    let mut cloaked = 0u32;
    let _ = DwmGetWindowAttribute(window, DWMWA_CLOAKED, &mut cloaked as *mut u32 as *mut _, 4);
    if cloaked != 0 { return false }
    let mut rect = RECT::default();
    let mut monitor = MONITORINFO { cbSize: size_of::<MONITORINFO>() as u32, ..Default::default() };
    if GetWindowRect(window, &mut rect).is_err()
        || !GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &mut monitor).as_bool() { return false }
    let mut class = [0u16; 128];
    let len = GetClassNameW(window, &mut class).max(0) as usize;
    let style = WINDOW_STYLE(GetWindowLongPtrW(window, GWL_STYLE) as u32);
    let extra = WINDOW_EX_STYLE(GetWindowLongPtrW(window, GWL_EXSTYLE) as u32);
    is_full_screen(&Seen {
        area: area(rect),
        monitor: area(monitor.rcMonitor),
        class: &String::from_utf16_lossy(&class[..len]),
        caption: style.0 & WS_CAPTION.0 == WS_CAPTION.0,
        overlay: extra.0 & (WS_EX_TRANSPARENT.0 | WS_EX_TOOLWINDOW.0 | WS_EX_NOACTIVATE.0) != 0,
        layered: extra.0 & WS_EX_LAYERED.0 != 0,
        foreground: GetForegroundWindow() == window,
    })
}

fn area(r: RECT) -> Area {
    Area { left: r.left, top: r.top, right: r.right, bottom: r.bottom }
}

/// The handle of the request that keeps the screen and computer on, while there is one.
static AWAKE: Mutex<Option<isize>> = Mutex::new(None);

/// Keeps the screen on and the computer from sleeping, or lets Windows' own timers take over.
#[no_mangle]
pub extern "C" fn sl_keep_awake(on: i32) -> i32 {
    let Ok(mut awake) = AWAKE.lock() else { return 0 };
    unsafe {
        if on != 0 && awake.is_none() {
            let mut why: Vec<u16> = "Spicy Lyrics Plus: music or other sound is playing\0".encode_utf16().collect();
            let context = REASON_CONTEXT {
                Version: POWER_REQUEST_CONTEXT_VERSION,
                Flags: POWER_REQUEST_CONTEXT_SIMPLE_STRING,
                Reason: REASON_CONTEXT_0 { SimpleReasonString: PWSTR(why.as_mut_ptr()) },
            };
            let Ok(request) = PowerCreateRequest(&context) else { return 0 };
            if PowerSetRequest(request, PowerRequestDisplayRequired).is_err() || PowerSetRequest(request, PowerRequestSystemRequired).is_err() {
                let _ = CloseHandle(request);
                return 0;
            }
            *awake = Some(request.0 as isize);
        } else if on == 0 {
            // Closing the request ends it.
            if let Some(request) = awake.take() { let _ = CloseHandle(HANDLE(request as *mut _)); }
        }
    }
    awake.is_some() as i32
}

static BEFORE: AtomicIsize = AtomicIsize::new(0);

/// Brings `window` to the front to take the key that ends the screen saver, remembering what was.
#[no_mangle]
pub extern "C" fn sl_take_focus(window: isize) {
    unsafe {
        let front = GetForegroundWindow();
        BEFORE.store(front.0 as isize, Ordering::Relaxed);
        to_front(HWND(window as *mut _), front);
    }
}

/// Windows refuses the front to a program nobody has just used (for some minutes after the last
/// input), leaving the keys with the old window and the taskbar on top. Sharing the front
/// window's input for a moment, it's allowed.
unsafe fn to_front(window: HWND, front: HWND) {
    if SetForegroundWindow(window).as_bool() && GetForegroundWindow() == window { return }
    let (me, theirs) = (GetCurrentThreadId(), GetWindowThreadProcessId(front, None));
    if theirs == 0 || theirs == me || IsHungAppWindow(front).as_bool() { return }
    if AttachThreadInput(me, theirs, true).as_bool() {
        let _ = BringWindowToTop(window);
        let _ = SetForegroundWindow(window);
        let _ = AttachThreadInput(me, theirs, false);
    }
}

/// Gives the focus back to the window [`sl_take_focus`] took it from.
#[no_mangle]
pub extern "C" fn sl_return_focus() {
    let before = BEFORE.swap(0, Ordering::Relaxed);
    if before != 0 {
        unsafe { let _ = SetForegroundWindow(HWND(before as *mut _)); }
    }
}

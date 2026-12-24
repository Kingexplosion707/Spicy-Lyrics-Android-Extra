//! Whether a window is something full screen that a screen saver mustn't cover.

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Area { pub left: i32, pub top: i32, pub right: i32, pub bottom: i32 }

pub struct Seen<'a> {
    pub area: Area,
    pub monitor: Area,
    pub class: &'a str,
    pub caption: bool,
    /// Clicks go through it, it can't be activated, or it's a tool window: an overlay.
    pub overlay: bool,
    pub layered: bool,
    pub foreground: bool,
}

/// A game or video covering its whole monitor. Not a maximized window (which keeps its caption),
/// the desktop itself, or an overlay drawn over everything.
pub fn is_full_screen(w: &Seen) -> bool {
    let covers = w.area.left <= w.monitor.left && w.area.top <= w.monitor.top
        && w.area.right >= w.monitor.right && w.area.bottom >= w.monitor.bottom;
    covers && !w.caption && !w.overlay
        // Layered windows are mostly overlays too, unless it's the one being used.
        && (!w.layered || w.foreground)
        && !matches!(w.class, "Progman" | "WorkerW" | "Shell_TrayWnd" | "Shell_SecondaryTrayWnd" | "XamlExplorerHostIslandWindow")
}

#[cfg(test)]
mod tests {
    use super::*;
    const M: Area = Area { left: 0, top: 0, right: 1920, bottom: 1080 };
    fn game() -> Seen<'static> {
        Seen { area: M, monitor: M, class: "UnrealWindow", caption: false, overlay: false, layered: false, foreground: true }
    }

    #[test]
    fn games_and_videos_count_even_behind_the_focus() {
        assert!(is_full_screen(&game()));
        assert!(is_full_screen(&Seen { foreground: false, class: "Chrome_WidgetWin_1", ..game() }));
    }

    #[test]
    fn everyday_windows_do_not() {
        assert!(!is_full_screen(&Seen { area: Area { left: -8, top: -8, right: 1928, bottom: 1088 }, caption: true, ..game() }));
        assert!(!is_full_screen(&Seen { area: Area { left: 100, top: 100, right: 900, bottom: 700 }, ..game() }));
        assert!(!is_full_screen(&Seen { class: "WorkerW", ..game() }));
        assert!(!is_full_screen(&Seen { overlay: true, ..game() }));
        assert!(!is_full_screen(&Seen { layered: true, foreground: false, ..game() }));
    }
}

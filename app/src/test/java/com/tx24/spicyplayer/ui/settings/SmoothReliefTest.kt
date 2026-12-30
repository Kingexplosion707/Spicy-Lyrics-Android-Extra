package com.tx24.spicyplayer.ui.settings

import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.smooth.FrameParts
import com.tx24.spicyplayer.smooth.FrameTally
import com.tx24.spicyplayer.smooth.Judged
import com.tx24.spicyplayer.smooth.SmoothWindow
import com.tx24.spicyplayer.smooth.WindowResult
import org.junit.Assert.assertEquals
import org.junit.Test

class SmoothReliefTest {
    /** One second of [perSecond] frames, [late] of them late. */
    private fun window(kind: SmoothWindow, perSecond: Int, late: Int) = WindowResult(
        kind, 1, FrameTally().apply { repeat(perSecond) { drew(it * 1_000L / perSecond); took(if (it < late) 30L else 6L) } }, Judged(), FrameParts(),
    )
    private fun settings(vararg set: Pair<String, Any>) = AppSettings(StoredPrefs(mapOf(*set)))
    private fun pages(windows: List<WindowResult>, settings: AppSettings = settings()) = reliefs(windows, settings).map { it.page }

    @Test
    fun `nothing where next to nothing came late`() {
        assertEquals(emptyList<SettingsPage>(), pages(SmoothWindow.entries.map { window(it, 100, 2) }))
    }

    @Test
    fun `the window with the most late frames comes first, the whole app's looks last, and no page twice`() {
        val windows = listOf(window(SmoothWindow.App, 60, 40), window(SmoothWindow.Edge, 60, 20), window(SmoothWindow.Wallpaper, 60, 30), window(SmoothWindow.AlwaysOn, 60, 12))
        assertEquals(listOf(SettingsPage.Wallpaper, SettingsPage.ScreenEdge, SettingsPage.Advanced), pages(windows))
    }

    @Test
    fun `fewer frames only for what draws many, and until they're chosen`() {
        assertEquals(emptyList<SettingsPage>(), pages(listOf(window(SmoothWindow.Edge, 30, 10))))
        assertEquals(emptyList<SettingsPage>(), pages(listOf(window(SmoothWindow.Edge, 60, 10)), settings("edgeFrames" to "Saver")))
        // The wallpaper has its blur and glow left to give up.
        assertEquals(listOf(SettingsPage.Advanced), pages(listOf(window(SmoothWindow.Wallpaper, 30, 10))))
        assertEquals(emptyList<SettingsPage>(), pages(listOf(window(SmoothWindow.Wallpaper, 30, 10)), settings("lowPerformance" to true)))
    }

    @Test
    fun `lyrics over other apps draw fewer on a fast screen only`() {
        assertEquals(listOf(SettingsPage.Device), pages(listOf(window(SmoothWindow.StatusBar, 118, 30), window(SmoothWindow.Floating, 118, 30))))
        assertEquals(emptyList<SettingsPage>(), pages(listOf(window(SmoothWindow.StatusBar, 60, 30))))
        assertEquals(emptyList<SettingsPage>(), pages(listOf(window(SmoothWindow.StatusBar, 118, 30)), settings("highRefreshRate" to false)))
    }

    @Test
    fun `the control centre's bent glass goes first, where it has any`() {
        val late = listOf(window(SmoothWindow.Shade, 100, 20))
        assertEquals(listOf(SettingsPage.Advanced), pages(late))
        assertEquals(listOf(SettingsPage.ShadeLook), pages(late, settings("shadeBend" to 100, "shadeDuo" to true)))
        assertEquals(listOf(SettingsPage.Advanced), pages(late, settings("shadeBend" to 100, "shadeDuo" to false, "shadeStyle" to ShadeStyle.Frost.name)))
    }
}

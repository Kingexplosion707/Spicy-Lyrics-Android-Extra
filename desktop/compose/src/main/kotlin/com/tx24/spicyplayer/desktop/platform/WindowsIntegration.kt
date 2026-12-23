package com.tx24.spicyplayer.desktop.platform

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg

/**
 * Registers the spicylyricsplus:// links for this user, so Spotify's sign-in comes back to the app
 * (the same redirect URI as the Android app). Only from the installed app, not a development run.
 */
object WindowsIntegration {
    private const val RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val RUN_NAME = "Spicy Lyrics Plus"

    /** The installed app, or null in a development run. */
    private fun installedExe(): String? {
        if (!System.getProperty("os.name").startsWith("Windows")) return null
        val exe = ProcessHandle.current().info().command().orElse(null) ?: return null
        return exe.takeUnless { it.endsWith("java.exe", ignoreCase = true) || it.endsWith("javaw.exe", ignoreCase = true) }
    }

    /** Opens the app quietly (no window, for the screen saver) when this user signs in, or stops that. */
    fun openAtSignIn(on: Boolean) {
        val exe = installedExe() ?: return
        runCatching {
            if (on) Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN, RUN_NAME, "\"$exe\" --background")
            else if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, RUN_NAME)) Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN, RUN_NAME)
        }
    }

    fun register() {
        val exe = installedExe() ?: return
        runCatching {
            val root = "Software\\Classes\\spicylyricsplus"
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, "$root\\shell\\open\\command")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, root, "", "URL:Spicy Lyrics Plus")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, root, "URL Protocol", "")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, "$root\\shell\\open\\command", "", "\"$exe\" \"%1\"")
        }
    }
}

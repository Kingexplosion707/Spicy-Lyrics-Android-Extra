package com.tx24.spicyplayer.ivlyrics

import kr.ivlis.ivlyricsandroid.IvLisBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.URL

/** ivLis Studio asked that the app stop calling its servers (issue #61): the ivlyrics module must never reach them. */
class IvLisBackendTest {
    @Test
    fun `ivLis Studio's servers are blocked`() {
        listOf(
            "https://lyrics.api.ivl.is/lyrics/sync-data?isrc=X",
            "https://lyrics.api.ivl.is/user/creator-profile",
            "https://discord.ivl.is/v1/user/1",
            "https://ivl.is/",
            "https://LYRICS.API.IVL.IS./x",
            "https://ivlis.kr/ivLyrics/opendb/x.json",
            "https://ivlis.kr/ivLyrics/openvideo/youtube?q=1",
        ).forEach { assertTrue(it, IvLisBackend.blocked(URL(it))) }
    }

    @Test
    fun `other hosts are left alone`() {
        listOf(
            "https://lrclib.net/api/get",
            "https://github.com/ivLis-Studio/ivLyrics-Android/releases",
            "https://notivl.is/",
            "https://ivlis.kr.example.com/",
            "https://api.lrc.red/s/X/sync",
        ).forEach { assertFalse(it, IvLisBackend.blocked(URL(it))) }
    }

    @Test
    fun `opening a blocked host fails before any request`() {
        try {
            IvLisBackend.open(URL("https://lyrics.api.ivl.is/lyrics/sync-data"))
            fail("expected an IOException")
        } catch (expected: IOException) {
        }
    }

    @Test
    fun `every connection in the ivlyrics module goes through IvLisBackend`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }
        val sources = File(root, "ivlyrics/src/main/java").walk()
            .filter { it.isFile && it.extension == "java" && it.name != "IvLisBackend.java" }
            .toList()
        assertTrue("no ivlyrics sources found", sources.isNotEmpty())
        val direct = sources.flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if (line.contains(".openConnection(")) "${file.name}:${i + 1}" else null
            }
        }
        assertEquals("open connections with IvLisBackend.open(url) instead", emptyList<String>(), direct)
    }
}

package com.tx24.spicyplayer.ui.settings

import com.tx24.spicyplayer.overlay.OverlayColor
import com.tx24.spicyplayer.ui.settings.OwnLooks.isOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnLooksTest {
    private val prefs = StoredPrefs()
    private val settings = AppSettings(prefs)

    @Test fun `every part of a look is a setting there is`() =
        assertEquals(emptySet<String>(), OwnLooks.KEYS - settings.storedTypes.keys)

    @Test fun `a look is what was changed, and putting it on brings all of it back`() {
        settings.rendererStyle = RendererStyle.Bloom
        settings.lyricsColor = OverlayColor.Candy
        settings.lineSpacing = 140
        settings.backgroundDim = 20
        // Set and put back, so it isn't a change.
        settings.glow = false
        settings.glow = true
        // Not part of how it looks.
        settings.skipSeconds = 30
        val look = OwnLook("Night", settings.lookChoices())
        assertEquals(mapOf<String, Any>("rendererStyle" to "Bloom", "lyricsColor" to "Candy", "lineSpacing" to 140, "backgroundDim" to 20), look.choices)
        assertTrue(look.isOn(settings.lookChoices()))

        settings.applyLook(emptyMap())
        assertEquals(RendererStyle.Spring, settings.rendererStyle)
        assertEquals(100, settings.lineSpacing)
        assertFalse(look.isOn(settings.lookChoices()))
        settings.lyricsCentered = true

        settings.applyLook(look.choices)
        assertEquals(RendererStyle.Bloom, settings.rendererStyle)
        assertEquals(OverlayColor.Candy, settings.lyricsColor)
        assertEquals(140, settings.lineSpacing)
        assertFalse(settings.lyricsCentered)
        assertEquals(30, settings.skipSeconds)
        assertTrue(look.isOn(settings.lookChoices()))
    }

    @Test fun `a picked photo and font stay picked when a look names none`() {
        settings.backgroundPhoto = "photo-1"
        settings.applyLook(mapOf("glow" to false))
        assertEquals("photo-1", settings.backgroundPhoto)
        assertTrue(OwnLook("Plain", mapOf("glow" to false)).isOn(settings.lookChoices()))
        settings.applyLook(mapOf("backgroundPhoto" to "photo-2", "backgroundType" to "Photo"))
        assertEquals("photo-2", settings.backgroundPhoto)
    }

    @Test fun `a value of the wrong kind, or of another setting, is left out`() {
        settings.applyLook(mapOf("lineSpacing" to "wide", "glow" to 1, "skipSeconds" to 60, "lyricsCentered" to true))
        assertEquals(setOf("lyricsCentered"), prefs.stored.keys)
    }

    @Test fun `kept looks read back as they were`() {
        val looks = listOf(
            OwnLook("Night & day = 50%?", mapOf("lineSpacing" to 130, "glow" to false)),
            OwnLook("夜", mapOf("customFontName" to "My font (new)")),
            OwnLook("Plain", emptyMap()),
        )
        assertEquals(looks, OwnLooks.read(OwnLooks.write(looks)))
        assertEquals(emptyList<OwnLook>(), OwnLooks.read(""))
        assertEquals(listOf(looks[0]), OwnLooks.read("rubbish\n" + OwnLooks.write(looks.take(1)) + "\nSpicyLyricsLook1?glow=bfalse"))
    }

    @Test fun `a look sent on leaves out what's only on this phone, and the videos`() {
        val look = OwnLook("Mine", mapOf(
            "lineSpacing" to 130, "backgroundType" to "Photo", "backgroundPhoto" to "photo-1", "lyricsFont" to "Custom", "customFontFile" to "f", "customFontName" to "n",
            "canvasBackground" to true, "musicVideoBackground" to true, "stageArts" to "Canvas",
        ))
        assertEquals(OwnLook("Mine", mapOf("lineSpacing" to 130)), OwnLooks.fromText("  ${OwnLooks.toText(look)}\n"))
        // Nor does one written by hand switch a video on.
        assertEquals(OwnLook("Sent", mapOf("glow" to false)), OwnLooks.fromText("SpicyLyricsLook1?lookName=sSent&glow=bfalse&canvasBackground=btrue"))
        assertNull(OwnLooks.fromText("a shopping list"))
        assertNull(OwnLooks.fromText("SpicyControlCentre1?shadeBlur=i40"))
    }

    @Test fun `saving under a name that's taken replaces that look, in its place`() {
        val looks = listOf(OwnLook("A", emptyMap()), OwnLook("B", emptyMap()))
        val kept = OwnLooks.keep(looks, OwnLook("a", mapOf("glow" to false)))
        assertEquals(listOf("a", "B"), kept.map { it.name })
        assertEquals(mapOf<String, Any>("glow" to false), kept[0].choices)
        assertEquals("C", OwnLooks.freeName(looks, "C"))
        assertEquals("b 2", OwnLooks.freeName(looks, "b"))
        assertEquals("Two words", OwnLooks.tidyName("  Two\n words "))
    }

    @Test fun `when there's no room left, only a look already there can be saved over`() {
        val many = (1..OwnLooks.MAX).map { OwnLook("$it", emptyMap()) }
        assertFalse(OwnLooks.fits(many, "new"))
        assertEquals(many, OwnLooks.keep(many, OwnLook("new", emptyMap())))
        assertTrue(OwnLooks.fits(many, "7"))
        assertEquals(mapOf<String, Any>("glow" to false), OwnLooks.keep(many, OwnLook("7", mapOf("glow" to false)))[6].choices)
        assertTrue(OwnLooks.fits(many.drop(1), "new"))
    }

    @Test fun `what a kept look says that changes nothing here doesn't count`() {
        // The defaults spelled out, and a value of the wrong kind, as in a look written by hand.
        settings.savedLooks = OwnLooks.write(listOf(OwnLook("Sent", mapOf("glow" to true, "lineSpacing" to 100, "lyricsCentered" to 1, "backgroundDim" to 20))))
        val look = settings.ownLooks.single()
        assertEquals(mapOf<String, Any>("backgroundDim" to 20), look.choices)
        settings.applyLook(look.choices)
        assertTrue(look.isOn(settings.lookChoices()))
    }

    @Test fun `looks from a backup lose the photo and font this phone hasn't got`() {
        val stored = OwnLooks.write(listOf(
            OwnLook("Here", mapOf("backgroundType" to "Photo", "backgroundPhoto" to "photo-1", "lyricsFont" to "Custom", "customFontFile" to "font-1", "customFontName" to "Mine")),
            OwnLook("Gone", mapOf("backgroundType" to "Photo", "backgroundPhoto" to "photo-2", "lyricsFont" to "Custom", "customFontFile" to "font-2", "customFontName" to "Mine", "lineSpacing" to 120)),
            OwnLook("Neither", mapOf("backgroundType" to "Color", "lyricsFont" to "Gallery", "galleryFont" to "inter")),
        ))
        val looks = OwnLooks.read(OwnLooks.restored(stored, { it == "photo-1" }, { it == "font-1" }))
        assertEquals(OwnLooks.read(stored)[0], looks[0])
        assertEquals(mapOf<String, Any>("lineSpacing" to 120), looks[1].choices)
        assertEquals(OwnLooks.read(stored)[2], looks[2])
    }

    @Test fun `each song gets the look after the one that's on`() {
        val looks = listOf(OwnLook("A", mapOf("lineSpacing" to 110)), OwnLook("B", mapOf("lineSpacing" to 120)), OwnLook("C", mapOf("lineSpacing" to 130)))
        assertEquals("B", OwnLooks.next(looks, looks[0].choices)?.name)
        assertEquals("A", OwnLooks.next(looks, looks[2].choices)?.name)
        assertEquals("A", OwnLooks.next(looks, mapOf("glow" to false))?.name)
        assertNull(OwnLooks.next(emptyList(), emptyMap()))
    }

    @Test fun `the files kept looks use are known`() = assertEquals(
        setOf("photo-1", "font-1"),
        OwnLooks.files(OwnLooks.write(listOf(OwnLook("A", mapOf("backgroundPhoto" to "photo-1")), OwnLook("B", mapOf("customFontFile" to "font-1"))))),
    )

    @Test fun `a look says what's most seen of it`() {
        assertEquals("Spring · Default background", OwnLooks.summary(emptyMap()))
        assertEquals(
            "Bloom · Inter · candy lyrics · Cover Art background",
            OwnLooks.summary(mapOf("rendererStyle" to "Bloom", "lyricsFont" to "Gallery", "galleryFont" to "inter", "lyricsColor" to "Candy", "backgroundType" to "CoverArt")),
        )
    }
}

package com.tx24.spicyplayer.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsWordingTest {
    /** "what the fuck-ing": a hyphen joins a syllable to the one before it. */
    private fun line(text: String, romanized: List<String>? = null, translation: String? = null): TimedLine {
        val pieces = text.split(' ').flatMap { word -> word.split('|').mapIndexed { i, part -> part to (i > 0) } }
        return TimedLine(0L, 1_000L, pieces.mapIndexed { i, (part, attached) ->
            TimedWord(part, i * 100L, i * 100L + 100L, attached, romanized?.get(i))
        }, translation = translation)
    }

    private fun song(vararg lines: TimedLine) = LyricsState.Ready(lines.toList(), "Test", null, null, emptyList())
    private fun TimedLine.shown() = words.joinToString("") { (if (it.attached) "" else " ") + it.text }.trim()
    private fun written(wording: LyricsWording, vararg lines: String) = wording.write(song(*lines.map { line(it) }.toTypedArray())).lines.map { it.shown() }

    private val first = LyricsWording(strong = StrongWords.FirstLetter)
    private val hidden = LyricsWording(strong = StrongWords.Hidden)

    @Test fun `plain wording gives the same lyrics back`() {
        val song = song(line("Hold on, hold on."))
        assertSame(song, LyricsWording().write(song))
        assertTrue(LyricsWording(ownWords = "moon").plain)
    }

    @Test fun `letter case, timing untouched`() {
        assertEquals(listOf("hold on to me"), written(LyricsWording(LetterCase.Lower), "Hold On to Me"))
        assertEquals(listOf("HOLD ON TO ME"), written(LyricsWording(LetterCase.Upper), "Hold On to Me"))
        val song = song(line("Hold on"))
        val upper = LyricsWording(LetterCase.Upper).write(song).lines.single()
        assertEquals(song.lines.single().words.map { it.startMs to it.endMs }, upper.words.map { it.startMs to it.endMs })
    }

    @Test fun `Turkish letters change case the Turkish way`() {
        assertEquals(listOf("SENİ SEVİYORUM IŞIĞIM"), written(LyricsWording(LetterCase.Upper), "Seni seviyorum ışığım"))
        assertEquals(listOf("HIT IT"), written(LyricsWording(LetterCase.Upper), "Hit it"))
    }

    @Test fun `strong words keep their first letter or nothing`() {
        assertEquals(listOf("what the f•••"), written(first, "what the fuck"))
        assertEquals(listOf("what the ••••"), written(hidden, "what the fuck"))
        assertEquals(listOf("S••• happens, b••••!"), written(first, "Shit happens, bitch!"))
        assertEquals(listOf("that s•••'s real"), written(first, "that shit's real"))
    }

    @Test fun `a word sung in syllables is hidden whole, a syllable at a time`() {
        val song = first.write(song(line("mo|ther|fuck|er you")))
        assertEquals(listOf("m•", "••••", "••••", "••", "you"), song.lines.single().words.map { it.text })
    }

    @Test fun `drawn out words are found`() {
        assertEquals(listOf("oh s••••••"), written(first, "oh shiiiit"))
        assertEquals(listOf("f•••••• you"), written(first, "fuuuuck you"))
    }

    @Test fun `ordinary words that only look strong stay`() {
        val lines = arrayOf(
            "The class will pass the bass", "Passion and grass, my Scunthorpe assassin", "What's new pussycat", "Dickens and the peacock",
            "Don't be so fickle with this", "aishite, doushite, shitte iru", "They snigger behind my back",
        )
        assertEquals(lines.toList(), written(first, *lines))
    }

    @Test fun `words that are ordinary in other languages stay there`() {
        assertEquals(listOf("Hoe kan ik je dat zeggen", "Ik weet niet hoe"), written(first, "Hoe kan ik je dat zeggen", "Ik weet niet hoe"))
        assertEquals(listOf("Das Eis ist dick", "und der Himmel weit"), written(first, "Das Eis ist dick", "und der Himmel weit"))
        assertEquals(listOf("Och det är slut", "allt är slut nu"), written(first, "Och det är slut", "allt är slut nu"))
        assertEquals(listOf("you act like a d•••", "and that is what you get"), written(first, "you act like a dick", "and that is what you get"))
        // "Listen to my song", a nickname, and "I'm happy, I'm telling you".
        for (line in listOf("ore no uta wo kike", "Kike baila conmigo", "Sto cuntento e t'o cunto")) assertEquals(listOf(line), written(first, line))
        assertEquals(listOf("you are such a c•••", "and you know it"), written(first, "you are such a cunt", "and you know it"))
    }

    @Test fun `a word strong in one language and ordinary in another goes by the song's letters`() {
        // "I got one more chance", "a hundred times I told you last night", "her head on the pillow", "since I was a boy".
        for (song in listOf("Jag fick en chans till, så glad", "Sto puta sam ti rekao noćas", "Hodet hennes på puta", "Desde puto que não paro")) {
            assertEquals(listOf(song), written(first, song))
        }
        assertEquals(listOf("F••• dich und deine Freunde"), written(first, "Fick dich und deine Freunde"))
        assertEquals(listOf("Qué p••• eres, c••••••"), written(first, "Qué puto eres, cabrona"))
        // The reader's own words are hidden whatever the language.
        assertEquals(listOf("Jag f••• en chans till, så glad"), written(first.copy(ownWords = "fick"), "Jag fick en chans till, så glad"))
    }

    @Test fun `other languages`() {
        assertEquals(listOf("hijo de p•••"), written(first, "hijo de puta"))
        assertEquals(listOf("P•••••, c'est la m••••"), written(first, "Putain, c'est la merde"))
        assertEquals(listOf("Хлеба и неба, б••"), written(first, "Хлеба и неба, бля"))
        assertEquals(listOf("야 이 ••• 진짜"), written(hidden, "야 이 개새끼 진짜"))
        assertEquals(listOf("새끼손가락 걸고"), written(hidden, "새끼손가락 걸고"))
        assertEquals(listOf("妈妈的话"), written(hidden, "妈妈的话"))
    }

    @Test fun `the reader's own words`() {
        val own = hidden.copy(ownWords = "damn, heaven*; my old  friend\nmoon")
        assertEquals(listOf("•••• the ••••••••, •• ••• ••••••", "Friendly ••••, moonlight"),
            written(own, "Damn the heavenly, my old friend", "Friendly moon, moonlight"))
        // Words of their own hide nothing while strong words are shown.
        assertEquals(listOf("Damn"), written(LyricsWording(LetterCase.AsWritten, ownWords = "damn", tidyEnds = true), "Damn"))
    }

    @Test fun `a hidden word's romanization is hidden with it`() {
        val song = song(line("ну су|ка вот", listOf("nu", "su", "ka", "vot")))
        assertEquals(listOf("nu", "s•", "••", "vot"), first.write(song).lines.single().words.map { it.romanized })
        assertEquals(listOf("nu", "••", "••", "vot"), hidden.write(song).lines.single().words.map { it.romanized })
    }

    @Test fun `line ends lose their commas and full stops`() {
        val tidy = LyricsWording(tidyEnds = true)
        assertEquals(listOf("Hold on, hold on", "Wait...", "Born in the U.S.A.", "Is it you?", "愛してる", "Oh…"),
            written(tidy, "Hold on, hold on,", "Wait...", "Born in the U.S.A.", "Is it you?", "愛してる。", "Oh…"))
    }

    @Test fun `the line's own translation is written the same way`() {
        val song = song(line("Je m'en fous.", translation = "I don't give a fuck."))
        val line = LyricsWording(LetterCase.Upper, StrongWords.FirstLetter, tidyEnds = true).write(song).lines.single()
        assertEquals("JE M'EN FOUS", line.shown())
        assertEquals("I DON'T GIVE A F•••", line.translation)
    }
}

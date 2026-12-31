package com.tx24.spicyplayer.shade

import com.tx24.spicyplayer.shade.notes.LoginCode
import com.tx24.spicyplayer.shade.notes.NoteAge
import com.tx24.spicyplayer.shade.notes.NoteKind
import com.tx24.spicyplayer.shade.notes.NoteSorter
import com.tx24.spicyplayer.shade.notes.ShadeNote
import com.tx24.spicyplayer.shade.system.Keepout
import com.tx24.spicyplayer.shade.tiles.PhoneTiles
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.DuoLayout
import com.tx24.spicyplayer.shade.tiles.DuoPiece
import com.tx24.spicyplayer.shade.tiles.TileLayout
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.tiles.TileSize
import com.tx24.spicyplayer.shade.tiles.packTiles
import com.tx24.spicyplayer.shade.ui.ShadeModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The control centre's plain parts: sorting notifications, laying out tiles, reading a pull, and staying out of the way. */
class ShadeTest {
    private fun note(key: String, pkg: String, title: String = key, at: Long = 0, f: (ShadeNote) -> ShadeNote = { it }) =
        f(ShadeNote(key = key, pkg = pkg, app = pkg, title = title, postedAtMs = at))

    @Test fun `notifications go under their kind, with what's happening first and quiet ones last`() {
        val sections = NoteSorter.sort(
            listOf(
                note("weather", "com.example.weather") { it.copy(silent = true) },
                note("mail", "com.google.android.gm") { it.copy(category = "email") },
                note("chat", "com.example.chat") { it.copy(category = "msg", conversation = true) },
                note("food", "com.example.food") { it.copy(ongoing = true, progress = 0.4f) },
            ),
            NoteOrder.Smart,
        )
        assertEquals(listOf(NoteKind.Now, NoteKind.People, NoteKind.Mail, NoteKind.Quiet), sections.map { it.kind })
    }

    @Test fun `an app's notifications stack, each conversation on its own`() {
        val sections = NoteSorter.sort(
            listOf(
                note("a1", "chat", "Sam", 5) { it.copy(conversation = true) },
                note("a2", "chat", "Sam", 9) { it.copy(conversation = true) },
                note("b1", "chat", "Noor", 7) { it.copy(conversation = true) },
            ),
            NoteOrder.Smart,
        )
        val stacks = sections.single().stacks
        assertEquals(listOf("Sam", "Noor"), stacks.map { it.latest.title })
        assertEquals(listOf("a2", "a1"), stacks.first().notes.map { it.key })
    }

    @Test fun `a bundle's summary shows only when it's all there is`() {
        val summary = note("sum", "app", "2 new") { it.copy(group = "g", summary = true) }
        val child = note("one", "app", "Hello") { it.copy(group = "g") }
        assertEquals(listOf("one"), NoteSorter.sort(listOf(summary, child), NoteOrder.Time).flatMap { s -> s.stacks.flatMap { it.notes } }.map { it.key })
        assertEquals(listOf("sum"), NoteSorter.sort(listOf(summary), NoteOrder.Time).flatMap { s -> s.stacks.flatMap { it.notes } }.map { it.key })
    }

    @Test fun `apps made quiet and kept on top go where they're put`() {
        val rules = NoteSorter.Rules(pinned = setOf("old"), quiet = setOf("noisy"))
        val sections = NoteSorter.sort(listOf(note("new", "new", at = 9), note("old", "old", at = 1), note("noisy", "noisy", at = 10)), NoteOrder.App, rules)
        assertEquals(listOf("old", "new"), sections.first().stacks.map { it.pkg })
        assertEquals(NoteKind.Quiet, sections.last().kind)
    }

    @Test fun `login codes are found, and other numbers aren't`() {
        assertEquals("482913", LoginCode.find("Steam", "Your login code is 482 913. Don't share it."))
        assertEquals("123456", LoginCode.find("Google", "G-123456 is your Google verification code."))
        assertEquals("4821", LoginCode.find("Bank", "Use code 4821 to sign in"))
        assertNull(LoginCode.find("Sam", "see you at 1730"))
        assertNull(LoginCode.find("Shop", "Your code saves $1500 off"))
        assertNull(LoginCode.find("News", "Security in 2026: what changed"))
    }

    @Test fun `ages are as short as they go`() {
        val now = 10 * 24 * 60 * 60_000L
        assertEquals("now", NoteAge.of(now - 20_000, now) { "day" })
        assertEquals("5m", NoteAge.of(now - 5 * 60_000, now) { "day" })
        assertEquals("3h", NoteAge.of(now - 3 * 60 * 60_000, now) { "day" })
        assertEquals("day", NoteAge.of(now - 50 * 60 * 60_000, now) { "day" })
    }

    @Test fun `tiles fill the gaps the wide ones leave`() {
        val cells = packTiles(listOf(TileSize.Small, TileSize.Large, TileSize.Wide, TileSize.Small), 4)
        assertEquals(0 to 0, cells[0].column to cells[0].row)
        assertEquals(1 to 0, cells[1].column to cells[1].row)
        // Two wide doesn't fit beside the large one, so it goes below; the small one takes the hole.
        assertEquals(0 to 2, cells[2].column to cells[2].row)
        assertEquals(3 to 0, cells[3].column to cells[3].row)
        val taken = cells.flatMap { c -> (c.row until c.row + c.height).flatMap { r -> (c.column until c.column + c.width).map { r to it } } }
        assertEquals(taken.size, taken.toSet().size)
    }

    @Test fun `tiles are stored and read back, and unknown ones are dropped`() {
        val tiles = listOf(TilePlace("Internet", TileSize.Wide), TilePlace("app:com.example/.Tile", TileSize.Small))
        assertEquals(tiles, TileLayout.parse(TileLayout.store(tiles)))
        assertEquals(listOf("Internet"), TileLayout.parse("Internet:W,Teleport:S,Internet:S").map { it.id })
        assertEquals(TileLayout.Default, TileLayout.parse(""))
    }

    @Test fun `an app is a tile too, in either layout`() {
        val app = TilePlace("launch:com.example.player", TileSize.Wide)
        assertEquals("com.example.player", app.app)
        assertNull(app.own)
        assertNull(app.foreign)
        assertNull(TilePlace("app:com.example/.Tile", TileSize.Small).app)
        val tiles = listOf(TilePlace("Internet", TileSize.Wide), app)
        assertEquals(tiles, TileLayout.parse(TileLayout.store(tiles)))
        assertEquals(tiles, DuoLayout.parse(TileLayout.store(tiles)))
        assertEquals(TileSize.Large, TileLayout.nextSize(app))
        // Nothing to open.
        assertEquals(listOf("Internet"), TileLayout.parse("Internet:W,launch::S").map { it.id })
    }

    @Test fun `every tile has a name of its own`() {
        assertEquals(TileId.entries.size, TileId.entries.map { it.label }.toSet().size)
    }

    @Test fun `other apps' tiles are read from Android's own panel`() {
        // As Android 17 prints them.
        fun line(kind: String, spec: String, second: String, state: Int) =
            "    CustomTile:    QSTile\$$kind[spec=$spec,icon=null,label=Some tile,secondaryLabel=$second,contentDescription=Some tile,stateDescription=null,disabledByPolicy=false,state=$state,sideViewCustomDrawable=null]"
        val faces = PhoneTiles.read(
            listOf(
                line("BooleanState", "custom(com.example/com.example.tiles.One)", "On", 2),
                line("State", "custom(com.other/.Two)", "null", 1),
                line("State", "custom(com.gone/com.gone.Three)", "", 0),
                line("State", "wifi", "Home", 2),
            ).joinToString("\n"),
        )
        assertEquals(TileFace(on = true, detail = "On"), faces["com.example/.tiles.One"])
        assertEquals(TileFace(), faces["com.other/.Two"])
        assertTrue(faces.getValue("com.gone/.Three").missing)
        assertEquals(3, faces.size)
    }

    @Test fun `the network's name is read from what the shell says`() {
        assertEquals("Home \"5G\" net", PhoneTiles.network("Wifi is enabled\nWifi is connected to \"Home \"5G\" net\"\nWifiInfo: SSID"))
        assertEquals("Café 2", PhoneTiles.network("Wifi is connected to \"Café 2\""))
        assertNull(PhoneTiles.network("Wifi is enabled\nWifi is not connected"))
    }

    @Test fun `clearing them all takes only what shows`() {
        val model = ShadeModel()
        model.sections = NoteSorter.sort(
            listOf(note("p", "chat") { it.copy(conversation = true) }, note("m", "com.google.android.gm"), note("q", "noisy") { it.copy(silent = true) }, note("o", "other") { it.copy(clearable = false) }),
            NoteOrder.Smart,
        )
        assertEquals(setOf("p", "m", "q"), model.clearable().map { it.key }.toSet())
        model.only = NoteKind.Mail
        assertEquals(listOf("m"), model.clearable().map { it.key })
        // Quiet ones that are left out aren't cleared unseen, and can't be the one kind that shows.
        model.tune = ShadeTune(quiet = QuietNotes.Hidden)
        model.only = NoteKind.Quiet
        assertEquals(setOf("p", "m"), model.clearable().map { it.key }.toSet())
        assertEquals(model.listed, model.showing)
    }

    @Test fun `with the last of the one kind that shows gone, all show again`() {
        val model = ShadeModel()
        val chat = note("p", "chat") { it.copy(conversation = true) }
        val mail = note("m", "com.google.android.gm")
        val food = note("f", "food") { it.copy(ongoing = true, progress = 0.4f) }
        fun show(vararg notes: ShadeNote) { model.sections = NoteSorter.sort(notes.toList(), NoteOrder.Smart) }
        show(chat, mail, food)
        assertTrue(model.offersKinds)
        model.only = NoteKind.Mail
        show(chat, mail)
        assertEquals(NoteKind.Mail, model.only)
        // Two kinds are too few to choose from, but there has to be a way back.
        assertTrue(model.offersKinds)
        show(chat, food)
        assertNull(model.only)
        assertFalse(model.offersKinds)
        // The next one of that kind doesn't come up alone.
        show(chat, mail, food)
        assertEquals(model.listed, model.showing)
    }

    @Test fun `a blocked camera doesn't make the microphone look blocked`() {
        fun dump(mic: Int, camera: Int) = """
            SENSOR PRIVACY MANAGER STATE (dumpsys sensor_privacy)
            {
              storage_implementation=com.android.server.sensorprivacy.SensorPrivacyStateControllerImpl
              users={
                user_id=0
                sensors=[
                  { sensor=1 toggles={ toggle_type=1 state_type=$mic last_change=102537 } }
                  { sensor=2 toggles={ toggle_type=1 state_type=$camera last_change=102520 } }
                ]
              }
            }
        """
        assertEquals(setOf(2), PhoneTiles.blockedSensors(dump(mic = 2, camera = 1)))
        assertEquals(setOf(1), PhoneTiles.blockedSensors(dump(mic = 1, camera = 2)))
        assertEquals(setOf(1, 2), PhoneTiles.blockedSensors(dump(mic = 1, camera = 1)))
        assertEquals(emptySet<Int>(), PhoneTiles.blockedSensors("SENSOR PRIVACY MANAGER STATE (dumpsys sensor_privacy)\n{\n}"))
    }

    @Test fun `a bundle's header goes with the last of its bundle`() {
        val header = note("h", "chat") { it.copy(group = "g", summary = true) }
        val one = note("1", "chat") { it.copy(group = "g") }
        val two = note("2", "chat") { it.copy(group = "g") }
        val other = note("3", "mail")
        val all = listOf(header, one, two, other)
        assertEquals(listOf("h", "2", "3"), NoteSorter.without(all, setOf("1")).map { it.key })
        assertEquals(listOf("3"), NoteSorter.without(all, setOf("1", "2")).map { it.key })
        assertEquals(all, NoteSorter.without(all, emptySet()))
    }

    @Test fun `parts keep their order, and one a stored setting misses comes back`() {
        val parts = listOf(ShadePart.Notes to true, ShadePart.Player to false)
        val read = ShadeParts.parse(ShadeParts.store(parts))
        assertEquals(parts, read.take(2))
        assertEquals(ShadePart.entries.toSet(), read.map { it.first }.toSet())
    }

    @Test fun `a pull follows the finger, and distance or a flick decides`() {
        val g = PullGesture(slop = 20f, travelNow = { 1000f }, flick = 900f)
        g.down(500f, 10f)
        assertEquals(PullGesture.Kind.Waiting, g.move(502f, 22f, sideways = true))
        assertEquals(PullGesture.Kind.Pull, g.move(505f, 60f, sideways = true))
        assertEquals(0.5f, g.progress(530f), 0.001f)
        assertTrue(g.progress(2030f) < 1.2f)
        assertTrue(g.opens(0.1f, 1200f))
        assertFalse(g.opens(0.9f, -1200f))
        assertTrue(g.opens(0.4f, 0f))
        assertFalse(g.opens(0.2f, 0f))
    }

    @Test fun `a sideways swipe only counts when it does something`() {
        val g = PullGesture(slop = 20f, travelNow = { 1000f }, flick = 900f)
        g.down(100f, 10f)
        assertEquals(PullGesture.Kind.Sideways, g.move(180f, 14f, sideways = true))
        g.down(100f, 10f)
        assertEquals(PullGesture.Kind.Ignored, g.move(180f, 14f, sideways = false))
    }

    @Test fun `three quick taps are one double tap`() {
        val d = DoubleTap(300, 40f)
        assertFalse(d.tap(1000, 50f))
        assertTrue(d.tap(1200, 55f))
        assertFalse(d.tap(1400, 55f))
        assertFalse(d.tap(1500, 400f))
    }

    @Test fun `it stays off after two crashes close together, not two far apart`() {
        val once = ShadeGuard.record("", 1_000)
        assertFalse(ShadeGuard.tripped(once, 1_000))
        assertTrue(ShadeGuard.tripped(ShadeGuard.record(once, 60_000), 60_000))
        assertFalse(ShadeGuard.tripped(ShadeGuard.record(once, 3_600_000), 3_600_000))
    }

    @Test fun `the brightness slider goes there and back`() {
        for (level in 1..255) assertTrue("$level", abs(BrightnessCurve.level(BrightnessCurve.slider(level)) - level) <= 1)
        assertEquals(1, BrightnessCurve.level(0f))
        assertEquals(255, BrightnessCurve.level(1f))
        // The middle of the slider is far below half the light, as on the phone's own.
        assertTrue(BrightnessCurve.level(0.5f) < 40)
    }

    @Test fun `it keeps off the emergency screen and the blocker's cover until something else is in front`() {
        val k = Keepout()
        assertTrue(k.windowCame("app.oneiro", "app.oneiro.BlockActivity"))
        assertTrue(k.covered)
        // A keyboard or the volume panel over it doesn't lift that.
        assertFalse(k.windowCame("com.android.systemui", "android.app.Dialog"))
        assertTrue(k.covered)
        assertTrue(k.windowCame("com.android.launcher", "com.android.launcher.LauncherActivity"))
        assertFalse(k.covered)
        assertFalse(k.windowCame("app.oneiro", "app.oneiro.MainActivity"))
        assertTrue(k.windowCame("com.android.phone", "com.android.phone.EmergencyDialer"))
        assertTrue(k.covered)
    }

    @Test fun `a look copied as text comes back the same, without the apps or saved looks`() {
        val look = mapOf<String, Any>("shadeStyle" to "Frost", "shadeBlur" to 40, "shadeWide" to false, "shadeLine" to "Hi & bye = 100%?")
        val text = ShadeLooks.encode(look + mapOf("shadePinned" to "com.example.chat", "shadeSaved1" to "x", "shadeOn" to true, "other" to 1))
        assertEquals(look, ShadeLooks.decode("  $text\n"))
        assertNull(ShadeLooks.decode("a shopping list"))
        // Something else's key, or a value that isn't what it says, is left out.
        assertEquals(mapOf<String, Any>("shadeDim" to 50), ShadeLooks.decode("SpicyControlCentre1?shadeOn=btrue&aodStyle=sX&shadeBlur=iabc&shadeWide=bmaybe&shadeDim=i50&shadeTint="))
        assertEquals(emptyMap<String, Any>(), ShadeLooks.decode(ShadeLooks.encode(emptyMap())))
    }

    @Test fun `ready-made looks name choices that exist, and only change the look`() {
        for (look in ShadeLooks.Ready) for ((key, value) in look.choices) {
            assertTrue("${look.label}: $key", ShadeLooks.isLook(key))
            val options: List<Enum<*>>? = when (key) {
                "shadeStyle" -> ShadeStyle.entries
                "shadeTheme" -> ShadeTheme.entries
                "shadeBackdrop" -> ShadeBackdrop.entries
                "shadeMotion" -> ShadeMotion.entries
                "shadeGlow" -> ShadeGlow.entries
                "shadeWeight" -> ShadeWeight.entries
                "shadeClockWeight" -> ClockWeight.entries
                "shadeTileShape" -> TileShape.entries
                "shadeTileColour" -> TileColour.entries
                "shadeCover" -> CoverShape.entries
                "shadeSeek" -> SeekStyle.entries
                "shadePlayerBack" -> PlayerBack.entries
                "shadeNoteDensity" -> NoteDensity.entries
                else -> null
            }
            if (options != null) assertTrue("${look.label}: $key = $value", options.any { it.name == value })
            else assertTrue("${look.label}: $key = $value", value is Int || value is Boolean)
        }
    }

    @Test fun `the controls panel keeps its pieces and tiles, in the sizes each can have`() {
        assertEquals(DuoLayout.Default, DuoLayout.parse(""))
        assertEquals(DuoLayout.Default, DuoLayout.parse(TileLayout.store(DuoLayout.Default)))
        // A piece in a size it doesn't come in, or one that isn't there, is dropped.
        assertEquals(listOf(TilePlace("piece:Player", TileSize.Band), TilePlace("Hotspot", TileSize.Small)), DuoLayout.parse("piece:Volume:L,piece:Player:B,piece:Gone:L,Hotspot:S"))
        for (piece in DuoPiece.entries) {
            var place = piece.place
            repeat(piece.sizes.size) { place = place.copy(size = TileLayout.nextSize(place)) }
            assertEquals(piece.place, place)
            assertTrue(piece.name, piece.sizes.all { it.width <= 4 })
        }
        assertEquals(TileSize.Small, TileLayout.nextSize(TilePlace("Hotspot", TileSize.Large)))
    }

    @Test fun `the controls panel leaves no holes as it comes, upright or sideways`() {
        for (columns in listOf(4, 8)) {
            val cells = packTiles(DuoLayout.Default.map { it.size }, columns)
            val rows = cells.maxOf { it.row + it.height }
            assertEquals("$columns across", columns * rows, cells.sumOf { it.width * it.height })
        }
    }

    @Test fun `the phone is asked about every connection, placed or not`() {
        val asked = DuoLayout.shown(emptyList()).mapNotNull { it.own }
        assertTrue(asked.containsAll(DuoLayout.Connections))
        assertEquals(asked.size, asked.toSet().size)
        assertTrue(DuoLayout.shown(DuoLayout.Default).none { DuoPiece.of(it.id) != null })
    }

    @Test fun `what's left out is stored, so something new shows`() {
        assertEquals(emptySet<NoteBit>(), HiddenBits.parse("", NoteBit.entries))
        assertEquals(setOf(NoteBit.App, NoteBit.Codes), HiddenBits.parse("Codes, App,Gone", NoteBit.entries))
        assertEquals("App,Codes", HiddenBits.store(setOf(NoteBit.Codes, NoteBit.App)))
    }

    @Test fun `no sliders picked stays none, and nothing stored is the usual two`() {
        assertEquals(SliderKind.Default, SliderKind.parse(""))
        assertEquals(emptyList<SliderKind>(), SliderKind.parse(SliderKind.store(emptyList())))
        assertEquals(listOf(SliderKind.Brightness, SliderKind.Alarm), SliderKind.parse(SliderKind.store(listOf(SliderKind.Alarm, SliderKind.Brightness))))
    }

    @Test fun `the finer choices start as the panel was designed`() {
        val tune = ShadeTune()
        assertTrue(HeaderBit.entries.all(tune::shows) && PlayerBit.entries.all(tune::shows) && NoteBit.entries.all(tune::shows))
        assertEquals(SliderKind.Default, tune.sliders)
        assertEquals(NoteSwipe.Clear, tune.swipeLeft)
        assertEquals(QuietNotes.Shown, tune.quiet)
        assertFalse(tune.private)
    }

    @Test fun `the phone's own panel is kept shut only while a pull is ours`() {
        val open = Latch(ours = true)
        assertFalse(open.held)
        assertTrue(open.copy(touched = true).held)
        assertTrue(open.copy(passing = true).held)
        assertTrue(open.copy(barHidden = true).held)
        // Not on the lock screen, over an Emergency screen, with the screen off, or once it's asked for.
        for (busy in listOf(open.copy(touched = true), open.copy(barHidden = true))) {
            assertFalse(busy.copy(ours = false).held)
            assertFalse(busy.copy(awake = false).held)
            assertFalse(busy.copy(letThrough = true).held)
            assertTrue(busy.copy(letThrough = true).theirs)
        }
        assertFalse(open.theirs)
        // A moment longer after a touch only, and never where Android's has its place back.
        assertTrue(open.rests(open.copy(touched = true)))
        assertTrue(open.rests(open.copy(passing = true)))
        assertFalse(open.rests(open.copy(barHidden = true)))
        assertFalse(open.copy(letThrough = true).rests(open.copy(touched = true)))
    }

    @Test fun `a finger that brakes hard isn't taken for one going back`() {
        val h = Heading(6f)
        h.start(900f)
        listOf(350f, 210f, 200f).forEach(h::to)
        assertEquals(0f, h.speed(4_000f), 0f)
        assertEquals(-3_000f, h.speed(-3_000f), 0f)
        // A tremble isn't a turn, a real way back is, and so is setting off again.
        h.to(203f)
        assertEquals(0f, h.speed(4_000f), 0f)
        h.to(260f)
        assertEquals(4_000f, h.speed(4_000f), 0f)
        assertEquals(0f, h.speed(-4_000f), 0f)
        h.to(120f)
        assertEquals(-4_000f, h.speed(-4_000f), 0f)
        // Before it has gone anywhere, what's reported stands.
        h.start(0f)
        h.to(3f)
        assertEquals(-900f, h.speed(-900f), 0f)
    }

    @Test fun `a quick pull that brakes still opens it`() {
        val g = PullGesture(slop = 20f, travelNow = { 1000f }, flick = 900f)
        g.down(500f, 10f)
        g.move(500f, 600f, sideways = false)
        listOf(600f, 900f, 910f).forEach(g::progress)
        assertTrue(g.opens(g.progress(912f), g.speed(-2_000f)))
        // Pulled back up again, it closes.
        g.progress(500f)
        assertFalse(g.opens(g.progress(420f), g.speed(-2_000f)))
    }
}

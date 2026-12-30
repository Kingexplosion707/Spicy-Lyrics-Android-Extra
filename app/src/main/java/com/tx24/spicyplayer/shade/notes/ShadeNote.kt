package com.tx24.spicyplayer.shade.notes

import com.tx24.spicyplayer.shade.NoteOrder
import com.tx24.spicyplayer.shade.lock.LockNotes
import com.tx24.spicyplayer.shade.lock.OnLock

/** The kinds notifications are sorted into, in the order they show. */
enum class NoteKind(val label: String) {
    Now("Happening now"),
    People("People"),
    Mail("Mail"),
    Reminders("Reminders and alarms"),
    Deliveries("Shopping and deliveries"),
    Money("Money"),
    Social("Social"),
    Other("Everything else"),
    Media("News and videos"),
    System("Phone"),
    Quiet("Quiet"),
}

data class NoteMessage(val sender: String?, val text: String, val atMs: Long, val mine: Boolean = false)

/** One of a notification's own buttons; [index] is its place among the notification's actions. */
data class NoteAction(val index: Int, val label: String, val reply: Boolean = false, val choices: List<String> = emptyList())

/** A notification as the control centre shows it: plain values, its pictures kept apart ([NoteArt] on Android). */
data class ShadeNote(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String = "",
    /** The longer text once it's opened out. */
    val longText: String = "",
    val messages: List<NoteMessage> = emptyList(),
    /** What Android names the notification's kind (`Notification.category`), if it says. */
    val category: String? = null,
    /** The app's own kind (`ApplicationInfo.category`), or -1. */
    val appCategory: Int = -1,
    val conversation: Boolean = false,
    /** The app's own bundle, when it makes one. */
    val group: String? = null,
    val summary: Boolean = false,
    val postedAtMs: Long = 0L,
    val silent: Boolean = false,
    val ongoing: Boolean = false,
    val clearable: Boolean = true,
    /** How far along, 0 to 1; under 0 for one that doesn't say, null for none. */
    val progress: Float? = null,
    /** A clock counting from (or down to) this wall time. */
    val chronometerMs: Long? = null,
    val countsDown: Boolean = false,
    val actions: List<NoteAction> = emptyList(),
    /** A login code found in it, to copy with one tap. */
    val code: String? = null,
    /** Android hid what it says from other apps (it does with login codes). */
    val hidden: Boolean = false,
    val color: Int = 0,
    val picture: Boolean = false,
    /** Android ranks it this high: 0 is the top. */
    val rank: Int = Int.MAX_VALUE,
    /** What a locked screen may show of it, and what it says there where that's not everything ([LockNotes]). */
    val onLock: OnLock = OnLock.Private,
    val lockTitle: String? = null,
    val lockText: String? = null,
    /** Shown without the picture of whose it is. */
    val faceless: Boolean = false,
)

/** Notifications from one app (or conversation) shown as one card, the newest first. */
data class NoteStack(val id: String, val app: String, val pkg: String, val notes: List<ShadeNote>) {
    val latest: ShadeNote get() = notes.first()
}

data class NoteSection(val kind: NoteKind?, val title: String, val stacks: List<NoteStack>) {
    val count: Int get() = stacks.sumOf { it.notes.size }
}

/**
 * Sorts notifications into the control centre's sections. Plain Kotlin: what's read off Android
 * is already in [ShadeNote].
 */
object NoteSorter {
    /** Kept on top and turned quiet by the user, by app package. */
    class Rules(val pinned: Set<String> = emptySet(), val quiet: Set<String> = emptySet())

    fun kindOf(note: ShadeNote, rules: Rules = Rules()): NoteKind {
        if (note.pkg in rules.quiet) return NoteKind.Quiet
        val category = note.category
        // Calls, timers, routes and what's under way: always first, even when silent.
        if (category in NOW) return NoteKind.Now
        if (note.ongoing && (note.progress != null || note.chronometerMs != null)) return NoteKind.Now
        if (note.progress != null && !note.silent) return NoteKind.Now
        if (note.silent) return NoteKind.Quiet
        if (note.conversation || category == "msg") return NoteKind.People
        val pkg = note.pkg.lowercase()
        return when {
            category == "email" || MAIL.any { it in pkg } -> NoteKind.Mail
            category in REMINDERS || CALENDARS.any { it in pkg } -> NoteKind.Reminders
            PEOPLE.any { it in pkg } -> NoteKind.People
            DELIVERIES.any { it in pkg } -> NoteKind.Deliveries
            MONEY.any { it in pkg } -> NoteKind.Money
            category == "social" || note.appCategory == APP_SOCIAL || SOCIAL.any { it in pkg } -> NoteKind.Social
            category in MEDIA || note.appCategory in MEDIA_APPS || NEWS.any { it in pkg } -> NoteKind.Media
            category in SYSTEM || pkg == "android" || SYSTEM_APPS.any { pkg.startsWith(it) } -> NoteKind.System
            else -> NoteKind.Other
        }
    }

    fun sort(notes: List<ShadeNote>, order: NoteOrder, rules: Rules = Rules()): List<NoteSection> {
        val shown = withoutEmptySummaries(notes)
        if (shown.isEmpty()) return emptyList()
        return when (order) {
            NoteOrder.Smart -> {
                val byKind = shown.groupBy { kindOf(it, rules) }
                NoteKind.entries.mapNotNull { kind ->
                    byKind[kind]?.let { NoteSection(kind, kind.label, stacks(it, rules)) }
                }
            }
            NoteOrder.App -> {
                val (quiet, loud) = shown.partition { kindOf(it, rules) == NoteKind.Quiet }
                sections(loud, quiet) { stacks(it, rules, byConversation = false) }
            }
            NoteOrder.Time -> {
                val (quiet, loud) = shown.partition { kindOf(it, rules) == NoteKind.Quiet }
                sections(loud, quiet) { list ->
                    list.sortedByDescending { it.postedAtMs }.map { NoteStack(it.key, it.app, it.pkg, listOf(it)) }
                }
            }
        }
    }

    /**
     * [notes] without the ones cleared here ([gone], by key), nor an app's bundle header once all
     * of its bundle is: it would come up as if it were something new.
     */
    fun without(notes: List<ShadeNote>, gone: Set<String>): List<ShadeNote> {
        if (gone.isEmpty()) return notes
        val members = notes.filter { !it.summary && it.group != null }.groupBy { it.pkg to it.group }
        val emptied = members.filterValues { all -> all.all { it.key in gone } }.keys
        return notes.filter { it.key !in gone && !(it.summary && it.clearable && (it.pkg to it.group) in emptied) }
    }

    private fun sections(loud: List<ShadeNote>, quiet: List<ShadeNote>, stack: (List<ShadeNote>) -> List<NoteStack>) = listOfNotNull(
        loud.takeIf { it.isNotEmpty() }?.let { NoteSection(null, "Notifications", stack(it)) },
        quiet.takeIf { it.isNotEmpty() }?.let { NoteSection(NoteKind.Quiet, NoteKind.Quiet.label, stack(it)) },
    )

    /**
     * An app's bundle posts a summary beside its notifications: it only says what they say, so
     * it's left out while they're there, and stands for them when it's all there is.
     */
    private fun withoutEmptySummaries(notes: List<ShadeNote>): List<ShadeNote> {
        val withChildren = notes.filter { !it.summary && it.group != null }.map { it.pkg to it.group }.toSet()
        return notes.filter { note ->
            if (!note.summary) return@filter note.title.isNotBlank() || note.text.isNotBlank() || note.hidden || note.progress != null
            (note.pkg to note.group) !in withChildren && (note.title.isNotBlank() || note.text.isNotBlank())
        }
    }

    /** One card for each app, and for each conversation on its own; pinned apps first, then the newest. */
    private fun stacks(notes: List<ShadeNote>, rules: Rules, byConversation: Boolean = true): List<NoteStack> =
        notes.groupBy { note ->
            // Two calls or two timers are two things going on, not one stack.
            if (note.ongoing) note.key
            else if (byConversation && note.conversation) "${note.pkg}|${note.title}"
            else note.pkg
        }.map { (id, list) ->
            val newest = list.sortedWith(compareByDescending<ShadeNote> { it.postedAtMs }.thenBy { it.rank })
            NoteStack(id, newest.first().app, newest.first().pkg, newest)
        }.sortedWith(
            compareByDescending<NoteStack> { it.pkg in rules.pinned }
                .thenByDescending { it.latest.postedAtMs }
                .thenBy { it.latest.rank },
        )

    private val NOW = setOf("call", "navigation", "stopwatch", "missed_call_ongoing", "workout", "location_sharing")
    private val REMINDERS = setOf("alarm", "event", "reminder", "missed_call")
    private val MEDIA = setOf("recommendation", "promo", "transport")
    private val SYSTEM = setOf("sys", "service", "err", "status")
    private val MAIL = listOf("android.gm", "outlook", "mail", "proton.android")
    private val CALENDARS = listOf("calendar", "deskclock", ".tasks", "todoist", "reminder")
    private val PEOPLE = listOf(
        "whatsapp", "telegram", "discord", "messaging", "signal", "openbubbles", "facebook.orca", "viber",
        ".dialer", "slack", "microsoft.teams", "imessage", "beeper", "textnow",
    )
    private val DELIVERIES = listOf(
        "ubercab", "doordash", "skipthedishes", "instacart", "amazon.mshop", "amazon.avod.shop", "shopify", "canadapost",
        "fedex", "ups.", "aliexpress", "alibaba", "ebay", "bestbuy", "walmart", "shein", "temu", "lyft",
    )
    private val MONEY = listOf("paypal", "bank", "interac", "wealthsimple", "walletnfcrel", "scotia", "cibc", "tdbank", "rbc.", "bmo.", "tangerine", "koho", "wise.")
    private val SOCIAL = listOf("instagram", "twitter", "reddit", "facebook", "snapchat", "tiktok", "musically", "linkedin", "bluesky", "bereal", "threads", "tumblr", "pinterest", "mastodon")
    private val NEWS = listOf("youtube", "news", "magazines", "twitch", "netflix", "crunchyroll", "spotify", "disney")
    private val SYSTEM_APPS = listOf(
        "com.android.", "com.google.android.gms", "com.google.android.permissioncontroller", "com.google.android.apps.wellbeing",
        "com.google.android.packageinstaller", "com.google.android.as", "com.google.android.settings", "com.google.android.apps.safetyhub",
    )
    /** `ApplicationInfo.CATEGORY_*`. */
    private const val APP_SOCIAL = 4
    private val MEDIA_APPS = setOf(1, 2, 5)
}

/** Finds a login code in a message, so it can be copied with one tap. */
object LoginCode {
    private val ABOUT = Regex("""\b(code|otp|passcode|pin|2fa|verification|verify|one[- ]time|security|login|log[- ]in|sign[- ]in|código|kode)\b""", RegexOption.IGNORE_CASE)
    // Digits alone, in two halves (123-456), or letters and digits after a letter-dash as Google sends them (G-123456).
    private val CODE = Regex("""(?<![\d$€£.,/:-])(?:[A-Z]-)?(\d{3}[- ]\d{3}|\d{4,8})(?![\d/%]|[.,:]\d)""")
    private val YEAR = Regex("""(19|20)\d\d""")

    fun find(title: String, text: String): String? {
        val all = "$title $text"
        if (!ABOUT.containsMatchIn(all)) return null
        // The text first: a title is often the sender's own number.
        return sequenceOf(text, title).flatMap { CODE.findAll(it) }
            .map { it.groupValues[1].filter(Char::isDigit) }
            .firstOrNull { it.length != 4 || !YEAR.matches(it) }
    }
}

/** "now", "5m", "3h", "Mon", "12 Dec": how long ago, as short as it goes. */
object NoteAge {
    fun of(postedAtMs: Long, nowMs: Long, day: (Long) -> String): String {
        val minutes = (nowMs - postedAtMs) / 60_000
        return when {
            postedAtMs <= 0L -> ""
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            minutes < 24 * 60 -> "${minutes / 60}h"
            else -> day(postedAtMs)
        }
    }
}

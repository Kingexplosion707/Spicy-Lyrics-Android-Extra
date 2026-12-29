package com.tx24.spicyplayer.lyrics

/**
 * Finds strong language in lyrics, for the setting that hides it. Words are matched whole, so a
 * name or a longer word that happens to contain one is left alone; only [STEMS], which no ordinary
 * word contains, are found inside other words. Words that are strong in one language and ordinary
 * in another (German "dick", Croatian "puta") go by the song they're in ([ordinaryIn]).
 */
object StrongLanguage {
    /** The reader's own words to hide: whole words, starts of words (written "word*") and phrases. */
    class Own private constructor(val words: Set<String>, val starts: List<String>, val phrases: List<String>) {
        val isEmpty: Boolean get() = words.isEmpty() && starts.isEmpty() && phrases.isEmpty()

        companion object {
            /** From words written with commas, semicolons or line breaks between them. */
            fun of(written: String): Own {
                val entries = written.split(',', ';', '\n').map { it.trim().lowercase().replace(SPACES, " ") }.filter(String::isNotEmpty)
                val (phrases, words) = entries.partition { ' ' in it }
                return Own(
                    words.filterNot { it.endsWith('*') }.toSet(),
                    words.filter { it.endsWith('*') }.map { it.trimEnd('*') }.filter(String::isNotEmpty),
                    phrases,
                )
            }
        }
    }

    /** The strong words in [text], as their places in it, in order. [ordinary] are its song's, from [ordinaryIn]. */
    fun find(text: String, ordinary: Set<String>, own: Own): List<IntRange> {
        val found = ArrayList<IntRange>()
        val lower = text.lowercase()
        // A letter whose small form is longer moves everything after it: such text is matched as it is.
        val plain = if (lower.length == text.length) lower else text
        var i = 0
        while (i < plain.length) {
            if (!plain[i].inWord()) { i++; continue }
            var end = i + 1
            while (end < plain.length && plain[end].inWord()) end++
            if (strong(plain.substring(i, end), ordinary, own)) found += i until end
            i = end
        }
        if (plain.any { it in '\u4E00'..'\u9FFF' || it in '\uAC00'..'\uD7A3' }) UNSPACED.forEach { found.addAll(plain.places(it)) }
        own.phrases.forEach { phrase ->
            found += plain.places(phrase).filter { !(plain.getOrNull(it.first - 1)?.inWord() ?: false) && !(plain.getOrNull(it.last + 1)?.inWord() ?: false) }
        }
        return if (found.size < 2) found else found.sortedBy { it.first }
    }

    /** The words listed here that are ordinary ones in the song made of [texts], going by its language. */
    fun ordinaryIn(texts: Sequence<String>): Set<String> = buildSet {
        if (!looksEnglish(texts)) addAll(ENGLISH_ONLY)
        for ((letters, words) in ORDINARY_WITH) if (texts.any { text -> text.any { it.lowercaseChar() in letters } }) addAll(words)
    }

    /** Whether [texts] read as English, going by its most ordinary words. */
    private fun looksEnglish(texts: Sequence<String>): Boolean {
        var words = 0
        var english = 0
        for (text in texts) {
            for (word in text.lowercase().split(NOT_LETTERS)) {
                if (word.isEmpty()) continue
                words++
                if (word in ENGLISH) english++
            }
        }
        return english > 0 && english >= words * ENGLISH_SHARE
    }

    private fun strong(word: String, ordinary: Set<String>, own: Own): Boolean {
        if (listed(word, ordinary, own)) return true
        // Drawn out as it's sung: "shiiiit" is looked up as "shit", "assss" as "ass".
        if (!word.hasRunOf(3)) return false
        return listed(word.squeezed(1), ordinary, own) || listed(word.squeezed(2), ordinary, own)
    }

    private fun listed(word: String, ordinary: Set<String>, own: Own): Boolean =
        ((word in WORDS || word in ENGLISH_ONLY) && word !in ordinary) || word in own.words ||
            (STEMS.any { it in word } && NOT_THESE.none { it in word }) ||
            STARTS.any(word::startsWith) || own.starts.any(word::startsWith)

    private fun Char.inWord() = isLetterOrDigit() || category == CharCategory.NON_SPACING_MARK

    private fun String.places(part: String): List<IntRange> = buildList {
        var at = this@places.indexOf(part)
        while (at >= 0) {
            add(at until at + part.length)
            at = this@places.indexOf(part, at + part.length)
        }
    }

    private fun String.hasRunOf(length: Int): Boolean {
        var run = 1
        for (i in 1 until this.length) {
            run = if (this[i] == this[i - 1]) run + 1 else 1
            if (run >= length) return true
        }
        return false
    }

    /** With every run of three or more of a letter cut to [keep]. */
    private fun String.squeezed(keep: Int): String {
        val out = StringBuilder(length)
        var i = 0
        while (i < length) {
            var end = i + 1
            while (end < length && this[end] == this[i]) end++
            repeat(if (end - i >= 3) keep else end - i) { out.append(this[i]) }
            i = end
        }
        return out.toString()
    }

    private val SPACES = Regex("\\s+")
    private val NOT_LETTERS = Regex("[^\\p{L}]+")

    /** Everyday English words that aren't words of the other languages here. */
    private val ENGLISH = setOf("the", "you", "and", "my", "your", "with", "this", "that", "what", "they", "she", "don", "it", "ain", "is")
    private const val ENGLISH_SHARE = 0.08

    /** Found anywhere in a word. */
    private val STEMS = listOf(
        "fuck", "phuck", "bitch", "nigga", "nigger", "faggot", "bullshit", "cocksuck", "asshole", "arsehole", "blowjob", "handjob",
        "scheiß", "scheiss", "fotze", "hurensohn", "hurensöhn", "arschloch", "arschlöch",
        "cazz", "vaffanc", "hijueput", "hijoput", "chingad", "gilipoll", "caralho", "encul", "connard", "connass",
        "kurw", "pierdol", "pierdal", "pojeb",
    )
    private val NOT_THESE = listOf("snigger")

    /** Found at a word's start. */
    private val STARTS = listOf(
        "хуй", "хуя", "хуе", "хуё", "нахуй", "нахуя", "похуй", "похую", "охуе", "охуи", "пизд", "распизд", "спизд", "блят", "бляд",
        "ебат", "ебан", "ебал", "ебё", "ебёт", "ёбан", "заеб", "заёб", "наеб", "выеб", "уеб", "проеб", "разъеб", "съеб", "отъеб",
        "мудак", "мудил", "гандон", "пидор", "пидар", "шлюх",
    )

    private val WORDS = setOf(
        // English
        "shit", "shits", "shitty", "shittin", "shitting", "shitted", "shithead", "shitheads", "shithole", "shitless", "shitload", "shitshow",
        "shitface", "shitfaced", "horseshit", "dipshit", "dipshits", "apeshit", "batshit", "chickenshit", "dogshit", "dumbass", "dumbasses",
        "badass", "badasses", "jackass", "jackasses", "smartass", "fatass", "punkass", "asshat", "asswipe", "dickhead", "dickheads",
        "pussy", "pussies", "niggas", "niggaz", "nigguh", "wanker", "wankers", "twat", "twats", "whore", "whores", "slutty", "titties", "titty",
        "jizz", "cumshot", "cunt", "cunts", "cunty", "tranny", "trannies", "wetback", "wetbacks",
        // Spanish and Portuguese
        "puta", "putas", "puto", "putos", "putita", "putitas", "mierda", "mierdas", "joder", "jodido", "jodida", "coño", "cabrón", "cabron",
        "cabrona", "cabrones", "cabronas", "pendejo", "pendeja", "pendejos", "pendejas", "verga", "vergas", "chinga", "chingar", "chingas",
        "chingan", "chingón", "chingon", "chingona", "chingones", "culero", "culera", "culeros", "culo", "culos", "pinche", "pinches",
        "maricón", "maricon", "maricones", "carajo", "cojones", "follar", "follando", "mamahuevo", "mamabicho",
        "porra", "foda", "fodas", "foder", "fodendo", "fodido", "fodida", "fode", "buceta", "bucetas", "viado", "viados", "piroca", "cuzão",
        "arrombado", "merda", "merdas", "putaria",
        // French and Italian
        "putain", "putains", "pute", "putes", "merde", "merdes", "salope", "salopes", "nique", "niquer", "niqué", "niquent", "niquez",
        "couilles", "pédé", "pédés", "fdp",
        "fanculo", "stronzo", "stronza", "stronzi", "stronze", "minchia", "puttana", "puttane", "coglione", "coglioni", "fottuto", "fottuta",
        "fottuti", "fottere",
        // German and Dutch
        "fick", "ficken", "ficke", "fickt", "fickst", "fickte", "gefickt", "ficker", "mutterficker", "hure", "schlampe", "schlampen", "wichser",
        "nutte", "nutten", "schwuchtel", "kut", "klootzak", "klootzakken", "godverdomme", "hoer", "hoeren", "neuken",
        // Polish, Russian and Turkish
        "chuj", "chuja", "chujowy", "chujowo", "jebać", "jebac", "jebany", "jebana", "jebane", "jebani", "pizda", "pizdy",
        "бля", "сука", "суки", "суке", "суку", "сукин", "ебу", "ебет", "ебёт", "хую",
        "siktir", "sikerim", "sikeyim", "sikik", "orospu", "orospular", "amk", "amına", "yarrak", "piç", "piçler", "ibne",
    )

    /** Strong in English, ordinary words somewhere else. */
    private val ENGLISH_ONLY = setOf(
        "ass", "asses", "dick", "dicks", "cock", "cocks", "fag", "fags", "slut", "sluts", "hoe", "hoes", "cum", "cums", "cumming", "cummin",
        "retard", "retards", "retarded", "tits", "wank", "spic", "spics", "kike", "kikes",
    )

    /** Words that are ordinary in songs written with these letters, which the languages they're strong in don't have. */
    private val ORDINARY_WITH = listOf(
        // Swedish "fick" is "got", Norwegian "puta" the pillow, Croatian and Serbian "puta" "times".
        "åčćđšž" to setOf("fick", "puta", "putas", "pute"),
        // In Portugal a "puto" is a boy.
        "ãõ" to setOf("puto", "putos"),
    )

    /** Written without spaces between words, so found anywhere. */
    private val UNSPACED = listOf(
        "씨발", "씨팔", "시발", "개새끼", "병신", "좆", "지랄",
        "他妈的", "他媽的", "操你", "傻逼", "傻屄", "草泥马", "草泥馬", "狗娘养", "狗娘養",
    )
}

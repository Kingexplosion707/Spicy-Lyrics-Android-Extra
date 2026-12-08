package com.tx24.spicyplayer.haptics.heard

import com.tx24.spicyplayer.network.data.TrackNameCleaner
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** YouTube said no (a 429, a captcha, a 403): stop asking it for a while. */
class YouTubeRefused(message: String) : IOException(message)

/**
 * Finds a song's official audio on YouTube Music and downloads it.
 *
 * YouTube Music's Songs results are the label-delivered tracks (the "Topic" uploads, "Provided to
 * YouTube by …"): the same master the streaming services carry, without a music video's intro,
 * scenes or cuts. Only a result whose length is within [DURATION_SLACK_MS] of the song's is taken,
 * and its title and artist must match.
 */
class OfficialAudio(private val client: OkHttpClient) {
    /** A found track: its page, and the audio stream to fetch. */
    class Found(val pageUrl: String, val audioUrl: String, val userAgent: String, val bitrate: Int, val durationMs: Long, val contentLength: Long)

    init {
        ensureInit(client)
    }

    /**
     * The official audio of [title] by [artist], about [durationMs] long, or null when YouTube
     * Music has nothing that fits. Throws [YouTubeRefused] when YouTube refuses.
     */
    fun find(title: String, artist: String, durationMs: Long): Found? {
        val names = TrackNameCleaner.clean(title, artist)
        val wantTitle = normalise(names.title)
        val wantArtist = normalise(names.artist)
        fun fits(name: String, by: String, seconds: Long): Boolean {
            val lengthOk = durationMs <= 0 || seconds <= 0 || abs(seconds * 1000 - durationMs) <= DURATION_SLACK_MS
            val itemTitle = normalise(name)
            val itemArtist = normalise(by.removeSuffix(" - Topic"))
            val titleOk = itemTitle.isNotEmpty() && (itemTitle.contains(wantTitle) || wantTitle.contains(itemTitle))
            val firstWord = wantArtist.substringBefore(' ')
            val artistOk = itemArtist.isEmpty() || itemArtist.contains(firstWord) || wantArtist.contains(itemArtist) ||
                itemTitle.contains(firstWord)
            // An artist credited under another name (C418 as Daniel Rosenfeld) still counts at the exact length.
            val exactLength = durationMs > 0 && seconds > 0 && abs(seconds * 1000 - durationMs) <= VIDEO_SLACK_MS
            return lengthOk && titleOk && (artistOk || exactLength || seconds <= 0) && !looksLikeAnotherVersion(name, names.title)
        }
        val candidates = musicSearch("${names.artist} ${names.title}")
        // The label's own audio track first; the official video only when it's the song's exact length
        // (lining it up with the analysis then catches any intro or scenes added to it).
        val pick = candidates.firstOrNull { it.type == TRACK && fits(it.title, it.artist, it.seconds) }
            ?: candidates.firstOrNull { it.type == VIDEO && fits(it.title, it.artist, it.seconds) &&
                (durationMs <= 0 || it.seconds <= 0 || abs(it.seconds * 1000 - durationMs) <= VIDEO_SLACK_MS) }
            ?: return null
        val pageUrl = "https://www.youtube.com/watch?v=${pick.videoId}"
        val slack = if (pick.type == TRACK) DURATION_SLACK_MS else VIDEO_SLACK_MS
        return streamOf(pageUrl)?.takeIf { durationMs <= 0 || it.durationMs <= 0 || abs(it.durationMs - durationMs) <= slack }
    }

    private class Candidate(val videoId: String, val title: String, val artist: String, val seconds: Long, val type: String)

    /**
     * YouTube Music's search for [query]: its songs (the label-delivered audio tracks) and
     * official videos, in its order, with their artist and length.
     */
    private fun musicSearch(query: String): List<Candidate> {
        val body = com.google.gson.JsonObject().apply {
            add("context", com.google.gson.JsonObject().apply {
                add("client", com.google.gson.JsonObject().apply {
                    addProperty("clientName", "WEB_REMIX")
                    addProperty("clientVersion", MUSIC_CLIENT_VERSION)
                    addProperty("hl", "en")
                })
            })
            addProperty("query", query)
        }.toString()
        val request = okhttp3.Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("User-Agent", USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val json = client.newCall(request).execute().use { response ->
            if (response.code == 429 || response.code == 403) throw YouTubeRefused("search ${response.code}")
            if (!response.isSuccessful) return emptyList()
            com.google.gson.JsonParser.parseString(response.body.string())
        }
        val out = ArrayList<Candidate>()
        walk(json) { key, node ->
            when (key) {
                "musicResponsiveListItemRenderer" -> listItem(node)?.let { out += it }
                "musicCardShelfRenderer" -> card(node)?.let { out += it }
            }
        }
        return out.distinctBy { it.videoId }
    }

    private fun listItem(node: com.google.gson.JsonObject): Candidate? {
        val type = videoType(node) ?: return null
        val columns = node.getAsJsonArray("flexColumns") ?: return null
        fun runs(i: Int): List<String> = columns.takeIf { i < it.size() }?.get(i)?.asJsonObject
            ?.getAsJsonObject("musicResponsiveListItemFlexColumnRenderer")?.getAsJsonObject("text")
            ?.getAsJsonArray("runs")?.mapNotNull { it.asJsonObject.get("text")?.asString }.orEmpty()
        val title = runs(0).joinToString("")
        val details = runs(1).filter { it != " • " && it.isNotBlank() }
        val videoId = node.getAsJsonObject("playlistItemData")?.get("videoId")?.asString ?: firstVideoId(node) ?: return null
        val seconds = details.lastOrNull { DURATION.matches(it) }?.let(::seconds) ?: 0L
        val artist = details.firstOrNull { it != "Song" && it != "Video" && !DURATION.matches(it) }.orEmpty()
        return Candidate(videoId, title, artist, seconds, type)
    }

    private fun card(node: com.google.gson.JsonObject): Candidate? {
        val type = videoType(node) ?: return null
        val titleRuns = node.getAsJsonObject("title")?.getAsJsonArray("runs") ?: return null
        val title = titleRuns.joinToString("") { it.asJsonObject.get("text")?.asString.orEmpty() }
        val details = node.getAsJsonObject("subtitle")?.getAsJsonArray("runs")
            ?.mapNotNull { it.asJsonObject.get("text")?.asString }?.filter { it != " • " && it.isNotBlank() }.orEmpty()
        val videoId = firstVideoId(titleRuns.get(0).asJsonObject) ?: return null
        val seconds = details.lastOrNull { DURATION.matches(it) }?.let(::seconds) ?: 0L
        val artist = details.firstOrNull { it != "Song" && it != "Video" && !DURATION.matches(it) }.orEmpty()
        return Candidate(videoId, title, artist, seconds, type)
    }

    /** The item's kind: [TRACK] for a label's audio track, [VIDEO] for an official video, null for anything else. */
    private fun videoType(node: com.google.gson.JsonElement): String? {
        var found: String? = null
        walk(node) { _, o ->
            o.get("musicVideoType")?.asString?.let { if (found == null) found = it }
        }
        return when (found) {
            "MUSIC_VIDEO_TYPE_ATV" -> TRACK
            "MUSIC_VIDEO_TYPE_OMV" -> VIDEO
            else -> null
        }
    }

    private fun firstVideoId(node: com.google.gson.JsonElement): String? {
        var found: String? = null
        walk(node) { key, o -> if (found == null && key == "watchEndpoint") found = o.get("videoId")?.asString }
        return found
    }

    private fun walk(node: com.google.gson.JsonElement, visit: (String, com.google.gson.JsonObject) -> Unit) {
        when {
            node.isJsonObject -> for ((k, v) in node.asJsonObject.entrySet()) {
                if (v.isJsonObject) visit(k, v.asJsonObject)
                walk(v, visit)
            }
            node.isJsonArray -> node.asJsonArray.forEach { walk(it, visit) }
        }
    }

    private fun seconds(text: String): Long = text.split(':').fold(0L) { acc, part -> acc * 60 + (part.toLongOrNull() ?: 0L) }

    private fun streamOf(pageUrl: String): Found? {
        val info = refusing { StreamInfo.getInfo(ServiceList.YouTube, pageUrl) }
        // The smallest plain audio stream: about 1.5 MB a song, plenty to hear the hits in.
        val stream = info.audioStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.content.isNotBlank() }
            .filter { it.format == MediaFormat.M4A || it.format == MediaFormat.WEBMA_OPUS || it.format == MediaFormat.WEBMA }
            // Original language only, never a dubbed track.
            .filter { it.audioTrackType == null || it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL }
            .minWithOrNull(compareBy({ if (it.averageBitrate > 0) it.averageBitrate else Int.MAX_VALUE }, { if (it.format == MediaFormat.M4A) 0 else 1 }))
            ?: return null
        val agent = if (YoutubeParsingHelper.isVisionOsStreamingUrl(stream.content)) YoutubeParsingHelper.getVisionOsUserAgent(null) else USER_AGENT
        val length = Regex("[?&]clen=(\\d+)").find(stream.content)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        return Found(pageUrl, stream.content, agent, stream.averageBitrate, info.duration * 1000, length)
    }

    /**
     * Downloads [found]'s audio to [into] in ranged pieces; false when it couldn't be had whole.
     * The range goes as a header, or (when the stream turns that down) in the address, as
     * YouTube's own players ask for it. Throws [YouTubeRefused] on a 429.
     */
    fun download(found: Found, into: File): Boolean =
        download(found, into, inAddress = false) || download(found, into, inAddress = true)

    private fun download(found: Found, into: File, inAddress: Boolean): Boolean {
        into.outputStream().use { out ->
            var at = 0L
            var total = -1L
            while (total < 0 || at < total) {
                val end = if (total > 0) minOf(at + CHUNK_BYTES, total) - 1 else at + CHUNK_BYTES - 1
                val builder = okhttp3.Request.Builder().header("User-Agent", found.userAgent)
                if (inAddress) builder.url("${found.audioUrl}&range=$at-$end")
                else builder.url(found.audioUrl).header("Range", "bytes=$at-$end")
                client.newCall(builder.build()).execute().use { response ->
                    if (response.code == 429) throw YouTubeRefused("audio 429")
                    if (response.code != 206 && response.code != 200) return false
                    val body = response.body
                    val range = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                    total = when {
                        range != null -> range
                        // A whole file for a ranged ask in the address: its total comes from the stream's length.
                        inAddress -> found.contentLength.takeIf { it > 0 } ?: return false
                        response.code == 200 -> body.contentLength()
                        else -> return false
                    }
                    if (total <= 0 || total > MAX_BYTES) return false
                    val got = body.byteStream().use { it.copyTo(out) }
                    if (got <= 0) return false
                    at += got
                    if (response.code == 200 && !inAddress) return at > 0
                }
            }
        }
        return true
    }

    private inline fun <T> refusing(block: () -> T): T = try {
        block()
    } catch (e: ReCaptchaException) {
        throw YouTubeRefused("captcha")
    }

    companion object {
        private const val DURATION_SLACK_MS = 2_500L
        /** An official video counts only within this much of the song's length. */
        private const val VIDEO_SLACK_MS = 1_500L
        private const val MUSIC_CLIENT_VERSION = "1.20251201.01.00"
        private const val TRACK = "track"
        private const val VIDEO = "video"
        private val DURATION = Regex("\\d{1,2}(:\\d{2}){1,2}")
        private const val CHUNK_BYTES = 1L shl 20
        /** Nothing a song's smallest audio stream comes near; longer is a mix or a mistake. */
        private const val MAX_BYTES = 25L shl 20
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        @Volatile private var initialised = false

        private fun ensureInit(client: OkHttpClient) {
            if (initialised) return
            synchronized(this) {
                if (initialised) return
                NewPipe.init(HttpDownloader(client))
                initialised = true
            }
        }

        private fun normalise(text: String): String =
            Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()

        /** A live take, a remix, a sped-up or instrumental version the song itself isn't. */
        private fun looksLikeAnotherVersion(found: String, wanted: String): Boolean {
            val words = listOf("live", "remix", "sped up", "slowed", "instrumental", "karaoke", "acoustic", "cover", "nightcore", "8d")
            val f = found.lowercase(Locale.ROOT)
            val w = wanted.lowercase(Locale.ROOT)
            return words.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(f) && !Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(w) }
        }
    }

    /** NewPipe's requests, over the app's OkHttp. */
    private class HttpDownloader(client: OkHttpClient) : Downloader() {
        private val http = client.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()

        override fun execute(request: Request): Response {
            val data = request.dataToSend()
            val body = when {
                data != null -> data.toRequestBody()
                request.httpMethod() == "POST" -> ByteArray(0).toRequestBody()
                else -> null
            }
            val builder = okhttp3.Request.Builder()
                .method(request.httpMethod(), body)
                .url(request.url())
                .header("User-Agent", USER_AGENT)
            for ((name, values) in request.headers()) {
                builder.removeHeader(name)
                values.forEach { builder.addHeader(name, it) }
            }
            http.newCall(builder.build()).execute().use { response ->
                if (response.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                return Response(response.code, response.message, response.headers.toMultimap(), response.body.string(), response.request.url.toString())
            }
        }
    }
}

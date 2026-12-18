// SPDX-License-Identifier: GPL-3.0-only
// Adapted from cashhwocky/AlexLMPRevived custom/YtMusicBridge.kt at f40827f (Dec 2026).
package dev.overridemusic

import android.net.Uri
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.GZIPInputStream
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Revived's search filters and progressive streams, wired directly to Media3. */
internal object YtMusicBridge {
    private const val MAX_CHUNK_RETRIES = 3
    private const val CHUNK_SIZE = 1024L * 1024
    private val downloader = HttpDownloader()
    @Volatile private var initialized = false
    @Volatile var preference = StreamQuality.Best
    @Volatile private var signedIn = false
    private val verification = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun needsLogin(id: String): Boolean = id in verification && !signedIn

    fun session(connected: Boolean) {
        if (connected != signedIn) {
            signedIn = connected
            cache.clear()
            openedFormats.clear()
            verification.clear()
        }
    }

    private val resolveLocks = Array(16) { Any() }
    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Resolved>(96, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Resolved>?) = size > 96
        }
    )
    private const val DEFAULT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

    private data class Resolved(
        val url: String,
        val userAgent: String,
        val mimeType: String,
        val contentLength: Long,
        val expiresAtMs: Long,
        val mode: StreamQuality,
        val bitrate: Int,
        val formatId: String?,
    )

    private val openedFormats = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(96, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 96
        }
    )

    @androidx.annotation.VisibleForTesting
    internal fun localTestStream(id: String, url: String, size: Int, mode: StreamQuality, kbps: Int) {
        check(BuildConfig.DEBUG && url.startsWith("http://127.0.0.1:") && id.startsWith("testAudio"))
        cache["$id:$mode"] = Resolved(url, DEFAULT_UA, "audio/wav", size.toLong(), Long.MAX_VALUE,
            mode, kbps, "pcm")
    }

    fun invalidate(id: String) {
        for (mode in StreamQuality.entries) {
            cache.remove("$id:$mode")
            openedFormats.remove("$id:$mode")
        }
    }

    fun quality(id: String) = openedFormats["$id:$preference"]

    private fun describeStream(stream: Resolved): String {
        val codec = when (stream.mimeType) {
            "audio/webm" -> "WebM"
            "audio/mp4" -> "M4A"
            else -> stream.mimeType.substringAfter("/")
        }
        return if (stream.bitrate > 0) "$codec · ${stream.bitrate} kbps" else codec
    }

    private fun describe(e: Throwable): String {
        val parts = ArrayList<String>()
        var cur: Throwable? = e
        var depth = 0
        while (depth < 4) {
            val c = cur ?: break
            parts.add("${c.javaClass.simpleName}: ${c.message ?: ""}")
            val next = c.cause
            cur = if (next === c) null else next
            depth++
        }
        return parts.joinToString(" <- ").take(600)
    }

    // ── NewPipeExtractor ────────────────────────────────────────────────────

    private fun ensureInit() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val locale = Locale.getDefault()
            val country = locale.country.takeIf { it.length == 2 } ?: "US"
            val language = locale.language.takeIf { it.isNotEmpty() } ?: "en"
            NewPipe.init(downloader, Localization(language, country), ContentCountry(country))
            initialized = true
        }
    }

    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val VIDEO_ID_IN_URL = Regex("[?&]v=([A-Za-z0-9_-]{11})")

    /**
     * Tries YouTube Music's song search first. If that endpoint fails, falls back to
     * regular YouTube video search so the user still gets results. If both fail,
     * the error contains both causes so we can see what went wrong.
     */
    fun search(query: String): List<Map<String, Any?>> {
        ensureInit()
        val musicError = try {
            return searchWith(query, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
        } catch (e: Throwable) {
            e
        }
        try {
            return searchWith(query, YoutubeSearchQueryHandlerFactory.VIDEOS)
        } catch (e: Throwable) {
            throw IOException(
                "music: ${describe(musicError)} | videos: ${describe(e)}",
                e,
            )
        }
    }

    private fun searchWith(query: String, filter: String): List<Map<String, Any?>> {
        val extractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(filter),
            "",
        )
        extractor.fetchPage()
        val out = ArrayList<Map<String, Any?>>()
        for (item in extractor.initialPage.items) {
            if (item !is StreamInfoItem) continue
            val id = VIDEO_ID_IN_URL.find(item.url)?.groupValues?.get(1) ?: continue
            val thumb = item.thumbnails.maxByOrNull { it.height }?.url
            out.add(
                mapOf(
                    "videoId" to id,
                    "title" to (item.name ?: ""),
                    "artist" to (item.uploaderName ?: ""),
                    "durationSeconds" to item.duration.coerceAtLeast(0).toInt(),
                    "thumbnail" to upscaleThumb(thumb),
                )
            )
            if (out.size >= 25) break
        }
        return out
    }

    /**
     * Regular YouTube video search (music videos, live performances, covers,
     * remixes...). Live streams are skipped since they can't be played as songs.
     */
    fun searchVideos(query: String): List<Map<String, Any?>> {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.VIDEOS),
            "",
        )
        extractor.fetchPage()
        val out = ArrayList<Map<String, Any?>>()
        for (item in extractor.initialPage.items) {
            if (item !is StreamInfoItem) continue
            if (item.duration <= 0) continue // live or unknown length
            val id = VIDEO_ID_IN_URL.find(item.url)?.groupValues?.get(1) ?: continue
            out.add(
                mapOf(
                    "videoId" to id,
                    "title" to (item.name ?: ""),
                    "artist" to cleanArtist(item.uploaderName),
                    "durationSeconds" to item.duration.toInt(),
                    // Video thumbnails are 16:9 (not square like song art).
                    "thumbnail" to "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                    "views" to item.viewCount,
                    "uploaded" to item.textualUploadDate,
                )
            )
            if (out.size >= 30) break
        }
        return out
    }

    /** YT Music song thumbnails are tiny (60–120px); ask Google's image server for 544px. */
    private fun upscaleThumb(url: String?): String? {
        if (url == null) return null
        return url.replace(Regex("=w\\d+-h\\d+[^&?/]*$"), "=w544-h544-l90-rj")
    }

    // ── Artists & albums ────────────────────────────────────────────────────

    private fun cleanArtist(name: String?): String =
        (name ?: "").removeSuffix(" - Topic").trim()

    private fun songMap(item: StreamInfoItem, fallbackArtist: String? = null, fallbackThumb: String? = null): Map<String, Any?>? {
        val id = VIDEO_ID_IN_URL.find(item.url)?.groupValues?.get(1) ?: return null
        val artist = cleanArtist(item.uploaderName).ifEmpty { fallbackArtist ?: "" }
        return mapOf(
            "videoId" to id,
            "title" to (item.name ?: ""),
            "artist" to artist,
            "durationSeconds" to item.duration.coerceAtLeast(0).toInt(),
            "thumbnail" to (fallbackThumb ?: upscaleThumb(item.thumbnails.maxByOrNull { it.height }?.url)),
        )
    }

    fun searchArtists(query: String): List<Map<String, Any?>> {
        ensureInit()
        val ex = ServiceList.YouTube.getSearchExtractor(
            query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS), "",
        )
        ex.fetchPage()
        return ex.initialPage.items.filterIsInstance<ChannelInfoItem>().take(12).map {
            mapOf(
                "url" to it.url,
                "name" to (it.name ?: ""),
                "thumbnail" to upscaleThumb(it.thumbnails.maxByOrNull { t -> t.height }?.url),
                "subscribers" to it.subscriberCount,
            )
        }
    }

    private fun albumItemMap(it: PlaylistInfoItem): Map<String, Any?> = mapOf(
        "url" to it.url,
        "title" to (it.name ?: ""),
        "artist" to cleanArtist(it.uploaderName),
        "thumbnail" to upscaleThumb(it.thumbnails.maxByOrNull { t -> t.height }?.url),
        "trackCount" to it.streamCount,
    )

    fun searchAlbums(query: String): List<Map<String, Any?>> {
        ensureInit()
        val ex = ServiceList.YouTube.getSearchExtractor(
            query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS), "",
        )
        ex.fetchPage()
        return ex.initialPage.items.filterIsInstance<PlaylistInfoItem>().take(15).map { albumItemMap(it) }
    }
    /** Playlists on YouTube Music (YouTube's own and community ones), e.g. "90s rock". */
    fun searchPlaylists(query: String): List<Map<String, Any?>> {
        ensureInit()
        val ex = ServiceList.YouTube.getSearchExtractor(
            query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS), "",
        )
        ex.fetchPage()
        return ex.initialPage.items.filterIsInstance<PlaylistInfoItem>().mapNotNull {
            val id = Regex("[?&]list=([A-Za-z0-9_-]+)").find(it.url ?: "")?.groupValues?.get(1)
                ?: return@mapNotNull null
            mapOf(
                "playlistId" to id,
                "title" to (it.name ?: ""),
                "owner" to cleanArtist(it.uploaderName),
                "trackCount" to it.streamCount,
                "thumbnail" to upscaleThumb(it.thumbnails.maxByOrNull { t -> t.height }?.url),
            )
        }.take(20)
    }

    /** YT Music album links are playlists; the regular YouTube playlist page parses most reliably. */
    private fun normalizePlaylistUrl(url: String): String {
        val list = Regex("[?&]list=([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1)
        return if (list != null) "https://www.youtube.com/playlist?list=$list" else url
    }

    fun album(url: String): Map<String, Any?> {
        ensureInit()
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, normalizePlaylistUrl(url))
        val cover = upscaleThumb(info.thumbnails.maxByOrNull { it.height }?.url)
        val artist = cleanArtist(info.uploaderName)
        val tracks = info.relatedItems.mapNotNull { songMap(it, artist, cover) }
        return mapOf(
            "title" to (info.name ?: "").removePrefix("Album - ").trim(),
            "artist" to artist,
            "thumbnail" to cover,
            "tracks" to tracks,
        )
    }

    private fun resolveForAccount(videoId: String, mode: StreamQuality): Resolved {
        val timestamp = runCatching { YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId) }.getOrNull()
        val (formats, ua) = Account.player(videoId, timestamp)
        val audio = (0 until formats.length()).mapNotNull { formats.optJSONObject(it) }
            .filter { it.optString("mimeType").startsWith("audio/") && it.optInt("bitrate") > 0 }
        for (f in mode.rank(audio) { StreamQuality.kbps(it.optInt("bitrate")) }) {
            var address = f.optString("url")
            if (address.isBlank()) {
                val query = Uri.parse("https://music.youtube.com/?" + f.optString("signatureCipher"))
                val signature = query.getQueryParameter("s") ?: continue
                val base = query.getQueryParameter("url") ?: continue
                val sp = query.getQueryParameter("sp") ?: "sig"
                val sig = YoutubeJavaScriptPlayerManager.deobfuscateSignature(videoId,signature)
                address = "$base&$sp=" + Uri.encode(sig)
            }
            if (!address.startsWith("https://")) continue
            address = YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId,address)
            val uri = Uri.parse(address)
            val expiry = uri.getQueryParameter("expire")?.toLongOrNull()?.let { it*1000L-300_000L }
            return Resolved(address,ua,f.optString("mimeType").substringBefore(';'),
                f.optString("contentLength").toLongOrNull() ?: -1L,
                expiry ?: (System.currentTimeMillis()+3600_000L),mode,f.optInt("bitrate")/1000,
                f.optString("itag"))
        }
        throw IOException("No audio stream available for this account")
    }

    private fun resolve(videoId: String, force: Boolean, mode: StreamQuality): Resolved {
        require(VIDEO_ID.matches(videoId))
        val key = "$videoId:$mode"
        if (!force) cache[key]?.let { if (System.currentTimeMillis() < it.expiresAtMs) return it }
        val lock = resolveLocks[key.hashCode() and 15]
        synchronized(lock) {
            if (!force) cache[key]?.let { if (System.currentTimeMillis() < it.expiresAtMs) return it }
            ensureInit()
            verification.remove(videoId)
            downloader.startRecordingPlayerAgents()
            val info: StreamInfo
            val agents: List<String>
            try {
                info = StreamInfo.getInfo(
                    ServiceList.YouTube,
                    "https://music.youtube.com/watch?v=$videoId",
                )
            } catch (failure: Exception) {
                val requiresSession = generateSequence<Throwable>(failure) { it.cause }.take(6).any {
                    it.javaClass.simpleName == "SignInConfirmNotBotException" ||
                        it.message?.contains("LOGIN_REQUIRED") == true
                }
                if (!requiresSession) throw failure
                if (!signedIn) {
                    verification.add(videoId)
                    throw failure
                }
                val accountStream = resolveForAccount(videoId, mode)
                if (!signedIn) throw IOException("Signed out")
                cache[key] = accountStream
                return accountStream
            } finally {
                agents = downloader.stopRecordingPlayerAgents()
            }

            val playable = info.audioStreams
                .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.content.isNotBlank() }
            val best = mode.rank(playable.sortedByDescending { it.format == MediaFormat.M4A }) {
                StreamQuality.kbps(it.bitrate, it.averageBitrate)
            }.firstOrNull()
                ?: throw IOException("No playable audio stream for $videoId")

            val url = best.content
            val uri = Uri.parse(url)
            val expireSec = uri.getQueryParameter("expire")?.toLongOrNull()
            val expiresAt = if (expireSec != null) {
                expireSec * 1000 - 5 * 60 * 1000 // refresh 5 minutes early
            } else {
                System.currentTimeMillis() + 60 * 60 * 1000
            }
            val mime = when (best.format) {
                MediaFormat.M4A -> "audio/mp4"
                MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> "audio/webm"
                else -> uri.getQueryParameter("mime") ?: "audio/mp4"
            }
            val resolved = Resolved(
                url = url,
                userAgent = pickUserAgent(uri.getQueryParameter("c"), agents),
                mimeType = mime,
                contentLength = uri.getQueryParameter("clen")?.toLongOrNull() ?: -1L,
                expiresAtMs = expiresAt,
                mode = mode,
                bitrate = StreamQuality.kbps(best.bitrate, best.averageBitrate),
                formatId = uri.getQueryParameter("itag"),
            )
            cache[key] = resolved
            return resolved
        }
    }

    /**
     * googlevideo URLs carry `c=<CLIENT>`; YouTube expects the same User-Agent the
     * extractor used when it asked for that client's player response.
     */
    private fun pickUserAgent(client: String?, agents: List<String>): String {
        val c = (client ?: "").uppercase(Locale.ROOT)
        fun find(pred: (String) -> Boolean) = agents.lastOrNull(pred)
        val match = when {
            c.contains("VR") -> find { it.contains("vr", true) || it.contains("oculus", true) }
            c.startsWith("IOS") -> find { it.contains("iPhone") || it.contains("iOS") || it.contains("ios.youtube") }
            c.startsWith("ANDROID") -> find { it.contains("android", true) }
            c.startsWith("TV") -> find { it.contains("Cobalt") || it.contains("SMART-TV", true) || it.contains("TV;") }
            c.startsWith("WEB") || c.startsWith("MWEB") -> find { it.startsWith("Mozilla/") }
            else -> null
        }
        return match ?: agents.lastOrNull() ?: DEFAULT_UA
    }

    // ── HTTP downloader used by NewPipeExtractor ────────────────────────────

    private class HttpDownloader : Downloader() {
        private val recorder = ThreadLocal<MutableList<String>?>()

        fun startRecordingPlayerAgents() = recorder.set(ArrayList())
        fun stopRecordingPlayerAgents(): List<String> {
            val list = recorder.get() ?: emptyList<String>()
            recorder.remove()
            return list
        }

        override fun execute(request: Request): Response {
            val url = request.url()
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                conn.requestMethod = request.httpMethod()

                var ua: String? = null
                for ((name, values) in request.headers()) {
                    // Let the platform negotiate compression so bodies arrive decoded.
                    if (name.equals("Accept-Encoding", ignoreCase = true)) continue
                    if (name.equals("User-Agent", ignoreCase = true)) ua = values.lastOrNull()
                    for (v in values) conn.addRequestProperty(name, v)
                }
                if (ua == null) {
                    ua = DEFAULT_UA
                    conn.setRequestProperty("User-Agent", ua)
                }
                if (url.contains("/youtubei/v1/player")) recorder.get()?.add(ua)

                val body = request.dataToSend()
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body) }
                }

                val code = conn.responseCode
                if (code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", url)
                }
                val raw: InputStream? = if (code >= 400) conn.errorStream else conn.inputStream
                val stream = if (raw != null && "gzip".equals(conn.contentEncoding, true)) {
                    GZIPInputStream(raw)
                } else raw
                val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""

                val headers = HashMap<String, List<String>>()
                for ((k, v) in conn.headerFields) if (k != null) headers[k] = v

                return Response(code, conn.responseMessage ?: "", headers, text, conn.url.toString())
            } finally {
                conn.disconnect()
            }
        }
    }

    private class Chunk(
        val conn: HttpURLConnection,
        val status: Int,
        val total: Long,
        val resolved: Resolved,
    )

    /** Opens one upstream range request, re-resolving the stream URL if YouTube rejects it. */
    private fun openChunk(videoId: String, initial: Resolved, from: Long, to: Long): Chunk {
        var res = initial
        var lastError: IOException? = null
        // Re-resolve without letting an extraction hiccup abort the retries.
        fun freshUrl() {
            try {
                res = resolve(videoId, force = true, mode = initial.mode)
            } catch (e: Throwable) {
                lastError = IOException("Re-resolve failed: ${e.message}", e)
            }
        }
        for (attempt in 0 until MAX_CHUNK_RETRIES) {
            if (attempt > 0) {
                // Short back-off: 0.4s, 0.8s, 1.2s, ... (YouTube often recovers quickly).
                try { Thread.sleep(400L * attempt) } catch (_: InterruptedException) { throw InterruptedIOException() }
            }
            if (Thread.interrupted()) throw InterruptedIOException()
            if (res.formatId != initial.formatId || res.contentLength != initial.contentLength) {
                throw IOException("The audio format changed. Restart the track.")
            }
            val conn = URL(res.url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", res.userAgent)
                conn.setRequestProperty("Range", "bytes=$from-$to")
                conn.setRequestProperty("Accept", "*/*")
                conn.setRequestProperty("Accept-Encoding", "identity")
                conn.setRequestProperty("Origin", "https://music.youtube.com")
                conn.setRequestProperty("Referer", "https://music.youtube.com/")
                val code = conn.responseCode
                when {
                    code == 206 || code == 200 -> {
                        val cr = conn.getHeaderField("Content-Range")
                        val total = cr?.substringAfter('/', "")?.toLongOrNull() ?: -1L
                        if (code == 206 && cr?.substringAfter(" ")?.substringBefore("-")?.toLongOrNull() != from) {
                            throw IOException("Unexpected audio range")
                        }
                        return Chunk(conn, code, total, res)
                    }
                    code == 416 -> return Chunk(conn, 416, -1L, res)
                    else -> {
                        conn.disconnect()
                        lastError = IOException("Upstream HTTP $code")
                        // 403/410 usually means the URL expired or was rejected: get a fresh one.
                        freshUrl()
                    }
                }
            } catch (e: IOException) {
                conn.disconnect()
                lastError = e
                // Network blip: retry the same URL once, then switch to a fresh one.
                if (attempt >= 1) freshUrl()
            }
        }
        throw lastError ?: IOException("Upstream failed")
    }

    /** Each MediaSource pins the quality across seeks. No loopback server or cleartext traffic. */
    @UnstableApi
    class Source(private val mode: StreamQuality) : BaseDataSource(true) {
        private lateinit var stream: Resolved
        private lateinit var id: String
        private var address: Uri? = null
        private var offset = 0L
        private var end = Long.MAX_VALUE
        private var connection: HttpURLConnection? = null
        private var input: InputStream? = null
        private var opened = false

        override fun getUri() = address

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            address = dataSpec.uri
            id = address?.lastPathSegment.orEmpty()
            offset = dataSpec.position
            try {
                stream = resolve(id, false, mode)
                end = stream.contentLength.takeIf { it > 0 } ?: Long.MAX_VALUE
                if (dataSpec.length >= 0) end = minOf(end, offset + dataSpec.length)
                if (offset > end) throw IOException("Invalid playback position")
                if (offset < end) nextRange()
            } catch (e: Exception) {
                disconnect()
                throw if (e is IOException) e else IOException("Track unavailable", e)
            }
            opened = true
            transferStarted(dataSpec)
            return if (end == Long.MAX_VALUE) C.LENGTH_UNSET.toLong() else end - offset
        }

        private fun nextRange() {
            val part = openChunk(id, stream, offset, minOf(offset + CHUNK_SIZE, end) - 1)
            connection = part.conn
            stream = part.resolved
            if (part.status == 416) {
                disconnect()
                if (end != Long.MAX_VALUE && offset < end) throw IOException("Audio range unavailable")
                end = offset
                return
            }
            if (part.total > 0) end = minOf(end, part.total)
            input = part.conn.inputStream
            openedFormats["$id:$mode"] = describeStream(stream)
            if (part.status == 200) {
                if (part.conn.contentLengthLong > 0) end = minOf(end, part.conn.contentLengthLong)
                var skip = offset
                while (skip > 0) {
                    val count = input!!.skip(skip)
                    if (count <= 0) throw IOException("Unable to seek")
                    skip -= count
                }
            }
        }

        override fun read(buffer: ByteArray, start: Int, length: Int): Int {
            if (length == 0) return 0
            var retries = 0
            while (offset < end) {
                if (input == null) nextRange()
                val active = input ?: break
                val bytes = try {
                    active.read(buffer, start, minOf(length.toLong(), end - offset).toInt())
                } catch (failure: IOException) {
                    disconnect()
                    if (failure is InterruptedIOException || ++retries > 2) throw failure
                    continue
                }
                if (bytes > 0) {
                    offset += bytes
                    bytesTransferred(bytes)
                    return bytes
                }
                disconnect()
                if (++retries > 2) {
                    if (end == Long.MAX_VALUE) break
                    throw IOException("Unexpected end of audio")
                }
            }
            return C.RESULT_END_OF_INPUT
        }

        private fun disconnect() {
            runCatching { input?.close() }
            input = null
            connection?.disconnect()
            connection = null
        }

        override fun close() {
            disconnect()
            address = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

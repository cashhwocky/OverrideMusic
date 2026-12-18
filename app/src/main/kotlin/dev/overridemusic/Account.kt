// SPDX-License-Identifier: GPL-3.0-only
// Adapted from cashhwocky/AlexLMPRevived custom/YtMusicBridge.kt at f40827f (Dec 2026).
package dev.overridemusic

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

typealias Fields = Map<String, Any?>

object Account {
    private const val YTM = "https://music.youtube.com"
    private const val FALLBACK_CLIENT_VERSION = "1.20261118.01.00"
    @Volatile private var liveVersion: String? = null
    @Volatile private var visitorData: String? = null
    /** The exact InnerTube context the YouTube Music website boots with. */
    @Volatile private var pageContext: JSONObject? = null
    @Volatile private var apiKey: String? = null
    /** Index into [VERSION_FALLBACKS] once the page-provided setup has been rejected. */
    @Volatile private var fallbackStep = -1
    private val VERSION_FALLBACKS = listOf(
        "1.20261118.01.00", "1.20261028.01.00", "1.20260930.01.00", "1.20260708.01.00", "1.20260415.01.00",
    )
    @Volatile private var configAt = 0L
    private val CLIENT_VERSION: String get() = liveVersion ?: FALLBACK_CLIENT_VERSION
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun cookies() = WebSession.cookies()

    fun reset() {
        liveVersion = null
        visitorData = null
        pageContext = null
        apiKey = null
        fallbackStep = -1
        configAt = 0
    }

    @Synchronized
    private fun refreshConfig(force: Boolean = false) {
        if (!force && liveVersion != null && System.currentTimeMillis() - configAt < 6 * 3600_000L) return
        val conn = URL("$YTM/").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", DESKTOP_UA)
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            // Page configuration is public. Only authenticated API calls use the web session.
            if (conn.responseCode !in 200..299) return
            val html = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            Regex("\"INNERTUBE_CLIENT_VERSION\"\\s*:\\s*\"([0-9.]+)\"").find(html)?.groupValues?.get(1)?.let { liveVersion = it }
            Regex("\"VISITOR_DATA\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)?.let { visitorData = it }
            Regex("\"INNERTUBE_API_KEY\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)?.let { apiKey = it }
            jsonAfter(html, "\"INNERTUBE_CONTEXT\":")?.let { ctx ->
                if (ctx.optJSONObject("client")?.optString("clientName") == "WEB_REMIX") {
                    pageContext = ctx
                    ctx.optJSONObject("client")?.optString("clientVersion")?.takeIf { it.isNotEmpty() }?.let { liveVersion = it }
                }
            }
            fallbackStep = -1
            configAt = System.currentTimeMillis()
        } catch (_: Throwable) {
        } finally {
            conn.disconnect()
        }
    }

    /** Parses the JSON object that follows [marker] in a page. */
    private fun jsonAfter(html: String, marker: String): JSONObject? {
        val at = html.indexOf(marker)
        if (at < 0) return null
        var i = html.indexOf('{', at + marker.length)
        if (i < 0) return null
        val start = i
        var depth = 0
        var inStr = false
        var esc = false
        while (i < html.length) {
            val c = html[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
            } else when (c) {
                '"' -> inStr = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return try {
                        JSONObject(html.substring(start, i + 1))
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
            i++
        }
        return null
    }
    /** True when YouTube answered as if nobody is signed in. */
    private fun loggedOut(r: JSONObject): Boolean {
        val params = r.optJSONObject("responseContext")?.optJSONArray("serviceTrackingParams") ?: return false
        for (i in 0 until params.length()) {
            val ps = params.optJSONObject(i)?.optJSONArray("params") ?: continue
            for (j in 0 until ps.length()) {
                val o = ps.optJSONObject(j) ?: continue
                if (o.optString("key") == "logged_in") return o.optString("value") == "0"
            }
        }
        return false
    }

    // ── InnerTube ───────────────────────────────────────────────────────────

    private fun sapisidHash(cookies: String, origin: String = YTM): String? {
        val sapisid = Regex("(?:^|;\\s*)SAPISID=([^;]+)").find(cookies)?.groupValues?.get(1)
            ?: Regex("(?:^|;\\s*)__Secure-3PAPISID=([^;]+)").find(cookies)?.groupValues?.get(1)
            ?: return null
        val ts = System.currentTimeMillis() / 1000
        fun h(v: String) = MessageDigest.getInstance("SHA-1")
            .digest("$ts $v $origin".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val p1 = Regex("(?:^|;\\s*)__Secure-1PAPISID=([^;]+)").find(cookies)?.groupValues?.get(1)
        val p3 = Regex("(?:^|;\\s*)__Secure-3PAPISID=([^;]+)").find(cookies)?.groupValues?.get(1)
        // Browsers now send all three; newer endpoints check the 1P/3P ones.
        return buildString {
            append("SAPISIDHASH ${ts}_${h(sapisid)}")
            if (p1 != null) append(" SAPISID1PHASH ${ts}_${h(p1)}")
            if (p3 != null) append(" SAPISID3PHASH ${ts}_${h(p3)}")
        }
    }
    private fun call(endpoint: String, body: JSONObject, auth: Boolean): JSONObject {
        refreshConfig()
        try {
            val r = callOnce(endpoint, JSONObject(body.toString()), auth)
            if (auth && loggedOut(r)) throw AuthExpired()
            return r
        } catch (e: Throwable) {
            val authProblem = e is AuthExpired
            val clientProblem = e.message?.contains("HTTP 400") == true
            if (endpoint !in setOf("browse", "next", "account/account_menu") || (!authProblem && !clientProblem)) throw e
            // Fresh page config, fresh cookies, then one more try.
            refreshConfig(force = true)

            var r: JSONObject? = null
            var last: Throwable = e
            // If YouTube still says "invalid argument", step through simpler setups
            // (plain context, then other known web versions) and keep whichever works.
            val start = fallbackStep
            for (step in start until VERSION_FALLBACKS.size) {
                fallbackStep = step
                try {
                    r = callOnce(endpoint, JSONObject(body.toString()), auth)
                    break
                } catch (t: Throwable) {
                    last = t
                    if (t.message?.contains("HTTP 400") != true) break
                }
            }
            if (r == null) {
                fallbackStep = -1
                throw last
            }
            if (auth && loggedOut(r)) {
                throw IOException("Your YouTube Music sign-in expired. Sign out and sign in again in Settings.")
            }
            return r
        }
    }

    private class AuthExpired : IOException("signed out")

    private fun callOnce(endpoint: String, body: JSONObject, auth: Boolean): JSONObject {
        val locale = Locale.getDefault()
        val client = JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", CLIENT_VERSION)
            .put("hl", locale.language.ifEmpty { "en" })
            .put("gl", locale.country.takeIf { it.length == 2 } ?: "US")
        val step = fallbackStep
        val page = pageContext
        val version: String
        if (step < 0 && page != null) {
            // Send exactly what the website sends, with our language.
            val ctx = JSONObject(page.toString())
            val pc = ctx.optJSONObject("client") ?: JSONObject().also { ctx.put("client", it) }
            pc.put("hl", client.optString("hl")).put("gl", client.optString("gl"))
            ctx.remove("request")
            body.put("context", ctx)
            version = pc.optString("clientVersion").ifEmpty { CLIENT_VERSION }
        } else if (step < 0) {
            visitorData?.let { client.put("visitorData", it) }
            body.put("context", JSONObject().put("client", client).put("user", JSONObject()))
            version = CLIENT_VERSION
        } else {
            version = VERSION_FALLBACKS[step]
            client.put("clientVersion", version)
            body.put("context", JSONObject().put("client", client))
        }

        val keyParam = apiKey?.let { "&key=$it" } ?: ""
        val conn = URL("$YTM/youtubei/v1/$endpoint?prettyPrint=false$keyParam").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", DESKTOP_UA)
            conn.setRequestProperty("Origin", YTM)
            conn.setRequestProperty("X-Origin", YTM)
            conn.setRequestProperty("Referer", "$YTM/")
            conn.setRequestProperty("X-YouTube-Client-Name", "67")
            conn.setRequestProperty("X-YouTube-Client-Version", version)
            if (step < 0) visitorData?.let { conn.setRequestProperty("X-Goog-Visitor-Id", it) }
            if (auth) {
                val c = cookies() ?: throw IOException("Not signed in to YouTube Music")
                conn.setRequestProperty("Cookie", c)
                sapisidHash(c)?.let { conn.setRequestProperty("Authorization", it) }
                conn.setRequestProperty("X-Goog-AuthUser", "0")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (auth) WebSession.update(conn)
            val raw = (if (code >= 400) conn.errorStream else conn.inputStream)
            val text = raw?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code !in 200..299) {
                if (auth && (code == 401 || code == 403)) {
                    throw IOException("YouTube rejected the sign-in (HTTP $code). Sign out and sign in again.")
                }
                throw IOException("YouTube Music HTTP $code")
            }
            return validated(JSONObject(text))
        } finally {
            conn.disconnect()
        }
    }

    // ── JSON helpers (walk the response instead of hard-coding paths) ──────

    private fun collect(node: Any?, key: String, out: MutableList<JSONObject>) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = node.opt(k)
                    if (k == key && v is JSONObject) out.add(v) else collect(v, key, out)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), key, out)
        }
    }

    private fun all(node: Any?, key: String): List<JSONObject> =
        ArrayList<JSONObject>().also { collect(node, key, it) }

    private fun firstString(node: Any?, key: String): String? {
        when (node) {
            is JSONObject -> {
                val direct = node.opt(key)
                if (direct is String && direct.isNotEmpty()) return direct
                val keys = node.keys()
                while (keys.hasNext()) {
                    firstString(node.opt(keys.next()), key)?.let { return it }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) {
                firstString(node.opt(i), key)?.let { return it }
            }
        }
        return null
    }

    private fun text(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = o.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text") ?: "")
        return sb.toString()
    }

    private fun lastThumb(node: Any?): String? {
        val lists = ArrayList<JSONArray>()
        fun find(n: Any?) {
            when (n) {
                is JSONObject -> {
                    val keys = n.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = n.opt(k)
                        if (k == "thumbnails" && v is JSONArray) lists.add(v) else find(v)
                    }
                }
                is JSONArray -> for (i in 0 until n.length()) find(n.opt(i))
            }
        }
        find(node)
        val arr = lists.firstOrNull() ?: return null
        val url = arr.optJSONObject(arr.length() - 1)?.optString("url") ?: return null
        val fixed = if (url.startsWith("//")) "https:$url" else url
        return fixed.replace(Regex("=w\\d+-h\\d+[^&?/]*$"), "=w544-h544-l90-rj")
    }

    private fun pageType(run: JSONObject?): String? =
        run?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType")

    private fun browseId(run: JSONObject?): String? =
        run?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            ?.optString("browseId")?.takeIf { it.isNotEmpty() }

    private fun parseDuration(s: String?): Int {
        if (s.isNullOrBlank()) return 0
        val parts = s.trim().split(":").mapNotNull { it.toIntOrNull() }
        if (parts.isEmpty() || parts.size > 3) return 0
        return parts.fold(0) { acc, v -> acc * 60 + v }
    }

    // ── Parsers ─────────────────────────────────────────────────────────────

    internal fun parseSong(r: JSONObject): Map<String, Any?>? {
        if (r.optString("musicItemRendererDisplayPolicy").contains("GREY_OUT")) return null
        val cols = r.optJSONArray("flexColumns") ?: return null
        fun col(i: Int): JSONObject? = cols.optJSONObject(i)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        val videoId = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotEmpty() }
            ?: firstString(r.optJSONObject("overlay"), "videoId")
            ?: firstString(col(0), "videoId")
            ?: return null
        val title = text(col(0)).ifEmpty { return null }

        var artist = ""
        var artistId: String? = null
        var album = ""
        var albumId: String? = null
        for (c in 1 until cols.length()) {
            val runs = col(c)?.optJSONArray("runs") ?: continue
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i)
                when (pageType(run)) {
                    "MUSIC_PAGE_TYPE_ARTIST", "MUSIC_PAGE_TYPE_USER_CHANNEL" -> {
                        if (artistId == null) artistId = browseId(run)
                        val name = run?.optString("text") ?: ""
                        artist = if (artist.isEmpty()) name else "$artist, $name"
                    }
                    "MUSIC_PAGE_TYPE_ALBUM" -> if (albumId == null) {
                        albumId = browseId(run)
                        album = run?.optString("text") ?: ""
                    }
                }
            }
        }
        if (artist.isEmpty()) artist = text(col(1)).split(" • ").firstOrNull() ?: ""

        val fixed = r.optJSONArray("fixedColumns")?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")
        var duration = parseDuration(text(fixed))
        if (duration == 0) {
            val m = Regex("(\\d+:)?\\d{1,2}:\\d{2}").findAll(text(col(1))).lastOrNull()
            duration = parseDuration(m?.value)
        }
        return mapOf(
            "videoId" to videoId,
            "entry" to (r.optJSONObject("playlistItemData")?.optString("playlistSetVideoId")?.takeIf { it.isNotBlank() }
                ?: firstString(r.optJSONObject("menu"), "setVideoId")),
            "title" to title,
            "artist" to artist,
            "album" to album,
            "albumId" to albumId,
            "artistId" to artistId,
            "durationSeconds" to duration,
            "thumbnail" to lastThumb(r.optJSONObject("thumbnail")),
        )
    }

    private fun continuationToken(node: Any?): String? {
        all(node, "continuationCommand").firstOrNull()?.optString("token")
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        return all(node, "nextContinuationData").firstOrNull()?.optString("continuation")
            ?.takeIf { it.isNotEmpty() }
    }

    // ── Public calls ────────────────────────────────────────────────────────


    fun profile(): Fields {
        val r = call("account/account_menu", JSONObject(), auth = true)
        return mapOf(
            "name" to all(r, "accountName").firstOrNull()?.let { text(it) },
            "photo" to all(r, "accountPhoto").firstOrNull()?.let { lastThumb(it) },
        )
    }

    private fun libraryPages(id: String): JSONArray {
        val pages = JSONArray()
        var response = call("browse", JSONObject().put("browseId", id), auth = true)
        val seen = mutableSetOf<String>()
        do {
            val results = all(response, "gridRenderer").firstOrNull()
                ?: all(response, "musicShelfRenderer").firstOrNull()
                ?: response
            pages.put(results)
            val token = continuationToken(results) ?: break
            if (!seen.add(token)) break
            response = call("browse", JSONObject().put("continuation", token), auth = true)
        } while (true)
        return pages
    }

    fun libraryPlaylists(): List<Map<String, Any?>> {
        val r = libraryPages("FEmusic_liked_playlists")
        val out = ArrayList<Map<String, Any?>>()
        val seen = HashSet<String>()
        // Grid layout
        for (t in all(r, "musicTwoRowItemRenderer")) {
            val id = t.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId") ?: continue
            if (!id.startsWith("VL")) continue
            val pid = id.removePrefix("VL")
            if (!seen.add(pid)) continue
            out.add(mapOf(
                "playlistId" to pid,
                "title" to text(t.optJSONObject("title")),
                "subtitle" to text(t.optJSONObject("subtitle")),
                "thumbnail" to lastThumb(t.optJSONObject("thumbnailRenderer")),
            ))
        }
        // List layout
        for (t in all(r, "musicResponsiveListItemRenderer")) {
            val id = t.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId") ?: continue
            if (!id.startsWith("VL")) continue
            val pid = id.removePrefix("VL")
            if (!seen.add(pid)) continue
            val cols = t.optJSONArray("flexColumns")
            fun col(i: Int): JSONObject? = cols?.optJSONObject(i)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
            out.add(mapOf(
                "playlistId" to pid,
                "title" to text(col(0)),
                "subtitle" to text(col(1)),
                "thumbnail" to lastThumb(t.optJSONObject("thumbnail")),
            ))
        }
        return out
    }

    // ── Album pages (public, no sign-in needed) ────────────────────────────

    /** Finds an album's MPREb_ browse id from its OLAK playlist id (same trick ytmusicapi uses). */
    private fun albumBrowseId(listId: String): String? {
        val conn = URL("$YTM/playlist?list=$listId").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", DESKTOP_UA)
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            if (conn.responseCode != 200) return null
            val html = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return Regex("MPREb_[A-Za-z0-9_-]+").find(html)?.value
        } finally {
            conn.disconnect()
        }
    }

    fun albumPage(ref: String): Map<String, Any?> {
        val albumBrowse = if (ref.startsWith("MPREb_")) ref else {
            val list = Regex("[?&]list=([A-Za-z0-9_-]+)").find(ref)?.groupValues?.get(1)
                ?: ref.takeIf { it.startsWith("OLAK") }
                ?: throw IOException("Not an album link")
            albumBrowseId(list) ?: throw IOException("Couldn't find the album page")
        }
        val r = call("browse", JSONObject().put("browseId", albumBrowse), auth = false)
        val header = all(r, "musicResponsiveHeaderRenderer").firstOrNull()
            ?: all(r, "musicDetailHeaderRenderer").firstOrNull()
        val title = text(header?.optJSONObject("title"))
        val subtitle = text(header?.optJSONObject("subtitle"))          // e.g. "Album • 2021"
        val second = text(header?.optJSONObject("secondSubtitle"))      // e.g. "12 songs • 41 minutes"
        var artist = text(header?.optJSONObject("straplineTextOne"))
        var artistId: String? = header?.optJSONObject("straplineTextOne")?.optJSONArray("runs")
            ?.optJSONObject(0)?.let { browseId(it) }
        if (artist.isEmpty()) {
            val runs = header?.optJSONObject("subtitle")?.optJSONArray("runs")
            if (runs != null) for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i)
                if (pageType(run) == "MUSIC_PAGE_TYPE_ARTIST") {
                    artist = run?.optString("text") ?: ""
                    artistId = browseId(run)
                    break
                }
            }
        }
        val description = all(header, "musicDescriptionShelfRenderer").firstOrNull()
            ?.let { text(it.optJSONObject("description")) }
            ?: text(header?.optJSONObject("description")).ifEmpty { null }
        val cover = lastThumb(header?.optJSONObject("thumbnail"))
        val year = Regex("\\b(19|20)\\d{2}\\b").find(subtitle)?.value
        val kind = subtitle.split(" • ").firstOrNull()?.trim()?.ifEmpty { null }

        // Track list: the album's own shelf.
        val shelf: Any = all(r, "musicShelfRenderer").firstOrNull() ?: r
        val tracks = ArrayList<Map<String, Any?>>()
        val seen = HashSet<String>()
        for (item in all(shelf, "musicResponsiveListItemRenderer")) {
            val song = parseSong(item) ?: continue
            if (!seen.add(song["videoId"] as String)) continue
            val m = HashMap(song)
            if ((m["artist"] as? String).isNullOrEmpty()) m["artist"] = artist
            if (m["thumbnail"] == null) m["thumbnail"] = cover
            m["album"] = title
            tracks.add(m)
        }

        // "More by artist" / "Other versions" carousels.
        val shelves = ArrayList<Map<String, Any?>>()
        for (c in all(r, "musicCarouselShelfRenderer")) {
            val shelfTitle = all(c, "musicCarouselShelfBasicHeaderRenderer").firstOrNull()
                ?.let { text(it.optJSONObject("title")) } ?: ""
            val items = ArrayList<Map<String, Any?>>()
            for (t in all(c, "musicTwoRowItemRenderer")) {
                val id = t.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    ?.optString("browseId") ?: continue
                if (!id.startsWith("MPREb_")) continue
                items.add(mapOf(
                    "url" to id,
                    "title" to text(t.optJSONObject("title")),
                    "artist" to text(t.optJSONObject("subtitle")),
                    "thumbnail" to lastThumb(t.optJSONObject("thumbnailRenderer")),
                    "trackCount" to -1,
                ))
            }
            if (items.isNotEmpty()) shelves.add(mapOf("title" to shelfTitle, "items" to items))
        }

        return mapOf(
            "title" to title,
            "artist" to artist,
            "artistUrl" to artistId?.let { "https://www.youtube.com/channel/$it" },
            "thumbnail" to cover,
            "year" to year,
            "kind" to kind,
            "info" to second.ifEmpty { null },
            "description" to description,
            "tracks" to tracks,
            "shelves" to shelves,
            "playlistId" to firstString(r, "audioPlaylistId"),
        )
    }

    // ── YouTube Music home feed + library albums/artists ───────────────────

    /** Turns carousel shelves into simple maps (songs, videos, albums, playlists, artists). */
    private fun parseShelves(node: Any?): List<Map<String, Any?>> {
        val shelves = ArrayList<Map<String, Any?>>()
        for (c in all(node, "musicCarouselShelfRenderer")) {
            val header = all(c, "musicCarouselShelfBasicHeaderRenderer").firstOrNull()
            val title = header?.let { text(it.optJSONObject("title")) } ?: ""
            val strap = header?.let { text(it.optJSONObject("strapline")) } ?: ""
            val items = ArrayList<Map<String, Any?>>()
            var kind = ""
            for (t in all(c, "musicTwoRowItemRenderer")) {
                val nav = t.optJSONObject("navigationEndpoint")
                val browse = nav?.optJSONObject("browseEndpoint")?.optString("browseId") ?: ""
                val videoId = nav?.optJSONObject("watchEndpoint")?.optString("videoId") ?: ""
                val playlistId = nav?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId") ?: ""
                val itemKind = when {
                    browse.startsWith("MPREb_") -> "album"
                    browse.startsWith("UC") -> "artist"
                    browse.startsWith("VL") -> "playlist"
                    videoId.isNotEmpty() -> "video"
                    playlistId.isNotEmpty() -> "playlist"
                    else -> continue
                }
                if (kind.isEmpty()) kind = itemKind
                items.add(mapOf(
                    "kind" to itemKind,
                    "id" to when (itemKind) {
                        "artist" -> "https://www.youtube.com/channel/$browse"
                        "playlist" -> if (browse.isNotEmpty()) browse.removePrefix("VL") else playlistId
                        "video" -> videoId
                        else -> browse
                    },
                    "title" to text(t.optJSONObject("title")),
                    "subtitle" to text(t.optJSONObject("subtitle")),
                    "thumbnail" to lastThumb(t.optJSONObject("thumbnailRenderer")),
                ))
            }
            for (r in all(c, "musicResponsiveListItemRenderer")) {
                val song = parseSong(r) ?: continue
                if (kind.isEmpty()) kind = "song"
                items.add(mapOf(
                    "kind" to "song",
                    "id" to song["videoId"],
                    "title" to song["title"],
                    "subtitle" to song["artist"],
                    "thumbnail" to song["thumbnail"],
                    "durationSeconds" to song["durationSeconds"],
                ))
            }
            if (items.isNotEmpty()) {
                shelves.add(mapOf("title" to title, "strapline" to strap, "kind" to kind, "items" to items))
            }
        }
        return shelves
    }


    fun homeFeed(auth: Boolean): List<Fields> =
        parseShelves(call("browse", JSONObject().put("browseId", "FEmusic_home"), auth))

    fun libraryAlbums(): List<Map<String, Any?>> {
        val r = libraryPages("FEmusic_liked_albums")
        val out = ArrayList<Map<String, Any?>>()
        val seen = HashSet<String>()
        for (t in all(r, "musicTwoRowItemRenderer")) {
            val id = t.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId") ?: continue
            if (!id.startsWith("MPREb_") || !seen.add(id)) continue
            out.add(mapOf(
                "url" to id,
                "title" to text(t.optJSONObject("title")),
                "artist" to text(t.optJSONObject("subtitle")),
                "thumbnail" to lastThumb(t.optJSONObject("thumbnailRenderer")),
                "trackCount" to -1,
            ))
        }
        for (t in all(r, "musicResponsiveListItemRenderer")) {
            val id = t.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId") ?: continue
            if (!id.startsWith("MPREb_") || !seen.add(id)) continue
            val cols = t.optJSONArray("flexColumns")
            fun col(i: Int): JSONObject? = cols?.optJSONObject(i)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
            out.add(mapOf(
                "url" to id,
                "title" to text(col(0)),
                "artist" to text(col(1)),
                "thumbnail" to lastThumb(t.optJSONObject("thumbnail")),
                "trackCount" to -1,
            ))
        }
        return out
    }

    fun libraryArtists(): List<Map<String, Any?>> {
        val r = libraryPages("FEmusic_library_corpus_track_artists")
        val out = ArrayList<Map<String, Any?>>()
        val seen = HashSet<String>()
        val items = all(r, "musicResponsiveListItemRenderer") + all(r, "musicTwoRowItemRenderer")
        for (t in items) {
            val id = t.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId") ?: continue
            if (!id.startsWith("UC") || !seen.add(id)) continue
            val cols = t.optJSONArray("flexColumns")
            fun col(i: Int): JSONObject? = cols?.optJSONObject(i)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
            val name = if (cols != null) text(col(0)) else text(t.optJSONObject("title"))
            val sub = if (cols != null) text(col(1)) else text(t.optJSONObject("subtitle"))
            out.add(mapOf(
                "url" to "https://www.youtube.com/channel/$id",
                "name" to name,
                "subtitle" to sub,
                "thumbnail" to lastThumb(t.optJSONObject("thumbnail") ?: t.optJSONObject("thumbnailRenderer")),
            ))
        }
        return out
    }

    // ── Artist pages (public) ───────────────────────────────────────────────

    fun artistPage(urlOrId: String): Map<String, Any?> {
        val channelId = Regex("(UC[A-Za-z0-9_-]{22})").find(urlOrId)?.value
            ?: throw IOException("Not an artist link")
        val r = call("browse", JSONObject().put("browseId", channelId), auth = false)
        val header = all(r, "musicImmersiveHeaderRenderer").firstOrNull()
            ?: all(r, "musicVisualHeaderRenderer").firstOrNull()
            ?: all(r, "musicResponsiveHeaderRenderer").firstOrNull()
        val name = text(header?.optJSONObject("title"))
        val description = text(header?.optJSONObject("description")).ifEmpty {
            all(r, "musicDescriptionShelfRenderer").firstOrNull()
                ?.let { text(it.optJSONObject("description")) } ?: ""
        }
        val banner = lastThumb(header?.optJSONObject("thumbnail"))
            ?.replace(Regex("=w\\d+-h\\d+[^&?/]*$"), "=w1200-h1200-p-l90-rj")
        val avatar = lastThumb(header?.optJSONObject("foregroundThumbnail"))
        val subscribers = all(header, "subscribeButtonRenderer").firstOrNull()
            ?.let { text(it.optJSONObject("subscriberCountText")) }
            ?.ifEmpty { null }
        val audience = text(header?.optJSONObject("monthlyListenerCount")).ifEmpty { null }

        // Top songs shelf
        val songs = ArrayList<Map<String, Any?>>()
        val songShelf = all(r, "musicShelfRenderer").firstOrNull()
        if (songShelf != null) {
            for (item in all(songShelf, "musicResponsiveListItemRenderer")) {
                val song = parseSong(item) ?: continue
                val m = HashMap(song)
                // Play count is usually the 3rd column ("12M plays").
                val cols = item.optJSONArray("flexColumns")
                for (c in 1 until (cols?.length() ?: 0)) {
                    val t = text(cols?.optJSONObject(c)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text"))
                    if (t.contains("play", ignoreCase = true)) m["plays"] = t
                }
                if ((m["artist"] as? String).isNullOrEmpty()) m["artist"] = name
                songs.add(m)
            }
        }

        // Carousels: albums, singles, videos, related artists, featured playlists
        val shelves = ArrayList<Map<String, Any?>>()
        for (c in all(r, "musicCarouselShelfRenderer")) {
            val title = all(c, "musicCarouselShelfBasicHeaderRenderer").firstOrNull()
                ?.let { text(it.optJSONObject("title")) } ?: ""
            val items = ArrayList<Map<String, Any?>>()
            var kind = ""
            for (t in all(c, "musicTwoRowItemRenderer")) {
                val nav = t.optJSONObject("navigationEndpoint")
                val browse = nav?.optJSONObject("browseEndpoint")?.optString("browseId") ?: ""
                val videoId = nav?.optJSONObject("watchEndpoint")?.optString("videoId") ?: ""
                val itemKind = when {
                    browse.startsWith("MPREb_") -> "album"
                    browse.startsWith("UC") -> "artist"
                    browse.startsWith("VL") -> "playlist"
                    videoId.isNotEmpty() -> "video"
                    else -> continue
                }
                if (kind.isEmpty()) kind = itemKind
                items.add(mapOf(
                    "kind" to itemKind,
                    "id" to when (itemKind) {
                        "artist" -> "https://www.youtube.com/channel/$browse"
                        "playlist" -> browse.removePrefix("VL")
                        "video" -> videoId
                        else -> browse
                    },
                    "title" to text(t.optJSONObject("title")),
                    "subtitle" to text(t.optJSONObject("subtitle")),
                    "thumbnail" to lastThumb(t.optJSONObject("thumbnailRenderer")),
                ))
            }
            if (items.isNotEmpty()) {
                shelves.add(mapOf("title" to title, "kind" to kind, "items" to items))
            }
        }

        return mapOf(
            "name" to name,
            "description" to description.ifEmpty { null },
            "banner" to banner,
            "avatar" to avatar,
            "subscribers" to subscribers,
            "audience" to audience,
            "songs" to songs,
            "shelves" to shelves,
        )
    }

    /** Saves an album or playlist to (or removes it from) your YouTube Music library. */
    fun savePlaylist(playlistId: String, on: Boolean) {
        require(playlistId.isNotBlank()) { "Missing playlist id" }
        call(if (on) "like/like" else "like/removelike",
            JSONObject().put("target", JSONObject().put("playlistId", playlistId)), auth = true)
    }

    /** Normal, authenticated Web Music request. Respect all eligibility and content decisions. */
    fun player(videoId: String, timestamp: Int?): Pair<JSONArray, String> {
        val body = JSONObject().put("videoId", videoId)
        if (timestamp != null) body.put("playbackContext", JSONObject().put(
            "contentPlaybackContext", JSONObject().put("signatureTimestamp",timestamp)))
        val result = call("player", body, auth=true)
        if (result.optJSONObject("playabilityStatus")?.optString("status") != "OK")
            throw IOException("YouTube Music did not authorize this track")
        val formats = result.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
            ?: throw IOException("No progressive formats")
        return formats to DESKTOP_UA
    }

    fun rate(videoId: String, like: Boolean) {
        call(
            if (like) "like/like" else "like/removelike",
            JSONObject().put("target", JSONObject().put("videoId", videoId)),
            auth = true,
        )
    }

    /**
     * The account's real like state for a track, read from the same `next` response the
     * web player uses. [related] holds the song/video counterparts YouTube links to it
     * (the audio track and its music video are different videoIds).
     */
    data class LikeInfo(val status: Map<String, Boolean>, val related: Set<String>)

    fun likeInfo(videoId: String): LikeInfo {
        val r = call("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true), auth = true)
        val status = mutableMapOf<String, Boolean>()
        for (b in all(r, "likeButtonRenderer")) {
            val id = b.optJSONObject("target")?.optString("videoId")?.takeIf { it.isNotEmpty() } ?: continue
            when (b.optString("likeStatus").ifEmpty { b.optString("status") }) {
                "LIKE" -> status[id] = true
                "INDIFFERENT", "DISLIKE" -> status.putIfAbsent(id, false)
            }
        }
        val related = mutableSetOf<String>()
        for (w in all(r, "playlistPanelVideoWrapperRenderer")) {
            val group = mutableSetOf<String>()
            firstString(w.optJSONObject("primaryRenderer"), "videoId")?.let(group::add)
            for (c in all(w, "counterpartRenderer")) firstString(c, "videoId")?.let(group::add)
            if (videoId in group) related += group
        }
        related.remove(videoId)
        return LikeInfo(status, related)
    }

    /** YouTube Music's own lyrics for a song: plain text plus the source line. */
    fun lyrics(videoId: String): Map<String, Any?>? {
        val r = call(
            "next",
            JSONObject().put("videoId", videoId).put("isAudioOnly", true),
            auth = false,
        )
        // The player's "Lyrics" tab points at a browse page (MPLYt…).
        var browse: String? = null
        for (t in all(r, "tabRenderer")) {
            val ep = t.optJSONObject("endpoint")?.optJSONObject("browseEndpoint") ?: continue
            val id = ep.optString("browseId")
            val pt = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
            if (pt == "MUSIC_PAGE_TYPE_TRACK_LYRICS" || id.startsWith("MPLYt")) {
                browse = id
                break
            }
        }
        if (browse == null) return null
        val b = call("browse", JSONObject().put("browseId", browse), auth = false)
        val shelf = all(b, "musicDescriptionShelfRenderer").firstOrNull() ?: return null
        val plain = text(shelf.optJSONObject("description"))
        if (plain.isBlank()) return null
        return mapOf(
            "plain" to plain,
            "source" to text(shelf.optJSONObject("footer")),
        )
    }

    internal fun validated(response: JSONObject): JSONObject {
        val status = response.optString("status")
        if (response.has("error") || status.isNotBlank() && status !in setOf("STATUS_SUCCEEDED", "OK")
            || all(response, "alertRenderer").any { it.optString("type") == "ERROR" }
        ) throw IOException("Request rejected by YouTube Music")
        return response
    }

    /** Uses the playlist shelf only. Suggested tracks have their own continuation. */
    internal fun readPlaylist(
        first: JSONObject,
        next: (String) -> JSONObject,
        progress: (List<Fields>) -> Unit = {},
    ): Fields {
        val header = all(first, "musicResponsiveHeaderRenderer").firstOrNull()
            ?: all(first, "musicDetailHeaderRenderer").firstOrNull()
        val editor = all(first, "musicEditablePlaylistDetailHeaderRenderer").firstOrNull()
        val tracks = mutableListOf<Fields>()
        val entries = mutableSetOf<String>()
        val tokens = mutableSetOf<String>()
        var shelf = all(first, "musicPlaylistShelfRenderer").firstOrNull()
            ?: all(first, "musicShelfRenderer").firstOrNull()
        if (shelf == null && header == null && editor == null) throw IOException("Playlist unavailable")
        while (shelf != null) {
            val count = tracks.size
            for (item in all(shelf, "musicResponsiveListItemRenderer")) {
                val track = parseSong(item) ?: continue
                val entry = track["entry"] as? String
                if (!entry.isNullOrBlank() && !entries.add(entry)) continue
                tracks.add(track)
            }
            if (count != tracks.size) progress(tracks.toList())
            val token = continuationToken(shelf) ?: break
            if (!tokens.add(token)) break
            val response = next(token)
            shelf = all(response, "musicPlaylistShelfContinuation").firstOrNull()
                ?: all(response, "appendContinuationItemsAction").firstOrNull()
                ?: all(response, "musicShelfContinuation").firstOrNull()
                ?: response
        }
        return mapOf(
            "title" to text(header?.optJSONObject("title")),
            "thumbnail" to lastThumb(header?.optJSONObject("thumbnail")),
            "owned" to (editor != null || header?.optBoolean("isEditable") == true),
            "tracks" to tracks,
        )
    }

    fun playlist(id: String, auth: Boolean, progress: (List<Fields>) -> Unit = {}): Fields {
        val result = call("browse", JSONObject().put("browseId", "VL$id"), auth)
        return readPlaylist(result, { call("browse", JSONObject().put("continuation", it), auth) }, progress)
    }

    fun createPlaylist(title: String, video: String? = null): String {
        require(title.isNotBlank())
        val body = JSONObject().put("title", title.trim()).put("privacyStatus", "PRIVATE")
        if (video != null) body.put("videoIds", JSONArray().put(video))
        return call("playlist/create", body, true).getString("playlistId")
    }

    fun editPlaylist(id: String, change: PlaylistEdit) {
        val result = call("browse/edit_playlist", change.request(id), auth = true)
        if (result.optString("status") != "STATUS_SUCCEEDED" && !result.has("playlistEditResults")) {
            throw IOException("Playlist change not confirmed")
        }
    }
}

/** A delta for exactly one change. Never infer deletions from missing or unavailable rows. */
sealed class PlaylistEdit {
    data class Rename(val name: String) : PlaylistEdit()
    data class Add(val video: String) : PlaylistEdit()
    data class Remove(val video: String, val entry: String) : PlaylistEdit()
    data class Move(val entry: String, val before: String?) : PlaylistEdit()

    fun request(id: String): JSONObject {
        require(id.isNotBlank() && id !in setOf("LM", "LL", "WL"))
        val action = JSONObject()
        when (this) {
            is Rename -> {
                require(name.isNotBlank())
                action.put("action", "ACTION_SET_PLAYLIST_NAME").put("playlistName", name.trim())
            }
            is Add -> {
                require(video.isNotBlank())
                action.put("action", "ACTION_ADD_VIDEO").put("addedVideoId", video)
                    .put("dedupeOption", "DEDUPE_OPTION_SKIP")
            }
            is Remove -> {
                require(video.isNotBlank() && entry.isNotBlank())
                action.put("action", "ACTION_REMOVE_VIDEO").put("setVideoId", entry)
                    .put("removedVideoId", video)
            }
            is Move -> {
                require(entry.isNotBlank() && before != entry && before?.isBlank() != true)
                action.put("action", "ACTION_MOVE_VIDEO_BEFORE").put("setVideoId", entry)
                if (before != null) action.put("movedSetVideoIdSuccessor", before)
            }
        }
        return JSONObject().put("playlistId", id).put("actions", JSONArray().put(action))
    }
}

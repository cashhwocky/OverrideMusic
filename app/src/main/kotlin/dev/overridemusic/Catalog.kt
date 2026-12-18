package dev.overridemusic

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

enum class Kind(val title: String) {
    Song("Songs"), Artist("Artists"), Album("Albums"), Playlist("Playlists"), Video("Videos")
}

data class Item(
    val id: String, val title: String, val subtitle: String = "",
    val image: String = "", val kind: Kind = Kind.Song,
    val seconds: Int = 0, val entry: String? = null,
) {
    val playable get() = kind == Kind.Song || kind == Kind.Video
    val link get() = when (kind) {
        Kind.Song, Kind.Video -> "https://music.youtube.com/watch?v=$id"
        Kind.Playlist -> "https://music.youtube.com/playlist?list=$id"
        else -> if (id.startsWith("https://")) id else "https://music.youtube.com/browse/$id"
    }
}

data class Shelf(val title: String, val items: List<Item>)
data class Detail(
    val item: Item, val tracks: List<Item> = emptyList(), val shelves: List<Shelf> = emptyList(),
    val owned: Boolean = false, val loading: Boolean = false, val error: String? = null,
    val listId: String? = null,
)

fun Fields.str(vararg keys: String): String = keys.firstNotNullOfOrNull { k ->
    (this[k] as? String)?.trim()?.takeUnless { it.isEmpty() || it == "null" }
}.orEmpty()

@Suppress("UNCHECKED_CAST")
fun Fields.rows(key: String) = this[key] as? List<Fields> ?: emptyList()

fun Fields.asItem(type: Kind? = null): Item? {
    val kind = type ?: Kind.entries.firstOrNull { it.name.equals(str("kind"), true) } ?: Kind.Song
    val id = str("videoId", "id", "url", "playlistId")
    val title = str("title", "name")
    if (id.isBlank() || title.isBlank()) return null
    if (kind == Kind.Song || kind == Kind.Video) {
        if (!id.matches(Regex("[a-zA-Z0-9_-]{11}"))) return null
    }
    val art = str("thumbnail", "avatar", "banner").let { if (it.startsWith("//")) "https:$it" else it }
    return Item(
        id, title, str("artist", "owner", "subtitle").removeSuffix(" - Topic"),
        art, kind, (this["durationSeconds"] as? Number)?.toInt() ?: 0,
        str("entry").ifEmpty { null }
    )
}

fun List<Fields>.items(kind: Kind? = null) = mapNotNull { it.asItem(kind) }

private fun List<Fields>.shelves(type: Kind? = null) = mapNotNull { row ->
    val items = row.rows("items").items(type)
    if (items.isEmpty()) null else Shelf(row.str("title").ifEmpty { "Explore" }, items)
}

object Catalog {
    fun home(signedIn: Boolean): List<Shelf> {
        val shelves = runCatching { Account.homeFeed(signedIn).shelves() }.getOrDefault(emptyList())
        if (shelves.isNotEmpty()) return shelves
        val hits = search("new music releases", Kind.Song)
        if (hits.isEmpty()) throw IOException("Empty home")
        return listOf(Shelf("New music", hits))
    }

    fun search(query: String, kind: Kind): List<Item> = when (kind) {
        Kind.Song -> YtMusicBridge.search(query)
        Kind.Video -> YtMusicBridge.searchVideos(query)
        Kind.Artist -> YtMusicBridge.searchArtists(query)
        Kind.Album -> YtMusicBridge.searchAlbums(query)
        Kind.Playlist -> YtMusicBridge.searchPlaylists(query)
    }.items(kind)

    fun detail(item: Item, signedIn: Boolean): Detail {
        val result = when (item.kind) {
            Kind.Artist -> Account.artistPage(item.id)
            Kind.Playlist -> Account.playlist(item.id, signedIn)
            Kind.Album -> {
                val primary = runCatching { Account.albumPage(item.id) }.getOrNull()
                if (primary != null && primary.rows("tracks").isNotEmpty()) primary
                else if (item.id.startsWith("https://")) YtMusicBridge.album(item.id)
                else throw IOException("Album unavailable")
            }
            else -> error("Not a collection")
        }
        val current = item.copy(
            title = result.str("title", "name").ifEmpty { item.title },
            subtitle = result.str("audience", "artist").ifEmpty { item.subtitle },
            image = result.str("avatar", "thumbnail", "banner").ifEmpty { item.image },
        )
        val tracks = result.rows(if (item.kind == Kind.Artist) "songs" else "tracks").items()
        val shelves = result.rows("shelves").shelves(if (item.kind == Kind.Album) Kind.Album else null)
        return Detail(current, tracks, shelves, result["owned"] == true && signedIn,
            listId = if (item.kind == Kind.Playlist) item.id else result.str("playlistId").ifEmpty {
                Regex("[?&]list=([a-zA-Z0-9_-]+)").find(item.id)?.groupValues?.get(1)
            })
    }

    fun encode(items: List<Item>) = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().put("id", item.id).put("title", item.title).put("subtitle", item.subtitle)
                .put("thumbnail", item.image).put("durationSeconds", item.seconds))
        }
    }.toString()

    fun decode(data: String?) = runCatching {
        val array = JSONArray(data ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            o.keys().asSequence().associateWith { k -> o.opt(k) }.asItem()
        }
    }.getOrDefault(emptyList())
}

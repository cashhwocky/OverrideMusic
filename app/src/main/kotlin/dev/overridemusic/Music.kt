package dev.overridemusic

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.net.UnknownHostException
import java.net.SocketTimeoutException

enum class Tab(val label: String) { Home("Home"), Search("Search"), Library("Library") }
enum class Panel { Quality, Speed, Mixes, Timer, Options, Playlists, Queue, Lyrics, AddSong, NewList, Rename, Remove, SignOut, LinkWeb }
data class Overlay(val type: Panel, val song: Item? = null, val row: Int = -1)

class Music(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("override", Context.MODE_PRIVATE)
    private val events = Channel<String>(Channel.BUFFERED)
    val messages = events.receiveAsFlow()
    fun notify(text: String) { events.trySend(text) }
    var setup by mutableStateOf(!prefs.getBoolean("intro", false))
    var accent by mutableIntStateOf(startingAccent(
        prefs.getInt("accent", DEFAULT_ACCENT), prefs.getBoolean("purpleBranding", false)))
        private set
    var quality by mutableStateOf(StreamQuality.load(prefs.getString("quality", null), prefs.getBoolean("saver", false)))
        private set
    var normalize by mutableStateOf(prefs.getBoolean("normalize", false))
        private set
    var speed by mutableFloatStateOf(prefs.getFloat("speed", 1f))
        private set
    var lyricSize by mutableIntStateOf(prefs.getInt("lyricSize", 24))
        private set
    var signedIn by mutableStateOf(prefs.getBoolean("account", false))
        private set
    var profile by mutableStateOf<Fields>(emptyMap())
    var tab by mutableStateOf(Tab.Home)
    var settings by mutableStateOf(false)
    var expanded by mutableStateOf(false)
    var panel by mutableStateOf<Overlay?>(null)
    var recent by mutableStateOf(Catalog.decode(prefs.getString("recent", null)))
    val deck = Deck(app, ::notify) { song ->
        recent = (listOf(song) + recent.filterNot { it.id == song.id }).take(40)
        prefs.edit().putString("recent", Catalog.encode(recent)).apply()
        checkLike(song)
    }
    var displayVinyl by mutableStateOf(prefs.getBoolean("vinyl",false))
        private set
    fun toggleArtwork() {
        displayVinyl = !displayVinyl
        prefs.edit().putBoolean("vinyl",displayVinyl).apply()
    }
    var discovery by mutableStateOf<List<Item>>(emptyList())
    var loadingPicks by mutableStateOf(false)
    var mixMinutes by mutableIntStateOf(prefs.getInt("minutes",30))
    var pool by mutableStateOf(Pool.Blend)
    var remix by mutableIntStateOf(0)
    private val day = java.time.LocalDate.now().toEpochDay().toInt()
    val mix by derivedStateOf {
        val choices = when(pool) {
            Pool.Likes -> listOf(likes)
            Pool.Recent -> listOf(recent)
            Pool.Explore -> listOf(discovery)
            Pool.Blend -> listOf(likes,discovery,recent)
        }
        Mix.build(choices,mixMinutes,day+remix)
    }
    fun playMix() {
        val selected = mix
        if (selected.isEmpty()) {
            panel = Overlay(Panel.Mixes)
            return
        }
        prefs.edit().putInt("minutes",mixMinutes).apply()
        deck.start(selected)
        panel = null
        expanded = true
    }
    var home by mutableStateOf<List<Shelf>>(emptyList())
    var homeLoading by mutableStateOf(false)
    var homeError by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var kind by mutableStateOf(Kind.Song)
    var results by mutableStateOf<List<Item>>(emptyList())
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    var queries by mutableStateOf(prefs.getString("queries", "")!!.split('\n').filter { it.isNotBlank() })
    var likes by mutableStateOf<List<Item>>(emptyList())
    private val listedIds by derivedStateOf { likes.mapTo(hashSetOf()) { it.id } }
    // Like state confirmed by YouTube Music for tracks you play, and song <-> video counterparts.
    private val remoteLikes = mutableStateMapOf<String, Boolean>()
    private val counterparts = mutableStateMapOf<String, String>()
    private val checkedLikes = mutableSetOf<String>()
    val likedIds by derivedStateOf {
        val ids = listedIds.toHashSet()
        remoteLikes.forEach { (id, on) -> if (on) ids.add(id) else ids.remove(id) }
        counterparts.forEach { (id, other) -> if (other in ids) ids.add(id) }
        ids
    }
    var playlists by mutableStateOf<List<Item>>(emptyList())
    var albums by mutableStateOf<List<Item>>(emptyList())
    var artists by mutableStateOf<List<Item>>(emptyList())
    var likesLoading by mutableStateOf(false)
    var libraryLoading by mutableStateOf(false)
    var libraryError by mutableStateOf<String?>(null)
    var likesError by mutableStateOf<String?>(null)
    var editing by mutableStateOf(false)
    val pendingLikes = mutableStateListOf<String>()
    private val overrides = mutableMapOf<String, Pair<Item, Boolean>>()
    private val pages = mutableStateListOf<Detail>()
    val detail get() = pages.lastOrNull()
    // Retain scroll offsets when drilling down from search and from home.
    val offsets = mutableMapOf<String, Pair<Int,Int>>()
    private var browseJob: Job? = null
    private var homeJob: Job? = null
    private var libraryJob: Job? = null
    private var likesJob: Job? = null
    private var searchJob: Job? = null
    private var epoch = 0

    init {
        // Adopt the new Override palette once. Subsequent accent changes are retained.
        if (!prefs.getBoolean("purpleBranding", false)) {
            prefs.edit().putBoolean("purpleBranding", true).putInt("accent", accent).apply()
        }
        YtMusicBridge.preference = quality
        PlaybackOptions.normalize = normalize
        if (!setup) activate()
    }

    private fun activate() {
        YtMusicBridge.session(signedIn)
        deck.connect()
        loadHome()
        sync()
    }

    fun choose(index: Int) {
        if (index !in Shades.indices) return
        accent = index
        prefs.edit().putInt("accent", index).apply()
    }

    fun chooseQuality(mode: StreamQuality) {
        if (quality == mode) return
        quality = mode
        YtMusicBridge.preference = mode
        prefs.edit().putString("quality", mode.name).remove("saver").apply()
        deck.reloadStream()
    }

    fun normalizeAudio(enabled: Boolean) {
        normalize = enabled
        PlaybackOptions.normalize = enabled
        prefs.edit().putBoolean("normalize", enabled).apply()
    }

    fun chooseSpeed(rate: Float) {
        speed = rate.coerceIn(.5f, 2f)
        prefs.edit().putFloat("speed", speed).apply()
        deck.changeSpeed(speed)
    }

    fun resizeLyrics(delta: Int) {
        lyricSize = (lyricSize + delta).coerceIn(16, 36)
        prefs.edit().putInt("lyricSize", lyricSize).apply()
    }

    fun finishSetup(connected: Boolean) {
        setup = false
        settings = false
        panel = null
        epoch++
        signedIn = connected
        prefs.edit().putBoolean("account", connected).putBoolean("intro", true).apply()
        likes = emptyList()
        overrides.clear()
        remoteLikes.clear()
        counterparts.clear()
        checkedLikes.clear()
        pages.clear()
        activate()
        if (connected && deck.failed) deck.toggle()
    }

    fun signOut() {
        if (editing || pendingLikes.isNotEmpty()) return notify("Wait for changes to finish")
        libraryJob?.cancel()
        likesJob?.cancel()
        browseJob?.cancel()
        homeJob?.cancel()
        WebSession.clear()
        profile = emptyMap()
        offsets.clear()
        deck.clear()
        expanded = false
        clearRecent()
        discovery = emptyList()
        pool = Pool.Blend
        playlists = emptyList()
        albums = emptyList()
        artists = emptyList()
        home = emptyList()
        finishSetup(false)
        tab = Tab.Library
        notify("Signed out of YouTube Music")
    }

    fun clearRecent() {
        recent = emptyList()
        queries = emptyList()
        prefs.edit().remove("recent").remove("queries").apply()
    }

    private fun failure(e: Throwable, fallback: String): String {
        if (e is CancellationException) throw e
        return when {
            e is UnknownHostException || e is SocketTimeoutException -> "Can’t reach YouTube Music. Check your connection."
            e.message.orEmpty().contains("sign", true) || e.message.orEmpty().contains("401") ->
                "Reconnect YouTube Music in Settings."
            else -> fallback
        }
    }

    fun loadHome() {
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            homeLoading = true
            loadingPicks = true
            homeError = null
            val auth = signedIn
            try {
                home = withContext(Dispatchers.IO) { Catalog.home(auth) }
            } catch (e: Exception) {
                homeError = failure(e, "Couldn’t load your feed.")
            } finally { if (isActive) homeLoading = false }
            val feed = home.flatMap { it.items }.filter { it.kind==Kind.Song && it.seconds <= 720 }
            try {
                val primary = recent.firstOrNull()?.subtitle?.substringBefore(',')?.takeIf { it.isNotBlank() }
                val more = if (feed.size<12) withContext(Dispatchers.IO) {
                    Catalog.search(primary ?: "top hits this week",Kind.Song)
                } else emptyList()
                discovery = (feed + more).distinctBy { it.id }
            } catch(e: Exception) {
                if (e is CancellationException) throw e
                discovery = feed
            } finally { if (isActive) loadingPicks=false }
        }
    }

    fun sync() {
        if (editing || pendingLikes.isNotEmpty()) return notify("Wait for changes to finish")
        libraryJob?.cancel()
        likesJob?.cancel()
        likesError = null
        libraryError = null
        if (!signedIn) {
            likesLoading = false
            libraryLoading = false
            likes = Catalog.decode(prefs.getString("local", null))
            return
        }
        libraryJob = viewModelScope.launch {
            libraryLoading = true
            fun load(read: () -> List<Fields>, kind: Kind, set: (List<Item>) -> Unit) = launch {
                try {
                    val data = withContext(Dispatchers.IO) { read().items(kind) }
                    set(if (kind == Kind.Playlist) data.filterNot { it.id in setOf("LM","LL","WL") } else data)
                } catch (e: Exception) {
                    libraryError = failure(e, "Couldn’t sync ${kind.title.lowercase()}. Try refreshing or reconnecting.")
                }
            }
            launch {
                try { profile = withContext(Dispatchers.IO) { Account.profile() } }
                catch (e: Exception) { if (e is CancellationException) throw e }
            }
            val jobs = listOf(
                load(Account::libraryPlaylists, Kind.Playlist) { playlists = it },
                load(Account::libraryAlbums, Kind.Album) { albums = it },
                load(Account::libraryArtists, Kind.Artist) { artists = it },
            )
            jobs.joinAll()
            libraryLoading = false
        }
        overrides.clear()
        remoteLikes.clear()
        checkedLikes.clear()
        deck.track?.let(::checkLike)
        likesJob = viewModelScope.launch {
            likesLoading = true
            val active = this
            try {
                val data = withContext(Dispatchers.IO) {
                    Account.playlist("LM", true) { rows ->
                        active.coroutineContext.ensureActive()
                        val items = rows.items()
                        active.launch { applyLikes(items) }
                    }.rows("tracks").items()
                }
                applyLikes(data)
            } catch (e: Exception) {
                likesError = failure(e, "Couldn’t finish syncing liked songs.")
            } finally { if (isActive) likesLoading = false }
        }
    }

    private fun applyLikes(items: List<Item>) {
        val changes = overrides.values.filter { it.second }.map { it.first }.reversed()
        likes = changes + items.filterNot { it.id in overrides }.distinctBy { it.id }
    }

    private fun likedDirectly(id: String) = remoteLikes[id] ?: (id in listedIds)

    /** Ask YouTube Music whether the playing track (or its song/video counterpart) is liked. */
    private fun checkLike(song: Item) {
        if (!signedIn || !checkedLikes.add(song.id)) return
        val request = epoch
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { Account.likeInfo(song.id) }
                if (request != epoch || song.id in pendingLikes) return@launch
                for ((id, on) in info.status) if (id == song.id || id in info.related) {
                    if (id !in overrides) remoteLikes[id] = on
                }
                info.related.firstOrNull { likedDirectly(it) }?.let { counterparts[song.id] = it }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                checkedLikes.remove(song.id)
            }
        }
    }

    fun like(song: Item) {
        if (song.id in pendingLikes) return
        val add = song.id !in likedIds
        // Unliking a track that's liked through its counterpart removes the version that's actually saved.
        val target = if (add || likedDirectly(song.id)) song.id else counterparts[song.id] ?: song.id
        val request = epoch
        val auth = signedIn
        pendingLikes.add(song.id)
        viewModelScope.launch {
            try {
                if (auth) withContext(Dispatchers.IO) { Account.rate(target, add) }
                if (request != epoch) return@launch
                overrides[target] = song to add
                if (auth) {
                    remoteLikes[target] = add
                    if (!add) { remoteLikes[song.id] = false; counterparts.remove(song.id) }
                }
                likes = (if (add) listOf(song) else emptyList()) + likes.filterNot { it.id == song.id || it.id == target }
                if (!auth) prefs.edit().putString("local", Catalog.encode(likes)).apply()
                notify(when {
                    !add -> "Removed from liked songs"
                    auth -> "Saved to YouTube Music"
                    else -> "Liked on this device"
                })
            } catch (e: Exception) {
                notify(failure(e, "YouTube Music didn’t confirm this change. Refresh your library."))
            } finally { pendingLikes.remove(song.id) }
        }
    }

    fun save(song: Item) {
        if (song.id !in likedIds) like(song)
        else panel = Overlay(Panel.Playlists, song)
    }

    fun search(value: String = query, category: Kind = kind, now: Boolean = false) {
        if (query != value || kind != category) offsets.remove("search")
        query = value
        kind = category
        searchJob?.cancel()
        searchError = null
        results = emptyList()
        val term = value.trim()
        searching = term.isNotBlank()
        if (!searching) return
        searchJob = viewModelScope.launch {
            if (!now) delay(420)
            try {
                results = withContext(Dispatchers.IO) { Catalog.search(term, category) }
            } catch (e: Exception) { searchError = failure(e, "Search didn’t load. Try again.") }
            finally { if (isActive) searching = false }
        }
    }

    fun rememberQuery() {
        val q = query.trim().replace('\n', ' ')
        if (tab != Tab.Search || q.isEmpty() || pages.isNotEmpty()) return
        queries = (listOf(q) + queries.filterNot { it.equals(q, true) }).take(10)
        prefs.edit().putString("queries", queries.joinToString("\n")).apply()
    }

    fun navigate(where: Tab) {
        browseJob?.cancel()
        pages.clear()
        settings = false
        panel = null
        expanded = false
        tab = where
    }

    fun back() {
        when {
            panel != null -> panel = null
            expanded -> expanded = false
            settings -> settings = false
            pages.isNotEmpty() -> {
                browseJob?.cancel()
                pages.removeAt(pages.lastIndex)
            }
            else -> navigate(Tab.Home)
        }
    }

    fun open(item: Item, context: List<Item> = listOf(item), index: Int = context.indexOf(item)) {
        rememberQuery()
        panel = null
        if (item.playable) {
            val playable = context.filter { it.playable }
            deck.start(playable, context.take(index.coerceAtLeast(0)).count { it.playable })
            expanded = true
        } else {
            expanded = false
            pages.add(Detail(item, loading = true))
            reload()
        }
    }

    fun collection(id: String, title: String, tracks: List<Item> = emptyList()) {
        pages.add(Detail(Item(id, title, kind = Kind.Playlist), tracks))
    }

    fun reload() {
        val page = detail ?: return
        browseJob?.cancel()
        val auth = signedIn
        val pos = pages.lastIndex
        browseJob = viewModelScope.launch {
            pages[pos] = page.copy(loading = true, error = null)
            try {
                pages[pos] = withContext(Dispatchers.IO) { Catalog.detail(page.item, auth) }
            } catch (e: Exception) {
                pages[pos] = page.copy(loading = false, error = failure(e, "Couldn’t load this collection."))
            }
        }
    }

    fun edit(id: String, action: PlaylistEdit) {
        mutate {
            Account.editPlaylist(id, action)
            id
        }
    }

    fun create(title: String, song: Item?) {
        mutate { Account.createPlaylist(title, song?.id) }
    }

    private fun mutate(operation: () -> String) {
        if (!signedIn || editing) return
        editing = true
        panel = null
        viewModelScope.launch {
            try {
                val id = withContext(Dispatchers.IO) { operation() }
                if (detail?.item?.id == id) reload()
                libraryJob?.cancel()
                libraryLoading = false
                notify("Saved to YouTube Music")
                try {
                    playlists = withContext(Dispatchers.IO) { Account.libraryPlaylists().items(Kind.Playlist)
                        .filterNot { it.id in setOf("LM", "LL", "WL") } }
                } catch (e: Exception) {
                    libraryError = failure(e, "Refresh to see your latest playlists.")
                }
            } catch (e: Exception) {
                notify(failure(e, "Couldn’t confirm the edit. Check that you own this playlist and refresh."))
            } finally { editing = false }
        }
    }

    fun saveList(id: String, save: Boolean) {
        val savedAlbum = detail?.item?.takeIf { it.kind == Kind.Album }
        mutate {
            Account.savePlaylist(id, save)
            if (savedAlbum != null) {
                viewModelScope.launch {
                    val existing = albums.filterNot { it.id == savedAlbum.id }
                    albums = if (save) listOf(savedAlbum) + existing else existing
                }
            }
            id
        }
    }

    override fun onCleared() { deck.release() }
}

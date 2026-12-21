package dev.overridemusic

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource

@Composable
fun Library() {
    val m = music
    val login = LocalLogin.current
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val index = if (m.signedIn) mode else 0
    val items = when(index) { 1 -> m.albums; 2 -> m.artists; else -> m.playlists }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=24.dp)) {
        item { Header("Library",refresh=if (m.signedIn) ({ m.sync() }) else null) }
        item {
            Row(Modifier.padding(horizontal=18.dp,vertical=6.dp).fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(lerp(Ink,Accent,.32f),Surface1)))
                .border(1.dp,White.copy(.12f),RoundedCornerShape(28.dp))
                .clickable { m.collection("liked","Liked songs") }.padding(17.dp,23.dp),
                verticalAlignment=Alignment.CenterVertically) {
                LikedSleeve(Modifier.size(103.dp,83.dp))
                Column(Modifier.weight(1f).padding(start=15.dp)) {
                    Label("Liked songs",24,700,lines=2)
                    val source = when {
                        m.likesLoading -> "Syncing…"
                        m.likesError != null -> "Sync incomplete"
                        m.signedIn -> "YouTube Music"
                        else -> "On this device"
                    }
                    Label("${m.likes.size}  ·  $source",14,400,White.copy(.76f),lines=2)
                }
                if(m.likes.isNotEmpty()) Glyph(Icons.Rounded.PlayArrow,"Play liked songs",29,Ink,Accent,45) {
                    m.deck.start(m.likes); m.expanded=true
                } else Icon(Icons.Rounded.ChevronRight,"Open liked songs",Modifier.size(25.dp),White)
            }
        }
        item { MenuLine(Icons.Rounded.GraphicEq,"Daily spin","Mix your library and discoveries",Accent) {
            m.panel=Overlay(Panel.Mixes)
        } }
        if (m.likesError != null) item { Notice(m.likesError!!) { m.sync() } }
        if (m.recent.isNotEmpty()) item {
            MenuLine(Icons.Rounded.History,"Recently played") { m.collection("history","Recently played",m.recent) }
        }
        if (!m.signedIn) {
            item {
                Notice("Bring your playlists", "Sign in to create and edit playlists, sync liked songs and see your saved albums.")
                Action("Sign in to YouTube Music",modifier=Modifier.padding(horizontal=19.dp).fillMaxWidth(),click=login)
            }
        } else {
            item { Chips(listOf("Playlists","Albums","Artists"), index) { mode=it } }
            if (index==0) item { MenuLine(Icons.Rounded.Add,"New playlist",color=Accent) { m.panel=Overlay(Panel.NewList) } }
            if (m.libraryError != null) item { Notice(m.libraryError!!) { m.sync() } }
            if (m.libraryLoading) item { Loading() }
            if (items.isEmpty() && !m.libraryLoading && m.libraryError==null)
                item { Notice("Nothing saved here yet") }
            items(items) { t -> MusicRow(t,{ m.open(t) }) }
        }
    }
}

@Composable
fun DetailScreen(page: Detail) {
    val m = music
    val item = page.item
    val liked = item.id=="liked"
    val local = liked || item.id=="history" || item.id=="quick"
    val owned = page.owned && m.signedIn
    val tracks = if (liked) m.likes else page.tracks
    var filter by rememberSaveable(item.id) { mutableStateOf("") }
    val visible = remember(tracks,filter) { tracks.withIndex().filter { (_,song) ->
        filter.isBlank() || song.title.contains(filter,true) || song.subtitle.contains(filter,true)
    } }
    val busy = page.loading || m.editing
    // Drag-to-reorder for playlists you own. Each drop sends one move to YouTube Music.
    var reordering by rememberSaveable(item.id) { mutableStateOf(false) }
    val canReorder = owned && page.tracks.count { it.entry != null } > 1
    val order = remember(page.tracks) { page.tracks.toMutableStateList() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    fun drop() {
        val entry = dragged ?: return
        dragged = null
        dragOffset = 0f
        val now = order.indexOfFirst { it.entry == entry }
        if (now < 0 || now == page.tracks.indexOfFirst { it.entry == entry }) return
        val after = order.getOrNull(now + 1)
        if (after != null && after.entry == null) {
            order.clear(); order.addAll(page.tracks)
            m.notify("Can’t move a song to that spot")
            return
        }
        m.edit(item.id, PlaylistEdit.Move(entry, after?.entry))
    }
    key(item.id) {
        LazyColumn(Modifier.fillMaxSize(),state=restoredList("page-"+item.id),contentPadding=PaddingValues(bottom=24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                    Glyph(Icons.AutoMirrored.Rounded.ArrowBack,"Back") { m.back() }
                    Spacer(Modifier.weight(1f))
                    if (reordering || canReorder && !busy) Glyph(if (reordering) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                        if (reordering) "Done reordering" else "Reorder songs", tint=if (reordering) Accent else White) {
                        reordering = !reordering; filter = ""
                    }
                    if (owned && !busy && !reordering) Glyph(Icons.Rounded.Edit,"Rename playlist") { m.panel=Overlay(Panel.Rename) }
                    if (!local || liked && m.signedIn) Glyph(Icons.Rounded.Refresh,"Refresh") {
                        if (liked) m.sync() else if(!busy) m.reload()
                    }
                }
                if (liked) Box(Modifier.fillMaxWidth().padding(bottom=22.dp), Alignment.Center) {
                    LikedSleeve(Modifier.size(218.dp,172.dp))
                }
                if (!local) Box(Modifier.fillMaxWidth().padding(bottom=17.dp), Alignment.Center) {
                    Art(item,Modifier.size(207.dp),25)
                }
                Column(Modifier.padding(horizontal=20.dp)) {
                    Label(item.title,34,700,lines=4)
                    val meta = listOfNotNull(item.subtitle.takeIf(String::isNotBlank),
                        if (tracks.isNotEmpty()) "${tracks.size} songs" else null).joinToString("  ·  ")
                    if (meta.isNotEmpty()) Label(meta,16,400,Soft,Modifier.padding(top=5.dp),lines=3)
                    Row(Modifier.fillMaxWidth().padding(top=17.dp,bottom=9.dp),
                        horizontalArrangement=Arrangement.spacedBy(11.dp), verticalAlignment=Alignment.CenterVertically) {
                        if (tracks.isNotEmpty()) {
                            Action("Play", Icons.Rounded.PlayArrow, Modifier.weight(1f)) {
                                m.deck.start(tracks); m.expanded=true
                            }
                            Glyph(Icons.Rounded.Shuffle,"Shuffle",bg=Surface2,button=54) {
                                m.deck.start(tracks,tracks.indices.random(),true); m.expanded=true
                            }
                        }
                        if (owned) Glyph(Icons.Rounded.Add,"Add songs",bg=Surface2,button=54) {
                            m.panel=Overlay(Panel.AddSong)
                        }
                        if (m.signedIn && !owned && page.listId!=null && page.listId.isNotEmpty()) {
                            val saved = m.playlists.any { it.id==page.listId } || m.albums.any { it.id==item.id }
                            Glyph(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                if (saved) "Remove from library" else "Save to library",tint=if(saved) Accent else White,
                                bg=Surface2,button=54) { m.saveList(page.listId,!saved) }
                        }
                    }
                }
            }
            if (!reordering && (tracks.size>7 || filter.isNotBlank())) item {
                SearchBox(filter, "Find a song", { filter=it })
            }
            if (busy || liked && m.likesLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp)) }
            val error = if(liked) m.likesError else page.error
            if (error!=null) item { Notice(error) { if (liked) m.sync() else m.reload() } }
            if (visible.isEmpty() && !busy && error==null && (!liked || !m.likesLoading)) item {
                Notice(if (filter.isBlank()) "No songs here yet" else "No matching songs",
                    if (liked && filter.isBlank()) "Tap the plus beside a song in the player to like it." else "")
            }
            if (reordering) items(order, key = { it.entry ?: "id:${it.id}" }) { t ->
                val entry = t.entry
                val moving = entry != null && entry == dragged
                MusicRow(t, {}, Modifier.onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                    .then(if (moving) Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset }.background(Surface2)
                        else Modifier.animateItem())) {
                    if (entry != null && !busy) Box(Modifier.size(48.dp).pointerInput(entry, page.tracks) {
                        detectDragGestures(
                            onDragStart = { dragged = entry; dragOffset = 0f },
                            onDragEnd = { drop() },
                            onDragCancel = { drop() },
                        ) { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            val at = order.indexOfFirst { it.entry == entry }
                            if (dragOffset > rowHeight / 2f && at in 0 until order.lastIndex) {
                                order.add(at + 1, order.removeAt(at)); dragOffset -= rowHeight
                            } else if (dragOffset < -rowHeight / 2f && at > 0) {
                                order.add(at - 1, order.removeAt(at)); dragOffset += rowHeight
                            }
                        }
                    }, Alignment.Center) {
                        Icon(Icons.Rounded.DragHandle, "Drag ${t.title}", Modifier.size(26.dp), Soft)
                    }
                }
            } else items(visible) { (i,t) ->
                MusicRow(t,{ m.open(t,tracks,i) }) {
                    if (owned && t.entry!=null && !busy) {
                        Glyph(Icons.Rounded.MoreHoriz,"Edit ${t.title}") { m.panel=Overlay(Panel.Options,t,i) }
                    } else if (liked) {
                        Glyph(Icons.Rounded.CheckCircle,"Unlike ${t.title}",tint=Accent) { m.like(t) }
                        Glyph(Icons.Rounded.MoreHoriz,"Options for ${t.title}") { m.panel=Overlay(Panel.Options,t) }
                    } else Glyph(Icons.Rounded.MoreHoriz,"Options for ${t.title}") { m.panel=Overlay(Panel.Options,t) }
                }
            }
            items(page.shelves) { Rail(it) }
        }
    }
}

@Composable
fun Settings() {
    val m = music
    val login = LocalLogin.current
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=24.dp)) {
        item { Header("Settings",back=true) }
        item {
            Column(Modifier.padding(horizontal=18.dp).fillMaxWidth().clip(RoundedCornerShape(25.dp))
                .background(Surface1).padding(20.dp)) {
                Label(m.profile.str("name").ifEmpty { if(m.signedIn) "YouTube Music" else "Listening as guest" },23,600)
                Spacer(Modifier.height(7.dp))
                Label(if(m.signedIn) "Likes and playlist changes sync to your account."
                    else "Sign in to bring your YouTube Music library here.",16,400,Soft,lines=4)
                Spacer(Modifier.height(18.dp))
                if (m.signedIn) {
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Action("Link web app", Icons.Rounded.Link) { m.panel=Overlay(Panel.LinkWeb) }
                        Action("Sign out", Icons.AutoMirrored.Rounded.Logout,primary=false) { m.panel=Overlay(Panel.SignOut) }
                    }
                } else Action("Sign in to YouTube Music",click=login)
            }
        }
        item {
            Section("Accent color")
            Box(Modifier.padding(horizontal=20.dp)) { Swatches() }
            Section("Playback")
            MenuLine(Icons.Rounded.GraphicEq,"Audio quality",m.quality.title) { m.panel=Overlay(Panel.Quality) }
            NormalizeSwitch()
            MenuLine(Icons.Rounded.Speed,"Playback speed",speedLabel(m.speed)) { m.panel=Overlay(Panel.Speed) }
            MenuLine(Icons.Rounded.Album,"Player artwork",
                if(m.displayVinyl) "Vinyl and sleeve" else "Full cover") { m.toggleArtwork() }
            Section("On this device")
            MenuLine(Icons.Rounded.History,"Clear recent activity","Searches and play history on this device") {
                m.clearRecent(); m.notify("History cleared")
            }
            Column(Modifier.padding(18.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(lerp(Ink,Accent,.23f),Surface1))).padding(21.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.mark),null,Modifier.size(43.dp),tint=Color.Unspecified)
                    Spacer(Modifier.width(10.dp))
                    Label("OverrideMusic",22,700)
                    Spacer(Modifier.weight(1f))
                    Label(BuildConfig.VERSION_NAME,14,600,Accent)
                }
                Spacer(Modifier.height(18.dp))
                Label("Made entirely by ChatGPT 6.3 Astra Max",17,600,lines=3)
                Label("Maintained by @cashhwocky",16,500,Accent,Modifier.padding(top=5.dp),lines=2)
                Label("Independent client with YouTube Music integration adapted from AlexLMP Revived.",
                    14,400,Soft,Modifier.padding(top=12.dp),lines=5)
            }
        }
    }
}

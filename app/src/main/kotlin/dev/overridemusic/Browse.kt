package dev.overridemusic

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*

@Composable
fun restoredList(key: String): LazyListState {
    val m = music
    val state = rememberLazyListState(m.offsets[key]?.first ?: 0, m.offsets[key]?.second ?: 0)
    DisposableEffect(state, key) {
        onDispose {
            m.offsets[key] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        }
    }
    return state
}

@Composable
fun Header(title: String, back: Boolean = false, refresh: (() -> Unit)? = null) {
    val m = music
    Row(Modifier.fillMaxWidth().padding(start=if(back) 4.dp else 20.dp,end=10.dp,top=8.dp,bottom=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if (back) Glyph(Icons.AutoMirrored.Rounded.ArrowBack,"Back") { m.back() }
        if (back) Label(title,24,700,modifier=Modifier.weight(1f))
        else Text(buildAnnotatedString {
            append(title)
            withStyle(SpanStyle(color=Accent)) { append(".") }
        },Modifier.weight(1f), fontFamily=Outfit,fontSize=43.sp,letterSpacing=(-1.4).sp,
            fontWeight=FontWeight.Bold,color=White,maxLines=1)
        if (refresh != null) Glyph(Icons.Rounded.Refresh,"Refresh",tint=Soft,click=refresh)
        if (!m.settings) Glyph(Icons.Rounded.Tune,"Settings",23,bg=Surface1) { m.settings=true }
    }
}

@Composable
fun Section(title: String, more: (() -> Unit)? = null) {
    Row(Modifier.padding(start=20.dp,end=10.dp,top=14.dp,bottom=6.dp).heightIn(min=44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(title,24,700,modifier=Modifier.weight(1f),lines=2)
        if (more != null) Glyph(Icons.Rounded.ChevronRight,"See all $title",26,Soft,click=more)
    }
}

@Composable
fun Notice(title: String, detail: String = "", retry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal=24.dp,vertical=24.dp)) {
        Label(title,20,600,lines=4)
        if (detail.isNotBlank()) Label(detail,16,400,Soft,Modifier.padding(top=6.dp),5)
        if (retry != null) TextButton(onClick=retry) { Label("Try again",16,600,Accent) }
    }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxWidth().padding(24.dp),Alignment.Center) {
        CircularProgressIndicator(Modifier.size(30.dp), strokeWidth=3.dp)
    }
}

@Composable
fun Chips(options: List<String>, active: Int, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        .padding(horizontal=18.dp,vertical=6.dp), Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, t ->
            val on = index==active
            Label(t,15,500,if (on) Ink else White,Modifier.clip(CircleShape)
                .background(if(on) Accent else Surface1).clickable { choose(index) }.padding(17.dp,11.dp))
        }
    }
}

@Composable
fun MusicRow(item: Item, onTap: () -> Unit, modifier: Modifier = Modifier,
             suffix: @Composable (() -> Unit)? = null) {
    val m = music
    val playing = m.deck.track?.id == item.id
    Row(modifier.fillMaxWidth().clickable(onClick = onTap).padding(start=18.dp,end=7.dp,top=7.dp,bottom=7.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Art(item,Modifier.size(55.dp))
        Column(Modifier.weight(1f).padding(horizontal=13.dp)) {
            Label(item.title,17,600,if(playing) Accent else White)
            Row(verticalAlignment=Alignment.CenterVertically) {
                if (item.playable && item.id in m.likedIds) {
                    Icon(Icons.Rounded.CheckCircle,null,Modifier.size(14.dp),Accent)
                    Spacer(Modifier.width(5.dp))
                }
                Label(item.subtitle.ifBlank { when(item.kind) {
                    Kind.Playlist -> "Playlist"
                    Kind.Album -> "Album"
                    Kind.Artist -> "Artist"
                    else -> "YouTube Music"
                } },14,400,Soft,Modifier.weight(1f,false))
                if (item.seconds > 0) Label("  ·  "+clock(item.seconds*1000L),13,400,Soft)
            }
        }
        if (suffix != null) suffix()
        else if (item.playable) Glyph(Icons.Rounded.MoreHoriz,"Options for ${item.title}",tint=Soft) {
            m.panel = Overlay(Panel.Options,item)
        } else Icon(Icons.Rounded.ChevronRight,null,Modifier.padding(10.dp),Soft)
    }
}

@Composable
fun Rail(shelf: Shelf) {
    val m = music
    Section(shelf.title)
    LazyRow(contentPadding = PaddingValues(horizontal=19.dp), horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        itemsIndexed(shelf.items) { index, item ->
            Column(Modifier.width(146.dp).clip(RoundedCornerShape(15.dp))
                .clickable { m.open(item, shelf.items, index) }.padding(bottom=5.dp)) {
                Art(item, Modifier.size(146.dp),17)
                Spacer(Modifier.height(9.dp))
                Label(item.title,16,600)
                if (item.subtitle.isNotEmpty()) Label(item.subtitle,14,400,Soft)
            }
        }
    }
}

@Composable
fun Home() {
    val m = music
    val songs = m.discovery
    LazyColumn(Modifier.fillMaxSize(),state=restoredList("home"),contentPadding=PaddingValues(bottom=18.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start=10.dp,end=14.dp,top=9.dp,bottom=14.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Brand()
                Spacer(Modifier.weight(1f))
                Glyph(Icons.Rounded.Refresh,"Refresh home",22,Soft) { m.loadHome() }
                Glyph(Icons.Rounded.Tune,"Settings",22,bg=Surface1) { m.settings=true }
            }
        }
        if (m.homeLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp)) }
        if (m.homeError!=null) item { Notice(m.homeError!!,"You can still search or open your library.") { m.loadHome() } }
        item { SpinCard({ m.playMix() }) }
        if (m.recent.isNotEmpty()) item { Rail(Shelf("Play it again",m.recent.take(12))) }
        if (songs.size > 1) {
            item { Section("Quick picks") { m.collection("quick","Quick picks",songs) } }
            val first = songs.take(4)
            items(first) { song -> MusicRow(song, { m.open(song,songs) }) }
        }
        items(m.home.filterNot { shelf -> songs.size > 1 && shelf.items.all { it.playable } &&
            shelf.items.all { songs.indexOf(it) in 0..10 } }) { shelf -> Rail(shelf) }
        if (m.homeLoading && m.home.isEmpty()) item { Loading() }
    }
}

@Composable
fun SearchBox(text: String, hint: String, update: (String) -> Unit, submit: () -> Unit = {}) {
    val focus = LocalFocusManager.current
    Row(Modifier.padding(horizontal=18.dp,vertical=6.dp).fillMaxWidth()
        .clip(CircleShape).background(Surface1).padding(start=16.dp,end=5.dp).heightIn(min=58.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search,null,Modifier.size(24.dp),Soft)
        BasicTextField(text,update,Modifier.weight(1f).padding(horizontal=12.dp,vertical=12.dp),
            singleLine = true, cursorBrush = SolidColor(Accent),
            textStyle=TextStyle(color=White,fontSize=18.sp,fontFamily=Outfit,fontWeight=FontWeight.Medium),
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={ focus.clearFocus(); submit() }),
            decorationBox={ editor ->
                Box { if (text.isEmpty()) Label(hint,17,400,Soft); editor() }
            })
        if (text.isNotEmpty()) Glyph(Icons.Rounded.Cancel,"Clear",22,Soft) { update("") }
    }
}

@Composable
fun Search() {
    val m = music
    Column {
        Header("Search")
        SearchBox(m.query,"Songs, artists or albums",{ m.search(it) }) { m.rememberQuery(); m.search(now=true) }
        Chips(Kind.entries.map { it.title }, m.kind.ordinal) { m.search(m.query, Kind.entries[it],true) }
        val list = restoredList("search")
        LaunchedEffect(m.query,m.kind) { if ("search" !in m.offsets) list.scrollToItem(0) }
        LazyColumn(state=list,contentPadding=PaddingValues(bottom=24.dp)) {
            when {
                m.query.isBlank() -> {
                    if (m.queries.isNotEmpty()) {
                        item { Section("Recent searches") }
                        items(m.queries) { q ->
                            MenuLine(Icons.Rounded.History,q) { m.search(q,now=true) }
                        }
                    }
                    item { Section("Explore sounds") }
                    itemsIndexed(listOf("Hip-hop" to "R&B","Pop" to "Alternative","Dance" to "Rock",
                        "Indie" to "Electronic","Latin" to "Jazz","Country" to "Soul")) { row,pair ->
                        Row(Modifier.padding(horizontal=17.dp,vertical=5.dp),Arrangement.spacedBy(10.dp)) {
                            listOf(pair.first,pair.second).forEachIndexed { col,name ->
                                val idx = row*2+col
                                val c = Shades[listOf(0,4,2,3,5,1,4,0,3,5,1,2)[idx]].second
                                Box(Modifier.weight(1f).height(106.dp).clip(RoundedCornerShape(21.dp))
                                    .background(Brush.linearGradient(listOf(lerp(Ink,c,.45f),lerp(Ink,c,.13f))))
                                    .clickable { m.search(name,Kind.Playlist,true) }) {
                                    GenrePrint(idx,c,Modifier.matchParentSize())
                                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                                        listOf(Ink.copy(.26f),Color.Transparent))))
                                    Label(name,20,700,modifier=Modifier.padding(14.dp))
                                }
                            }
                        }
                    }
                }
                m.searching -> item { Loading() }
                m.searchError != null -> item { Notice(m.searchError!!) { m.search(now=true) } }
                m.results.isEmpty() -> item { Notice("No results", "Try a different spelling or search category.") }
                else -> itemsIndexed(m.results) { i,t -> MusicRow(t,{ m.open(t,m.results,i) }) }
            }
        }
    }
}

@Composable
fun MenuLine(icon: ImageVector, title: String, detail: String = "", color: Color = White, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(21.dp,14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(25.dp),color)
        Column(Modifier.weight(1f).padding(horizontal=17.dp)) {
            Label(title,17,500,color,lines=2)
            if (detail.isNotBlank()) Label(detail,14,400,Soft,lines=3)
        }
        Icon(Icons.Rounded.ChevronRight,null,Modifier.size(20.dp),Soft)
    }
}

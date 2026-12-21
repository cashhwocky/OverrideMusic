package dev.overridemusic

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Panels(p: Overlay) {
    val m = music
    val page = m.detail
    val song = p.song
    val login = LocalLogin.current
    val context = LocalContext.current
    val dismiss: () -> Unit = { m.panel = null }
    if (p.type==Panel.LinkWeb) { LinkWebDialog(dismiss); return }
    val isName = p.type==Panel.NewList || p.type==Panel.Rename
    if (isName || p.type==Panel.Remove || p.type==Panel.SignOut) {
        val title = when(p.type) {
            Panel.NewList -> "New private playlist"
            Panel.Rename -> "Rename playlist"
            Panel.Remove -> "Remove this song?"
            else -> "Sign out?"
        }
        var name by rememberSaveable(p.type) { mutableStateOf(if(p.type==Panel.Rename) page?.item?.title.orEmpty() else "") }
        AlertDialog(onDismissRequest=dismiss,title={ Label(title,24,700,lines=2) },text={
            if (isName) OutlinedTextField(name,{ name=it.take(120) },singleLine=true,label={ Text("Playlist name") })
            else Label(if (song!=null) "Remove “${song.title}” from “${page?.item?.title}” on YouTube Music?"
                else "Playback will stop and this device’s recent history will be cleared.",16,400,Soft,lines=6)
        }, confirmButton={
            TextButton(enabled=!isName || name.isNotBlank(),onClick={
                when(p.type) {
                    Panel.NewList -> m.create(name.trim(),song)
                    Panel.Rename -> page?.let { m.edit(it.item.id, PlaylistEdit.Rename(name)) }
                    Panel.Remove -> if (page!=null && song?.entry!=null) m.edit(page.item.id,PlaylistEdit.Remove(song.id,song.entry))
                    else -> m.signOut()
                }
            }) { Text(when(p.type) { Panel.NewList -> "Create"; Panel.Remove -> "Remove"; Panel.Rename -> "Save"; else -> "Sign out" }) }
        }, dismissButton={ TextButton(onClick=dismiss) { Text("Cancel") } })
        return
    }
    ModalBottomSheet(onDismissRequest=dismiss, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=Surface1) {
        Column(Modifier.fillMaxWidth().padding(bottom=16.dp).imePadding()) {
            when(p.type) {
                Panel.Quality -> QualityPanel()
                Panel.Speed -> SpeedPanel()
                Panel.Timer -> TimerPanel()
                Panel.Mixes -> MixPanel()
                Panel.Queue -> QueuePanel()
                Panel.Lyrics -> Lyrics(m.deck.track ?: song!!)
                Panel.Playlists -> if (song != null) {
                    Section("Add to playlist")
                    if (song.id in m.likedIds) {
                        MenuLine(Icons.Rounded.RemoveCircleOutline,"Unlike","Remove from liked songs") {
                            dismiss()
                            if (song.id in m.likedIds) m.like(song)
                        }
                        HorizontalDivider(Modifier.padding(horizontal=21.dp), color=Surface2)
                    }
                    if (m.signedIn) {
                        MenuLine(Icons.Rounded.Add,"New private playlist",color=Accent) {
                            m.panel=Overlay(Panel.NewList,song)
                        }
                        if (m.libraryLoading) Loading()
                        if (m.libraryError != null) Notice(m.libraryError!!) { m.sync() }
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max=480.dp)) {
                            items(m.playlists) { list ->
                                MusicRow(list,{ m.edit(list.id,PlaylistEdit.Add(song.id)) })
                            }
                        }
                    } else {
                        MenuLine(Icons.AutoMirrored.Rounded.PlaylistAdd,"Sign in to YouTube Music",
                            "Choose a playlist from your library",Accent) { dismiss(); login() }
                    }
                }
                Panel.AddSong -> if (page!=null) AddSong(page)
                Panel.Options -> if (song!=null) {
                    val liked = song.id in m.likedIds
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        MusicRow(song,{ dismiss(); m.open(song) }) {}
                        HorizontalDivider(Modifier.padding(16.dp),color=Surface2)
                        if (p.row>=0 && page?.owned==true && song.entry != null && page.tracks.getOrNull(p.row)==song) {
                            val i = p.row
                            fun move(target: String?) { m.edit(page.item.id, PlaylistEdit.Move(song.entry,target)) }
                            page.tracks.getOrNull(i-1)?.entry?.let { before ->
                                MenuLine(Icons.Rounded.ArrowUpward,"Move up") { move(before) }
                            }
                            if (i < page.tracks.lastIndex && (i+1 == page.tracks.lastIndex || page.tracks[i+2].entry!=null)) {
                                MenuLine(Icons.Rounded.ArrowDownward,"Move down") { move(page.tracks.getOrNull(i+2)?.entry) }
                            }
                            MenuLine(Icons.Rounded.RemoveCircleOutline,"Remove from playlist",color=Accent) {
                                m.panel = Overlay(Panel.Remove,song)
                            }
                        }
                        MenuLine(if(liked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                            if(liked) "Remove from liked songs" else "Save to liked songs") { dismiss(); m.like(song) }
                        MenuLine(Icons.AutoMirrored.Rounded.PlaylistAdd,"Add to playlist",
                            if(!m.signedIn) "Sign in to YouTube Music" else "") {
                            if(m.signedIn) m.panel=Overlay(Panel.Playlists,song) else { dismiss(); login() }
                        }
                        MenuLine(Icons.AutoMirrored.Rounded.PlaylistPlay,"Play next") { dismiss(); m.deck.insert(song,true) }
                        MenuLine(Icons.AutoMirrored.Rounded.QueueMusic,"Add to queue") { dismiss(); m.deck.insert(song,false) }
                        if (song.subtitle.isNotBlank()) MenuLine(Icons.Rounded.Person,"Find artist") {
                            m.navigate(Tab.Search); m.search(song.subtitle,Kind.Artist,true)
                        }
                        if (song.id == m.deck.track?.id) {
                            MenuLine(Icons.Rounded.Speed,"Playback speed",speedLabel(m.speed)) {
                                m.panel=Overlay(Panel.Speed)
                            }
                            val position = remember(song.id) { m.deck.position / 1000 }
                            if (position > 0) MenuLine(Icons.Rounded.Link, "Share from ${clock(position * 1000)}") {
                                dismiss()
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, "${song.link}&t=${position}s")
                                context.startActivity(Intent.createChooser(send,null))
                            }
                        }
                        MenuLine(Icons.Rounded.Share,"Share song") {
                            dismiss()
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, song.link)
                            context.startActivity(Intent.createChooser(send,null))
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun AddSong(page: Detail) {
    val m = music
    var input by rememberSaveable { mutableStateOf("") }
    var choices by remember { mutableStateOf<List<Item>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(input) {
        error=false
        busy=false
        choices=emptyList()
        if(input.isNotBlank()) {
            busy=true
            delay(420)
            try { choices=withContext(Dispatchers.IO) { Catalog.search(input,Kind.Song) } }
            catch(e: Exception) { if (e is CancellationException) throw e; error=true }
            busy=false
        }
    }
    Section("Add to ${page.item.title}")
    SearchBox(input,"Find a song",{input=it})
    if (busy) Loading()
    if (error) Notice("Search failed. Try again.")
    if (input.isBlank()) Section("Liked and recent")
    val suggestions = if(input.isBlank()) (m.likes + m.recent).distinctBy { it.id } else choices
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=460.dp)) {
        items(suggestions) { song ->
            MusicRow(song,{ m.edit(page.item.id,PlaylistEdit.Add(song.id)) }) {
                Icon(Icons.Rounded.Add,"Add to playlist",Modifier.padding(12.dp),Accent)
            }
        }
    }
}

@Composable
private fun QueuePanel() {
    val m = music
    val deck = m.deck
    val state = rememberLazyListState(deck.index.coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val remaining = remember(deck.queue,deck.index) {
        deck.queue.drop(deck.index+1).sumOf { it.seconds.toLong() } * 1000
    }
    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=12.dp,top=8.dp,bottom=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label("Queue  ·  ${deck.queue.size}",24,700)
            val left = ((remaining+(deck.duration-deck.position).coerceAtLeast(0))/m.speed/60000).roundToInt()
            if (left > 0 && !deck.shuffle) Label("About $left min left",14,400,Soft)
        }
        TextButton(onClick={ scope.launch { state.animateScrollToItem(deck.index.coerceAtLeast(0)) } }) {
            Label("Now playing",15,600,Accent)
        }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=560.dp), state=state) {
        itemsIndexed(deck.queue) { i, item ->
            MusicRow(item,{ deck.jump(i); m.panel=null }) {
                if (i==deck.index) Icon(Icons.Rounded.GraphicEq,"Playing",Modifier.padding(12.dp),Accent)
                else {
                    if (i>0) Glyph(Icons.Rounded.ArrowUpward,"Move up",21) { deck.move(i,i-1) }
                    if (i<deck.queue.lastIndex) Glyph(Icons.Rounded.ArrowDownward,"Move down",21) { deck.move(i,i+1) }
                    Glyph(Icons.Rounded.Close,"Remove",21,Soft) { deck.remove(i) }
                }
            }
        }
    }
}

@Composable
private fun Lyrics(song: Item) {
    var words by remember(song.id) { mutableStateOf<Fields?>(null) }
    var error by remember(song.id) { mutableStateOf(false) }
    var attempt by remember(song.id) { mutableIntStateOf(0) }
    LaunchedEffect(song.id,attempt) {
        error = false
        try { words = withContext(Dispatchers.IO) { Account.lyrics(song.id) ?: emptyMap() } }
        catch(e: Exception) { if(e is CancellationException) throw e; error=true }
    }
    val m = music
    val view = LocalView.current
    DisposableEffect(view) {
        val before = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = before }
    }
    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=12.dp,top=8.dp,bottom=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label("Lyrics",24,700)
            Label(song.title,15,500,Accent)
        }
        Glyph(Icons.Rounded.TextDecrease,"Smaller lyrics") { m.resizeLyrics(-2) }
        Glyph(Icons.Rounded.TextIncrease,"Larger lyrics") { m.resizeLyrics(2) }
    }
    when {
        error -> Notice("Couldn’t load lyrics.") { attempt++ }
        words==null -> Loading()
        words!!.isEmpty() -> Notice("No lyrics available for this song.")
        else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max=570.dp),contentPadding=PaddingValues(22.dp)) {
            items(words!!.str("plain").lines()) { line ->
                Label(line,m.lyricSize,600,modifier=Modifier.padding(bottom=10.dp),lines=16)
            }
            item { Label(words!!.str("source"),14,400,Soft,lines=4) }
        }
    }
}


private const val WEB_SERVER = "https://czvuyxdbbzradtpfhojr.supabase.co/functions/v1/overridemusic"

/** Shows a short code that signs the web app (iPhone) in with this app's YouTube Music session. */
@Composable
private fun LinkWebDialog(dismiss: () -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        code = null; error = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val cookies = WebSession.cookies() ?: error("Sign in to YouTube Music first.")
                val conn = java.net.URL("$WEB_SERVER/account/link-create").openConnection() as java.net.HttpURLConnection
                try {
                    conn.connectTimeout = 15_000; conn.readTimeout = 20_000
                    conn.requestMethod = "POST"; conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(org.json.JSONObject().put("cookie", cookies).toString().toByteArray()) }
                    val ok = conn.responseCode in 200..299
                    val text = (if (ok) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                    val j = runCatching { org.json.JSONObject(text) }.getOrNull()
                    if (!ok) error(j?.optString("error")?.ifEmpty { null } ?: "The web server didn't answer (HTTP ${conn.responseCode}).")
                    j?.optString("code")?.ifEmpty { null } ?: error("The web server didn't send a code.")
                } finally { conn.disconnect() }
            }
        }
        result.onSuccess { code = it }.onFailure { error = it.message ?: "Couldn't make a code. Check your internet." }
    }
    AlertDialog(onDismissRequest=dismiss, title={ Label("Link web app",24,700) }, text={
        Column {
            Label("Open OverrideMusic on your iPhone or computer, tap Sign in to YouTube Music and type this code.",16,400,Soft,lines=5)
            Spacer(Modifier.height(20.dp))
            when {
                code != null -> Label(code!!,36,700,lines=1)
                error != null -> Label(error!!,16,500,lines=5)
                else -> CircularProgressIndicator(color=BrandMid)
            }
            if (code != null) {
                Spacer(Modifier.height(12.dp))
                Label("Works once, for 10 minutes. Only share it with your own devices.",14,400,Soft,lines=3)
            }
        }
    }, confirmButton={ TextButton(onClick=dismiss) { Text("Done") } },
       dismissButton={ TextButton(onClick={ tries++ }) { Text("New code") } })
}

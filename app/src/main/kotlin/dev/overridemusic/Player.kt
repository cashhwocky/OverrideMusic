package dev.overridemusic

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale

@Composable
fun PlayerScreen(track: Item) {
    val m = music
    val deck = m.deck
    val liked = track.id in m.likedIds
    val login = LocalLogin.current
    val verification = deck.failed && YtMusicBridge.needsLogin(track.id)
    Box(Modifier.fillMaxSize().background(Ink)) {
        Crossfade(track.image, label="Cover glow") { image ->
            if (image.isNotEmpty()) AsyncImage(image,null,
                Modifier.fillMaxSize().alpha(.39f).blur(75.dp),contentScale=ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Ink.copy(.21f),Ink.copy(.48f),Ink))))
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),contentAlignment=Alignment.Center) {
            val h = maxHeight
            val width = maxWidth
            val compact = h<680.dp
            val margin = if (compact) 20.dp else 26.dp
            Column(Modifier.widthIn(max=525.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min=h).padding(horizontal=margin),horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.SpaceEvenly) {
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.SpaceBetween) {
                    Glyph(Icons.Rounded.KeyboardArrowDown,"Minimize",32) { m.expanded=false }
                    Label("Now playing",17,600)
                    Glyph(Icons.Rounded.MoreHoriz,"Track options",28) { m.panel=Overlay(Panel.Options,track) }
                }
                val artSize = minOf(width-margin*2, (h*.46f).coerceAtLeast(225.dp),465.dp)
                val scale by animateFloatAsState(if(deck.active) 1f else .94f, spring(stiffness=290f),label="Cover lift")
                Box(Modifier.size(artSize).scale(scale).shadow(18.dp,RoundedCornerShape(28.dp))
                    .pointerInput(track.id) {
                        var distance = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { distance = 0f },
                            onHorizontalDrag = { change, dx -> change.consume(); distance += dx },
                            onDragEnd = { if (kotlin.math.abs(distance) > size.width*.21f) deck.skip(distance < 0f) }
                        )
                    }) {
                    Crossfade(track, label="Cover") { current -> Art(current,Modifier.fillMaxSize(),28) }
                }
                Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end=10.dp)) {
                        Label(track.title,if(compact) 25 else 29,700,lines=2)
                        Label(track.subtitle,18,400,White.copy(.77f),Modifier.clickable {
                            m.navigate(Tab.Search); m.search(track.subtitle,Kind.Artist,true)
                        }.padding(top=5.dp,bottom=4.dp))
                    }
                    if (track.id in m.pendingLikes) CircularProgressIndicator(Modifier.size(30.dp),strokeWidth=3.dp)
                    else Glyph(if (liked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                        if (liked && m.signedIn) "Choose playlist" else if(liked) "Unlike" else "Save to liked songs",
                        36,if(liked) Accent else White) { m.save(track) }
                }
                Column {
                    var scrubbing by remember(track.id) { mutableStateOf<Float?>(null) }
                    val progress = scrubbing ?: (deck.position.toFloat()/deck.duration.coerceAtLeast(1)).coerceIn(0f,1f)
                    Slider(progress,{ scrubbing=it },enabled=deck.duration>0,
                        onValueChangeFinished={ scrubbing?.let { deck.seek((it*deck.duration).toLong()) }; scrubbing=null },
                        colors=SliderDefaults.colors(thumbColor=White,activeTrackColor=White,
                            inactiveTrackColor=White.copy(.23f)))
                    Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween,Alignment.CenterVertically) {
                        Label(clock((progress*deck.duration).toLong()),13,400,Soft)
                        Label(when {
                            verification -> "Sign-in required"
                            deck.failed -> "Unavailable · Tap retry"
                            deck.waiting -> "Buffering…"
                            else -> deck.quality
                        },13,500,if(deck.failed) Accent else Soft)
                        Label(if(deck.duration>0) clock(deck.duration) else "–:––",13,400,Soft)
                    }
                }
                if (verification) {
                    Action("Sign in to YouTube Music",modifier=Modifier.padding(top=12.dp),click=login)
                }
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp),Arrangement.SpaceBetween,Alignment.CenterVertically) {
                    Glyph(Icons.Rounded.Shuffle,"Shuffle",24,if(deck.shuffle) Accent else Soft) { deck.toggleShuffle() }
                    Glyph(Icons.Rounded.SkipPrevious,"Previous",38,button=52) { deck.skip(false) }
                    Box(contentAlignment=Alignment.Center) {
                        Glyph(when {
                            deck.failed -> Icons.Rounded.Refresh
                            deck.active -> Icons.Rounded.Pause
                            else -> Icons.Rounded.PlayArrow
                        },"Play or pause",43,Ink,Accent,if(compact) 72 else 80) { deck.toggle() }
                        if (deck.waiting) CircularProgressIndicator(Modifier.matchParentSize(),color=White,strokeWidth=2.dp)
                    }
                    Glyph(Icons.Rounded.SkipNext,"Next",38,button=52) { deck.skip(true) }
                    Glyph(if(deck.repeat==Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Repeat",25,if(deck.repeat!=Player.REPEAT_MODE_OFF) Accent else Soft) { deck.cycleRepeat() }
                }
                Row(Modifier.fillMaxWidth().padding(bottom=12.dp),Arrangement.spacedBy(12.dp)) {
                    Action("Lyrics",Icons.Rounded.FormatQuote,Modifier.weight(1f),false) { m.panel=Overlay(Panel.Lyrics,track) }
                    Action("Queue",Icons.AutoMirrored.Rounded.QueueMusic,Modifier.weight(1f),false) { m.panel=Overlay(Panel.Queue) }
                }
            }
        }
    }
}

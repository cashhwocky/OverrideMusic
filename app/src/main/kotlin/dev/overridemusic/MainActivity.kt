package dev.overridemusic

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    val model: Music by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val darkBars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle=darkBars, navigationBarStyle=darkBars)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced=false
        setContent {
            val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                if (it.resultCode == RESULT_OK) model.finishSetup(true)
                else model.notify("Sign-in closed. You can try again in Settings.")
            }
            OverrideTheme(model.accent) {
                CompositionLocalProvider(LocalMusic provides model,
                    LocalLogin provides { login.launch(Intent(this@MainActivity, LoginActivity::class.java)) }) {
                    Root()
                }
            }
        }
    }
}

@Composable
private fun Root() {
    val m = music
    val host = remember { SnackbarHostState() }
    LaunchedEffect(m) {
        m.messages.collect { message ->
            host.currentSnackbarData?.dismiss()
            launch { host.showSnackbar(message, duration = SnackbarDuration.Short) }
        }
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        if (m.setup) Setup() else MainScreen()
        // Passive notifications must not swallow the next touch on the cover or a control.
        SnackbarHost(host, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top=56.dp)) { message ->
            Box(Modifier.padding(horizontal=16.dp,vertical=8.dp).widthIn(max=460.dp)
                .clip(RoundedCornerShape(19.dp)).background(Surface2).padding(18.dp,12.dp)) {
                Label(message.visuals.message,15,500,lines=4)
            }
        }
    }
}

@Composable
private fun MainScreen() {
    val m = music
    val deck = m.deck
    val owner = LocalLifecycleOwner.current
    val focus = LocalFocusManager.current
    LaunchedEffect(deck.track, owner) {
        if (deck.track != null) owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                deck.tick()
                delay(if (deck.active) 350L else 950L)
            }
        } else m.expanded = false
    }
    LaunchedEffect(m.expanded, m.detail?.item?.id, m.tab, m.settings) { focus.clearFocus() }
    BackHandler(m.expanded || m.detail != null || m.tab != Tab.Home || m.settings) { m.back() }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
        WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Ambient(Modifier.matchParentSize())
            when {
                m.settings -> Settings()
                m.detail != null -> DetailScreen(m.detail!!)
                m.tab == Tab.Home -> Home()
                m.tab == Tab.Search -> Search()
                else -> Library()
            }
        }
        BottomBar()
    }
    AnimatedVisibility(m.expanded && deck.track != null,
        enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        deck.track?.let { PlayerScreen(it) }
    }
    m.panel?.let { Panels(it) }
}

@Composable
private fun BottomBar() {
    val m = music
    val deck = m.deck
    val track = deck.track
    val tone = Accent
    Column(Modifier.fillMaxWidth().background(Ink).navigationBarsPadding()) {
        if (track != null) {
            Column(Modifier.padding(horizontal=12.dp,vertical=4.dp).fillMaxWidth().playerGestures()
                .clip(RoundedCornerShape(21.dp)).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(
                    androidx.compose.ui.graphics.lerp(Surface1,tone,.25f), Surface1)))
                .border(1.dp,tone.copy(.21f),RoundedCornerShape(21.dp))
                .clickable { m.expanded = true }) {
                Row(Modifier.fillMaxWidth().padding(9.dp,8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Art(track, Modifier.size(46.dp), 14)
                    Column(Modifier.weight(1f).padding(horizontal=11.dp)) {
                        Label(track.title,16,600)
                        Label(if (deck.failed) "Unavailable · Tap to retry" else track.subtitle,13,400,White.copy(.75f))
                    }
                    if (track.id in m.pendingLikes) Box(Modifier.size(48.dp), Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
                    } else Glyph(if (track.id in m.likedIds) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                        if (track.id in m.likedIds) "Manage saved song" else "Save",
                        tint=if(track.id in m.likedIds) tone else White) { m.save(track) }
                    Glyph(if(deck.failed) Icons.Rounded.Refresh else if (deck.active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play or pause",32) { deck.toggle() }
                    Glyph(Icons.Rounded.SkipNext, "Next",27) { deck.skip(true) }
                }
                Box(Modifier.padding(horizontal=14.dp).fillMaxWidth().height(2.dp).background(White.copy(.12f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(
                        (deck.position.toFloat()/deck.duration.coerceAtLeast(1L)).coerceIn(0f,1f)).background(tone))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
            Tab.entries.forEach { tab ->
                val selected = m.tab==tab && !m.settings
                val tint = if (selected) tone else Soft
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .clickable { m.navigate(tab) }.padding(vertical=6.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                    Icon(when(tab) {
                        Tab.Home -> Icons.Rounded.Home
                        Tab.Search -> Icons.Rounded.Search
                        Tab.Library -> Icons.Rounded.LibraryMusic
                    }, null,Modifier.size(27.dp), tint)
                    Label(tab.label,13,if (selected) 600 else 400,tint)
                }
            }
        }
    }
}

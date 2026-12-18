package dev.overridemusic

import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
fun Ambient(modifier: Modifier = Modifier) {
    val tone = Accent
    Canvas(modifier) {
        val c = Offset(size.width*.78f,size.height*.08f)
        val length = minOf(size.width*1.18f,size.height*.83f)
        drawCircle(Brush.radialGradient(listOf(tone.copy(.22f),tone.copy(.06f),Color.Transparent),
            c,length),length,c)
    }
}

@Composable
fun SpinCard(onPlay: () -> Unit, controls: Boolean = true) {
    val m = music
    val tone = Accent
    val turn = phase()
    val shape = RoundedCornerShape(31.dp)
    val count = m.mix.size
    val mins = (m.mix.sumOf(Mix::seconds)+30)/60
    val pink = Color(0xFFFF4F97)
    val dark = lerp(Ink,tone,.11f)
    val edge = lerp(tone,pink,.58f)
    Box(Modifier.padding(horizontal=17.dp,vertical=5.dp).fillMaxWidth()
        .clip(shape).background(Brush.linearGradient(listOf(Surface1,dark,edge)))
        .border(1.dp, White.copy(.15f),shape)) {
        Canvas(Modifier.matchParentSize()) {
            val r = minOf(this.size.width*.345f,this.size.height*.565f)
            val c = Offset(this.size.width*.83f, this.size.height*.43f)
            drawCircle(Brush.radialGradient(listOf(tone,tone.copy(.74f),Color.Transparent),c,r*1.5f),r*1.5f,c)
            for (i in 1..4) drawCircle(White.copy(.32f),r*(1+.082f*i),c,style=Stroke(.6.dp.toPx()))
            vinyl(c,r,turn.value,tone)
            rotate(-32f,c) {
                val p = c-Offset(r*1.42f,r*.38f)
                drawArc(Brush.horizontalGradient(listOf(pink,tone,White)), 0f,190f,false,p,Size(r*2.84f,r*.76f),
                    style=Stroke(1.2.dp.toPx()))
            }
            star(c-Offset(r*.86f,r*.51f),r*.124f)
            star(c+Offset(-r*.62f,r*.91f),r*.084f)
            drawRect(Brush.horizontalGradient(listOf(Ink.copy(.38f),Color.Transparent)))
        }
        Column(Modifier.padding(21.dp,20.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq,null,Modifier.size(17.dp),tone)
                Label("  "+m.pool.title,14,500,White)
            }
            Spacer(Modifier.height(12.dp))
            Label("Daily",44,700)
            Label("spin.",44,700,tone)
            Spacer(Modifier.height(6.dp))
            Label(if(count==0) { if(m.loadingPicks) "Finding songs…" else "Make a mix" }
                else "$count songs  ·  $mins min",14,400,White.copy(.87f))
            Spacer(Modifier.height(17.dp))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Action(if(controls) "Play mix" else "Play",Icons.Rounded.PlayArrow,click=onPlay)
                if(controls) Glyph(Icons.Rounded.Tune,"Tune mix",23,White,Ink.copy(.55f),52) { m.panel=Overlay(Panel.Mixes) }
                else Glyph(Icons.Rounded.Shuffle,"Remix",23,White,Ink.copy(.54f),52) { m.remix++ }
            }
        }
    }
}

@Composable
fun MixPanel() {
    val m = music
    val list = m.mix
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=680.dp),contentPadding=PaddingValues(bottom=22.dp)) {
        item {
            SpinCard({ m.playMix() },false)
            Chips(Pool.entries.map { it.title },m.pool.ordinal) { m.pool=Pool.entries[it] }
            val options = listOf(15,30,45,60)
            Chips(options.map { "$it min" },options.indexOf(m.mixMinutes)) { m.mixMinutes=options[it] }
        }
        if (list.isEmpty()) {
            if (m.loadingPicks || m.likesLoading) item { Loading() }
            else item { Notice("No songs in this mix yet", "Try another source or like a few songs first.") }
        } else {
            item { Section("In this mix") }
            itemsIndexed(list) { i,t -> MusicRow(t,{ m.open(t,list,i) }) }
        }
    }
}

@Composable
fun TimerPanel() {
    val m = music
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Sleep.until) {
        while (Sleep.until>0) { now=SystemClock.elapsedRealtime(); delay(1000) }
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Section("Sleep timer")
        if (Sleep.enabled) MenuLine(Icons.Rounded.Close,"Cancel timer",
            if (Sleep.atEnd) "Pausing after this song" else "Pausing in "+clock(Sleep.until-now),Accent) {
            Sleep.cancel(); m.panel=null
        }
        for (minutes in listOf(0,15,30,45,60,90)) {
            val label = if (minutes==0) "End of this song" else "$minutes minutes"
            MenuLine(if(minutes==0) Icons.Rounded.MusicNote else Icons.Rounded.Bedtime,label) {
                Sleep.arm(minutes)
                m.panel=null
                m.notify(if(minutes==0) "Pausing after this song" else "Pausing in $minutes minutes")
            }
        }
    }
}

@Composable
fun LikedSleeve(modifier: Modifier) {
    val tone = Accent
    val turn = phase()
    Box(modifier,Alignment.CenterStart) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.height*.486f
            val c = Offset(size.width-r,center.y)
            vinyl(c,r,turn.value,tone)
        }
        Box(Modifier.fillMaxHeight().aspectRatio(1f).rotate(-9f).shadow(6.dp,RoundedCornerShape(13.dp))
            .clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(Color(0xFFFFDF91),tone,
                Color(0xFFFF529D), Color(0xFF924CF4))))) {
            Canvas(Modifier.matchParentSize()) {
                repeat(14) { drawCircle(Ink.copy(.85f), size.width*(.26f+it*.054f),
                    Offset(size.width,size.height), style=Stroke(size.width*.024f)) }
            }
            Icon(Icons.Rounded.Favorite,null,Modifier.fillMaxSize(.61f).padding(9.dp), Ink)
        }
    }
}

@Composable
fun GenrePrint(index: Int, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.height*.47f
        val c = Offset(size.width-r*.6f,center.y+r*.3f)
        val stroke = Stroke(1.7.dp.toPx())
        when(index%5) {
            0 -> vinyl(c,r*1.13f,28f,color)
            1 -> repeat(25) { i ->
                rotate(7.2f*i,c) {
                    drawRoundRect(color.copy(.74f), c-Offset(r*.9f,r*.26f), Size(r*1.8f,r*.52f),
                        CornerRadius(r*.24f),style=Stroke(1.dp.toPx()))
                }
            }
            2 -> repeat(18) { i ->
                drawCircle(if(i%3==0) White.copy(.52f) else color.copy(.85f),r*(.05f+i*.074f),c,
                    style=stroke)
            }
            3 -> repeat(14) { i ->
                val y = center.y+.125f*r*i-r
                val path = Path().apply {
                    moveTo(c.x-r*1.43f,y+r*.44f)
                    cubicTo(c.x-.6f*r,y+1.2f*r,c.x-.48f*r,y-.95f*r,c.x+1.2f*r,y)
                }
                drawPath(path,if(i%4==0) White.copy(.56f) else color,style=stroke)
            }
            else -> repeat(18) { i ->
                rotate(20f*i,c) { drawLine(if(i%3==0) White else color,c+Offset(r*.32f,0f),
                    c+Offset(r*1.13f,0f),r*.083f,StrokeCap.Round) }
            }
        }
        star(c-Offset(.75f*r,.83f*r),r*.108f)
    }
}

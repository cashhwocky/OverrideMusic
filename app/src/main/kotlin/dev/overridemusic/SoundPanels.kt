package dev.overridemusic

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun NormalizeSwitch() {
    val m = music
    Row(Modifier.fillMaxWidth().toggleable(m.normalize, role=Role.Switch, onValueChange=m::normalizeAudio)
        .padding(horizontal=21.dp, vertical=13.dp), verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Rounded.Equalizer, null, Modifier.size(25.dp), if (m.normalize) Accent else White)
        Column(Modifier.weight(1f).padding(horizontal=17.dp)) {
            Label("Normalize volume",17,500,lines=2)
            Label("Soften loud passages without boosting quiet ones.",14,400,Soft,lines=4)
        }
        Switch(checked=m.normalize,onCheckedChange=null)
    }
}

@Composable
fun QualityPanel() {
    val m = music
    val deck = m.deck
    val track = deck.track
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Section("Audio quality")
        if (track != null) {
            Row(Modifier.padding(horizontal=18.dp,vertical=8.dp).fillMaxWidth()
                .clip(RoundedCornerShape(22.dp)).background(Brush.horizontalGradient(
                    listOf(lerp(Surface1, Accent, .25f), Surface2))).padding(13.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Art(track, Modifier.size(50.dp),12)
                Column(Modifier.weight(1f).padding(horizontal=13.dp)) {
                    Label(track.title,17,600)
                    Label(when {
                        deck.failed -> "Stream unavailable"
                        deck.waiting -> "Buffering…"
                        else -> deck.quality.ifEmpty { "Waiting for stream details" }
                    },14,500,Accent,lines=2)
                }
                Icon(Icons.Rounded.GraphicEq,null,Modifier.size(29.dp),Accent)
            }
        }
        Column(Modifier.selectableGroup().padding(horizontal=16.dp,vertical=6.dp)) {
            StreamQuality.entries.forEach { choice ->
                val selected = choice == m.quality
                val tone = if (selected) Accent else Soft
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(if (selected) Accent.copy(.095f) else Surface1)
                    .selectable(selected,role=Role.RadioButton) {
                        m.panel=null
                        m.chooseQuality(choice)
                    }.padding(14.dp,14.dp), verticalAlignment=Alignment.CenterVertically) {
                    Row(horizontalArrangement=Arrangement.spacedBy(2.dp), verticalAlignment=Alignment.Bottom) {
                        repeat(4) { i ->
                            Box(Modifier.size(5.dp,(7+i*5).dp).clip(CircleShape)
                                .background(if (i < 4-choice.ordinal) tone else White.copy(.15f)))
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal=15.dp)) {
                        Label(choice.title,18,600,if (selected) Accent else White,lines=2)
                        Label(choice.detail,14,400,Soft,lines=2)
                    }
                    Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        null, Modifier.size(24.dp),tone)
                }
            }
        }
        Label("Applies to this song and the next ones. Available bitrates vary by song and account.",
            14,400,Soft,Modifier.padding(23.dp,8.dp),lines=5)
        HorizontalDivider(Modifier.padding(horizontal=20.dp,vertical=8.dp),color=Surface2)
        NormalizeSwitch()
        MenuLine(Icons.Rounded.Speed,"Playback speed",speedLabel(m.speed)) { m.panel=Overlay(Panel.Speed) }
    }
}

fun speedLabel(speed: Float) = String.format(Locale.ROOT,"%.2f",speed).trimEnd('0').trimEnd('.')+"×"

@Composable
fun SpeedPanel() {
    val m = music
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=14.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Label("Playback speed",24,700)
        Row(Modifier.fillMaxWidth().padding(vertical=18.dp),Arrangement.SpaceEvenly,Alignment.CenterVertically) {
            Glyph(Icons.Rounded.Remove,"Slower",bg=Surface2) { m.chooseSpeed(((m.speed*20).roundToInt()-1)/20f) }
            Label(speedLabel(m.speed),44,700,Accent)
            Glyph(Icons.Rounded.Add,"Faster",bg=Surface2) { m.chooseSpeed(((m.speed*20).roundToInt()+1)/20f) }
        }
        Slider(m.speed, { m.chooseSpeed((it*20).roundToInt()/20f) },valueRange=.5f..2f,steps=29)
        Row(Modifier.fillMaxWidth().padding(vertical=12.dp),Arrangement.SpaceEvenly) {
            listOf(.5f,.75f,1f,1.25f,1.5f,2f).forEach { rate ->
                Label(speedLabel(rate),14,600,if (rate==m.speed) Ink else White,
                    Modifier.clip(CircleShape).background(if (rate==m.speed) Accent else Surface2)
                        .clickable { m.chooseSpeed(rate) }.padding(7.dp,11.dp))
            }
        }
        Action("Done",modifier=Modifier.padding(top=12.dp).fillMaxWidth()) { m.panel=null }
    }
}

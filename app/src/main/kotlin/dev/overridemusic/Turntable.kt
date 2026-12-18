package dev.overridemusic

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.*

@Composable
fun Turntable(track: Item, modifier: Modifier) {
    val m=music
    val deck=m.deck
    val tone=Accent
    val disc=m.displayVinyl
    val motion by animateFloatAsState(if(disc) 1f else 0f, spring(.84f,285f),label="Sleeve")
    val lifted by animateFloatAsState(if(deck.active) 1f else 0f, tween(450), label="Record lift")
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(deck.active, disc) {
        if(deck.active && disc) {
            rotation.animateTo(rotation.value+360f,infiniteRepeatable(
                tween(18000,easing=LinearEasing),RepeatMode.Restart))
        }
    }
    Box(modifier.pointerInput(track.id) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart={ distance=0f },
            onHorizontalDrag={ change, dx -> change.consume(); distance+=dx },
            onDragEnd={ if(abs(distance)>size.width*.22f) deck.skip(distance<0) }
        )
    }.clickable(onClickLabel="Switch artwork view") { m.toggleArtwork() },contentAlignment=Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            if (motion<=.01f) return@Canvas
            val u = size.minDimension
            val r = u*.367f
            val c = center+Offset(u*(.051f+.077f*lifted)*motion,-u*.035f)
            drawCircle(Brush.radialGradient(listOf(tone.copy(.59f),Color.Transparent),c,u*.61f),u*.61f,c)
            repeat(3) { drawCircle(White.copy(.16f),r*(1.06f+.069f*it),c,style=Stroke(.6.dp.toPx())) }
            vinyl(c,r,rotation.value,tone)
            star(c+Offset(.225f*u,-.315f*u),u*.043f)
            star(c+Offset(.235f*u,.30f*u),u*.025f)
            star(center-Offset(u*.38f,u*.424f),u*.018f)
        }
        Box(Modifier.fillMaxSize(1f-motion*.275f).graphicsLayer {
            translationX=-size.width*.167f*motion
            translationY=size.width*.03f*motion
            rotationZ=-6f*motion
            scaleX=.97f+.03f*lifted
            scaleY=scaleX
        }.shadow(16.dp,RoundedCornerShape(23.dp))) {
            Crossfade(track,label="Album cover") { Art(it,Modifier.fillMaxSize(),23) }
            Canvas(Modifier.matchParentSize().clip(RoundedCornerShape(22.dp))) {
                drawRect(Brush.linearGradient(listOf(Color.White.copy(.16f*motion),
                    Color.Transparent,Color.White.copy(.045f*motion))))
                drawRoundRect(White.copy(.18f),cornerRadius=CornerRadius(22.dp.toPx()),style=Stroke(1.6.dp.toPx()))
            }
        }
    }
}

/** A decorative, deterministic pattern for each song. Slider semantics include keyboard seeking. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrooveSlider(id: String, progress: Float, enabled: Boolean, update: (Float)->Unit, finish: ()->Unit) {
    val tone = Accent
    val bars = remember(id) {
        val random=kotlin.random.Random(id.hashCode())
        FloatArray(64) { i ->
            .18f+(.33f+random.nextFloat()*.48f)*(.5f+.5f*abs(sin(i*.32f+1.1f)))
        }
    }
    Slider(progress,update,Modifier.fillMaxWidth(),enabled=enabled,onValueChangeFinished=finish,
        thumb = { Box(Modifier.size(2.dp,40.dp)) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(39.dp)) {
                val w = size.width/bars.size
                for (i in bars.indices) {
                    val x = w*(i+.5f)
                    val h = center.y*bars[i]
                    drawLine(if(x<=progress*size.width) tone else White.copy(.39f),
                        Offset(x,center.y-h), Offset(x,center.y+h), w*.58f, StrokeCap.Round)
                }
                if(enabled) {
                    val px=progress*size.width
                    drawLine(White,Offset(px,0f),Offset(px,size.height),2.5.dp.toPx(), StrokeCap.Round)
                }
            }
        })
}

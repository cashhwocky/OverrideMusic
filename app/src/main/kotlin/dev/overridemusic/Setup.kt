package dev.overridemusic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.*

private val Peach = Color(0xFFFFDD84)
private val Rose = Color(0xFFFA4386)
private val Violet = Color(0xFF8462FF)

@Composable
internal fun phase(): State<Float> = rememberInfiniteTransition(label = "Turntable").animateFloat(
    0f, 360f, infiniteRepeatable(tween(22000, easing = LinearEasing)), label = "Spin"
)

internal fun DrawScope.star(p: Offset, r: Float) {
    translate(p.x, p.y) {
        drawPath(Path().apply {
            moveTo(0f, -r)
            quadraticTo(.08f*r, -.08f*r, r, 0f)
            quadraticTo(.08f*r, .08f*r, 0f, r)
            quadraticTo(-.08f*r, .08f*r, -r, 0f)
            quadraticTo(-.08f*r, -.08f*r, 0f, -r)
        }, White)
    }
}

/** The grooves are static reflections. Only the label and the vinyl's highlights turn. */
internal fun DrawScope.vinyl(c: Offset, r: Float, turn: Float, tone: Color) {
    val dark = Color(0xFF0B0912)
    drawCircle(Brush.linearGradient(listOf(Peach, tone, Rose, Violet), c - Offset(r,r), c + Offset(r,r)), r, c)
    drawCircle(dark, r*.987f, c)
    rotate(turn*.15f, c) {
        drawCircle(Brush.sweepGradient(listOf(
            dark, Color(0xFF302534), Color(0xFF876975), Color(0xFF3C3042), dark, dark,
            Color(0xFF362740), Color(0xFF88684F), Color(0xFF392633), dark, dark), c), r*.966f, c)
    }
    repeat(63) { i ->
        val width = if (i % 13 == 0) 2.1f else .8f
        drawCircle(Color.Black.copy(alpha = .57f), r * (.385f + i * .0092f), c, style = Stroke(width * r / 240))
    }
    drawCircle(Color.Black, r*.37f, c)
    rotate(turn, c) {
        val label = r*.342f
        drawCircle(Brush.linearGradient(listOf(Peach, tone, Rose), c - Offset(label,label*.6f), c+Offset(label,label)), label, c)
        drawCircle(Ink.copy(alpha=.35f), label*.88f, c, style = Stroke(r*.003f))
        for (i in 0..46) {
            rotate(i*7.66f, c) {
                drawLine(Ink, c+Offset(0f, -label*.79f), c+Offset(0f, -label*(if (i%4 == 0) .66f else .74f)), r*.008f)
            }
        }
        for (i in -1..1) {
            val x = i*label*.19f
            drawLine(Ink, c + Offset(x - label*.056f, -label*.23f), c + Offset(x + label*.056f, -label*.52f),
                label*.097f, StrokeCap.Round)
        }
        drawArc(Ink, 48f, 84f, false, c - Offset(label*.46f, label*.46f), Size(label*.92f,label*.92f),
            style = Stroke(label*.12f, cap = StrokeCap.Round))
        drawCircle(White, r*.049f, c)
        drawCircle(Ink, r*.033f, c)
    }
}

@Composable
private fun RecordScene(page: Int, modifier: Modifier) {
    val turn = phase()
    val tone = Accent
    Canvas(modifier) {
        val u = min(size.width, size.height)
        val angle = turn.value
        val t = angle * PI.toFloat() / 180f
        val c = center + Offset(0f, sin(t*3)*u*.018f)
        val r = u*.405f
        if (page == 0) {
            repeat(2) { i ->
                val rr = r * (1.1f + i*.1f)
                drawCircle(White.copy(alpha = .14f), rr, c, style = Stroke(1.dp.toPx()*.55f))
            }
            rotate(-24f, c) {
                val p = c-Offset(u*.686f,u*.155f)
                drawOval(Brush.horizontalGradient(listOf(Rose,tone,Peach)), p, Size(u*1.372f,u*.31f), style = Stroke(1.dp.toPx()))
            }
            vinyl(c, r, angle, tone)
            rotate(-24f, c) {
                val p = c-Offset(u*.686f,u*.155f)
                drawArc(Brush.linearGradient(listOf(Rose,tone,Peach)), 0f,180f,false,p, Size(u*1.372f,u*.31f),
                    style=Stroke(1.6.dp.toPx()))
                val pt = c+Offset(cos(1.7f+sin(t*2)*1.28f)*u*.686f, sin(1.7f+sin(t*2)*1.28f)*u*.155f)
                drawCircle(Peach, u*.017f, pt)
                drawCircle(White, u*.009f, pt)
            }
            star(c + Offset(.378f*u, -.327f*u), u*(.055f+.012f*sin(t*5)))
            star(c + Offset(-.39f*u, .27f*u), .033f*u)
            star(c + Offset(-.36f*u,-.34f*u), .016f*u)
        } else {
            val side = u*.62f
            vinyl(c+Offset(u*.164f,-u*.073f), u*.32f, angle, tone)
            rotate(-12f, c) {
                val p = c-Offset(u*.437f,u*.265f)
                val box = Size(side,side)
                val rect = Rect(p, box)
                drawRoundRect(Brush.linearGradient(listOf(Peach,tone,Rose,Violet),p,rect.bottomRight), p, box,CornerRadius(u*.054f))
                clipPath(Path().apply { addRoundRect(RoundRect(rect, CornerRadius(u*.054f))) }) {
                    repeat(25) {
                        drawCircle(Ink.copy(alpha=.75f), side*(.215f+it*.029f),rect.bottomRight,
                            style=Stroke(side*.012f))
                    }
                }
                val heart = rect.center - Offset(side*.19f,side*.18f)
                translate(heart.x, heart.y) {
                    scale(side*.18f, pivot = Offset.Zero) {
                        drawPath(Path().apply {
                            moveTo(0f, .9f)
                            cubicTo(-.3f,.6f,-1f,.21f,-1f,-.33f)
                            cubicTo(-1f,-.94f,-.3f,-1.13f,0f,-.59f)
                            cubicTo(.3f,-1.13f,1f,-.94f,1f,-.33f)
                            cubicTo(1f,.21f,.3f,.6f,0f,.9f)
                        }, Ink)
                    }
                }
            }
            star(c+Offset(.37f*u,.27f*u),u*.049f)
            star(c+Offset(-.3f*u,-.36f*u),u*.026f)
        }
    }
}

@Composable
private fun DemoPlayer(modifier: Modifier) {
    val turn = phase()
    val tone = Accent
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 32.dp).widthIn(max = 360.dp).fillMaxWidth()
            .rotate(-5f).shadow(24.dp, RoundedCornerShape(32.dp)).clip(RoundedCornerShape(32.dp))
            .background(Brush.linearGradient(listOf(lerp(Ink,tone,.35f),Surface1,Ink)))
            .border(1.dp, White.copy(.16f), RoundedCornerShape(32.dp)).padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(66.dp).clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(listOf(Peach,tone,Rose)))) {
                    repeat(14) { drawCircle(Ink, size.width*(.09f+it*.067f),Offset(size.width*.63f,size.height*.8f),
                        style=Stroke(size.width*.03f)) }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Label("Overture", 23, 700)
                    Label("OverrideMusic", 14, 400, Soft)
                }
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(27.dp), tone)
            }
            Canvas(Modifier.padding(vertical = 24.dp).fillMaxWidth().height(34.dp)) {
                val w = size.width / 46
                repeat(46) {
                    val h = (.15f+.82f*abs(sin(it*.63f+turn.value/17f)*cos(it*.21f)))*center.y
                    val x = (it+.5f)*w
                    drawLine(if(it < 29) tone else White.copy(.36f), Offset(x, center.y-h),
                        Offset(x, center.y+h), w*.54f, StrokeCap.Round)
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(32.dp))
                Box(Modifier.size(54.dp).background(tone,CircleShape),Alignment.Center) {
                    Icon(Icons.Rounded.Pause, null, Modifier.size(30.dp), Ink)
                }
                Icon(Icons.Rounded.SkipNext, null, Modifier.size(32.dp))
            }
        }
    }
}

@Composable
fun Setup() {
    val m = music
    val login = LocalLogin.current
    val pages = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val stage = pages.currentPage
    val tone = Accent
    fun show(i: Int) { scope.launch { pages.animateScrollToPage(i) } }
    BackHandler(stage > 0) { show(stage - 1) }
    Box(Modifier.fillMaxSize().background(Ink)) {
        Canvas(Modifier.matchParentSize()) {
            val c = Offset(size.width*.55f,size.height*.31f)
            drawCircle(Brush.radialGradient(listOf(tone.copy(.44f), Rose.copy(.16f), Color.Transparent),
                c,size.width*.76f),size.width*.8f,c)
        }
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).fillMaxSize().padding(vertical=12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start=14.dp,end=25.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Brand()
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) {
                        val length by animateDpAsState(if (it == stage) 26.dp else 7.dp, label="Step")
                        Box(Modifier.size(length,7.dp).background(if (it == stage) tone else Surface2,CircleShape))
                    }
                }
            }
            HorizontalPager(pages, Modifier.weight(1f).fillMaxWidth()) { i ->
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val h = maxHeight
                    Column(Modifier.widthIn(max=530.dp).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=h)) {
                        val canvas = Modifier.fillMaxWidth().weight(1f).heightIn(min=if (i==1) 282.dp else 215.dp)
                        if (i == 1) DemoPlayer(canvas) else RecordScene(i,canvas)
                        Column(Modifier.padding(horizontal=26.dp,vertical=16.dp)) {
                            val title = when (i) {
                                0 -> "Your music." to "In motion."
                                1 -> "Pick your" to "color."
                                else -> "Bring your" to "library."
                            }
                            val size = if (h > 525.dp) 53 else 43
                            Label(title.first,size,700,lines=2)
                            Label(title.second,size,700,tone,lines=2)
                            Spacer(Modifier.height(12.dp))
                            if (i == 1) Swatches() else Label(
                                if (i == 0) "Search YouTube Music, find a new favorite and keep listening with the screen off."
                                else "Sign in to YouTube Music to sync liked songs and edit your playlists. Guest likes stay on this device.",
                                17,400,Soft,lines=6
                            )
                        }
                    }
                }
            }
            Row(Modifier.widthIn(max=530.dp).fillMaxWidth().padding(horizontal=24.dp,vertical=6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (stage > 0) {
                    Glyph(Icons.AutoMirrored.Rounded.ArrowBack, "Back", bg=Surface2,button=54) { show(stage-1) }
                    Spacer(Modifier.width(12.dp))
                }
                Action(when(stage) { 0 -> "Get started"; 1 -> "Continue"; else -> "Sign in to YouTube Music" },
                    if (stage < 2) Icons.AutoMirrored.Rounded.ArrowForward else null, Modifier.weight(1f)) {
                    if (stage < 2) show(stage+1) else login()
                }
            }
            if (stage == 2) TextButton({ m.finishSetup(false) }) {
                Label("Continue as guest", 16, 500, White)
            }
        }
    }
}

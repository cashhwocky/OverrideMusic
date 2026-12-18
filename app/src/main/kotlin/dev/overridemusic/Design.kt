package dev.overridemusic

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage

val Ink = Color(0xFF111017)
val Surface1 = Color(0xFF1C1927)
val Surface2 = Color(0xFF2C293C)
val Soft = Color(0xFFBDB5CE)
val White = Color(0xFFEEEAF8)
val BrandLight = Color(0xFFFFE1FC)
val BrandMid = Color(0xFFBC9AFF)
val BrandDeep = Color(0xFF7451FF)
const val DEFAULT_ACCENT = 4
val Shades = listOf(
    "Tangerine" to Color(0xFFFF916A), "Lemon" to Color(0xFFE2F77D),
    "Mint" to Color(0xFF6FE6C0), "Glacier" to Color(0xFF83BBFF),
    "Override purple" to Color(0xFFD3B6FF), "Guava" to Color(0xFFFF87BA),
)
internal fun startingAccent(saved: Int, migrated: Boolean): Int =
    if (migrated && saved in Shades.indices) saved else DEFAULT_ACCENT

val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary
val LocalMusic = staticCompositionLocalOf<Music> { error("Missing music model") }
val music: Music @Composable get() = LocalMusic.current
val LocalLogin = staticCompositionLocalOf<() -> Unit> { {} }

@OptIn(ExperimentalTextApi::class)
val Outfit = FontFamily(
    listOf(400, 500, 600, 700, 800).map {
        Font(R.font.outfit, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    }
)

@Composable
fun OverrideTheme(index: Int, content: @Composable () -> Unit) {
    val tone by animateColorAsState(Shades[index].second, tween(380), label = "Accent")
    MaterialTheme(colorScheme = darkColorScheme(
        primary = tone, onPrimary = Ink, surface = Surface1, background = Ink, onSurface = White,
        onBackground = White, surfaceVariant = Surface2, onSurfaceVariant = Soft,
        secondary = tone, onSecondary = Ink, outline = Soft,
    )) {
        CompositionLocalProvider(LocalContentColor provides White) {
            ProvideTextStyle(TextStyle(fontFamily = Outfit, fontSize = 16.sp, fontWeight = FontWeight.Medium), content)
        }
    }
}

@Composable
fun Label(
    text: String, size: Int = 16, weight: Int = 500, color: Color = White,
    modifier: Modifier = Modifier, lines: Int = 1
) {
    Text(text, modifier, color, fontSize = size.sp, fontWeight = FontWeight(weight), fontFamily = Outfit,
        letterSpacing = when { size >= 34 -> (-1.25).sp; size > 20 -> (-.6).sp; else -> 0.sp },
        lineHeight = (size * if (size > 30) 1.07f else 1.26f).sp, overflow = TextOverflow.Ellipsis, maxLines = lines)
}

@Composable
fun Glyph(icon: ImageVector, label: String, size: Int = 24, tint: Color = White, bg: Color = Color.Transparent,
          button: Int = 48, click: () -> Unit) {
    IconButton(click, Modifier.size(button.dp).clip(CircleShape).background(bg)) {
        Icon(icon, label, Modifier.size(size.dp), tint)
    }
}

@Composable
fun Action(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier,
           primary: Boolean = true, enabled: Boolean = true, click: () -> Unit) {
    val ink = if (primary) Ink else White
    Row(modifier.heightIn(min = 54.dp).clip(CircleShape)
        .background(if (!enabled) Surface2 else if (primary) Accent else Surface2)
        .clickable(enabled = enabled, onClick = click)
        .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(23.dp), if (enabled) ink else Soft)
            Spacer(Modifier.width(9.dp))
        }
        Label(text, 17, 600, if (enabled) ink else Soft)
    }
}

@Composable
fun Swatches() {
    val m = music
    val buzz = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Shades.forEachIndexed { i, (name, color) ->
            val selected = i == m.accent
            Box(Modifier.size(48.dp).clip(CircleShape)
                .semantics { contentDescription = name }.clickable(onClickLabel = name) {
                    buzz.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    m.choose(i)
                }.border(2.dp, if (selected) color else Color.Transparent, CircleShape), Alignment.Center) {
                Box(Modifier.size(36.dp).background(color, CircleShape), Alignment.Center) {
                    if (selected) Icon(Icons.Rounded.Check, name, Modifier.size(21.dp), Ink)
                }
            }
        }
    }
}

@Composable
fun Art(item: Item, modifier: Modifier, radius: Int = 12) {
    val shape = if (item.kind == Kind.Artist) CircleShape else RoundedCornerShape(radius.dp)
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Accent.copy(alpha = .28f), Surface2))),
        Alignment.Center) {
        Icon(if (item.kind == Kind.Playlist) Icons.AutoMirrored.Rounded.QueueMusic else Icons.Rounded.MusicNote,
            null, Modifier.fillMaxSize(.36f), White.copy(alpha = .55f))
        if (item.image.isNotBlank()) AsyncImage(item.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.mark), null, Modifier.size(38.dp), tint = Color.Unspecified)
        Label("Override", 22, 700)
        Label("Music", 22, 400, Soft)
    }
}

fun clock(ms: Long): String {
    val sec = ms.coerceAtLeast(0) / 1000
    return "${sec / 60}:${(sec % 60).toString().padStart(2,'0')}"
}

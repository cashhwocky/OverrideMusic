package dev.overridemusic

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.random.Random

enum class Pool(val title: String) {
    Blend("All picks"), Likes("Liked songs"), Recent("Recent"), Explore("Discover")
}

/** Keep one copy of every song, blend sources and avoid repeat artists where possible. */
object Mix {
    private fun artist(song: Item) = song.subtitle.substringBefore(',').trim().lowercase()
    fun seconds(song: Item) = song.seconds.takeIf { it > 0 } ?: 210
    fun build(sources: List<List<Item>>, minutes: Int, seed: Int): List<Item> {
        val rng = Random(seed)
        val lists = sources.map { source ->
            source.filter { it.playable && it.seconds <= 12 * 60 }.distinctBy { it.id }.shuffled(rng)
        }.filter { it.isNotEmpty() }
        val used = hashSetOf<String>()
        val songs = mutableListOf<Item>()
        var left = minutes * 60
        while (left > 0 && lists.isNotEmpty() && songs.size < 60) {
            val last = songs.lastOrNull()?.let(::artist)
            var fallback: Item? = null
            var pick: Item? = null
            for (i in lists.indices) {
                val source = lists[(songs.size+i) % lists.size]
                pick = source.firstOrNull { song ->
                    if (song.id in used || seconds(song) > left + 60) return@firstOrNull false
                    if (fallback == null) fallback = song
                    last == null || artist(song) != last
                }
                if (pick != null) break
            }
            val next = pick ?: fallback ?: break
            used.add(next.id)
            songs += next
            left -= seconds(next)
        }
        return songs
    }
}

/** Owned by the media service, so closing the activity does not cancel the timer. */
@UnstableApi
object Sleep : Player.Listener {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var player: ExoPlayer? = null
    var until by mutableLongStateOf(0L)
        private set
    var atEnd by mutableStateOf(false)
        private set
    val enabled get() = until!=0L || atEnd
    private val expire = Runnable { player?.pause(); cancel() }

    fun attach(p: ExoPlayer) {
        player = p
        p.addListener(this)
    }
    fun detach() {
        cancel()
        player?.removeListener(this)
        player = null
    }
    fun arm(minutes: Int) {
        cancel()
        if (minutes==0) {
            atEnd = true
            player?.setPauseAtEndOfMediaItems(true)
        } else {
            val duration = minutes * 60_000L
            until = SystemClock.elapsedRealtime() + duration
            handler.postDelayed(expire, duration)
        }
    }
    fun cancel() {
        if (atEnd) player?.setPauseAtEndOfMediaItems(false)
        handler.removeCallbacks(expire)
        until = 0
        atEnd = false
    }
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (atEnd && !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) cancel()
    }
    override fun onPlaybackStateChanged(playbackState: Int) {
        if (player?.mediaItemCount == 0 || playbackState==Player.STATE_ENDED) cancel()
    }
}

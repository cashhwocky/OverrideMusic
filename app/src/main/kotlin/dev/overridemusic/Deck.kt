package dev.overridemusic

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

private fun Item.media(): MediaItem {
    val metadata = MediaMetadata.Builder().setTitle(title).setArtist(subtitle)
        .setArtworkUri(image.takeIf { it.startsWith("https://") }?.let(Uri::parse))
        .setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(android.os.Bundle().also { it.putInt("seconds", seconds) }).build()
    return MediaItem.Builder().setMediaId(id).setUri("override://track/$id").setMediaMetadata(metadata).build()
}

private fun MediaItem.item() = Item(
    mediaId, mediaMetadata.title?.toString().orEmpty(), mediaMetadata.artist?.toString().orEmpty(),
    mediaMetadata.artworkUri?.toString().orEmpty(), seconds = mediaMetadata.extras?.getInt("seconds") ?: 0,
)

class Deck(
    private val context: Context,
    private val message: (String) -> Unit,
    private val rememberTrack: (Item) -> Unit
) : Player.Listener {
    private var future: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private var pending: (() -> Unit)? = null
    var queue by mutableStateOf<List<Item>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    val track get() = queue.getOrNull(index)
    var active by mutableStateOf(false)
        private set
    var waiting by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var quality by mutableStateOf("")
        private set
    private var lastPlayed: String? = null

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val result = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (controller == player) {
                        player = null
                        future = null
                        active = false
                        waiting = false
                    }
                }
            }).buildAsync()
        future = result
        result.addListener({
            if (future === result) {
                try {
                    val current = result.get()
                    player = current
                    current.addListener(this)
                    update(current, true)
                    pending?.invoke()
                } catch (_: Exception) {
                    future = null
                    message("Couldn’t connect to playback. Tap a song to retry.")
                }
                pending = null
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        player?.removeListener(this)
        player = null
        val previous = future
        future = null
        if (previous != null) MediaController.releaseFuture(previous)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        update(player, events.contains(Player.EVENT_TIMELINE_CHANGED))
    }

    private fun update(p: Player, timeline: Boolean) {
        if (timeline) queue = List(p.mediaItemCount) { p.getMediaItemAt(it).item() }
        index = p.currentMediaItemIndex
        waiting = p.playbackState == Player.STATE_BUFFERING
        failed = p.playerError != null
        active = p.playWhenReady && !failed && p.playbackState != Player.STATE_ENDED
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        tick()
        if (p.isPlaying) track?.let { item ->
            if (item.id != lastPlayed) {
                lastPlayed = item.id
                rememberTrack(item)
            }
        }
    }

    fun tick() {
        val p = player ?: return
        duration = p.duration.takeIf { it > 0 } ?: ((track?.seconds ?: 0) * 1000L)
        position = p.currentPosition.coerceAtLeast(0)
        quality = track?.let { YtMusicBridge.quality(it.id) }.orEmpty()
    }

    fun start(items: List<Item>, at: Int = 0, mixed: Boolean = false) {
        if (at !in items.indices) return
        val p = player
        if (p == null) {
            pending = { start(items, at, mixed) }
            connect()
            return
        }
        p.shuffleModeEnabled = mixed
        p.setMediaItems(items.map { it.media() }, at, 0)
        p.prepare()
        p.play()
    }

    fun toggle() {
        val p = player ?: return start(queue, index, shuffle)
        if (active) p.pause() else {
            if (failed) track?.let { YtMusicBridge.invalidate(it.id) }
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition(0)
            if (failed || p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }

    fun skip(forward: Boolean) {
        val p = player ?: return
        if (BuildConfig.DEBUG) android.util.Log.i("OverrideProbe", "Track swipe/button from $index, forward=$forward")
        if (forward) {
            if (!p.hasNextMediaItem()) return message("End of queue")
            p.seekToNextMediaItem()
        } else if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem()
        else p.seekToDefaultPosition()
        if (p.playbackState == Player.STATE_IDLE) { p.prepare(); p.play() }
    }

    // Stop releases buffered samples and the progressive period. Preparing again builds
    // a fresh Source at the same position, preserving playWhenReady and shuffle order.
    fun reloadStream() {
        val p = player ?: return
        if (p.currentMediaItem == null || p.playbackState == Player.STATE_ENDED) return
        quality = ""
        p.stop()
        p.prepare()
    }

    fun changeSpeed(rate: Float) { player?.setPlaybackSpeed(rate) }

    fun jump(at: Int) {
        val p = player ?: return
        if (at !in queue.indices) return
        p.seekToDefaultPosition(at)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.play()
    }

    fun insert(item: Item, next: Boolean) {
        val p = player
        if (p == null || queue.isEmpty()) return start(listOf(item))
        if (next && p.shuffleModeEnabled) p.shuffleModeEnabled = false
        p.addMediaItem(if (next) index + 1 else queue.size, item.media())
        message(if (next) "Playing next" else "Added to queue")
    }

    fun seek(pos: Long) {
        // Do not advance to the next item when a drag touches the very last pixel.
        val target = pos.coerceIn(0, (duration-1).coerceAtLeast(0))
        if (BuildConfig.DEBUG) android.util.Log.i("OverrideProbe","Seek to $target of $duration")
        player?.seekTo(target)
        position = target
    }
    fun remove(at: Int) { if (at in queue.indices) player?.removeMediaItem(at) }
    fun move(from: Int, to: Int) { if (from in queue.indices && to in queue.indices) player?.moveMediaItem(from, to) }
    fun toggleShuffle() { player?.shuffleModeEnabled = !shuffle }
    fun cycleRepeat() {
        player?.repeatMode = when (repeat) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    fun clear() { pending = null; player?.stop(); player?.clearMediaItems(); lastPlayed = null }
}

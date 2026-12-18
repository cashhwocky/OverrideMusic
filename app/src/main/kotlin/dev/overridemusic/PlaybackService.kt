package dev.overridemusic

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@UnstableApi
private class Normalizer : BaseAudioProcessor() {
    private var leveler: Leveler? = null

    override fun onConfigure(input: AudioFormat): AudioFormat =
        if (input.encoding == C.ENCODING_PCM_16BIT && input.sampleRate > 0 && input.channelCount > 0)
            input else AudioFormat.NOT_SET

    override fun onFlush() {
        leveler = if (isActive) Leveler(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val output = replaceOutputBuffer(inputBuffer.remaining())
        checkNotNull(leveler).process(inputBuffer, output, PlaybackOptions.normalize)
        output.flip()
    }
}

object PlaybackOptions {
    @Volatile var normalize = false
}

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val factory = ProgressiveMediaSource.Factory(DataSource.Factory {
            YtMusicBridge.Source(YtMusicBridge.preference)
        })
        val prefs = getSharedPreferences("override", MODE_PRIVATE)
        YtMusicBridge.preference = StreamQuality.load(prefs.getString("quality", null), prefs.getBoolean("saver", false))
        PlaybackOptions.normalize = prefs.getBoolean("normalize", false)
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                                        enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(Normalizer()))
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(factory)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.setPlaybackSpeed(prefs.getFloat("speed", 1f))
        Sleep.attach(player)
        if (BuildConfig.DEBUG) player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val reason = generateSequence<Throwable>(error) { it.cause }.take(6)
                    .joinToString(" -> ") { "${it.javaClass.simpleName}: ${it.message?.substringBefore("http")?.take(120)}" }
                android.util.Log.i("OverrideProbe", "Playback failure: $reason")
            }
        })
        val intent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player).setSessionActivity(intent).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        Sleep.detach()
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        super.onDestroy()
    }
}

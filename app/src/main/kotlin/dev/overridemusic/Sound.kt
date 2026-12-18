package dev.overridemusic

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The service offers discrete encodes. Never invent a bitrate for a missing tier. */
enum class StreamQuality(val title: String, val detail: String, private val target: Int? = null) {
    Best("Best available", "Highest bitrate the service offers"),
    Balanced("Balanced", "Closest to 128 kbps", 128),
    Light("Light", "Closest to 64 kbps", 64),
    Saver("Data saver", "Lowest available bitrate");

    fun <T> rank(items: List<T>, kbps: (T) -> Int): List<T> =
        items.sortedWith(compareBy<T> {
            val rate = kbps(it)
            when {
                rate <= 0 -> Int.MAX_VALUE
                target != null -> abs(rate - target)
                this == Best -> -rate
                else -> rate
            }
        }.thenBy { kbps(it) })

    companion object {
        fun load(name: String?, oldSaver: Boolean): StreamQuality =
            entries.find { it.name == name } ?: if (oldSaver) Saver else Best

        // NewPipe exposes nominal average bitrate in kbps and stream bitrate in bps.
        fun kbps(bitrate: Int, averageKbps: Int = 0): Int = when {
            bitrate >= 1000 -> bitrate / 1000
            averageKbps > 0 -> averageKbps
            else -> bitrate.coerceAtLeast(0)
        }
    }
}

/**
 * Attenuate loud audio toward -18 dBFS RMS. Linked stereo gain preserves the image.
 * Measure 100 ms windows across decoder buffers, ease changes frame by frame,
 * and release slowly between phrases. Never increase gain above the original.
 */
internal class Leveler(sampleRate: Int, private val channels: Int) {
    private val window = (sampleRate / 10).coerceAtLeast(1)
    private var frames = 0
    private var energy = 0.0
    private var gain = 1.0
    private var target = 1.0
    private val attack = 1.0 / (sampleRate * .060)
    private val release = 1.0 / (sampleRate * 2.5)
    private val reset = 1.0 / (sampleRate * .015)

    fun process(input: ByteBuffer, output: ByteBuffer, enabled: Boolean) {
        // Media3 can pass its shared EMPTY_BUFFER as both input and output during a drain.
        if (!input.hasRemaining()) return
        if (!enabled) {
            frames = 0
            energy = 0.0
            target = 1.0
            if (gain == 1.0) {
                output.put(input)
                return
            }
        }
        while (input.remaining() >= channels * 2) {
            val slew = if (!enabled) reset else if (target < gain) attack else release
            gain += (target - gain) * slew
            if (1.0 - gain < .00001) gain = 1.0
            repeat(channels) {
                val sample = input.short.toInt()
                if (enabled) energy += sample.toDouble() * sample
                output.putShort((sample * gain).roundToInt().toShort())
            }
            if (enabled && ++frames == window) {
                val rms = sqrt(energy / (frames * channels))
                target = (4125.0 / rms.coerceAtLeast(1.0)).coerceAtMost(1.0)
                frames = 0
                energy = 0.0
            }
        }
        if (input.hasRemaining()) output.put(input)
    }
}

package dev.overridemusic

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class SoundTest {
    @Test fun streamSelectionUsesAvailableFormatsOnly() {
        val choices = listOf(0, 149, 128, 61, 44, -1, 251)
        val picked = StreamQuality.entries.map { mode -> mode.rank(choices) { it }.first() }
        assertEquals(listOf(251,128,61,44),picked)
        assertEquals(149, StreamQuality.Light.rank(listOf(149,0,247)) { it }.first())
        assertEquals(119, StreamQuality.Balanced.rank(listOf(137,119)) { it }.first())
        assertTrue(StreamQuality.Best.rank(emptyList<Int>()) { it }.isEmpty())
    }

    @Test fun consistentBitrateUnitsAndLegacySettings() {
        assertEquals(149, StreamQuality.kbps(149850,160))
        assertEquals(128, StreamQuality.kbps(-1,128))
        assertEquals(0, StreamQuality.kbps(-1,-1))
        assertEquals(StreamQuality.Best,StreamQuality.load(null,false))
        assertEquals(StreamQuality.Saver,StreamQuality.load(null,true))
        assertEquals(StreamQuality.Light,StreamQuality.load("Light",true))
    }

    private val leveler = Leveler(48000,2)
    private fun buffer(frames: Int, amplitude: Int, enabled: Boolean): ByteBuffer {
        val input = ByteBuffer.allocate(frames*4).order(ByteOrder.nativeOrder())
        repeat(frames) { input.putShort(amplitude.toShort()); input.putShort((-amplitude).toShort()) }
        input.flip()
        val out = ByteBuffer.allocate(input.capacity()).order(ByteOrder.nativeOrder())
        leveler.process(input,out,enabled)
        assertEquals(input.capacity(),out.position())
        assertFalse(input.hasRemaining())
        out.flip()
        return out
    }

    @Test fun drainingAnEmptyDecoderBufferIsANoOp() {
        val empty = ByteBuffer.allocateDirect(0)
        leveler.process(empty, empty, false)
        leveler.process(empty, empty, true)
        assertFalse(empty.hasRemaining())
    }

    @Test fun bypassIsExactAndQuietPassagesAreNeverBoosted() {
        assertEquals(31000,buffer(48000,31000,false).short.toInt())
        val out = buffer(48000,1200,true)
        while (out.hasRemaining()) {
            assertEquals(1200, out.short.toInt())
            assertEquals(-1200, out.short.toInt())
        }
        assertEquals(0, buffer(1000,0,true).short.toInt())
    }

    @Test fun levelsLoudStereoAcrossBuffersAndReturnsToUnity() {
        repeat(100) { buffer(480,24000,true) }
        val out = buffer(480,24000,true)
        while (out.hasRemaining()) {
            val left = out.short.toInt()
            assertTrue(left in 4124..4126)
            assertEquals(-left, out.short.toInt())
        }
        buffer(12000,24000,false)
        assertEquals(24000,buffer(1,24000,false).short.toInt())
    }
}

package dev.overridemusic

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.sin

/** A low-volume tone with enough data for multiple HTTP range requests. Debug emulator only. */
class TestAudio : AutoCloseable {
    val offsets = ConcurrentLinkedQueue<Int>()
    val songs = listOf(
        Item("testAudio01","Test tone 1","Local test",seconds=30),
        Item("testAudio02","Test tone 2","Local test",seconds=30),
    )
    private val server = MockWebServer()
    init {
        val rate = 44100
        val size = rate * 30 * 2
        val data = ByteBuffer.allocate(size+44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(size+36); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate*2)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(size)
            repeat(size/2) { putShort((sin(2 * Math.PI * 440 * it / rate)*400).toInt().toShort()) }
        }.array()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = requireNotNull(request.getHeader("Range")).removePrefix("bytes=").split('-')
                val from = range[0].toInt()
                val to = minOf(range[1].toInt(), data.lastIndex)
                offsets.add(from)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Type","audio/wav")
                    .setHeader("Content-Range","bytes $from-$to/${data.size}")
                    .setBody(Buffer().write(data,from,to-from+1))
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        for (song in songs) YtMusicBridge.localTestStream(song.id, "http://127.0.0.1:${server.port}/tone",data.size)
    }
    override fun close() = server.shutdown()
}

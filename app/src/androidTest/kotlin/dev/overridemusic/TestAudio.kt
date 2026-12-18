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

/** Four encodes of the same quiet tone. Each URL has a different bitrate and length. */
class TestAudio : AutoCloseable {
    val offsets = ConcurrentLinkedQueue<Int>()
    val requests = ConcurrentLinkedQueue<String>()
    val songs = listOf(
        Item("testAudio01","Test tone 1","Local test",seconds=30),
        Item("testAudio02","Test tone 2","Local test",seconds=30),
    )
    private val server = MockWebServer()
    private fun wav(rate: Int): ByteArray {
        val size = rate * 30 * 2
        return ByteBuffer.allocate(size+44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(size+36); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate*2)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(size)
            repeat(size/2) { putShort((sin(2 * Math.PI * 440 * it / rate)*400).toInt().toShort()) }
        }.array()
    }
    init {
        val rates = listOf(44100, 32000, 22050, 16000)
        val files = rates.associate { "/$it" to wav(it) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = requireNotNull(request.path)
                requests.add(path)
                val data = files.getValue(path)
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
        for (song in songs) StreamQuality.entries.forEachIndexed { i, mode ->
            val rate = rates[i]
            YtMusicBridge.localTestStream(song.id, "http://127.0.0.1:${server.port}/$rate",
                files.getValue("/$rate").size, mode, rate*16/1000)
        }
    }
    override fun close() = server.shutdown()
}

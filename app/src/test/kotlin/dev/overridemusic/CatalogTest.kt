package dev.overridemusic

import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    @Test fun roundTripLikes() {
        val songs = listOf(
            Item("ZYXwvutsrqp", "A song — ñ", "Artist & friends", "https://example.org/1.jpg", seconds=63),
            Item("42_-7654321", "Second", "Solo")
        )
        assertEquals(songs, Catalog.decode(Catalog.encode(songs)))
        assertEquals(emptyList<Item>(), Catalog.decode(null))
        assertEquals(emptyList<Item>(), Catalog.decode("corrupt entry"))
    }

    @Test fun cleansExtractorResults() {
        val data = mapOf("videoId" to "ZYXwvutsrqp", "artist" to "Test - Topic",
            "title" to "Test song", "thumbnail" to "//example.org/cover.jpg", "durationSeconds" to 203)
        val item = data.asItem()!!
        assertEquals("https://example.org/cover.jpg", item.image)
        assertEquals("Test",item.subtitle)
        assertEquals("https://music.youtube.com/watch?v=ZYXwvutsrqp",item.link)
        assertEquals(203,item.seconds)
        assertNull((data + ("videoId" to "../bad-url/")).asItem())
        assertNull((data - "title").asItem())
    }

    @Test fun navigationAndPlaybackAreDistinct() {
        val album = mapOf("url" to "MPREb_1234", "title" to "Album").asItem(Kind.Album)!!
        val playlist = mapOf("playlistId" to "PL123", "title" to "Mix").asItem(Kind.Playlist)!!
        val artist = mapOf("url" to "UC123","name" to "Artist").asItem(Kind.Artist)!!
        assertFalse(album.playable)
        assertFalse(playlist.playable)
        assertFalse(artist.playable)
        assertEquals("https://music.youtube.com/browse/MPREb_1234", album.link)
        assertEquals("https://music.youtube.com/playlist?list=PL123",playlist.link)
    }
}

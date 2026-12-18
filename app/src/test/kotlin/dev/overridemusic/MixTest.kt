package dev.overridemusic

import org.junit.Assert.*
import org.junit.Test

class MixTest {
    private val songs = (1..20).map { Item("song$it","Title $it","Artist ${it%3}",seconds=180) }
    @Test fun fillsAndRotates() {
        val result=Mix.build(listOf(songs,songs),30,14)
        assertEquals(10,result.size)
        assertEquals(10,result.distinctBy { it.id }.size)
        assertTrue(result.zipWithNext().none { (a,b) -> a.subtitle==b.subtitle })
        assertEquals(result,Mix.build(listOf(songs,songs),30,14))
        assertNotEquals(result,Mix.build(listOf(songs,songs),30,99))
    }
    @Test fun limitedSourcesAreFinite() {
        assertEquals(emptyList<Item>(),Mix.build(emptyList(),15,0))
        val one = songs.take(1)
        assertEquals(one,Mix.build(listOf(one,one),60,0))
        val long = one.first().copy(seconds=3600)
        assertTrue(Mix.build(listOf(listOf(long)),30,0).isEmpty())
    }
}

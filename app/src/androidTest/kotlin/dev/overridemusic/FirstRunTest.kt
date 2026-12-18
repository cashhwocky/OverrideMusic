package dev.overridemusic

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Runs on a clean emulator, never signs into or modifies an account. */
class FirstRunTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        ui.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun tap(text: String) {
        ui.onNodeWithText(text).assertIsDisplayed().performClick()
        ui.waitForIdle()
    }

    @Test fun guestSetupAndPlayback() {
        shot("welcome")
        tap("Get started")
        ui.onNodeWithContentDescription("Mint").performClick()
        ui.runOnIdle { assertEquals(2, ui.activity.model.accent) }
        shot("color")
        tap("Continue")
        shot("library")
        tap("Continue as guest")
        val model = ui.activity.model
        ui.runOnIdle { assertFalse(model.setup); assertFalse(model.signedIn) }
        ui.waitUntil(80000) { !model.homeLoading }
        Thread.sleep(1200)
        shot("home")
        ui.onNodeWithContentDescription("Tune mix").performClick()
        ui.onNodeWithText("15 min").performClick()
        ui.runOnIdle { assertEquals(15, model.mixMinutes); model.panel=null }
        ui.waitForIdle()
        tap("Library")
        ui.onNodeWithText("Liked songs").assertIsDisplayed()
        val track = Item("abcdefghijk","First song","Test artist",seconds=174)
        ui.runOnIdle { model.like(track) }
        ui.waitUntil(5000) { track.id in model.likedIds }
        tap("Liked songs")
        ui.onNodeWithText("First song").assertIsDisplayed()
        ui.runOnIdle { model.like(track) }
        ui.waitUntil(5000) { track.id !in model.likedIds }
        TestAudio().use { fixture ->
            val deck = model.deck
            ui.runOnIdle { model.open(fixture.songs.first(),fixture.songs) }
            ui.waitUntil(20000) { deck.failed || deck.position > 750 }
            assertFalse(deck.failed)
            ui.runOnIdle { Sleep.arm(15); assertTrue(Sleep.enabled); Sleep.cancel(); deck.seek(21500) }
            ui.waitUntil(10000) { deck.position > 22000 }
            assertTrue(fixture.offsets.any { it > 0 })
            ui.runOnIdle { deck.toggle() }
            ui.waitUntil(5000) { !deck.active }
            ui.runOnIdle { deck.skip(true); deck.toggle() }
            ui.waitUntil(12000) { deck.index == 1 && deck.active && deck.position in 500..12000 }
            assertFalse(deck.failed)
            Log.i("OverrideProbe", "Local playback, seek, pause and next passed. Range requests: ${fixture.offsets.size}")
            ui.runOnIdle { deck.clear(); model.clearRecent() }
            ui.waitUntil(5000) { deck.track == null }
        }
        ui.runOnIdle { model.expanded=false }
        ui.waitForIdle()
        tap("Search")
        shot("explore")
        ui.onNode(hasSetTextAction()).performTextInput("Beethoven Moonlight Sonata")
        ui.onNode(hasSetTextAction()).performImeAction()
        ui.waitUntil(90000) { !model.searching }
        Thread.sleep(1200)
        shot("search")
        val songs = ui.runOnIdle { model.results }
        Log.i("OverrideProbe", "Search results: ${songs.size}")
        if (songs.isNotEmpty()) {
            ui.runOnIdle { model.open(songs.first(),songs) }
            ui.waitUntil(15000) { model.deck.track!=null }
            ui.waitUntil(100000) { model.deck.failed || model.deck.position>1500 }
            Log.i("OverrideProbe", "Playback: position=${model.deck.position} error=${model.deck.failed} format=${model.deck.quality}")
            if (model.deck.failed && !YtMusicBridge.needsLogin(songs.first().id) && songs.size>1) {
                ui.runOnIdle { model.deck.jump(1) }
                ui.waitUntil(10000) { model.deck.index == 1 }
                ui.waitUntil(90000) { model.deck.failed || model.deck.position > 1500 }
                Log.i("OverrideProbe", "Second: position=${model.deck.position} error=${model.deck.failed} format=${model.deck.quality}")
            }
            shot("player")
            val next = model.deck.index + 1
            ui.runOnIdle {
                if (model.deck.active) model.deck.toggle()
                model.deck.insert(track,true)
            }
            ui.waitUntil(5000) { model.deck.queue.size>next && model.deck.queue[next].id==track.id }
            ui.runOnIdle { model.deck.remove(next) }
            ui.waitUntil(5000) { model.deck.queue.size==songs.size }
        }
    }
}

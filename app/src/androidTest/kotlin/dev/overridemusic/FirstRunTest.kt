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

    private fun shot(name: String, label: String? = null) {
        ui.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = if (label == null) ui.onRoot().captureToImage().asAndroidBitmap() else {
            // Bottom sheets have their own window. Capture the composed display as the user sees it.
            ui.onNodeWithText(label).assertIsDisplayed()
            Thread.sleep(350)
            requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        }
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun tap(text: String) {
        ui.onNodeWithText(text).assertIsDisplayed().performClick()
        ui.waitForIdle()
    }

    @Test fun guestSetupAndPlayback() {
        ui.runOnIdle { assertEquals(DEFAULT_ACCENT, ui.activity.model.accent) }
        shot("welcome")
        tap("Get started")
        ui.onNodeWithContentDescription("Mint").performClick()
        ui.runOnIdle { assertEquals(2, ui.activity.model.accent) }
        ui.onNode(hasContentDescription("Override purple") and hasClickAction(), useUnmergedTree = true).performClick()
        ui.runOnIdle {
            assertEquals(DEFAULT_ACCENT, ui.activity.model.accent)
            val prefs = ui.activity.getSharedPreferences("override", android.content.Context.MODE_PRIVATE)
            assertTrue(prefs.getBoolean("purpleBranding", false))
            assertEquals(DEFAULT_ACCENT, prefs.getInt("accent", -1))
        }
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
            assertFalse(model.displayVinyl)
            val art = ui.onNodeWithTag("artwork")
            art.performTouchInput { click() }
            ui.runOnIdle { assertTrue(model.displayVinyl) }
            ui.onNodeWithContentDescription("Switch artwork view").performClick()
            ui.runOnIdle { assertFalse(model.displayVinyl) }
            ui.onNodeWithContentDescription("Save to liked songs").performClick()
            ui.waitUntil(5000) { fixture.songs.first().id in model.likedIds }
            ui.onNodeWithContentDescription("Playlists and unlike").performClick()
            ui.onNodeWithText("Add to playlist").assertIsDisplayed()
            shot("saved","Unlike")
            tap("Unlike")
            ui.runOnIdle { assertNull(model.panel); assertFalse(fixture.songs.first().id in model.likedIds) }
            assertTrue(deck.quality.contains("705"))
            ui.onNodeWithTag("audioQuality").performClick()
            shot("quality","Audio quality")
            tap("Normalize volume")
            ui.runOnIdle { assertTrue(model.normalize && PlaybackOptions.normalize) }
            tap("Balanced")
            ui.waitUntil(12000) { !deck.waiting && deck.quality.contains("512") }
            ui.runOnIdle {
                assertTrue(fixture.requests.contains("/32000"))
                assertFalse(deck.active)
                assertEquals(0,deck.index)
                assertEquals(2,deck.queue.size)
                assertTrue(deck.position in 21000..29000)
            }
            Log.i("OverrideProbe", "Saved menu and paused stream change passed at ${deck.position} ms, ${deck.quality}")
            val waveform = ui.onNodeWithTag("seek")
            waveform.performTouchInput { swipeLeft() }
            ui.waitUntil(5000) { deck.position < 12000 }
            ui.runOnIdle { assertEquals(0,deck.index) }
            waveform.performTouchInput { swipe(percentOffset(.1f,.5f),percentOffset(.6f,.5f)) }
            ui.waitUntil(5000) { deck.position in 14000..22000 }
            ui.runOnIdle { assertEquals(0,deck.index) }
            Log.i("OverrideProbe", "Waveform drags stayed on the song at ${deck.position} ms")
            ui.onNodeWithTag("fullPlayer").performTouchInput { swipeLeft() }
            ui.waitUntil(12000) { deck.index == 1 && !deck.waiting }
            ui.runOnIdle { deck.seek(8500) }
            art.performTouchInput { swipeRight() }
            ui.waitUntil(12000) { deck.index == 0 && !deck.waiting }
            ui.runOnIdle { assertFalse(model.displayVinyl) }
            shot("cover")
            art.performTouchInput { swipe(percentOffset(.5f,.3f),percentOffset(.5f,.95f)) }
            ui.runOnIdle { assertFalse("Dragging down must minimize",model.expanded) }
            shot("mini")
            val mini = ui.onNodeWithTag("miniPlayer")
            mini.performTouchInput { swipeLeft() }
            ui.waitUntil(10000) { deck.index == 1 }
            mini.performTouchInput { swipeRight() }
            ui.waitUntil(10000) { deck.index == 0 }
            mini.performTouchInput { swipe(center,percentOffset(.5f,-1f)) }
            ui.runOnIdle { assertTrue("Dragging up must expand",model.expanded) }
            Log.i("OverrideProbe", "Artwork, scrub, full/mini previous and next, collapse and expand passed")
            ui.onNodeWithContentDescription("Minimize").performClick()
            tap("Library")
            ui.onNodeWithContentDescription("Settings").performClick()
            ui.onNodeWithText("Audio quality").performScrollTo().performClick()
            tap("Data saver")
            ui.waitUntil(12000) { deck.quality.contains("256") && !deck.waiting }
            ui.onNodeWithText("Normalize volume").performScrollTo().performClick()
            ui.runOnIdle { assertFalse(model.normalize); assertEquals(StreamQuality.Saver,model.quality) }
            ui.onNodeWithText("Playback speed").performScrollTo().performClick()
            shot("speed","Done")
            tap("1.25×")
            tap("Done")
            ui.runOnIdle { assertEquals(1.25f,model.speed,0f); deck.toggle() }
            ui.waitUntil(5000) { deck.active }
            ui.onNodeWithText("Audio quality").performScrollTo().performClick()
            tap("Best available")
            ui.waitUntil(15000) { deck.quality.contains("705") && !deck.waiting && deck.active }
            ui.onNodeWithText("Maintained by @cashhwocky").performScrollTo().assertIsDisplayed()
            shot("settings")
            ui.runOnIdle { model.settings=false; model.chooseSpeed(1f); deck.skip(true) }
            ui.waitUntil(12000) { deck.index == 1 && deck.active && deck.position in 500..12000 }
            assertFalse(deck.failed)
            Log.i("OverrideProbe", "Playback, settings, speed and live quality change passed. Requests: ${fixture.requests.distinct()}")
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

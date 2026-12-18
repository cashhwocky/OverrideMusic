package dev.overridemusic

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PlaylistTest {
    private fun track(i: Int, entry: String = "entry$i") = JSONObject("""
        {"musicResponsiveListItemRenderer":{
          "playlistItemData":{"videoId":"${i.toString().padStart(11,'0')}","playlistSetVideoId":"$entry"},
          "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Title $i"}]}}}],
          "fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"simpleText":"3:45"}}}]
        }}
    """)
    private fun page(index: Int, more: Boolean = true): JSONObject {
        val data = JSONArray()
        repeat(100) { data.put(track(index * 100 + it)) }
        if (more) data.put(JSONObject("""{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"${index + 1}"}}}}"""))
        return if (index == 0) JSONObject().put("musicPlaylistShelfRenderer", JSONObject().put("contents", data))
        else JSONObject().put("appendContinuationItemsAction", JSONObject().put("continuationItems", data))
    }

    @Test fun longLibraryStreamsEveryPage() {
        var progress = 0
        val result = Account.readPlaylist(page(0), { page(it.toInt(), it.toInt() < 34) }) { progress++ }
        assertEquals(35, progress)
        assertEquals(3500, (result["tracks"] as List<*>).size)
    }

    @Test fun duplicateSongsKeepDistinctEntriesAndExcludeSuggestions() {
        val root = page(0, false).put("musicEditablePlaylistDetailHeaderRenderer", JSONObject())
            .put("suggestions", track(200))
        val contents = root.getJSONObject("musicPlaylistShelfRenderer").getJSONArray("contents")
        contents.put(track(0, "another")).put(track(0))
        val result = Account.readPlaylist(root, { error("Unexpected page") })
        assertEquals(true, result["owned"])
        val songs = result["tracks"] as List<*>
        assertEquals(101, songs.size)
        assertEquals(225, (songs.last() as Map<*, *>)["durationSeconds"])
        assertEquals("another", (songs.last() as Map<*, *>)["entry"])
    }

    @Test fun fallbackEntryFromMenu() {
        val item = track(1).getJSONObject("musicResponsiveListItemRenderer")
        item.getJSONObject("playlistItemData").remove("playlistSetVideoId")
        item.put("menu", JSONObject("""{"playlistEditEndpoint":{"actions":[{"setVideoId":"per-entry"}]}}"""))
        assertEquals("per-entry", Account.parseSong(item)?.get("entry"))
    }

    @Test fun editsAreSingleEntryDeltas() {
        fun one(edit: PlaylistEdit): JSONObject {
            val packet = edit.request("PL123")
            assertEquals("PL123", packet.getString("playlistId"))
            return packet.getJSONArray("actions").also { assertEquals(1, it.length()) }.getJSONObject(0)
        }
        assertEquals("Name", one(PlaylistEdit.Rename(" Name ")).getString("playlistName"))
        assertEquals("id", one(PlaylistEdit.Add("id")).getString("addedVideoId"))
        assertEquals("b", one(PlaylistEdit.Move("a", "b")).getString("movedSetVideoIdSuccessor"))
        assertFalse(one(PlaylistEdit.Move("a", null)).has("movedSetVideoIdSuccessor"))
        assertEquals("second", one(PlaylistEdit.Remove("id", "second")).getString("setVideoId"))
    }

    @Test fun protectSpecialListsAndMissingEntries() {
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.Add("id").request("LM") }
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.Remove("id", "").request("PL1") }
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.Move("a", "a").request("PL1") }
    }

    @Test fun rejectErrorsEvenOnHttpSuccess() {
        assertThrows(IOException::class.java) { Account.validated(JSONObject("""{"status":"STATUS_FAILED"}""")) }
        assertThrows(IOException::class.java) { Account.validated(JSONObject("""{"alerts":[{"alertRenderer":{"type":"ERROR"}}]}""")) }
        Account.validated(JSONObject("""{"status":"STATUS_SUCCEEDED"}"""))
    }
}

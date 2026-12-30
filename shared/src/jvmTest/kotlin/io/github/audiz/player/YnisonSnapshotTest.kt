package io.github.audiz.player

import io.github.audiz.api.TvCommand
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.api.YnisonSnapshot
import kotlinx.serialization.json.*
import kotlin.test.*

class YnisonSnapshotTest {
    private val response = """
        {
          "active_device_id_optional":"tv",
          "devices":[
            {"info":{"device_id":"phone","type":"ANDROID"}},
            {"info":{"device_id":"tv","type":"WEB_TV","title":"Samsung"},"is_offline":false,
             "volume_info":{"volume":0.05}},
            {"info":{"device_id":"other","type":"ANDROID_TV"},"is_offline":true}
          ],
          "player_state":{
            "status":{"progress_ms":"2000","duration_ms":"10000","paused":false,"playback_speed":1.5},
            "player_queue":{"current_playable_index":0,"playable_list":[
                {"playable_id":"42:7","title":"A"},{"playable_id":"43","title":"B"}],
                "queue":{"wave_queue":{"live_playable_index":0}}}
          }
        }
    """.trimIndent()
    private val state = requireNotNull(YnisonSnapshot.parse(response))
    private fun request(command: TvCommand) = state.request(command, "controller", 123L)

    @Test fun deviceChoiceSurvivesOnlyWithinTheSameAccount() {
        val settings = mutableMapOf<String, String>()
        val devices = PlaybackDevices(settings::get) { key, value -> settings[key] = value }
        val station = PlaybackDevice(DeviceType.STATION, "bedroom", "Лайт | Спальня")
        devices.restore("first", true)
        devices.discover(state, playingHere = false)
        assertSame(state, devices.selectedTv(state))
        devices.choose(station)
        devices.discover(state, playingHere = false)
        assertNull(devices.selectedTv(state))
        assertEquals(station, devices.selected)
        devices.reset()
        devices.restore("second", true)
        assertEquals(PlaybackDevice.local, devices.selected)
        devices.reset()
        devices.restore("first", true)
        assertEquals(station, devices.selected)
        assertTrue(devices.stations.isEmpty())
        devices.reset()
        devices.restore("first", false)
        assertEquals(PlaybackDevice.local, devices.selected)
    }

    @Test fun reconnectNeverRoutesAnExplicitSelectionToAnotherTvOrPhone() {
        val devices = PlaybackDevices()
        val tv = PlaybackDevice.tv(requireNotNull(state.active))
        devices.choose(tv)
        val other = requireNotNull(YnisonSnapshot.parse(response.replace("tv", "another")))
        devices.discover(null, playingHere = false)
        devices.discover(other, playingHere = true)
        assertEquals(tv, devices.selected)
        assertNull(devices.selectedTv(other))
        assertSame(state, devices.selectedTv(state))
        devices.choose(PlaybackDevice.local)
        devices.discover(state, playingHere = false)
        assertFalse(devices.remote)
    }

    @Test fun pauseRequiresConfirmedDestinationAndUnchangedLiveSource() {
        val tv = PlaybackDevice.tv(requireNotNull(state.active))
        val source = PlaybackSession(tv, FullTrackInfo("42"), playing = true, tv = state)
        val phone = PlaybackSession(PlaybackDevice.local, FullTrackInfo("42"), playing = true)
        val updated = source.copy(tv = YnisonSnapshot.parse(response, state.connection))
        val reconnected = source.copy(tv = YnisonSnapshot.parse(response))
        assertTrue(source.shouldPauseAfterTransfer(updated, phone))
        assertFalse(source.shouldPauseAfterTransfer(reconnected, phone))
        assertFalse(source.shouldPauseAfterTransfer(source.copy(track = FullTrackInfo("43")), phone))
        assertFalse(source.shouldPauseAfterTransfer(source, phone.copy(playing = false)))
        assertFalse(source.shouldPauseAfterTransfer(source, phone.copy(connected = false)))
        assertFalse(source.shouldPauseAfterTransfer(source, phone.copy(track = FullTrackInfo("43"))))
        assertFalse(source.shouldPauseAfterTransfer(source, source))
    }

    @Test fun transferUsesSelectedTrackPositionAndDuration() {
        val tracks = listOf(FullTrackInfo("55"), FullTrackInfo("56", durationMs = 90000))
        fun status(start: Long) = requireNotNull(request(TvCommand.StartQueue(tracks, 1, startMs = start)))
            .getValue("update_player_state").jsonObject.getValue("player_state").jsonObject
            .getValue("status").jsonObject
        assertEquals(15000L, status(15000).getValue("progress_ms").jsonPrimitive.long)
        assertEquals(90000L, status(98000).getValue("progress_ms").jsonPrimitive.long)
        assertEquals(0L, status(-1).getValue("progress_ms").jsonPrimitive.long)
        assertEquals(90000L, status(0).getValue("duration_ms").jsonPrimitive.long)
        assertFalse(status(0).getValue("paused").jsonPrimitive.boolean)
    }

    @Test fun stationListExcludesHubsAndAppsAndRejectsNonLocalAddresses() {
        val devices = io.github.audiz.api.StationDirectory.parse("""
            {"devices":[
                {"id":"a","platform":"yandexmini_2","name":"Кухня","networkInfo":{"ip_addresses":["192.168.1.5"]},
                 "glagol":{"security":{"server_certificate":"cert"}}},
                {"id":"a","platform":"yandexmini_2"},
                {"id":"b","platform":"saturn"},
                {"id":"c","platform":"iot_app_android"},
                {"id":"d","platform":"yandexmicro","networkInfo":{"ip_addresses":["127.0.0.1"]},
                 "glagol":{"security":{"server_certificate":"cert"}}}
            ]}
        """)
        assertEquals(listOf("a","d"), devices.map { it.id })
        assertEquals("Кухня", devices.first().name)
        assertTrue(devices.first().hasEndpoint)
        assertFalse(devices.last().hasEndpoint)
    }

    @Test fun distinguishesNativeWaveFromPlaylist() {
        assertTrue(state.isWave)
        assertFalse(requireNotNull(YnisonSnapshot.parse(response.replace("wave_queue", "playlist_queue"))).isWave)
    }

    @Test fun missingDurationKeepsProgressAndAcceptsOnlyMatchingMetadata() {
        val missing = requireNotNull(YnisonSnapshot.parse(response.replace("10000", "0")))
        assertEquals(3500L, missing.position(1000))
        assertSame(missing, missing.withDuration("43", 9000))
        val fixed = missing.withDuration("42", 9000)
        assertEquals(9000L, fixed.duration)
        assertEquals(3500L, fixed.position(1000))
        val status = fixed.request(TvCommand.Seek(7000), "id", 1)!!
            .getValue("update_playing_status").jsonObject.getValue("playing_status").jsonObject
        assertEquals(7000L, status.getValue("progress_ms").jsonPrimitive.long)
        assertEquals(9000L, status.getValue("duration_ms").jsonPrimitive.long)
    }

    @Test fun phonePlaylistReplacesRadioAndUsesSelectedIndex() {
        val tracks = listOf(FullTrackInfo("51", title = "first"), FullTrackInfo("52", durationMs = 25000))
        val player = request(TvCommand.StartQueue(tracks, 1))!!.getValue("update_player_state").jsonObject
            .getValue("player_state").jsonObject
        val queue = player.getValue("player_queue").jsonObject
        assertEquals(1, queue.getValue("current_playable_index").jsonPrimitive.int)
        assertEquals(listOf("51", "52"), queue.getValue("playable_list").jsonArray.map {
            it.jsonObject.getValue("playable_id").jsonPrimitive.content
        })
        assertNull(queue["queue"])
        assertEquals(25000L, player.getValue("status").jsonObject.getValue("duration_ms").jsonPrimitive.long)
        assertNull(request(TvCommand.StartQueue(tracks, 2)))
    }

    @Test fun pagedPlaylistKeepsOrderAndOnlyUsesOnlineIds() {
        val tracks = listOf(FullTrackInfo("20", title = "twenty"), FullTrackInfo("local:/disk", yandexTrackId = "50"))
        val ordered = TvQueueManager.playlist(tracks, listOf("10:9", "20", "local:/disk", "local:/other"))
        assertEquals(listOf("10", "20", "50"), ordered.map { it.id })
        assertEquals("twenty", ordered[1].title)
    }

    @Test fun insertionPreservesTvContinuationAndRejectsStaleEdits() {
        val cmd = TvCommand.EditQueue(1, emptyList(), listOf(FullTrackInfo("66"), FullTrackInfo("77")))
        val updated = request(cmd)!!.getValue("update_player_state").jsonObject.getValue("player_state").jsonObject
        val queue = updated.getValue("player_queue").jsonObject
        assertEquals(0, queue.getValue("current_playable_index").jsonPrimitive.int)
        assertEquals(listOf("42:7", "66", "77", "43"), queue.getValue("playable_list").jsonArray.map {
            it.jsonObject.getValue("playable_id").jsonPrimitive.content
        })
        assertTrue("wave_queue" in queue.getValue("queue").jsonObject)
        assertTrue(updated.getValue("status").jsonObject.getValue("progress_ms").jsonPrimitive.long >= 2000L)
        assertNull(request(cmd.copy(offset = 0)))
        assertNull(request(cmd.copy(removeIds = listOf("99"))))
    }

    @Test fun longPlaylistMovesWithoutLosingTrackOrInsertions() {
        val tracks = (1..659).map { FullTrackInfo(id = it.toString()) }
        val page = TvQueueWindow.around(tracks, 0)
        assertTrue(page.size < 200)
        assertFalse(page.needsMove(0))
        assertTrue(page.needsMove(page.size - 2))
        val moved = page.move(page.size - 2)
        assertEquals(page.page[page.size - 2], moved.page[page.size - 2 - moved.offset])
        val inserted = moved.edit(36, 0, listOf(FullTrackInfo("900")))
        assertEquals("900", inserted.page[36].id)
        assertEquals(moved, inserted.edit(36, 1, emptyList()))
        val end = TvQueueWindow.around(tracks, 658)
        assertEquals("659", end.page.last().id)
        assertFalse(end.needsMove(end.size - 1))
        assertTrue(end.needsMove(0))
    }

    @Test fun shorterTvReplyPreservesTheRestOfThePlaylist() {
        val tracks = (1..659).map { FullTrackInfo(id = it.toString()) }
        val inserted = TvQueueWindow.around(tracks, 0).edit(2, 0, listOf(FullTrackInfo("900")))
        val reply = inserted.page.take(120).map { it.id }
        val page = requireNotNull(inserted.reconcile(reply))
        assertEquals(660, page.tracks.size)
        assertEquals(reply, page.page.map { it.id })
        assertEquals("900", page.page[2].id)
        assertEquals("3", page.page[3].id)
        assertEquals("120", page.tracks[120].id)
        assertEquals("659", page.tracks.last().id)
        assertNull(page.reconcile(listOf("1001", "1002")))
        val filtered = requireNotNull(page.reconcile(reply.filterNot { it == "40" }))
        assertEquals(659, filtered.tracks.size)
        assertEquals("659", filtered.tracks.last().id)
        assertFalse(filtered.page.any { it.id == "40" })
    }

    @Test fun trimmedWaveRetainsNextBatchAndInsertedTracks() {
        val first = (1..5).map { FullTrackInfo(it.toString()) }
        val next = (6..10).map { FullTrackInfo(it.toString()) }
        val full = TvQueueWindow.around(first, 0).edit(5, 0, next)
        val trimmed = requireNotNull(full.reconcile(first.map { it.id }))
        assertTrue(trimmed.needsMove(4))
        val restored = trimmed.move(4)
        assertEquals(first + next, restored.page)
        val edited = restored.edit(5, 0, listOf(FullTrackInfo("20")))
        assertEquals(listOf("5", "20", "6"), edited.page.drop(4).take(3).map { it.id })
        assertNull(edited.reconcile(listOf("99", "100")))
    }

    @Test fun changingWindowNeverSeeksToZeroOrChangesTrack() {
        val page = listOf(FullTrackInfo("1"), FullTrackInfo("42"))
        val move = TvCommand.StartQueue(page, 1, preservePosition = true)
        val player = request(move)!!.getValue("update_player_state").jsonObject.getValue("player_state").jsonObject
        assertTrue(player.getValue("status").jsonObject.getValue("progress_ms").jsonPrimitive.long >= 2000L)
        assertNull(request(move.copy(index = 0)))
    }

    @Test fun onlyLastTrackWithKnownDurationCanExhaustQueue() {
        assertFalse(state.atQueueEnd(60000))
        assertNull(state.remainingToQueueEnd())
        val raw = response.replace("index\":0", "index\":1")
        val last = requireNotNull(YnisonSnapshot.parse(raw))
        assertFalse(last.atQueueEnd(5333))
        assertTrue(last.atQueueEnd(5334))
        assertNull(requireNotNull(YnisonSnapshot.parse(raw.replace("paused\":false", "paused\":true"))).remainingToQueueEnd())
        assertFalse(requireNotNull(YnisonSnapshot.parse(raw.replace("10000", "0"))).atQueueEnd(60000))
    }

    @Test fun resolvesActiveTvAndInterpolates() {
        assertEquals(2, state.televisions.size)
        assertEquals("Samsung", state.active?.name)
        assertEquals(0.05f, state.active?.volume)
        assertEquals("42", state.trackId)
        assertEquals(3500L, state.position(1000))
        assertEquals(10000L, state.position(20000))
        val paused = YnisonSnapshot.parse(response.replace("paused\":false", "paused\":true"))
        assertEquals(2000L, paused?.position(5000))
    }

    @Test fun ignoresNonTvSessionsAndOfflineTargets() {
        val phone = YnisonSnapshot.parse(response.replace("optional\":\"tv", "optional\":\"phone"))
        assertNull(phone?.active)
        assertNull(phone?.request(TvCommand.Seek(1), "id", 1))
        assertNull(request(TvCommand.Activate("other")))
        assertNull(YnisonSnapshot.parse("{}"))
    }

    @Test fun sendsOnlyStatusForSeekAndPause() {
        fun status(cmd: TvCommand) = request(cmd)!!.getValue("update_playing_status").jsonObject
            .getValue("playing_status").jsonObject
        assertTrue(status(TvCommand.Pause(true)).getValue("paused").jsonPrimitive.boolean)
        assertEquals(10000L, status(TvCommand.Seek(11000)).getValue("progress_ms").jsonPrimitive.long)
        assertEquals(0L, status(TvCommand.Seek(-1)).getValue("progress_ms").jsonPrimitive.long)
    }

    @Test fun playInsertsOnlineTrackAndStartsAtZero() {
        val player = request(TvCommand.Play("77", "New", 101, 45000))!!
            .getValue("update_player_state").jsonObject.getValue("player_state").jsonObject
        val queue = player.getValue("player_queue").jsonObject
        val tracks = queue.getValue("playable_list").jsonArray
        assertEquals(listOf("42:7", "77", "43"), tracks.map { it.jsonObject.getValue("playable_id").jsonPrimitive.content })
        assertEquals(1, queue.getValue("current_playable_index").jsonPrimitive.int)
        assertEquals("101", tracks[1].jsonObject.getValue("album_id_optional").jsonPrimitive.content)
        val status = player.getValue("status").jsonObject
        assertFalse(status.getValue("paused").jsonPrimitive.boolean)
        assertEquals(0L, status.getValue("progress_ms").jsonPrimitive.long)
        assertEquals(45000L, status.getValue("duration_ms").jsonPrimitive.long)
    }

    @Test fun playReusesQueueAndRejectsLocalFiles() {
        val queue = request(TvCommand.Play("43", "B", null, 0))!!
            .getValue("update_player_state").jsonObject.getValue("player_state").jsonObject
            .getValue("player_queue").jsonObject
        assertEquals(1, queue.getValue("current_playable_index").jsonPrimitive.int)
        assertEquals(2, queue.getValue("playable_list").jsonArray.size)
        assertNull(request(TvCommand.Play("local:/Music/file", "file", null, 0)))
    }

    @Test fun skipPreservesQueueAndRejectsBadIndexes() {
        assertNull(request(TvCommand.Skip(-1)))
        assertNull(request(TvCommand.Skip(2)))
        val queue = request(TvCommand.Skip(1))!!.getValue("update_player_state").jsonObject
            .getValue("player_state").jsonObject.getValue("player_queue").jsonObject
        assertEquals(1, queue.getValue("current_playable_index").jsonPrimitive.int)
        assertEquals(2, queue.getValue("playable_list").jsonArray.size)
        assertTrue("wave_queue" in queue.getValue("queue").jsonObject)
    }
}

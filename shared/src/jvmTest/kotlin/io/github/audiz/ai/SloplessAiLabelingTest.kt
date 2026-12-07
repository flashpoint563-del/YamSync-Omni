package io.github.audiz.ai

import com.sun.net.httpserver.HttpServer
import io.github.audiz.api.ApiSessionContext
import io.github.audiz.api.SloplessClient
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.SloplessArtistData
import io.github.audiz.models.SloplessLookupResult
import io.github.audiz.models.SloplessPolicy
import io.github.audiz.models.SloplessTrackData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SloplessAiLabelingTest {

    @Test
    fun policyDecidesArtistUsing5PercentThresholdForSloplessAndYandex() {
        val belowThreshold = SloplessArtistData(
            id = 100L,
            name = "Human Band",
            aiTracks = 4,
            totalTracks = 100,
            yandexAiTracks = 1,
            yandexCheckedTracks = 50
        )
        val belowDecision = SloplessPolicy.decideArtist(belowThreshold)
        assertFalse(belowDecision.isAi)
        assertFalse(belowDecision.fromSlopless)
        assertFalse(belowDecision.fromYandex)

        val exactSloplessThreshold = SloplessArtistData(
            id = 101L,
            name = "Slop Band",
            aiTracks = 1,
            totalTracks = 20
        )
        val sloplessDecision = SloplessPolicy.decideArtist(exactSloplessThreshold)
        assertTrue(sloplessDecision.isAi)
        assertTrue(sloplessDecision.fromSlopless)
        assertFalse(sloplessDecision.fromYandex)

        val yandexOnlyThreshold = SloplessArtistData(
            id = 102L,
            name = "Yandex Marked Artist",
            aiTracks = 0,
            totalTracks = 0,
            yandexAiTracks = 2,
            yandexCheckedTracks = 40
        )
        val yandexDecision = SloplessPolicy.decideArtist(yandexOnlyThreshold)
        assertTrue(yandexDecision.isAi)
        assertFalse(yandexDecision.fromSlopless)
        assertTrue(yandexDecision.fromYandex)
    }

    @Test
    fun policyDecidesTrackUsingSloplessScoreAndYandexStatuses() {
        assertFalse(SloplessPolicy.decideTrack(SloplessTrackData(id = 1L, score = 0.5, scoreYandex = 0)).isAi)
        assertFalse(SloplessPolicy.decideTrack(SloplessTrackData(id = 2L, score = null, scoreYandex = 4)).isAi)

        val byScore = SloplessPolicy.decideTrack(SloplessTrackData(id = 3L, score = 0.51, scoreYandex = null))
        assertTrue(byScore.isAi)
        assertTrue(byScore.fromSlopless)
        assertFalse(byScore.fromYandex)

        for (status in 1..3) {
            val byYandex = SloplessPolicy.decideTrack(SloplessTrackData(id = 10L + status, score = 0.1, scoreYandex = status))
            assertTrue(byYandex.isAi)
            assertFalse(byYandex.fromSlopless)
            assertTrue(byYandex.fromYandex)
        }
    }

    @Test
    fun policyNormalizesYandexNumericIdsAndRejectsLocalIds() {
        assertEquals("12345", SloplessPolicy.normalizeYandexNumericId("12345"))
        assertEquals("12345", SloplessPolicy.normalizeYandexNumericId(" 12345:9988 "))
        assertNull(SloplessPolicy.normalizeYandexNumericId("local:/music/song.mp3"))
        assertNull(SloplessPolicy.normalizeYandexNumericId("0"))
        assertNull(SloplessPolicy.normalizeYandexNumericId("not-a-number"))
        assertNull(SloplessPolicy.normalizeYandexNumericId(null))
    }

    @Test
    fun clientAndManagerParseResponsesDeduplicateAndCacheLookups() = runBlocking {
        val artistCalls = AtomicInteger(0)
        val trackCalls = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/artist/") { exchange ->
            artistCalls.incrementAndGet()
            val id = exchange.requestURI.path.substringAfterLast('/')
            when (id) {
                "777" -> {
                    val body = """{"id":777,"name":"AI Synth","aiTracks":12,"totalTracks":20,"yandexAiTracks":1,"yandexCheckedTracks":10,"yandexAiTrackList":[{"id":999,"title":"Synthetic Dawn","status":2}]}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                else -> {
                    exchange.sendResponseHeaders(404, -1)
                    exchange.close()
                }
            }
        }
        server.createContext("/api/track/") { exchange ->
            trackCalls.incrementAndGet()
            val id = exchange.requestURI.path.substringAfterLast('/')
            when (id) {
                "999" -> {
                    val body = """{"id":999,"score":0.89,"scoreYandex":null}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                "555" -> {
                    val body = """{"id":555,"score":0.12,"scoreYandex":2}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                else -> {
                    exchange.sendResponseHeaders(404, -1)
                    exchange.close()
                }
            }
        }
        server.start()
        val apiContext = ApiSessionContext()
        val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = SloplessClient(apiContext, baseUrl = baseUrl)

            val artistFound = client.getArtist("777")
            assertTrue(artistFound is SloplessLookupResult.Found)
            assertEquals("AI Synth", artistFound.data.name)
            assertEquals(12, artistFound.data.aiTracks)

            assertEquals(SloplessLookupResult.NotFound, client.getArtist("404404"))
            assertTrue(client.getTrack("555") is SloplessLookupResult.Found)

            val manager = AiLabelingManager(managerScope, client, initialEnabled = true)
            val tracks = listOf(
                FullTrackInfo(
                    id = "999",
                    title = "Synthetic Dawn",
                    artists = listOf(FullArtistInfo(id = 777L, name = "AI Synth"))
                ),
                FullTrackInfo(
                    id = "999",
                    title = "Synthetic Dawn Duplicate",
                    artists = listOf(FullArtistInfo(id = 777L, name = "AI Synth"))
                ),
                FullTrackInfo(
                    id = "888",
                    title = "Organic Song",
                    artists = listOf(FullArtistInfo(id = 404404L, name = "Human"))
                )
            )
            manager.prefetchTracks(tracks)

            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline &&
                (!manager.isArtistAi("777") || !manager.isTrackAi("999"))
            ) {
                delay(20L)
            }

            val aiStatus = manager.getTrackAiStatus("999", listOf(777L))
            assertTrue(aiStatus.isAiTrack)
            assertTrue(aiStatus.isAiArtist)
            assertTrue(aiStatus.hasAny)

            val humanStatus = manager.getTrackAiStatus("888", listOf(404404L))
            assertFalse(humanStatus.hasAny)

            // Повторный prefetch из кэша не должен делать лишние HTTP-запросы
            val callsBefore = artistCalls.get() + trackCalls.get()
            manager.prefetchTrack("999", listOf(777L))
            delay(50L)
            val callsAfter = artistCalls.get() + trackCalls.get()
            assertEquals(callsBefore, callsAfter)

            // Отключение маркировки мгновенно скрывает статусы без очистки кэша,
            // но фильтрация для Моей волны продолжает возвращать корректные решения
            manager.updateEnabled(false)
            assertFalse(manager.getTrackAiStatus("999", listOf(777L)).hasAny)
            assertEquals(true, manager.getCachedTrackAiDecision(tracks[0]))
            assertEquals(false, manager.getCachedTrackAiDecision(tracks[2]))
            assertTrue(manager.isTrackOrArtistAi(tracks[0]))
            assertFalse(manager.isTrackOrArtistAi(tracks[2]))

            // Фоновая проверка нового трека работает и при отключённых UI-бейджах
            val callsBeforeDisabledFilter = artistCalls.get() + trackCalls.get()
            val track555 = FullTrackInfo(
                id = "555",
                title = "Yandex Marked",
                artists = listOf(FullArtistInfo(id = 404404L, name = "Human"))
            )
            assertNull(manager.getCachedTrackAiDecision(track555))
            assertTrue(manager.isTrackOrArtistAi(track555))
            assertEquals(true, manager.getCachedTrackAiDecision(track555))
            assertTrue(artistCalls.get() + trackCalls.get() > callsBeforeDisabledFilter)

            manager.updateEnabled(true)
            assertTrue(manager.getTrackAiStatus("999", listOf(777L)).hasAny)
        } finally {
            managerScope.cancel()
            apiContext.client.close()
            server.stop(0)
        }
    }
}

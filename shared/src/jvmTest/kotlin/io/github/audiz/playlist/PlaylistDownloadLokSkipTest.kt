package io.github.audiz.playlist

import com.sun.net.httpserver.HttpServer
import io.github.audiz.api.ApiSessionContext
import io.github.audiz.api.MusicRepository
import io.github.audiz.censor.TrackSourceMode
import io.github.audiz.censor.TrackSourceOverride
import io.github.audiz.censor.TrackSourceOverrideManager
import io.github.audiz.download.DownloadManager
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.player.CustomSourceTrackEntry
import io.github.audiz.player.LocalTrackResolver
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.URLProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlaylistDownloadLokSkipTest {

    private fun startMockYandexServer(
        playlistTrackIds: List<String>,
        requestedBatchTrackIds: CopyOnWriteArrayList<String>,
        onAudioRequest: (String) -> Unit = {}
    ): Pair<HttpServer, Int> {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/users/1/playlists/10") { exchange ->
            val tracksJson = playlistTrackIds.joinToString(",") { """{"id":"$it"}""" }
            val body = """{"result":{"tracks":[$tracksJson]}}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/tracks") { exchange ->
            val body = """
                {
                  "result": [
                    {
                      "id": "101",
                      "title": "Exact Local Track",
                      "durationMs": 180000,
                      "artists": [{"id": 1, "name": "Artist One"}]
                    },
                    {
                      "id": "102",
                      "title": "Fuzzy Local Song (Explicit)",
                      "durationMs": 200000,
                      "artists": [{"id": 2, "name": "Artist Two feat. Guest"}]
                    },
                    {
                      "id": "103",
                      "title": "Forced Yandex Track",
                      "durationMs": 190000,
                      "artists": [{"id": 3, "name": "Artist Three"}]
                    },
                    {
                      "id": "104",
                      "title": "Online Only Track",
                      "durationMs": 210000,
                      "artists": [{"id": 4, "name": "Artist Four"}]
                    },
                    {
                      "id": "105",
                      "title": "Manual Local Track",
                      "durationMs": 170000,
                      "artists": [{"id": 5, "name": "Artist Five"}]
                    }
                  ]
                }
            """.trimIndent().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/get-file-info/batch") { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty()
            val idsParam = query.split("&")
                .firstOrNull { it.startsWith("trackIds=") }
                ?.substringAfter("trackIds=")
                ?.let { URLDecoder.decode(it, "UTF-8") }
                .orEmpty()
            val ids = idsParam.split(",").map { it.trim() }.filter { it.isNotBlank() }
            requestedBatchTrackIds.addAll(ids)

            val infosJson = ids.joinToString(",") { id ->
                """
                {
                  "trackId": "$id",
                  "codec": "mp3",
                  "bitrate": 192,
                  "key": "00112233445566778899aabbccddeeff",
                  "url": "http://127.0.0.1:$port/cdn/$id.mp3"
                }
                """.trimIndent()
            }
            val body = """{"downloadInfos":[$infosJson]}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/cdn/") { exchange ->
            onAudioRequest(exchange.requestURI.path.substringAfterLast('/').substringBefore('.'))
            val audio = ByteArray(256) { 0x55 }
            exchange.responseHeaders.add("Content-Type", "audio/mpeg")
            exchange.sendResponseHeaders(200, audio.size.toLong())
            exchange.responseBody.use { it.write(audio) }
        }

        server.start()
        return server to port
    }

    private fun createMockedRepository(port: Int): MusicRepository {
        val client = ApiSessionContext.createDefaultHttpClient()
        client.plugin(HttpSend).intercept { request ->
            request.url.protocol = URLProtocol.HTTP
            request.url.host = "127.0.0.1"
            request.url.port = port
            execute(request)
        }
        return MusicRepository(context = ApiSessionContext(client))
    }

    @Test
    fun `downloadYandexPlaylistToLocal skips all LOK tracks and links local paths into offline playlist`() = runBlocking {
        val tempRoot = Files.createTempDirectory("pl_lok_test").toFile()
        val storageDir = File(tempRoot, "storage").apply { mkdirs() }
        val customDir = File(tempRoot, "my_music").apply { mkdirs() }

        val customExactFile = File(storageDir, "personal.flac").apply {
            writeBytes("exact_flac".toByteArray())
        }
        val customFuzzyFile = File(customDir, "Artist Two - Fuzzy Local Song.mp3").apply {
            writeBytes("fuzzy_mp3".toByteArray())
        }
        val customForcedYandexFile = File(customDir, "Artist Three - Forced Yandex Track.mp3").apply {
            writeBytes("custom_3".toByteArray())
        }

        val alreadyDownloaded = File(storageDir, "HQ/Artist Five/Artist Five — Manual Local Track.mp3").apply {
            parentFile.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val requestedBatchIds = CopyOnWriteArrayList<String>()
        val audioRequests = CopyOnWriteArrayList<String>()
        val releaseFirstTrack = CountDownLatch(1)
        val (server, port) = startMockYandexServer(
            playlistTrackIds = listOf("101", "102", "103", "104", "105"),
            requestedBatchTrackIds = requestedBatchIds,
            onAudioRequest = { id ->
                audioRequests.add(id)
                if (id == "103") releaseFirstTrack.await(10, TimeUnit.SECONDS)
            }
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        try {
            val repository = createMockedRepository(port)
            var customEntries = listOf(
                CustomSourceTrackEntry(
                    track = FullTrackInfo(
                        id = "local:${customExactFile.absolutePath}",
                        realId = customExactFile.absolutePath,
                        title = "Exact Local Track",
                        artists = listOf(FullArtistInfo(id = 1L, name = "Artist One"))
                    ),
                    sourceName = "Моя папка",
                    sourceOrder = 0
                ),
                CustomSourceTrackEntry(
                    track = FullTrackInfo(
                        id = "local:${customFuzzyFile.absolutePath}",
                        realId = customFuzzyFile.absolutePath,
                        title = "Fuzzy Local Song",
                        artists = listOf(FullArtistInfo(id = 2L, name = "Artist Two"))
                    ),
                    sourceName = "Моя папка",
                    sourceOrder = 0
                ),
                CustomSourceTrackEntry(
                    track = FullTrackInfo(
                        id = "local:${customForcedYandexFile.absolutePath}",
                        realId = customForcedYandexFile.absolutePath,
                        title = "Forced Yandex Track",
                        artists = listOf(FullArtistInfo(id = 3L, name = "Artist Three"))
                    ),
                    sourceName = "Моя папка",
                    sourceOrder = 0
                )
            )
            val resolver = LocalTrackResolver(
                getMusicStoragePath = { storageDir.absolutePath },
                getCustomSourceEntries = { customEntries },
                isCustomSourcesPriorityEnabled = { true },
                isFuzzyMatchingEnabled = { true }
            )
            // Намеренно НЕ вызываем resolver.warmUp() — фоновое скачивание должно само подгрузить индекс
            assertFalse(resolver.isPlaybackIndexReady())

            var persisted = ""
            val overrideManager = TrackSourceOverrideManager(
                repository = repository,
                localTrackResolver = resolver,
                initialShowBadges = false, // Even with badges hidden, LOK substitution must still skip download
                loadPersistedJson = { persisted },
                savePersistedJson = { persisted = it }
            )
            // Трек 103 принудительно переключён на оригинал Яндекса -> НЕ должен пропускаться как ЛОК
            overrideManager.setOverride("103", TrackSourceOverride(mode = TrackSourceMode.YANDEX_ORIGINAL))

            val downloadManager = DownloadManager(
                scope = scope,
                repository = repository,
                localTrackResolver = resolver,
                getSelectedQuality = { "1" },
                getPlayingTrackId = { null },
                getPlayingTrackTitle = { "" },
                getPlayingArtistName = { "" },
                getPlayingFilePath = { null }
            )
            val messages = CopyOnWriteArrayList<String>()
            val playlistManager = PlaylistManager(
                scope = scope,
                repository = repository,
                getMusicStoragePath = { storageDir.absolutePath },
                getAccessToken = { "" },
                downloadManager = downloadManager,
                onStatusMessage = { messages.add(it) },
                onError = { messages.add("ERR: $it") },
                trackSourceOverrideManager = overrideManager
            )

            playlistManager.downloadYandexPlaylistToLocal(
                PlaylistInfo(uid = 1L, kind = 10L, title = "Mix LOK", trackCount = 5)
            )

            withTimeout(5000L) { while ("103" !in audioRequests) delay(20L) }
            val prepared = assertNotNull(playlistManager.activeDownloadProgress)
            assertFalse(prepared.isIndeterminate)
            assertEquals(5, prepared.checkedCount)
            assertEquals(1, prepared.alreadyDownloadedCount)
            assertEquals(2, prepared.localCount)
            assertEquals(0, prepared.downloadedCount)

            withContext(Dispatchers.Main) { playlistManager.togglePlaylistDownloadPause() }
            assertTrue(assertNotNull(playlistManager.activeDownloadProgress).isPauseRequested)
            releaseFirstTrack.countDown()
            withTimeout(5000L) { while (playlistManager.activeDownloadProgress?.isPaused != true) delay(20L) }
            assertEquals(1, assertNotNull(playlistManager.activeDownloadProgress).downloadedCount)
            assertEquals(listOf("103"), audioRequests.toList())
            withContext(Dispatchers.Main) { playlistManager.togglePlaylistDownloadPause() }

            val deadline = System.currentTimeMillis() + 5000L
            while (playlistManager.activeDownloadProgress != null && System.currentTimeMillis() < deadline) {
                delay(30L)
            }
            // Ждём завершения сохранения в finally
            delay(150L)

            // 1. В батч-запрос к Яндексу попали ТОЛЬКО 103 (переключён на ЯНД) и 104 (онлайн)
            assertEquals(listOf("103", "104"), requestedBatchIds.toList())

            // 2. В хранилище скачаны ТОЛЬКО 103 и 104; 101 и 102 не скачивались
            assertFalse(resolver.isTrackDownloaded("Artist One", "Exact Local Track"))
            assertFalse(resolver.isTrackDownloaded("Artist Two feat. Guest", "Fuzzy Local Song (Explicit)"))
            assertTrue(resolver.isTrackDownloaded("Artist Three", "Forced Yandex Track"))
            assertTrue(resolver.isTrackDownloaded("Artist Four", "Online Only Track"))

            // The offline playlist contains new downloads, the existing copy, and both links.
            val offlinePlaylist = playlistManager.localPlaylists.firstOrNull { it.title == "Mix LOK" }
            assertNotNull(offlinePlaylist)
            assertEquals(5, offlinePlaylist.trackPaths.size)
            assertTrue(offlinePlaylist.trackPaths.any { File(it).canonicalFile == alreadyDownloaded.canonicalFile })
            val normPaths = offlinePlaylist.trackPaths.map { it.replace('\\', '/') }
            assertTrue(customExactFile.absolutePath.replace('\\', '/') in normPaths)
            assertTrue(customFuzzyFile.absolutePath.replace('\\', '/') in normPaths)
            assertTrue(messages.any { it.contains("2 ЛОК") })
            assertEquals(
                setOf(customExactFile.canonicalFile, customFuzzyFile.canonicalFile),
                offlinePlaylist.linkedTrackPaths.map { File(it).canonicalFile }.toSet()
            )

            // The stored links must stay protected even after the custom source is disconnected.
            customEntries = emptyList()
            playlistManager.deleteLocalPlaylist(offlinePlaylist.id)
            val deleteDeadline = System.currentTimeMillis() + 5000L
            while (messages.none { it.contains("Плейлист и") && it.contains("удалены") } &&
                System.currentTimeMillis() < deleteDeadline
            ) {
                delay(30L)
            }
            assertTrue(messages.any { it.contains("Плейлист и 3 скачанных треков удалены") })
            assertTrue(customExactFile.exists())
            assertTrue(customFuzzyFile.exists())
        } finally {
            releaseFirstTrack.countDown()
            LocalTrackResolver.invalidateAllCaches()
            scope.cancel()
            server.stop(0)
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `downloadTracksCollectionToLibrary skips custom-folder and manual LOK tracks`() = runBlocking {
        val tempRoot = Files.createTempDirectory("col_lok_test").toFile()
        val storageDir = File(tempRoot, "storage").apply { mkdirs() }
        val customDir = File(tempRoot, "my_music").apply { mkdirs() }

        val customExactFile = File(storageDir, "personal.flac").apply {
            writeBytes("exact_flac".toByteArray())
        }
        val manualFile = File(tempRoot, "manual_105.mp3").apply {
            writeBytes("manual_mp3".toByteArray())
        }

        val requestedBatchIds = CopyOnWriteArrayList<String>()
        val (server, port) = startMockYandexServer(
            playlistTrackIds = listOf("101", "104", "105"),
            requestedBatchTrackIds = requestedBatchIds
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        try {
            val repository = createMockedRepository(port)
            val resolver = LocalTrackResolver(
                getMusicStoragePath = { storageDir.absolutePath },
                getCustomSourceEntries = {
                    listOf(
                        CustomSourceTrackEntry(
                            track = FullTrackInfo(
                                id = "local:${customExactFile.absolutePath}",
                                realId = customExactFile.absolutePath,
                                title = "Exact Local Track",
                                artists = listOf(FullArtistInfo(id = 1L, name = "Artist One"))
                            ),
                            sourceName = "Моя папка",
                            sourceOrder = 0
                        )
                    )
                },
                isCustomSourcesPriorityEnabled = { true },
                isFuzzyMatchingEnabled = { true }
            )

            var persisted = ""
            val overrideManager = TrackSourceOverrideManager(
                repository = repository,
                localTrackResolver = resolver,
                initialShowBadges = true,
                loadPersistedJson = { persisted },
                savePersistedJson = { persisted = it }
            )
            // Трек 105 привязан вручную как LOCAL_FILE -> ЛОК
            overrideManager.setOverride(
                "105",
                TrackSourceOverride(
                    mode = TrackSourceMode.LOCAL_FILE,
                    customLocalPath = manualFile.absolutePath,
                    customLocalLabel = "manual_105.mp3"
                )
            )

            val downloadManager = DownloadManager(
                scope = scope,
                repository = repository,
                localTrackResolver = resolver,
                getSelectedQuality = { "1" },
                getPlayingTrackId = { null },
                getPlayingTrackTitle = { "" },
                getPlayingArtistName = { "" },
                getPlayingFilePath = { null }
            )
            val messages = CopyOnWriteArrayList<String>()
            val playlistManager = PlaylistManager(
                scope = scope,
                repository = repository,
                getMusicStoragePath = { storageDir.absolutePath },
                getAccessToken = { "" },
                downloadManager = downloadManager,
                onStatusMessage = { messages.add(it) },
                onError = { messages.add("ERR: $it") },
                trackSourceOverrideManager = overrideManager
            )

            playlistManager.downloadTracksCollectionToLibrary(
                collectionId = "album:99",
                collectionTitle = "Test Album",
                rawTrackIds = listOf("101", "104", "105")
            )

            val deadline = System.currentTimeMillis() + 5000L
            while (playlistManager.activeDownloadProgress != null && System.currentTimeMillis() < deadline) {
                delay(30L)
            }

            // Только 104 запрашивался и скачивался; 101 (папка) и 105 (ручной файл) пропущены
            assertEquals(listOf("104"), requestedBatchIds.toList())
            assertFalse(resolver.isTrackDownloaded("Artist One", "Exact Local Track"))
            assertFalse(resolver.isTrackDownloaded("Artist Five", "Manual Local Track"))
            assertTrue(resolver.isTrackDownloaded("Artist Four", "Online Only Track"))
            assertTrue(messages.any { it.contains("ЛОК пропущено 2") })
        } finally {
            LocalTrackResolver.invalidateAllCaches()
            scope.cancel()
            server.stop(0)
            tempRoot.deleteRecursively()
        }
    }
}

package io.github.audiz.censor

import com.sun.net.httpserver.HttpServer
import io.github.audiz.api.ApiSessionContext
import io.github.audiz.api.FckCensorClient
import io.github.audiz.api.FckCensorRegistry
import io.github.audiz.api.LyricsClient
import io.github.audiz.api.MediaStreamClient
import io.github.audiz.api.MusicRepository
import io.github.audiz.clearFckCensorCache
import io.github.audiz.loadFckCensorCache
import io.github.audiz.models.FckCensorDatabase
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.LyricsSource
import io.github.audiz.player.CustomSourceTrackEntry
import io.github.audiz.player.LocalMatchSource
import io.github.audiz.player.LocalTrackResolver
import io.github.audiz.player.TrackMatchQuery
import io.github.audiz.saveFckCensorCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FckCensorClientAndMediaTest {

    @Test
    fun clientFollowsRedirectsStripsAuthAndMediaStreamsUnencryptedDirectUrls() = runBlocking {
        val seenAuthOnRedirectedList = AtomicReference<String?>(null)
        val seenAuthOnAudio = AtomicReference<String?>(null)

        // Synthetic MP3 payload (ID3 header + deterministic body > 256 bytes)
        val mp3Payload = ByteArray(1024) { i -> ((i * 31) and 0xFF).toByte() }.apply {
            this[0] = 'I'.code.toByte()
            this[1] = 'D'.code.toByte()
            this[2] = '3'.code.toByte()
        }
        // Synthetic FLAC payload without Range support (server returns 200 OK full body)
        val flacPayload = ByteArray(600) { i -> ((i * 17) and 0xFF).toByte() }.apply {
            this[0] = 'f'.code.toByte()
            this[1] = 'L'.code.toByte()
            this[2] = 'a'.code.toByte()
            this[3] = 'C'.code.toByte()
        }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/list-redirect") { exchange ->
            exchange.responseHeaders.add("Location", "/list_v2.json")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }

        server.createContext("/list_v2.json") { exchange ->
            seenAuthOnRedirectedList.set(exchange.requestHeaders.getFirst("Authorization"))
            val body = """
                {
                  "sources": [
                    {
                      "tracks": {
                        "111": { "id": "111", "title": "Unblocked MP3", "durationMs": 200000 }
                      },
                      "tracksStorages": [
                        {
                          "urlTemplate": "http://127.0.0.1:$port/cdn/%%",
                          "tracks": {
                            "111": "redirect-mp3",
                            "222": { "url": "http://127.0.0.1:$port/cdn/no-range-flac", "durationMs": 120000 }
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/cdn/redirect-mp3") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/cdn/actual-mp3")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }

        server.createContext("/cdn/actual-mp3") { exchange ->
            seenAuthOnAudio.set(exchange.requestHeaders.getFirst("Authorization"))
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").split("-")
                val start = spec[0].toInt()
                val end = spec.getOrNull(1)?.toIntOrNull()?.coerceAtMost(mp3Payload.lastIndex) ?: mp3Payload.lastIndex
                val slice = mp3Payload.copyOfRange(start, end + 1)
                exchange.responseHeaders.add("Content-Type", "application/octet-stream")
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${mp3Payload.size}")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.responseHeaders.add("Content-Type", "application/octet-stream")
                exchange.sendResponseHeaders(200, mp3Payload.size.toLong())
                exchange.responseBody.use { it.write(mp3Payload) }
            }
        }

        server.createContext("/cdn/no-range-flac") { exchange ->
            exchange.responseHeaders.add("Content-Type", "audio/flac")
            exchange.sendResponseHeaders(200, flacPayload.size.toLong())
            exchange.responseBody.use { it.write(flacPayload) }
        }

        server.start()
        val ctx = ApiSessionContext()
        ctx.updateAccessToken("OAuth secret-yandex-token")
        try {
            val registry = FckCensorRegistry()
            val fckClient = FckCensorClient(ctx, listUrl = "http://127.0.0.1:$port/list-redirect")
            val fetchResult = fckClient.fetchRemoteList()
            registry.updateDatabase(fetchResult.database)

            assertNull(seenAuthOnRedirectedList.get())
            assertEquals(2, fetchResult.database.tracksCount)

            val mediaClient = MediaStreamClient(ctx, registry)

            // 1. Stream meta sniffs MP3 magic bytes even when Content-Type is application/octet-stream
            val meta111 = mediaClient.getTrackStreamMeta("111")
            assertTrue(meta111.aesKey.isEmpty())
            assertEquals("mp3", meta111.codec)
            assertEquals(mp3Payload.size.toLong(), meta111.totalSizeBytes)
            assertNull(seenAuthOnAudio.get())

            // 2. Range fetch returns exact unencrypted slice
            val range111 = mediaClient.fetchEncryptedRange(meta111.directUrl, 100L, 299L)
            assertContentEquals(mp3Payload.copyOfRange(100, 300), range111)

            // 3. Full download returns exact MP3 bytes
            val downloaded111 = mediaClient.downloadTrackAudio("111")
            assertEquals("mp3", downloaded111.type)
            assertContentEquals(mp3Payload, downloaded111.result)

            // 4. Streaming sink sniffs FLAC magic bytes and writes exact bytes
            val sinkOut = ByteArrayOutputStream()
            var sinkCodec = ""
            val streamInfo = mediaClient.downloadTrackAudioToSink(
                trackId = "222",
                onStart = { codec, _, _ ->
                    sinkCodec = codec
                    true
                },
                onChunk = { bytes, len ->
                    sinkOut.write(bytes, 0, len)
                }
            )
            assertEquals("flac", sinkCodec)
            assertEquals("flac", streamInfo.type)
            assertContentEquals(flacPayload, sinkOut.toByteArray())

            // 5. Server returning 200 OK on Range request is sliced properly
            val meta222 = mediaClient.getTrackStreamMeta("222")
            assertEquals("flac", meta222.codec)
            assertEquals(flacPayload.size.toLong(), meta222.totalSizeBytes)
            val range222 = mediaClient.fetchEncryptedRange(meta222.directUrl, 50L, 149L)
            assertContentEquals(flacPayload.copyOfRange(50, 150), range222)
        } finally {
            server.stop(0)
            ctx.client.close()
        }
    }

    @Test
    fun stage1CustomFolderPriorityBeatsFckCensorStreamEvenWhenNamesDiffer() {
        val tempRoot = Files.createTempDirectory("fckcensor_priority_test").toFile()
        try {
            val storageDir = File(tempRoot, "MusicStorage").apply { mkdirs() }
            val customDir = File(tempRoot, "MyUncensored").apply { mkdirs() }
            val localFlac = File(customDir, "Oxxxymiron - Город под подошвой (Original).flac")
            localFlac.writeBytes("local_flac_audio".toByteArray())

            val db = FckCensorDatabase.parseListV2(
                """
                {
                  "sources": [
                    {
                      "tracks": {
                        "777": {
                          "id": "777",
                          "title": "Город под подошвой",
                          "artists": [{ "id": "55", "name": "Oxxxymiron" }]
                        }
                      },
                      "tracksStorages": [
                        { "urlTemplate": "https://cdn.example/%%.mp3", "trackIds": ["777"] }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
            val registry = FckCensorRegistry(initialEnabled = true, initialDatabase = db)
            val censoredYandexTrack = FullTrackInfo(
                id = "777",
                title = "***** *** ********",
                artists = listOf(FullArtistInfo(id = 55L, name = "Oxxxymiron"))
            )
            val spoofed = registry.spoofFullTrackInfo(censoredYandexTrack)
            assertNotNull(registry.resolveAudioReplacement("777"))

            val resolver = LocalTrackResolver(
                getMusicStoragePath = { storageDir.absolutePath },
                getCustomSourceEntries = {
                    listOf(
                        CustomSourceTrackEntry(
                            track = FullTrackInfo(
                                id = "local:${localFlac.absolutePath}",
                                realId = localFlac.absolutePath,
                                title = "Город под подошвой (Original)",
                                artists = listOf(FullArtistInfo(id = 55L, name = "Oxxxymiron"))
                            ),
                            sourceName = "Личный архив",
                            sourceOrder = 0
                        )
                    )
                },
                isCustomSourcesPriorityEnabled = { true },
                isFuzzyMatchingEnabled = { true }
            )

            // Even if playback started with censored title while alternativeQueries has spoofed metadata:
            val resolution = resolver.resolveForPlayback(
                trackId = "777",
                artist = censoredYandexTrack.artists.first().name,
                title = censoredYandexTrack.title,
                alternativeQueries = listOf(
                    TrackMatchQuery(
                        trackId = "777",
                        artist = spoofed.artists.first().name,
                        title = spoofed.title
                    )
                )
            )
            assertNotNull(resolution)
            assertEquals(LocalMatchSource.CUSTOM_SOURCE, resolution.source)
            assertEquals(localFlac.absolutePath.replace('\\', '/'), resolution.filePath.replace('\\', '/'))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun diskCacheAndCensorBypassManagerHandleFreshExpiredAndErrorFallback() = runBlocking {
        val tempRoot = Files.createTempDirectory("fckcensor_cache_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        var serveError = false
        server.createContext("/list_v2.json") { exchange ->
            if (serveError) {
                exchange.sendResponseHeaders(503, -1)
                exchange.close()
            } else {
                val body = """{"sources":[{"tracks":{"888":{"id":"888","title":"Refreshed Track"}}}]}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        server.start()
        val ctx = ApiSessionContext()
        try {
            val initialJson = """{"sources":[{"tracks":{"555":{"id":"555","title":"Cached Track"}}}]}"""
            saveFckCensorCache(tempRoot.absolutePath, initialJson)

            val fresh = loadFckCensorCache(tempRoot.absolutePath, maxAgeMs = 60_000L)
            assertNotNull(fresh)
            assertFalse(fresh.isExpired)
            assertEquals(initialJson, fresh.rawJson)

            // Simulate cache error fallback: mark cache expired and serve 503 during startupLoad
            val cacheFile = File(tempRoot, "fckcensor_cache/list_v2.json")
            assertTrue(cacheFile.setLastModified(System.currentTimeMillis() - 8L * 60 * 60 * 1000L))
            serveError = true
            val repo = MusicRepository(
                context = ctx,
                fckCensorClient = FckCensorClient(ctx, listUrl = "http://127.0.0.1:$port/list_v2.json")
            )
            val manager = CensorBypassManager(
                scope = scope,
                repository = repo,
                getStoragePath = { tempRoot.absolutePath },
                initialEnabled = true,
                mainDispatcher = Dispatchers.Unconfined
            )
            manager.startupLoad().join()
            // Cached track 555 remains active despite expired refresh failing with 503
            assertEquals("Cached Track", repo.fckCensorRegistry.database.getTrackSpoof("555")?.title)
            assertNotNull(manager.lastError)

            // Now allow server to succeed and manually refresh
            serveError = false
            manager.refreshNow(force = true).join()
            assertEquals("Refreshed Track", repo.fckCensorRegistry.database.getTrackSpoof("888")?.title)
            assertNull(manager.lastError)

            assertTrue(clearFckCensorCache(tempRoot.absolutePath))
            assertNull(loadFckCensorCache(tempRoot.absolutePath))

            // Source URL mismatch marks fresh cache expired so switching to FkCensorData refreshes immediately
            saveFckCensorCache(
                basePath = tempRoot.absolutePath,
                rawJson = initialJson,
                sourceUrl = "https://raw.githubusercontent.com/Hazzz895/FckCensorData/main/list_v2.json"
            )
            val mismatched = loadFckCensorCache(
                basePath = tempRoot.absolutePath,
                maxAgeMs = 60_000L,
                expectedSourceUrl = "https://raw.githubusercontent.com/fcensor-data/FkCensorData/main/list_v2.json"
            )
            assertNotNull(mismatched)
            assertTrue(mismatched.isExpired)
        } finally {
            server.stop(0)
            ctx.client.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun lyricsClientFetchesSyncedLrcFromFkCensorDataWithoutAuthHeader() = runBlocking {
        val seenAuth = AtomicReference<String?>(null)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/lyrics/600000001000046.lrc") { exchange ->
            seenAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            val body = "[00:01.50]Первая строка\n[00:05.00]Вторая строка\n".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val ctx = ApiSessionContext()
        ctx.updateAccessToken("OAuth secret-yandex-token")
        try {
            val db = FckCensorDatabase.parseListV2(
                """
                {
                  "sources": [
                    {
                      "tracks": {
                        "600000001000046": {
                          "title": "Test Song",
                          "__fckCensor": {
                            "lyrics": "http://127.0.0.1:$port/lyrics/600000001000046.lrc?v=123"
                          }
                        }
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
            val registry = FckCensorRegistry(initialEnabled = true, initialDatabase = db)
            val lyricsClient = LyricsClient(ctx, registry)
            val result = lyricsClient.fetchLyrics(
                trackKey = "id:600000001000046",
                trackId = "600000001000046",
                title = "Test Song",
                artist = "FACE"
            )
            assertNotNull(result)
            assertTrue(result.isSynced)
            assertEquals(LyricsSource.FCK_CENSOR_SYNC, result.source)
            assertEquals(2, result.lines.size)
            assertEquals("Первая строка", result.lines[0].text)
            assertNull(seenAuth.get())
        } finally {
            server.stop(0)
            ctx.client.close()
        }
    }
}

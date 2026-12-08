package io.github.audiz.censor

import io.github.audiz.api.MusicRepository
import io.github.audiz.models.FckCensorDatabase
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.player.CustomSourceTrackEntry
import io.github.audiz.player.LocalMatchQuality
import io.github.audiz.player.LocalMatchSource
import io.github.audiz.player.LocalTrackResolution
import io.github.audiz.player.LocalTrackResolver
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackSourceOverrideManagerTest {

    private fun buildSampleDatabase(): FckCensorDatabase {
        val rawJson = """
            {
              "sources": [
                {
                  "supportedVersions": ">=2.0.0",
                  "albums": {
                    "500": {
                      "id": "500",
                      "title": "Restored Album",
                      "coverUri": "avatars.yandex.net/album500/%%"
                    }
                  },
                  "tracks": {
                    "101": {
                      "id": "101",
                      "title": "Uncensored Title",
                      "artists": [{ "id": "10", "name": "Artist One" }]
                    },
                    "202": {
                      "id": "202",
                      "title": "Meta Only Track",
                      "artists": [{ "id": "10", "name": "Artist One" }]
                    }
                  },
                  "tracksStorages": [
                    {
                      "urlTemplate": "cdn.example.com/audio/%%.mp3",
                      "trackIds": ["101"]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        return FckCensorDatabase.parseListV2(rawJson, clientVersion = "2.5.0")
    }

    @Test
    fun persistenceAndBypassedAudioSyncWorkAcrossInstances() {
        val tempDir = Files.createTempDirectory("override_persist_test").toFile()
        try {
            val manualFile = File(tempDir, "manual.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val repo = MusicRepository()
            repo.fckCensorRegistry.isEnabled = true
            repo.fckCensorRegistry.updateDatabase(buildSampleDatabase())

            val resolver = LocalTrackResolver(
                getMusicStoragePath = { tempDir.absolutePath },
                getCustomSourceEntries = { emptyList() },
                isCustomSourcesPriorityEnabled = { true },
                isFuzzyMatchingEnabled = { true }
            )

            var storedJson = ""
            val changedIds = mutableListOf<String>()
            val manager1 = TrackSourceOverrideManager(
                repository = repo,
                localTrackResolver = resolver,
                initialShowBadges = true,
                loadPersistedJson = { storedJson },
                savePersistedJson = { storedJson = it }
            ).apply {
                onOverridesChanged = { changedIds += it }
            }

            // 1. Обычное состояние: FckCensor аудио активно для 101
            assertNotNull(repo.fckCensorRegistry.resolveAudioReplacement("101"))
            assertTrue(repo.fckCensorRegistry.hasAnyAudioReplacement("101"))

            // 2. Переключение 101 на YANDEX_ORIGINAL -> отключает аудиоподмену, но hasAnyAudioReplacement == true
            manager1.setOverride("101:500", TrackSourceOverride(mode = TrackSourceMode.YANDEX_ORIGINAL))
            assertNull(repo.fckCensorRegistry.resolveAudioReplacement("101"))
            assertTrue(repo.fckCensorRegistry.hasAnyAudioReplacement("101"))
            assertEquals(listOf("101"), changedIds)

            // 3. Добавление ручного локального файла на другой трек и перезагрузка в новый менеджер
            manager1.setOverride(
                "303",
                TrackSourceOverride(
                    mode = TrackSourceMode.LOCAL_FILE,
                    customLocalPath = manualFile.absolutePath,
                    customLocalLabel = "My Rip.mp3"
                )
            )
            assertTrue(storedJson.isNotBlank())

            val repo2 = MusicRepository()
            repo2.fckCensorRegistry.isEnabled = true
            repo2.fckCensorRegistry.updateDatabase(buildSampleDatabase())
            val manager2 = TrackSourceOverrideManager(
                repository = repo2,
                localTrackResolver = resolver,
                loadPersistedJson = { storedJson },
                savePersistedJson = { storedJson = it }
            )
            assertEquals(2, manager2.getAllOverrides().size)
            assertEquals(TrackSourceMode.YANDEX_ORIGINAL, manager2.getOverride("101")?.mode)
            assertEquals(TrackSourceMode.LOCAL_FILE, manager2.getOverride("303")?.mode)
            assertNull(repo2.fckCensorRegistry.resolveAudioReplacement("101"))

            // 4. Сброс 101 в AUTO возвращает аудиоподмену FckCensor
            manager2.clearOverride("101")
            assertNull(manager2.getOverride("101"))
            assertNotNull(repo2.fckCensorRegistry.resolveAudioReplacement("101"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun resolveTrackStatusCoversAllKindsPrioritiesAndBadgeToggle() {
        val tempDir = Files.createTempDirectory("override_status_test").toFile()
        try {
            val storageDir = File(tempDir, "Storage").apply { mkdirs() }
            val customDir = File(tempDir, "CustomFolder").apply { mkdirs() }
            val customFile = File(customDir, "Artist One - Uncensored Title.flac").apply {
                writeBytes(byteArrayOf(4, 5, 6))
            }
            val manualFile = File(tempDir, "ManualOverride.mp3").apply {
                writeBytes(byteArrayOf(7, 8, 9))
            }

            val repo = MusicRepository()
            repo.fckCensorRegistry.isEnabled = true
            repo.fckCensorRegistry.updateDatabase(buildSampleDatabase())

            val customEntries = listOf(
                CustomSourceTrackEntry(
                    track = FullTrackInfo(
                        id = "local:${customFile.absolutePath}",
                        realId = customFile.absolutePath,
                        title = "Uncensored Title",
                        artists = listOf(FullArtistInfo(id = 10L, name = "Artist One"))
                    ),
                    sourceName = "Без цензуры",
                    sourceOrder = 0
                )
            )
            val resolver = LocalTrackResolver(
                getMusicStoragePath = { storageDir.absolutePath },
                getCustomSourceEntries = { customEntries },
                isCustomSourcesPriorityEnabled = { true },
                isFuzzyMatchingEnabled = { true }
            )

            var persisted = ""
            val manager = TrackSourceOverrideManager(
                repository = repo,
                localTrackResolver = resolver,
                initialShowBadges = true,
                loadPersistedJson = { persisted },
                savePersistedJson = { persisted = it }
            )

            // До прогрева индекса UI-резолвер не блокируется диском и падает на FCK для трека 101
            assertFalse(resolver.isPlaybackIndexReady())
            val beforeWarmUp = manager.resolveTrackStatus("101", "Uncensored Title", "Artist One")
            assertEquals(TrackSubstitutionKind.FCK_CENSOR_AUDIO, beforeWarmUp.kind)
            assertEquals("FCK", beforeWarmUp.badgeLabel)

            // Прогреваем индекс -> Stage 1 (локальная папка) выигрывает у FckCensor (Stage 2)
            resolver.warmUp()
            assertTrue(resolver.isPlaybackIndexReady())
            val customMatchStatus = manager.resolveTrackStatus("101", "Uncensored Title", "Artist One")
            assertEquals(TrackSubstitutionKind.LOCAL_CUSTOM_FOLDER, customMatchStatus.kind)
            assertEquals("ЛОК", customMatchStatus.badgeLabel)
            assertEquals("Без цензуры", customMatchStatus.customSourceName)

            // Только метаданные FckCensor (трек 202) и альбом 500
            val metaStatus = manager.resolveTrackStatus("202", "Meta Only Track", "Artist One")
            assertEquals(TrackSubstitutionKind.FCK_CENSOR_META, metaStatus.kind)
            assertEquals("FCK", metaStatus.badgeLabel)
            assertTrue(manager.isAlbumSpoofed(500L))
            assertFalse(manager.isAlbumSpoofed(999L))

            // Обычный трек без подмен
            val plainStatus = manager.resolveTrackStatus("777", "Regular Song", "Regular Artist")
            assertEquals(TrackSubstitutionKind.NONE, plainStatus.kind)
            assertFalse(plainStatus.hasBadge)

            // Ручной выбор FCK_CENSOR перебивает локальную папку
            manager.setOverride("101", TrackSourceOverride(mode = TrackSourceMode.FCK_CENSOR))
            val forcedFck = manager.resolveTrackStatus("101", "Uncensored Title", "Artist One")
            assertEquals(TrackSubstitutionKind.FCK_CENSOR_AUDIO, forcedFck.kind)
            assertTrue(forcedFck.isOverridden)

            manager.setOverride("888", TrackSourceOverride(mode = TrackSourceMode.FCK_CENSOR))
            val unavailableFck = manager.resolveTrackStatus(
                "888", "Uncensored Title", "Artist One", allowIndexLoad = true
            )
            assertFalse(unavailableFck.isLocalSubstituted)
            assertEquals(TrackSourceMode.FCK_CENSOR, unavailableFck.activeOverride?.mode)
            manager.setOverride("888", TrackSourceOverride(mode = TrackSourceMode.AUTO))

            // Ручной выбор YANDEX_ORIGINAL
            manager.setOverride("101", TrackSourceOverride(mode = TrackSourceMode.YANDEX_ORIGINAL))
            val forcedYandex = manager.resolveTrackStatus("101", "Uncensored Title", "Artist One")
            assertEquals(TrackSubstitutionKind.YANDEX_FORCED_ORIGINAL, forcedYandex.kind)
            assertEquals("ЯНД", forcedYandex.badgeLabel)

            // Ручной выбор LOCAL_FILE
            manager.setOverride(
                "101",
                TrackSourceOverride(
                    mode = TrackSourceMode.LOCAL_FILE,
                    customLocalPath = manualFile.absolutePath,
                    customLocalLabel = "ManualOverride.mp3"
                )
            )
            val forcedLocal = manager.resolveTrackStatus("101", "Uncensored Title", "Artist One")
            assertEquals(TrackSubstitutionKind.LOCAL_MANUAL, forcedLocal.kind)
            assertEquals("ЛОК", forcedLocal.badgeLabel)
            assertEquals("ManualOverride.mp3", forcedLocal.customSourceName)

            // Передача активного LocalTrackResolution напрямую тоже распознаётся
            val activeCustomResolution = LocalTrackResolution(
                filePath = customFile.absolutePath,
                source = LocalMatchSource.CUSTOM_SOURCE,
                matchQuality = LocalMatchQuality.FUZZY,
                score = 0.88,
                matchedArtist = "Artist One",
                matchedTitle = "Uncensored Title",
                sourceName = "Папка"
            )
            val directMatchStatus = manager.resolveTrackStatus(
                trackId = "888",
                title = "Uncensored Title",
                artist = "Artist One",
                activeLocalMatch = activeCustomResolution
            )
            assertEquals(TrackSubstitutionKind.LOCAL_CUSTOM_FOLDER, directMatchStatus.kind)

            // Выключение показа бейджей в настройках скрывает бейджи и статус альбома
            manager.updateShowBadges(false)
            assertFalse(manager.showBadges)
            assertFalse(manager.isAlbumSpoofed(500L))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

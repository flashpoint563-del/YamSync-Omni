package io.github.audiz.player

import io.github.audiz.api.MusicRepository
import io.github.audiz.download.DownloadManager
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.saveTrackFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalTrackResolverPriorityTest {

    @Test
    fun uiCanReadDownloadedSnapshotWhilePlaybackIndexIsBuilding() {
        val root = Files.createTempDirectory("downloaded_snapshot").toFile()
        val building = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val file = File(root, "Artist - Track.mp3").apply { writeBytes(byteArrayOf(1)) }
            val resolver = LocalTrackResolver(
                getMusicStoragePath = { root.absolutePath },
                getCustomSourceEntries = {
                    building.countDown()
                    check(finish.await(10, TimeUnit.SECONDS))
                    emptyList()
                },
                isCustomSourcesPriorityEnabled = { true },
                isFuzzyMatchingEnabled = { true }
            )
            val warmUp = workers.submit { resolver.warmUp() }
            assertTrue(building.await(5, TimeUnit.SECONDS))
            val uiLookup = workers.submit<String?> { resolver.peekDownloadedTrackPath("Artist", "Track") }
            val path = assertNotNull(uiLookup.get(2, TimeUnit.SECONDS))
            assertEquals(file.canonicalFile, File(path).canonicalFile)
            finish.countDown()
            warmUp.get(5, TimeUnit.SECONDS)
        } finally {
            finish.countDown()
            workers.shutdownNow()
            root.deleteRecursively()
        }
    }

    @Test
    fun testCustomFolderPriorityFuzzyMatchAndDeleteSafety() {
        val tempRoot = Files.createTempDirectory("resolver_priority_test").toFile()
        try {
            val storageDir = File(tempRoot, "MusicStorage").apply { mkdirs() }
            val hqDir = File(storageDir, "HQ").apply { mkdirs() }
            val customDir = File(tempRoot, "MyUncensoredFolder").apply { mkdirs() }

            // Стандартный скачанный трек
            saveTrackFile(
                hqDir.absolutePath,
                "Монеточка",
                "Монеточка — Каждый раз.m4a",
                "downloaded_m4a".toByteArray()
            )

            // Пользовательский файл в "Мои папки и плейлисты" с другим написанием / расширением
            val customFile = File(customDir, "01. Монеточка - Каждый раз (FLAC Rip).flac")
            customFile.writeBytes("custom_flac".toByteArray())

            // Второй трек только в пользовательской папке с цензурной звёздочкой на стороне Яндекса
            val customCensoredFile = File(customDir, "Noize MC - Вселенная бесконечна.mp3")
            customCensoredFile.writeBytes("custom_mp3".toByteArray())

            var prioritizeCustom = true
            var allowFuzzy = true

            val customEntries = listOf(
                CustomSourceTrackEntry(
                    track = FullTrackInfo(
                        id = "local:${customFile.absolutePath}",
                        realId = customFile.absolutePath,
                        title = "01. Каждый раз (FLAC Rip)",
                        artists = listOf(FullArtistInfo(id = 1L, name = "Монеточка"))
                    ),
                    sourceName = "Мои FLAC",
                    sourceOrder = 0
                ),
                CustomSourceTrackEntry(
                    track = FullTrackInfo(
                        id = "local:${customCensoredFile.absolutePath}",
                        realId = customCensoredFile.absolutePath,
                        title = "Вселенная бесконечна",
                        artists = listOf(FullArtistInfo(id = 2L, name = "Noize MC"))
                    ),
                    sourceName = "Мои FLAC",
                    sourceOrder = 0
                )
            )

            val resolver = LocalTrackResolver(
                getMusicStoragePath = { storageDir.absolutePath },
                getCustomSourceEntries = { customEntries },
                isCustomSourcesPriorityEnabled = { prioritizeCustom },
                isFuzzyMatchingEnabled = { allowFuzzy }
            )

            // 1. Приоритет пользовательской папки включён -> выбирается файл из customDir, даже если есть скачанный HQ
            val resolvedPriority = resolver.resolveForPlayback(
                trackId = "1001",
                artist = "Монеточка",
                title = "Каждый раз",
                selectedQuality = "2"
            )
            assertNotNull(resolvedPriority)
            assertEquals(LocalMatchSource.CUSTOM_SOURCE, resolvedPriority.source)
            assertEquals(customFile.absolutePath.replace('\\', '/'), resolvedPriority.filePath.replace('\\', '/'))

            // 2. При отключённом приоритете пользовательских папок -> побеждает скачанная библиотека
            prioritizeCustom = false
            val resolvedStandard = resolver.resolveForPlayback(
                trackId = "1001",
                artist = "Монеточка",
                title = "Каждый раз",
                selectedQuality = "2"
            )
            assertNotNull(resolvedStandard)
            assertEquals(LocalMatchSource.DOWNLOADED_LIBRARY, resolvedStandard.source)
            assertTrue(resolver.isPathInMusicStorage(resolvedStandard.filePath))
            assertFalse(resolver.isPathInMusicStorage(customFile.absolutePath))

            // 3. Нечёткий поиск: доп. символы / feat / пробелы
            prioritizeCustom = true
            val resolvedFuzzy = resolver.resolveForPlayback(
                trackId = "2002",
                artist = "Noize MC feat. Guest",
                title = "Вселенная  бесконечна! (Explicit)",
                selectedQuality = "1"
            )
            assertNotNull(resolvedFuzzy)
            assertEquals(customCensoredFile.absolutePath.replace('\\', '/'), resolvedFuzzy.filePath.replace('\\', '/'))

            // При отключённом нечётком поиске опечатка в названии не подменяет трек
            allowFuzzy = false
            val resolvedTypoFuzzyOff = resolver.resolveForPlayback(
                trackId = "2002",
                artist = "Noize MC",
                title = "Вселеная бескончна",
                selectedQuality = "1"
            )
            assertNull(resolvedTypoFuzzyOff)

            allowFuzzy = true
            val resolvedTypoFuzzyOn = resolver.resolveForPlayback(
                trackId = "2002",
                artist = "Noize MC",
                title = "Вселеная бескончна",
                selectedQuality = "1"
            )
            assertNotNull(resolvedTypoFuzzyOn)

            // 4. Безопасность DownloadManager: isTrackDownloaded и findLocalTrackFile НЕ возвращают файлы из customDir
            assertFalse(resolver.isTrackDownloaded("Noize MC", "Вселенная бесконечна"))
            assertNull(resolver.findLocalTrackFile("2002", "Noize MC", "Вселенная бесконечна", "1"))

            // Удаление онлайн-трека Noize MC через DownloadManager не должно удалять customCensoredFile,
            // даже если он сейчас воспроизводится в плеере как подмена!
            val downloadManager = DownloadManager(
                scope = CoroutineScope(Dispatchers.Unconfined),
                repository = MusicRepository(),
                localTrackResolver = resolver,
                getSelectedQuality = { "1" },
                getPlayingTrackId = { "2002" },
                getPlayingTrackTitle = { "Вселенная бесконечна" },
                getPlayingArtistName = { "Noize MC" },
                getPlayingFilePath = { customCensoredFile.absolutePath }
            )
            downloadManager.deleteTrack("2002", "Вселенная бесконечна", "Noize MC")
            assertTrue(customCensoredFile.exists(), "Custom source file must NEVER be deleted by DownloadManager.deleteTrack")
        } finally {
            LocalTrackResolver.invalidateAllCaches()
            tempRoot.deleteRecursively()
        }
    }
}

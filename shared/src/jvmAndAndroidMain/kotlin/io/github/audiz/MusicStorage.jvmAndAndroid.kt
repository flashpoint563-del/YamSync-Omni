package io.github.audiz

import io.github.audiz.models.FolderItem
import io.github.audiz.models.FolderListing
import io.github.audiz.models.FullAlbumInfo
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.PersonalPlaylistItemData
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.util.AppLogger
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile

private val yandexIndexLock = Any()

private data class CachedYandexIndex(
    val lastModified: Long,
    val length: Long,
    val checkedAtNanos: Long,
    val map: Map<String, String>
)

private const val YANDEX_INDEX_STAT_TTL_NANOS = 2_500_000_000L

private val yandexIndexCache = mutableMapOf<String, CachedYandexIndex>()

private fun normalizeIndexBase(basePath: String): String =
    basePath.trim().replace('\\', '/')

private fun normalizeIndexPath(path: String): String =
    path.trim().removePrefix("local:").removePrefix("file://").removePrefix("file:").replace('\\', '/')

private fun lookupYandexTrackId(index: Map<String, String>, path: String): String? {
    if (index.isEmpty() || path.isBlank()) return null
    val norm = normalizeIndexPath(path)
    index[norm]?.let { return it }
    val fileName = norm.substringAfterLast('/').lowercase()
    if (fileName.isNotBlank()) {
        index.entries.firstOrNull { (k, _) ->
            k.substringAfterLast('/').lowercase() == fileName
        }?.let { return it.value }
    }
    return null
}

private val playlistJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    isLenient = true
}

private val compactCacheJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = false
    isLenient = true
}

private val folderScanExecutor by lazy {
    java.util.concurrent.Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "YamSync-FolderScan").apply { isDaemon = true }
    }
}

private data class CachedFolderScanEntry(
    val tracks: List<FullTrackInfo>,
    val cacheVersion: Long,
    val verifiedInSession: Boolean
)

private val folderScanCacheLock = Any()
private val folderScanMemoryCache = mutableMapOf<String, CachedFolderScanEntry>()

private fun normalizeFolderCachePath(path: String): String =
    path.trim().replace('\\', '/').trimEnd('/').ifEmpty { "/" }

private fun getFolderScanCacheDir(cacheBasePath: String): File? {
    val appPrivate = getAppPrivateCacheDir()?.takeIf { it.isNotBlank() }
    if (appPrivate != null) {
        val dir = File(appPrivate, "folder_scan_cache")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
    if (cacheBasePath.isBlank()) return null
    return getPlaylistCacheDir(cacheBasePath)
}

private fun folderScanCacheFileName(folderPath: String): String {
    val norm = normalizeFolderCachePath(folderPath)
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(norm.toByteArray(Charsets.UTF_8))
    val hex = digest.take(12).joinToString("") { "%02x".format(it) }
    return "_folder_scan_$hex.json"
}


private fun sanitizePlaylistFileName(title: String): String {
    val clean = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    return clean.ifBlank { "Playlist" }
}

private fun getPlaylistCacheDir(basePath: String): File {
    val dir = File(basePath, "playlists_cache")
    if (!dir.exists()) {
        dir.mkdirs()
    }
    return dir
}

private fun cleanUpEmptyDir(dir: File?, basePath: String) {
    if (dir == null || !dir.isDirectory) return
    val base = File(basePath).canonicalFile
    val hq = File(base, "HQ").canonicalFile
    val lq = File(base, "LQ").canonicalFile
    val yamsync = File(base, "YamSync").canonicalFile
    val playlists = File(base, "playlists").canonicalFile
    val cache = File(base, "playlists_cache").canonicalFile
    val current = dir.canonicalFile

    if (current == base || current == hq || current == lq || current == yamsync || current == playlists || current == cache) return

    val contents = dir.listFiles()
    if (contents != null && contents.isEmpty()) {
        dir.delete()
        println("MusicStorage: Удалена пустая папка: ${dir.absolutePath}")
    }
}

/** Сохранить трек в структурированную папку: {basePath}/{Artist}/{fileName} */
actual fun saveTrackFile(basePath: String, artist: String, fileName: String, bytes: ByteArray) {
    val cleanArtist = sanitizeDirName(artist.ifBlank { "Unknown Artist" })
    val artistDir = File(basePath, cleanArtist)

    if (!artistDir.exists()) {
        artistDir.mkdirs()
    }

    val outputFile = File(artistDir, sanitizeKeepSpaces(fileName))
    outputFile.writeBytes(bytes)
    io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
    println("MusicStorage: Сохранён файл: ${outputFile.absolutePath}")
}

actual fun openTrackFileWriter(basePath: String, artist: String, fileName: String): TrackFileWriter {
    val artistDir = File(basePath, sanitizeDirName(artist.ifBlank { "Unknown Artist" }))
    if (!artistDir.exists()) artistDir.mkdirs()
    val outputFile = File(artistDir, sanitizeKeepSpaces(fileName))
    val stream = outputFile.outputStream().buffered(128 * 1024)
    return object : TrackFileWriter {
        override fun write(buffer: ByteArray, length: Int) = stream.write(buffer, 0, length)
        override fun close() {
            stream.close()
            io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
        }
        override fun abort() {
            runCatching { stream.close() }
            outputFile.delete()
        }
    }
}

/** Сохранить временный аудиофайл в целевую библиотеку с потоковым встраиванием тегов и обложки. */
fun saveTaggedAudioFileFromTemp(
    tempFile: File,
    basePath: String,
    artist: String,
    fileName: String,
    extension: String,
    title: String?,
    album: String?,
    year: String?,
    coverBytes: ByteArray?
): String {
    val cleanArtist = sanitizeDirName(artist.ifBlank { "Unknown Artist" })
    val artistDir = File(basePath, cleanArtist)
    if (!artistDir.exists()) artistDir.mkdirs()

    val outputFile = File(artistDir, sanitizeKeepSpaces(fileName))
    io.github.audiz.util.StreamingAudioTagger.tagAudioFileToOutput(
        sourceFile = tempFile,
        destFile = outputFile,
        extension = extension,
        title = title,
        artist = artist,
        album = album,
        year = year,
        coverBytes = coverBytes
    )
    io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
    println("MusicStorage: Сохранён файл (streamed): ${outputFile.absolutePath}")
    return outputFile.absolutePath
}

actual fun createStreamedAudioBuffer(extension: String): StreamedAudioBuffer {
    val safeExt = extension.lowercase().trimStart('.').ifBlank { "tmp" }
    val tempFile = File.createTempFile("yam_stream_", ".$safeExt").apply {
        deleteOnExit()
    }
    val stream = tempFile.outputStream().buffered(128 * 1024)
    var written = 0L
    var streamClosed = false

    fun closeStreamQuietly() {
        if (!streamClosed) {
            streamClosed = true
            stream.flush()
            stream.close()
        }
    }

    return object : StreamedAudioBuffer {
        override fun write(buffer: ByteArray, length: Int) {
            if (length <= 0) return
            stream.write(buffer, 0, length)
            written += length
        }

        override fun bytesWritten(): Long = written

        override fun commitToTrackFile(
            basePath: String,
            artist: String,
            fileName: String,
            extension: String,
            title: String?,
            album: String?,
            year: String?,
            coverBytes: ByteArray?
        ): String {
            return try {
                closeStreamQuietly()
                saveTaggedAudioFileFromTemp(
                    tempFile = tempFile,
                    basePath = basePath,
                    artist = artist,
                    fileName = fileName,
                    extension = extension,
                    title = title,
                    album = album,
                    year = year,
                    coverBytes = coverBytes
                )
            } finally {
                tempFile.delete()
            }
        }

        override fun commitToFolder(
            targetDir: String,
            fileName: String,
            extension: String,
            title: String?,
            artist: String?,
            album: String?,
            year: String?,
            coverBytes: ByteArray?
        ): String? {
            return try {
                closeStreamQuietly()
                val dir = File(targetDir)
                if (!dir.exists()) dir.mkdirs()
                val destFile = File(dir, sanitizeKeepSpaces(fileName))
                io.github.audiz.util.StreamingAudioTagger.tagAudioFileToOutput(
                    sourceFile = tempFile,
                    destFile = destFile,
                    extension = extension,
                    title = title,
                    artist = artist,
                    album = album,
                    year = year,
                    coverBytes = coverBytes
                )
                io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
                println("MusicStorage: Файл сохранён напрямую в папку (streamed): ${destFile.absolutePath}")
                destFile.absolutePath
            } catch (e: Exception) {
                println("MusicStorage: ❌ Ошибка потокового сохранения в папку: ${e.message}")
                null
            } finally {
                tempFile.delete()
            }
        }

        override fun commitToDirectPath(
            destFilePath: String,
            extension: String,
            title: String?,
            artist: String?,
            album: String?,
            year: String?,
            coverBytes: ByteArray?
        ): String? {
            return try {
                closeStreamQuietly()
                val destFile = File(destFilePath)
                destFile.parentFile?.mkdirs()
                io.github.audiz.util.StreamingAudioTagger.tagAudioFileToOutput(
                    sourceFile = tempFile,
                    destFile = destFile,
                    extension = extension,
                    title = title,
                    artist = artist,
                    album = album,
                    year = year,
                    coverBytes = coverBytes
                )
                println("MusicStorage: Файл сохранён по пути (streamed): ${destFile.absolutePath}")
                destFile.absolutePath
            } catch (e: Exception) {
                println("MusicStorage: ❌ Ошибка потокового сохранения по прямому пути: ${e.message}")
                null
            } finally {
                tempFile.delete()
            }
        }

        override fun abort() {
            if (!streamClosed) {
                streamClosed = true
                runCatching { stream.close() }
            }
            tempFile.delete()
        }
    }
}

/** Сохранить файл напрямую в указанную папку: {targetDir}/{fileName} */
actual fun saveTrackToFolder(targetDir: String, fileName: String, bytes: ByteArray): String? {
    return try {
        val dir = File(targetDir)
        if (!dir.exists()) dir.mkdirs()
        val destFile = File(dir, sanitizeKeepSpaces(fileName))
        destFile.writeBytes(bytes)
        io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
        println("MusicStorage: Файл сохранён напрямую в папку: ${destFile.absolutePath}")
        destFile.absolutePath
    } catch (e: Exception) {
        println("MusicStorage: ❌ Ошибка сохранения в папку: ${e.message}")
        null
    }
}

/** Скопировать существующий файл в указанную папку: {targetDir}/{destFileName} */
actual fun copyFileToFolder(sourceFilePath: String, targetDir: String, destFileName: String?): String? {
    return try {
        val src = File(sourceFilePath)
        if (!src.exists()) return null
        val dir = File(targetDir)
        if (!dir.exists()) dir.mkdirs()
        val finalName = sanitizeKeepSpaces(destFileName ?: src.name)
        val destFile = File(dir, finalName)
        src.copyTo(destFile, overwrite = true)
        println("MusicStorage: Файл скопирован в папку: ${destFile.absolutePath}")
        destFile.absolutePath
    } catch (e: Exception) {
        println("MusicStorage: ❌ Ошибка копирования в папку: ${e.message}")
        null
    }
}

/** Сохранить файл по прямому целевому пути: {destFilePath} */
actual fun saveFileToDirectPath(destFilePath: String, bytes: ByteArray): String? {
    return try {
        val destFile = File(destFilePath)
        destFile.parentFile?.mkdirs()
        destFile.writeBytes(bytes)
        println("MusicStorage: Файл сохранён по пути: ${destFile.absolutePath}")
        destFile.absolutePath
    } catch (e: Exception) {
        println("MusicStorage: ❌ Ошибка сохранения по прямому пути: ${e.message}")
        null
    }
}

/** Скопировать существующий файл по прямому целевому пути: {destFilePath} */
actual fun copyFileToDirectPath(sourceFilePath: String, destFilePath: String): String? {
    return try {
        val src = File(sourceFilePath)
        if (!src.exists()) return null
        val destFile = File(destFilePath)
        destFile.parentFile?.mkdirs()
        src.copyTo(destFile, overwrite = true)
        println("MusicStorage: Файл скопирован по прямому пути: ${destFile.absolutePath}")
        destFile.absolutePath
    } catch (e: Exception) {
        println("MusicStorage: ❌ Ошибка копирования по прямому пути: ${e.message}")
        null
    }
}

/** Разрешить локальный путь к файлу с быстрым O(1) поиском в папке музыки и её поддиректориях */
actual fun resolveLocalPath(path: String): String {
    val clean = path.trim().removePrefix("local:").removePrefix("file://").removePrefix("file:")
    if (clean.isBlank()) return ""

    return try {
        val rawFile = File(clean)
        if (rawFile.exists() && rawFile.isFile) return rawFile.absolutePath

        // Нормализуем путь для кроссплатформенности (Windows \ vs Unix /)
        val normalized = clean.replace('\\', '/')
        val fileName = normalized.substringAfterLast('/')
        val parentName = normalized.substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotBlank() }
        val baseName = fileName.substringBeforeLast('.')

        val baseMusic = loadMusicStoragePath()?.takeIf { runCatching { File(it).exists() }.getOrDefault(false) } ?: getDefaultMusicDir()
        val baseDir = File(baseMusic)
        if (!baseDir.exists()) return rawFile.absolutePath

        // Кандидаты прямого поиска (директории для O(1) проверок существования файлов)
        val candidateDirs = mutableListOf<File>()
        candidateDirs.add(baseDir)
        candidateDirs.add(File(baseDir, "YamSync"))
        candidateDirs.add(File(baseDir, "HQ"))
        candidateDirs.add(File(baseDir, "LQ"))

        if (!parentName.isNullOrBlank() && parentName != "HQ" && parentName != "LQ" && parentName != "YamSync") {
            candidateDirs.add(File(baseDir, parentName))
            candidateDirs.add(File(baseDir, "YamSync/$parentName"))
            candidateDirs.add(File(baseDir, "HQ/$parentName"))
            candidateDirs.add(File(baseDir, "LQ/$parentName"))
            val sanitizedParent = sanitizeDirName(parentName)
            if (sanitizedParent != parentName) {
                candidateDirs.add(File(baseDir, sanitizedParent))
                candidateDirs.add(File(baseDir, "YamSync/$sanitizedParent"))
                candidateDirs.add(File(baseDir, "HQ/$sanitizedParent"))
                candidateDirs.add(File(baseDir, "LQ/$sanitizedParent"))
            }
        }

        // Извлекаем возможного артиста из имени файла вида "Исполнитель — Название.mp3"
        val delimiters = listOf(" — ", " – ", " - ", "_—_", "_-_", "-")
        for (delim in delimiters) {
            if (fileName.contains(delim)) {
                val potentialArtist = fileName.split(delim, limit = 2)[0].trim()
                if (potentialArtist.isNotBlank() && potentialArtist != parentName) {
                    candidateDirs.add(File(baseDir, potentialArtist))
                    candidateDirs.add(File(baseDir, "YamSync/$potentialArtist"))
                    candidateDirs.add(File(baseDir, "HQ/$potentialArtist"))
                    candidateDirs.add(File(baseDir, "LQ/$potentialArtist"))
                    val sanArtist = sanitizeDirName(potentialArtist)
                    if (sanArtist != potentialArtist) {
                        candidateDirs.add(File(baseDir, sanArtist))
                        candidateDirs.add(File(baseDir, "YamSync/$sanArtist"))
                        candidateDirs.add(File(baseDir, "HQ/$sanArtist"))
                        candidateDirs.add(File(baseDir, "LQ/$sanArtist"))
                    }
                }
                break
            }
        }

        val extList = listOf(".m4a", ".mp3", ".flac", ".aac", ".opus", ".wav", ".ogg")
        val candidateFileNames = mutableListOf<String>()
        candidateFileNames.add(fileName)
        for (ext in extList) {
            candidateFileNames.add("$baseName$ext")
        }

        // Проверяем каждого кандидата в подготовленных директориях без рекурсивного сканирования
        for (dir in candidateDirs.distinct()) {
            if (!dir.exists() || !dir.isDirectory) continue
            for (name in candidateFileNames.distinct()) {
                val f = File(dir, name)
                if (f.exists() && f.isFile) return f.absolutePath
            }
        }

        rawFile.absolutePath
    } catch (_: Throwable) {
        clean
    }
}

/** Проверить, существует ли трек на диске */
actual fun trackFileExists(basePath: String, artist: String, fileName: String): Boolean {
    return try {
        val cleanArtist = sanitizeDirName(artist.ifBlank { "Unknown Artist" })
        val file = File(File(basePath, cleanArtist), fileName)
        if (file.exists() && file.isFile) return true
        val direct = File(basePath, fileName)
        if (direct.exists() && direct.isFile) return true
        val resolved = resolveLocalPath(file.absolutePath)
        if (resolved.isNotBlank()) File(resolved).exists() else false
    } catch (_: Throwable) {
        false
    }
}

/** Проверить существование файла по прямому пути */
actual fun localFileExists(filePath: String): Boolean {
    if (filePath.isBlank()) return false
    return try {
        val file = File(filePath)
        if (file.exists() && file.isFile) return true
        val resolved = resolveLocalPath(filePath)
        if (resolved.isNotBlank()) File(resolved).exists() else false
    } catch (_: Throwable) {
        false
    }
}

/** Проверить, является ли путь существующей директорией */
actual fun isDirectory(path: String): Boolean {
    if (path.isBlank()) return false
    return try {
        val f = File(path)
        f.exists() && f.isDirectory
    } catch (_: Throwable) {
        false
    }
}

/** Прочитать содержимое текстового файла (например, плейлиста M3U) */
actual fun readTextFile(path: String): String? {
    if (path.isBlank()) return null
    return try {
        val f = File(path)
        if (f.exists() && f.isFile) f.readText() else null
    } catch (e: Exception) {
        println("MusicStorage: Ошибка чтения файла $path: ${e.message}")
        null
    }
}

/**
 * 📁 Сканирует локальную папку с сохранёнными аудиофайлами без обращения в интернет.
 * Распознает M4A, FLAC, MP3, AAC, OPUS, WAV, OGG.
 * Определяет исполнителя, название трека, качество (HQ/LQ) и длительность из структуры папок и заголовков файлов.
 */
actual fun scanDownloadedTrackPaths(basePath: String): List<String> {
    val rootDir = File(basePath)
    if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
    val supportedExtensions = setOf("m4a", "flac", "mp3", "aac", "opus", "wav", "ogg")
    return try {
        rootDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in supportedExtensions }
            .map { it.absolutePath.replace('\\', '/') }
            .toList()
    } catch (_: Throwable) {
        emptyList()
    }
}

private fun parseAudioFileToTrack(
    file: File,
    rootDirNameLower: String,
    yandexIndex: Map<String, String>,
    delimiters: List<String>
): Pair<FullTrackInfo, Long> {
    val fileLen = file.length()
    val meta = io.github.audiz.util.AudioHeaderParser.extractAudioMetadata(file)
    val rawName = file.nameWithoutExtension
    var artist = meta.artist?.takeIf { it.isNotBlank() } ?: ""
    var title = meta.title?.takeIf { it.isNotBlank() } ?: rawName

    if (artist.isBlank() || title == rawName) {
        for (delim in delimiters) {
            if (rawName.contains(delim)) {
                val parts = rawName.split(delim, limit = 2)
                if (artist.isBlank()) artist = parts[0].trim()
                if (title == rawName) title = parts[1].trim()
                break
            }
        }
    }

    if (artist.isBlank()) {
        val parent = file.parentFile?.name?.trim() ?: ""
        val ignoreParents = setOf("hq", "lq", "yamsync", "music", "yandexdownloader", "download", "downloads", rootDirNameLower)
        artist = if (parent.isNotBlank() && parent.lowercase() !in ignoreParents) {
            parent
        } else {
            "Unknown Artist"
        }
    }

    val absPath = file.absolutePath
    val normalizedPath = absPath.replace('\\', '/')
    val isYamSync = normalizedPath.contains("/YamSync/", ignoreCase = true)
    val isHQ = normalizedPath.contains("/HQ/", ignoreCase = true) || normalizedPath.endsWith("/HQ", ignoreCase = true)
    val isLQ = normalizedPath.contains("/LQ/", ignoreCase = true) || normalizedPath.endsWith("/LQ", ignoreCase = true)
    val albumQuality = when {
        isYamSync -> "YamSync (P2P)"
        isHQ -> "Скачано (HQ)"
        isLQ -> "Скачано (LQ)"
        else -> "На диске (${file.extension.uppercase()})"
    }

    val resolvedYandexId = lookupYandexTrackId(yandexIndex, absPath)
    val track = FullTrackInfo(
        id = "local:$absPath",
        realId = absPath,
        title = title,
        available = true,
        durationMs = meta.durationMs,
        artists = listOf(FullArtistInfo(id = 0L, name = artist)),
        albums = listOf(FullAlbumInfo(id = 0L, title = albumQuality)),
        coverUri = "local:$absPath",
        yandexTrackId = resolvedYandexId
    )
    return track to fileLen
}

private fun collectAudioFilesInSubtree(
    dir: File,
    supportedExtensions: Set<String>,
    out: MutableList<File>
) {
    val stack = ArrayDeque<File>()
    stack.addLast(dir)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        val children = current.listFiles() ?: continue
        for (child in children) {
            val name = child.name
            if (name.startsWith(".") || name == "playlists_cache" || name == "playlists") continue
            if (child.isDirectory) {
                stack.addLast(child)
            } else if (child.isFile && child.extension.lowercase() in supportedExtensions) {
                out.add(child)
            }
        }
    }
}

actual fun scanDownloadedTracks(basePath: String): List<FullTrackInfo> {
    val rootDir = File(basePath)
    if (!rootDir.exists() || !rootDir.isDirectory) {
        return emptyList()
    }

    val supportedExtensions = setOf("m4a", "flac", "mp3", "aac", "opus", "wav", "ogg")
    val delimiters = listOf(" — ", " – ", " - ", "_—_", "_-_", "-")
    val rootDirNameLower = rootDir.name.lowercase()
    val foundEntries = mutableListOf<Pair<FullTrackInfo, Long>>()

    try {
        val yandexIndex = if (basePath.isNotBlank()) loadYandexTrackIndex(basePath) else emptyMap()
        val topEntries = rootDir.listFiles() ?: emptyArray()
        val rootAudioFiles = mutableListOf<File>()
        val subDirs = mutableListOf<File>()

        for (entry in topEntries) {
            val name = entry.name
            if (name.startsWith(".") || name == "playlists_cache" || name == "playlists") continue
            if (entry.isDirectory) {
                subDirs.add(entry)
            } else if (entry.isFile && entry.extension.lowercase() in supportedExtensions) {
                rootAudioFiles.add(entry)
            }
        }

        if (subDirs.size >= 8 || rootAudioFiles.size >= 32) {
            val workerCount = 4
            val dirBuckets = Array(workerCount) { mutableListOf<File>() }
            subDirs.forEachIndexed { idx, d -> dirBuckets[idx % workerCount].add(d) }
            val fileBuckets = Array(workerCount) { mutableListOf<File>() }
            rootAudioFiles.forEachIndexed { idx, f -> fileBuckets[idx % workerCount].add(f) }

            val futures = (0 until workerCount).mapNotNull { wIdx ->
                val dirs = dirBuckets[wIdx]
                val files = fileBuckets[wIdx]
                if (dirs.isEmpty() && files.isEmpty()) null
                else folderScanExecutor.submit<List<Pair<FullTrackInfo, Long>>> {
                    val localFiles = ArrayList<File>(files)
                    for (d in dirs) {
                        collectAudioFilesInSubtree(d, supportedExtensions, localFiles)
                    }
                    localFiles.map { f -> parseAudioFileToTrack(f, rootDirNameLower, yandexIndex, delimiters) }
                }
            }
            for (future in futures) {
                foundEntries.addAll(future.get())
            }
        } else {
            val allFiles = ArrayList<File>(rootAudioFiles)
            for (d in subDirs) {
                collectAudioFilesInSubtree(d, supportedExtensions, allFiles)
            }
            for (f in allFiles) {
                foundEntries.add(parseAudioFileToTrack(f, rootDirNameLower, yandexIndex, delimiters))
            }
        }
    } catch (e: Exception) {
        AppLogger.e("MusicStorage", "Ошибка при сканировании $basePath: ${e.message}", e)
    }

    val fileLengths = HashMap<String, Long>(foundEntries.size)
    val foundTracks = ArrayList<FullTrackInfo>(foundEntries.size)
    for ((track, len) in foundEntries) {
        track.realId?.let { fileLengths[it] = len }
        foundTracks.add(track)
    }

    // Дедупликация: если один и тот же трек есть и в HQ, и в LQ — выбираем версию HQ (или с большим размером)
    val deduplicated = foundTracks.groupBy { track ->
        val artistKey = track.artists.firstOrNull()?.name?.trim()?.lowercase() ?: ""
        val titleKey = track.title.trim().lowercase()
        artistKey to titleKey
    }.values.map { group ->
        if (group.size == 1) {
            group.first()
        } else {
            group.maxWithOrNull(
                compareBy<FullTrackInfo> { it.albums.firstOrNull()?.title?.contains("HQ") == true }
                    .thenBy { fileLengths[it.realId ?: ""] ?: 0L }
            ) ?: group.first()
        }
    }

    // Сортировка по исполнителю, затем по названию трека
    val sorted = deduplicated.sortedWith(
        compareBy(
            { it.artists.firstOrNull()?.name?.lowercase() ?: "" },
            { it.title.lowercase() }
        )
    )
    val normPath = normalizeFolderCachePath(basePath)
    val ver = io.github.audiz.player.LocalTrackResolver.globalCacheVersion
    synchronized(folderScanCacheLock) {
        folderScanMemoryCache[normPath] = CachedFolderScanEntry(
            tracks = sorted,
            cacheVersion = ver,
            verifiedInSession = true
        )
    }
    return sorted
}

actual fun loadFolderScanCache(cacheBasePath: String, folderPath: String): List<FullTrackInfo> {
    val normPath = normalizeFolderCachePath(folderPath)
    val currentVer = io.github.audiz.player.LocalTrackResolver.globalCacheVersion
    synchronized(folderScanCacheLock) {
        val mem = folderScanMemoryCache[normPath]
        if (mem != null && mem.cacheVersion == currentVer) {
            return mem.tracks
        }
    }
    return try {
        val cacheDir = getFolderScanCacheDir(cacheBasePath) ?: return emptyList()
        val file = File(cacheDir, folderScanCacheFileName(normPath))
        if (!file.exists() || file.length() == 0L) return emptyList()
        val list = compactCacheJson.decodeFromString(
            ListSerializer(FullTrackInfo.serializer()),
            file.readText()
        )
        if (list.isNotEmpty()) {
            synchronized(folderScanCacheLock) {
                folderScanMemoryCache[normPath] = CachedFolderScanEntry(
                    tracks = list,
                    cacheVersion = currentVer,
                    verifiedInSession = false
                )
            }
        }
        list
    } catch (e: Exception) {
        println("MusicStorage: Ошибка чтения кеша папки '$folderPath': ${e.message}")
        emptyList()
    }
}

actual fun saveFolderScanCache(cacheBasePath: String, folderPath: String, tracks: List<FullTrackInfo>) {
    val normPath = normalizeFolderCachePath(folderPath)
    val currentVer = io.github.audiz.player.LocalTrackResolver.globalCacheVersion
    synchronized(folderScanCacheLock) {
        folderScanMemoryCache[normPath] = CachedFolderScanEntry(
            tracks = tracks,
            cacheVersion = currentVer,
            verifiedInSession = true
        )
    }
    if (tracks.isEmpty()) return
    try {
        val cacheDir = getFolderScanCacheDir(cacheBasePath) ?: return
        val file = File(cacheDir, folderScanCacheFileName(normPath))
        val jsonStr = compactCacheJson.encodeToString(
            ListSerializer(FullTrackInfo.serializer()),
            tracks
        )
        file.writeText(jsonStr)
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения кеша папки '$folderPath': ${e.message}")
    }
}

actual fun isFolderScanRecentlyVerified(folderPath: String): Boolean {
    val normPath = normalizeFolderCachePath(folderPath)
    val currentVer = io.github.audiz.player.LocalTrackResolver.globalCacheVersion
    synchronized(folderScanCacheLock) {
        val mem = folderScanMemoryCache[normPath]
        return mem != null && mem.verifiedInSession && mem.cacheVersion == currentVer
    }
}

/**
 * Быстрое автономное извлечение длительности трека без тяжёлых библиотек и без интернета
 */
private fun extractAudioDuration(file: File): Long {
    return io.github.audiz.util.AudioHeaderParser.extractAudioDuration(file)
}

/** Сохранить список треков плейлиста в локальный кеш на диске: {basePath}/playlists_cache/{cacheKey}.json */
actual fun savePlaylistTracksCache(basePath: String, cacheKey: String, tracks: List<FullTrackInfo>) {
    if (basePath.isBlank() || tracks.isEmpty() || cacheKey.isBlank()) return
    try {
        val cacheDir = getPlaylistCacheDir(basePath)
        val file = File(cacheDir, "${sanitizePlaylistFileName(cacheKey)}.json")
        val jsonStr = playlistJson.encodeToString(
            ListSerializer(FullTrackInfo.serializer()),
            tracks
        )
        file.writeText(jsonStr)
        println("MusicStorage: Кеш плейлиста сохранен (${tracks.size} треков): ${file.absolutePath}")
        cleanExpiredPlaylistCaches(basePath)
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения кеша плейлиста '$cacheKey': ${e.message}")
    }
}

/** Загрузить список треков плейлиста из локального кеша на диске */
actual fun loadPlaylistTracksCache(basePath: String, cacheKey: String): List<FullTrackInfo> {
    if (basePath.isBlank() || cacheKey.isBlank()) return emptyList()
    try {
        val cacheDir = File(basePath, "playlists_cache")
        val file = File(cacheDir, "${sanitizePlaylistFileName(cacheKey)}.json")
        if (!file.exists() || file.length() == 0L) return emptyList()

        // Проверяем срок жизни кеша: кеши старше 7 дней удаляются
        val now = System.currentTimeMillis()
        if ((now - file.lastModified()) > PLAYLIST_CACHE_MAX_AGE_MS) {
            println("MusicStorage: Кеш плейлиста '$cacheKey' устарел (> 7 дней) и удален")
            file.delete()
            return emptyList()
        }

        val jsonStr = file.readText()
        val list = playlistJson.decodeFromString(
            ListSerializer(FullTrackInfo.serializer()),
            jsonStr
        )
        println("MusicStorage: Загружен кеш плейлиста '$cacheKey' (${list.size} треков)")
        return list
    } catch (e: Exception) {
        println("MusicStorage: Ошибка чтения кеша плейлиста '$cacheKey': ${e.message}")
        return emptyList()
    }
}

/** Удалить устаревшие файлы кеша плейлистов старше maxAgeMs (по умолчанию 7 дней) */
actual fun cleanExpiredPlaylistCaches(basePath: String, maxAgeMs: Long): Int {
    if (basePath.isBlank()) return 0
    var count = 0
    try {
        val cacheDir = File(basePath, "playlists_cache")
        if (cacheDir.exists() && cacheDir.isDirectory) {
            val now = System.currentTimeMillis()
            val files = cacheDir.listFiles() ?: return 0
            for (file in files) {
                if (file.isFile && file.name.endsWith(".json") && (now - file.lastModified()) > maxAgeMs) {
                    if (file.delete()) {
                        count++
                    }
                }
            }
            if (count > 0) {
                println("MusicStorage: Удалено $count устаревших файлов кеша плейлистов (> 7 дней)")
            }
        }
    } catch (e: Exception) {
        println("MusicStorage: Ошибка очистки устаревшего кеша плейлистов: ${e.message}")
    }
    return count
}

/** Сохранить список персональных плейлистов в кеш для бокового меню */
actual fun savePersonalPlaylistsCache(basePath: String, items: List<PersonalPlaylistItemData>) {
    if (basePath.isBlank() || items.isEmpty()) return
    try {
        val cacheDir = getPlaylistCacheDir(basePath)
        val file = File(cacheDir, "_personal_playlists.json")
        val jsonStr = playlistJson.encodeToString(
            ListSerializer(PersonalPlaylistItemData.serializer()),
            items
        )
        file.writeText(jsonStr)
        println("MusicStorage: Сохранен кеш персональных плейлистов (${items.size} шт)")
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения кеша персональных плейлистов: ${e.message}")
    }
}

/** Загрузить список персональных плейлистов из кеша */
actual fun loadPersonalPlaylistsCache(basePath: String): List<PersonalPlaylistItemData> {
    if (basePath.isBlank()) return emptyList()
    try {
        val cacheDir = File(basePath, "playlists_cache")
        val file = File(cacheDir, "_personal_playlists.json")
        if (!file.exists() || file.length() == 0L) return emptyList()
        val jsonStr = file.readText()
        val list = playlistJson.decodeFromString(
            ListSerializer(PersonalPlaylistItemData.serializer()),
            jsonStr
        )
        println("MusicStorage: Загружен кеш персональных плейлистов (${list.size} шт)")
        return list
    } catch (e: Exception) {
        println("MusicStorage: Ошибка чтения кеша персональных плейлистов: ${e.message}")
        return emptyList()
    }
}

/** Сохранить список пользовательских плейлистов из Яндекса в кеш */
actual fun saveUserPlaylistsCache(basePath: String, items: List<PlaylistInfo>) {
    if (basePath.isBlank() || items.isEmpty()) return
    try {
        val cacheDir = getPlaylistCacheDir(basePath)
        val file = File(cacheDir, "_user_playlists.json")
        val jsonStr = playlistJson.encodeToString(
            ListSerializer(PlaylistInfo.serializer()),
            items
        )
        file.writeText(jsonStr)
        println("MusicStorage: Сохранен кеш пользовательских плейлистов Яндекса (${items.size} шт)")
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения кеша пользовательских плейлистов: ${e.message}")
    }
}

/** Загрузить список пользовательских плейлистов из Яндекса из кеша */
actual fun loadUserPlaylistsCache(basePath: String): List<PlaylistInfo> {
    if (basePath.isBlank()) return emptyList()
    try {
        val cacheDir = File(basePath, "playlists_cache")
        val file = File(cacheDir, "_user_playlists.json")
        if (!file.exists() || file.length() == 0L) return emptyList()
        val jsonStr = file.readText()
        val list = playlistJson.decodeFromString(
            ListSerializer(PlaylistInfo.serializer()),
            jsonStr
        )
        println("MusicStorage: Загружен кеш пользовательских плейлистов Яндекса (${list.size} шт)")
        return list
    } catch (e: Exception) {
        println("MusicStorage: Ошибка чтения кеша пользовательских плейлистов: ${e.message}")
        return emptyList()
    }
}

/** Сохранить список локальных оффлайн-плейлистов на диск */
actual fun saveLocalPlaylists(basePath: String, playlists: List<LocalPlaylist>) {
    if (basePath.isBlank()) return
    try {
        val dir = File(basePath, "playlists")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "local_playlists.json")
        val jsonStr = playlistJson.encodeToString(
            ListSerializer(LocalPlaylist.serializer()),
            playlists
        )
        file.writeText(jsonStr)
        println("MusicStorage: Сохранено ${playlists.size} локальных плейлистов в ${file.absolutePath}")
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения локальных плейлистов: ${e.message}")
    }
}

/** Загрузить список локальных оффлайн-плейлистов из {basePath}/playlists/local_playlists.json */
actual fun loadLocalPlaylists(basePath: String): List<LocalPlaylist> {
    if (basePath.isBlank()) return emptyList()
    try {
        val dir = File(basePath, "playlists")
        val file = File(dir, "local_playlists.json")
        if (!file.exists() || file.length() == 0L) return emptyList()
        val jsonStr = file.readText()
        val list = playlistJson.decodeFromString(
            ListSerializer(LocalPlaylist.serializer()),
            jsonStr
        )
        var anyMigrated = false
        val migratedList = list.map { playlist ->
            var changed = false
            // 1. Однократное разрешение путей с сохранением только реально существующих новых путей
            val updatedTracks = playlist.trackPaths.map { originalPath ->
                val resolved = resolveLocalPath(originalPath)
                if (resolved != originalPath && File(resolved).exists()) {
                    changed = true
                    resolved
                } else {
                    originalPath
                }
            }
            // 2. Строгая дедупликация по нормализованному имени файла / пути
            val seenNames = mutableSetOf<String>()
            val distinctTracks = mutableListOf<String>()
            for (p in updatedTracks) {
                val normName = p.substringAfterLast('/').substringAfterLast('\\').trim().lowercase()
                if (normName.isNotBlank() && seenNames.add(normName)) {
                    distinctTracks.add(p)
                } else if (normName.isBlank() && !distinctTracks.contains(p)) {
                    distinctTracks.add(p)
                }
            }
            if (distinctTracks.size != playlist.trackPaths.size) {
                changed = true
            }
            if (changed) {
                anyMigrated = true
                playlist.copy(trackPaths = distinctTracks)
            } else {
                playlist
            }
        }
        if (anyMigrated) {
            saveLocalPlaylists(basePath, migratedList)
            println("MusicStorage: Локальные плейлисты успешно обновлены с новыми путями и дедупликацией")
        }
        println("MusicStorage: Загружено ${migratedList.size} локальных плейлистов")
        return migratedList
    } catch (e: Exception) {
        println("MusicStorage: Ошибка чтения локальных плейлистов: ${e.message}")
        return emptyList()
    }
}

/** Экспортировать локальный плейлист в формат M3U8 */
actual fun exportPlaylistToM3u8(basePath: String, playlist: LocalPlaylist, tracks: List<FullTrackInfo>): String {
    if (basePath.isBlank()) return ""
    try {
        val dir = File(basePath, "playlists")
        if (!dir.exists()) dir.mkdirs()
        val safeName = sanitizePlaylistFileName(playlist.title.ifBlank { "Playlist" })
        val file = File(dir, "$safeName.m3u8")
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        sb.append("#PLAYLIST:${playlist.title}\n\n")
        for (track in tracks) {
            val durationSec = (track.durationMs / 1000L).coerceAtLeast(0L)
            val artist = track.artists.firstOrNull()?.name ?: "Unknown Artist"
            sb.append("#EXTINF:$durationSec,$artist - ${track.title}\n")
            val path = track.realId?.ifBlank { track.id.removePrefix("local:") } ?: track.id.removePrefix("local:")
            sb.append("$path\n")
        }
        file.writeText(sb.toString())
        println("MusicStorage: Экспортирован плейлист M3U8: ${file.absolutePath}")
        return file.absolutePath
    } catch (e: Exception) {
        println("MusicStorage: Ошибка экспорта M3U8: ${e.message}")
        return ""
    }
}

/** Преобразовать список локальных путей к файлам в список объектов FullTrackInfo с проверкой наличия на диске */
actual fun getTracksFromLocalPaths(paths: List<String>): List<FullTrackInfo> {
    val results = mutableListOf<FullTrackInfo>()
    val delimiters = listOf(" — ", " – ", " - ", "_—_", "_-_", "-")
    var cachedNameIndex: Map<String, File>? = null
    val baseMusicForIndex = loadMusicStoragePath()?.takeIf { runCatching { File(it).exists() }.getOrDefault(false) } ?: getDefaultMusicDir()
    val yandexIndex = if (baseMusicForIndex.isNotBlank()) loadYandexTrackIndex(baseMusicForIndex) else emptyMap()

    for (p in paths) {
        val resolved = resolveLocalPath(p)
        var file = File(resolved)
        if (!file.exists() || !file.isFile) {
            val fileName = p.substringAfterLast('/').substringAfterLast('\\')
            if (fileName.isNotBlank()) {
                val fallbackResolved = resolveLocalPath(fileName)
                val fallbackFile = File(fallbackResolved)
                if (fallbackFile.exists() && fallbackFile.isFile) {
                    file = fallbackFile
                } else {
                    if (cachedNameIndex == null) {
                        val baseMusic = loadMusicStoragePath()?.takeIf { File(it).exists() } ?: getDefaultMusicDir()
                        val scanned = scanDownloadedTracks(baseMusic)
                        val index = mutableMapOf<String, File>()
                        for (item in scanned) {
                            val real = item.realId ?: item.id.removePrefix("local:")
                            val name = real.substringAfterLast('/').substringAfterLast('\\').lowercase()
                            val path = item.realId?.ifBlank { item.id.removePrefix("local:") } ?: item.id.removePrefix("local:")
                            val mf = File(path)
                            if (mf.exists() && mf.isFile) {
                                if (!index.containsKey(name)) {
                                    index[name] = mf
                                }
                            }
                        }
                        cachedNameIndex = index
                    }
                    val matchedFile = cachedNameIndex[fileName.lowercase()]
                    if (matchedFile != null) {
                        file = matchedFile
                    }
                }
            }
        }

        if (!file.exists() || !file.isFile) {
            println("MusicStorage: ⚠️ Трек плейлиста не найден на диске: '$p'")
            appendLogToFile("MusicStorage: ⚠️ Трек плейлиста не найден на диске: '$p'")
            continue
        }
        val meta = io.github.audiz.util.AudioHeaderParser.extractAudioMetadata(file)
        val rawName = file.nameWithoutExtension
        var artist = meta.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
        var title = meta.title?.takeIf { it.isNotBlank() } ?: rawName
        if (meta.title.isNullOrBlank() || meta.artist.isNullOrBlank()) {
            for (delim in delimiters) {
                if (rawName.contains(delim)) {
                    val parts = rawName.split(delim, limit = 2)
                    if (meta.artist.isNullOrBlank()) artist = parts[0].trim()
                    if (meta.title.isNullOrBlank()) title = parts[1].trim()
                    break
                }
            }
        }
        val durationMs = if (meta.durationMs > 0L) meta.durationMs else extractAudioDuration(file)
        val normalizedPath = file.absolutePath.replace('\\', '/')
        val isHQ = normalizedPath.contains("/HQ/", ignoreCase = true) || normalizedPath.endsWith("/HQ", ignoreCase = true)
        val albumQuality = if (isHQ) "Локальный (HQ)" else meta.album?.takeIf { it.isNotBlank() } ?: "Локальный"
        val resolvedYandexId = lookupYandexTrackId(yandexIndex, file.absolutePath)
        results.add(
            FullTrackInfo(
                id = "local:${file.absolutePath}",
                realId = file.absolutePath,
                title = title,
                available = true,
                durationMs = durationMs,
                artists = listOf(FullArtistInfo(id = 0L, name = artist)),
                albums = listOf(FullAlbumInfo(id = 0L, title = albumQuality, year = null)),
                coverUri = "local:${file.absolutePath}",
                yandexTrackId = resolvedYandexId
            )
        )
    }
    return results
}


/** Удалить аудиофайл трека с диска (и пустую папку артиста, если файлов больше нет) */
actual fun deleteTrackFile(
    basePath: String,
    artist: String,
    trackTitle: String,
    localFilePath: String?,
    exactPath: Boolean
): Boolean {
    try {
        // 1. Если передан прямой локальный путь
        val rawLocal = localFilePath?.trim()
            ?.removePrefix("local:")
            ?.removePrefix("file://")
            ?.removePrefix("file:")
            ?.removeSurrounding("\"")
            ?.removeSurrounding("'")

        val cleanLocal = if (rawLocal != null && rawLocal.startsWith("~/")) {
            System.getProperty("user.home") + rawLocal.substring(1)
        } else if (rawLocal == "~") {
            System.getProperty("user.home")
        } else {
            rawLocal
        }

        if (!cleanLocal.isNullOrBlank()) {
            val resolved = if (exactPath) cleanLocal else resolveLocalPath(cleanLocal)
            val file = File(resolved)
            if (file.exists() && file.isFile) {
                val parent = file.parentFile
                val deleted = try {
                    java.nio.file.Files.deleteIfExists(file.toPath())
                } catch (e: Exception) {
                    file.delete()
                }
                if (deleted) {
                    println("MusicStorage: Удален локальный файл: ${file.absolutePath}")
                    if (basePath.isNotBlank()) {
                        cleanUpEmptyDir(parent, basePath)
                        unregisterYandexTrackFile(basePath, file.absolutePath)
                    }
                    io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
                    return true
                }
            }

            if (exactPath) return false
            if (basePath.isNotBlank()) {
                val relFile = File(basePath, cleanLocal)
                if (relFile.exists() && relFile.isFile) {
                    val parent = relFile.parentFile
                    val deleted = try {
                        java.nio.file.Files.deleteIfExists(relFile.toPath())
                    } catch (e: Exception) {
                        relFile.delete()
                    }
                    if (deleted) {
                        println("MusicStorage: Удален относительный файл: ${relFile.absolutePath}")
                        cleanUpEmptyDir(parent, basePath)
                        unregisterYandexTrackFile(basePath, relFile.absolutePath)
                        io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
                        return true
                    }
                }
            }
        }

        if (exactPath || basePath.isBlank()) return false

        val cleanArtist = artist.trim()
        val cleanTitle = trackTitle.trim()
        val sanitizedArtist = sanitizeDirName(cleanArtist.ifBlank { "Unknown Artist" })
        val knownExtensions = listOf("flac", "m4a", "aac", "mp3", "opus", "wav", "ogg")
        val candidateFolders = listOf(File(basePath, "HQ"), File(basePath, "LQ"), File(basePath))

        var wasDeleted = false
        for (folder in candidateFolders) {
            if (!folder.exists()) continue
            val artistDirs = listOfNotNull(
                File(folder, sanitizedArtist),
                if (cleanArtist.isNotBlank()) File(folder, sanitizeKeepSpaces(cleanArtist)) else null,
                if (cleanArtist.isNotBlank()) File(folder, cleanArtist) else null
            ).distinct()

            for (artistDir in artistDirs) {
                if (artistDir.exists() && artistDir.isDirectory) {
                    for (ext in knownExtensions) {
                        val candidateNames = mutableListOf<String>()
                        if (cleanArtist.isNotEmpty()) {
                            candidateNames.add(sanitizeDirName("$cleanArtist — $cleanTitle.$ext"))
                            candidateNames.add(sanitizeDirName("$cleanArtist - $cleanTitle.$ext"))
                            candidateNames.add(sanitizeKeepSpaces("$cleanArtist — $cleanTitle.$ext"))
                            candidateNames.add(sanitizeKeepSpaces("$cleanArtist - $cleanTitle.$ext"))
                            candidateNames.add("$cleanArtist — $cleanTitle.$ext")
                            candidateNames.add("$cleanArtist - $cleanTitle.$ext")
                        }
                        candidateNames.add(sanitizeDirName("$cleanTitle.$ext"))
                        candidateNames.add(sanitizeKeepSpaces("$cleanTitle.$ext"))
                        candidateNames.add("$cleanTitle.$ext")

                        for (name in candidateNames.distinct()) {
                            val fInArtist = File(artistDir, name)
                            if (fInArtist.exists() && fInArtist.isFile) {
                                val deleted = try {
                                    java.nio.file.Files.deleteIfExists(fInArtist.toPath())
                                } catch (e: Exception) {
                                    fInArtist.delete()
                                }
                                if (deleted) {
                                    println("MusicStorage: Удален файл: ${fInArtist.absolutePath}")
                                    wasDeleted = true
                                    unregisterYandexTrackFile(basePath, fInArtist.absolutePath)
                                    cleanUpEmptyDir(artistDir, basePath)
                                }
                            }
                        }
                    }

                    // Дополнительный поиск в папке артиста по частичному имени, если точное совпадение не сработало
                    if (!wasDeleted && cleanTitle.isNotBlank()) {
                        val files = artistDir.listFiles()
                        if (files != null) {
                            for (f in files) {
                                if (!f.isFile) continue
                                val ext = f.extension.lowercase()
                                if (ext !in knownExtensions) continue
                                val nameWithoutExt = f.nameWithoutExtension
                                val matches = nameWithoutExt.equals(cleanTitle, ignoreCase = true) ||
                                    (cleanArtist.isNotBlank() && (
                                        nameWithoutExt.equals("$cleanArtist — $cleanTitle", ignoreCase = true) ||
                                        nameWithoutExt.equals("$cleanArtist - $cleanTitle", ignoreCase = true)
                                    ))
                                if (matches) {
                                    val deleted = try {
                                        java.nio.file.Files.deleteIfExists(f.toPath())
                                    } catch (e: Exception) {
                                        f.delete()
                                    }
                                    if (deleted) {
                                        println("MusicStorage: Удален файл по сопоставлению: ${f.absolutePath}")
                                        wasDeleted = true
                                        unregisterYandexTrackFile(basePath, f.absolutePath)
                                        cleanUpEmptyDir(artistDir, basePath)
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Проверяем также файлы напрямую в папке quality/base
            for (ext in knownExtensions) {
                val candidateNames = mutableListOf<String>()
                if (cleanArtist.isNotEmpty()) {
                    candidateNames.add(sanitizeDirName("$cleanArtist — $cleanTitle.$ext"))
                    candidateNames.add(sanitizeDirName("$cleanArtist - $cleanTitle.$ext"))
                    candidateNames.add(sanitizeKeepSpaces("$cleanArtist — $cleanTitle.$ext"))
                    candidateNames.add(sanitizeKeepSpaces("$cleanArtist - $cleanTitle.$ext"))
                    candidateNames.add("$cleanArtist — $cleanTitle.$ext")
                    candidateNames.add("$cleanArtist - $cleanTitle.$ext")
                }
                candidateNames.add(sanitizeDirName("$cleanTitle.$ext"))
                candidateNames.add(sanitizeKeepSpaces("$cleanTitle.$ext"))
                candidateNames.add("$cleanTitle.$ext")

                for (name in candidateNames.distinct()) {
                    val fDirect = File(folder, name)
                    if (fDirect.exists() && fDirect.isFile) {
                        val deleted = try {
                            java.nio.file.Files.deleteIfExists(fDirect.toPath())
                        } catch (e: Exception) {
                            fDirect.delete()
                        }
                        if (deleted) {
                            println("MusicStorage: Удален файл: ${fDirect.absolutePath}")
                            unregisterYandexTrackFile(basePath, fDirect.absolutePath)
                            wasDeleted = true
                        }
                    }
                }
            }
        }
        if (wasDeleted) {
            io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
        }
        return wasDeleted
    } catch (e: Exception) {
        println("MusicStorage: Ошибка при удалении трека '$artist - $trackTitle': ${e.message}")
        return false
    }
}

/** Очистить весь кеш плейлистов: удаляет все файлы из {basePath}/playlists_cache/ */
actual fun clearPlaylistsCache(basePath: String): Int {
    if (basePath.isBlank()) return 0
    var count = 0
    try {
        val cacheDir = File(basePath, "playlists_cache")
        if (cacheDir.exists() && cacheDir.isDirectory) {
            val files = cacheDir.listFiles()
            if (files != null) {
                for (file in files) {
                    if (file.isFile && file.delete()) {
                        count++
                    }
                }
            }
            println("MusicStorage: Очищен кеш плейлистов ($count файлов удалено)")
        }
    } catch (e: Exception) {
        println("MusicStorage: Ошибка при очистке кеша плейлистов: ${e.message}")
    }
    return count
}

/** Удалить все скачанные треки из папок HQ, LQ и корневой директории */
internal expect suspend fun requestAudioDeletion(paths: List<String>)

actual fun clearAllDownloadedMusic(basePath: String): Int =
    deleteDownloads(basePath) {}.deleted

internal actual suspend fun clearDownloadsWithConfirmation(basePath: String): MusicDeletionResult =
    deleteDownloads(basePath) { requestAudioDeletion(it) }

internal inline fun deleteDownloads(
    basePath: String,
    delete: (File) -> Boolean = File::delete,
    confirm: (List<String>) -> Unit
): MusicDeletionResult {
    if (basePath.isBlank()) return MusicDeletionResult(0, 0)
    val paths = scanDownloadedTrackPaths(basePath)
    val failed = paths.filter { !delete(File(it)) && File(it).exists() }
    if (failed.isNotEmpty()) confirm(failed)
    val remaining = failed.filter { File(it).exists() }
    runCatching { updateIndexAfterDeletion(basePath, remaining.isEmpty()) }
        .onFailure { println("MusicStorage: Could not update download index: ${it.message}") }
    File(basePath).walkBottomUp().filter { it.isDirectory && it != File(basePath) &&
        it.name != "playlists_cache" && it.name != "playlists"
    }.forEach { if (it.listFiles()?.isEmpty() == true) it.delete() }
    io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
    return MusicDeletionResult(paths.size - remaining.size, remaining.size)
}

internal fun updateIndexAfterDeletion(basePath: String, allDeleted: Boolean) {
    synchronized(yandexIndexLock) {
        val indexFile = File(getPlaylistCacheDir(basePath), "_yandex_track_index.json")
        if (allDeleted) {
            indexFile.delete()
        } else if (indexFile.exists()) {
            val retained = loadYandexTrackIndex(basePath).filterKeys { File(it).exists() }
            indexFile.writeText(playlistJson.encodeToString(
                MapSerializer(String.serializer(), String.serializer()), retained
            ))
        }
        yandexIndexCache.remove(normalizeIndexBase(basePath))
    }
}

actual fun getLogFilePath(): String {
    val dir = getDefaultMusicDir()
    val file = if (dir.isNotBlank()) File(dir, "yamusic.log") else File("yamusic.log")
    return file.absolutePath
}

private val isJvmUnitTestProcess: Boolean by lazy {
    val isAndroid = System.getProperty("java.vendor")?.contains("Android", ignoreCase = true) == true ||
        System.getProperty("java.vm.name")?.contains("Dalvik", ignoreCase = true) == true
    if (isAndroid) {
        false
    } else {
        System.getProperty("org.gradle.test.worker") != null ||
            runCatching { Class.forName("org.junit.Test") != null }.getOrDefault(false)
    }
}

actual fun appendLogToFile(line: String) {
    try {
        val file = File(getLogFilePath())
        if (isJvmUnitTestProcess) {
            val tmpDir = System.getProperty("java.io.tmpdir")
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it).canonicalPath }
            if (tmpDir == null || !file.canonicalPath.startsWith(tmpDir, ignoreCase = true)) {
                return
            }
        }
        file.parentFile?.mkdirs()
        file.appendText("$line\n")
    } catch (_: Throwable) {}
}

/** Получить листинг содержимого директории (подпапки и аудиофайлы) для встроенного проводника */
actual fun listFolderContents(folderPath: String, rootPath: String?): FolderListing {
    val dir = File(folderPath)
    if (!dir.exists() || !dir.isDirectory) {
        return FolderListing(folderPath, null, rootPath, emptyList(), emptyList())
    }

    val supportedExtensions = setOf("mp3", "flac", "m4a", "aac", "opus", "wav", "ogg")
    val subDirs = mutableListOf<File>()
    val audioFilePaths = mutableListOf<String>()

    val files = dir.listFiles() ?: emptyArray()
    for (f in files) {
        if (f.name.startsWith(".")) continue
        if (f.isDirectory) {
            subDirs.add(f)
        } else if (f.isFile && f.extension.lowercase() in supportedExtensions) {
            audioFilePaths.add(f.absolutePath)
        }
    }

    fun countAudioInDir(sub: File): FolderItem {
        val audioCount = try {
            sub.walkTopDown().maxDepth(10).count { it.isFile && it.extension.lowercase() in supportedExtensions }
        } catch (_: Exception) { 0 }
        return FolderItem(
            name = sub.name,
            path = sub.absolutePath,
            isDirectory = true,
            trackCount = audioCount
        )
    }

    val subfolders = if (subDirs.size > 8) {
        val workerCount = 4
        val buckets = Array(workerCount) { mutableListOf<File>() }
        subDirs.forEachIndexed { idx, d -> buckets[idx % workerCount].add(d) }
        val futures = buckets.filter { it.isNotEmpty() }.map { bucket ->
            folderScanExecutor.submit<List<FolderItem>> {
                bucket.map { countAudioInDir(it) }
            }
        }
        val merged = ArrayList<FolderItem>(subDirs.size)
        for (future in futures) {
            merged.addAll(future.get())
        }
        merged
    } else {
        subDirs.mapTo(ArrayList(subDirs.size)) { countAudioInDir(it) }
    }

    subfolders.sortBy { it.name.lowercase() }
    val tracks = getTracksFromLocalPaths(audioFilePaths).sortedBy { it.title.lowercase() }

    val parent = if (rootPath != null && dir.absolutePath.equals(rootPath, ignoreCase = true)) {
        null
    } else {
        dir.parentFile?.absolutePath
    }

    return FolderListing(
        currentPath = dir.absolutePath,
        parentPath = parent,
        rootPath = rootPath ?: dir.absolutePath,
        subfolders = subfolders,
        tracks = tracks
    )
}

/**
 * Загрузить байты обложки локального аудиофайла (встроенный тег APIC/PICTURE/covr или файл обложки в папке)
 */
actual fun loadLocalCoverBytes(pathOrUri: String): ByteArray? {
    val cleanPath = pathOrUri
        .removePrefix("local:")
        .removePrefix("file://")
        .removePrefix("file:")
    val file = File(cleanPath)
    if (!file.exists()) return null

    val ext = file.extension.lowercase()
    val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif")
    if (ext in imageExtensions) {
        return try {
            file.readBytes()
        } catch (_: Exception) {
            null
        }
    }

    return io.github.audiz.util.AudioHeaderParser.extractCoverArtBytes(file)
}

/**
 * Получить локальный URL/URI к обложке трека (для MPRIS/системных уведомлений)
 */
actual fun getLocalCoverArtUrl(pathOrUri: String): String? {
    val cleanPath = pathOrUri
        .removePrefix("local:")
        .removePrefix("file://")
        .removePrefix("file:")
    val file = File(cleanPath)
    if (!file.exists()) return null

    val ext = file.extension.lowercase()
    val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif")
    if (ext in imageExtensions) {
        return "file://${file.absolutePath}"
    }

    // 1. Проверяем наличие файла обложки в папке альбома
    val folderCover = io.github.audiz.util.AudioHeaderParser.findFolderCoverFile(file)
    if (folderCover != null && folderCover.exists() && folderCover.length() > 0L) {
        return "file://${folderCover.absolutePath}"
    }

    // 2. Если в папке файла нет, извлекаем встроенную обложку и кэшируем на диск
    val bytes = io.github.audiz.util.AudioHeaderParser.extractCoverArtBytes(file) ?: return null
    return try {
        val baseDir = getDefaultMusicDir().ifBlank { System.getProperty("java.io.tmpdir") ?: "." }
        val cacheDir = File(baseDir, ".covers_cache").canonicalFile
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val hash = (file.absolutePath + file.length() + file.lastModified()).hashCode().toUInt().toString(16)
        val cachedFile = File(cacheDir, "cover_$hash.jpg").canonicalFile
        val basePath = cacheDir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
        if (!cachedFile.canonicalPath.startsWith(basePath)) {
            return null
        }
        if (!cachedFile.exists() || cachedFile.length() == 0L) {
            cachedFile.writeBytes(bytes)
        }
        "file://${cachedFile.absolutePath}"
    } catch (_: Exception) {
        null
    }
}

actual fun registerYandexTrackFile(basePath: String, filePath: String, yandexTrackId: String) {
    if (basePath.isBlank() || filePath.isBlank() || yandexTrackId.isBlank()) return
    val cleanId = yandexTrackId.trim().removePrefix("local:").substringBefore(":")
    if (cleanId.isBlank()) return
    val normPath = normalizeIndexPath(filePath)
    val normBase = normalizeIndexBase(basePath)
    synchronized(yandexIndexLock) {
        try {
            val cacheDir = getPlaylistCacheDir(basePath)
            val file = File(cacheDir, "_yandex_track_index.json")
            val current = loadYandexTrackIndex(basePath).toMutableMap()
            current[normPath] = cleanId
            val jsonStr = playlistJson.encodeToString(
                MapSerializer(String.serializer(), String.serializer()),
                current
            )
            file.writeText(jsonStr)
            yandexIndexCache[normBase] = CachedYandexIndex(file.lastModified(), file.length(), System.nanoTime(), current)
        } catch (e: Exception) {
            println("MusicStorage: Ошибка сохранения индекса Yandex треков: ${e.message}")
        }
    }
}

actual fun unregisterYandexTrackFile(basePath: String, filePath: String) {
    if (basePath.isBlank() || filePath.isBlank()) return
    val normPath = normalizeIndexPath(filePath)
    val normBase = normalizeIndexBase(basePath)
    val targetName = normPath.substringAfterLast('/').lowercase()
    synchronized(yandexIndexLock) {
        try {
            val cacheDir = File(basePath, "playlists_cache")
            val file = File(cacheDir, "_yandex_track_index.json")
            if (!file.exists()) {
                yandexIndexCache.remove(normBase)
                return
            }
            val current = loadYandexTrackIndex(basePath).toMutableMap()
            var changed = current.remove(normPath) != null
            if (!changed && targetName.isNotBlank()) {
                val keysToRemove = current.keys.filter { it.substringAfterLast('/').lowercase() == targetName }
                for (k in keysToRemove) {
                    current.remove(k)
                    changed = true
                }
            }
            if (changed) {
                val jsonStr = playlistJson.encodeToString(
                    MapSerializer(String.serializer(), String.serializer()),
                    current
                )
                file.writeText(jsonStr)
                yandexIndexCache[normBase] = CachedYandexIndex(file.lastModified(), file.length(), System.nanoTime(), current)
            }
        } catch (e: Exception) {
            println("MusicStorage: Ошибка обновления индекса Yandex треков: ${e.message}")
        }
    }
}

actual fun loadYandexTrackIndex(basePath: String): Map<String, String> {
    if (basePath.isBlank()) return emptyMap()
    val normBase = normalizeIndexBase(basePath)
    return synchronized(yandexIndexLock) {
        try {
            val nowNanos = System.nanoTime()
            val cached = yandexIndexCache[normBase]
            if (cached != null && (nowNanos - cached.checkedAtNanos) < YANDEX_INDEX_STAT_TTL_NANOS) {
                return@synchronized cached.map
            }
            val file = File(File(basePath, "playlists_cache"), "_yandex_track_index.json")
            val exists = file.exists()
            val mod = if (exists) file.lastModified() else -1L
            val len = if (exists) file.length() else -1L
            if (cached != null && cached.lastModified == mod && cached.length == len) {
                yandexIndexCache[normBase] = cached.copy(checkedAtNanos = nowNanos)
                return@synchronized cached.map
            }
            if (!exists || len == 0L) {
                yandexIndexCache[normBase] = CachedYandexIndex(mod, len, nowNanos, emptyMap())
                return@synchronized emptyMap()
            }
            val map = playlistJson.decodeFromString(
                MapSerializer(String.serializer(), String.serializer()),
                file.readText()
            ).mapKeys { (k, _) -> normalizeIndexPath(k) }
            yandexIndexCache[normBase] = CachedYandexIndex(file.lastModified(), file.length(), nowNanos, map)
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

actual fun saveLocalLikedPaths(basePath: String, paths: List<String>) {
    if (basePath.isBlank()) return
    try {
        val dir = File(basePath, "playlists")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "local_likes.json")
        val normalized = paths.map { normalizeIndexPath(it) }.filter { it.isNotBlank() }.distinct()
        file.writeText(playlistJson.encodeToString(ListSerializer(String.serializer()), normalized))
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения local_likes.json: ${e.message}")
    }
}

actual fun loadLocalLikedPaths(basePath: String): List<String> {
    if (basePath.isBlank()) return emptyList()
    return try {
        val file = File(File(basePath, "playlists"), "local_likes.json")
        if (!file.exists() || file.length() == 0L) return emptyList()
        playlistJson.decodeFromString(ListSerializer(String.serializer()), file.readText())
            .map { normalizeIndexPath(it) }
            .filter { it.isNotBlank() }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }
}

actual fun saveDislikedTrackIdsCache(basePath: String, ids: List<String>) {
    if (basePath.isBlank()) return
    try {
        val cacheDir = getPlaylistCacheDir(basePath)
        val file = File(cacheDir, "_dislikes_cache.json")
        val clean = ids.map { it.trim().removePrefix("local:").substringBefore(":") }
            .filter { it.isNotBlank() }
            .distinct()
        file.writeText(playlistJson.encodeToString(ListSerializer(String.serializer()), clean))
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения кеша дизлайков: ${e.message}")
    }
}

actual fun loadDislikedTrackIdsCache(basePath: String): List<String> {
    if (basePath.isBlank()) return emptyList()
    return try {
        val file = File(File(basePath, "playlists_cache"), "_dislikes_cache.json")
        if (!file.exists() || file.length() == 0L) return emptyList()
        playlistJson.decodeFromString(ListSerializer(String.serializer()), file.readText())
            .map { it.trim().removePrefix("local:").substringBefore(":") }
            .filter { it.isNotBlank() }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }
}

private fun resolveFckCensorCacheDir(basePath: String): File? {
    val root = getAppPrivateCacheDir()?.takeIf { it.isNotBlank() }
        ?: basePath.takeIf { it.isNotBlank() }
        ?: return null
    val dir = File(root, "fckcensor_cache")
    if (!dir.exists()) {
        dir.mkdirs()
    }
    return dir
}

actual fun saveFckCensorCache(basePath: String, rawJson: String, sourceUrl: String) {
    if (rawJson.isBlank()) return
    try {
        val dir = resolveFckCensorCacheDir(basePath) ?: return
        val target = File(dir, "list_v2.json")
        val tmp = File(dir, "list_v2.json.tmp")
        tmp.writeText(rawJson, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(rawJson, Charsets.UTF_8)
            tmp.delete()
        }
        val sourceFile = File(dir, "list_v2.source")
        sourceFile.writeText(sourceUrl.trim(), Charsets.UTF_8)
        target.setLastModified(System.currentTimeMillis())
    } catch (e: Exception) {
        println("MusicStorage: Ошибка сохранения кэша FckCensor: ${e.message}")
    }
}

actual fun loadFckCensorCache(basePath: String, maxAgeMs: Long, expectedSourceUrl: String): FckCensorCachedPayload? {
    return try {
        val dir = resolveFckCensorCacheDir(basePath) ?: return null
        val file = File(dir, "list_v2.json")
        if (!file.exists() || file.length() == 0L) return null
        val rawJson = file.readText(Charsets.UTF_8)
        if (rawJson.isBlank()) return null
        val updatedAtMs = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        val ageMs = (System.currentTimeMillis() - updatedAtMs).coerceAtLeast(0L)
        val sourceFile = File(dir, "list_v2.source")
        val savedSource = if (sourceFile.exists()) sourceFile.readText(Charsets.UTF_8).trim() else ""
        val sourceMismatch = expectedSourceUrl.isNotBlank() && savedSource != expectedSourceUrl.trim()
        val isExpired = sourceMismatch || (maxAgeMs > 0L && ageMs > maxAgeMs)
        FckCensorCachedPayload(
            rawJson = rawJson,
            updatedAtMs = updatedAtMs,
            isExpired = isExpired
        )
    } catch (_: Exception) {
        null
    }
}

actual fun clearFckCensorCache(basePath: String): Boolean {
    return try {
        val dir = resolveFckCensorCacheDir(basePath) ?: return false
        val file = File(dir, "list_v2.json")
        val sourceFile = File(dir, "list_v2.source")
        val deletedJson = !file.exists() || file.delete()
        val deletedSource = !sourceFile.exists() || sourceFile.delete()
        deletedJson && deletedSource
    } catch (_: Exception) {
        false
    }
}




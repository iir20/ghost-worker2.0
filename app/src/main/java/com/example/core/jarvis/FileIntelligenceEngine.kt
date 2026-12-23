package com.example.core.jarvis

import com.example.core.common.Formatters
import com.example.data.local.database.IndexedFileEntity
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FileCategory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SmartRenameSuggestion(
    val fileId: Long,
    val documentUri: String,
    val originalName: String,
    val suggestedName: String,
    val reason: String,
)

/**
 * Unique on-device file-intelligence engine (Addendum 9):
 * - Storage X-ray (biggest files, extensions, old untouched files, APKs, WhatsApp/Screenshot clutter)
 * - Smart Rename preview (cleans messy SnapTube/YouTube/download filenames)
 * - Music playlist grouping by language folder
 * - Pure-Kotlin Zip / Unzip helper for sandbox or approved folders
 */
object FileIntelligenceEngine {

    private val messyPatterns = listOf(
        Regex("\\s*\\[[^\\]]*(?:kbps|mp3|hd|hq|official|audio|video|snaptube|y2mate|yt)[^\\]]*\\]", RegexOption.IGNORE_CASE),
        Regex("\\s*\\([^\\)]*(?:official\\s*(?:video|audio|music|lyric)|lyrics?|hd|4k|128k|320k|mv|full\\s*song)[^\\)]*\\)", RegexOption.IGNORE_CASE),
        Regex("^(?:y2mate\\.com\\s*-\\s*|snaptube[_\\s-]+|yt1s\\.com\\s*-\\s*)", RegexOption.IGNORE_CASE),
        Regex("_[A-Za-z0-9]{11}$"),
    )

    fun buildStorageXray(
        files: List<IndexedFileEntity>,
        duplicates: List<DuplicateGroup>,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        if (files.isEmpty()) {
            return "Storage X-ray: 0 indexed files yet. Authorize and scan folders in FILES first."
        }
        val totalBytes = files.sumOf { it.sizeBytes }
        val largest = files.sortedByDescending { it.sizeBytes }.take(5)
        val extStats = files.groupBy { it.extension.lowercase(Locale.US).ifBlank { "(none)" } }
            .mapValues { (_, list) -> list.size to list.sumOf { it.sizeBytes } }
            .entries.sortedByDescending { it.value.second }.take(6)
        val ninetyDaysMs = 90L * 24L * 60L * 60L * 1000L
        val oldFiles = files.filter { (nowMs - it.lastModified) > ninetyDaysMs }
        val oldBytes = oldFiles.sumOf { it.sizeBytes }
        val apks = files.filter { it.extension.equals("apk", ignoreCase = true) }
        val screenshots = files.filter { it.name.contains("screenshot", ignoreCase = true) || it.relativePath.contains("screenshot", ignoreCase = true) }
        val whatsapp = files.filter { it.relativePath.contains("whatsapp", ignoreCase = true) }
        val dupeWasted = duplicates.sumOf { it.totalWastedBytes }

        return buildString {
            appendLine("STORAGE X-RAY (${files.size} files · ${Formatters.bytes(totalBytes)} indexed)")
            appendLine("• Duplicate reclaimable: ${Formatters.bytes(dupeWasted)} (${duplicates.size} cluster(s))")
            appendLine("• Untouched >90 days: ${oldFiles.size} file(s) (${Formatters.bytes(oldBytes)})")
            appendLine("• APK installers: ${apks.size} (${Formatters.bytes(apks.sumOf { it.sizeBytes })})")
            appendLine("• Screenshots clutter: ${screenshots.size} (${Formatters.bytes(screenshots.sumOf { it.sizeBytes })})")
            appendLine("• WhatsApp media: ${whatsapp.size} (${Formatters.bytes(whatsapp.sumOf { it.sizeBytes })})")
            appendLine("\nTop Extensions:")
            extStats.forEach { (ext, pair) -> appendLine("  .$ext → ${pair.first} file(s) · ${Formatters.bytes(pair.second)}") }
            appendLine("\nBiggest Files:")
            largest.forEach { f -> appendLine("  • ${f.name.take(36)} (${Formatters.bytes(f.sizeBytes)})") }
        }.trim()
    }

    fun cleanFilename(originalName: String): String {
        val dotIdx = originalName.lastIndexOf('.')
        val base = if (dotIdx > 0) originalName.substring(0, dotIdx) else originalName
        val ext = if (dotIdx > 0) originalName.substring(dotIdx) else ""
        var cleaned = base
        for (p in messyPatterns) {
            cleaned = p.replace(cleaned, "")
        }
        cleaned = cleaned
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .replace(Regex("[-\\s]+$"), "")
            .replace(Regex("^[-\\s]+"), "")
            .trim()
        return if (cleaned.isBlank()) originalName else "$cleaned$ext"
    }

    fun previewSmartRenames(files: List<IndexedFileEntity>, limit: Int = 15): List<SmartRenameSuggestion> {
        return files.mapNotNull { f ->
            val cleaned = cleanFilename(f.name)
            if (cleaned != f.name && cleaned.length >= 4) {
                SmartRenameSuggestion(
                    fileId = f.id,
                    documentUri = f.documentUri,
                    originalName = f.name,
                    suggestedName = cleaned,
                    reason = "Stripped downloader/tag clutter",
                )
            } else null
        }.take(limit)
    }

    fun buildMusicLanguageReport(files: List<IndexedFileEntity>, filterLang: String? = null): String {
        val audioExts = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")
        val songs = files.filter { it.category == FileCategory.AUDIO.name || it.extension.lowercase(Locale.US) in audioExts }
        if (songs.isEmpty()) {
            return "No indexed audio files found yet. Authorize & scan your Music/SnapTube folder in FILES."
        }
        val grouped = songs.groupBy { f ->
            val rel = f.relativePath.lowercase(Locale.US)
            when {
                rel.contains("/bangla/") || rel.contains("bangla") -> "Bangla"
                rel.contains("/hindi/") || rel.contains("hindi") -> "Hindi"
                rel.contains("/english/") || rel.contains("english") -> "English"
                else -> MusicLanguageClassifier.classify(f.name).language.folderName
            }
        }
        val target = filterLang?.takeIf { it.isNotBlank() }?.let { req ->
            grouped.entries.firstOrNull { it.key.equals(req, ignoreCase = true) }?.let { mapOf(it.key to it.value) }
        } ?: grouped

        return buildString {
            appendLine("MUSIC PLAYLIST BY LANGUAGE (${songs.size} indexed songs):")
            target.entries.sortedByDescending { it.value.size }.forEach { (lang, list) ->
                appendLine("• $lang (${list.size}):")
                list.take(5).forEach { s -> appendLine("    – ${s.name.take(40)}") }
                if (list.size > 5) appendLine("    …+${list.size - 5} more")
            }
        }.trim()
    }

    fun zipFiles(sources: List<File>, destZip: File): Result<Long> = runCatching {
        ZipOutputStream(FileOutputStream(destZip)).use { zos ->
            for (src in sources) {
                if (!src.exists() || !src.isFile) continue
                zos.putNextEntry(ZipEntry(src.name))
                FileInputStream(src).use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        destZip.length()
    }

    fun unzipSafe(zipFile: File, destDir: File): Result<Int> = runCatching {
        val canonicalDest = destDir.canonicalPath
        var count = 0
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                require(outFile.canonicalPath.startsWith(canonicalDest)) { "Blocked zip-slip entry: ${entry.name}" }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { zis.copyTo(it) }
                    count++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        count
    }
}

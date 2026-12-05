package eu.kanade.tachiyomi.data.download.anime

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.storage.DiskUtil
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Discovers real downloaded video files both inside Tadami's managed episode folders and across
 * external downloader directories (e.g. 1DM, ADM, browser Downloads) and MediaStore.
 *
 * All filename matching and playable-file checks are pure so they can be unit-tested without an
 * Android framework environment.
 */
object ExternalDownloadVideoLocator {

    private const val INDEX_TTL_MS = 2_000L
    private const val NOMEDIA_FILE = ".nomedia"

    private val PLAYABLE_VIDEO_EXTENSIONS = setOf(
        "mp4",
        "mkv",
        "webm",
        "m4v",
        "ts",
        "mov",
        "avi",
        "flv",
        "3gp",
        "mpg",
        "mpeg",
    )

    private val INCOMPLETE_EXTENSIONS = setOf(
        "tmp",
        "part",
        "idm",
        "crdownload",
        "download",
        "downloading",
        "!ut",
        "bc!",
        "aria2",
    )

    private val EXTERNAL_RELATIVE_DIRS = listOf(
        "Download/1DM/Videos",
        "Download/1DM",
        "1DM/Videos",
        "1DM",
        "Download/ADM",
        "ADM",
        "Download/Tadami",
        "Download",
        "Movies",
    )

    private val DUPLICATE_COUNTER_REGEX = Regex("""\s*(?:\(\d+\)|\[\d+])$""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")

    data class ExternalVideoEntry(
        val uriString: String,
        val fileName: String,
        val parentDirName: String?,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val localFile: File? = null,
    )

    private data class CachedExternalIndex(
        val scannedAtMs: Long,
        val entries: List<ExternalVideoEntry>,
    )

    @Volatile
    private var cachedIndex: CachedExternalIndex? = null
    private val indexLock = Any()

    fun invalidateCache() {
        cachedIndex = null
    }

    fun hasExternalStorageDirectoryAccess(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
    }

    fun createAllFilesAccessIntent(context: Context): android.content.Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun isPlayableVideo(file: UniFile): Boolean {
        return file.isFile && isPlayableVideoFile(
            fileName = file.name,
            mimeType = runCatching { file.type }.getOrNull(),
            sizeBytes = file.length(),
        )
    }

    fun findPlayableVideo(dir: UniFile?): UniFile? {
        if (dir == null || !dir.isDirectory) return null
        return dir.listFiles().orEmpty()
            .filter { isPlayableVideo(it) }
            .maxByOrNull { it.length() }
    }

    fun hasPlayableVideo(dir: UniFile?): Boolean = findPlayableVideo(dir) != null

    fun isPlayableVideoFile(
        fileName: String?,
        mimeType: String?,
        sizeBytes: Long,
    ): Boolean {
        if (fileName.isNullOrBlank() || sizeBytes <= 0L) return false
        val trimmed = fileName.trim()
        if (trimmed.equals(NOMEDIA_FILE, ignoreCase = true) || trimmed.startsWith(".")) {
            return false
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        if ("_tmp." in lower) return false

        val ext = lower.substringAfterLast('.', "")
        if (ext in INCOMPLETE_EXTENSIONS) return false
        if (ext in PLAYABLE_VIDEO_EXTENSIONS) return true

        return mimeType?.contains("video", ignoreCase = true) == true
    }

    fun stripVideoExtensions(fileName: String): String {
        var current = fileName.trim()
        while (true) {
            val dot = current.lastIndexOf('.')
            if (dot <= 0 || dot == current.lastIndex) break
            val ext = current.substring(dot + 1).lowercase(Locale.ROOT)
            if (ext in PLAYABLE_VIDEO_EXTENSIONS) {
                current = current.substring(0, dot).trimEnd()
            } else {
                break
            }
        }
        return current
    }

    fun stripDuplicateCounterSuffix(baseName: String): String {
        return baseName.replace(DUPLICATE_COUNTER_REGEX, "").trim()
    }

    fun normalizeMatchKey(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return NON_ALNUM_REGEX
            .replace(decomposed.lowercase(Locale.ROOT), " ")
            .trim()
    }

    fun matchesEpisodeCandidate(
        candidateFileName: String,
        candidateParentDirName: String?,
        animeTitle: String,
        episodeName: String,
        episodeScanlator: String? = null,
        validEpisodeDirNames: Collection<String> = emptyList(),
    ): Boolean {
        val animeKey = normalizeMatchKey(animeTitle)
        val epKey = normalizeMatchKey(episodeName)
        if (animeKey.isEmpty() || epKey.isEmpty()) return false

        val stripped = stripVideoExtensions(candidateFileName)
        if (stripped.isEmpty()) return false

        val candidateExact = normalizeMatchKey(stripped)
        val candidateNoDup = normalizeMatchKey(stripDuplicateCounterSuffix(stripped))
        if (candidateExact.isEmpty() && candidateNoDup.isEmpty()) return false

        val expectedFlatKeys = buildSet {
            add(normalizeMatchKey("$animeTitle - $episodeName"))
            add(normalizeMatchKey(DiskUtil.buildValidFilename("$animeTitle - $episodeName")))
            if (!episodeScanlator.isNullOrBlank()) {
                add(normalizeMatchKey("$animeTitle - $episodeScanlator - $episodeName"))
                add(normalizeMatchKey("$animeTitle - ${episodeScanlator}_$episodeName"))
                add(normalizeMatchKey(DiskUtil.buildValidFilename("$animeTitle - ${episodeScanlator}_$episodeName")))
            }
            validEpisodeDirNames.forEach { dirName ->
                add(normalizeMatchKey("$animeTitle - $dirName"))
            }
        }

        if (candidateExact in expectedFlatKeys || candidateNoDup in expectedFlatKeys) {
            return true
        }

        if (!candidateParentDirName.isNullOrBlank() && normalizeMatchKey(candidateParentDirName) == animeKey) {
            val expectedEpisodeKeys = buildSet {
                add(epKey)
                if (!episodeScanlator.isNullOrBlank()) {
                    add(normalizeMatchKey("${episodeScanlator}_$episodeName"))
                    add(normalizeMatchKey("$episodeScanlator - $episodeName"))
                }
                validEpisodeDirNames.forEach { dirName ->
                    add(normalizeMatchKey(dirName))
                }
            }
            if (candidateExact in expectedEpisodeKeys || candidateNoDup in expectedEpisodeKeys) {
                return true
            }
        }

        return false
    }

    /**
     * Pure directory-tree lookup helper usable in JVM tests without Android dependencies.
     */
    internal fun findMatchingVideoFile(
        roots: List<File>,
        animeTitle: String,
        episodeName: String,
        episodeScanlator: String? = null,
        validEpisodeDirNames: Collection<String> = emptyList(),
    ): File? {
        val match = collectDirectoryEntries(roots)
            .filter { entry ->
                matchesEpisodeCandidate(
                    candidateFileName = entry.fileName,
                    candidateParentDirName = entry.parentDirName,
                    animeTitle = animeTitle,
                    episodeName = episodeName,
                    episodeScanlator = episodeScanlator,
                    validEpisodeDirNames = validEpisodeDirNames,
                )
            }
            .sortedByDescending { it.lastModifiedMs }
            .firstOrNull() ?: return null

        return match.localFile
    }

    fun findExternalVideo(
        context: Context,
        animeTitle: String,
        episodeName: String,
        episodeScanlator: String? = null,
        validEpisodeDirNames: Collection<String> = emptyList(),
        forceRefresh: Boolean = false,
    ): ExternalVideoEntry? {
        val entries = getOrScanExternalEntries(context, forceRefresh)
        if (entries.isEmpty()) return null

        return entries.firstOrNull { entry ->
            matchesEpisodeCandidate(
                candidateFileName = entry.fileName,
                candidateParentDirName = entry.parentDirName,
                animeTitle = animeTitle,
                episodeName = episodeName,
                episodeScanlator = episodeScanlator,
                validEpisodeDirNames = validEpisodeDirNames,
            )
        }
    }

    private fun getOrScanExternalEntries(
        context: Context,
        forceRefresh: Boolean,
    ): List<ExternalVideoEntry> {
        val now = System.currentTimeMillis()
        val current = cachedIndex
        if (!forceRefresh && current != null && (now - current.scannedAtMs) < INDEX_TTL_MS) {
            return current.entries
        }
        synchronized(indexLock) {
            val rechecked = cachedIndex
            val refreshedNow = System.currentTimeMillis()
            if (!forceRefresh && rechecked != null && (refreshedNow - rechecked.scannedAtMs) < INDEX_TTL_MS) {
                return rechecked.entries
            }
            val scanned = scanExternalEntries(context)
            cachedIndex = CachedExternalIndex(
                scannedAtMs = System.currentTimeMillis(),
                entries = scanned,
            )
            return scanned
        }
    }

    private fun scanExternalEntries(context: Context): List<ExternalVideoEntry> {
        val combined = LinkedHashMap<String, ExternalVideoEntry>()

        // 1. Direct filesystem scan for external downloader folders when readable
        val candidateDirs = runCatching {
            val primaryRoot = Environment.getExternalStorageDirectory()
            if (primaryRoot != null && primaryRoot.exists()) {
                EXTERNAL_RELATIVE_DIRS.map { rel -> File(primaryRoot, rel) }
            } else {
                emptyList()
            }
        }.getOrElse { emptyList() }

        collectDirectoryEntries(candidateDirs).forEach { entry ->
            val dedupKey = "${entry.fileName.lowercase(Locale.ROOT)}:${entry.sizeBytes}"
            combined.putIfAbsent(dedupKey, entry)
        }

        // 2. MediaStore fallback for Scoped Storage (Android 11-17 without All Files Access)
        collectMediaStoreEntries(context).forEach { entry ->
            val dedupKey = "${entry.fileName.lowercase(Locale.ROOT)}:${entry.sizeBytes}"
            combined.putIfAbsent(dedupKey, entry)
        }

        return combined.values.sortedByDescending { it.lastModifiedMs }
    }

    private fun collectDirectoryEntries(roots: List<File>): List<ExternalVideoEntry> {
        val results = mutableListOf<ExternalVideoEntry>()
        val seenPaths = HashSet<String>()

        fun scanDir(dir: File, depthRemaining: Int) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return
            val children = try {
                dir.listFiles()
            } catch (_: SecurityException) {
                null
            } ?: return

            for (child in children) {
                if (child.isFile) {
                    if (!child.canRead()) continue
                    if (!isPlayableVideoFile(child.name, mimeType = null, sizeBytes = child.length())) continue
                    val canonical = runCatching { child.canonicalPath }.getOrElse { child.absolutePath }
                    if (!seenPaths.add(canonical)) continue
                    val uriString = runCatching { Uri.fromFile(child).toString() }
                        .getOrElse { child.toURI().toString() }
                    results += ExternalVideoEntry(
                        uriString = uriString,
                        fileName = child.name,
                        parentDirName = child.parentFile?.name,
                        sizeBytes = child.length(),
                        lastModifiedMs = child.lastModified(),
                        localFile = child,
                    )
                } else if (child.isDirectory && depthRemaining > 0 && !isIgnoredSubdirectory(child)) {
                    scanDir(child, depthRemaining - 1)
                }
            }
        }

        for (root in roots) {
            if (!root.exists() || !root.isDirectory || !root.canRead()) continue
            val depth = if (
                root.name.equals("Download", ignoreCase = true) ||
                root.name.equals("Movies", ignoreCase = true) ||
                root.name.equals("Videos", ignoreCase = true) ||
                root.name.equals("1DM", ignoreCase = true) ||
                root.name.equals("ADM", ignoreCase = true)
            ) {
                1
            } else {
                0
            }
            scanDir(root, depth)
        }
        return results
    }

    private fun isIgnoredSubdirectory(dir: File): Boolean {
        val name = dir.name
        if (name.startsWith(".")) return true
        val lowerPath = dir.absolutePath.lowercase(Locale.ROOT)
        return "/android/data/" in lowerPath ||
            ("/tadami" in lowerPath && "/downloads" in lowerPath)
    }

    private fun collectMediaStoreEntries(context: Context): List<ExternalVideoEntry> {
        val results = mutableListOf<ExternalVideoEntry>()
        val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.RELATIVE_PATH
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Video.Media.DATA
        }
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.MIME_TYPE,
            pathColumn,
        )
        val selection = "${MediaStore.Video.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val modifiedIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val pathIdx = cursor.getColumnIndexOrThrow(pathColumn)

                while (cursor.moveToNext()) {
                    val fileName = cursor.getString(nameIdx) ?: continue
                    val sizeBytes = cursor.getLong(sizeIdx)
                    val mimeType = cursor.getString(mimeIdx)
                    if (!isPlayableVideoFile(fileName, mimeType, sizeBytes)) continue

                    val rawPath = cursor.getString(pathIdx).orEmpty()
                    val normalizedPath = rawPath.replace('\\', '/').lowercase(Locale.ROOT)
                    if ("/downloads/" in normalizedPath && "tadami" in normalizedPath) continue
                    if ("/android/data/" in normalizedPath) continue

                    val parentDirName = rawPath.trimEnd('/', '\\')
                        .substringAfterLast('/', "")
                        .takeIf { it.isNotBlank() }

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        cursor.getLong(idIdx),
                    )
                    val modifiedSeconds = cursor.getLong(modifiedIdx)
                    results += ExternalVideoEntry(
                        uriString = contentUri.toString(),
                        fileName = fileName,
                        parentDirName = parentDirName,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = modifiedSeconds * 1000L,
                    )
                }
            }
        } catch (e: SecurityException) {
            logcat(LogPriority.DEBUG, e) { "MediaStore external video scan skipped (no permission)" }
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "MediaStore external video scan failed" }
        }
        return results
    }
}

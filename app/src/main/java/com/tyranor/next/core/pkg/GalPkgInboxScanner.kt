package com.tyranor.next.core.pkg

import android.annotation.SuppressLint
import com.tyranor.next.core.catalog.CatalogGame
import java.io.File

/**
 * 收件箱扫描器：支持目录快扫与全盘浅层快扫 `.p1ngame` 安装包，过滤未下完半成品。
 */
internal object GalPkgInboxScanner {
    const val PKG_EXTENSION = ".p1ngame"
    private const val SETTLE_WINDOW_MS = 3000L
    private const val FULL_SCAN_MAX_DEPTH = 6
    private const val FULL_SCAN_MAX_DIRS = 2500

    private val SKIPPED_TOP_DIRS = setOf(
        "dcim",
        "pictures",
        "movies",
        "music",
        "tencent",
        "alarms",
        "notifications",
        "ringtones",
        "podcasts",
        "audiobooks",
        "lost.dir",
    )

    private val SKIPPED_ANDROID_SUBDIRS = setOf(
        "data",
        "obb",
        "media",
    )

    private val TEMP_SUFFIXES = setOf(
        ".tmp",
        ".downloading",
        ".part",
        ".crdownload",
        ".qdownload",
        ".baidudownload",
    )

    fun scanDirectories(
        directories: List<File>,
        catalogGames: List<CatalogGame>,
        installedFolders: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<InboxCandidate> {
        val seenPaths = HashSet<String>()
        val candidates = ArrayList<InboxCandidate>()
        val gamesByFileName = catalogGames
            .filter { it.directInstall && it.fileName.isNotBlank() }
            .associateBy { it.fileName.lowercase() }
        val gamesByPkgId = catalogGames
            .filter { it.directInstall && it.pkgId.isNotBlank() }
            .associateBy { it.pkgId.lowercase() }

        for (dir in directories) {
            if (!dir.isDirectory) continue
            val entries = dir.listFiles() ?: continue
            for (entry in entries) {
                if (entry.isFile) {
                    collectFile(entry, seenPaths, gamesByFileName, gamesByPkgId, installedFolders, nowMs, candidates)
                } else if (entry.isDirectory && !entry.name.startsWith(".")) {
                    val subEntries = entry.listFiles() ?: continue
                    for (sub in subEntries) {
                        if (sub.isFile) {
                            collectFile(sub, seenPaths, gamesByFileName, gamesByPkgId, installedFolders, nowMs, candidates)
                        }
                    }
                }
            }
        }
        return candidates.sortedByDescending { it.lastModifiedMs }
    }

    /**
     * 全盘快扫主存储中的 `.p1ngame` 安装包（第 2 层找包）：
     * 跳过系统受限目录、隐藏目录、相册与音视频目录，避免无意义的权限报错与卡顿。
     */
    fun scanFullStorage(
        primaryRoot: File,
        catalogGames: List<CatalogGame>,
        installedFolders: Set<String>,
        extraFiles: List<File> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<InboxCandidate> {
        val seenPaths = HashSet<String>()
        val candidates = ArrayList<InboxCandidate>()
        val gamesByFileName = catalogGames
            .filter { it.directInstall && it.fileName.isNotBlank() }
            .associateBy { it.fileName.lowercase() }
        val gamesByPkgId = catalogGames
            .filter { it.directInstall && it.pkgId.isNotBlank() }
            .associateBy { it.pkgId.lowercase() }

        for (file in extraFiles) {
            if (file.isFile) {
                collectFile(file, seenPaths, gamesByFileName, gamesByPkgId, installedFolders, nowMs, candidates)
            }
        }

        if (primaryRoot.isDirectory) {
            val queue = ArrayDeque<Pair<File, Int>>()
            queue.add(primaryRoot to 0)
            var visitedDirs = 0
            while (queue.isNotEmpty() && visitedDirs < FULL_SCAN_MAX_DIRS) {
                val (dir, depth) = queue.removeFirst()
                visitedDirs++
                val entries = dir.listFiles() ?: continue
                for (entry in entries) {
                    val name = entry.name
                    if (name.startsWith(".")) continue
                    if (entry.isFile) {
                        collectFile(entry, seenPaths, gamesByFileName, gamesByPkgId, installedFolders, nowMs, candidates)
                    } else if (entry.isDirectory && depth < FULL_SCAN_MAX_DEPTH) {
                        val lower = name.lowercase()
                        if (depth == 0 && lower in SKIPPED_TOP_DIRS) continue
                        if (depth == 1 && dir.name.equals("android", ignoreCase = true) && lower in SKIPPED_ANDROID_SUBDIRS) continue
                        if (lower == ".cache" || lower == "cache") continue
                        queue.add(entry to (depth + 1))
                    }
                }
            }
        }

        return candidates.sortedByDescending { it.lastModifiedMs }
    }

    private fun collectFile(
        file: File,
        seenPaths: MutableSet<String>,
        gamesByFileName: Map<String, CatalogGame>,
        gamesByPkgId: Map<String, CatalogGame>,
        installedFolders: Set<String>,
        nowMs: Long,
        out: MutableList<InboxCandidate>,
    ) {
        val nameLower = file.name.lowercase()
        if (TEMP_SUFFIXES.any { nameLower.endsWith(it) }) return
        if (!nameLower.endsWith(PKG_EXTENSION)) return
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        if (!seenPaths.add(canonical)) return

        val stemLower = file.name.removeSuffix(PKG_EXTENSION).lowercase()
        val matched = gamesByFileName[nameLower] ?: gamesByPkgId[stemLower]
        val length = file.length()
        val modified = file.lastModified()

        val status = when {
            length <= 0L -> InboxCandidateStatus.INCOMPLETE
            matched != null && matched.sizeBytes > 0L && length != matched.sizeBytes -> InboxCandidateStatus.INCOMPLETE
            matched == null && (nowMs - modified) in 0L until SETTLE_WINDOW_MS -> InboxCandidateStatus.INCOMPLETE
            matched != null && sanitizeFolderName(matched.id) in installedFolders -> InboxCandidateStatus.INSTALLED
            else -> InboxCandidateStatus.READY
        }

        out.add(
            InboxCandidate(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = length,
                lastModifiedMs = modified,
                status = status,
                matchedGame = matched,
            ),
        )
    }

    fun sanitizeFolderName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        return cleaned.ifEmpty { "galgame" }
    }

    /**
     * 将远端下发的 `/sdcard/...` 或 `/storage/emulated/0/...` 路径规范映射至当前用户进程的真实主存储根，
     * 避免隔离用户/手机分身环境下因硬编码主存储前缀导致漏扫。
     */
    @SuppressLint("SdCardPath")
    fun normalizeScanPath(rawPath: String, primaryRoot: String): String {
        val path = rawPath.trim().trimEnd('/')
        val root = primaryRoot.trim().trimEnd('/')
        if (path.isEmpty() || root.isEmpty()) return path
        val prefixes = listOf("/sdcard", "/storage/emulated/0")
        for (prefix in prefixes) {
            if (path == prefix) return root
            if (path.startsWith("$prefix/")) {
                return root + path.removePrefix(prefix)
            }
        }
        return path
    }
}

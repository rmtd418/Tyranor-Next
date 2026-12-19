package com.tyranor.next.core.pkg

import kotlinx.coroutines.CancellationException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.json.JSONObject
import org.tukaani.xz.CorruptedInputException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import javax.crypto.BadPaddingException

/**
 * `.p1ngame` 单层 7z（Store + AES-256 + `-mhe=on`）流式解压器。
 */
internal object GalPkgExtractor {
    private const val BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_INTERVAL_MS = 80L

    sealed interface ExtractOutcome {
        data class Success(val entryCount: Int, val extractedBytes: Long) : ExtractOutcome
        data class Failure(val code: PkgInstallErrorCode) : ExtractOutcome
    }

    fun extract(
        archiveFile: File,
        destDir: File,
        password: String,
        isCancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
        onProgress: (processedBytes: Long, totalBytes: Long, entryName: String) -> Unit = { _, _, _ -> },
    ): ExtractOutcome {
        if (!archiveFile.isFile) return ExtractOutcome.Failure(PkgInstallErrorCode.FILE_NOT_FOUND)
        if (password.isEmpty()) return ExtractOutcome.Failure(PkgInstallErrorCode.MISSING_PASSWORD)
        if (!destDir.exists() && !destDir.mkdirs()) return ExtractOutcome.Failure(PkgInstallErrorCode.IO_ERROR)

        val destCanonical = destDir.canonicalPath
        val destPrefix = if (destCanonical.endsWith(File.separator)) destCanonical else "$destCanonical${File.separator}"
        val buffer = ByteArray(BUFFER_SIZE)
        var entryCount = 0
        var processedBytes = 0L
        var lastProgressMs = 0L
        var lastEntryName = ""

        return try {
            SevenZFile.builder()
                .setFile(archiveFile)
                .setPassword(password.toCharArray())
                .get().use { sevenZ ->
                    val totalSize = sevenZ.entries.sumOf { entry -> entry.size.coerceAtLeast(0L) }
                    while (true) {
                        if (isCancelled()) throw CancellationException("extract cancelled")
                        val entry = sevenZ.nextEntry ?: break
                        val normalizedName = entry.name.replace('\\', '/').trimStart('/')
                        if (normalizedName.isEmpty()) continue
                        lastEntryName = normalizedName
                        val target = File(destDir, normalizedName)
                        val targetCanonical = target.canonicalPath
                        if (targetCanonical != destCanonical && !targetCanonical.startsWith(destPrefix)) {
                            return ExtractOutcome.Failure(PkgInstallErrorCode.PATH_TRAVERSAL)
                        }
                        if (entry.isDirectory) {
                            if (!target.exists() && !target.mkdirs()) {
                                return ExtractOutcome.Failure(PkgInstallErrorCode.IO_ERROR)
                            }
                            continue
                        }
                        val parent = target.parentFile
                        if (parent != null && !parent.exists() && !parent.mkdirs()) {
                            return ExtractOutcome.Failure(PkgInstallErrorCode.IO_ERROR)
                        }
                        FileOutputStream(target).use { out ->
                            while (true) {
                                if (isCancelled()) throw CancellationException("extract cancelled")
                                val read = sevenZ.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                processedBytes += read
                                val now = System.currentTimeMillis()
                                if (now - lastProgressMs >= PROGRESS_INTERVAL_MS || (totalSize > 0L && processedBytes >= totalSize)) {
                                    lastProgressMs = now
                                    onProgress(processedBytes, totalSize, normalizedName)
                                }
                            }
                        }
                        entryCount++
                    }
                    if (processedBytes > 0L) {
                        onProgress(processedBytes, totalSize, lastEntryName)
                    }
                }
            ExtractOutcome.Success(entryCount = entryCount, extractedBytes = processedBytes)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: PasswordRequiredException) {
            ExtractOutcome.Failure(PkgInstallErrorCode.WRONG_PASSWORD)
        } catch (e: Throwable) {
            ExtractOutcome.Failure(classifyError(e, headerAlreadyDecrypted = entryCount > 0 || processedBytes > 0L))
        }
    }

    internal fun classifyError(error: Throwable, headerAlreadyDecrypted: Boolean = false): PkgInstallErrorCode {
        var current: Throwable? = error
        while (current != null) {
            if (current is PasswordRequiredException || current is BadPaddingException) {
                return PkgInstallErrorCode.WRONG_PASSWORD
            }
            val msg = current.message.orEmpty().lowercase()
            if (msg.contains("password") || msg.contains("wrong key") || msg.contains("cannot read encrypted")) {
                return PkgInstallErrorCode.WRONG_PASSWORD
            }
            if (current is CorruptedInputException) {
                // -mhe=on 已加密文件头：尚未写出任何条目就报错时优先视为密码错误，否则视为压缩包载荷损坏
                return if (headerAlreadyDecrypted) {
                    PkgInstallErrorCode.CORRUPTED_ARCHIVE
                } else {
                    PkgInstallErrorCode.WRONG_PASSWORD
                }
            }
            current = current.cause
        }
        return if (error is IOException) PkgInstallErrorCode.CORRUPTED_ARCHIVE else PkgInstallErrorCode.IO_ERROR
    }

    fun findAndParseMeta(extractedRoot: File): Pair<File, GalPkgMeta>? {
        val directMeta = File(extractedRoot, "meta.json")
        if (directMeta.isFile) {
            val meta = parseMetaFile(directMeta) ?: return null
            return extractedRoot to meta
        }
        // 兼容解压后被单层文件夹包裹的情况
        val children = extractedRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: emptyList()
        if (children.size == 1) {
            val nested = children[0]
            val nestedMeta = File(nested, "meta.json")
            if (nestedMeta.isFile) {
                val meta = parseMetaFile(nestedMeta) ?: return null
                return nested to meta
            }
        }
        return null
    }

    private fun parseMetaFile(file: File): GalPkgMeta? =
        runCatching { parseMetaJson(file.readText(StandardCharsets.UTF_8)) }.getOrNull()

    fun parseMetaJson(raw: String): GalPkgMeta? {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val schemaVersion = obj.optInt("schema_version", -1)
        val gameId = obj.optString("game_id", "").trim()
        val pkgId = obj.optString("pkg_id", "").trim()
        val title = obj.optString("title", "").trim()
        val engine = obj.optString("engine", "").trim()
        val entryFile = obj.optString("entry_file", "").trim()
        val builtAt = obj.optString("built_at", "").trim()
        val buildSalt = obj.optString("build_salt", "").trim()
        if (schemaVersion != 1 || gameId.isEmpty() || pkgId.isEmpty() || title.isEmpty()) {
            return null
        }
        return GalPkgMeta(
            schemaVersion = schemaVersion,
            gameId = gameId,
            pkgId = pkgId,
            title = title,
            engine = engine,
            entryFile = entryFile,
            builtAt = builtAt,
            buildSalt = buildSalt,
        )
    }
}

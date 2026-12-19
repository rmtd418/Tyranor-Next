package com.tyranor.next.core.pkg

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import bridge.PrimaryStorageRoot
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.diagnostics.AppDiagnosticOperation
import com.tyranor.next.core.diagnostics.AppDiagnostics
import com.tyranor.next.core.engine.EngineType
import com.tyranor.next.core.game.model.GamePathUtils
import com.tyranor.next.core.game.model.ScanGame
import com.tyranor.next.core.game.scan.EngineScanner
import com.tyranor.next.core.game.storage.GameLibraryFacade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * `.p1ngame` 两段式直装编排器：负责暂存待安装、空间校验、手动输密 7z 解压、`meta.json` 校验、覆盖保护与规范入库。
 */
internal object GalPkgInstaller {
    private const val SPACE_HEADROOM_BYTES = 512L * 1024L * 1024L
    private const val GAMES_FOLDER_REL = "TyranorNext/Games"
    const val PENDING_DIR_NAME = "pending_p1ngame"

    sealed interface StageResult {
        data class Ready(val file: File, val copiedToPending: Boolean) : StageResult
        data object UnsupportedExtension : StageResult
        data class InsufficientSpace(val requiredBytes: Long, val availableBytes: Long) : StageResult
        data object Failed : StageResult
    }

    fun resolvePendingDir(context: Context): File =
        File(context.applicationContext.filesDir, PENDING_DIR_NAME)

    fun listPendingStagedFiles(context: Context): List<File> {
        val dir = resolvePendingDir(context)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()?.filter { it.isFile }.orEmpty()
    }

    fun resolveGamesRoot(context: Context): File {
        val primary = PrimaryStorageRoot.resolve(context)
        return File(primary, GAMES_FOLDER_REL)
    }

    fun listInstalledFolderNames(context: Context): Set<String> {
        val root = resolveGamesRoot(context)
        if (!root.isDirectory) return emptySet()
        return root.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapTo(HashSet()) { it.name }
            ?: emptySet()
    }

    suspend fun installFromFile(
        context: Context,
        archiveFile: File,
        matchedGame: CatalogGame?,
        overridePassword: String?,
        overwriteExisting: Boolean = false,
        onProgress: (PkgInstallProgress) -> Unit = {},
    ): PkgInstallResult = withContext(Dispatchers.IO) {
        if (!archiveFile.isFile) {
            return@withContext recordFailure(PkgInstallErrorCode.FILE_NOT_FOUND)
        }
        val password = overridePassword?.takeIf { it.isNotEmpty() }
            ?: return@withContext recordFailure(PkgInstallErrorCode.MISSING_PASSWORD)

        val gamesRoot = resolveGamesRoot(context)
        if (!gamesRoot.exists() && !gamesRoot.mkdirs()) {
            return@withContext recordFailure(PkgInstallErrorCode.IO_ERROR)
        }

        val archiveLength = archiveFile.length()
        val expectedBytes = (matchedGame?.sizeBytes ?: 0L).coerceAtLeast(archiveLength)
        val requiredSpace = expectedBytes + SPACE_HEADROOM_BYTES
        val availableSpace = queryAvailableBytes(gamesRoot)
        if (availableSpace in 0L until requiredSpace) {
            return@withContext recordFailure(
                code = PkgInstallErrorCode.INSUFFICIENT_SPACE,
                requiredBytes = requiredSpace,
                availableBytes = availableSpace,
            )
        }

        val stagingDir = File(gamesRoot, ".staging_${System.currentTimeMillis()}")
        val coroutineCtx = currentCoroutineContext()
        try {
            // 仅当目录条目带有真实非占位 sha256 时校验体积与哈希，避免误拦演示包或未收录本地包
            val expectedSha = matchedGame?.sha256.orEmpty().trim()
            if (isRealSha256(expectedSha)) {
                val expectedPkgBytes = matchedGame?.sizeBytes ?: 0L
                if (expectedPkgBytes > 0L && archiveLength != expectedPkgBytes) {
                    return@withContext recordFailure(PkgInstallErrorCode.CORRUPTED_ARCHIVE)
                }
                val actualSha = sha256FileHex(archiveFile) { !coroutineCtx.isActive }
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    return@withContext recordFailure(PkgInstallErrorCode.CORRUPTED_ARCHIVE)
                }
            }

            val outcome = GalPkgExtractor.extract(
                archiveFile = archiveFile,
                destDir = stagingDir,
                password = password,
                isCancelled = { !coroutineCtx.isActive },
                onProgress = { processed, total, entryName ->
                    onProgress(PkgInstallProgress(processed, total.coerceAtLeast(archiveLength), entryName))
                },
            )
            when (outcome) {
                is GalPkgExtractor.ExtractOutcome.Failure -> {
                    stagingDir.deleteRecursively()
                    return@withContext recordFailure(outcome.code)
                }
                is GalPkgExtractor.ExtractOutcome.Success -> Unit
            }

            val (contentRoot, meta) = GalPkgExtractor.findAndParseMeta(stagingDir)
                ?: run {
                    stagingDir.deleteRecursively()
                    return@withContext recordFailure(PkgInstallErrorCode.INVALID_META)
                }

            val folderName = GalPkgInboxScanner.sanitizeFolderName(meta.gameId)
            val targetDir = File(gamesRoot, folderName)
            if (targetDir.exists()) {
                if (!overwriteExisting) {
                    stagingDir.deleteRecursively()
                    return@withContext recordFailure(PkgInstallErrorCode.ALREADY_INSTALLED)
                }
                val backupDir = File(gamesRoot, ".backup_${folderName}_${System.currentTimeMillis()}")
                if (!moveDirectory(targetDir, backupDir)) {
                    stagingDir.deleteRecursively()
                    return@withContext recordFailure(PkgInstallErrorCode.IO_ERROR)
                }
                if (!moveDirectory(contentRoot, targetDir)) {
                    targetDir.deleteRecursively()
                    moveDirectory(backupDir, targetDir)
                    stagingDir.deleteRecursively()
                    return@withContext recordFailure(PkgInstallErrorCode.IO_ERROR)
                }
                backupDir.deleteRecursively()
            } else if (!moveDirectory(contentRoot, targetDir)) {
                stagingDir.deleteRecursively()
                targetDir.deleteRecursively()
                return@withContext recordFailure(PkgInstallErrorCode.IO_ERROR)
            }
            stagingDir.deleteRecursively()

            val scanGame = registerIntoLibrary(context, gamesRoot, targetDir, meta)
            PkgInstallResult.Success(
                game = scanGame,
                meta = meta,
                installedDir = targetDir.absolutePath,
                sourceFilePath = archiveFile.absolutePath,
                sourceSizeBytes = archiveLength,
            )
        } catch (ce: CancellationException) {
            stagingDir.deleteRecursively()
            throw ce
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            recordFailure(PkgInstallErrorCode.IO_ERROR, error = t)
        }
    }

    /**
     * 将外部传入的 `content://` 或 `file://` `.p1ngame` 安装包暂存为本地待安装文件：
     * - 校验后缀为 `.p1ngame`（避免误导入 PC `.zip`）；
     * - 优先解析真实本地路径直读，不重复拷贝；
     * - 无法直读的 `content://` URI 拷贝进应用私有 `filesDir/pending_p1ngame/` 持久化待安装区。
     */
    suspend fun stageIncomingPackage(
        context: Context,
        uri: Uri,
        displayName: String,
    ): StageResult = withContext(Dispatchers.IO) {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme == "file") {
            val file = File(uri.path.orEmpty())
            if (!file.name.lowercase().endsWith(GalPkgInboxScanner.PKG_EXTENSION)) {
                return@withContext StageResult.UnsupportedExtension
            }
            return@withContext if (file.isFile && file.canRead()) {
                StageResult.Ready(file, copiedToPending = false)
            } else {
                StageResult.Failed
            }
        }

        val normalizedName = displayName.trim()
        if (!normalizedName.lowercase().endsWith(GalPkgInboxScanner.PKG_EXTENSION)) {
            return@withContext StageResult.UnsupportedExtension
        }

        val resolvedPath = GamePathUtils.resolveLocalPath(context, uri.toString())
        if (!resolvedPath.isNullOrBlank()) {
            val directFile = File(resolvedPath)
            if (directFile.isFile && directFile.canRead() && directFile.name.lowercase().endsWith(GalPkgInboxScanner.PKG_EXTENSION)) {
                return@withContext StageResult.Ready(directFile, copiedToPending = false)
            }
        }

        val pendingDir = resolvePendingDir(context)
        if (!pendingDir.exists() && !pendingDir.mkdirs()) {
            return@withContext StageResult.Failed
        }
        val declaredSize = queryUriSizeBytes(context, uri)
        if (declaredSize > 0L) {
            val requiredSpace = declaredSize + SPACE_HEADROOM_BYTES
            val availableSpace = queryAvailableBytes(pendingDir)
            if (availableSpace in 0L until requiredSpace) {
                return@withContext StageResult.InsufficientSpace(requiredSpace, availableSpace)
            }
        }

        val stem = GalPkgInboxScanner.sanitizeFolderName(
            normalizedName.removeSuffix(GalPkgInboxScanner.PKG_EXTENSION),
        )
        val safeTarget = File(pendingDir, "$stem${GalPkgInboxScanner.PKG_EXTENSION}")
        val tmpTarget = File(pendingDir, ".$stem.${System.currentTimeMillis()}.tmp")
        return@withContext try {
            val copied = copyUriToFile(context, uri, tmpTarget)
            if (!copied || tmpTarget.length() <= 0L) {
                tmpTarget.delete()
                StageResult.Failed
            } else {
                if (safeTarget.exists()) safeTarget.delete()
                if (!tmpTarget.renameTo(safeTarget)) {
                    tmpTarget.copyTo(safeTarget, overwrite = true)
                    tmpTarget.delete()
                }
                StageResult.Ready(safeTarget, copiedToPending = true)
            }
        } catch (ce: CancellationException) {
            tmpTarget.delete()
            throw ce
        } catch (_: Throwable) {
            tmpTarget.delete()
            StageResult.Failed
        }
    }

    suspend fun installFromContentUri(
        context: Context,
        uri: Uri,
        matchedGame: CatalogGame?,
        overridePassword: String?,
        overwriteExisting: Boolean = false,
        onProgress: (PkgInstallProgress) -> Unit = {},
    ): PkgInstallResult = withContext(Dispatchers.IO) {
        // 优先尝试解析为真实本地文件直读，避免几 GB 的安装包先拷贝到 cacheDir 造成空间翻倍
        val resolvedPath = GamePathUtils.resolveLocalPath(context, uri.toString())
        if (!resolvedPath.isNullOrBlank()) {
            val directFile = File(resolvedPath)
            if (directFile.isFile && directFile.canRead()) {
                return@withContext installFromFile(
                    context = context,
                    archiveFile = directFile,
                    matchedGame = matchedGame,
                    overridePassword = overridePassword,
                    overwriteExisting = overwriteExisting,
                    onProgress = onProgress,
                )
            }
        }

        val incomingDir = File(context.cacheDir, "pkg_incoming").apply { mkdirs() }
        val declaredSize = queryUriSizeBytes(context, uri)
        if (declaredSize > 0L) {
            val requiredCacheSpace = declaredSize + SPACE_HEADROOM_BYTES
            val availableCache = queryAvailableBytes(incomingDir)
            if (availableCache in 0L until requiredCacheSpace) {
                return@withContext recordFailure(
                    code = PkgInstallErrorCode.INSUFFICIENT_SPACE,
                    requiredBytes = requiredCacheSpace,
                    availableBytes = availableCache,
                )
            }
        }

        val tempArchive = File(incomingDir, "incoming_${System.currentTimeMillis()}.p1ngame")
        try {
            val copied = copyUriToFile(context, uri, tempArchive)
            if (!copied || tempArchive.length() <= 0L) {
                tempArchive.delete()
                return@withContext recordFailure(PkgInstallErrorCode.FILE_NOT_FOUND)
            }
            val result = installFromFile(
                context = context,
                archiveFile = tempArchive,
                matchedGame = matchedGame,
                overridePassword = overridePassword,
                overwriteExisting = overwriteExisting,
                onProgress = onProgress,
            )
            when (result) {
                is PkgInstallResult.Success -> result.copy(sourceFilePath = null)
                is PkgInstallResult.Failure -> result
            }
        } finally {
            tempArchive.delete()
        }
    }

    fun deleteSourceFile(path: String): Boolean =
        runCatching {
            val f = File(path)
            f.isFile && f.delete()
        }.getOrDefault(false)

    private fun recordFailure(
        code: PkgInstallErrorCode,
        requiredBytes: Long = 0L,
        availableBytes: Long = 0L,
        error: Throwable? = null,
    ): PkgInstallResult.Failure {
        AppDiagnostics.record(
            operation = AppDiagnosticOperation.GAME_LIBRARY,
            stage = "PKG_INSTALL",
            reason = code.name,
            error = error,
            warning = code == PkgInstallErrorCode.ALREADY_INSTALLED || code == PkgInstallErrorCode.INSUFFICIENT_SPACE,
        )
        return PkgInstallResult.Failure(code, requiredBytes, availableBytes)
    }

    private suspend fun registerIntoLibrary(
        context: Context,
        gamesRoot: File,
        targetDir: File,
        meta: GalPkgMeta,
    ): ScanGame {
        GameLibraryFacade.saveRoot(context, gamesRoot.absolutePath)
        val detected = EngineScanner.detectEngine(targetDir)
        val engine = if (detected.engine != EngineType.UNKNOWN) {
            detected.engine
        } else {
            mapEngineHint(meta.engine)
        }
        val launchTarget = detected.launchTarget.ifBlank { meta.entryFile }
        val rawGame = ScanGame(
            title = meta.title.ifBlank { targetDir.name },
            uri = targetDir.absolutePath,
            engine = engine,
            launchTarget = launchTarget,
            externalModuleAlias = detected.externalModuleAlias,
            runtimeModulePackage = detected.runtimeModulePackage,
        )
        val withCover = EngineScanner.applyLocalCover(context, rawGame)
        GameLibraryFacade.registerGames(context) { current ->
            val filtered = current.filterNot { it.uri == withCover.uri }
            filtered + withCover
        }
        GameLibraryFacade.notifyGamesChanged()
        return withCover
    }

    internal fun mapEngineHint(hint: String): EngineType {
        val norm = hint.trim().uppercase()
        return when {
            norm.contains("KRKR") || norm.contains("KIRIKIRI") -> EngineType.KIRIKIRI
            norm.contains("SIGLUS") -> EngineType.SIGLUS
            norm.contains("ONS") -> EngineType.ONS
            norm.contains("FVP") -> EngineType.FVP
            norm.contains("TYRANO") -> EngineType.TYRANO
            norm == "RPG_MV" || norm == "MV" -> EngineType.RPG_MV
            norm == "RPG_MZ" || norm == "MZ" -> EngineType.RPG_MZ
            norm.contains("RPG") -> EngineType.RPGMAKER
            norm.contains("ARTEMIS") -> EngineType.ARTEMIS
            norm.contains("BGI") || norm.contains("ETHORNELL") -> EngineType.ETHORNELL
            norm.contains("CMVS") -> EngineType.CMVS
            norm.contains("SOFTPAL") -> EngineType.SOFTPAL
            norm.contains("SYSTEMNNN") -> EngineType.SYSTEMNNN
            else -> EngineType.UNKNOWN
        }
    }

    private fun queryAvailableBytes(dir: File): Long =
        runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(-1L)

    private fun queryUriSizeBytes(context: Context, uri: Uri): Long =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) return@runCatching cursor.getLong(idx)
                }
            }
            -1L
        }.getOrDefault(-1L)

    private fun copyUriToFile(context: Context, uri: Uri, dest: File): Boolean =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
                true
            } ?: false
        }.getOrDefault(false)

    private val REAL_SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

    internal fun isRealSha256(raw: String): Boolean {
        val trimmed = raw.trim()
        return REAL_SHA256_REGEX.matches(trimmed) && trimmed.any { it != '0' }
    }

    internal fun sha256FileHex(file: File, isCancelled: () -> Boolean = { false }): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                if (isCancelled()) throw CancellationException("sha256 cancelled")
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val bytes = digest.digest()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    private fun moveDirectory(src: File, dst: File): Boolean {
        if (src.renameTo(dst)) return true
        return runCatching {
            src.copyRecursively(dst, overwrite = true)
            src.deleteRecursively()
            true
        }.getOrDefault(false)
    }
}

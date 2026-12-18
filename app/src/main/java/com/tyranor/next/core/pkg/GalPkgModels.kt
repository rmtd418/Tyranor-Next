package com.tyranor.next.core.pkg

import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.game.model.ScanGame

data class GalPkgMeta(
    val schemaVersion: Int,
    val gameId: String,
    val pkgId: String,
    val title: String,
    val engine: String,
    val entryFile: String,
    val builtAt: String,
    val buildSalt: String,
)

enum class InboxCandidateStatus {
    READY,
    INCOMPLETE,
    INSTALLED,
}

data class InboxCandidate(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val status: InboxCandidateStatus,
    val matchedGame: CatalogGame? = null,
)

data class PkgInstallProgress(
    val processedBytes: Long,
    val totalBytes: Long,
    val currentEntry: String = "",
)

enum class PkgInstallErrorCode {
    FILE_NOT_FOUND,
    MISSING_PASSWORD,
    WRONG_PASSWORD,
    CORRUPTED_ARCHIVE,
    INSUFFICIENT_SPACE,
    INVALID_META,
    PATH_TRAVERSAL,
    ALREADY_INSTALLED,
    IO_ERROR,
    INSTALL_CANCELLED,
}

sealed interface PkgInstallResult {
    data class Success(
        val game: ScanGame,
        val meta: GalPkgMeta,
        val installedDir: String,
        val sourceFilePath: String?,
        val sourceSizeBytes: Long,
    ) : PkgInstallResult

    data class Failure(
        val code: PkgInstallErrorCode,
        val requiredBytes: Long = 0L,
        val availableBytes: Long = 0L,
    ) : PkgInstallResult
}

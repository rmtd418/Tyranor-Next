package com.tyranor.next.core.pkg

import com.tyranor.next.core.catalog.CatalogGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GalPkgInboxScannerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun filtersTempFilesAndClassifiesIncompleteReadyAndInstalled() {
        val dir = tempFolder.newFolder("QuarkDownloads")
        val now = 1_700_000_000_000L

        // Ignored temporary download files
        File(dir, "pkg_001.galpkg.downloading").writeBytes(ByteArray(100))
        File(dir, "pkg_002.galpkg.tmp").writeBytes(ByteArray(100))

        // Incomplete size mismatch against catalog
        val incompleteFile = File(dir, "pkg_001.galpkg").apply {
            writeBytes(ByteArray(50))
            setLastModified(now - 10_000L)
        }

        // Ready package matched by fileName
        val readyFile = File(dir, "pkg_002.galpkg").apply {
            writeBytes(ByteArray(128))
            setLastModified(now - 5_000L)
        }

        // Installed package matched by folder name
        val installedFile = File(dir, "pkg_003.galpkg").apply {
            writeBytes(ByteArray(64))
            setLastModified(now - 2_000L)
        }

        val catalog = listOf(
            sampleCatalogGame(id = "game-one", pkgId = "pkg_001", fileName = "pkg_001.galpkg", sizeBytes = 200L),
            sampleCatalogGame(id = "game-two", pkgId = "pkg_002", fileName = "pkg_002.galpkg", sizeBytes = 128L),
            sampleCatalogGame(id = "game-three", pkgId = "pkg_003", fileName = "pkg_003.galpkg", sizeBytes = 64L),
        )

        val results = GalPkgInboxScanner.scanDirectories(
            directories = listOf(dir),
            catalogGames = catalog,
            installedFolders = setOf("game-three"),
            nowMs = now,
        )

        assertEquals(3, results.size)
        val byName = results.associateBy { it.fileName }
        assertEquals(InboxCandidateStatus.INCOMPLETE, byName[incompleteFile.name]?.status)
        assertEquals(InboxCandidateStatus.READY, byName[readyFile.name]?.status)
        assertNotNull(byName[readyFile.name]?.matchedGame)
        assertEquals(InboxCandidateStatus.INSTALLED, byName[installedFile.name]?.status)
    }

    private fun sampleCatalogGame(
        id: String,
        pkgId: String,
        fileName: String,
        sizeBytes: Long,
    ): CatalogGame = CatalogGame(
        id = id,
        pkgId = pkgId,
        fileName = fileName,
        title = id,
        tagline = "",
        coverUrl = "",
        size = "1 MB",
        sizeBytes = sizeBytes,
        engine = "KRKR",
        tags = emptyList(),
        aliases = emptyList(),
        unzipCode = "pwd",
        sha256 = "",
        updatedAt = "2026-12-18",
        links = emptyList(),
    )
}

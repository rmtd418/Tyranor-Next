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
        File(dir, "pkg_001.p1ngame.downloading").writeBytes(ByteArray(100))
        File(dir, "pkg_002.p1ngame.tmp").writeBytes(ByteArray(100))

        // Incomplete size mismatch against catalog
        val incompleteFile = File(dir, "pkg_001.p1ngame").apply {
            writeBytes(ByteArray(50))
            setLastModified(now - 10_000L)
        }

        // Ready package matched by fileName
        val readyFile = File(dir, "pkg_002.p1ngame").apply {
            writeBytes(ByteArray(128))
            setLastModified(now - 5_000L)
        }

        // Installed package matched by folder name
        val installedFile = File(dir, "pkg_003.p1ngame").apply {
            writeBytes(ByteArray(64))
            setLastModified(now - 2_000L)
        }

        val catalog = listOf(
            sampleCatalogGame(id = "game-one", pkgId = "pkg_001", fileName = "pkg_001.p1ngame", sizeBytes = 200L),
            sampleCatalogGame(id = "game-two", pkgId = "pkg_002", fileName = "pkg_002.p1ngame", sizeBytes = 128L),
            sampleCatalogGame(id = "game-three", pkgId = "pkg_003", fileName = "pkg_003.p1ngame", sizeBytes = 64L),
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

    @Test
    fun scanFullStorage_skipsExcludedDirsAndFindsNestedPackages() {
        val root = tempFolder.newFolder("PrimaryStorage")
        val now = 1_700_000_000_000L

        val nestedGood = File(root, "Custom/Sub/good.p1ngame").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(64))
            setLastModified(now - 10_000L)
        }
        File(root, "DCIM/ignored.p1ngame").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(64))
            setLastModified(now - 10_000L)
        }
        File(root, "Android/data/com.example/ignored.p1ngame").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(64))
            setLastModified(now - 10_000L)
        }
        File(root, ".hidden/ignored.p1ngame").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(64))
            setLastModified(now - 10_000L)
        }
        File(root, "Download/pc_game.zip").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(64))
            setLastModified(now - 10_000L)
        }

        val found = GalPkgInboxScanner.scanFullStorage(
            primaryRoot = root,
            catalogGames = listOf(
                sampleCatalogGame(id = "cloud-only", pkgId = "", fileName = "", sizeBytes = 64L).copy(directInstall = false),
            ),
            installedFolders = emptySet(),
            nowMs = now,
        )
        assertEquals(listOf(nestedGood.name), found.map { it.fileName })
        assertEquals(null, found.first().matchedGame)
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
        sha256 = "",
        updatedAt = "2026-12-18",
        links = emptyList(),
    )
}

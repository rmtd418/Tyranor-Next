package com.tyranor.next.core.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class GalPkgExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractsReal7zaEncryptedHeaderPackageAndRejectsWrongPassword() {
        val sevenZa = locateSevenZa()
        assumeTrue("7za.exe not available in workspace", sevenZa != null)

        val srcDir = tempFolder.newFolder("src")
        File(srcDir, "data.xp3").writeText("XP3_REAL_PAYLOAD_12345", StandardCharsets.UTF_8)
        File(srcDir, "sub").mkdirs()
        File(srcDir, "sub/script.ks").writeText("*start\n[s]", StandardCharsets.UTF_8)
        val metaJson = """
            {
              "schema_version": 1,
              "game_id": "cat-radio",
              "pkg_id": "pkg_test_real",
              "title": "Cat Radio",
              "engine": "KRKR",
              "entry_file": "data.xp3",
              "built_at": "2026-12-18T18:00:00+08:00",
              "build_salt": "abc123def456"
            }
        """.trimIndent()
        File(srcDir, "meta.json").writeText(metaJson, StandardCharsets.UTF_8)

        val archiveFile = File(tempFolder.root, "pkg_test_real.p1ngame")
        val process = ProcessBuilder(
            sevenZa!!.absolutePath,
            "a",
            "-t7z",
            "-mx=0",
            "-mhe=on",
            "-ptestpass123",
            "-y",
            archiveFile.absolutePath,
            ".",
        )
            .directory(srcDir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals("7za failed: $output", 0, process.waitFor())
        assertTrue(archiveFile.isFile && archiveFile.length() > 0L)

        // Wrong password must fail with WRONG_PASSWORD
        val wrongOut = tempFolder.newFolder("wrong_out")
        val wrongResult = GalPkgExtractor.extract(archiveFile, wrongOut, "wrong_pwd")
        assertTrue("Expected failure on wrong password, got $wrongResult", wrongResult is GalPkgExtractor.ExtractOutcome.Failure)
        assertEquals(PkgInstallErrorCode.WRONG_PASSWORD, (wrongResult as GalPkgExtractor.ExtractOutcome.Failure).code)

        // Correct password must extract all files accurately
        val okOut = tempFolder.newFolder("ok_out")
        val okResult = GalPkgExtractor.extract(archiveFile, okOut, "testpass123")
        assertTrue("Expected success on correct password, got $okResult", okResult is GalPkgExtractor.ExtractOutcome.Success)
        assertEquals("XP3_REAL_PAYLOAD_12345", File(okOut, "data.xp3").readText(StandardCharsets.UTF_8))
        assertEquals("*start\n[s]", File(okOut, "sub/script.ks").readText(StandardCharsets.UTF_8))

        val parsed = GalPkgExtractor.findAndParseMeta(okOut)
        assertNotNull(parsed)
        assertEquals("cat-radio", parsed!!.second.gameId)
        assertEquals("pkg_test_real", parsed.second.pkgId)
        assertEquals("KRKR", parsed.second.engine)
    }

    @Test
    fun classifyError_distinguishesWrongPasswordFromMidStreamCorruption() {
        val corrupted = org.tukaani.xz.CorruptedInputException("corrupted block")
        assertEquals(PkgInstallErrorCode.WRONG_PASSWORD, GalPkgExtractor.classifyError(corrupted, headerAlreadyDecrypted = false))
        assertEquals(PkgInstallErrorCode.CORRUPTED_ARCHIVE, GalPkgExtractor.classifyError(corrupted, headerAlreadyDecrypted = true))
    }

    private fun locateSevenZa(): File? {
        val candidates = listOf(
            File("../packager/tools/7za/7za.exe"),
            File("packager/tools/7za/7za.exe"),
            File("D:/Project/Quark-Promo/packager/tools/7za/7za.exe"),
        )
        return candidates.firstOrNull { it.isFile }
    }
}

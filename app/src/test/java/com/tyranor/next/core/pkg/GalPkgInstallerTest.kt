package com.tyranor.next.core.pkg

import com.tyranor.next.core.engine.EngineType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GalPkgInstallerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun normalizesScanPathsForIsolatedUserStorageRoot() {
        val isolatedRoot = "/storage/emulated/150"
        assertEquals(
            "/storage/emulated/150/Quark/Download",
            GalPkgInboxScanner.normalizeScanPath("/sdcard/Quark/Download/", isolatedRoot),
        )
        assertEquals(
            "/storage/emulated/150/BaiduNetdisk",
            GalPkgInboxScanner.normalizeScanPath("/storage/emulated/0/BaiduNetdisk", isolatedRoot),
        )
        assertEquals(
            "/storage/emulated/150",
            GalPkgInboxScanner.normalizeScanPath("/sdcard", isolatedRoot),
        )
        assertEquals(
            "/storage/1234-5678/Games",
            GalPkgInboxScanner.normalizeScanPath("/storage/1234-5678/Games/", isolatedRoot),
        )
    }

    @Test
    fun mapsEngineHintsAndSanitizesFolderNames() {
        assertEquals(EngineType.KIRIKIRI, GalPkgInstaller.mapEngineHint("KRKR"))
        assertEquals(EngineType.SIGLUS, GalPkgInstaller.mapEngineHint("SiglusEngine"))
        assertEquals(EngineType.RPG_MV, GalPkgInstaller.mapEngineHint("MV"))
        assertEquals(EngineType.RPG_MZ, GalPkgInstaller.mapEngineHint("RPG_MZ"))
        assertEquals(EngineType.ONS, GalPkgInstaller.mapEngineHint("ONScripter"))
        assertEquals(EngineType.FVP, GalPkgInstaller.mapEngineHint("fvp"))
        assertEquals(EngineType.UNKNOWN, GalPkgInstaller.mapEngineHint("unknown_custom"))

        assertEquals("cat-radio_v1", GalPkgInboxScanner.sanitizeFolderName("cat-radio/v1"))
        assertEquals("galgame", GalPkgInboxScanner.sanitizeFolderName("   "))
    }

    @Test
    fun validatesRealSha256AndHashesFileAccurately() {
        assertEquals(false, GalPkgInstaller.isRealSha256("0".repeat(64)))
        assertEquals(false, GalPkgInstaller.isRealSha256("abc"))
        val sample = tempFolder.newFile("sample.bin")
        sample.writeText("abc", Charsets.UTF_8)
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(true, GalPkgInstaller.isRealSha256(expected))
        assertEquals(expected, GalPkgInstaller.sha256FileHex(sample))
    }
}

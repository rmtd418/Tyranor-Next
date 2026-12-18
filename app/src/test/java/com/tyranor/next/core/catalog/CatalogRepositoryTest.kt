package com.tyranor.next.core.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRepositoryTest {

    @Test
    fun parsesAppGamesJsonAndResolvesRelativeCover() {
        val raw = """
            {
              "schemaVersion": 1,
              "generatedAt": "2026-12-18T18:00:00Z",
              "games": [
                {
                  "id": "cat-radio",
                  "pkgId": "pkg_0042",
                  "fileName": "pkg_0042.galpkg",
                  "title": "Cat Radio",
                  "tagline": "Late night broadcast",
                  "coverUrl": "/covers/android/cat-radio.webp",
                  "size": "1.4 GB",
                  "sizeBytes": 1503238554,
                  "engine": "KRKR",
                  "tags": ["music", "cat"],
                  "aliases": ["nekomata"],
                  "unzipCode": "yuxia2026",
                  "sha256": "abcd",
                  "updatedAt": "2026-12-18",
                  "links": [
                    { "provider": "quark", "url": "https://pan.quark.cn/s/abc", "code": "", "status": "active" },
                    { "provider": "baidu", "url": "https://pan.baidu.com/s/xyz", "code": "1234", "status": "invalid" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val payload = CatalogRepository.parseCatalogJson(raw)
        assertEquals(1, payload.schemaVersion)
        assertEquals(1, payload.games.size)
        val game = payload.games[0]
        assertEquals("pkg_0042.galpkg", game.fileName)
        assertEquals(1503238554L, game.sizeBytes)
        assertEquals("https://cdn.example.com/covers/android/cat-radio.webp", game.resolveCoverUrl("https://cdn.example.com/"))
        assertTrue(game.links[0].isActive)
        assertTrue(!game.links[1].isActive)
    }

    @Test
    fun parsesAppConfigAndEvaluatesUpdateDecisions() {
        val raw = """
            {
              "schemaVersion": 1,
              "update": {
                "latestVersionCode": 1085000,
                "latestVersionName": "1.85.0",
                "minSupportedVersionCode": 1083000,
                "changelog": "Fix bugs",
                "quarkUrl": "https://pan.quark.cn/s/upd",
                "baiduUrl": "https://pan.baidu.com/s/upd",
                "baiduPwd": "8888",
                "directApkUrl": ""
              },
              "scanPaths": ["/sdcard/Quark/Download"],
              "notice": { "id": "n1", "enabled": false, "title": "", "message": "" }
            }
        """.trimIndent()

        val cfg = CatalogRepository.parseAppConfigJson(raw)
        assertEquals(listOf("/sdcard/Quark/Download"), cfg.scanPaths)

        assertTrue(CatalogRepository.evaluateUpdate(1082000, cfg.update, 0) is UpdateDecision.Forced)
        assertTrue(CatalogRepository.evaluateUpdate(1084000, cfg.update, 0) is UpdateDecision.Recommended)
        assertEquals(UpdateDecision.UpToDate, CatalogRepository.evaluateUpdate(1084000, cfg.update, 1085000))
        assertEquals(UpdateDecision.UpToDate, CatalogRepository.evaluateUpdate(1085000, cfg.update, 0))
    }
}

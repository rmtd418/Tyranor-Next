package com.tyranor.next.core.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRepositoryTest {
    @Test
    fun parseCatalogJson_v2PayloadWithDictionariesPaletteAndNestedPkg() {
        val raw = """
            {
              "schemaVersion": 2,
              "catalogVersion": "1-2026-12-05-a8a5ee21",
              "generatedAt": "2026-12-19T03:00:00Z",
              "dictionaries": {
                "categories": [{ "slug": "indie", "name": "独立" }],
                "tags": [{ "slug": "music", "name": "音乐", "group": "play" }],
                "languages": [{ "slug": "zh-cn", "name": "简体中文" }]
              },
              "games": [
                {
                  "id": "cat-radio",
                  "title": "猫又电波",
                  "en": "NEKOMATA RADIO",
                  "tagline": "凌晨两点的电台",
                  "category": "indie",
                  "tags": ["music", "puzzle"],
                  "aliases": ["cat radio"],
                  "language": ["zh-cn"],
                  "developer": "三花社",
                  "series": "电波物语",
                  "version": "v1.0.8",
                  "releaseYear": 2026,
                  "updatedAt": "2026-12-05",
                  "coverUrl": "",
                  "palette": { "bg": "#0C2A44", "a": "#2FE4FF", "b": "#8B5CFF", "c": "#FFE45C" },
                  "pkg": {
                    "pkgId": "pkg_cat_radio",
                    "fileName": "pkg_cat_radio.galpkg",
                    "size": "1.4 GB",
                    "sizeBytes": 1503238554,
                    "engine": "KRKR",
                    "unzipCode": "yuxia",
                    "sha256": "abc123"
                  },
                  "links": [
                    { "provider": "quark", "url": "https://pan.quark.cn/s/demo", "code": "CT6Q", "status": "active" },
                    { "provider": "baidu", "url": "https://pan.baidu.com/s/demo", "code": "CT4K", "status": "invalid" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val payload = CatalogRepository.parseCatalogJson(raw)
        assertEquals(2, payload.schemaVersion)
        assertEquals("1-2026-12-05-a8a5ee21", payload.catalogVersion)
        assertEquals("独立", payload.dictionaries.categoryName("indie"))
        assertEquals("音乐", payload.dictionaries.tagName("music"))
        assertEquals("简体中文", payload.dictionaries.languageName("zh-cn"))
        assertEquals("puzzle", payload.dictionaries.tagName("puzzle"))
        assertEquals(1, payload.games.size)
        val game = payload.games.first()
        assertEquals("cat-radio", game.id)
        assertEquals("pkg_cat_radio.galpkg", game.fileName)
        assertEquals("KRKR", game.engine)
        assertEquals("三花社", game.developer)
        assertEquals("电波物语", game.series)
        assertEquals(2026, game.releaseYear)
        assertEquals("#0C2A44", game.palette.bg)
        assertEquals("", game.resolveCoverUrl("https://rmtd.cc"))
        assertTrue(game.links[0].isActive)
        assertTrue(!game.links[1].isActive)
    }

    @Test
    fun parseCatalogJson_keepsV1FlatFieldsCompatible() {
        val raw = """
            {
              "schemaVersion": 1,
              "games": [
                {
                  "id": "demo",
                  "pkgId": "pkg_demo",
                  "fileName": "pkg_demo.galpkg",
                  "title": "示例游戏",
                  "coverUrl": "/covers/demo.webp",
                  "sizeBytes": 1000,
                  "engine": "ONS",
                  "unzipCode": "pwd",
                  "links": []
                }
              ]
            }
        """.trimIndent()

        val payload = CatalogRepository.parseCatalogJson(raw)
        assertEquals(1, payload.games.size)
        assertEquals("https://rmtd.cc/covers/demo.webp", payload.games[0].resolveCoverUrl("https://rmtd.cc"))
        assertEquals("ONS", payload.games[0].engine)
    }

    @Test
    fun parseGameDetailJson_parsesMixedArticleBlocks() {
        val raw = """
            {
              "schemaVersion": 2,
              "id": "cat-radio",
              "updatedAt": "2026-12-05",
              "highlights": ["全流程配音"],
              "body": [
                { "type": "heading", "text": "故事简介" },
                { "type": "text", "text": "一段正文" },
                { "type": "image", "url": "/images/cat-radio/01.webp", "caption": "界面" },
                { "type": "tip", "text": "建议戴耳机" },
                { "type": "divider" },
                { "type": "unknown_future_type", "text": "ignored" }
              ]
            }
        """.trimIndent()

        val detail = CatalogRepository.parseGameDetailJson(raw)
        assertEquals("cat-radio", detail.id)
        assertEquals(listOf("全流程配音"), detail.highlights)
        assertEquals(5, detail.body.size)
        assertEquals(CatalogArticleBlock.Heading("故事简介"), detail.body[0])
        assertEquals(CatalogArticleBlock.Image("/images/cat-radio/01.webp", "界面"), detail.body[2])
        assertEquals(CatalogArticleBlock.Divider, detail.body[4])
    }

    @Test
    fun parseAppConfigJson_andEvaluateUpdate() {
        val raw = """
            {
              "schemaVersion": 2,
              "catalogVersion": "1-2026-12-05-deadbeef",
              "catalogBaseUrl": "https://rmtd.cc/",
              "backupBaseUrls": ["https://backup.rmtd.cc"],
              "update": {
                "latestVersionCode": 1083000,
                "latestVersionName": "1.83",
                "minSupportedVersionCode": 1082000,
                "changelog": "优化体验",
                "quarkUrl": "https://pan.quark.cn/s/app"
              },
              "scanPaths": ["/sdcard/Quark/Download"]
            }
        """.trimIndent()

        val cfg = CatalogRepository.parseAppConfigJson(raw)
        assertEquals("https://rmtd.cc", cfg.catalogBaseUrl)
        assertEquals(listOf("https://backup.rmtd.cc"), cfg.backupBaseUrls)
        assertEquals("1-2026-12-05-deadbeef", cfg.catalogVersion)
        assertTrue(CatalogRepository.evaluateUpdate(1082000, cfg.update, 0) is UpdateDecision.Recommended)
        assertEquals(UpdateDecision.UpToDate, CatalogRepository.evaluateUpdate(1082000, cfg.update, 1083000))
        assertTrue(CatalogRepository.evaluateUpdate(1081000, cfg.update, 1083000) is UpdateDecision.Forced)
    }

    @Test
    fun catalogDefaults_usesHardcodedDomainWhenBuildConfigEmpty() {
        assertEquals("https://rmtd.cc", CatalogDefaults.resolveConfiguredBaseUrl(""))
        assertEquals("https://custom.example", CatalogDefaults.resolveConfiguredBaseUrl("https://custom.example/"))
    }
}

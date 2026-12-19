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
                  "platforms": ["PC", "Mobile"],
                  "directInstall": true,
                  "tags": ["music", "puzzle"],
                  "aliases": ["cat radio"],
                  "language": ["zh-cn"],
                  "developer": "三花社",
                  "series": "电波物语",
                  "version": "v1.0.8",
                  "releaseYear": 2026,
                  "updatedAt": "2026-12-05",
                  "detailVersion": "2026-12-05-11223344",
                  "coverUrl": "",
                  "palette": { "bg": "#0C2A44", "a": "#2FE4FF", "b": "#8B5CFF", "c": "#FFE45C" },
                  "pkg": {
                    "pkgId": "pkg_cat_radio",
                    "fileName": "pkg_cat_radio.p1ngame",
                    "size": "1.4 GB",
                    "sizeBytes": 1503238554,
                    "engine": "KRKR",
                    "sha256": "abc123"
                  },
                  "links": [
                    { "provider": "quark", "url": "https://pan.quark.cn/s/demo", "code": "CT6Q", "status": "active" },
                    { "provider": "baidu", "url": "https://pan.baidu.com/s/demo", "code": "CT4K", "status": "invalid" }
                  ]
                },
                {
                  "id": "star-courier",
                  "title": "星海邮差",
                  "platforms": ["PC", "Switch"],
                  "directInstall": false,
                  "coverUrl": "/covers/app/star-courier.webp?v=2026-12-15",
                  "pkg": { "pkgId": "", "fileName": "", "size": "6.3 GB", "sizeBytes": 6764573491, "engine": "", "sha256": "" },
                  "links": []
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
        assertEquals(2, payload.games.size)
        val game = payload.games.first()
        assertEquals("cat-radio", game.id)
        assertEquals("pkg_cat_radio.p1ngame", game.fileName)
        assertEquals("KRKR", game.engine)
        assertTrue(game.directInstall)
        assertEquals(listOf("PC", "Mobile"), game.platforms)
        assertEquals("play", payload.dictionaries.tagGroup("music"))
        val cloudOnly = payload.games[1]
        assertEquals("star-courier", cloudOnly.id)
        assertTrue(!cloudOnly.directInstall)
        assertEquals(listOf("PC", "Switch"), cloudOnly.platforms)
        assertEquals("https://rmtd.cc/covers/app/star-courier.webp?v=2026-12-15", cloudOnly.resolveCoverUrl("https://rmtd.cc"))
        assertEquals("三花社", game.developer)
        assertEquals("电波物语", game.series)
        assertEquals("2026-12-05-11223344", game.detailVersion)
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
                  "fileName": "pkg_demo.p1ngame",
                  "title": "示例游戏",
                  "coverUrl": "/covers/demo.webp",
                  "sizeBytes": 1000,
                  "engine": "ONS",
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
              "detailVersion": "2026-12-05-11223344",
              "highlights": ["全流程配音"],
              "screenshots": ["/screens/app/cat-radio-0.webp?v=2026-12-05"],
              "relatedIds": ["kite-tales", "star-courier"],
              "body": [
                { "type": "heading", "text": "故事简介" },
                { "type": "text", "text": "一段正文" },
                { "type": "list", "items": ["亮点一", "亮点二"] },
                { "type": "image", "url": "/images/cat-radio/01.webp", "caption": "界面" },
                { "type": "tip", "text": "建议戴耳机" },
                { "type": "divider" },
                { "type": "unknown_future_type", "text": "ignored" }
              ]
            }
        """.trimIndent()

        val detail = CatalogRepository.parseGameDetailJson(raw)
        assertEquals("cat-radio", detail.id)
        assertEquals("2026-12-05-11223344", detail.detailVersion)
        assertEquals(listOf("全流程配音"), detail.highlights)
        assertTrue(CatalogRepository.shouldUseCachedDetail(detail, "2026-12-05", "2026-12-05-11223344"))
        assertTrue(!CatalogRepository.shouldUseCachedDetail(detail, "2026-12-05", "2026-12-05-deadbeef"))
        assertTrue(!CatalogRepository.shouldUseCachedDetail(detail, "2026-12-05", ""))
        val legacyDetail = detail.copy(detailVersion = "")
        assertTrue(CatalogRepository.shouldUseCachedDetail(legacyDetail, "2026-12-05", ""))
        assertTrue(!CatalogRepository.shouldUseCachedDetail(legacyDetail, "2026-12-05", "2026-12-05-11223344"))
        assertEquals(listOf("/screens/app/cat-radio-0.webp?v=2026-12-05"), detail.screenshots)
        assertEquals(listOf("kite-tales", "star-courier"), detail.relatedIds)
        assertEquals(6, detail.body.size)
        assertEquals(CatalogArticleBlock.Heading("故事简介"), detail.body[0])
        assertEquals(CatalogArticleBlock.BulletList(listOf("亮点一", "亮点二")), detail.body[2])
        assertEquals(CatalogArticleBlock.Image("/images/cat-radio/01.webp", "界面"), detail.body[3])
        assertEquals(CatalogArticleBlock.Divider, detail.body[5])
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
              "scanPaths": ["/sdcard/Quark/Download"],
              "notice": {
                "id": "2026-12-19-v21",
                "enabled": true,
                "title": "客户端公告",
                "message": "请前往夸克网盘更新",
                "dismissible": true,
                "actionText": "前往夸克",
                "actionUrl": "https://pan.quark.cn/s/demo",
                "actionCode": "ABCD",
                "minVersionCode": 100,
                "maxVersionCode": 200
              }
            }
        """.trimIndent()

        val cfg = CatalogRepository.parseAppConfigJson(raw)
        assertEquals("https://rmtd.cc", cfg.catalogBaseUrl)
        assertEquals(listOf("https://backup.rmtd.cc"), cfg.backupBaseUrls)
        assertEquals("1-2026-12-05-deadbeef", cfg.catalogVersion)
        assertTrue(CatalogRepository.evaluateUpdate(1082000, cfg.update, 0) is UpdateDecision.Recommended)
        assertEquals(UpdateDecision.UpToDate, CatalogRepository.evaluateUpdate(1082000, cfg.update, 1083000))
        assertTrue(CatalogRepository.evaluateUpdate(1081000, cfg.update, 1083000) is UpdateDecision.Forced)
        assertEquals("2026-12-19-v21", cfg.notice.id)
        assertEquals("前往夸克", cfg.notice.actionText)
        assertEquals("ABCD", cfg.notice.actionCode)
        assertTrue(CatalogRepository.evaluateNotice(150, cfg.notice, "") is NoticeDecision.Show)
        assertEquals(NoticeDecision.None, CatalogRepository.evaluateNotice(150, cfg.notice, "2026-12-19-v21"))
        assertEquals(NoticeDecision.None, CatalogRepository.evaluateNotice(50, cfg.notice, ""))
        assertEquals(NoticeDecision.None, CatalogRepository.evaluateNotice(250, cfg.notice, ""))
    }

    @Test
    fun catalogDefaults_usesHardcodedDomainWhenBuildConfigEmpty() {
        assertEquals("https://rmtd.cc", CatalogDefaults.resolveConfiguredBaseUrl(""))
        assertEquals("https://custom.example", CatalogDefaults.resolveConfiguredBaseUrl("https://custom.example/"))
    }
}

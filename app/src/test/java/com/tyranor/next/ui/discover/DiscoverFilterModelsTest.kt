package com.tyranor.next.ui.discover

import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogDictionaryItem
import com.tyranor.next.core.catalog.CatalogGame
import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoverFilterModelsTest {
    private val dictionaries = CatalogDictionaries(
        categories = listOf(
            CatalogDictionaryItem("indie", "独立"),
            CatalogDictionaryItem("adventure", "冒险"),
        ),
        tags = listOf(
            CatalogDictionaryItem("space", "太空", "theme"),
            CatalogDictionaryItem("music", "音乐", "play"),
            CatalogDictionaryItem("cat", "猫猫", "style"),
        ),
    )

    private val games = listOf(
        sampleGame(
            id = "cat-radio",
            title = "猫又电波",
            category = "indie",
            platforms = listOf("PC", "Mobile"),
            directInstall = true,
            engine = "KRKR",
            tags = listOf("music", "cat"),
            sizeBytes = 1_500_000_000L,
            releaseYear = 2026,
        ),
        sampleGame(
            id = "star-courier",
            title = "星海邮差",
            category = "adventure",
            platforms = listOf("PC", "Switch"),
            directInstall = false,
            engine = "",
            tags = listOf("space"),
            sizeBytes = 6_700_000_000L,
            releaseYear = 2024,
        ),
        sampleGame(
            id = "ps-hero",
            title = "幻影零号",
            category = "adventure",
            platforms = listOf("PS5"),
            directInstall = false,
            engine = "",
            tags = listOf("space", "music"),
            sizeBytes = 500_000_000L,
            releaseYear = 2016,
        ),
    )

    @Test
    fun platformsMatchWithOr_tagsMatchWithAnd_facetsMatchCounts() {
        val facets = computeFilterFacets(games, dictionaries)
        assertEquals(1, facets.directCount)
        assertEquals(listOf("adventure" to 2, "indie" to 1), facets.categories.map { it.key to it.count })
        assertEquals(listOf("PC", "Switch", "PS5", "Mobile"), facets.platforms.map { it.key })
        assertEquals(listOf("theme", "play", "style"), facets.groupedTags.map { it.first })

        val byPlatformOr = filterAndSortGames(
            games, dictionaries, "", DiscoverFilterState(platforms = setOf("Switch", "PS5")), DiscoverSortOption.TITLE_ASC,
        )
        assertEquals(setOf("star-courier", "ps-hero"), byPlatformOr.mapTo(HashSet()) { it.id })

        val byTagsAnd = filterAndSortGames(
            games, dictionaries, "", DiscoverFilterState(tags = setOf("space", "music")), DiscoverSortOption.TITLE_ASC,
        )
        assertEquals(listOf("ps-hero"), byTagsAnd.map { it.id })

        val byDirect = filterAndSortGames(
            games, dictionaries, "", DiscoverFilterState(directOnly = true), DiscoverSortOption.UPDATED_DESC,
        )
        assertEquals(listOf("cat-radio"), byDirect.map { it.id })

        val bySizeLarge = filterAndSortGames(
            games, dictionaries, "", DiscoverFilterState(sizeBucket = DiscoverSizeBucket.XLARGE), DiscoverSortOption.UPDATED_DESC,
        )
        assertEquals(listOf("star-courier"), bySizeLarge.map { it.id })

        val byYearOlder = filterAndSortGames(
            games, dictionaries, "", DiscoverFilterState(yearRange = DiscoverYearRange.OLDER), DiscoverSortOption.UPDATED_DESC,
        )
        assertEquals(listOf("ps-hero"), byYearOlder.map { it.id })

        val quickRailOnly = DiscoverFilterState(category = "indie", engine = "KRKR")
        assertEquals(2, quickRailOnly.activeCount)
        assertEquals(0, quickRailOnly.panelActiveCount)
    }

    private fun sampleGame(
        id: String,
        title: String,
        category: String,
        platforms: List<String>,
        directInstall: Boolean,
        engine: String,
        tags: List<String>,
        sizeBytes: Long,
        releaseYear: Int,
    ): CatalogGame = CatalogGame(
        id = id,
        pkgId = if (directInstall) "pkg_$id" else "",
        fileName = if (directInstall) "pkg_$id.p1ngame" else "",
        title = title,
        tagline = "",
        category = category,
        platforms = platforms,
        directInstall = directInstall,
        coverUrl = "",
        size = "",
        sizeBytes = sizeBytes,
        engine = engine,
        tags = tags,
        aliases = emptyList(),
        sha256 = "",
        updatedAt = "2026-12-05",
        releaseYear = releaseYear,
        links = emptyList(),
    )
}

package com.tyranor.next.ui.discover

import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogGame

internal enum class DiscoverSortOption {
    UPDATED_DESC,
    SIZE_ASC,
    SIZE_DESC,
    YEAR_DESC,
    TITLE_ASC,
}

internal enum class DiscoverSizeBucket {
    SMALL,
    MEDIUM,
    LARGE,
    XLARGE;

    fun matches(sizeBytes: Long): Boolean {
        if (sizeBytes <= 0L) return false
        val gb = 1024L * 1024L * 1024L
        return when (this) {
            SMALL -> sizeBytes < gb
            MEDIUM -> sizeBytes in gb until (3L * gb)
            LARGE -> sizeBytes in (3L * gb)..(6L * gb)
            XLARGE -> sizeBytes > 6L * gb
        }
    }
}

internal enum class DiscoverYearRange {
    Y2025_2026,
    Y2022_2024,
    Y2018_2021,
    OLDER;

    fun matches(releaseYear: Int): Boolean {
        if (releaseYear <= 0) return false
        return when (this) {
            Y2025_2026 -> releaseYear in 2025..2026
            Y2022_2024 -> releaseYear in 2022..2024
            Y2018_2021 -> releaseYear in 2018..2021
            OLDER -> releaseYear <= 2017
        }
    }
}

internal data class DiscoverFilterState(
    val engine: String? = null,
    val directOnly: Boolean = false,
    val category: String? = null,
    val platforms: Set<String> = emptySet(),
    val language: String? = null,
    val sizeBucket: DiscoverSizeBucket? = null,
    val yearRange: DiscoverYearRange? = null,
    val tags: Set<String> = emptySet(),
    val developer: String? = null,
    val series: String? = null,
) {
    val activeCount: Int
        get() = panelActiveCount +
            (if (category != null) 1 else 0) +
            (if (engine != null) 1 else 0) +
            (if (directOnly) 1 else 0)

    /** 仅统计折叠在筛选面板内部的维度（不含快捷栏已高亮展示的分类与引擎）。 */
    val panelActiveCount: Int
        get() = listOfNotNull(language, sizeBucket, yearRange, developer, series).size +
            platforms.size +
            tags.size

    val isEmpty: Boolean
        get() = activeCount == 0
}

internal data class FacetCount(
    val key: String,
    val label: String,
    val count: Int,
    val group: String = "",
)

internal data class DiscoverFilterFacets(
    val directCount: Int = 0,
    val categories: List<FacetCount> = emptyList(),
    val engines: List<FacetCount> = emptyList(),
    val platforms: List<FacetCount> = emptyList(),
    val languages: List<FacetCount> = emptyList(),
    val sizeBuckets: List<Pair<DiscoverSizeBucket, Int>> = emptyList(),
    val yearRanges: List<Pair<DiscoverYearRange, Int>> = emptyList(),
    val hotTags: List<FacetCount> = emptyList(),
    val allTags: List<FacetCount> = emptyList(),
    val groupedTags: List<Pair<String, List<FacetCount>>> = emptyList(),
)

internal const val HOT_TAG_LIMIT = 12

private val PLATFORM_ORDER = listOf("PC", "Switch", "PS5", "Mobile", "Android")
private val TAG_GROUP_ORDER = listOf("theme", "play", "style")

internal fun computeFilterFacets(
    games: List<CatalogGame>,
    dictionaries: CatalogDictionaries,
): DiscoverFilterFacets {
    val directCount = games.count { it.directInstall }

    val categories = games
        .map { it.category }
        .filter { it.isNotBlank() }
        .groupingBy { it }
        .eachCount()
        .map { (slug, count) -> FacetCount(slug, dictionaries.categoryName(slug), count) }
        .sortedByDescending { it.count }

    val engines = games
        .map { it.engine }
        .filter { it.isNotBlank() }
        .groupingBy { it }
        .eachCount()
        .map { (eng, count) -> FacetCount(eng, eng, count) }
        .sortedWith(compareByDescending<FacetCount> { it.count }.thenBy { it.key })

    val platformCounts = LinkedHashMap<String, Int>()
    games.forEach { game ->
        game.platforms.distinct().forEach { platform ->
            if (platform.isNotBlank()) {
                platformCounts[platform] = (platformCounts[platform] ?: 0) + 1
            }
        }
    }
    val platforms = platformCounts.entries
        .map { (value, count) -> FacetCount(value, value, count) }
        .sortedWith(
            compareBy<FacetCount> {
                val idx = PLATFORM_ORDER.indexOf(it.key)
                if (idx >= 0) idx else Int.MAX_VALUE
            }.thenByDescending { it.count }.thenBy { it.key },
        )

    val langCounts = LinkedHashMap<String, Int>()
    games.forEach { game ->
        game.language.distinct().forEach { lang ->
            if (lang.isNotBlank()) {
                langCounts[lang] = (langCounts[lang] ?: 0) + 1
            }
        }
    }
    val languages = langCounts.entries
        .map { (slug, count) -> FacetCount(slug, dictionaries.languageName(slug), count) }
        .sortedByDescending { it.count }

    val sizeBuckets = DiscoverSizeBucket.entries
        .map { bucket -> bucket to games.count { bucket.matches(it.sizeBytes) } }
        .filter { it.second > 0 }

    val yearRanges = DiscoverYearRange.entries
        .map { range -> range to games.count { range.matches(it.releaseYear) } }
        .filter { it.second > 0 }

    val tagCounts = LinkedHashMap<String, Int>()
    games.forEach { game ->
        game.tags.distinct().forEach { slug ->
            if (slug.isNotBlank()) {
                tagCounts[slug] = (tagCounts[slug] ?: 0) + 1
            }
        }
    }
    val allTags = tagCounts.entries
        .map { (slug, count) ->
            FacetCount(
                key = slug,
                label = dictionaries.tagName(slug),
                count = count,
                group = dictionaries.tagGroup(slug).lowercase(),
            )
        }
        .sortedWith(compareByDescending<FacetCount> { it.count }.thenBy { it.label })

    val hotTags = allTags.take(HOT_TAG_LIMIT)
    val hasKnownGroup = TAG_GROUP_ORDER.any { group -> allTags.any { it.group == group } }
    val groupedTags = if (!hasKnownGroup) {
        if (allTags.isEmpty()) emptyList() else listOf("all" to allTags)
    } else {
        buildList {
            TAG_GROUP_ORDER.forEach { group ->
                val list = allTags.filter { it.group == group }
                if (list.isNotEmpty()) add(group to list)
            }
            val others = allTags.filter { it.group !in TAG_GROUP_ORDER }
            if (others.isNotEmpty()) add("other" to others)
        }
    }

    return DiscoverFilterFacets(
        directCount = directCount,
        categories = categories,
        engines = engines,
        platforms = platforms,
        languages = languages,
        sizeBuckets = sizeBuckets,
        yearRanges = yearRanges,
        hotTags = hotTags,
        allTags = allTags,
        groupedTags = groupedTags,
    )
}

internal fun filterAndSortGames(
    games: List<CatalogGame>,
    dictionaries: CatalogDictionaries,
    searchQuery: String,
    filter: DiscoverFilterState,
    sort: DiscoverSortOption,
): List<CatalogGame> {
    val q = searchQuery.trim().lowercase()
    val filtered = games.filter { game ->
        if (filter.directOnly && !game.directInstall) return@filter false
        if (filter.engine != null && !game.engine.equals(filter.engine, ignoreCase = true)) return@filter false
        if (filter.category != null && !game.category.equals(filter.category, ignoreCase = true)) return@filter false
        if (filter.platforms.isNotEmpty() && filter.platforms.none { req -> game.platforms.any { it.equals(req, ignoreCase = true) } }) {
            return@filter false
        }
        if (filter.language != null && game.language.none { it.equals(filter.language, ignoreCase = true) }) return@filter false
        if (filter.sizeBucket != null && !filter.sizeBucket.matches(game.sizeBytes)) return@filter false
        if (filter.yearRange != null && !filter.yearRange.matches(game.releaseYear)) return@filter false
        if (filter.developer != null && !game.developer.equals(filter.developer, ignoreCase = true)) return@filter false
        if (filter.series != null && !game.series.equals(filter.series, ignoreCase = true)) return@filter false
        if (filter.tags.isNotEmpty() && !filter.tags.all { required -> game.tags.any { it.equals(required, ignoreCase = true) } }) {
            return@filter false
        }
        if (q.isEmpty()) return@filter true
        game.title.lowercase().contains(q) ||
            game.en.lowercase().contains(q) ||
            game.tagline.lowercase().contains(q) ||
            game.engine.lowercase().contains(q) ||
            game.developer.lowercase().contains(q) ||
            game.series.lowercase().contains(q) ||
            game.platforms.any { it.lowercase().contains(q) } ||
            game.aliases.any { it.lowercase().contains(q) } ||
            game.tags.any { slug ->
                slug.lowercase().contains(q) || dictionaries.tagName(slug).lowercase().contains(q)
            } ||
            dictionaries.categoryName(game.category).lowercase().contains(q)
    }

    return when (sort) {
        DiscoverSortOption.UPDATED_DESC -> filtered.sortedWith(
            compareByDescending<CatalogGame> { it.updatedAt }.thenBy { it.title },
        )
        DiscoverSortOption.SIZE_ASC -> filtered.sortedWith(
            compareBy<CatalogGame> { if (it.sizeBytes > 0L) it.sizeBytes else Long.MAX_VALUE }.thenBy { it.title },
        )
        DiscoverSortOption.SIZE_DESC -> filtered.sortedWith(
            compareByDescending<CatalogGame> { it.sizeBytes }.thenBy { it.title },
        )
        DiscoverSortOption.YEAR_DESC -> filtered.sortedWith(
            compareByDescending<CatalogGame> { it.releaseYear }.thenByDescending { it.updatedAt },
        )
        DiscoverSortOption.TITLE_ASC -> filtered.sortedBy { it.title.lowercase() }
    }
}

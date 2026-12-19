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
            LARGE -> sizeBytes in (3L * gb) until (8L * gb)
            XLARGE -> sizeBytes >= 8L * gb
        }
    }
}

internal data class DiscoverFilterState(
    val engine: String? = null,
    val category: String? = null,
    val language: String? = null,
    val sizeBucket: DiscoverSizeBucket? = null,
    val year: Int? = null,
    val tags: Set<String> = emptySet(),
    val developer: String? = null,
    val series: String? = null,
) {
    val activeCount: Int
        get() = listOfNotNull(engine, category, language, sizeBucket, year, developer, series).size + tags.size

    val isEmpty: Boolean
        get() = activeCount == 0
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
        if (filter.engine != null && !game.engine.equals(filter.engine, ignoreCase = true)) return@filter false
        if (filter.category != null && !game.category.equals(filter.category, ignoreCase = true)) return@filter false
        if (filter.language != null && game.language.none { it.equals(filter.language, ignoreCase = true) }) return@filter false
        if (filter.sizeBucket != null && !filter.sizeBucket.matches(game.sizeBytes)) return@filter false
        if (filter.year != null && game.releaseYear != filter.year) return@filter false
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

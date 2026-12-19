package com.tyranor.next.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.theme.AppThemeColors
import com.tyranor.next.theme.DialogItemSurface
import com.tyranor.next.theme.NavWhite
import com.tyranor.next.theme.PageSecondaryTextColor
import com.tyranor.next.theme.TextColor
import com.tyranor.next.theme.glassBorder
import com.tyranor.next.ui.common.AppBottomSheet
import com.tyranor.next.ui.common.AppNavItem
import com.tyranor.next.ui.common.AppSearchField

/**
 * 与网站 `/games/` 对齐的实时内联筛选矩阵：
 * 任意标签/分类/平台/引擎/体积/年份点击即刻生效并刷新下方列表，无需确认按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverFilterMatrixPanel(
    facets: DiscoverFilterFacets,
    filter: DiscoverFilterState,
    matchedCount: Int,
    onUpdateFilter: ((DiscoverFilterState) -> DiscoverFilterState) -> Unit,
    onResetFilters: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tagSearch by rememberSaveable { mutableStateOf("") }
    var tagsExpanded by rememberSaveable { mutableStateOf(false) }

    val hotTagKeys = remember(facets.hotTags) { facets.hotTags.mapTo(HashSet()) { it.key } }
    val hasHiddenActiveTag = remember(filter.tags, hotTagKeys) {
        filter.tags.any { it !in hotTagKeys }
    }
    val tagQuery = tagSearch.trim().lowercase()
    val showGroups = tagsExpanded || tagQuery.isNotEmpty() || hasHiddenActiveTag

    val visibleHotTags = remember(facets.hotTags, tagQuery) {
        if (tagQuery.isEmpty()) facets.hotTags
        else facets.hotTags.filter {
            it.label.lowercase().contains(tagQuery) || it.key.lowercase().contains(tagQuery)
        }
    }
    val visibleGroups = remember(facets.groupedTags, tagQuery) {
        if (tagQuery.isEmpty()) facets.groupedTags
        else facets.groupedTags.mapNotNull { (groupKey, items) ->
            val filtered = items.filter {
                it.label.lowercase().contains(tagQuery) || it.key.lowercase().contains(tagQuery)
            }
            if (filtered.isEmpty()) null else groupKey to filtered
        }
    }

    ThemedSurfaceCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 分类
                if (facets.categories.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_category)) {
                        MatrixFilterChip(
                            label = stringResource(R.string.discover_filter_all),
                            selected = filter.category == null,
                            onClick = { onUpdateFilter { it.copy(category = null) } },
                        )
                        facets.categories.forEach { cat ->
                            val selected = filter.category.equals(cat.key, ignoreCase = true)
                            MatrixFilterChip(
                                label = cat.label,
                                count = cat.count,
                                selected = selected,
                                onClick = {
                                    onUpdateFilter { it.copy(category = if (selected) null else cat.key) }
                                },
                            )
                        }
                    }
                }

                // 引擎（仅直装包，无需再显示「仅看直装」冗余开关）
                if (facets.engines.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_engine)) {
                        MatrixFilterChip(
                            label = stringResource(R.string.discover_filter_all_engines),
                            selected = filter.engine == null,
                            onClick = { onUpdateFilter { it.copy(engine = null) } },
                        )
                        facets.engines.forEach { eng ->
                            val selected = filter.engine.equals(eng.key, ignoreCase = true)
                            MatrixFilterChip(
                                label = eng.label,
                                count = eng.count,
                                selected = selected,
                                onClick = {
                                    onUpdateFilter { it.copy(engine = if (selected) null else eng.key) }
                                },
                            )
                        }
                    }
                }

                // 运行平台（多选 OR，对齐网站）
                if (facets.platforms.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_platform)) {
                        facets.platforms.forEach { platform ->
                            val selected = filter.platforms.any { it.equals(platform.key, ignoreCase = true) }
                            MatrixFilterChip(
                                label = platformDisplayLabel(platform.key),
                                count = platform.count,
                                selected = selected,
                                onClick = {
                                    onUpdateFilter { cur ->
                                        val next = if (selected) {
                                            cur.platforms.filterNot { it.equals(platform.key, ignoreCase = true) }.toSet()
                                        } else {
                                            cur.platforms + platform.key
                                        }
                                        cur.copy(platforms = next)
                                    }
                                },
                            )
                        }
                    }
                }

                // 语言
                if (facets.languages.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_language)) {
                        MatrixFilterChip(
                            label = stringResource(R.string.discover_filter_all),
                            selected = filter.language == null,
                            onClick = { onUpdateFilter { it.copy(language = null) } },
                        )
                        facets.languages.forEach { lang ->
                            val selected = filter.language.equals(lang.key, ignoreCase = true)
                            MatrixFilterChip(
                                label = lang.label,
                                count = lang.count,
                                selected = selected,
                                onClick = {
                                    onUpdateFilter { it.copy(language = if (selected) null else lang.key) }
                                },
                            )
                        }
                    }
                }

                // 体积
                if (facets.sizeBuckets.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_size)) {
                        MatrixFilterChip(
                            label = stringResource(R.string.discover_filter_all),
                            selected = filter.sizeBucket == null,
                            onClick = { onUpdateFilter { it.copy(sizeBucket = null) } },
                        )
                        facets.sizeBuckets.forEach { (bucket, count) ->
                            val selected = filter.sizeBucket == bucket
                            MatrixFilterChip(
                                label = sizeBucketLabel(bucket),
                                count = count,
                                selected = selected,
                                onClick = {
                                    onUpdateFilter { it.copy(sizeBucket = if (selected) null else bucket) }
                                },
                            )
                        }
                    }
                }

                // 年份
                if (facets.yearRanges.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_year)) {
                        MatrixFilterChip(
                            label = stringResource(R.string.discover_filter_all),
                            selected = filter.yearRange == null,
                            onClick = { onUpdateFilter { it.copy(yearRange = null) } },
                        )
                        facets.yearRanges.forEach { (range, count) ->
                            val selected = filter.yearRange == range
                            MatrixFilterChip(
                                label = yearRangeLabel(range),
                                count = count,
                                selected = selected,
                                onClick = {
                                    onUpdateFilter { it.copy(yearRange = if (selected) null else range) }
                                },
                            )
                        }
                    }
                }

                // 标签（热门前 12 + 搜索 + 展开全部分组）
                if (facets.allTags.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.discover_filter_section_tags),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextColor,
                            )
                            if (facets.allTags.size > HOT_TAG_LIMIT && tagQuery.isEmpty() && !hasHiddenActiveTag) {
                                Text(
                                    text = if (tagsExpanded) {
                                        stringResource(R.string.discover_filter_tag_collapse)
                                    } else {
                                        stringResource(R.string.discover_filter_tag_expand, facets.allTags.size)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { tagsExpanded = !tagsExpanded }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }

                        AppSearchField(
                            query = tagSearch,
                            onQueryChange = { tagSearch = it },
                            iconContentDescription = stringResource(R.string.discover_filter_tag_search_hint),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (!showGroups) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                visibleHotTags.forEach { tag ->
                                    val selected = filter.tags.contains(tag.key)
                                    MatrixFilterChip(
                                        label = tag.label,
                                        count = tag.count,
                                        selected = selected,
                                        onClick = {
                                            onUpdateFilter { cur ->
                                                cur.copy(tags = if (selected) cur.tags - tag.key else cur.tags + tag.key)
                                            }
                                        },
                                    )
                                }
                            }
                        } else if (visibleGroups.isEmpty()) {
                            Text(
                                text = stringResource(R.string.discover_filter_tag_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = PageSecondaryTextColor,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                visibleGroups.forEach { (groupKey, groupTags) ->
                                    val groupTitle = when (groupKey) {
                                        "theme" -> stringResource(R.string.discover_filter_section_tags_theme)
                                        "play" -> stringResource(R.string.discover_filter_section_tags_play)
                                        "style" -> stringResource(R.string.discover_filter_section_tags_style)
                                        "other" -> stringResource(R.string.discover_filter_section_tags_other)
                                        else -> stringResource(R.string.discover_filter_section_tags)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = groupTitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = PageSecondaryTextColor,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            groupTags.forEach { tag ->
                                                val selected = filter.tags.contains(tag.key)
                                                MatrixFilterChip(
                                                    label = tag.label,
                                                    count = tag.count,
                                                    selected = selected,
                                                    onClick = {
                                                        onUpdateFilter { cur ->
                                                            cur.copy(tags = if (selected) cur.tags - tag.key else cur.tags + tag.key)
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = PageSecondaryTextColor.copy(alpha = 0.2f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.discover_filter_match_count, matchedCount),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextColor,
                    )
                    if (!filter.isEmpty) {
                        Text(
                            text = stringResource(R.string.discover_filter_reset),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onResetFilters)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onCollapse)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.discover_filter_view_results, matchedCount),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverSortSheet(
    current: DiscoverSortOption,
    onSelect: (DiscoverSortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val itemBg = if (AppThemeColors.isMilkGlass) DialogItemSurface else NavWhite
    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.discover_sort_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextColor,
            )
            Spacer(Modifier.height(4.dp))
            DiscoverSortOption.entries.forEach { option ->
                val selected = option == current
                AppNavItem(
                    title = sortOptionLabel(option),
                    showLeadingIcon = false,
                    showArrow = false,
                    containerColor = itemBg,
                    verticalPadding = 14.dp,
                    titleColor = if (selected) MaterialTheme.colorScheme.primary else TextColor,
                    onClick = { onSelect(option) },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = TextColor,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            content()
        }
    }
}

@Composable
internal fun MatrixFilterChip(
    label: String,
    count: Int? = null,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else if (AppThemeColors.isMilkGlass) {
        DialogItemSurface
    } else {
        NavWhite
    }
    val fgColor = if (selected) Color.White else TextColor
    val countColor = if (selected) Color.White.copy(alpha = 0.85f) else PageSecondaryTextColor
    val pillShape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(bgColor)
            .glassBorder(pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = countColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun SheetFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    MatrixFilterChip(label = label, count = null, selected = selected, onClick = onClick)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverImportSheet(
    onFullScan: () -> Unit,
    onPickFile: () -> Unit,
    onDismiss: () -> Unit,
) {
    val itemBg = if (AppThemeColors.isMilkGlass) DialogItemSurface else NavWhite
    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.discover_import_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextColor,
            )
            Spacer(Modifier.height(4.dp))
            AppNavItem(
                title = stringResource(R.string.discover_import_full_scan_title),
                summary = stringResource(R.string.discover_import_full_scan_summary),
                leadingIcon = R.drawable.ic_game_scan,
                containerColor = itemBg,
                verticalPadding = 14.dp,
                showArrow = false,
                onClick = onFullScan,
            )
            AppNavItem(
                title = stringResource(R.string.discover_import_pick_file_title),
                summary = stringResource(R.string.discover_import_pick_file_summary),
                leadingIcon = R.drawable.ic_sheet_folder,
                containerColor = itemBg,
                verticalPadding = 14.dp,
                showArrow = false,
                onClick = onPickFile,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun platformDisplayLabel(raw: String): String =
    if (raw.equals("Android", ignoreCase = true)) stringResource(R.string.discover_filter_platform_android) else raw

@Composable
internal fun yearRangeLabel(range: DiscoverYearRange): String = when (range) {
    DiscoverYearRange.Y2025_2026 -> stringResource(R.string.discover_filter_year_2025_2026)
    DiscoverYearRange.Y2022_2024 -> stringResource(R.string.discover_filter_year_2022_2024)
    DiscoverYearRange.Y2018_2021 -> stringResource(R.string.discover_filter_year_2018_2021)
    DiscoverYearRange.OLDER -> stringResource(R.string.discover_filter_year_older)
}

@Composable
internal fun sizeBucketLabel(bucket: DiscoverSizeBucket): String = when (bucket) {
    DiscoverSizeBucket.SMALL -> stringResource(R.string.discover_filter_size_small)
    DiscoverSizeBucket.MEDIUM -> stringResource(R.string.discover_filter_size_medium)
    DiscoverSizeBucket.LARGE -> stringResource(R.string.discover_filter_size_large)
    DiscoverSizeBucket.XLARGE -> stringResource(R.string.discover_filter_size_xlarge)
}

@Composable
internal fun sortOptionLabel(option: DiscoverSortOption): String = when (option) {
    DiscoverSortOption.UPDATED_DESC -> stringResource(R.string.discover_sort_updated)
    DiscoverSortOption.SIZE_ASC -> stringResource(R.string.discover_sort_size_asc)
    DiscoverSortOption.SIZE_DESC -> stringResource(R.string.discover_sort_size_desc)
    DiscoverSortOption.YEAR_DESC -> stringResource(R.string.discover_sort_year_desc)
    DiscoverSortOption.TITLE_ASC -> stringResource(R.string.discover_sort_title_asc)
}

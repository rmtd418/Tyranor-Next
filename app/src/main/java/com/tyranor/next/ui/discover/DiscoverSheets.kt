package com.tyranor.next.ui.discover

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogArticleBlock
import com.tyranor.next.core.catalog.CatalogCoverCache
import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.catalog.CatalogGameDetail
import com.tyranor.next.theme.AppComponentShape
import com.tyranor.next.theme.AppThemeColors
import com.tyranor.next.theme.DialogItemSurface
import com.tyranor.next.theme.NavWhite
import com.tyranor.next.theme.PageSecondaryTextColor
import com.tyranor.next.theme.TextColor
import com.tyranor.next.theme.glassBorder
import com.tyranor.next.ui.common.AppBottomSheet
import com.tyranor.next.ui.common.AppNavItem
import com.tyranor.next.ui.common.ByteFormats
import com.tyranor.next.ui.common.DialogActionButton
import com.tyranor.next.ui.common.DialogActionButtons
import com.tyranor.next.ui.common.DialogActionRole
import com.tyranor.next.ui.common.MotionLinearProgressIndicator
import com.tyranor.next.ui.common.notice.AppNotice

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverFilterSheet(
    games: List<CatalogGame>,
    dictionaries: CatalogDictionaries,
    initialFilter: DiscoverFilterState,
    sort: DiscoverSortOption,
    searchQuery: String,
    onApply: (DiscoverFilterState) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialFilter) { mutableStateOf(initialFilter) }

    val engines = remember(games) { games.map { it.engine }.filter { it.isNotBlank() }.distinct().sorted() }
    val categories = remember(games) { games.map { it.category }.filter { it.isNotBlank() }.distinct().sorted() }
    val languages = remember(games) { games.flatMap { it.language }.filter { it.isNotBlank() }.distinct().sorted() }
    val years = remember(games) { games.map { it.releaseYear }.filter { it > 0 }.distinct().sortedDescending() }
    val tags = remember(games) { games.flatMap { it.tags }.filter { it.isNotBlank() }.distinct() }
    val matchedCount = remember(games, dictionaries, searchQuery, draft, sort) {
        filterAndSortGames(games, dictionaries, searchQuery, draft, sort).size
    }

    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.discover_filter_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextColor,
            )
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (engines.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_engine)) {
                        engines.forEach { eng ->
                            SheetFilterPill(
                                label = eng,
                                selected = draft.engine.equals(eng, ignoreCase = true),
                                onClick = {
                                    draft = draft.copy(engine = if (draft.engine == eng) null else eng)
                                },
                            )
                        }
                    }
                }
                if (categories.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_category)) {
                        categories.forEach { slug ->
                            SheetFilterPill(
                                label = dictionaries.categoryName(slug),
                                selected = draft.category.equals(slug, ignoreCase = true),
                                onClick = {
                                    draft = draft.copy(category = if (draft.category == slug) null else slug)
                                },
                            )
                        }
                    }
                }
                if (languages.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_language)) {
                        languages.forEach { slug ->
                            SheetFilterPill(
                                label = dictionaries.languageName(slug),
                                selected = draft.language.equals(slug, ignoreCase = true),
                                onClick = {
                                    draft = draft.copy(language = if (draft.language == slug) null else slug)
                                },
                            )
                        }
                    }
                }
                FilterSection(title = stringResource(R.string.discover_filter_section_size)) {
                    DiscoverSizeBucket.entries.forEach { bucket ->
                        SheetFilterPill(
                            label = sizeBucketLabel(bucket),
                            selected = draft.sizeBucket == bucket,
                            onClick = {
                                draft = draft.copy(sizeBucket = if (draft.sizeBucket == bucket) null else bucket)
                            },
                        )
                    }
                }
                if (years.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_year)) {
                        years.forEach { year ->
                            SheetFilterPill(
                                label = stringResource(R.string.discover_meta_year, year),
                                selected = draft.year == year,
                                onClick = {
                                    draft = draft.copy(year = if (draft.year == year) null else year)
                                },
                            )
                        }
                    }
                }
                if (tags.isNotEmpty()) {
                    FilterSection(title = stringResource(R.string.discover_filter_section_tags)) {
                        tags.forEach { slug ->
                            val selected = draft.tags.contains(slug)
                            SheetFilterPill(
                                label = dictionaries.tagName(slug),
                                selected = selected,
                                onClick = {
                                    val nextTags = if (selected) draft.tags - slug else draft.tags + slug
                                    draft = draft.copy(tags = nextTags)
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(12.dp))
            DialogActionButtons(
                actions = listOf(
                    DialogActionButton(
                        text = stringResource(R.string.discover_filter_apply, matchedCount),
                        role = DialogActionRole.Primary,
                        closeBeforeClick = false,
                        onClick = { onApply(draft) },
                    ),
                    DialogActionButton(
                        text = stringResource(R.string.discover_filter_reset),
                        role = DialogActionRole.Secondary,
                        enabled = !draft.isEmpty,
                        closeBeforeClick = false,
                        onClick = { draft = DiscoverFilterState() },
                    ),
                    DialogActionButton(
                        text = stringResource(R.string.common_cancel),
                        role = DialogActionRole.Cancel,
                        closeBeforeClick = false,
                        onClick = onDismiss,
                    ),
                ),
            )
            Spacer(Modifier.height(12.dp))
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverDetailSheet(
    game: CatalogGame,
    detail: CatalogGameDetail?,
    detailLoading: Boolean,
    isInstalled: Boolean,
    baseUrl: String,
    dictionaries: CatalogDictionaries,
    onOpenInstalled: () -> Unit,
    onApplyChipFilter: ((DiscoverFilterState) -> DiscoverFilterState) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val guideTip = stringResource(R.string.discover_detail_guide_tip)
    val quarkLink = game.links.firstOrNull { it.provider.equals("quark", ignoreCase = true) }
    val baiduLink = game.links.firstOrNull { it.provider.equals("baidu", ignoreCase = true) }
    val surfaceBg = if (AppThemeColors.isMilkGlass) DialogItemSurface else NavWhite

    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    CatalogCoverBox(
                        game = game,
                        baseUrl = baseUrl,
                        modifier = Modifier
                            .size(width = 84.dp, height = 112.dp)
                            .clip(AppComponentShape),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = game.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (game.en.isNotBlank()) {
                            Text(
                                text = game.en,
                                style = MaterialTheme.typography.bodyMedium,
                                color = PageSecondaryTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val metaParts = buildList {
                            if (game.version.isNotBlank()) add(game.version)
                            add(game.size.ifBlank { ByteFormats.formatBinarySize(game.sizeBytes) })
                            if (game.updatedAt.isNotBlank()) add(stringResource(R.string.discover_meta_updated, game.updatedAt))
                        }
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = PageSecondaryTextColor,
                        )
                        if (isInstalled) {
                            Text(
                                text = stringResource(R.string.discover_installed_badge),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (game.engine.isNotBlank()) {
                        SheetFilterPill(
                            label = game.engine,
                            selected = true,
                            onClick = { onApplyChipFilter { it.copy(engine = game.engine) } },
                        )
                    }
                    if (game.category.isNotBlank()) {
                        SheetFilterPill(
                            label = dictionaries.categoryName(game.category),
                            selected = false,
                            onClick = { onApplyChipFilter { it.copy(category = game.category) } },
                        )
                    }
                    game.language.forEach { lang ->
                        SheetFilterPill(
                            label = dictionaries.languageName(lang),
                            selected = false,
                            onClick = { onApplyChipFilter { it.copy(language = lang) } },
                        )
                    }
                    if (game.developer.isNotBlank()) {
                        SheetFilterPill(
                            label = stringResource(R.string.discover_chip_developer, game.developer),
                            selected = false,
                            onClick = { onApplyChipFilter { it.copy(developer = game.developer) } },
                        )
                    }
                    if (game.series.isNotBlank()) {
                        SheetFilterPill(
                            label = stringResource(R.string.discover_chip_series, game.series),
                            selected = false,
                            onClick = { onApplyChipFilter { it.copy(series = game.series) } },
                        )
                    }
                }

                if (detailLoading) {
                    MotionLinearProgressIndicator(
                        progress = null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.discover_detail_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PageSecondaryTextColor,
                    )
                }

                val highlights = detail?.highlights.orEmpty()
                if (highlights.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppComponentShape)
                            .background(surfaceBg)
                            .glassBorder(AppComponentShape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.discover_detail_highlights),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextColor,
                        )
                        highlights.forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextColor,
                            )
                        }
                    }
                }

                val blocks = detail?.body.orEmpty()
                if (blocks.isNotEmpty()) {
                    blocks.forEach { block ->
                        ArticleBlockView(
                            block = block,
                            baseUrl = baseUrl,
                            tipBackground = surfaceBg,
                        )
                    }
                } else if (game.tagline.isNotBlank()) {
                    Text(
                        text = game.tagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextColor,
                    )
                }

                Text(
                    text = guideTip,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PageSecondaryTextColor,
                )
                Spacer(Modifier.height(4.dp))
            }

            Spacer(Modifier.height(12.dp))
            val actions = buildList {
                if (isInstalled) {
                    add(
                        DialogActionButton(
                            text = stringResource(R.string.discover_detail_open_installed),
                            role = DialogActionRole.Primary,
                            closeBeforeClick = false,
                            onClick = {
                                onDismiss()
                                onOpenInstalled()
                            },
                        ),
                    )
                }
                if (quarkLink != null) {
                    val active = quarkLink.isActive
                    add(
                        DialogActionButton(
                            text = if (active) stringResource(R.string.discover_btn_quark) else stringResource(R.string.discover_link_invalid),
                            role = if (isInstalled) DialogActionRole.Secondary else DialogActionRole.Primary,
                            enabled = active,
                            closeBeforeClick = false,
                            onClick = {
                                AppNotice.makeText(context, guideTip, Toast.LENGTH_LONG).show()
                                openExternalDriveLink(context, quarkLink.url, quarkLink.code.takeIf { it.isNotBlank() })
                            },
                        ),
                    )
                }
                if (baiduLink != null) {
                    val active = baiduLink.isActive
                    add(
                        DialogActionButton(
                            text = if (active) stringResource(R.string.discover_btn_baidu) else stringResource(R.string.discover_link_invalid),
                            role = if (isInstalled) DialogActionRole.Secondary else DialogActionRole.Primary,
                            enabled = active,
                            closeBeforeClick = false,
                            onClick = {
                                AppNotice.makeText(context, guideTip, Toast.LENGTH_LONG).show()
                                openExternalDriveLink(context, baiduLink.url, baiduLink.code.takeIf { it.isNotBlank() })
                            },
                        ),
                    )
                }
                add(
                    DialogActionButton(
                        text = stringResource(R.string.common_close),
                        role = DialogActionRole.Cancel,
                        closeBeforeClick = false,
                        onClick = onDismiss,
                    ),
                )
            }
            DialogActionButtons(actions = actions)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ArticleBlockView(
    block: CatalogArticleBlock,
    baseUrl: String,
    tipBackground: Color,
) {
    when (block) {
        is CatalogArticleBlock.Heading -> {
            Text(
                text = block.text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextColor,
            )
        }
        is CatalogArticleBlock.Text -> {
            Text(
                text = block.text,
                style = MaterialTheme.typography.bodyMedium,
                color = TextColor,
            )
        }
        is CatalogArticleBlock.Tip -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppComponentShape)
                    .background(tipBackground)
                    .glassBorder(AppComponentShape)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_notice_info),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.size(18.dp).padding(top = 2.dp),
                )
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextColor,
                )
            }
        }
        is CatalogArticleBlock.Image -> {
            val context = LocalContext.current
            val resolvedUrl = remember(block.url, baseUrl) { CatalogGame.resolveStaticUrl(block.url, baseUrl) }
            val bitmap by produceState<ImageBitmap?>(
                initialValue = CatalogCoverCache.getMemoryCached(resolvedUrl)?.asImageBitmap(),
                key1 = resolvedUrl,
            ) {
                if (resolvedUrl.startsWith("http://") || resolvedUrl.startsWith("https://")) {
                    value = CatalogCoverCache.loadBitmap(context, resolvedUrl)?.asImageBitmap()
                }
            }
            val loaded = bitmap
            if (loaded != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Image(
                        bitmap = loaded,
                        contentDescription = block.caption.ifBlank { stringResource(R.string.discover_detail_image_cd) },
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(loaded.width.toFloat() / loaded.height.coerceAtLeast(1).toFloat())
                            .clip(AppComponentShape),
                    )
                    if (block.caption.isNotBlank()) {
                        Text(
                            text = block.caption,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PageSecondaryTextColor,
                        )
                    }
                }
            }
        }
        CatalogArticleBlock.Divider -> {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = PageSecondaryTextColor.copy(alpha = 0.25f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = TextColor,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
internal fun SheetFilterPill(
    label: String,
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
    val pillShape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(pillShape)
            .background(bgColor)
            .glassBorder(pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = fgColor,
        )
    }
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

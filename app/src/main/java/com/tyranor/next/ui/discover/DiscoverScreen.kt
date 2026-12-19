package com.tyranor.next.ui.discover

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tyranor.next.BuildConfig
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogCoverCache
import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.pkg.GalPkgInboxScanner
import com.tyranor.next.core.pkg.InboxCandidate
import com.tyranor.next.core.pkg.InboxCandidateStatus
import com.tyranor.next.theme.AppComponentShape
import com.tyranor.next.theme.AppThemeColors
import com.tyranor.next.theme.CoverBadgeBackground
import com.tyranor.next.theme.CoverBadgeText
import com.tyranor.next.theme.GlassPanel
import com.tyranor.next.theme.MilkGlassPanelBackground
import com.tyranor.next.theme.NavWhite
import com.tyranor.next.theme.PageSecondaryTextColor
import com.tyranor.next.theme.PageTextColor
import com.tyranor.next.theme.TextColor
import com.tyranor.next.theme.glassBorder
import com.tyranor.next.ui.common.AppSearchField
import com.tyranor.next.ui.common.AppTopBar
import com.tyranor.next.ui.common.ByteFormats
import com.tyranor.next.ui.common.MotionLinearProgressIndicator
import com.tyranor.next.ui.common.TopBarIcon
import com.tyranor.next.ui.common.glassNavBottomInset
import com.tyranor.next.ui.common.motion.listItemMotion

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onOpenInstalledGames: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pkgPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.handleIncomingUri(uri)
        }
    }

    val engines = remember(state.games) {
        state.games.map { it.engine }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val filteredGames = remember(state.games, state.dictionaries, state.searchQuery, state.filter, state.sort) {
        filterAndSortGames(state.games, state.dictionaries, state.searchQuery, state.filter, state.sort)
    }

    Column(modifier = modifier.fillMaxSize()) {
        AppTopBar(
            title = stringResource(R.string.discover_title),
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TopBarIcon(
                        painter = painterResource(R.drawable.ic_sheet_folder),
                        contentDescription = stringResource(R.string.discover_pick_pkg_cd),
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = { pkgPickerLauncher.launch(arrayOf("*/*")) },
                    )
                    TopBarIcon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = stringResource(R.string.discover_refresh_cd),
                        tint = MaterialTheme.colorScheme.primary,
                        spin = true,
                        onClick = { viewModel.refreshRemote(checkUpdate = true, forceCatalog = true) },
                    )
                    if (BuildConfig.DEBUG) {
                        TopBarIcon(
                            painter = painterResource(R.drawable.ic_web_link),
                            contentDescription = stringResource(R.string.discover_source_settings_cd),
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = viewModel::openSourceDialog,
                        )
                    }
                }
            },
            underTitle = {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppSearchField(
                        query = state.searchQuery,
                        onQueryChange = viewModel::onSearchQueryChanged,
                        iconContentDescription = stringResource(R.string.discover_search_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val activeCount = state.filter.activeCount
                        QuickActionPill(
                            label = if (activeCount > 0) {
                                stringResource(R.string.discover_filter_btn_count, activeCount)
                            } else {
                                stringResource(R.string.discover_filter_btn)
                            },
                            selected = activeCount > 0,
                            leadingIcon = R.drawable.ic_game_filter,
                            onClick = viewModel::openFilterSheet,
                        )
                        QuickActionPill(
                            label = sortOptionLabel(state.sort),
                            selected = state.sort != DiscoverSortOption.UPDATED_DESC,
                            onClick = viewModel::openSortSheet,
                        )
                        QuickActionPill(
                            label = stringResource(R.string.discover_filter_all),
                            selected = state.filter.isEmpty,
                            onClick = viewModel::resetFilters,
                        )
                        engines.forEach { eng ->
                            val isSelected = state.filter.engine.equals(eng, ignoreCase = true)
                            QuickActionPill(
                                label = eng,
                                selected = isSelected,
                                onClick = {
                                    viewModel.updateFilter { cur ->
                                        cur.copy(engine = if (isSelected) null else eng)
                                    }
                                },
                            )
                        }
                    }
                    if (!state.filter.isEmpty) {
                        ActiveFiltersRow(
                            filter = state.filter,
                            dictionaries = state.dictionaries,
                            onUpdate = viewModel::updateFilter,
                            onClearAll = viewModel::resetFilters,
                        )
                    }
                }
            },
        )

        val bottomPadding = glassNavBottomInset() + 16.dp
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columnCount = if (maxWidth >= 600.dp) 2 else 1
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnCount),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = bottomPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.inboxCandidates.isNotEmpty()) {
                    item(key = "inbox_header", span = { GridItemSpan(maxLineSpan) }) {
                        val headerMotion = listItemMotion()
                        Row(
                            modifier = Modifier.fillMaxWidth().then(headerMotion),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.discover_inbox_section_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = PageTextColor,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(R.string.discover_inbox_pick_btn),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { pkgPickerLauncher.launch(arrayOf("*/*")) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    items(
                        items = state.inboxCandidates,
                        key = { "inbox_${it.filePath}" },
                        span = { GridItemSpan(maxLineSpan) },
                    ) { candidate ->
                        val itemMotion = listItemMotion()
                        InboxCandidateCard(
                            candidate = candidate,
                            onInstall = { viewModel.installCandidate(candidate) },
                            modifier = itemMotion,
                        )
                    }
                }

                if (state.loading) {
                    item(key = "loading_indicator", span = { GridItemSpan(maxLineSpan) }) {
                        MotionLinearProgressIndicator(
                            progress = null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val catalogError = state.catalogError
                if (catalogError != null) {
                    item(key = "catalog_error", span = { GridItemSpan(maxLineSpan) }) {
                        DiscoverBannerCard(
                            title = catalogError,
                            subtitle = if (BuildConfig.DEBUG) state.effectiveBaseUrl else "",
                        )
                    }
                }

                if (!state.loading && filteredGames.isEmpty()) {
                    item(key = "empty_list", span = { GridItemSpan(maxLineSpan) }) {
                        DiscoverBannerCard(
                            title = stringResource(R.string.discover_empty_list),
                            subtitle = "",
                        )
                    }
                } else {
                    items(filteredGames, key = { it.id }) { game ->
                        val itemMotion = listItemMotion()
                        val isInstalled = GalPkgInboxScanner.sanitizeFolderName(game.id) in state.installedFolders
                        CatalogGameCard(
                            game = game,
                            baseUrl = state.effectiveBaseUrl,
                            dictionaries = state.dictionaries,
                            isInstalled = isInstalled,
                            onClick = { viewModel.openDetail(game) },
                            modifier = itemMotion,
                        )
                    }
                }

                item(key = "nav_spacer", span = { GridItemSpan(maxLineSpan) }) {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }

    DiscoverDialogsHost(
        state = state,
        viewModel = viewModel,
        onOpenInstalledGames = onOpenInstalledGames,
    )
}

@Composable
private fun ThemedSurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val containerColor = when {
        AppThemeColors.isGlass -> GlassPanel
        AppThemeColors.isMilkGlass -> Color.Transparent
        else -> NavWhite
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .glassBorder(AppComponentShape)
            .clip(AppComponentShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = AppComponentShape,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = TextColor,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Box(Modifier.fillMaxWidth().clip(AppComponentShape)) {
            if (AppThemeColors.isMilkGlass) {
                MilkGlassPanelBackground(Modifier.matchParentSize())
            }
            content()
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    selected: Boolean,
    leadingIcon: Int? = null,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else if (AppThemeColors.isGlass) {
        GlassPanel
    } else {
        NavWhite
    }
    val fgColor = if (selected) Color.White else TextColor
    val pillShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(bgColor)
            .glassBorder(pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Image(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                colorFilter = ColorFilter.tint(fgColor),
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fgColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActiveFiltersRow(
    filter: DiscoverFilterState,
    dictionaries: CatalogDictionaries,
    onUpdate: ((DiscoverFilterState) -> DiscoverFilterState) -> Unit,
    onClearAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        filter.category?.let { slug ->
            RemovableFilterChip(dictionaries.categoryName(slug)) { onUpdate { it.copy(category = null) } }
        }
        filter.language?.let { slug ->
            RemovableFilterChip(dictionaries.languageName(slug)) { onUpdate { it.copy(language = null) } }
        }
        filter.sizeBucket?.let { bucket ->
            RemovableFilterChip(sizeBucketLabel(bucket)) { onUpdate { it.copy(sizeBucket = null) } }
        }
        filter.year?.let { year ->
            RemovableFilterChip(stringResource(R.string.discover_meta_year, year)) { onUpdate { it.copy(year = null) } }
        }
        filter.developer?.let { dev ->
            RemovableFilterChip(stringResource(R.string.discover_chip_developer, dev)) { onUpdate { it.copy(developer = null) } }
        }
        filter.series?.let { series ->
            RemovableFilterChip(stringResource(R.string.discover_chip_series, series)) { onUpdate { it.copy(series = null) } }
        }
        filter.tags.forEach { slug ->
            RemovableFilterChip(dictionaries.tagName(slug)) { onUpdate { it.copy(tags = it.tags - slug) } }
        }
        Text(
            text = stringResource(R.string.discover_filter_clear_all),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onClearAll)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RemovableFilterChip(
    label: String,
    onRemove: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
            .clickable(onClick = onRemove)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
        Image(
            painter = painterResource(R.drawable.ic_share_preview_close),
            contentDescription = null,
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun InboxCandidateCard(
    candidate: InboxCandidate,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayTitle = candidate.matchedGame?.title ?: candidate.fileName
    val ready = candidate.status == InboxCandidateStatus.READY || candidate.status == InboxCandidateStatus.INSTALLED
    ThemedSurfaceCard(
        modifier = modifier,
        onClick = if (ready) onInstall else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (ready) {
                        stringResource(R.string.discover_inbox_ready_title, displayTitle)
                    } else {
                        stringResource(R.string.discover_inbox_incomplete_title, displayTitle)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (ready) {
                        stringResource(
                            R.string.discover_inbox_ready_desc,
                            candidate.fileName,
                            ByteFormats.formatBinarySize(candidate.sizeBytes),
                        )
                    } else {
                        stringResource(R.string.discover_inbox_incomplete_desc, candidate.fileName)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = PageSecondaryTextColor,
                )
            }
            if (ready) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = if (candidate.status == InboxCandidateStatus.INSTALLED) {
                            stringResource(R.string.discover_inbox_installed_badge)
                        } else {
                            stringResource(R.string.discover_inbox_install_btn)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogGameCard(
    game: CatalogGame,
    baseUrl: String,
    dictionaries: CatalogDictionaries,
    isInstalled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ThemedSurfaceCard(modifier = modifier, onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            CatalogCoverBox(
                game = game,
                baseUrl = baseUrl,
                modifier = Modifier
                    .size(width = 78.dp, height = 104.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isInstalled) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.discover_installed_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                }
                if (game.tagline.isNotBlank()) {
                    Text(
                        text = game.tagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PageSecondaryTextColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val metaParts = buildList {
                    add(game.size.ifBlank { ByteFormats.formatBinarySize(game.sizeBytes) })
                    if (game.language.isNotEmpty()) {
                        add(dictionaries.languageName(game.language.first()))
                    }
                    if (game.updatedAt.length >= 10) {
                        add(game.updatedAt.substring(5))
                    }
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PageSecondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (game.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        game.tags.take(3).forEach { slug ->
                            MetaTagChip(dictionaries.tagName(slug))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CatalogCoverBox(
    game: CatalogGame,
    baseUrl: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coverUrl = remember(game.coverUrl, baseUrl) { game.resolveCoverUrl(baseUrl) }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = CatalogCoverCache.getMemoryCached(coverUrl)?.asImageBitmap(),
        key1 = coverUrl,
    ) {
        if (coverUrl.startsWith("http://") || coverUrl.startsWith("https://")) {
            value = CatalogCoverCache.loadBitmap(context, coverUrl)?.asImageBitmap()
        }
    }

    val primaryFallback = MaterialTheme.colorScheme.primary
    val bgStart = remember(game.palette.bg, primaryFallback) {
        parseHexColor(game.palette.bg) ?: primaryFallback.copy(alpha = 0.72f)
    }
    val bgMid = remember(game.palette.b, primaryFallback) {
        parseHexColor(game.palette.b) ?: primaryFallback
    }
    val bgEnd = remember(game.palette.a, primaryFallback) {
        parseHexColor(game.palette.a) ?: primaryFallback.copy(alpha = 0.45f)
    }

    Box(
        modifier = modifier.background(
            Brush.linearGradient(colors = listOf(bgStart, bgMid, bgEnd)),
        ),
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = game.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = game.title.take(1),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        if (game.engine.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(CoverBadgeBackground)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = game.engine,
                    style = MaterialTheme.typography.labelSmall,
                    color = CoverBadgeText,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun parseHexColor(raw: String): Color? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    return runCatching { Color(android.graphics.Color.parseColor(trimmed)) }.getOrNull()
}

@Composable
private fun MetaTagChip(label: String) {
    if (label.isBlank()) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

@Composable
private fun DiscoverBannerCard(
    title: String,
    subtitle: String,
) {
    ThemedSurfaceCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = PageSecondaryTextColor)
            }
        }
    }
}

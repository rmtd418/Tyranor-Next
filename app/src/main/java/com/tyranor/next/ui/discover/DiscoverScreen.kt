package com.tyranor.next.ui.discover

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogCoverCache
import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogErrorCode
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
import com.tyranor.next.theme.TextColor
import com.tyranor.next.theme.glassBorder
import com.tyranor.next.ui.common.AppSearchField
import com.tyranor.next.ui.common.AppTopBar
import com.tyranor.next.ui.common.ByteFormats
import com.tyranor.next.ui.common.MotionLinearProgressIndicator
import com.tyranor.next.ui.common.TopBarIcon
import com.tyranor.next.ui.common.glassNavBottomInset
import com.tyranor.next.ui.common.motion.ExpandVisibility
import com.tyranor.next.ui.common.motion.listItemMotion
import com.tyranor.next.ui.common.page.AppPage
import com.tyranor.next.ui.common.page.rememberPagePush

@Composable
internal fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onOpenInstalledGames: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pushPage = rememberPagePush()
    val pendingFilter by DiscoverPageBridge.pendingFilter.collectAsStateWithLifecycle()
    val pendingOpenInstalled by DiscoverPageBridge.pendingOpenInstalled.collectAsStateWithLifecycle()

    LaunchedEffect(pendingFilter) {
        val transform = pendingFilter ?: return@LaunchedEffect
        DiscoverPageBridge.pendingFilter.value = null
        viewModel.updateFilter(transform)
    }
    LaunchedEffect(pendingOpenInstalled) {
        if (!pendingOpenInstalled) return@LaunchedEffect
        DiscoverPageBridge.pendingOpenInstalled.value = false
        onOpenInstalledGames()
    }

    val pkgPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.handleIncomingUri(uri)
        }
    }

    val facets = remember(state.games, state.dictionaries) {
        computeFilterFacets(state.games, state.dictionaries)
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
                        onClick = viewModel::openImportSheet,
                    )
                    TopBarIcon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = stringResource(R.string.discover_refresh_cd),
                        tint = MaterialTheme.colorScheme.primary,
                        spin = true,
                        onClick = { viewModel.refreshRemote(checkUpdate = true, forceCatalog = true) },
                    )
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
                    // 排序 + 展开/收起筛选 + 实时结果计数（对齐网站 /games/ 操作栏）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val panelActiveCount = state.filter.panelActiveCount
                            QuickActionPill(
                                label = if (state.filterPanelExpanded) {
                                    stringResource(R.string.discover_filter_collapse)
                                } else {
                                    stringResource(R.string.discover_filter_btn)
                                },
                                count = if (!state.filterPanelExpanded && panelActiveCount > 0) panelActiveCount else null,
                                selected = state.filterPanelExpanded,
                                leadingIcon = R.drawable.ic_game_filter,
                                onClick = viewModel::toggleFilterPanel,
                            )
                            QuickActionPill(
                                label = sortOptionLabel(state.sort),
                                selected = state.sort != DiscoverSortOption.UPDATED_DESC,
                                onClick = viewModel::openSortSheet,
                            )
                        }
                        Text(
                            text = stringResource(R.string.discover_filter_count_total, filteredGames.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = PageSecondaryTextColor,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                    // 快捷横滑栏：全部 | 分类(数)... | 引擎(数)...（已全为直装条目，去掉冗余开关）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QuickActionPill(
                            label = stringResource(R.string.discover_filter_all),
                            selected = state.filter.category == null && state.filter.engine == null,
                            onClick = { viewModel.updateFilter { it.copy(category = null, engine = null) } },
                        )
                        facets.categories.forEach { cat ->
                            val selected = state.filter.category.equals(cat.key, ignoreCase = true)
                            QuickActionPill(
                                label = cat.label,
                                count = cat.count,
                                selected = selected,
                                onClick = {
                                    viewModel.updateFilter { cur ->
                                        cur.copy(category = if (selected) null else cat.key)
                                    }
                                },
                            )
                        }
                        if (facets.engines.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(PageSecondaryTextColor.copy(alpha = 0.25f)),
                            )
                            facets.engines.forEach { eng ->
                                val selected = state.filter.engine.equals(eng.key, ignoreCase = true)
                                QuickActionPill(
                                    label = eng.label,
                                    count = eng.count,
                                    selected = selected,
                                    onClick = {
                                        viewModel.updateFilter { cur ->
                                            cur.copy(engine = if (selected) null else eng.key)
                                        }
                                    },
                                )
                            }
                        }
                    }
                    if (state.filter.panelActiveCount > 0) {
                        ActiveFiltersRow(
                            filter = state.filter,
                            dictionaries = state.dictionaries,
                            onUpdate = viewModel::updateFilter,
                            onClearAll = {
                                viewModel.updateFilter { cur ->
                                    DiscoverFilterState(
                                        category = cur.category,
                                        engine = cur.engine,
                                    )
                                }
                            },
                        )
                    }
                }
            },
        )

        val bottomPadding = glassNavBottomInset() + 16.dp
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columnCount = if (maxWidth >= 840.dp) 3 else 2
            Column(modifier = Modifier.fillMaxSize()) {
                // 内联实时筛选矩阵（点击任意标签/条件立即刷新下方列表）
                ExpandVisibility(state.filterPanelExpanded, ordinaryExpandFade = true) {
                    DiscoverFilterMatrixPanel(
                        facets = facets,
                        filter = state.filter,
                        matchedCount = filteredGames.size,
                        onUpdateFilter = viewModel::updateFilter,
                        onResetFilters = viewModel::resetFilters,
                        onCollapse = viewModel::closeFilterPanel,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
                    )
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(columnCount),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = bottomPadding,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.fullScanning || state.stagingPackage) {
                        item(key = "scan_progress", span = { GridItemSpan(maxLineSpan) }) {
                            DiscoverBannerCard(
                                title = if (state.stagingPackage) {
                                    stringResource(R.string.discover_import_staging)
                                } else {
                                    stringResource(R.string.discover_import_scanning)
                                },
                                subtitle = "",
                                showProgress = true,
                            )
                        }
                    }

                    if (state.inboxCandidates.isNotEmpty()) {
                        item(key = "pending_jump_banner", span = { GridItemSpan(maxLineSpan) }) {
                            val itemMotion = listItemMotion()
                            ThemedSurfaceCard(
                                modifier = itemMotion,
                                onClick = onOpenInstalledGames,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.discover_pending_banner_title, state.inboxCandidates.size),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextColor,
                                        )
                                        Text(
                                            text = stringResource(R.string.discover_pending_banner_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PageSecondaryTextColor,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.discover_pending_banner_action),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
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
                            val errMsg = when (catalogError.code) {
                                CatalogErrorCode.NOT_CONFIGURED -> stringResource(R.string.discover_err_not_configured)
                                CatalogErrorCode.NETWORK_ERROR -> stringResource(R.string.discover_err_network)
                                CatalogErrorCode.HTTP_ERROR -> stringResource(R.string.discover_err_http, catalogError.httpStatus)
                                CatalogErrorCode.PARSE_ERROR -> stringResource(R.string.discover_err_parse)
                            }
                            DiscoverBannerCard(
                                title = errMsg,
                                subtitle = "",
                                actionLabel = stringResource(R.string.discover_retry_btn),
                                onAction = { viewModel.refreshRemote(checkUpdate = true, forceCatalog = true) },
                            )
                        }
                    }

                    if (!state.loading && filteredGames.isEmpty()) {
                        item(key = "empty_list", span = { GridItemSpan(maxLineSpan) }) {
                            DiscoverBannerCard(
                                title = stringResource(R.string.discover_empty_list),
                                subtitle = "",
                                actionLabel = if (!state.filter.isEmpty || state.searchQuery.isNotBlank()) {
                                    stringResource(R.string.discover_filter_reset)
                                } else null,
                                onAction = if (!state.filter.isEmpty || state.searchQuery.isNotBlank()) {
                                    {
                                        viewModel.onSearchQueryChanged("")
                                        viewModel.resetFilters()
                                    }
                                } else null,
                            )
                        }
                    } else {
                        items(filteredGames, key = { it.id }) { game ->
                            val itemMotion = listItemMotion()
                            val isInstalled = game.directInstall &&
                                GalPkgInboxScanner.sanitizeFolderName(game.id) in state.installedFolders
                            CatalogGameCard(
                                game = game,
                                baseUrl = state.effectiveBaseUrl,
                                dictionaries = state.dictionaries,
                                isInstalled = isInstalled,
                                onClick = { pushPage(AppPage.DiscoverDetail(game.id)) },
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
    }

    DiscoverSheetsHost(
        state = state,
        viewModel = viewModel,
        onPickPackageFile = { pkgPickerLauncher.launch(arrayOf("*/*")) },
    )
}

@Composable
internal fun ThemedSurfaceCard(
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
    count: Int? = null,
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
    val countColor = if (selected) Color.White.copy(alpha = 0.85f) else PageSecondaryTextColor
    val pillShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(bgColor)
            .glassBorder(pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Image(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                colorFilter = ColorFilter.tint(fgColor),
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fgColor,
            maxLines = 1,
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
        filter.platforms.forEach { plat ->
            RemovableFilterChip(platformDisplayLabel(plat)) { onUpdate { it.copy(platforms = it.platforms - plat) } }
        }
        filter.language?.let { slug ->
            RemovableFilterChip(dictionaries.languageName(slug)) { onUpdate { it.copy(language = null) } }
        }
        filter.sizeBucket?.let { bucket ->
            RemovableFilterChip(sizeBucketLabel(bucket)) { onUpdate { it.copy(sizeBucket = null) } }
        }
        filter.yearRange?.let { range ->
            RemovableFilterChip(yearRangeLabel(range)) { onUpdate { it.copy(yearRange = null) } }
        }
        filter.developer?.let { dev ->
            RemovableFilterChip(stringResource(R.string.discover_chip_developer, dev)) { onUpdate { it.copy(developer = null) } }
        }
        filter.series?.let { series ->
            RemovableFilterChip(stringResource(R.string.discover_chip_series, series)) { onUpdate { it.copy(series = null) } }
        }
        filter.tags.forEach { slug ->
            RemovableFilterChip("#${dictionaries.tagName(slug)}") { onUpdate { it.copy(tags = it.tags - slug) } }
        }
        Text(
            text = stringResource(R.string.discover_filter_clear_all),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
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
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
        Image(
            painter = painterResource(R.drawable.ic_share_preview_close),
            contentDescription = null,
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
            modifier = Modifier.size(11.dp),
        )
    }
}

@Composable
internal fun InboxCandidateCard(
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (ready) {
                        stringResource(R.string.discover_inbox_ready_title, displayTitle)
                    } else {
                        stringResource(R.string.discover_inbox_incomplete_title, displayTitle)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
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
                    style = MaterialTheme.typography.bodySmall,
                    color = PageSecondaryTextColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (ready) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (candidate.status == InboxCandidateStatus.INSTALLED) {
                            stringResource(R.string.discover_inbox_installed_badge)
                        } else {
                            stringResource(R.string.discover_inbox_install_btn)
                        },
                        style = MaterialTheme.typography.bodySmall,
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
internal fun CatalogGameCard(
    game: CatalogGame,
    baseUrl: String,
    dictionaries: CatalogDictionaries,
    isInstalled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ThemedSurfaceCard(modifier = modifier, onClick = onClick) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f),
            ) {
                CatalogCoverBox(
                    game = game,
                    baseUrl = baseUrl,
                    showEngineBadge = false,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (game.directInstall) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (game.engine.isNotBlank()) {
                                    stringResource(R.string.discover_badge_direct_engine, game.engine)
                                } else {
                                    stringResource(R.string.discover_badge_direct)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                            )
                        }
                    } else if (game.platforms.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CoverBadgeBackground)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = game.platforms.first(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = CoverBadgeText,
                                maxLines = 1,
                            )
                        }
                    } else {
                        Spacer(Modifier.size(1.dp))
                    }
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
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                            )
                        }
                    } else if (game.releaseYear > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CoverBadgeBackground)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = game.releaseYear.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = CoverBadgeText,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.35f to Color(0x990A0D16),
                                1f to Color(0xE80A0D16),
                            ),
                        )
                        .padding(start = 9.dp, end = 9.dp, top = 28.dp, bottom = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val catName = game.category.takeIf { it.isNotBlank() }?.let { dictionaries.categoryName(it) }
                    val updatedShort = if (game.updatedAt.length >= 10) {
                        stringResource(R.string.discover_meta_updated, game.updatedAt.substring(5))
                    } else null
                    val kicker = listOfNotNull(catName, updatedShort).joinToString(" · ")
                    if (kicker.isNotBlank()) {
                        Text(
                            text = kicker,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.86f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val specChips = buildList {
                        if (game.version.isNotBlank()) add(game.version)
                        add(game.size.ifBlank { ByteFormats.formatBinarySize(game.sizeBytes) })
                        game.language.firstOrNull()?.let { add(dictionaries.languageName(it)) }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        maxLines = 1,
                    ) {
                        specChips.forEach { label ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.95f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = game.tagline.ifBlank { game.en },
                    style = MaterialTheme.typography.bodySmall,
                    color = PageSecondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        game.tags.take(2).forEach { slug ->
                            CompactTagChip(dictionaries.tagName(slug))
                        }
                    }
                    val arrowColor = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(arrowColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(10.dp)) {
                            val stroke = 1.6.dp.toPx()
                            val midY = size.height / 2f
                            drawLine(
                                color = arrowColor,
                                start = Offset(0f, midY),
                                end = Offset(size.width, midY),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = arrowColor,
                                start = Offset(size.width * 0.52f, size.height * 0.16f),
                                end = Offset(size.width, midY),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = arrowColor,
                                start = Offset(size.width * 0.52f, size.height * 0.84f),
                                end = Offset(size.width, midY),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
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
    showEngineBadge: Boolean = true,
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
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        if (showEngineBadge && game.engine.isNotBlank()) {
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
private fun CompactTagChip(label: String) {
    if (label.isBlank()) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DiscoverBannerCard(
    title: String,
    subtitle: String,
    showProgress: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    ThemedSurfaceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PageSecondaryTextColor)
                    }
                }
                if (actionLabel != null && onAction != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onAction)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
            if (showProgress) {
                MotionLinearProgressIndicator(
                    progress = null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

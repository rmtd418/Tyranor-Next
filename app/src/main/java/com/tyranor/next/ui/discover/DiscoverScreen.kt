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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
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
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogCoverCache
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.pkg.InboxCandidate
import com.tyranor.next.core.pkg.InboxCandidateStatus
import com.tyranor.next.theme.AppComponentShape
import com.tyranor.next.theme.AppThemeColors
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
    val filteredGames = remember(state.games, state.searchQuery, state.selectedEngine) {
        val q = state.searchQuery.trim().lowercase()
        val eng = state.selectedEngine
        state.games.filter { game ->
            val engineMatched = eng == null || game.engine.equals(eng, ignoreCase = true)
            val queryMatched = q.isEmpty() ||
                game.title.lowercase().contains(q) ||
                game.tagline.lowercase().contains(q) ||
                game.aliases.any { it.lowercase().contains(q) } ||
                game.tags.any { it.lowercase().contains(q) }
            engineMatched && queryMatched
        }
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
                        onClick = { viewModel.refreshRemote(checkUpdate = true) },
                    )
                    TopBarIcon(
                        painter = painterResource(R.drawable.ic_web_link),
                        contentDescription = stringResource(R.string.discover_source_settings_cd),
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = viewModel::openSourceDialog,
                    )
                }
            },
            underTitle = {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    AppSearchField(
                        query = state.searchQuery,
                        onQueryChange = viewModel::onSearchQueryChanged,
                        iconContentDescription = stringResource(R.string.discover_search_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (engines.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            EngineFilterPill(
                                label = stringResource(R.string.discover_filter_all),
                                selected = state.selectedEngine == null,
                                onClick = { viewModel.onEngineSelected(null) },
                            )
                            engines.forEach { eng ->
                                EngineFilterPill(
                                    label = eng,
                                    selected = state.selectedEngine == eng,
                                    onClick = {
                                        viewModel.onEngineSelected(if (state.selectedEngine == eng) null else eng)
                                    },
                                )
                            }
                        }
                    }
                }
            },
        )

        val bottomPadding = glassNavBottomInset() + 16.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = bottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.inboxCandidates.isNotEmpty()) {
                item(key = "inbox_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.discover_inbox_section_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = PageTextColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.discover_inbox_pick_btn),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { pkgPickerLauncher.launch(arrayOf("*/*")) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                items(state.inboxCandidates, key = { "inbox_${it.filePath}" }) { candidate ->
                    InboxCandidateCard(
                        candidate = candidate,
                        onInstall = { viewModel.installCandidate(candidate) },
                    )
                }
            }

            if (state.loading) {
                item(key = "loading_indicator") {
                    MotionLinearProgressIndicator(
                        progress = null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            val catalogError = state.catalogError
            if (catalogError != null) {
                item(key = "catalog_error") {
                    DiscoverBannerCard(
                        title = catalogError,
                        subtitle = state.effectiveBaseUrl,
                    )
                }
            }

            if (state.effectiveBaseUrl.isBlank() && state.games.isEmpty()) {
                item(key = "not_configured") {
                    DiscoverEmptyCard(
                        title = stringResource(R.string.discover_not_configured_title),
                        subtitle = stringResource(R.string.discover_not_configured_desc),
                        actionText = stringResource(R.string.discover_config_source_btn),
                        onAction = viewModel::openSourceDialog,
                    )
                }
            } else if (!state.loading && filteredGames.isEmpty()) {
                item(key = "empty_list") {
                    DiscoverBannerCard(
                        title = stringResource(R.string.discover_empty_list),
                        subtitle = "",
                    )
                }
            } else {
                items(filteredGames, key = { it.id }) { game ->
                    CatalogGameCard(
                        game = game,
                        baseUrl = state.effectiveBaseUrl,
                        onClick = { viewModel.openDetail(game) },
                    )
                }
            }

            item(key = "nav_spacer") {
                Spacer(Modifier.navigationBarsPadding())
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
private fun EngineFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else if (AppThemeColors.isGlass) {
        GlassPanel
    } else {
        NavWhite
    }
    val fgColor = if (selected) MaterialTheme.colorScheme.onPrimary else TextColor
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .glassBorder(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fgColor,
        )
    }
}

@Composable
private fun InboxCandidateCard(
    candidate: InboxCandidate,
    onInstall: () -> Unit,
) {
    val displayTitle = candidate.matchedGame?.title ?: candidate.fileName
    val ready = candidate.status == InboxCandidateStatus.READY || candidate.status == InboxCandidateStatus.INSTALLED
    ThemedSurfaceCard(onClick = if (ready) onInstall else null) {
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
                    style = MaterialTheme.typography.titleSmall,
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
                    style = MaterialTheme.typography.bodySmall,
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
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogGameCard(
    game: CatalogGame,
    baseUrl: String,
    onClick: () -> Unit,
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

    ThemedSurfaceCard(onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 96.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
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
                        text = game.engine.ifBlank { game.title.take(1) },
                        style = MaterialTheme.typography.labelMedium,
                        color = PageSecondaryTextColor,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (game.tagline.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = game.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = PageSecondaryTextColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TagChipText(game.engine)
                    TagChipText(game.size.ifBlank { ByteFormats.formatBinarySize(game.sizeBytes) })
                }
            }
        }
    }
}

@Composable
private fun TagChipText(label: String) {
    if (label.isBlank()) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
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
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PageSecondaryTextColor)
            }
        }
    }
}

@Composable
private fun DiscoverEmptyCard(
    title: String,
    subtitle: String,
    actionText: String,
    onAction: () -> Unit,
) {
    ThemedSurfaceCard(onClick = onAction) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PageSecondaryTextColor)
            Spacer(Modifier.height(12.dp))
            Text(
                text = actionText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

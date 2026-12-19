package com.tyranor.next.ui.discover

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogArticleBlock
import com.tyranor.next.core.catalog.CatalogCoverCache
import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.catalog.CatalogGameDetail
import com.tyranor.next.core.catalog.CatalogLink
import com.tyranor.next.core.catalog.CatalogPreferences
import com.tyranor.next.core.catalog.CatalogRepository
import com.tyranor.next.core.catalog.DetailFetchResult
import com.tyranor.next.core.pkg.GalPkgInboxScanner
import com.tyranor.next.core.pkg.GalPkgInstaller
import com.tyranor.next.theme.AppComponentShape
import com.tyranor.next.theme.AppThemeColors
import com.tyranor.next.theme.DialogItemSurface
import com.tyranor.next.theme.GlassPanel
import com.tyranor.next.theme.NavWhite
import com.tyranor.next.theme.PageGrey
import com.tyranor.next.theme.PageSecondaryTextColor
import com.tyranor.next.theme.TextColor
import com.tyranor.next.theme.glassBorder
import com.tyranor.next.ui.common.AppSecondaryTopBar
import com.tyranor.next.ui.common.ByteFormats
import com.tyranor.next.ui.common.MotionLinearProgressIndicator
import com.tyranor.next.ui.common.notice.AppNotice
import com.tyranor.next.ui.common.page.AppPage
import com.tyranor.next.ui.common.page.rememberPagePush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 独立详情页与「找游戏」主大厅之间的轻量导航回传通道。
 * 保持与同窗口页栈 [AppPage.DiscoverDetail] 解耦，支持进程重建后按 gameId 独立恢复。
 */
internal object DiscoverPageBridge {
    val pendingFilter = MutableStateFlow<((DiscoverFilterState) -> DiscoverFilterState)?>(null)
    val pendingOpenInstalled = MutableStateFlow(false)
}

/**
 * 游戏详情独立页 —— 严格对齐网站手机端 `/games/[slug]/` 布局顺序与信息结构：
 * Hero（居中海报 + 信息 + 芯片 + 标签 + 操作）→ 关于这款游戏 → 收录内容 → 画面预览（整幅竖排 16:9 + 灯箱）
 * → 使用说明（3 步）→ 资料速览（键值表）→ 获取资源面板（网盘切换 + 提取码/解压码卡片 + 主按钮）→ 你可能还想玩。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverDetailScreen(gameId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val pushPage = rememberPagePush()

    val baseUrl = remember { CatalogPreferences.getEffectiveBaseUrl(context) }
    val payload = remember(gameId) { CatalogRepository.loadCachedCatalog(context) }
    val allGames = payload?.games.orEmpty()
    val dictionaries = payload?.dictionaries ?: CatalogDictionaries()
    val game = remember(allGames, gameId) { allGames.firstOrNull { it.id == gameId } }

    var detail by remember(gameId) { mutableStateOf<CatalogGameDetail?>(null) }
    var detailLoading by remember(gameId) { mutableStateOf(true) }
    var detailFailed by remember(gameId) { mutableStateOf(false) }
    var retryToken by remember(gameId) { mutableIntStateOf(0) }
    var resourceSectionY by remember(gameId) { mutableIntStateOf(0) }
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }

    val isInstalled by produceState(initialValue = false, key1 = game?.id, key2 = game?.directInstall) {
        val current = game
        value = if (current == null || !current.directInstall) {
            false
        } else {
            withContext(Dispatchers.IO) {
                GalPkgInboxScanner.sanitizeFolderName(current.id) in GalPkgInstaller.listInstalledFolderNames(context)
            }
        }
    }

    LaunchedEffect(gameId, game?.updatedAt, retryToken) {
        detailLoading = true
        detailFailed = false
        val result = CatalogRepository.fetchGameDetail(
            context = context,
            gameId = gameId,
            expectedUpdatedAt = game?.updatedAt.orEmpty(),
        )
        when (result) {
            is DetailFetchResult.Success -> {
                detail = result.detail
                detailLoading = false
                detailFailed = false
            }
            is DetailFetchResult.Failure -> {
                detailLoading = false
                detailFailed = true
            }
        }
    }

    fun applyFilterAndPop(transform: (DiscoverFilterState) -> DiscoverFilterState) {
        DiscoverPageBridge.pendingFilter.value = transform
        backDispatcher?.onBackPressed()
    }

    if (game == null) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppSecondaryTopBar(title = stringResource(R.string.discover_title))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.discover_detail_missing_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextColor,
                )
                Text(
                    text = stringResource(R.string.discover_detail_missing_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PageSecondaryTextColor,
                )
            }
        }
        return
    }

    val surfaceBg = if (AppThemeColors.isMilkGlass) DialogItemSurface else NavWhite
    val coverUrl = remember(game.coverUrl, baseUrl) { game.resolveCoverUrl(baseUrl) }
    val backdropBitmap by produceState<ImageBitmap?>(
        initialValue = CatalogCoverCache.getMemoryCached(coverUrl)?.asImageBitmap(),
        key1 = coverUrl,
    ) {
        if (coverUrl.startsWith("http://") || coverUrl.startsWith("https://")) {
            value = CatalogCoverCache.loadBitmap(context, coverUrl)?.asImageBitmap()
        }
    }

    val screenshotUrls = remember(detail?.screenshots, baseUrl) {
        detail?.screenshots.orEmpty().map { CatalogGame.resolveStaticUrl(it, baseUrl) }.filter { it.isNotBlank() }
    }
    val inlineImageUrls = remember(detail?.body, baseUrl) {
        detail?.body.orEmpty()
            .filterIsInstance<CatalogArticleBlock.Image>()
            .map { CatalogGame.resolveStaticUrl(it.url, baseUrl) }
            .filter { it.isNotBlank() }
    }
    val lightboxUrls = remember(inlineImageUrls, screenshotUrls) { inlineImageUrls + screenshotUrls }

    val relatedGames = remember(detail?.relatedIds, allGames, game.id) {
        val ids = detail?.relatedIds.orEmpty()
        if (ids.isEmpty()) emptyList()
        else ids.mapNotNull { id -> allGames.firstOrNull { it.id == id && it.id != game.id } }
    }

    val catName = game.category.takeIf { it.isNotBlank() }?.let { dictionaries.categoryName(it) }
    val languageLabels = game.language.map { dictionaries.languageName(it) }
    val sizeLabel = game.size.ifBlank { ByteFormats.formatBinarySize(game.sizeBytes) }
    val providerNames = game.links.map { link ->
        providerDisplayName(link.provider)
    }.distinct()

    Box(modifier = Modifier.fillMaxSize()) {
        val bgBmp = backdropBitmap
        if (bgBmp != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
            ) {
                Image(
                    bitmap = bgBmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.24f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.6f to Color.Transparent,
                                1f to PageGrey.copy(alpha = 0.9f),
                            ),
                        ),
                )
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            AppSecondaryTopBar(title = game.title)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // ===== 1. Hero（居中大海报 + 信息 + 芯片 + 标签 + 操作）=====
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CatalogCoverBox(
                        game = game,
                        baseUrl = baseUrl,
                        showEngineBadge = false,
                        modifier = Modifier
                            .width(196.dp)
                            .aspectRatio(3f / 4f)
                            .clip(AppComponentShape)
                            .glassBorder(AppComponentShape),
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val metaLine = listOfNotNull(
                            game.platforms.takeIf { it.isNotEmpty() }?.joinToString(" / "),
                            catName,
                            game.releaseYear.takeIf { it > 0 }?.toString(),
                        ).joinToString(" · ")
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Text(
                            text = game.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextColor,
                            textAlign = TextAlign.Center,
                        )
                        if (game.en.isNotBlank()) {
                            Text(
                                text = game.en,
                                style = MaterialTheme.typography.bodySmall,
                                color = PageSecondaryTextColor,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (game.tagline.isNotBlank()) {
                            Text(
                                text = game.tagline,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextColor.copy(alpha = 0.88f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (game.version.isNotBlank()) StaticMetaPill(game.version)
                        StaticMetaPill(sizeLabel)
                        if (game.updatedAt.isNotBlank()) {
                            StaticMetaPill(
                                label = stringResource(R.string.discover_meta_updated, game.updatedAt),
                                accented = true,
                            )
                        }
                        if (game.developer.isNotBlank()) {
                            SheetFilterPill(
                                label = stringResource(R.string.discover_chip_developer, game.developer),
                                selected = false,
                                onClick = { applyFilterAndPop { it.copy(developer = game.developer) } },
                            )
                        }
                        if (game.series.isNotBlank()) {
                            SheetFilterPill(
                                label = stringResource(R.string.discover_chip_series, game.series),
                                selected = false,
                                onClick = { applyFilterAndPop { it.copy(series = game.series) } },
                            )
                        }
                        if (game.directInstall && game.engine.isNotBlank()) {
                            SheetFilterPill(
                                label = stringResource(R.string.discover_badge_direct_engine, game.engine),
                                selected = true,
                                onClick = { applyFilterAndPop { it.copy(engine = game.engine) } },
                            )
                        }
                    }

                    if (game.tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            game.tags.forEach { slug ->
                                Text(
                                    text = "#${dictionaries.tagName(slug)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PageSecondaryTextColor,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { applyFilterAndPop { it.copy(tags = setOf(slug)) } }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DetailCtaPill(
                            label = stringResource(R.string.discover_detail_get_resources),
                            primary = true,
                            onClick = {
                                scope.launch { scrollState.animateScrollTo(resourceSectionY) }
                            },
                        )
                        if (isInstalled) {
                            DetailCtaPill(
                                label = stringResource(R.string.discover_detail_open_installed),
                                primary = false,
                                onClick = {
                                    DiscoverPageBridge.pendingOpenInstalled.value = true
                                    backDispatcher?.onBackPressed()
                                },
                            )
                        } else if (catName != null) {
                            DetailCtaPill(
                                label = stringResource(R.string.discover_detail_more_category, catName),
                                primary = false,
                                onClick = { applyFilterAndPop { it.copy(category = game.category) } },
                            )
                        }
                    }
                }

                // ===== 2. 关于这款游戏 =====
                DetailSectionCard(title = stringResource(R.string.discover_detail_about_title)) {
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
                    } else if (detailFailed && detail == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.discover_detail_load_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = PageSecondaryTextColor,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable { retryToken++ }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.discover_retry_btn),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    val blocks = detail?.body.orEmpty()
                    if (blocks.isNotEmpty()) {
                        blocks.forEach { block ->
                            DetailArticleBlockView(
                                block = block,
                                baseUrl = baseUrl,
                                tipBackground = surfaceBg,
                                onImageClick = { url ->
                                    val idx = lightboxUrls.indexOf(url)
                                    if (idx >= 0) lightboxIndex = idx
                                },
                            )
                        }
                    } else if (!detailLoading && game.tagline.isNotBlank()) {
                        Text(
                            text = game.tagline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextColor,
                        )
                    }
                }

                // ===== 3. 收录内容 =====
                val highlights = detail?.highlights.orEmpty()
                if (highlights.isNotEmpty()) {
                    DetailSectionCard(title = stringResource(R.string.discover_detail_highlights_title)) {
                        highlights.forEach { item ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 7.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextColor,
                                )
                            }
                        }
                    }
                }

                // ===== 4. 画面预览（整幅竖排 16:9 卡片 + 点击灯箱放大）=====
                if (screenshotUrls.isNotEmpty()) {
                    DetailSectionCard(title = stringResource(R.string.discover_detail_screens_title)) {
                        screenshotUrls.forEachIndexed { idx, url ->
                            ScreenshotFullCard(
                                url = url,
                                palette = game.palette,
                                contentDescription = stringResource(R.string.discover_detail_image_cd),
                                onClick = { lightboxIndex = inlineImageUrls.size + idx },
                            )
                        }
                        Text(
                            text = stringResource(R.string.discover_detail_screens_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = PageSecondaryTextColor,
                        )
                    }
                }

                // ===== 5. 使用说明（3 步）=====
                DetailSectionCard(title = stringResource(R.string.discover_detail_guide_title)) {
                    GuideStepRow("01", stringResource(R.string.discover_detail_step1_title), stringResource(R.string.discover_detail_step1_desc))
                    GuideStepRow("02", stringResource(R.string.discover_detail_step2_title), stringResource(R.string.discover_detail_step2_desc))
                    GuideStepRow("03", stringResource(R.string.discover_detail_step3_title), stringResource(R.string.discover_detail_step3_desc))
                }

                // ===== 6. 资料速览（键值表）=====
                DetailSectionCard(title = stringResource(R.string.discover_detail_facts_title)) {
                    val facts = buildList {
                        if (game.platforms.isNotEmpty()) add(stringResource(R.string.discover_detail_fact_platform) to game.platforms.joinToString(" / "))
                        if (catName != null) add(stringResource(R.string.discover_detail_fact_category) to catName)
                        if (game.engine.isNotBlank()) add(stringResource(R.string.discover_detail_fact_engine) to game.engine)
                        if (game.version.isNotBlank()) add(stringResource(R.string.discover_detail_fact_version) to game.version)
                        add(stringResource(R.string.discover_detail_fact_size) to sizeLabel)
                        if (game.releaseYear > 0) add(stringResource(R.string.discover_detail_fact_year) to stringResource(R.string.discover_meta_year, game.releaseYear))
                        if (game.updatedAt.isNotBlank()) add(stringResource(R.string.discover_detail_fact_updated) to game.updatedAt)
                        if (game.developer.isNotBlank()) add(stringResource(R.string.discover_detail_fact_developer) to game.developer)
                        if (game.series.isNotBlank()) add(stringResource(R.string.discover_detail_fact_series) to game.series)
                        if (languageLabels.isNotEmpty()) add(stringResource(R.string.discover_detail_fact_language) to languageLabels.joinToString(" / "))
                        if (providerNames.isNotEmpty()) add(stringResource(R.string.discover_detail_fact_providers) to providerNames.joinToString(" / "))
                    }
                    facts.forEachIndexed { index, (label, value) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = PageSecondaryTextColor,
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = TextColor,
                                textAlign = TextAlign.End,
                                modifier = Modifier.padding(start = 16.dp),
                            )
                        }
                        if (index < facts.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = PageSecondaryTextColor.copy(alpha = 0.16f),
                            )
                        }
                    }
                }

                // ===== 7. 获取资源面板（网盘切换 + 提取码/解压码 + CTA）=====
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            resourceSectionY = coords.positionInParent().y.toInt()
                        },
                ) {
                    ResourcePanelCard(
                        game = game,
                        baseUrl = baseUrl,
                    )
                }

                // ===== 8. 你可能还想玩（双列网格，复用大厅卡片）=====
                if (relatedGames.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.discover_detail_related_heading),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextColor,
                                )
                                Text(
                                    text = stringResource(R.string.discover_detail_related_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PageSecondaryTextColor,
                                )
                            }
                            Text(
                                text = stringResource(R.string.discover_detail_view_all),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { backDispatcher?.onBackPressed() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        relatedGames.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { related ->
                                    CatalogGameCard(
                                        game = related,
                                        baseUrl = baseUrl,
                                        dictionaries = dictionaries,
                                        isInstalled = false,
                                        onClick = { pushPage(AppPage.DiscoverDetail(related.id)) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                Spacer(Modifier.navigationBarsPadding().height(20.dp))
            }
        }
    }

    val currentIdx = lightboxIndex
    if (currentIdx != null && lightboxUrls.isNotEmpty()) {
        GalleryLightboxDialog(
            urls = lightboxUrls,
            initialIndex = currentIdx.coerceIn(0, lightboxUrls.lastIndex),
            onDismiss = { lightboxIndex = null },
        )
    }
}

@Composable
private fun DetailSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    ThemedSurfaceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextColor,
            )
            content()
        }
    }
}

@Composable
private fun DetailCtaPill(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    val bg = if (primary) MaterialTheme.colorScheme.primary else (if (AppThemeColors.isGlass) GlassPanel else NavWhite)
    val fg = if (primary) Color.White else TextColor
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .then(if (!primary) Modifier.glassBorder(shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun StaticMetaPill(
    label: String,
    accented: Boolean = false,
) {
    val shape = RoundedCornerShape(999.dp)
    val bg = if (accented) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else if (AppThemeColors.isGlass) {
        GlassPanel
    } else {
        NavWhite
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .glassBorder(shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (accented) MaterialTheme.colorScheme.primary else PageSecondaryTextColor,
            fontWeight = if (accented) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun GuideStepRow(
    num: String,
    title: String,
    desc: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = num,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextColor,
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = PageSecondaryTextColor,
            )
        }
    }
}

@Composable
private fun ResourcePanelCard(
    game: CatalogGame,
    baseUrl: String,
) {
    val context = LocalContext.current
    val sortedLinks = remember(game.links) {
        game.links.sortedByDescending { if (it.isActive) 1 else 0 }
    }
    var selectedIdx by remember(game.id) { mutableIntStateOf(0) }
    var copiedAccess by remember(game.id, selectedIdx) { mutableStateOf(false) }

    val activeLink: CatalogLink? = sortedLinks.getOrNull(selectedIdx)
    val guideTip = stringResource(R.string.discover_detail_guide_tip)
    val webDetailUrl = remember(baseUrl, game.id) {
        if (baseUrl.isBlank()) "" else "${baseUrl.trimEnd('/')}/games/${game.id}/"
    }
    val subBg = if (AppThemeColors.isMilkGlass) DialogItemSurface else PageGrey.copy(alpha = 0.55f)

    ThemedSurfaceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.discover_detail_get_resources),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextColor,
                )
                if (activeLink != null) {
                    val statusColor = if (activeLink.isActive) Color(0xFF2E9E62) else Color(0xFFD9534F)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Text(
                            text = stringResource(
                                if (activeLink.isActive) R.string.discover_detail_link_active
                                else R.string.discover_detail_link_invalid,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.discover_detail_resource_sub),
                style = MaterialTheme.typography.bodySmall,
                color = PageSecondaryTextColor,
            )

            // 直装提示条
            if (game.directInstall && game.engine.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppComponentShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                        .glassBorder(AppComponentShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = stringResource(R.string.discover_badge_direct_engine, game.engine),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = guideTip,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextColor.copy(alpha = 0.85f),
                    )
                }
            }

            // 网盘切换 segmented tab（对齐网页 provider-switch）
            if (sortedLinks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(subBg)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    sortedLinks.forEachIndexed { idx, link ->
                        val selected = idx == selectedIdx
                        val label = providerDisplayName(link.provider)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .clickable { selectedIdx = idx }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else TextColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // 提取码 + 解压码双列卡片
            if (activeLink != null) {
                val accessCode = activeLink.code.trim()
                val codeCopiedToast = stringResource(R.string.discover_baidu_code_copied, accessCode)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CodeTile(
                        label = stringResource(R.string.discover_detail_code_access),
                        value = accessCode.ifBlank { stringResource(R.string.discover_detail_code_empty) },
                        hint = if (copiedAccess) {
                            stringResource(R.string.discover_detail_code_copied)
                        } else if (accessCode.isNotBlank()) {
                            stringResource(R.string.discover_detail_code_tap_copy)
                        } else {
                            ""
                        },
                        highlighted = copiedAccess,
                        background = subBg,
                        modifier = Modifier.weight(1f),
                        onClick = if (accessCode.isNotBlank()) {
                            {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("code", accessCode))
                                copiedAccess = true
                                AppNotice.makeText(context, codeCopiedToast, Toast.LENGTH_SHORT).show()
                            }
                        } else null,
                    )
                    CodeTile(
                        label = stringResource(R.string.discover_detail_code_unzip),
                        value = stringResource(R.string.discover_detail_code_web_value),
                        hint = stringResource(R.string.discover_detail_code_web_hint),
                        highlighted = false,
                        background = subBg,
                        modifier = Modifier.weight(1f),
                        onClick = if (webDetailUrl.isNotBlank()) {
                            { openExternalDriveLink(context, webDetailUrl, null) }
                        } else null,
                    )
                }

                Text(
                    text = stringResource(R.string.discover_detail_code_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = PageSecondaryTextColor,
                )

                val activeLabel = providerDisplayName(activeLink.provider)
                val ctaShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ctaShape)
                        .background(
                            if (activeLink.isActive) MaterialTheme.colorScheme.primary
                            else PageSecondaryTextColor.copy(alpha = 0.2f),
                        )
                        .then(
                            if (activeLink.isActive) {
                                Modifier.clickable {
                                    AppNotice.makeText(context, guideTip, Toast.LENGTH_LONG).show()
                                    openExternalDriveLink(
                                        context = context,
                                        url = activeLink.url,
                                        extractCode = accessCode.takeIf { it.isNotBlank() },
                                    )
                                }
                            } else Modifier,
                        )
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (activeLink.isActive) {
                            stringResource(R.string.discover_detail_go_provider, activeLabel)
                        } else {
                            stringResource(R.string.discover_link_invalid)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (activeLink.isActive) Color.White else PageSecondaryTextColor,
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = PageSecondaryTextColor.copy(alpha = 0.16f),
            )
            Text(
                text = stringResource(R.string.discover_detail_resource_foot, game.updatedAt, sortedLinks.size),
                style = MaterialTheme.typography.labelSmall,
                color = PageSecondaryTextColor,
            )
        }
    }
}

@Composable
private fun CodeTile(
    label: String,
    value: String,
    hint: String,
    highlighted: Boolean,
    background: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else background)
            .glassBorder(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = PageSecondaryTextColor,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (highlighted) MaterialTheme.colorScheme.primary else TextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (hint.isNotBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) MaterialTheme.colorScheme.primary else PageSecondaryTextColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun providerDisplayName(provider: String): String = when (provider.lowercase()) {
    "quark" -> stringResource(R.string.discover_btn_quark)
    "baidu" -> stringResource(R.string.discover_btn_baidu)
    else -> provider
}

@Composable
private fun ScreenshotFullCard(
    url: String,
    palette: com.tyranor.next.core.catalog.CatalogPalette,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = CatalogCoverCache.getMemoryCached(url)?.asImageBitmap(),
        key1 = url,
    ) {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            value = CatalogCoverCache.loadBitmap(context, url)?.asImageBitmap()
        }
    }
    val fallbackPrimary = MaterialTheme.colorScheme.primary
    val bgStart = remember(palette.bg, fallbackPrimary) {
        runCatching { Color(android.graphics.Color.parseColor(palette.bg)) }.getOrDefault(fallbackPrimary.copy(alpha = 0.65f))
    }
    val bgEnd = remember(palette.a, fallbackPrimary) {
        runCatching { Color(android.graphics.Color.parseColor(palette.a)) }.getOrDefault(fallbackPrimary.copy(alpha = 0.35f))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(AppComponentShape)
            .background(Brush.linearGradient(listOf(bgStart, bgEnd)))
            .glassBorder(AppComponentShape)
            .clickable(onClick = onClick),
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_game_search),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun DetailArticleBlockView(
    block: CatalogArticleBlock,
    baseUrl: String,
    tipBackground: Color,
    onImageClick: (String) -> Unit,
) {
    when (block) {
        is CatalogArticleBlock.Heading -> {
            Text(
                text = block.text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextColor,
            )
        }
        is CatalogArticleBlock.Text -> {
            Text(
                text = block.text,
                style = MaterialTheme.typography.bodyMedium,
                color = TextColor.copy(alpha = 0.92f),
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
                            .clip(AppComponentShape)
                            .clickable { onImageClick(resolvedUrl) },
                    )
                    if (block.caption.isNotBlank()) {
                        Text(
                            text = block.caption,
                            style = MaterialTheme.typography.bodySmall,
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

@Composable
private fun GalleryLightboxDialog(
    urls: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var index by remember(urls, initialIndex) { mutableIntStateOf(initialIndex) }
    val currentUrl = urls[index]
    val bitmap by produceState<ImageBitmap?>(
        initialValue = CatalogCoverCache.getMemoryCached(currentUrl)?.asImageBitmap(),
        key1 = currentUrl,
    ) {
        if (currentUrl.startsWith("http://") || currentUrl.startsWith("https://")) {
            value = CatalogCoverCache.loadBitmap(context, currentUrl)?.asImageBitmap()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp, start = 20.dp, end = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.discover_detail_lightbox_counter, index + 1, urls.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.88f),
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_share_preview_close),
                        contentDescription = stringResource(R.string.discover_detail_fullscreen_cd),
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 96.dp),
                contentAlignment = Alignment.Center,
            ) {
                val loaded = bitmap
                if (loaded != null) {
                    Image(
                        bitmap = loaded,
                        contentDescription = stringResource(R.string.discover_detail_image_cd),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    MotionLinearProgressIndicator(
                        progress = null,
                        modifier = Modifier.width(180.dp),
                    )
                }
            }

            if (urls.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.18f))
                            .clickable { index = (index - 1 + urls.size) % urls.size }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.discover_detail_lightbox_prev),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.18f))
                            .clickable { index = (index + 1) % urls.size }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.discover_detail_lightbox_next),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

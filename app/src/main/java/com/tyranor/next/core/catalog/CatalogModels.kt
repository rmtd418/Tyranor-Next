package com.tyranor.next.core.catalog

/** 云端游戏条目的单个网盘分享链接。 */
data class CatalogLink(
    val provider: String,
    val url: String,
    val code: String,
    val status: String,
) {
    val isActive: Boolean
        get() = status.equals("active", ignoreCase = true) && url.isNotBlank()
}

/** 游戏卡片占位配色（无真实位图封面时用于绘制渐变封面）。 */
data class CatalogPalette(
    val bg: String = "",
    val a: String = "",
    val b: String = "",
    val c: String = "",
)

/** 顶层字典项（分类 / 标签 / 语言），避免在每个游戏条目内重复传输中文名。 */
data class CatalogDictionaryItem(
    val slug: String,
    val name: String,
    val group: String = "",
)

data class CatalogDictionaries(
    val categories: List<CatalogDictionaryItem> = emptyList(),
    val tags: List<CatalogDictionaryItem> = emptyList(),
    val languages: List<CatalogDictionaryItem> = emptyList(),
) {
    private val categoryMap = categories.associateBy { it.slug }
    private val tagMap = tags.associateBy { it.slug }
    private val languageMap = languages.associateBy { it.slug }

    fun categoryName(slug: String): String = categoryMap[slug]?.name ?: slug

    fun tagName(slug: String): String = tagMap[slug]?.name ?: slug

    fun tagGroup(slug: String): String = tagMap[slug]?.group.orEmpty()

    fun languageName(slug: String): String = languageMap[slug]?.name ?: slug
}

/** `app-games.json` v2 中的单个可直装游戏条目。 */
data class CatalogGame(
    val id: String,
    val pkgId: String,
    val fileName: String,
    val title: String,
    val en: String = "",
    val tagline: String,
    val category: String = "",
    val platforms: List<String> = emptyList(),
    val directInstall: Boolean = true,
    val coverUrl: String,
    val palette: CatalogPalette = CatalogPalette(),
    val size: String,
    val sizeBytes: Long,
    val engine: String,
    val tags: List<String>,
    val aliases: List<String>,
    val language: List<String> = emptyList(),
    val developer: String = "",
    val series: String = "",
    val version: String = "",
    val releaseYear: Int = 0,
    val sha256: String,
    val updatedAt: String,
    val detailVersion: String = "",
    val links: List<CatalogLink>,
) {
    fun resolveCoverUrl(baseUrl: String): String = resolveStaticUrl(coverUrl, baseUrl)

    companion object {
        fun resolveStaticUrl(rawUrl: String, baseUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
            if (baseUrl.isBlank()) return ""
            val normalizedBase = baseUrl.trimEnd('/')
            val normalizedPath = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            return "$normalizedBase$normalizedPath"
        }
    }
}

data class CatalogPayload(
    val schemaVersion: Int,
    val catalogVersion: String = "",
    val generatedAt: String,
    val dictionaries: CatalogDictionaries = CatalogDictionaries(),
    val games: List<CatalogGame>,
)

/** `/data/app-games/<id>.json` 中的结构化图文混排正文块。 */
sealed interface CatalogArticleBlock {
    data class Heading(val text: String) : CatalogArticleBlock
    data class Text(val text: String) : CatalogArticleBlock
    data class BulletList(val items: List<String>) : CatalogArticleBlock
    data class Image(val url: String, val caption: String = "") : CatalogArticleBlock
    data class Tip(val text: String) : CatalogArticleBlock
    data object Divider : CatalogArticleBlock
}

data class CatalogGameDetail(
    val schemaVersion: Int,
    val id: String,
    val updatedAt: String,
    val detailVersion: String = "",
    val highlights: List<String>,
    val screenshots: List<String> = emptyList(),
    val relatedIds: List<String> = emptyList(),
    val body: List<CatalogArticleBlock>,
)

data class RemoteUpdateConfig(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val minSupportedVersionCode: Int,
    val changelog: String,
    val quarkUrl: String,
    val baiduUrl: String,
    val baiduPwd: String,
    val directApkUrl: String,
)

data class RemoteNoticeConfig(
    val id: String,
    val enabled: Boolean,
    val title: String,
    val message: String,
    val dismissible: Boolean = true,
    val actionText: String = "",
    val actionUrl: String = "",
    val actionCode: String = "",
    val minVersionCode: Int = 0,
    val maxVersionCode: Int = 0,
)

data class RemoteAppConfig(
    val schemaVersion: Int,
    val catalogVersion: String = "",
    val catalogBaseUrl: String = "",
    val backupBaseUrls: List<String> = emptyList(),
    val update: RemoteUpdateConfig,
    val scanPaths: List<String>,
    val notice: RemoteNoticeConfig,
)

enum class CatalogErrorCode {
    NOT_CONFIGURED,
    NETWORK_ERROR,
    HTTP_ERROR,
    PARSE_ERROR,
}

sealed interface CatalogFetchResult {
    data class Success(val payload: CatalogPayload, val fromCache: Boolean) : CatalogFetchResult
    data class Failure(val code: CatalogErrorCode, val httpStatus: Int = 0) : CatalogFetchResult
}

sealed interface DetailFetchResult {
    data class Success(val detail: CatalogGameDetail, val fromCache: Boolean) : DetailFetchResult
    data class Failure(val code: CatalogErrorCode, val httpStatus: Int = 0) : DetailFetchResult
}

sealed interface ConfigFetchResult {
    data class Success(val config: RemoteAppConfig) : ConfigFetchResult
    data class Failure(val code: CatalogErrorCode, val httpStatus: Int = 0) : ConfigFetchResult
}

sealed interface UpdateDecision {
    data object UpToDate : UpdateDecision
    data class Recommended(val config: RemoteUpdateConfig) : UpdateDecision
    data class Forced(val config: RemoteUpdateConfig) : UpdateDecision
}

sealed interface NoticeDecision {
    data object None : NoticeDecision
    data class Show(val config: RemoteNoticeConfig) : NoticeDecision
}

data class CatalogErrorState(
    val code: CatalogErrorCode,
    val httpStatus: Int = 0,
)

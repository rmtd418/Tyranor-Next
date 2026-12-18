package com.tyranor.next.core.catalog

/** 云端游戏条目的单个网盘分享链接。 */
data class CatalogLink(
    val provider: String,
    val url: String,
    val code: String,
    val status: String,
    val note: String = "",
) {
    val isActive: Boolean
        get() = status.equals("active", ignoreCase = true) && url.isNotBlank()
}

/** `app-games.json` 中的单个可直装游戏条目。 */
data class CatalogGame(
    val id: String,
    val pkgId: String,
    val fileName: String,
    val title: String,
    val tagline: String,
    val coverUrl: String,
    val size: String,
    val sizeBytes: Long,
    val engine: String,
    val tags: List<String>,
    val aliases: List<String>,
    val unzipCode: String,
    val sha256: String,
    val updatedAt: String,
    val links: List<CatalogLink>,
) {
    fun resolveCoverUrl(baseUrl: String): String {
        if (coverUrl.startsWith("http://") || coverUrl.startsWith("https://")) return coverUrl
        if (coverUrl.isBlank() || baseUrl.isBlank()) return coverUrl
        val normalizedBase = baseUrl.trimEnd('/')
        val normalizedPath = if (coverUrl.startsWith("/")) coverUrl else "/$coverUrl"
        return "$normalizedBase$normalizedPath"
    }
}

data class CatalogPayload(
    val schemaVersion: Int,
    val generatedAt: String,
    val games: List<CatalogGame>,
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
)

data class RemoteAppConfig(
    val schemaVersion: Int,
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

sealed interface ConfigFetchResult {
    data class Success(val config: RemoteAppConfig) : ConfigFetchResult
    data class Failure(val code: CatalogErrorCode, val httpStatus: Int = 0) : ConfigFetchResult
}

sealed interface UpdateDecision {
    data object UpToDate : UpdateDecision
    data class Recommended(val config: RemoteUpdateConfig) : UpdateDecision
    data class Forced(val config: RemoteUpdateConfig) : UpdateDecision
}

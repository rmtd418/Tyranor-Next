package com.tyranor.next.core.catalog

import android.content.Context
import android.util.Log
import com.tyranor.next.core.diagnostics.AppDiagnosticOperation
import com.tyranor.next.core.diagnostics.AppDiagnostics
import com.tyranor.next.core.net.MAX_JSON_CHARS
import com.tyranor.next.core.net.readTextCapped
import com.tyranor.next.core.net.sanitizeUrlForLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 静态云端目录（`app-games.json`）、单游戏图文详情（`app-games/<id>.json`）与配置（`app-config.json`）仓库。
 */
internal object CatalogRepository {
    private const val TAG = "CatalogRepository"
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 8000
    private const val PATH_GAMES = "/data/app-games.json"
    private const val PATH_CONFIG = "/data/app-config.json"
    private const val PATH_DETAIL_PREFIX = "/data/app-games/"

    fun loadCachedCatalog(context: Context): CatalogPayload? {
        val raw = CatalogPreferences.getCachedCatalogJson(context) ?: return null
        return runCatching { parseCatalogJson(raw) }.getOrNull()
    }

    fun loadCachedConfig(context: Context): RemoteAppConfig? {
        val raw = CatalogPreferences.getCachedConfigJson(context) ?: return null
        return runCatching { parseAppConfigJson(raw) }.getOrNull()
    }

    fun loadCachedScanPaths(context: Context): List<String> {
        val parsed = loadCachedConfig(context) ?: return CatalogPreferences.DEFAULT_SCAN_PATHS
        return parsed.scanPaths.ifEmpty { CatalogPreferences.DEFAULT_SCAN_PATHS }
    }

    private fun candidateBaseUrls(context: Context): List<String> {
        val primary = CatalogPreferences.getEffectiveBaseUrl(context)
        if (primary.isEmpty()) return emptyList()
        val backups = loadCachedConfig(context)?.backupBaseUrls
            ?.map(CatalogPreferences::normalizeBaseUrl)
            ?.filter { it.isNotEmpty() && it != primary }
            .orEmpty()
        return buildList {
            add(primary)
            addAll(backups)
        }.distinct()
    }

    suspend fun fetchCatalog(context: Context): CatalogFetchResult = withContext(Dispatchers.IO) {
        val bases = candidateBaseUrls(context)
        if (bases.isEmpty()) return@withContext CatalogFetchResult.Failure(CatalogErrorCode.NOT_CONFIGURED)
        val rawResult = fetchAcrossBases(bases, PATH_GAMES)
        when (rawResult) {
            is RawFetchResult.Ok -> {
                val parsed = runCatching { parseCatalogJson(rawResult.body) }.getOrNull()
                    ?: run {
                        AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CATALOG_FETCH", "PARSE_ERROR", warning = true)
                        return@withContext CatalogFetchResult.Failure(CatalogErrorCode.PARSE_ERROR)
                    }
                CatalogPreferences.saveCachedCatalogJson(context, rawResult.body)
                CatalogFetchResult.Success(parsed, fromCache = false)
            }
            is RawFetchResult.HttpError -> {
                AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CATALOG_FETCH", "HTTP_ERROR", status = rawResult.status, warning = true)
                CatalogFetchResult.Failure(CatalogErrorCode.HTTP_ERROR, rawResult.status)
            }
            RawFetchResult.NetworkError -> {
                AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CATALOG_FETCH", "NETWORK_ERROR", warning = true)
                CatalogFetchResult.Failure(CatalogErrorCode.NETWORK_ERROR)
            }
        }
    }

    suspend fun fetchAppConfig(context: Context): ConfigFetchResult = withContext(Dispatchers.IO) {
        val bases = candidateBaseUrls(context)
        if (bases.isEmpty()) return@withContext ConfigFetchResult.Failure(CatalogErrorCode.NOT_CONFIGURED)
        val rawResult = fetchAcrossBases(bases, PATH_CONFIG)
        when (rawResult) {
            is RawFetchResult.Ok -> {
                val parsed = runCatching { parseAppConfigJson(rawResult.body) }.getOrNull()
                    ?: run {
                        AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CONFIG_FETCH", "PARSE_ERROR", warning = true)
                        return@withContext ConfigFetchResult.Failure(CatalogErrorCode.PARSE_ERROR)
                    }
                CatalogPreferences.saveCachedConfigJson(context, rawResult.body)
                if (parsed.catalogBaseUrl.isNotBlank() && CatalogPreferences.getOverrideBaseUrl(context).isEmpty()) {
                    CatalogPreferences.saveMigratedBaseUrl(context, parsed.catalogBaseUrl)
                }
                ConfigFetchResult.Success(parsed)
            }
            is RawFetchResult.HttpError -> {
                AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CONFIG_FETCH", "HTTP_ERROR", status = rawResult.status, warning = true)
                ConfigFetchResult.Failure(CatalogErrorCode.HTTP_ERROR, rawResult.status)
            }
            RawFetchResult.NetworkError -> {
                AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CONFIG_FETCH", "NETWORK_ERROR", warning = true)
                ConfigFetchResult.Failure(CatalogErrorCode.NETWORK_ERROR)
            }
        }
    }

    suspend fun fetchGameDetail(
        context: Context,
        gameId: String,
        expectedUpdatedAt: String,
        expectedDetailVersion: String = "",
    ): DetailFetchResult = withContext(Dispatchers.IO) {
        val cached = CatalogPreferences.getCachedDetailJson(context, gameId)
            ?.let { raw -> runCatching { parseGameDetailJson(raw) }.getOrNull() }
        if (cached != null && shouldUseCachedDetail(cached, expectedUpdatedAt, expectedDetailVersion)) {
            return@withContext DetailFetchResult.Success(cached, fromCache = true)
        }
        val bases = candidateBaseUrls(context)
        if (bases.isEmpty()) {
            return@withContext cached?.let { DetailFetchResult.Success(it, fromCache = true) }
                ?: DetailFetchResult.Failure(CatalogErrorCode.NOT_CONFIGURED)
        }
        val encodedId = java.net.URLEncoder.encode(gameId.trim(), "UTF-8").replace("+", "%20")
        val rawResult = fetchAcrossBases(bases, "$PATH_DETAIL_PREFIX$encodedId.json")
        when (rawResult) {
            is RawFetchResult.Ok -> {
                val parsed = runCatching { parseGameDetailJson(rawResult.body) }.getOrNull()
                    ?: return@withContext cached?.let { DetailFetchResult.Success(it, fromCache = true) }
                        ?: DetailFetchResult.Failure(CatalogErrorCode.PARSE_ERROR)
                CatalogPreferences.saveCachedDetailJson(context, gameId, rawResult.body)
                DetailFetchResult.Success(parsed, fromCache = false)
            }
            is RawFetchResult.HttpError -> {
                cached?.let { DetailFetchResult.Success(it, fromCache = true) }
                    ?: DetailFetchResult.Failure(CatalogErrorCode.HTTP_ERROR, rawResult.status)
            }
            RawFetchResult.NetworkError -> {
                cached?.let { DetailFetchResult.Success(it, fromCache = true) }
                    ?: DetailFetchResult.Failure(CatalogErrorCode.NETWORK_ERROR)
            }
        }
    }

    internal fun shouldUseCachedDetail(
        cached: CatalogGameDetail,
        expectedUpdatedAt: String,
        expectedDetailVersion: String,
    ): Boolean {
        if (expectedDetailVersion.isNotBlank()) {
            return cached.detailVersion == expectedDetailVersion
        }
        return expectedUpdatedAt.isNotBlank() &&
            cached.updatedAt == expectedUpdatedAt &&
            cached.detailVersion.isBlank()
    }

    fun evaluateUpdate(
        currentVersionCode: Int,
        update: RemoteUpdateConfig,
        ignoredVersionCode: Int,
    ): UpdateDecision {
        if (update.minSupportedVersionCode > currentVersionCode) {
            return UpdateDecision.Forced(update)
        }
        if (update.latestVersionCode > currentVersionCode && update.latestVersionCode != ignoredVersionCode) {
            return UpdateDecision.Recommended(update)
        }
        return UpdateDecision.UpToDate
    }

    fun evaluateNotice(
        currentVersionCode: Int,
        notice: RemoteNoticeConfig,
        dismissedNoticeId: String,
    ): NoticeDecision {
        if (!notice.enabled || notice.id.isBlank()) return NoticeDecision.None
        if (notice.title.isBlank() && notice.message.isBlank()) return NoticeDecision.None
        if (notice.minVersionCode > 0 && currentVersionCode < notice.minVersionCode) return NoticeDecision.None
        if (notice.maxVersionCode > 0 && currentVersionCode > notice.maxVersionCode) return NoticeDecision.None
        if (notice.dismissible && notice.id == dismissedNoticeId) return NoticeDecision.None
        return NoticeDecision.Show(notice)
    }

    fun parseCatalogJson(raw: String): CatalogPayload {
        val root = JSONObject(raw)
        val schemaVersion = root.optInt("schemaVersion", 1)
        val catalogVersion = root.optString("catalogVersion", "").trim()
        val generatedAt = root.optString("generatedAt", "")
        val dictsObj = root.optJSONObject("dictionaries")
        val dictionaries = CatalogDictionaries(
            categories = dictsObj?.optJSONArray("categories").toDictList(),
            tags = dictsObj?.optJSONArray("tags").toDictList(),
            languages = dictsObj?.optJSONArray("languages").toDictList(),
        )
        val gamesArray = root.optJSONArray("games") ?: JSONArray()
        val games = ArrayList<CatalogGame>(gamesArray.length())
        for (i in 0 until gamesArray.length()) {
            val item = gamesArray.optJSONObject(i) ?: continue
            val pkgObj = item.optJSONObject("pkg") ?: item
            val id = item.optString("id", "").trim()
            val title = item.optString("title", "").trim()
            val fileName = pkgObj.optString("fileName", item.optString("fileName", "")).trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val directInstall = item.optBoolean("directInstall", fileName.isNotEmpty())
            val platforms = item.optJSONArray("platforms").toStringList()
            val paletteObj = item.optJSONObject("palette")
            val palette = CatalogPalette(
                bg = paletteObj?.optString("bg", "").orEmpty().trim(),
                a = paletteObj?.optString("a", "").orEmpty().trim(),
                b = paletteObj?.optString("b", "").orEmpty().trim(),
                c = paletteObj?.optString("c", "").orEmpty().trim(),
            )
            val linksArr = item.optJSONArray("links") ?: JSONArray()
            val links = ArrayList<CatalogLink>(linksArr.length())
            for (j in 0 until linksArr.length()) {
                val linkObj = linksArr.optJSONObject(j) ?: continue
                links.add(
                    CatalogLink(
                        provider = linkObj.optString("provider", "").trim(),
                        url = linkObj.optString("url", "").trim(),
                        code = linkObj.optString("code", "").trim(),
                        status = linkObj.optString("status", "active").trim(),
                    ),
                )
            }
            games.add(
                CatalogGame(
                    id = id,
                    pkgId = pkgObj.optString("pkgId", item.optString("pkgId", "")).trim(),
                    fileName = fileName,
                    title = title,
                    en = item.optString("en", "").trim(),
                    tagline = item.optString("tagline", "").trim(),
                    category = item.optString("category", "").trim(),
                    platforms = platforms,
                    directInstall = directInstall,
                    coverUrl = item.optString("coverUrl", "").trim(),
                    palette = palette,
                    size = pkgObj.optString("size", item.optString("size", "")).trim(),
                    sizeBytes = pkgObj.optLong("sizeBytes", item.optLong("sizeBytes", 0L)),
                    engine = pkgObj.optString("engine", item.optString("engine", "")).trim(),
                    tags = item.optJSONArray("tags").toStringList(),
                    aliases = item.optJSONArray("aliases").toStringList(),
                    language = item.optJSONArray("language").toStringList(),
                    developer = item.optString("developer", "").trim(),
                    series = item.optString("series", "").trim(),
                    version = item.optString("version", "").trim(),
                    releaseYear = item.optInt("releaseYear", 0),
                    sha256 = pkgObj.optString("sha256", item.optString("sha256", "")).trim(),
                    updatedAt = item.optString("updatedAt", "").trim(),
                    detailVersion = item.optString("detailVersion", "").trim(),
                    links = links,
                ),
            )
        }
        return CatalogPayload(
            schemaVersion = schemaVersion,
            catalogVersion = catalogVersion,
            generatedAt = generatedAt,
            dictionaries = dictionaries,
            games = games,
        )
    }

    fun parseGameDetailJson(raw: String): CatalogGameDetail {
        val root = JSONObject(raw)
        val schemaVersion = root.optInt("schemaVersion", 2)
        val id = root.optString("id", "").trim()
        val updatedAt = root.optString("updatedAt", "").trim()
        val detailVersion = root.optString("detailVersion", "").trim()
        val highlights = root.optJSONArray("highlights").toStringList()
        val screenshots = root.optJSONArray("screenshots").toStringList()
        val relatedIds = root.optJSONArray("relatedIds").toStringList()
        val bodyArr = root.optJSONArray("body") ?: JSONArray()
        val body = ArrayList<CatalogArticleBlock>(bodyArr.length())
        for (i in 0 until bodyArr.length()) {
            val block = bodyArr.optJSONObject(i) ?: continue
            when (block.optString("type", "").trim().lowercase()) {
                "heading" -> {
                    val text = block.optString("text", "").trim()
                    if (text.isNotEmpty()) body.add(CatalogArticleBlock.Heading(text))
                }
                "text" -> {
                    val text = block.optString("text", "").trim()
                    if (text.isNotEmpty()) body.add(CatalogArticleBlock.Text(text))
                }
                "list" -> {
                    val items = block.optJSONArray("items").toStringList()
                    if (items.isNotEmpty()) body.add(CatalogArticleBlock.BulletList(items))
                }
                "image" -> {
                    val url = block.optString("url", "").trim()
                    val caption = block.optString("caption", "").trim()
                    if (url.isNotEmpty()) body.add(CatalogArticleBlock.Image(url, caption))
                }
                "tip" -> {
                    val text = block.optString("text", "").trim()
                    if (text.isNotEmpty()) body.add(CatalogArticleBlock.Tip(text))
                }
                "divider" -> body.add(CatalogArticleBlock.Divider)
            }
        }
        return CatalogGameDetail(
            schemaVersion = schemaVersion,
            id = id,
            updatedAt = updatedAt,
            detailVersion = detailVersion,
            highlights = highlights,
            screenshots = screenshots,
            relatedIds = relatedIds,
            body = body,
        )
    }

    fun parseAppConfigJson(raw: String): RemoteAppConfig {
        val root = JSONObject(raw)
        val schemaVersion = root.optInt("schemaVersion", 1)
        val catalogVersion = root.optString("catalogVersion", "").trim()
        val catalogBaseUrl = CatalogPreferences.normalizeBaseUrl(root.optString("catalogBaseUrl", ""))
        val backupBaseUrls = root.optJSONArray("backupBaseUrls").toStringList()
            .map(CatalogPreferences::normalizeBaseUrl)
            .filter { it.isNotEmpty() }
        val updObj = root.optJSONObject("update") ?: JSONObject()
        val update = RemoteUpdateConfig(
            latestVersionCode = updObj.optInt("latestVersionCode", 0),
            latestVersionName = updObj.optString("latestVersionName", "").trim(),
            minSupportedVersionCode = updObj.optInt("minSupportedVersionCode", 0),
            changelog = updObj.optString("changelog", "").trim(),
            quarkUrl = updObj.optString("quarkUrl", "").trim(),
            baiduUrl = updObj.optString("baiduUrl", "").trim(),
            baiduPwd = updObj.optString("baiduPwd", "").trim(),
            directApkUrl = updObj.optString("directApkUrl", "").trim(),
        )
        val scanPaths = root.optJSONArray("scanPaths").toStringList()
            .filter { it.isNotBlank() }
            .ifEmpty { CatalogPreferences.DEFAULT_SCAN_PATHS }
        val noticeObj = root.optJSONObject("notice") ?: JSONObject()
        val notice = RemoteNoticeConfig(
            id = noticeObj.optString("id", "").trim(),
            enabled = noticeObj.optBoolean("enabled", false),
            title = noticeObj.optString("title", "").trim(),
            message = noticeObj.optString("message", "").trim(),
            dismissible = noticeObj.optBoolean("dismissible", true),
            actionText = noticeObj.optString("actionText", "").trim(),
            actionUrl = noticeObj.optString("actionUrl", "").trim(),
            actionCode = noticeObj.optString("actionCode", "").trim(),
            minVersionCode = noticeObj.optInt("minVersionCode", 0),
            maxVersionCode = noticeObj.optInt("maxVersionCode", 0),
        )
        return RemoteAppConfig(
            schemaVersion = schemaVersion,
            catalogVersion = catalogVersion,
            catalogBaseUrl = catalogBaseUrl,
            backupBaseUrls = backupBaseUrls,
            update = update,
            scanPaths = scanPaths,
            notice = notice,
        )
    }

    private fun JSONArray?.toDictList(): List<CatalogDictionaryItem> {
        if (this == null) return emptyList()
        val result = ArrayList<CatalogDictionaryItem>(length())
        for (i in 0 until length()) {
            val obj = optJSONObject(i) ?: continue
            val slug = obj.optString("slug", "").trim()
            val name = obj.optString("name", "").trim()
            if (slug.isEmpty() || name.isEmpty()) continue
            result.add(
                CatalogDictionaryItem(
                    slug = slug,
                    name = name,
                    group = obj.optString("group", "").trim(),
                ),
            )
        }
        return result
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val result = ArrayList<String>(length())
        for (i in 0 until length()) {
            val s = optString(i, "").trim()
            if (s.isNotEmpty()) result.add(s)
        }
        return result
    }

    private sealed interface RawFetchResult {
        data class Ok(val body: String) : RawFetchResult
        data class HttpError(val status: Int) : RawFetchResult
        data object NetworkError : RawFetchResult
    }

    private fun fetchAcrossBases(bases: List<String>, path: String): RawFetchResult {
        var lastFailure: RawFetchResult = RawFetchResult.NetworkError
        for (base in bases) {
            val result = fetchRawText("$base$path")
            if (result is RawFetchResult.Ok) return result
            lastFailure = result
        }
        return lastFailure
    }

    private fun fetchRawText(url: String): RawFetchResult {
        var conn: HttpURLConnection? = null
        return try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "TyranorNext/1.0")
                setRequestProperty("Cache-Control", "no-cache")
            }
            conn = connection
            val status = connection.responseCode
            if (status !in 200..299) {
                return RawFetchResult.HttpError(status)
            }
            val body = connection.inputStream.bufferedReader(StandardCharsets.UTF_8)
                .use { it.readTextCapped(MAX_JSON_CHARS) }
            RawFetchResult.Ok(body)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "fetch failed: ${sanitizeUrlForLog(url)}", e) }
            RawFetchResult.NetworkError
        } finally {
            conn?.disconnect()
        }
    }
}

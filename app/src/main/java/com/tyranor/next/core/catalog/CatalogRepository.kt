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
 * 静态云端目录（`app-games.json`）与客户端配置（`app-config.json`）拉取与解析仓库。
 */
internal object CatalogRepository {
    private const val TAG = "CatalogRepository"
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 8000
    private const val PATH_GAMES = "/data/app-games.json"
    private const val PATH_CONFIG = "/data/app-config.json"

    fun loadCachedCatalog(context: Context): CatalogPayload? {
        val raw = CatalogPreferences.getCachedCatalogJson(context) ?: return null
        return runCatching { parseCatalogJson(raw) }.getOrNull()
    }

    fun loadCachedScanPaths(context: Context): List<String> {
        val raw = CatalogPreferences.getCachedConfigJson(context) ?: return CatalogPreferences.DEFAULT_SCAN_PATHS
        val parsed = runCatching { parseAppConfigJson(raw) }.getOrNull() ?: return CatalogPreferences.DEFAULT_SCAN_PATHS
        return parsed.scanPaths.ifEmpty { CatalogPreferences.DEFAULT_SCAN_PATHS }
    }

    suspend fun fetchCatalog(context: Context): CatalogFetchResult = withContext(Dispatchers.IO) {
        val baseUrl = CatalogPreferences.getEffectiveBaseUrl(context)
        if (baseUrl.isEmpty()) return@withContext CatalogFetchResult.Failure(CatalogErrorCode.NOT_CONFIGURED)
        val rawResult = fetchRawText("$baseUrl$PATH_GAMES")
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
        val baseUrl = CatalogPreferences.getEffectiveBaseUrl(context)
        if (baseUrl.isEmpty()) return@withContext ConfigFetchResult.Failure(CatalogErrorCode.NOT_CONFIGURED)
        val rawResult = fetchRawText("$baseUrl$PATH_CONFIG")
        when (rawResult) {
            is RawFetchResult.Ok -> {
                val parsed = runCatching { parseAppConfigJson(rawResult.body) }.getOrNull()
                    ?: run {
                        AppDiagnostics.record(AppDiagnosticOperation.UPDATE, "CONFIG_FETCH", "PARSE_ERROR", warning = true)
                        return@withContext ConfigFetchResult.Failure(CatalogErrorCode.PARSE_ERROR)
                    }
                CatalogPreferences.saveCachedConfigJson(context, rawResult.body)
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

    fun parseCatalogJson(raw: String): CatalogPayload {
        val root = JSONObject(raw)
        val schemaVersion = root.optInt("schemaVersion", 1)
        val generatedAt = root.optString("generatedAt", "")
        val gamesArray = root.optJSONArray("games") ?: JSONArray()
        val games = ArrayList<CatalogGame>(gamesArray.length())
        for (i in 0 until gamesArray.length()) {
            val item = gamesArray.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            val pkgId = item.optString("pkgId", "").trim()
            val fileName = item.optString("fileName", "").trim()
            val title = item.optString("title", "").trim()
            if (id.isEmpty() || fileName.isEmpty() || title.isEmpty()) continue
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
                        note = linkObj.optString("note", "").trim(),
                    ),
                )
            }
            games.add(
                CatalogGame(
                    id = id,
                    pkgId = pkgId,
                    fileName = fileName,
                    title = title,
                    tagline = item.optString("tagline", "").trim(),
                    coverUrl = item.optString("coverUrl", "").trim(),
                    size = item.optString("size", "").trim(),
                    sizeBytes = item.optLong("sizeBytes", 0L),
                    engine = item.optString("engine", "").trim(),
                    tags = item.optJSONArray("tags").toStringList(),
                    aliases = item.optJSONArray("aliases").toStringList(),
                    unzipCode = item.optString("unzipCode", "").trim(),
                    sha256 = item.optString("sha256", "").trim(),
                    updatedAt = item.optString("updatedAt", "").trim(),
                    links = links,
                ),
            )
        }
        return CatalogPayload(schemaVersion = schemaVersion, generatedAt = generatedAt, games = games)
    }

    fun parseAppConfigJson(raw: String): RemoteAppConfig {
        val root = JSONObject(raw)
        val schemaVersion = root.optInt("schemaVersion", 1)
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
        )
        return RemoteAppConfig(
            schemaVersion = schemaVersion,
            update = update,
            scanPaths = scanPaths,
            notice = notice,
        )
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

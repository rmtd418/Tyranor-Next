package com.tyranor.next.core.catalog

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.tyranor.next.BuildConfig
import java.io.File

/**
 * 目录与远端配置持久化：
 * - 正式构建默认直连 [CatalogDefaults.DEFAULT_BASE_URL]（支持经远端 `catalogBaseUrl` 平滑迁移）；
 * - 调试构建允许通过本地覆盖地址直连测试服务（如 `http://10.0.2.2:4321`）。
 */
internal object CatalogPreferences {
    private const val PREFS_NAME = "tyranor_catalog_prefs"
    private const val KEY_OVERRIDE_BASE_URL = "override_base_url"
    private const val KEY_MIGRATED_BASE_URL = "migrated_base_url"
    private const val KEY_CACHED_CATALOG_JSON = "cached_catalog_json"
    private const val KEY_CACHED_CONFIG_JSON = "cached_config_json"
    private const val KEY_IGNORED_VERSION_CODE = "ignored_update_version_code"
    private const val KEY_DISMISSED_NOTICE_ID = "dismissed_notice_id"
    private const val DETAIL_CACHE_DIR = "catalog_details"
    private const val MAX_DETAIL_CACHE_FILES = 200

    @SuppressLint("SdCardPath")
    val DEFAULT_SCAN_PATHS = listOf(
        "/sdcard/Quark/Download",
        "/sdcard/Download/QuarkDownloads",
        "/sdcard/BaiduNetdisk",
        "/sdcard/Download/BaiduNetdisk",
        "/sdcard/Download",
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else ""
    }

    fun getOverrideBaseUrl(context: Context): String {
        if (!BuildConfig.DEBUG) return ""
        return prefs(context).getString(KEY_OVERRIDE_BASE_URL, "").orEmpty().let(::normalizeBaseUrl)
    }

    fun getMigratedBaseUrl(context: Context): String =
        prefs(context).getString(KEY_MIGRATED_BASE_URL, "").orEmpty().let(::normalizeBaseUrl)

    fun saveMigratedBaseUrl(context: Context, rawUrl: String) {
        val normalized = normalizeBaseUrl(rawUrl)
        if (!normalized.startsWith("https://")) return
        prefs(context).edit { putString(KEY_MIGRATED_BASE_URL, normalized) }
    }

    fun getEffectiveBaseUrl(context: Context): String {
        val override = getOverrideBaseUrl(context)
        if (override.isNotEmpty()) return override
        val migrated = getMigratedBaseUrl(context)
        if (migrated.isNotEmpty()) return migrated
        return CatalogDefaults.resolveConfiguredBaseUrl(BuildConfig.CATALOG_BASE_URL)
    }

    fun setOverrideBaseUrl(context: Context, rawUrl: String) {
        if (!BuildConfig.DEBUG) return
        val normalized = normalizeBaseUrl(rawUrl)
        prefs(context).edit {
            if (normalized.isEmpty()) remove(KEY_OVERRIDE_BASE_URL)
            else putString(KEY_OVERRIDE_BASE_URL, normalized)
        }
    }

    fun getCachedCatalogJson(context: Context): String? =
        prefs(context).getString(KEY_CACHED_CATALOG_JSON, null)?.takeIf { it.isNotBlank() }

    fun saveCachedCatalogJson(context: Context, rawJson: String) {
        prefs(context).edit { putString(KEY_CACHED_CATALOG_JSON, rawJson) }
    }

    fun getCachedConfigJson(context: Context): String? =
        prefs(context).getString(KEY_CACHED_CONFIG_JSON, null)?.takeIf { it.isNotBlank() }

    fun saveCachedConfigJson(context: Context, rawJson: String) {
        prefs(context).edit { putString(KEY_CACHED_CONFIG_JSON, rawJson) }
    }

    fun getIgnoredVersionCode(context: Context): Int =
        prefs(context).getInt(KEY_IGNORED_VERSION_CODE, 0)

    fun setIgnoredVersionCode(context: Context, versionCode: Int) {
        prefs(context).edit { putInt(KEY_IGNORED_VERSION_CODE, versionCode) }
    }

    fun getDismissedNoticeId(context: Context): String =
        prefs(context).getString(KEY_DISMISSED_NOTICE_ID, "").orEmpty()

    fun setDismissedNoticeId(context: Context, noticeId: String) {
        prefs(context).edit { putString(KEY_DISMISSED_NOTICE_ID, noticeId.trim()) }
    }

    private fun detailFile(context: Context, gameId: String): File {
        val safeId = gameId.trim().replace(Regex("""[^a-zA-Z0-9._-]"""), "_").ifEmpty { "game" }
        return File(File(context.applicationContext.cacheDir, DETAIL_CACHE_DIR), "$safeId.json")
    }

    fun getCachedDetailJson(context: Context, gameId: String): String? {
        val file = detailFile(context, gameId)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun saveCachedDetailJson(context: Context, gameId: String, rawJson: String) {
        runCatching {
            val file = detailFile(context, gameId)
            val dir = file.parentFile ?: return@runCatching
            dir.mkdirs()
            file.writeText(rawJson)
            val files = dir.listFiles() ?: return@runCatching
            if (files.size > MAX_DETAIL_CACHE_FILES) {
                files.sortedBy { it.lastModified() }
                    .take(files.size - MAX_DETAIL_CACHE_FILES)
                    .forEach { it.delete() }
            }
        }
    }
}

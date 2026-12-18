package com.tyranor.next.core.catalog

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.tyranor.next.BuildConfig

/**
 * 目录与远端配置持久化：保存自定义订阅基地址、目录缓存与更新忽略版本。
 */
internal object CatalogPreferences {
    private const val PREFS_NAME = "tyranor_catalog_prefs"
    private const val KEY_OVERRIDE_BASE_URL = "override_base_url"
    private const val KEY_CACHED_CATALOG_JSON = "cached_catalog_json"
    private const val KEY_CACHED_CONFIG_JSON = "cached_config_json"
    private const val KEY_IGNORED_VERSION_CODE = "ignored_update_version_code"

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

    fun getOverrideBaseUrl(context: Context): String =
        prefs(context).getString(KEY_OVERRIDE_BASE_URL, "").orEmpty().let(::normalizeBaseUrl)

    fun getEffectiveBaseUrl(context: Context): String {
        val override = getOverrideBaseUrl(context)
        if (override.isNotEmpty()) return override
        return normalizeBaseUrl(BuildConfig.CATALOG_BASE_URL)
    }

    fun setOverrideBaseUrl(context: Context, rawUrl: String) {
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
}

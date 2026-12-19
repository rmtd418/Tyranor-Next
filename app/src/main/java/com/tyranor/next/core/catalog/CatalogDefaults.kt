package com.tyranor.next.core.catalog

/**
 * 生态目录默认地址集中定义处。
 * 正式构建固定直连 [DEFAULT_BASE_URL]（如通过 `TYRANOR_CATALOG_BASE_URL` 注入则优先使用注入值）。
 */
internal object CatalogDefaults {
    const val DEFAULT_BASE_URL = "https://rmtd.cc"

    fun resolveConfiguredBaseUrl(buildConfigUrl: String): String {
        val candidate = buildConfigUrl.trim().trimEnd('/')
        return if (candidate.startsWith("https://") || candidate.startsWith("http://")) {
            candidate
        } else {
            DEFAULT_BASE_URL
        }
    }
}

package com.tyranor.next.ui.discover

import android.content.Context
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogErrorCode
import com.tyranor.next.core.pkg.PkgInstallErrorCode
import com.tyranor.next.core.pkg.PkgInstallResult
import com.tyranor.next.ui.common.ByteFormats

internal fun CatalogErrorCode.toMessage(context: Context, httpStatus: Int = 0): String = when (this) {
    CatalogErrorCode.NOT_CONFIGURED -> context.getString(R.string.discover_err_not_configured)
    CatalogErrorCode.NETWORK_ERROR -> context.getString(R.string.discover_err_network)
    CatalogErrorCode.HTTP_ERROR -> context.getString(R.string.discover_err_http, httpStatus)
    CatalogErrorCode.PARSE_ERROR -> context.getString(R.string.discover_err_parse)
}

internal fun PkgInstallResult.Failure.toMessage(context: Context): String = when (code) {
    PkgInstallErrorCode.FILE_NOT_FOUND -> context.getString(R.string.discover_pkg_err_not_found)
    PkgInstallErrorCode.MISSING_PASSWORD -> context.getString(R.string.discover_pkg_err_missing_password)
    PkgInstallErrorCode.WRONG_PASSWORD -> context.getString(R.string.discover_pkg_err_wrong_password)
    PkgInstallErrorCode.CORRUPTED_ARCHIVE -> context.getString(R.string.discover_pkg_err_corrupted)
    PkgInstallErrorCode.INSUFFICIENT_SPACE -> context.getString(
        R.string.discover_pkg_err_space,
        ByteFormats.formatBinarySize(requiredBytes),
        ByteFormats.formatBinarySize(availableBytes),
    )
    PkgInstallErrorCode.INVALID_META -> context.getString(R.string.discover_pkg_err_invalid_meta)
    PkgInstallErrorCode.PATH_TRAVERSAL -> context.getString(R.string.discover_pkg_err_path_traversal)
    PkgInstallErrorCode.ALREADY_INSTALLED -> context.getString(R.string.discover_pkg_err_already_installed)
    PkgInstallErrorCode.IO_ERROR -> context.getString(R.string.discover_pkg_err_io)
    PkgInstallErrorCode.INSTALL_CANCELLED -> context.getString(R.string.discover_pkg_err_cancelled)
}

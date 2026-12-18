package com.tyranor.next.ui.discover

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tyranor.next.R
import com.tyranor.next.core.catalog.RemoteUpdateConfig
import com.tyranor.next.core.catalog.UpdateDecision
import com.tyranor.next.ui.common.AppAlertDialog
import com.tyranor.next.ui.common.DialogActionButton
import com.tyranor.next.ui.common.DialogActionRole
import com.tyranor.next.ui.common.notice.AppNotice

@Composable
internal fun CatalogUpdateDialog(
    decision: UpdateDecision,
    onDismissRecommended: (versionCode: Int) -> Unit,
) {
    val config: RemoteUpdateConfig
    val forced: Boolean
    when (decision) {
        UpdateDecision.UpToDate -> return
        is UpdateDecision.Recommended -> {
            config = decision.config
            forced = false
        }
        is UpdateDecision.Forced -> {
            config = decision.config
            forced = true
        }
    }
    val context = LocalContext.current
    val titleRes = if (forced) R.string.catalog_update_forced_title else R.string.catalog_update_title
    val actions = buildList {
        if (config.directApkUrl.isNotBlank()) {
            add(
                DialogActionButton(
                    text = stringResource(R.string.catalog_update_direct),
                    role = DialogActionRole.Primary,
                    closeBeforeClick = false,
                    onClick = { openExternalDriveLink(context, config.directApkUrl, null) },
                ),
            )
        }
        if (config.quarkUrl.isNotBlank()) {
            add(
                DialogActionButton(
                    text = stringResource(R.string.catalog_update_quark),
                    role = if (config.directApkUrl.isNotBlank()) DialogActionRole.Secondary else DialogActionRole.Primary,
                    closeBeforeClick = false,
                    onClick = { openExternalDriveLink(context, config.quarkUrl, null) },
                ),
            )
        }
        if (config.baiduUrl.isNotBlank()) {
            add(
                DialogActionButton(
                    text = stringResource(R.string.catalog_update_baidu),
                    role = DialogActionRole.Secondary,
                    closeBeforeClick = false,
                    onClick = {
                        openExternalDriveLink(
                            context,
                            config.baiduUrl,
                            config.baiduPwd.takeIf { it.isNotBlank() },
                        )
                    },
                ),
            )
        }
        if (!forced) {
            add(
                DialogActionButton(
                    text = stringResource(R.string.catalog_update_later),
                    role = DialogActionRole.Cancel,
                    closeBeforeClick = true,
                    onClick = { onDismissRecommended(config.latestVersionCode) },
                ),
            )
        }
    }

    AppAlertDialog(
        onDismissRequest = {
            if (!forced) onDismissRecommended(config.latestVersionCode)
        },
        dismissEnabled = !forced,
        title = {
            Text(
                text = stringResource(titleRes, config.latestVersionName),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column {
                Text(
                    text = config.changelog.ifBlank { config.latestVersionName },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
            }
        },
        textScrollEnabled = true,
        actions = actions,
    )
}

internal fun openExternalDriveLink(
    context: Context,
    url: String,
    extractCode: String?,
) {
    if (!extractCode.isNullOrBlank()) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("code", extractCode))
        AppNotice.makeText(
            context,
            context.getString(R.string.discover_baidu_code_copied, extractCode),
            Toast.LENGTH_SHORT,
        ).show()
    }
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val launched = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!launched) {
        AppNotice.makeText(
            context,
            context.getString(R.string.discover_open_link_failed),
            Toast.LENGTH_SHORT,
        ).show()
    }
}

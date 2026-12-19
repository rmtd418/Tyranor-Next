package com.tyranor.next.ui.discover

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import com.tyranor.next.core.catalog.NoticeDecision
import com.tyranor.next.ui.common.AppAlertDialog
import com.tyranor.next.ui.common.DialogActionButton
import com.tyranor.next.ui.common.DialogActionRole
import com.tyranor.next.ui.common.notice.AppNotice

@Composable
internal fun CatalogNoticeDialog(
    decision: NoticeDecision,
    onDismissNotice: (noticeId: String) -> Unit,
) {
    val config = (decision as? NoticeDecision.Show)?.config ?: return
    val context = LocalContext.current
    val hasActionUrl = config.actionUrl.isNotBlank()
    val hasActionCode = config.actionCode.isNotBlank()
    val actionLabel = config.actionText.ifBlank { stringResource(R.string.common_confirm) }
    val codeCopiedFmt = stringResource(R.string.catalog_notice_code_copied, config.actionCode)

    val actions = buildList {
        if (hasActionUrl) {
            add(
                DialogActionButton(
                    text = actionLabel,
                    role = DialogActionRole.Primary,
                    closeBeforeClick = config.dismissible,
                    onClick = {
                        openExternalDriveLink(
                            context = context,
                            url = config.actionUrl,
                            extractCode = config.actionCode.takeIf { it.isNotBlank() },
                        )
                        if (config.dismissible) onDismissNotice(config.id)
                    },
                ),
            )
        } else if (hasActionCode) {
            add(
                DialogActionButton(
                    text = actionLabel,
                    role = DialogActionRole.Primary,
                    closeBeforeClick = config.dismissible,
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("code", config.actionCode))
                        AppNotice.makeText(context, codeCopiedFmt, Toast.LENGTH_SHORT).show()
                        if (config.dismissible) onDismissNotice(config.id)
                    },
                ),
            )
        }
        if (config.dismissible) {
            add(
                DialogActionButton(
                    text = stringResource(R.string.catalog_notice_dismiss),
                    role = if (hasActionUrl || hasActionCode) DialogActionRole.Cancel else DialogActionRole.Primary,
                    closeBeforeClick = true,
                    onClick = { onDismissNotice(config.id) },
                ),
            )
        }
    }

    AppAlertDialog(
        onDismissRequest = {
            if (config.dismissible) onDismissNotice(config.id)
        },
        dismissEnabled = config.dismissible,
        title = {
            Text(
                text = config.title.ifBlank { config.id },
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column {
                if (config.message.isNotBlank()) {
                    Text(
                        text = config.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        },
        textScrollEnabled = true,
        actions = actions,
    )
}

package com.tyranor.next.ui.discover

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tyranor.next.R
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.theme.PageSecondaryTextColor
import com.tyranor.next.ui.common.AppAlertDialog
import com.tyranor.next.ui.common.AppSearchField
import com.tyranor.next.ui.common.ByteFormats
import com.tyranor.next.ui.common.DialogActionButton
import com.tyranor.next.ui.common.DialogActionRole
import com.tyranor.next.ui.common.MotionLinearProgressIndicator
import com.tyranor.next.ui.common.notice.AppNotice

@Composable
internal fun DiscoverDialogsHost(
    state: DiscoverUiState,
    viewModel: DiscoverViewModel,
    onOpenInstalledGames: () -> Unit,
) {
    val context = LocalContext.current

    state.selectedDetailGame?.let { detail ->
        CatalogDetailDialog(
            game = detail,
            onDismiss = viewModel::closeDetail,
        )
    }

    val installingTitle = state.installingTitle
    if (installingTitle != null) {
        val progress = state.installProgress
        val ratio = if (progress != null && progress.totalBytes > 0L) {
            (progress.processedBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        AppAlertDialog(
            onDismissRequest = { },
            dismissEnabled = false,
            title = {
                Text(
                    text = stringResource(R.string.discover_installing_title, installingTitle),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MotionLinearProgressIndicator(
                        progress = ratio,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = if (progress != null && progress.totalBytes > 0L) {
                            stringResource(
                                R.string.discover_installing_progress,
                                ByteFormats.formatBinarySize(progress.processedBytes),
                                ByteFormats.formatBinarySize(progress.totalBytes),
                            )
                        } else {
                            stringResource(R.string.discover_installing_preparing)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            actions = listOf(
                DialogActionButton(
                    text = stringResource(R.string.common_cancel),
                    role = DialogActionRole.Cancel,
                    closeBeforeClick = false,
                    onClick = viewModel::cancelInstall,
                ),
            ),
        )
    }

    state.passwordPrompt?.let { prompt ->
        ManualPasswordDialog(
            prompt = prompt,
            onConfirm = viewModel::submitManualPassword,
            onDismiss = viewModel::dismissPasswordPrompt,
        )
    }

    state.overwritePrompt?.let { prompt ->
        AppAlertDialog(
            onDismissRequest = viewModel::dismissOverwritePrompt,
            title = {
                Text(
                    text = stringResource(R.string.discover_overwrite_dialog_title, prompt.displayName),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.discover_overwrite_dialog_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            actions = listOf(
                DialogActionButton(
                    text = stringResource(R.string.discover_overwrite_confirm_btn),
                    role = DialogActionRole.Danger,
                    closeBeforeClick = true,
                    onClick = viewModel::confirmOverwriteInstall,
                ),
                DialogActionButton(
                    text = stringResource(R.string.common_cancel),
                    role = DialogActionRole.Cancel,
                    closeBeforeClick = true,
                    onClick = viewModel::dismissOverwritePrompt,
                ),
            ),
        )
    }

    state.installSuccess?.let { success ->
        val deleteDoneMsg = stringResource(
            R.string.discover_delete_source_done,
            ByteFormats.formatBinarySize(success.sourceSizeBytes),
        )
        val sourcePath = success.sourceFilePath
        val actions = buildList {
            if (sourcePath != null) {
                add(
                    DialogActionButton(
                        text = stringResource(R.string.discover_delete_source_btn),
                        role = DialogActionRole.Danger,
                        closeBeforeClick = true,
                        onClick = {
                            if (viewModel.deleteInstalledSource(sourcePath)) {
                                AppNotice.makeText(
                                    context,
                                    deleteDoneMsg,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            onOpenInstalledGames()
                        },
                    ),
                )
                add(
                    DialogActionButton(
                        text = stringResource(R.string.discover_keep_source_btn),
                        role = DialogActionRole.Primary,
                        closeBeforeClick = true,
                        onClick = {
                            viewModel.dismissInstallSuccess()
                            onOpenInstalledGames()
                        },
                    ),
                )
            } else {
                add(
                    DialogActionButton(
                        text = stringResource(R.string.common_confirm),
                        role = DialogActionRole.Primary,
                        closeBeforeClick = true,
                        onClick = {
                            viewModel.dismissInstallSuccess()
                            onOpenInstalledGames()
                        },
                    ),
                )
            }
        }
        AppAlertDialog(
            onDismissRequest = viewModel::dismissInstallSuccess,
            title = {
                Text(
                    text = stringResource(R.string.discover_install_success_title, success.game.title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = if (sourcePath != null) {
                        stringResource(
                            R.string.discover_install_success_with_source,
                            ByteFormats.formatBinarySize(success.sourceSizeBytes),
                        )
                    } else {
                        stringResource(R.string.discover_install_success_no_source)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            actions = actions,
        )
    }

    state.installFailureMessage?.let { failureMsg ->
        AppAlertDialog(
            onDismissRequest = viewModel::dismissInstallFailure,
            title = {
                Text(
                    text = stringResource(R.string.discover_install_failed_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(text = failureMsg, style = MaterialTheme.typography.bodyMedium)
            },
            actions = listOf(
                DialogActionButton(
                    text = stringResource(R.string.common_confirm),
                    role = DialogActionRole.Primary,
                    closeBeforeClick = true,
                    onClick = viewModel::dismissInstallFailure,
                ),
            ),
        )
    }

    if (state.sourceDialogVisible) {
        SourceBaseUrlDialog(
            initialUrl = state.overrideBaseUrl,
            onSave = viewModel::saveSourceBaseUrl,
            onDismiss = viewModel::closeSourceDialog,
        )
    }
}

@Composable
private fun CatalogDetailDialog(
    game: CatalogGame,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val guideTip = stringResource(R.string.discover_detail_guide_tip)
    val quarkLink = game.links.firstOrNull { it.provider.equals("quark", ignoreCase = true) }
    val baiduLink = game.links.firstOrNull { it.provider.equals("baidu", ignoreCase = true) }

    val actions = buildList {
        if (quarkLink != null) {
            val active = quarkLink.isActive
            add(
                DialogActionButton(
                    text = if (active) stringResource(R.string.discover_btn_quark) else stringResource(R.string.discover_link_invalid),
                    role = DialogActionRole.Primary,
                    enabled = active,
                    closeBeforeClick = false,
                    onClick = {
                        AppNotice.makeText(
                            context,
                            guideTip,
                            Toast.LENGTH_LONG,
                        ).show()
                        openExternalDriveLink(context, quarkLink.url, quarkLink.code.takeIf { it.isNotBlank() })
                    },
                ),
            )
        }
        if (baiduLink != null) {
            val active = baiduLink.isActive
            add(
                DialogActionButton(
                    text = if (active) stringResource(R.string.discover_btn_baidu) else stringResource(R.string.discover_link_invalid),
                    role = DialogActionRole.Secondary,
                    enabled = active,
                    closeBeforeClick = false,
                    onClick = {
                        openExternalDriveLink(context, baiduLink.url, baiduLink.code.takeIf { it.isNotBlank() })
                    },
                ),
            )
        }
        add(
            DialogActionButton(
                text = stringResource(R.string.common_close),
                role = DialogActionRole.Cancel,
                closeBeforeClick = true,
                onClick = onDismiss,
            ),
        )
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = game.title, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.discover_detail_engine_size,
                        game.engine,
                        game.size.ifBlank { ByteFormats.formatBinarySize(game.sizeBytes) },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (game.tagline.isNotBlank()) {
                    Text(text = game.tagline, style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    text = stringResource(R.string.discover_detail_guide_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = PageSecondaryTextColor,
                )
            }
        },
        textScrollEnabled = true,
        actions = actions,
    )
}

@Composable
private fun ManualPasswordDialog(
    prompt: PendingPasswordPrompt,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pwd by rememberSaveable(prompt.displayName) { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.discover_password_dialog_title), style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.discover_password_dialog_desc, prompt.displayName),
                    style = MaterialTheme.typography.bodyMedium,
                )
                AppSearchField(
                    query = pwd,
                    onQueryChange = { pwd = it },
                    onSearch = { if (pwd.isNotEmpty()) onConfirm(pwd) },
                    visualTransformation = PasswordVisualTransformation(),
                    imeAction = ImeAction.Done,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        actions = listOf(
            DialogActionButton(
                text = stringResource(R.string.common_confirm),
                role = DialogActionRole.Primary,
                enabled = pwd.isNotEmpty(),
                closeBeforeClick = true,
                onClick = { onConfirm(pwd) },
            ),
            DialogActionButton(
                text = stringResource(R.string.common_cancel),
                role = DialogActionRole.Cancel,
                closeBeforeClick = true,
                onClick = onDismiss,
            ),
        ),
    )
}

@Composable
private fun SourceBaseUrlDialog(
    initialUrl: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var urlInput by rememberSaveable(initialUrl) { mutableStateOf(initialUrl) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.discover_source_dialog_title), style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.discover_source_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = PageSecondaryTextColor,
                )
                AppSearchField(
                    query = urlInput,
                    onQueryChange = { urlInput = it },
                    onSearch = { onSave(urlInput) },
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        actions = listOf(
            DialogActionButton(
                text = stringResource(R.string.common_confirm),
                role = DialogActionRole.Primary,
                closeBeforeClick = true,
                onClick = { onSave(urlInput) },
            ),
            DialogActionButton(
                text = stringResource(R.string.common_cancel),
                role = DialogActionRole.Cancel,
                closeBeforeClick = true,
                onClick = onDismiss,
            ),
        ),
    )
}

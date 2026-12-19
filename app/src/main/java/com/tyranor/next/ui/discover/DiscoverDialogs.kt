package com.tyranor.next.ui.discover

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tyranor.next.R
import com.tyranor.next.ui.common.AppAlertDialog
import com.tyranor.next.ui.common.AppSearchField
import com.tyranor.next.ui.common.ByteFormats
import com.tyranor.next.ui.common.DialogActionButton
import com.tyranor.next.ui.common.DialogActionRole
import com.tyranor.next.ui.common.MotionLinearProgressIndicator
import com.tyranor.next.ui.common.notice.AppNotice

@Composable
internal fun DiscoverSheetsHost(
    state: DiscoverUiState,
    viewModel: DiscoverViewModel,
    onPickPackageFile: () -> Unit,
) {
    if (state.importSheetVisible) {
        DiscoverImportSheet(
            onFullScan = viewModel::scanFullStorage,
            onPickFile = {
                viewModel.closeImportSheet()
                onPickPackageFile()
            },
            onDismiss = viewModel::closeImportSheet,
        )
    }

    if (state.sortSheetVisible) {
        DiscoverSortSheet(
            current = state.sort,
            onSelect = viewModel::onSortSelected,
            onDismiss = viewModel::closeSortSheet,
        )
    }
}

@Composable
internal fun PkgInstallDialogsHost(
    state: DiscoverUiState,
    viewModel: DiscoverViewModel,
    onOpenInstalledGames: () -> Unit,
) {
    val context = LocalContext.current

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

    state.installFailure?.let { failure ->
        val failureMsg = failure.toMessage(context)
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
}

@Composable
private fun ManualPasswordDialog(
    prompt: PendingPasswordPrompt,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboardEmptyMsg = stringResource(R.string.discover_password_clipboard_empty)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppSearchField(
                        query = pwd,
                        onQueryChange = { pwd = it },
                        onSearch = { if (pwd.isNotEmpty()) onConfirm(pwd) },
                        visualTransformation = PasswordVisualTransformation(),
                        imeAction = ImeAction.Done,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .clickable {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val pasted = clipboard?.primaryClip
                                    ?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)
                                    ?.coerceToText(context)
                                    ?.toString()
                                    ?.trim()
                                    .orEmpty()
                                if (pasted.isNotEmpty()) {
                                    pwd = pasted
                                } else {
                                    AppNotice.makeText(context, clipboardEmptyMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.discover_password_paste),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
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

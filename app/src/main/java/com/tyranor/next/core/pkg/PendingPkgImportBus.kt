package com.tyranor.next.core.pkg

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 外部文件关联打开 `.p1ngame` 的事件通道（通道 B）。 */
internal object PendingPkgImportBus {
    private val _pendingUri = MutableStateFlow<Uri?>(null)
    val pendingUri: StateFlow<Uri?> = _pendingUri.asStateFlow()

    fun offerFromIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        val scheme = data.scheme?.lowercase().orEmpty()
        if (scheme == "file" || scheme == "content") {
            val path = data.path?.lowercase().orEmpty()
            val lastSegment = data.lastPathSegment?.lowercase().orEmpty()
            if (path.endsWith(GalPkgInboxScanner.PKG_EXTENSION) ||
                lastSegment.endsWith(GalPkgInboxScanner.PKG_EXTENSION) ||
                scheme == "content"
            ) {
                _pendingUri.value = data
            }
        }
    }

    fun consume() {
        _pendingUri.value = null
    }
}

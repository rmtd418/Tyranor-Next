package com.tyranor.next.ui.discover

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import bridge.PrimaryStorageRoot
import com.tyranor.next.BuildConfig
import com.tyranor.next.core.catalog.CatalogDictionaries
import com.tyranor.next.core.catalog.CatalogErrorCode
import com.tyranor.next.core.catalog.CatalogErrorState
import com.tyranor.next.core.catalog.CatalogFetchResult
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.catalog.CatalogPreferences
import com.tyranor.next.core.catalog.CatalogRepository
import com.tyranor.next.core.catalog.ConfigFetchResult
import com.tyranor.next.core.catalog.NoticeDecision
import com.tyranor.next.core.catalog.UpdateDecision
import com.tyranor.next.core.pkg.GalPkgInboxScanner
import com.tyranor.next.core.pkg.GalPkgInstaller
import com.tyranor.next.core.pkg.InboxCandidate
import com.tyranor.next.core.pkg.PkgInstallErrorCode
import com.tyranor.next.core.pkg.PkgInstallProgress
import com.tyranor.next.core.pkg.PkgInstallResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class PendingPasswordPrompt(
    val filePath: String?,
    val contentUri: Uri?,
    val displayName: String,
    val matchedGame: CatalogGame?,
)

internal data class PendingOverwritePrompt(
    val filePath: String?,
    val contentUri: Uri?,
    val displayName: String,
    val matchedGame: CatalogGame?,
    val password: String,
)

internal sealed interface DiscoverToastKind {
    data class ScanDone(val count: Int) : DiscoverToastKind
    data object ScanEmpty : DiscoverToastKind
    data object StagedToPending : DiscoverToastKind
    data object UnsupportedExtension : DiscoverToastKind
    data class InsufficientSpace(val requiredBytes: Long, val availableBytes: Long) : DiscoverToastKind
    data object StageFailed : DiscoverToastKind
}

internal data class DiscoverToastEvent(
    val id: Long,
    val kind: DiscoverToastKind,
)

internal data class DiscoverUiState(
    val effectiveBaseUrl: String = "",
    val catalogVersion: String = "",
    val dictionaries: CatalogDictionaries = CatalogDictionaries(),
    val games: List<CatalogGame> = emptyList(),
    val installedFolders: Set<String> = emptySet(),
    val loading: Boolean = false,
    val fullScanning: Boolean = false,
    val stagingPackage: Boolean = false,
    val catalogError: CatalogErrorState? = null,
    val searchQuery: String = "",
    val filter: DiscoverFilterState = DiscoverFilterState(),
    val sort: DiscoverSortOption = DiscoverSortOption.UPDATED_DESC,
    val filterPanelExpanded: Boolean = false,
    val sortSheetVisible: Boolean = false,
    val importSheetVisible: Boolean = false,
    val inboxCandidates: List<InboxCandidate> = emptyList(),
    val installingTitle: String? = null,
    val installProgress: PkgInstallProgress? = null,
    val passwordPrompt: PendingPasswordPrompt? = null,
    val overwritePrompt: PendingOverwritePrompt? = null,
    val installSuccess: PkgInstallResult.Success? = null,
    val installFailure: PkgInstallResult.Failure? = null,
    val updateDecision: UpdateDecision = UpdateDecision.UpToDate,
    val noticeDecision: NoticeDecision = NoticeDecision.None,
    val toastEvent: DiscoverToastEvent? = null,
)

internal class DiscoverViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private val extraDiscoveredPaths = LinkedHashSet<String>()
    private var scanPaths: List<String> = CatalogPreferences.DEFAULT_SCAN_PATHS
    private var installJob: Job? = null
    private var refreshJob: Job? = null
    private var scanJob: Job? = null
    private var toastSeq: Long = 0L

    init {
        loadInitialState()
    }

    private fun loadInitialState() {
        val effectiveBase = CatalogPreferences.getEffectiveBaseUrl(appContext)
        val cachedPayload = CatalogRepository.loadCachedCatalog(appContext)
        scanPaths = CatalogRepository.loadCachedScanPaths(appContext)
        _uiState.update {
            it.copy(
                effectiveBaseUrl = effectiveBase,
                catalogVersion = cachedPayload?.catalogVersion.orEmpty(),
                dictionaries = cachedPayload?.dictionaries ?: CatalogDictionaries(),
                games = cachedPayload?.games.orEmpty(),
            )
        }
        refreshRemote(checkUpdate = true, forceCatalog = true)
    }

    fun refreshRemote(checkUpdate: Boolean = false, forceCatalog: Boolean = true) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val baseUrl = CatalogPreferences.getEffectiveBaseUrl(appContext)
            _uiState.update {
                it.copy(
                    effectiveBaseUrl = baseUrl,
                    loading = true,
                    catalogError = null,
                )
            }
            if (baseUrl.isEmpty()) {
                _uiState.update { it.copy(loading = false) }
                scanInbox()
                return@launch
            }

            var remoteCatalogVersion = ""
            if (checkUpdate) {
                when (val cfgResult = CatalogRepository.fetchAppConfig(appContext)) {
                    is ConfigFetchResult.Success -> {
                        val cfg = cfgResult.config
                        scanPaths = cfg.scanPaths
                        remoteCatalogVersion = cfg.catalogVersion
                        val updateDecision = CatalogRepository.evaluateUpdate(
                            currentVersionCode = BuildConfig.VERSION_CODE,
                            update = cfg.update,
                            ignoredVersionCode = CatalogPreferences.getIgnoredVersionCode(appContext),
                        )
                        val noticeDecision = if (updateDecision is UpdateDecision.Forced) {
                            NoticeDecision.None
                        } else {
                            CatalogRepository.evaluateNotice(
                                currentVersionCode = BuildConfig.VERSION_CODE,
                                notice = cfg.notice,
                                dismissedNoticeId = CatalogPreferences.getDismissedNoticeId(appContext),
                            )
                        }
                        _uiState.update {
                            it.copy(
                                effectiveBaseUrl = CatalogPreferences.getEffectiveBaseUrl(appContext),
                                updateDecision = updateDecision,
                                noticeDecision = noticeDecision,
                            )
                        }
                    }
                    is ConfigFetchResult.Failure -> Unit
                }
            }

            val cachedVersion = _uiState.value.catalogVersion
            val needCatalogFetch = forceCatalog ||
                _uiState.value.games.isEmpty() ||
                remoteCatalogVersion.isBlank() ||
                remoteCatalogVersion != cachedVersion

            if (needCatalogFetch) {
                when (val result = CatalogRepository.fetchCatalog(appContext)) {
                    is CatalogFetchResult.Success -> {
                        _uiState.update {
                            it.copy(
                                loading = false,
                                catalogVersion = result.payload.catalogVersion,
                                dictionaries = result.payload.dictionaries,
                                games = result.payload.games,
                                catalogError = null,
                            )
                        }
                    }
                    is CatalogFetchResult.Failure -> {
                        val errState = if (result.code == CatalogErrorCode.NOT_CONFIGURED) null
                        else CatalogErrorState(result.code, result.httpStatus)
                        _uiState.update {
                            it.copy(
                                loading = false,
                                catalogError = errState,
                            )
                        }
                    }
                }
            } else {
                _uiState.update { it.copy(loading = false) }
            }
            scanInbox()
        }
    }

    fun onForeground() {
        scanInbox()
    }

    fun scanInbox() {
        if (scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            val primaryRoot = PrimaryStorageRoot.resolve(appContext)
            val dirs = scanPaths.map { File(GalPkgInboxScanner.normalizeScanPath(it, primaryRoot)) }
            val currentGames = _uiState.value.games
            val snapshotExtra = synchronized(extraDiscoveredPaths) { extraDiscoveredPaths.toList() }
            val (installed, candidates) = withContext(Dispatchers.IO) {
                val installedSet = GalPkgInstaller.listInstalledFolderNames(appContext)
                val stagedFiles = GalPkgInstaller.listPendingStagedFiles(appContext)
                val extraFiles = snapshotExtra.map(::File).filter { it.isFile }
                val dirCandidates = GalPkgInboxScanner.scanDirectories(dirs, currentGames, installedSet)
                val extraCandidates = GalPkgInboxScanner.scanFullStorage(
                    primaryRoot = File("/__skip__"),
                    catalogGames = currentGames,
                    installedFolders = installedSet,
                    extraFiles = stagedFiles + extraFiles,
                )
                val merged = LinkedHashMap<String, InboxCandidate>()
                (extraCandidates + dirCandidates).forEach { cand ->
                    val key = runCatching { File(cand.filePath).canonicalPath }.getOrDefault(cand.filePath)
                    merged.putIfAbsent(key, cand)
                }
                installedSet to merged.values.sortedByDescending { it.lastModifiedMs }
            }
            _uiState.update {
                it.copy(
                    installedFolders = installed,
                    inboxCandidates = candidates,
                )
            }
        }
    }

    fun scanFullStorage() {
        if (_uiState.value.fullScanning) return
        scanJob?.cancel()
        _uiState.update { it.copy(importSheetVisible = false, fullScanning = true) }
        scanJob = viewModelScope.launch {
            val primaryRoot = File(PrimaryStorageRoot.resolve(appContext))
            val currentGames = _uiState.value.games
            val snapshotExtra = synchronized(extraDiscoveredPaths) { extraDiscoveredPaths.toList() }
            val (installed, candidates) = withContext(Dispatchers.IO) {
                val installedSet = GalPkgInstaller.listInstalledFolderNames(appContext)
                val stagedFiles = GalPkgInstaller.listPendingStagedFiles(appContext)
                val extraFiles = snapshotExtra.map(::File).filter { it.isFile }
                val found = GalPkgInboxScanner.scanFullStorage(
                    primaryRoot = primaryRoot,
                    catalogGames = currentGames,
                    installedFolders = installedSet,
                    extraFiles = stagedFiles + extraFiles,
                )
                synchronized(extraDiscoveredPaths) {
                    found.forEach { extraDiscoveredPaths.add(it.filePath) }
                }
                installedSet to found
            }
            _uiState.update {
                it.copy(
                    fullScanning = false,
                    installedFolders = installed,
                    inboxCandidates = candidates,
                )
            }
            emitToast(
                if (candidates.isNotEmpty()) DiscoverToastKind.ScanDone(candidates.size)
                else DiscoverToastKind.ScanEmpty,
            )
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateFilter(transform: (DiscoverFilterState) -> DiscoverFilterState) {
        _uiState.update { it.copy(filter = transform(it.filter)) }
    }

    fun resetFilters() {
        _uiState.update { it.copy(filter = DiscoverFilterState()) }
    }

    fun onSortSelected(option: DiscoverSortOption) {
        _uiState.update { it.copy(sort = option, sortSheetVisible = false) }
    }

    fun toggleFilterPanel() {
        _uiState.update { it.copy(filterPanelExpanded = !it.filterPanelExpanded) }
    }

    fun closeFilterPanel() {
        _uiState.update { it.copy(filterPanelExpanded = false) }
    }

    fun openSortSheet() {
        _uiState.update { it.copy(sortSheetVisible = true) }
    }

    fun closeSortSheet() {
        _uiState.update { it.copy(sortSheetVisible = false) }
    }

    fun openImportSheet() {
        _uiState.update { it.copy(importSheetVisible = true) }
    }

    fun closeImportSheet() {
        _uiState.update { it.copy(importSheetVisible = false) }
    }

    fun dismissRecommendedUpdate(versionCode: Int) {
        CatalogPreferences.setIgnoredVersionCode(appContext, versionCode)
        _uiState.update { it.copy(updateDecision = UpdateDecision.UpToDate) }
    }

    fun dismissNotice(noticeId: String) {
        CatalogPreferences.setDismissedNoticeId(appContext, noticeId)
        _uiState.update { it.copy(noticeDecision = NoticeDecision.None) }
    }

    fun consumeToast(id: Long) {
        _uiState.update { if (it.toastEvent?.id == id) it.copy(toastEvent = null) else it }
    }

    /**
     * 两段式安装入口：点击「待安装」条目时始终弹出密码框，由用户手动输入/粘贴资源页密码。
     */
    fun installCandidate(candidate: InboxCandidate) {
        if (installJob?.isActive == true) return
        val displayTitle = candidate.matchedGame?.title ?: candidate.fileName
        _uiState.update {
            it.copy(
                passwordPrompt = PendingPasswordPrompt(
                    filePath = candidate.filePath,
                    contentUri = null,
                    displayName = displayTitle,
                    matchedGame = candidate.matchedGame,
                ),
            )
        }
    }

    /**
     * 通道 B / C（文件关联 & 手动选择）只将 `.p1ngame` 暂存到「游戏 → 待安装」队列，
     * 严禁自动弹窗解压或自动填密。
     */
    fun handleIncomingUri(uri: Uri, onStaged: (() -> Unit)? = null) {
        if (_uiState.value.stagingPackage) return
        _uiState.update { it.copy(importSheetVisible = false, stagingPackage = true) }
        viewModelScope.launch {
            val displayName = withContext(Dispatchers.IO) { resolveDisplayName(appContext, uri) }
            val result = GalPkgInstaller.stageIncomingPackage(appContext, uri, displayName)
            _uiState.update { it.copy(stagingPackage = false) }
            when (result) {
                is GalPkgInstaller.StageResult.Ready -> {
                    if (!result.copiedToPending) {
                        synchronized(extraDiscoveredPaths) {
                            extraDiscoveredPaths.add(result.file.absolutePath)
                        }
                    }
                    scanInbox()
                    emitToast(DiscoverToastKind.StagedToPending)
                    onStaged?.invoke()
                }
                GalPkgInstaller.StageResult.UnsupportedExtension -> {
                    emitToast(DiscoverToastKind.UnsupportedExtension)
                }
                is GalPkgInstaller.StageResult.InsufficientSpace -> {
                    emitToast(
                        DiscoverToastKind.InsufficientSpace(
                            requiredBytes = result.requiredBytes,
                            availableBytes = result.availableBytes,
                        ),
                    )
                }
                GalPkgInstaller.StageResult.Failed -> {
                    emitToast(DiscoverToastKind.StageFailed)
                }
            }
        }
    }

    fun submitManualPassword(password: String) {
        val prompt = _uiState.value.passwordPrompt ?: return
        _uiState.update { it.copy(passwordPrompt = null) }
        launchInstall(
            displayTitle = prompt.displayName,
            filePath = prompt.filePath,
            contentUri = prompt.contentUri,
            matchedGame = prompt.matchedGame,
            password = password,
            overwriteExisting = false,
        )
    }

    fun dismissPasswordPrompt() {
        _uiState.update { it.copy(passwordPrompt = null) }
    }

    fun confirmOverwriteInstall() {
        val prompt = _uiState.value.overwritePrompt ?: return
        _uiState.update { it.copy(overwritePrompt = null) }
        launchInstall(
            displayTitle = prompt.displayName,
            filePath = prompt.filePath,
            contentUri = prompt.contentUri,
            matchedGame = prompt.matchedGame,
            password = prompt.password,
            overwriteExisting = true,
        )
    }

    fun dismissOverwritePrompt() {
        _uiState.update { it.copy(overwritePrompt = null) }
    }

    fun cancelInstall() {
        installJob?.cancel()
    }

    fun dismissInstallFailure() {
        _uiState.update { it.copy(installFailure = null) }
    }

    fun dismissInstallSuccess() {
        _uiState.update { it.copy(installSuccess = null) }
        scanInbox()
    }

    fun deleteInstalledSource(path: String): Boolean {
        val deleted = GalPkgInstaller.deleteSourceFile(path)
        synchronized(extraDiscoveredPaths) { extraDiscoveredPaths.remove(path) }
        _uiState.update { it.copy(installSuccess = null) }
        scanInbox()
        return deleted
    }

    private fun emitToast(kind: DiscoverToastKind) {
        val id = ++toastSeq
        _uiState.update { it.copy(toastEvent = DiscoverToastEvent(id, kind)) }
    }

    private fun launchInstall(
        displayTitle: String,
        filePath: String?,
        contentUri: Uri?,
        matchedGame: CatalogGame?,
        password: String,
        overwriteExisting: Boolean,
    ) {
        installJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    installingTitle = displayTitle,
                    installProgress = null,
                    installFailure = null,
                    installSuccess = null,
                )
            }
            val result = try {
                val onProgress: (PkgInstallProgress) -> Unit = { progress ->
                    _uiState.update { state -> state.copy(installProgress = progress) }
                }
                if (filePath != null) {
                    GalPkgInstaller.installFromFile(
                        context = appContext,
                        archiveFile = File(filePath),
                        matchedGame = matchedGame,
                        overridePassword = password,
                        overwriteExisting = overwriteExisting,
                        onProgress = onProgress,
                    )
                } else if (contentUri != null) {
                    GalPkgInstaller.installFromContentUri(
                        context = appContext,
                        uri = contentUri,
                        matchedGame = matchedGame,
                        overridePassword = password,
                        overwriteExisting = overwriteExisting,
                        onProgress = onProgress,
                    )
                } else {
                    PkgInstallResult.Failure(PkgInstallErrorCode.FILE_NOT_FOUND)
                }
            } catch (ce: CancellationException) {
                PkgInstallResult.Failure(PkgInstallErrorCode.INSTALL_CANCELLED)
            }
            when (result) {
                is PkgInstallResult.Success -> {
                    _uiState.update {
                        it.copy(
                            installingTitle = null,
                            installProgress = null,
                            installSuccess = result,
                        )
                    }
                    scanInbox()
                }
                is PkgInstallResult.Failure -> {
                    if (result.code == PkgInstallErrorCode.ALREADY_INSTALLED) {
                        _uiState.update {
                            it.copy(
                                installingTitle = null,
                                installProgress = null,
                                overwritePrompt = PendingOverwritePrompt(
                                    filePath = filePath,
                                    contentUri = contentUri,
                                    displayName = displayTitle,
                                    matchedGame = matchedGame,
                                    password = password,
                                ),
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                installingTitle = null,
                                installProgress = null,
                                installFailure = result,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme == "file") {
            return File(uri.path.orEmpty()).name
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "package.p1ngame"
    }
}

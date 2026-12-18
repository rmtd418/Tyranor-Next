package com.tyranor.next.ui.discover

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import bridge.PrimaryStorageRoot
import com.tyranor.next.BuildConfig
import com.tyranor.next.core.catalog.CatalogErrorCode
import com.tyranor.next.core.catalog.CatalogFetchResult
import com.tyranor.next.core.catalog.CatalogGame
import com.tyranor.next.core.catalog.CatalogPreferences
import com.tyranor.next.core.catalog.CatalogRepository
import com.tyranor.next.core.catalog.ConfigFetchResult
import com.tyranor.next.core.catalog.UpdateDecision
import com.tyranor.next.core.pkg.GalPkgInboxScanner
import com.tyranor.next.core.pkg.GalPkgInstaller
import com.tyranor.next.core.pkg.InboxCandidate
import com.tyranor.next.core.pkg.InboxCandidateStatus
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

internal data class DiscoverUiState(
    val effectiveBaseUrl: String = "",
    val overrideBaseUrl: String = "",
    val games: List<CatalogGame> = emptyList(),
    val loading: Boolean = false,
    val catalogError: String? = null,
    val searchQuery: String = "",
    val selectedEngine: String? = null,
    val inboxCandidates: List<InboxCandidate> = emptyList(),
    val selectedDetailGame: CatalogGame? = null,
    val installingTitle: String? = null,
    val installProgress: PkgInstallProgress? = null,
    val passwordPrompt: PendingPasswordPrompt? = null,
    val overwritePrompt: PendingOverwritePrompt? = null,
    val installSuccess: PkgInstallResult.Success? = null,
    val installFailureMessage: String? = null,
    val updateDecision: UpdateDecision = UpdateDecision.UpToDate,
    val sourceDialogVisible: Boolean = false,
)

internal class DiscoverViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private var scanPaths: List<String> = CatalogPreferences.DEFAULT_SCAN_PATHS
    private var installJob: Job? = null
    private var refreshJob: Job? = null

    init {
        loadInitialState()
    }

    private fun loadInitialState() {
        val effectiveBase = CatalogPreferences.getEffectiveBaseUrl(appContext)
        val overrideBase = CatalogPreferences.getOverrideBaseUrl(appContext)
        val cachedPayload = CatalogRepository.loadCachedCatalog(appContext)
        scanPaths = CatalogRepository.loadCachedScanPaths(appContext)
        _uiState.update {
            it.copy(
                effectiveBaseUrl = effectiveBase,
                overrideBaseUrl = overrideBase,
                games = cachedPayload?.games.orEmpty(),
            )
        }
        refreshRemote(checkUpdate = true)
    }

    fun refreshRemote(checkUpdate: Boolean = false) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val baseUrl = CatalogPreferences.getEffectiveBaseUrl(appContext)
            _uiState.update {
                it.copy(
                    effectiveBaseUrl = baseUrl,
                    overrideBaseUrl = CatalogPreferences.getOverrideBaseUrl(appContext),
                    loading = true,
                    catalogError = null,
                )
            }
            if (baseUrl.isEmpty()) {
                _uiState.update { it.copy(loading = false) }
                scanInbox()
                return@launch
            }
            when (val result = CatalogRepository.fetchCatalog(appContext)) {
                is CatalogFetchResult.Success -> {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            games = result.payload.games,
                            catalogError = null,
                        )
                    }
                }
                is CatalogFetchResult.Failure -> {
                    val errMsg = if (result.code == CatalogErrorCode.NOT_CONFIGURED) null
                    else result.code.toMessage(appContext, result.httpStatus)
                    _uiState.update {
                        it.copy(
                            loading = false,
                            catalogError = errMsg,
                        )
                    }
                }
            }
            if (checkUpdate) {
                when (val cfgResult = CatalogRepository.fetchAppConfig(appContext)) {
                    is ConfigFetchResult.Success -> {
                        val cfg = cfgResult.config
                        scanPaths = cfg.scanPaths
                        val decision = CatalogRepository.evaluateUpdate(
                            currentVersionCode = BuildConfig.VERSION_CODE,
                            update = cfg.update,
                            ignoredVersionCode = CatalogPreferences.getIgnoredVersionCode(appContext),
                        )
                        _uiState.update { it.copy(updateDecision = decision) }
                    }
                    is ConfigFetchResult.Failure -> Unit
                }
            }
            scanInbox()
        }
    }

    fun onForeground() {
        scanInbox()
    }

    fun scanInbox() {
        viewModelScope.launch {
            val primaryRoot = PrimaryStorageRoot.resolve(appContext)
            val dirs = scanPaths.map { File(GalPkgInboxScanner.normalizeScanPath(it, primaryRoot)) }
            val currentGames = _uiState.value.games
            val candidates = withContext(Dispatchers.IO) {
                val installed = GalPkgInstaller.listInstalledFolderNames(appContext)
                GalPkgInboxScanner.scanDirectories(dirs, currentGames, installed)
            }
            _uiState.update { it.copy(inboxCandidates = candidates) }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onEngineSelected(engine: String?) {
        _uiState.update { it.copy(selectedEngine = engine) }
    }

    fun openDetail(game: CatalogGame) {
        _uiState.update { it.copy(selectedDetailGame = game) }
    }

    fun closeDetail() {
        _uiState.update { it.copy(selectedDetailGame = null) }
    }

    fun openSourceDialog() {
        _uiState.update { it.copy(sourceDialogVisible = true) }
    }

    fun closeSourceDialog() {
        _uiState.update { it.copy(sourceDialogVisible = false) }
    }

    fun saveSourceBaseUrl(rawUrl: String) {
        CatalogPreferences.setOverrideBaseUrl(appContext, rawUrl)
        _uiState.update {
            it.copy(
                sourceDialogVisible = false,
                effectiveBaseUrl = CatalogPreferences.getEffectiveBaseUrl(appContext),
                overrideBaseUrl = CatalogPreferences.getOverrideBaseUrl(appContext),
            )
        }
        refreshRemote(checkUpdate = true)
    }

    fun dismissRecommendedUpdate(versionCode: Int) {
        CatalogPreferences.setIgnoredVersionCode(appContext, versionCode)
        _uiState.update { it.copy(updateDecision = UpdateDecision.UpToDate) }
    }

    fun installCandidate(candidate: InboxCandidate, manualPassword: String? = null) {
        if (installJob?.isActive == true) return
        val displayTitle = candidate.matchedGame?.title ?: candidate.fileName
        val password = manualPassword?.takeIf { it.isNotEmpty() }
            ?: candidate.matchedGame?.unzipCode?.takeIf { it.isNotEmpty() }
        if (password == null) {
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
            return
        }
        launchInstall(
            displayTitle = displayTitle,
            filePath = candidate.filePath,
            contentUri = null,
            matchedGame = candidate.matchedGame,
            password = password,
            overwriteExisting = false,
        )
    }

    fun handleIncomingUri(uri: Uri) {
        if (installJob?.isActive == true) return
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme == "file") {
            val path = uri.path.orEmpty()
            val file = File(path)
            val matched = matchCatalogGameByName(file.name)
            val candidate = InboxCandidate(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = file.length(),
                lastModifiedMs = file.lastModified(),
                status = InboxCandidateStatus.READY,
                matchedGame = matched,
            )
            installCandidate(candidate)
            return
        }
        val displayName = resolveDisplayName(appContext, uri)
        val matched = matchCatalogGameByName(displayName)
        val presetPwd = matched?.unzipCode?.takeIf { it.isNotEmpty() }
        if (presetPwd == null) {
            _uiState.update {
                it.copy(
                    passwordPrompt = PendingPasswordPrompt(
                        filePath = null,
                        contentUri = uri,
                        displayName = matched?.title ?: displayName,
                        matchedGame = matched,
                    ),
                )
            }
        } else {
            launchInstall(
                displayTitle = matched.title,
                filePath = null,
                contentUri = uri,
                matchedGame = matched,
                password = presetPwd,
                overwriteExisting = false,
            )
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
        _uiState.update { it.copy(installFailureMessage = null) }
    }

    fun dismissInstallSuccess() {
        _uiState.update { it.copy(installSuccess = null) }
        scanInbox()
    }

    fun deleteInstalledSource(path: String): Boolean {
        val deleted = GalPkgInstaller.deleteSourceFile(path)
        _uiState.update { it.copy(installSuccess = null) }
        scanInbox()
        return deleted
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
                    installFailureMessage = null,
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
                                installFailureMessage = result.toMessage(appContext),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun matchCatalogGameByName(name: String): CatalogGame? {
        val lower = name.trim().lowercase()
        if (lower.isEmpty()) return null
        val stem = lower.removeSuffix(GalPkgInboxScanner.PKG_EXTENSION)
        return _uiState.value.games.firstOrNull { game ->
            game.fileName.lowercase() == lower || game.pkgId.lowercase() == stem
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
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
        return uri.lastPathSegment?.substringAfterLast('/') ?: "package.galpkg"
    }
}

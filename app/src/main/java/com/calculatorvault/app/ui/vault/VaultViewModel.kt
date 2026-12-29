package com.calculatorvault.app.ui.vault

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.SortOrder
import com.calculatorvault.app.domain.StorageSummary
import com.calculatorvault.app.domain.VaultCategory
import com.calculatorvault.app.domain.VaultFile
import com.calculatorvault.app.domain.VaultFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VaultDashboardUiState(
    val isLoading: Boolean = true,
    val isImporting: Boolean = false,
    val searchQuery: String = "",
    val selectedCategory: VaultCategory? = null,
    val favoritesOnly: Boolean = false,
    val selectedFolderId: String? = null,
    val sortOrder: SortOrder = SortOrder.DATE_DESC,
    val folders: List<VaultFolder> = emptyList(),
    val visibleFiles: List<VaultFile> = emptyList(),
    val totalFileCount: Int = 0,
    val storageSummary: StorageSummary? = null,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,
)

class VaultViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val searchQuery = MutableStateFlow("")
    private val selectedCategory = MutableStateFlow<VaultCategory?>(null)
    private val favoritesOnly = MutableStateFlow(false)
    private val selectedFolderId = MutableStateFlow<String?>(null)
    private val isImporting = MutableStateFlow(false)
    private val bannerMessage = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val filterState = combine(
        searchQuery,
        selectedCategory,
        favoritesOnly,
        selectedFolderId,
    ) { query, cat, fav, folderId ->
        FilterSpec(query, cat, fav, folderId)
    }

    private val feedbackState = combine(isImporting, bannerMessage, errorMessage) { importing, msg, err ->
        Triple(importing, msg, err)
    }

    val uiState: StateFlow<VaultDashboardUiState> = combine(
        container.vaultRepository.observeFiles(),
        container.vaultRepository.observeFolders(),
        container.vaultRepository.observeStorageSummary(),
        container.preferencesRepository.preferences,
        combine(filterState, feedbackState) { f, fb -> f to fb },
    ) { files, folders, storage, prefs, (filter, feedback) ->
        val filtered = filterAndSort(
            files = files,
            filter = filter,
            sortOrder = prefs.sortOrder,
        )
        VaultDashboardUiState(
            isLoading = false,
            isImporting = feedback.first,
            searchQuery = filter.query,
            selectedCategory = filter.category,
            favoritesOnly = filter.favoritesOnly,
            selectedFolderId = filter.folderId,
            sortOrder = prefs.sortOrder,
            folders = folders,
            visibleFiles = filtered,
            totalFileCount = files.size,
            storageSummary = storage,
            bannerMessage = feedback.second,
            errorMessage = feedback.third,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VaultDashboardUiState(isLoading = true),
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun selectCategory(category: VaultCategory?) {
        selectedCategory.value = category
        favoritesOnly.value = false
    }

    fun toggleFavoritesFilter() {
        favoritesOnly.value = !favoritesOnly.value
        if (favoritesOnly.value) selectedCategory.value = null
    }

    fun selectFolder(folderId: String?) {
        selectedFolderId.value = folderId
    }

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch {
            container.preferencesRepository.setSortOrder(order)
        }
    }

    fun clearMessages() {
        bannerMessage.value = null
        errorMessage.value = null
    }

    fun importUris(uris: List<Uri>, forcedCategory: VaultCategory? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            isImporting.update { true }
            errorMessage.value = null
            bannerMessage.value = null
            when (val res = container.vaultRepository.importUris(uris, selectedFolderId.value, forcedCategory)) {
                is VaultResult.Success -> {
                    val summary = res.value
                    bannerMessage.value = if (summary.failedCount == 0) {
                        "Encrypted & imported ${summary.importedCount} item(s)."
                    } else {
                        "Imported ${summary.importedCount}, failed ${summary.failedCount}. ${summary.lastErrorMessage.orEmpty()}"
                    }
                }
                is VaultResult.Failure -> {
                    errorMessage.value = res.error.userMessage
                }
            }
            isImporting.update { false }
        }
    }

    fun createNote(title: String, body: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            isImporting.update { true }
            when (val res = container.vaultRepository.createNote(title, body, selectedFolderId.value)) {
                is VaultResult.Success -> {
                    bannerMessage.value = "Encrypted note saved."
                    onCreated(res.value.id)
                }
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
            isImporting.update { false }
        }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.createFolder(name)) {
                is VaultResult.Success -> bannerMessage.value = "Folder created."
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
        }
    }

    fun renameFolder(folderId: String, newName: String) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.renameFolder(folderId, newName)) {
                is VaultResult.Success -> bannerMessage.value = "Folder renamed."
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
        }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.deleteFolder(folderId)) {
                is VaultResult.Success -> {
                    if (selectedFolderId.value == folderId) selectedFolderId.value = null
                    bannerMessage.value = "Folder deleted. Files moved to Root."
                }
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
        }
    }

    fun renameFile(fileId: String, newName: String) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.renameFile(fileId, newName)) {
                is VaultResult.Success -> bannerMessage.value = "File renamed."
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
        }
    }

    fun moveFile(fileId: String, folderId: String?) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.moveFile(fileId, folderId)) {
                is VaultResult.Success -> bannerMessage.value = "File moved."
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
        }
    }

    fun toggleFavorite(file: VaultFile) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.toggleFavorite(file.id, !file.isFavorite)) {
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
                is VaultResult.Success -> Unit
            }
        }
    }

    fun deleteFile(file: VaultFile) {
        viewModelScope.launch {
            when (val res = container.vaultRepository.deleteFile(file)) {
                is VaultResult.Success -> bannerMessage.value = "Deleted permanently."
                is VaultResult.Failure -> errorMessage.value = res.error.userMessage
            }
        }
    }

    fun exportFile(contentResolver: ContentResolver, destinationUri: Uri, file: VaultFile) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val stream = runCatching { contentResolver.openOutputStream(destinationUri) }.getOrNull()
                    ?: return@withContext VaultResult.Failure(
                        com.calculatorvault.app.core.VaultError.ExportError("Could not open destination for export.")
                    )
                stream.use { out -> container.vaultRepository.exportFile(file, out) }
            }
            when (result) {
                is VaultResult.Success -> bannerMessage.value = "Exported safely."
                is VaultResult.Failure -> errorMessage.value = result.error.userMessage
            }
        }
    }

    suspend fun loadThumbnail(file: VaultFile) = container.vaultRepository.loadThumbnail(file)

    private data class FilterSpec(
        val query: String,
        val category: VaultCategory?,
        val favoritesOnly: Boolean,
        val folderId: String?,
    )

    private fun filterAndSort(
        files: List<VaultFile>,
        filter: FilterSpec,
        sortOrder: SortOrder,
    ): List<VaultFile> {
        val q = filter.query.trim().lowercase()
        val matched = files.filter { file ->
            val matchFolder = filter.folderId == null || file.folderId == filter.folderId
            val matchCategory = filter.category == null || file.category == filter.category
            val matchFav = !filter.favoritesOnly || file.isFavorite
            val matchQuery = q.isEmpty() ||
                file.displayName.lowercase().contains(q) ||
                file.category.label.lowercase().contains(q)
            matchFolder && matchCategory && matchFav && matchQuery
        }
        return when (sortOrder) {
            SortOrder.DATE_DESC -> matched.sortedByDescending { it.createdAt }
            SortOrder.DATE_ASC -> matched.sortedBy { it.createdAt }
            SortOrder.NAME_ASC -> matched.sortedBy { it.displayName.lowercase() }
            SortOrder.NAME_DESC -> matched.sortedByDescending { it.displayName.lowercase() }
            SortOrder.SIZE_DESC -> matched.sortedByDescending { it.sizeBytes }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return VaultViewModel(container) as T
                }
            }
    }
}

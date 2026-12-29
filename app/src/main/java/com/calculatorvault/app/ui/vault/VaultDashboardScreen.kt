package com.calculatorvault.app.ui.vault

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.calculatorvault.app.R
import com.calculatorvault.app.core.Formatters
import com.calculatorvault.app.domain.SortOrder
import com.calculatorvault.app.domain.StorageSummary
import com.calculatorvault.app.domain.VaultCategory
import com.calculatorvault.app.domain.VaultFile
import com.calculatorvault.app.domain.VaultFolder
import com.calculatorvault.app.ui.components.EmptyStateCard
import com.calculatorvault.app.ui.components.ErrorBanner
import com.calculatorvault.app.ui.components.LoadingState
import com.calculatorvault.app.ui.components.TextInputDialog
import com.calculatorvault.app.ui.components.iconResForCategory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultDashboardScreen(
    viewModel: VaultViewModel,
    onSuppressAutoLockOnce: () -> Unit,
    onClearAutoLockSuppression: () -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onLockVault: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showImportSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var folderToManage by remember { mutableStateOf<VaultFolder?>(null) }
    var folderToRename by remember { mutableStateOf<VaultFolder?>(null) }
    var folderToDelete by remember { mutableStateOf<VaultFolder?>(null) }
    var fileToRename by remember { mutableStateOf<VaultFile?>(null) }
    var fileToMove by remember { mutableStateOf<VaultFile?>(null) }
    var fileToDelete by remember { mutableStateOf<VaultFile?>(null) }
    var pendingExportFile by remember { mutableStateOf<VaultFile?>(null) }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        onClearAutoLockSuppression()
        if (uris.isNotEmpty()) {
            viewModel.importUris(uris)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        onClearAutoLockSuppression()
        if (uris.isNotEmpty()) {
            viewModel.importUris(uris)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        onClearAutoLockSuppression()
        val file = pendingExportFile
        pendingExportFile = null
        if (uri != null && file != null) {
            viewModel.exportFile(context.contentResolver, uri, file)
        }
    }

    LaunchedEffect(state.bannerMessage) {
        state.bannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text("Private Vault", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${state.totalFileCount} encrypted item(s)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(painterResource(R.drawable.ic_sort), contentDescription = "Sort")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            SortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = { Text(order.label) },
                                    trailingIcon = if (state.sortOrder == order) {
                                        { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp)) }
                                    } else null,
                                    onClick = {
                                        viewModel.setSortOrder(order)
                                        showSortMenu = false
                                    },
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                    }
                    IconButton(onClick = onLockVault) {
                        Icon(painterResource(R.drawable.ic_lock), contentDescription = "Lock vault")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showImportSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = "Import or create")
            }
        },
    ) { padding ->
        if (state.isLoading) {
            LoadingState(modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.errorMessage?.let { err ->
                    item("error") {
                        ErrorBanner(message = err, onDismiss = viewModel::clearMessages)
                    }
                }

                if (state.isImporting) {
                    item("importing") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                Text("Encrypting & importing securely…", style = MaterialTheme.typography.bodyMedium)
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                item("storage") {
                    state.storageSummary?.let { StorageCard(it) }
                }

                item("search") {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        placeholder = { Text("Search encrypted items…") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp)) },
                        trailingIcon = if (state.searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                    Icon(painterResource(R.drawable.ic_close), "Clear search", Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item("categories") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.selectedCategory == null && !state.favoritesOnly,
                            onClick = { viewModel.selectCategory(null) },
                            label = { Text("All") },
                        )
                        FilterChip(
                            selected = state.favoritesOnly,
                            onClick = viewModel::toggleFavoritesFilter,
                            label = { Text("Favorites") },
                        )
                        VaultCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = state.selectedCategory == cat,
                                onClick = { viewModel.selectCategory(cat) },
                                label = { Text(cat.label) },
                            )
                        }
                    }
                }

                item("folders_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Folders", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { showCreateFolderDialog = true }) {
                            Icon(painterResource(R.drawable.ic_folder_add), null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New")
                        }
                    }
                }

                item("folders_row") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FolderChip(
                            name = "All folders",
                            count = state.totalFileCount,
                            selected = state.selectedFolderId == null,
                            onClick = { viewModel.selectFolder(null) },
                            onMore = null,
                        )
                        state.folders.forEach { folder ->
                            FolderChip(
                                name = folder.name,
                                count = folder.itemCount,
                                selected = state.selectedFolderId == folder.id,
                                onClick = { viewModel.selectFolder(folder.id) },
                                onMore = { folderToManage = folder },
                            )
                        }
                    }
                }

                if (state.visibleFiles.isEmpty()) {
                    item("empty") {
                        EmptyStateCard(
                            iconRes = R.drawable.ic_shield,
                            title = if (state.totalFileCount == 0) "Your vault is empty" else "No matching items",
                            subtitle = if (state.totalFileCount == 0) {
                                "Import photos, videos, PDFs, documents, or write a private note. Everything is encrypted locally with AES-256-GCM."
                            } else {
                                "Try clearing your search or switching category/folder filters."
                            },
                            actionLabel = if (state.totalFileCount == 0) "Import or Create" else null,
                            onAction = if (state.totalFileCount == 0) ({ showImportSheet = true }) else null,
                        )
                    }
                } else {
                    items(items = state.visibleFiles, key = { it.id }) { file ->
                        VaultFileRow(
                            file = file,
                            loadThumbnail = { viewModel.loadThumbnail(file) },
                            onOpen = { onOpenFile(file.id) },
                            onToggleFavorite = { viewModel.toggleFavorite(file) },
                            onRename = { fileToRename = file },
                            onMove = { fileToMove = file },
                            onExport = {
                                pendingExportFile = file
                                onSuppressAutoLockOnce()
                                exportLauncher.launch(file.displayName)
                            },
                            onDelete = { fileToDelete = file },
                        )
                    }
                }

                item("bottom_spacer") { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }

    if (showImportSheet) {
        ModalBottomSheet(onDismissRequest = { showImportSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Add to Encrypted Vault", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Originals in your gallery or Downloads are not automatically deleted after import.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                ImportOptionRow(R.drawable.ic_photo, "Import Photos & Videos", "Uses Android Photo Picker (no storage permission)") {
                    showImportSheet = false
                    onSuppressAutoLockOnce()
                    mediaPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                }
                ImportOptionRow(R.drawable.ic_pdf, "Import PDFs & Documents", "Uses Storage Access Framework") {
                    showImportSheet = false
                    onSuppressAutoLockOnce()
                    documentPickerLauncher.launch(arrayOf("*/*"))
                }
                ImportOptionRow(R.drawable.ic_note, "New Private Note", "Stored encrypted inside the vault") {
                    showImportSheet = false
                    showCreateNoteDialog = true
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showCreateFolderDialog) {
        TextInputDialog(
            title = "Create Folder",
            label = "Folder name",
            confirmLabel = "Create",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                viewModel.createFolder(name)
            },
        )
    }

    if (showCreateNoteDialog) {
        var noteTitle by remember { mutableStateOf("") }
        var noteBody by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateNoteDialog = false },
            title = { Text("New Private Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteTitle,
                        onValueChange = { if (it.length <= 120) noteTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = noteBody,
                        onValueChange = { noteBody = it },
                        label = { Text("Note contents") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCreateNoteDialog = false
                        viewModel.createNote(noteTitle.ifBlank { "Private Note" }, noteBody) { id ->
                            onOpenFile(id)
                        }
                    },
                    enabled = noteTitle.isNotBlank() || noteBody.isNotBlank(),
                ) {
                    Text("Save Encrypted")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateNoteDialog = false }) { Text("Cancel") }
            },
        )
    }

    folderToManage?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToManage = null },
            title = { Text(folder.name) },
            text = { Text("${folder.itemCount} item(s) in this folder.") },
            confirmButton = {
                TextButton(onClick = {
                    folderToManage = null
                    folderToRename = folder
                }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = {
                    folderToManage = null
                    folderToDelete = folder
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
        )
    }

    folderToRename?.let { folder ->
        TextInputDialog(
            title = "Rename Folder",
            label = "Folder name",
            initialValue = folder.name,
            onDismiss = { folderToRename = null },
            onConfirm = { newName ->
                folderToRename = null
                viewModel.renameFolder(folder.id, newName)
            },
        )
    }

    folderToDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text("Delete folder?") },
            text = { Text("Files inside \"${folder.name}\" will NOT be deleted — they will move to All folders.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        folderToDelete = null
                        viewModel.deleteFolder(folder.id)
                    },
                ) { Text("Delete Folder") }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) { Text("Cancel") }
            },
        )
    }

    fileToRename?.let { file ->
        TextInputDialog(
            title = "Rename File",
            label = "Display name",
            initialValue = file.displayName,
            onDismiss = { fileToRename = null },
            onConfirm = { newName ->
                fileToRename = null
                viewModel.renameFile(file.id, newName)
            },
        )
    }

    fileToMove?.let { file ->
        AlertDialog(
            onDismissRequest = { fileToMove = null },
            title = { Text("Move to Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            fileToMove = null
                            viewModel.moveFile(file.id, null)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Root (No folder)") }
                    state.folders.forEach { folder ->
                        TextButton(
                            onClick = {
                                fileToMove = null
                                viewModel.moveFile(file.id, folder.id)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(folder.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { fileToMove = null }) { Text("Cancel") }
            },
        )
    }

    fileToDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Delete permanently?") },
            text = { Text("\"${file.displayName}\" will be permanently erased from the encrypted vault.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        fileToDelete = null
                        viewModel.deleteFile(file)
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun StorageCard(summary: StorageSummary) {
    val usedFraction = if (summary.deviceTotalBytes > 0L) {
        (summary.encryptedDiskBytes.toFloat() / summary.deviceTotalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Encrypted Storage", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = Formatters.formatBytes(summary.encryptedDiskBytes),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LinearProgressIndicator(
                progress = { usedFraction.coerceAtLeast(if (summary.fileCount > 0) 0.02f else 0f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            )
            Text(
                text = "${summary.fileCount} files • ${summary.folderCount} folders • ${Formatters.formatBytes(summary.deviceAvailableBytes)} free on device",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FolderChip(
    name: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface
    val fg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = if (onMore != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_folder), null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "$name ($count)",
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onMore != null) {
            IconButton(onClick = onMore, modifier = Modifier.size(28.dp)) {
                Icon(painterResource(R.drawable.ic_more_vert), "Manage folder", tint = fg, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun VaultFileRow(
    file: VaultFile,
    loadThumbnail: suspend () -> Bitmap?,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var thumbBitmap by remember(file.id, file.encryptedThumbName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.id, file.encryptedThumbName) {
        if (file.encryptedThumbName != null) {
            thumbBitmap = loadThumbnail()
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumbBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = file.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painter = painterResource(iconResForCategory(file.category)),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                val metaText = buildString {
                    append(file.category.label.removeSuffix("s"))
                    append(" • ")
                    append(Formatters.formatBytes(file.sizeBytes))
                    file.durationMs?.let { append(" • ${Formatters.formatDuration(it)}") }
                    file.pageCount?.let { append(" • ${it}p") }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    painter = painterResource(if (file.isFavorite) R.drawable.ic_star else R.drawable.ic_star_outline),
                    contentDescription = "Favorite",
                    tint = if (file.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "File options")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text("Move to folder") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_move), null, Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onMove() },
                    )
                    DropdownMenuItem(
                        text = { Text("Export copy") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_export), null, Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onExport() },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuExpanded = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportOptionRow(
    iconRes: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(iconRes), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

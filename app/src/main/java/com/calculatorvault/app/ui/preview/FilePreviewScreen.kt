package com.calculatorvault.app.ui.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.calculatorvault.app.R
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.Formatters
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.VaultCategory
import com.calculatorvault.app.domain.VaultFile
import com.calculatorvault.app.storage.EncryptedFileStorage
import com.calculatorvault.app.ui.components.ErrorBanner
import com.calculatorvault.app.ui.components.LoadingState
import com.calculatorvault.app.ui.components.iconResForCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewScreen(
    fileId: String,
    container: AppContainer,
    onSuppressAutoLockOnce: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var file by remember(fileId) { mutableStateOf<VaultFile?>(null) }
    var isLoading by remember(fileId) { mutableStateOf(true) }
    var errorMessage by remember(fileId) { mutableStateOf<String?>(null) }

    var photoBitmap by remember(fileId) { mutableStateOf<Bitmap?>(null) }
    var noteTitle by remember(fileId) { mutableStateOf("") }
    var noteBody by remember(fileId) { mutableStateOf("") }
    var isSavingNote by remember(fileId) { mutableStateOf(false) }
    var previewTempFile by remember(fileId) { mutableStateOf<File?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        container.sessionManager.clearBackgroundLockSuppression()
        val currentFile = file
        if (uri != null && currentFile != null) {
            scope.launch {
                val out = runCatching { context.contentResolver.openOutputStream(uri) }.getOrNull()
                if (out != null) {
                    val result = out.use { container.vaultRepository.exportFile(currentFile, it) }
                    snackbarHostState.showSnackbar(
                        when (result) {
                            is VaultResult.Success -> "Exported copy saved."
                            is VaultResult.Failure -> result.error.userMessage
                        }
                    )
                }
            }
        }
    }

    LaunchedEffect(fileId) {
        isLoading = true
        errorMessage = null
        val loaded = when (val res = container.vaultRepository.getFile(fileId)) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> {
                errorMessage = res.error.userMessage
                isLoading = false
                return@LaunchedEffect
            }
        }
        file = loaded
        when (loaded.category) {
            VaultCategory.PHOTO -> {
                when (val dec = container.vaultRepository.readDecryptedBytes(loaded)) {
                    is VaultResult.Success -> {
                        val raw = dec.value
                        val bmp = withContext(Dispatchers.Default) {
                            try {
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                                val sample = EncryptedFileStorage.calculateSampleSize(bounds.outWidth, bounds.outHeight, 1024)
                                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                                BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
                            } finally {
                                SensitiveBuffer.clear(raw)
                            }
                        }
                        if (bmp != null) photoBitmap = bmp
                        else errorMessage = "Unable to decode decrypted image."
                    }
                    is VaultResult.Failure -> errorMessage = dec.error.userMessage
                }
            }
            VaultCategory.NOTE -> {
                noteTitle = loaded.displayName
                when (val text = container.vaultRepository.readNoteText(loaded)) {
                    is VaultResult.Success -> noteBody = text.value
                    is VaultResult.Failure -> errorMessage = text.error.userMessage
                }
            }
            VaultCategory.PDF, VaultCategory.VIDEO -> {
                when (val tempRes = container.vaultRepository.preparePreviewFile(loaded)) {
                    is VaultResult.Success -> previewTempFile = tempRes.value
                    is VaultResult.Failure -> errorMessage = tempRes.error.userMessage
                }
            }
            VaultCategory.DOCUMENT -> Unit
        }
        isLoading = false
    }

    DisposableEffect(fileId) {
        onDispose {
            container.vaultRepository.releasePreviewFile(previewTempFile)
            previewTempFile = null
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = file?.displayName ?: "Preview",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), "Back")
                    }
                },
                actions = {
                    file?.let { f ->
                        IconButton(onClick = {
                            onSuppressAutoLockOnce()
                            exportLauncher.launch(f.displayName)
                        }) {
                            Icon(painterResource(R.drawable.ic_export), "Export copy")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
        ) {
            when {
                isLoading -> LoadingState("Authenticating & decrypting…")
                errorMessage != null -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        ErrorBanner(message = errorMessage.orEmpty(), onDismiss = onBack)
                    }
                }
                file != null -> {
                    val currentFile = file!!
                    when (currentFile.category) {
                        VaultCategory.PHOTO -> {
                            photoBitmap?.let { ZoomableImage(it) }
                        }
                        VaultCategory.NOTE -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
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
                                    label = { Text("Encrypted note") },
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                )
                                Button(
                                    onClick = {
                                        isSavingNote = true
                                        scope.launch {
                                            val res = container.vaultRepository.updateNote(currentFile, noteTitle, noteBody)
                                            isSavingNote = false
                                            snackbarHostState.showSnackbar(
                                                when (res) {
                                                    is VaultResult.Success -> "Note re-encrypted & saved."
                                                    is VaultResult.Failure -> res.error.userMessage
                                                }
                                            )
                                        }
                                    },
                                    enabled = !isSavingNote,
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                ) {
                                    Text(if (isSavingNote) "Saving…" else "Save Changes")
                                }
                            }
                        }
                        VaultCategory.VIDEO -> {
                            previewTempFile?.let { VideoPreviewPlayer(it) }
                        }
                        VaultCategory.PDF -> {
                            previewTempFile?.let { PdfPreviewViewer(it) }
                        }
                        VaultCategory.DOCUMENT -> {
                            DocumentSummaryCard(
                                file = currentFile,
                                onExport = {
                                    onSuppressAutoLockOnce()
                                    exportLauncher.launch(currentFile.displayName)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(bitmap: Bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    if (newScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (!bitmap.isRecycled) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Decrypted photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY,
                    ),
            )
        }
    }
}

@Composable
private fun VideoPreviewPlayer(videoFile: File) {
    Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().align(Alignment.Center),
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setVideoURI(Uri.fromFile(videoFile))
                    setOnPreparedListener { mp ->
                        mp.isLooping = false
                        start()
                    }
                }
            },
            onRelease = { view -> view.stopPlayback() },
        )
    }
}

@Composable
private fun PdfPreviewViewer(pdfFile: File) {
    var pageIndex by remember(pdfFile) { mutableIntStateOf(0) }
    var pageCount by remember(pdfFile) { mutableIntStateOf(0) }
    var pageBitmap by remember(pdfFile) { mutableStateOf<Bitmap?>(null) }

    var pfdHolder by remember(pdfFile) { mutableStateOf<ParcelFileDescriptor?>(null) }
    var rendererHolder by remember(pdfFile) { mutableStateOf<PdfRenderer?>(null) }

    DisposableEffect(pdfFile) {
        val pfd = runCatching { ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
        val renderer = pfd?.let { runCatching { PdfRenderer(it) }.getOrNull() }
        pfdHolder = pfd
        rendererHolder = renderer
        pageCount = renderer?.pageCount ?: 0
        onDispose {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            rendererHolder = null
            pfdHolder = null
        }
    }

    LaunchedEffect(rendererHolder, pageIndex) {
        val r = rendererHolder ?: return@LaunchedEffect
        if (pageIndex !in 0 until r.pageCount) return@LaunchedEffect
        pageBitmap = withContext(Dispatchers.Default) {
            r.openPage(pageIndex).use { page ->
                val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val bmp = pageBitmap
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("Unable to render PDF page.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { if (pageIndex > 0) pageIndex-- },
                enabled = pageIndex > 0,
            ) { Text("Previous") }
            Text("Page ${if (pageCount == 0) 0 else pageIndex + 1} / $pageCount")
            Button(
                onClick = { if (pageIndex + 1 < pageCount) pageIndex++ },
                enabled = pageIndex + 1 < pageCount,
            ) { Text("Next") }
        }
    }
}

@Composable
private fun DocumentSummaryCard(file: VaultFile, onExport: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(iconResForCategory(file.category)),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Text(file.displayName, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${file.mimeType} • ${Formatters.formatBytes(file.sizeBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Imported ${Formatters.formatDateTime(file.createdAt)}\nScheme: ${file.encryptionScheme}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                    Text("Export Decrypted Copy")
                }
            }
        }
    }
}

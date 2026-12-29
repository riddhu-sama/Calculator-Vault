package com.calculatorvault.app.data

import android.graphics.Bitmap
import android.net.Uri
import androidx.room.withTransaction
import com.calculatorvault.app.core.Formatters
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.core.VaultSessionManager
import com.calculatorvault.app.database.FileMetadataEntity
import com.calculatorvault.app.database.VaultDatabase
import com.calculatorvault.app.database.VaultFileEntity
import com.calculatorvault.app.database.VaultFileWithMetadata
import com.calculatorvault.app.database.VaultFolderEntity
import com.calculatorvault.app.domain.StorageSummary
import com.calculatorvault.app.domain.VaultCategory
import com.calculatorvault.app.domain.VaultFile
import com.calculatorvault.app.domain.VaultFolder
import com.calculatorvault.app.security.CryptoEngine
import com.calculatorvault.app.storage.EncryptedFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

class VaultRepository(
    private val sessionManager: VaultSessionManager,
    private val fileStorage: EncryptedFileStorage,
) {
    private fun requireDb(): VaultResult<VaultDatabase> {
        val db = sessionManager.getDatabase()
            ?: return VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        return VaultResult.Success(db)
    }

    fun observeFiles(): Flow<List<VaultFile>> {
        val db = sessionManager.getDatabase() ?: return flowOf(emptyList())
        return db.vaultFileDao().observeAllFilesWithMetadata().map { list ->
            list.map { it.toDomain() }
        }
    }

    fun observeFolders(): Flow<List<VaultFolder>> {
        val db = sessionManager.getDatabase() ?: return flowOf(emptyList())
        return combine(
            db.vaultFolderDao().observeAllFolders(),
            db.vaultFileDao().observeAllFilesWithMetadata(),
        ) { folders, files ->
            val counts = files.groupingBy { it.file.folderId }.eachCount()
            folders.map { entity ->
                VaultFolder(
                    id = entity.id,
                    name = entity.name,
                    parentId = entity.parentId,
                    colorToken = entity.colorToken,
                    itemCount = counts[entity.id] ?: 0,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                )
            }
        }
    }

    fun observeStorageSummary(): Flow<StorageSummary> {
        val db = sessionManager.getDatabase() ?: return flowOf(
            StorageSummary(
                totalVaultBytes = 0L,
                encryptedDiskBytes = fileStorage.getEncryptedDiskUsageBytes(),
                deviceAvailableBytes = fileStorage.getAvailableBytes(),
                deviceTotalBytes = fileStorage.getTotalDeviceBytes(),
                fileCount = 0,
                folderCount = 0,
                countByCategory = emptyMap(),
                bytesByCategory = emptyMap(),
            )
        )
        return combine(
            db.vaultFileDao().observeAllFilesWithMetadata(),
            db.vaultFolderDao().observeAllFolders(),
        ) { files, folders ->
            val countByCat = mutableMapOf<VaultCategory, Int>()
            val bytesByCat = mutableMapOf<VaultCategory, Long>()
            var total = 0L
            for (item in files) {
                val cat = VaultCategory.safeValueOf(item.file.category)
                countByCat[cat] = (countByCat[cat] ?: 0) + 1
                bytesByCat[cat] = (bytesByCat[cat] ?: 0L) + item.file.sizeBytes
                total += item.file.sizeBytes
            }
            StorageSummary(
                totalVaultBytes = total,
                encryptedDiskBytes = fileStorage.getEncryptedDiskUsageBytes(),
                deviceAvailableBytes = fileStorage.getAvailableBytes(),
                deviceTotalBytes = fileStorage.getTotalDeviceBytes(),
                fileCount = files.size,
                folderCount = folders.size,
                countByCategory = countByCat,
                bytesByCategory = bytesByCat,
            )
        }
    }

    suspend fun getFile(fileId: String): VaultResult<VaultFile> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        val item = db.vaultFileDao().getFileWithMetadata(fileId)
            ?: return@withContext VaultResult.Failure(VaultError.DatabaseError("File entry not found."))
        VaultResult.Success(item.toDomain())
    }

    suspend fun importUris(
        uris: List<Uri>,
        targetFolderId: String?,
        forcedCategory: VaultCategory? = null,
    ): VaultResult<ImportSummary> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        val fileKey = sessionManager.copyFileKey()
            ?: return@withContext VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        val keyVersion = sessionManager.keyVersion()
        var importedCount = 0
        var lastError: VaultError? = null

        try {
            for (uri in uris) {
                val stored = when (val res = fileStorage.importFromUri(uri, fileKey, forcedCategory)) {
                    is VaultResult.Success -> res.value
                    is VaultResult.Failure -> {
                        lastError = res.error
                        continue
                    }
                }
                val now = System.currentTimeMillis()
                try {
                    db.withTransaction {
                        db.vaultFileDao().insertFile(
                            VaultFileEntity(
                                id = stored.fileId,
                                folderId = targetFolderId,
                                displayName = stored.displayName,
                                category = stored.category.name,
                                mimeType = stored.mimeType,
                                sizeBytes = stored.plaintextSizeBytes,
                                encryptedFileName = stored.encryptedFileName,
                                keyVersion = keyVersion,
                                isFavorite = false,
                                createdAt = now,
                                updatedAt = now,
                            )
                        )
                        db.fileMetadataDao().upsertMetadata(
                            FileMetadataEntity(
                                fileId = stored.fileId,
                                widthPx = stored.widthPx,
                                heightPx = stored.heightPx,
                                durationMs = stored.durationMs,
                                pageCount = stored.pageCount,
                                originalExtension = stored.originalExtension,
                                encryptionScheme = stored.encryptionScheme,
                                chunkSize = CryptoEngine.DEFAULT_CHUNK_SIZE_BYTES,
                                encryptedThumbName = stored.encryptedThumbName,
                            )
                        )
                    }
                    importedCount++
                } catch (e: Throwable) {
                    // Roll back encrypted blob & thumb atomically if database transaction fails.
                    fileStorage.deleteBlobAndThumb(stored.encryptedFileName, stored.encryptedThumbName)
                    lastError = VaultError.DatabaseError("Failed saving file record to encrypted database.", e)
                }
            }
            if (importedCount == 0 && lastError != null) {
                VaultResult.Failure(lastError)
            } else {
                VaultResult.Success(ImportSummary(importedCount, uris.size - importedCount, lastError?.userMessage))
            }
        } finally {
            SensitiveBuffer.clear(fileKey)
        }
    }

    suspend fun createNote(
        title: String,
        body: String,
        folderId: String?,
    ): VaultResult<VaultFile> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        val fileKey = sessionManager.copyFileKey()
            ?: return@withContext VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        val safeTitle = Formatters.sanitizeDisplayName(title, "Private Note")
        val fileId = UUID.randomUUID().toString()
        val encryptedFileName = "$fileId.cvf"
        val now = System.currentTimeMillis()
        try {
            val size = when (val enc = fileStorage.writeEncryptedNote(fileId, encryptedFileName, body, fileKey)) {
                is VaultResult.Success -> enc.value
                is VaultResult.Failure -> return@withContext enc
            }
            val entity = VaultFileEntity(
                id = fileId,
                folderId = folderId,
                displayName = safeTitle,
                category = VaultCategory.NOTE.name,
                mimeType = "text/plain",
                sizeBytes = size,
                encryptedFileName = encryptedFileName,
                keyVersion = sessionManager.keyVersion(),
                isFavorite = false,
                createdAt = now,
                updatedAt = now,
            )
            val meta = FileMetadataEntity(
                fileId = fileId,
                originalExtension = "cvnote",
                encryptionScheme = CryptoEngine.ENCRYPTION_SCHEME_CHUNKED,
                chunkSize = CryptoEngine.DEFAULT_CHUNK_SIZE_BYTES,
            )
            try {
                db.withTransaction {
                    db.vaultFileDao().insertFile(entity)
                    db.fileMetadataDao().upsertMetadata(meta)
                }
            } catch (e: Throwable) {
                fileStorage.deleteBlobAndThumb(encryptedFileName, null)
                return@withContext VaultResult.Failure(VaultError.DatabaseError("Could not save note metadata.", e))
            }
            VaultResult.Success(VaultFileWithMetadata(entity, meta).toDomain())
        } finally {
            SensitiveBuffer.clear(fileKey)
        }
    }

    suspend fun updateNote(
        file: VaultFile,
        newTitle: String,
        newBody: String,
    ): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        val fileKey = sessionManager.copyFileKey()
            ?: return@withContext VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        val safeTitle = Formatters.sanitizeDisplayName(newTitle, "Private Note")
        val now = System.currentTimeMillis()
        try {
            val newSize = when (val enc = fileStorage.writeEncryptedNote(file.id, file.encryptedFileName, newBody, fileKey)) {
                is VaultResult.Success -> enc.value
                is VaultResult.Failure -> return@withContext enc
            }
            db.withTransaction {
                db.vaultFileDao().renameFile(file.id, safeTitle, now)
                db.vaultFileDao().updateFileSize(file.id, newSize, now)
            }
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not update note.", e))
        } finally {
            SensitiveBuffer.clear(fileKey)
        }
    }

    suspend fun readNoteText(file: VaultFile): VaultResult<String> = withContext(Dispatchers.IO) {
        when (val bytesRes = readDecryptedBytes(file, maxBytes = 4L * 1024L * 1024L)) {
            is VaultResult.Failure -> bytesRes
            is VaultResult.Success -> {
                val raw = bytesRes.value
                try {
                    VaultResult.Success(String(raw, StandardCharsets.UTF_8))
                } finally {
                    SensitiveBuffer.clear(raw)
                }
            }
        }
    }

    suspend fun readDecryptedBytes(
        file: VaultFile,
        maxBytes: Long = EncryptedFileStorage.MAX_IN_MEMORY_BYTES,
    ): VaultResult<ByteArray> = withContext(Dispatchers.IO) {
        val fileKey = sessionManager.copyFileKey()
            ?: return@withContext VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        try {
            fileStorage.decryptToMemory(file.id, file.encryptedFileName, fileKey, maxBytes)
        } finally {
            SensitiveBuffer.clear(fileKey)
        }
    }

    suspend fun preparePreviewFile(file: VaultFile): VaultResult<File> = withContext(Dispatchers.IO) {
        val fileKey = sessionManager.copyFileKey()
            ?: return@withContext VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        val ext = file.displayName.substringAfterLast('.', "").ifBlank {
            when (file.category) {
                VaultCategory.PDF -> "pdf"
                VaultCategory.VIDEO -> "mp4"
                VaultCategory.PHOTO -> "jpg"
                else -> "bin"
            }
        }
        try {
            fileStorage.decryptToPrivatePreviewFile(file.id, file.encryptedFileName, ext, fileKey)
        } finally {
            SensitiveBuffer.clear(fileKey)
        }
    }

    fun releasePreviewFile(file: File?) {
        fileStorage.deletePreviewFile(file)
    }

    suspend fun loadThumbnail(file: VaultFile): Bitmap? = withContext(Dispatchers.IO) {
        val thumbName = file.encryptedThumbName ?: return@withContext null
        val fileKey = sessionManager.copyFileKey() ?: return@withContext null
        try {
            when (val res = fileStorage.decryptThumbnail(file.id, thumbName, fileKey)) {
                is VaultResult.Success -> res.value
                is VaultResult.Failure -> null
            }
        } finally {
            SensitiveBuffer.clear(fileKey)
        }
    }

    suspend fun exportFile(file: VaultFile, outputStream: OutputStream): VaultResult<Long> =
        withContext(Dispatchers.IO) {
            val fileKey = sessionManager.copyFileKey()
                ?: return@withContext VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
            try {
                fileStorage.exportToOutputStream(file.id, file.encryptedFileName, outputStream, fileKey)
            } finally {
                SensitiveBuffer.clear(fileKey)
            }
        }

    suspend fun createFolder(name: String, parentId: String? = null): VaultResult<VaultFolder> =
        withContext(Dispatchers.IO) {
            val db = when (val res = requireDb()) {
                is VaultResult.Success -> res.value
                is VaultResult.Failure -> return@withContext res
            }
            val safeName = Formatters.sanitizeDisplayName(name, "")
            if (safeName.isEmpty()) {
                return@withContext VaultResult.Failure(VaultError.DatabaseError("Folder name cannot be empty."))
            }
            try {
                if (db.vaultFolderDao().countByNameInParent(safeName, parentId) > 0) {
                    return@withContext VaultResult.Failure(VaultError.DatabaseError("A folder with that name already exists."))
                }
                val now = System.currentTimeMillis()
                val entity = VaultFolderEntity(
                    id = UUID.randomUUID().toString(),
                    name = safeName,
                    parentId = parentId,
                    createdAt = now,
                    updatedAt = now,
                )
                db.vaultFolderDao().insertFolder(entity)
                VaultResult.Success(
                    VaultFolder(
                        id = entity.id,
                        name = entity.name,
                        parentId = entity.parentId,
                        colorToken = entity.colorToken,
                        itemCount = 0,
                        createdAt = entity.createdAt,
                        updatedAt = entity.updatedAt,
                    )
                )
            } catch (e: Throwable) {
                VaultResult.Failure(VaultError.DatabaseError("Could not create folder.", e))
            }
        }

    suspend fun renameFolder(folderId: String, newName: String): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        val safeName = Formatters.sanitizeDisplayName(newName, "")
        if (safeName.isEmpty()) {
            return@withContext VaultResult.Failure(VaultError.DatabaseError("Folder name cannot be empty."))
        }
        return@withContext try {
            db.vaultFolderDao().renameFolder(folderId, safeName, System.currentTimeMillis())
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not rename folder.", e))
        }
    }

    suspend fun deleteFolder(folderId: String): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        return@withContext try {
            // Files inside are kept safely with folder_id = NULL via ON DELETE SET NULL.
            db.vaultFolderDao().deleteFolderById(folderId)
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not delete folder.", e))
        }
    }

    suspend fun renameFile(fileId: String, newName: String): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        val safeName = Formatters.sanitizeDisplayName(newName, "")
        if (safeName.isEmpty()) {
            return@withContext VaultResult.Failure(VaultError.DatabaseError("File name cannot be empty."))
        }
        return@withContext try {
            db.vaultFileDao().renameFile(fileId, safeName, System.currentTimeMillis())
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not rename file.", e))
        }
    }

    suspend fun moveFile(fileId: String, folderId: String?): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        return@withContext try {
            db.vaultFileDao().moveFile(fileId, folderId, System.currentTimeMillis())
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not move file.", e))
        }
    }

    suspend fun toggleFavorite(fileId: String, favorite: Boolean): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        return@withContext try {
            db.vaultFileDao().setFavorite(fileId, favorite, System.currentTimeMillis())
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not update favorite state.", e))
        }
    }

    suspend fun deleteFile(file: VaultFile): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        return@withContext try {
            db.vaultFileDao().deleteFileById(file.id)
            fileStorage.deleteBlobAndThumb(file.encryptedFileName, file.encryptedThumbName)
            VaultResult.Success(Unit)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not delete file.", e))
        }
    }

    suspend fun clearAllContents(): VaultResult<Unit> = withContext(Dispatchers.IO) {
        val db = when (val res = requireDb()) {
            is VaultResult.Success -> res.value
            is VaultResult.Failure -> return@withContext res
        }
        return@withContext try {
            db.withTransaction {
                db.fileMetadataDao().deleteAllMetadata()
                db.vaultFileDao().deleteAllFiles()
                db.vaultFolderDao().deleteAllFolders()
            }
            fileStorage.wipeAllVaultFiles()
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.DatabaseError("Could not clear all vault data.", e))
        }
    }

    fun cleanupTempFiles() {
        fileStorage.cleanupTempFiles()
    }

    private fun VaultFileWithMetadata.toDomain(): VaultFile = VaultFile(
        id = file.id,
        folderId = file.folderId,
        displayName = file.displayName,
        category = VaultCategory.safeValueOf(file.category),
        mimeType = file.mimeType,
        sizeBytes = file.sizeBytes,
        encryptedFileName = file.encryptedFileName,
        keyVersion = file.keyVersion,
        isFavorite = file.isFavorite,
        createdAt = file.createdAt,
        updatedAt = file.updatedAt,
        widthPx = metadata?.widthPx,
        heightPx = metadata?.heightPx,
        durationMs = metadata?.durationMs,
        pageCount = metadata?.pageCount,
        encryptedThumbName = metadata?.encryptedThumbName,
        encryptionScheme = metadata?.encryptionScheme ?: CryptoEngine.ENCRYPTION_SCHEME_CHUNKED,
    )
}

data class ImportSummary(
    val importedCount: Int,
    val failedCount: Int,
    val lastErrorMessage: String? = null,
)

package com.calculatorvault.app.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.OpenableColumns
import com.calculatorvault.app.core.Formatters
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.VaultCategory
import com.calculatorvault.app.security.CryptoEngine
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.UUID

data class StoredEncryptedFile(
    val fileId: String,
    val displayName: String,
    val category: VaultCategory,
    val mimeType: String,
    val plaintextSizeBytes: Long,
    val encryptedFileName: String,
    val encryptedThumbName: String?,
    val widthPx: Int?,
    val heightPx: Int?,
    val durationMs: Long?,
    val pageCount: Int?,
    val originalExtension: String?,
    val encryptionScheme: String,
)

/**
 * Manages app-private encrypted vault files inside [Context.getNoBackupFilesDir].
 *
 * - Never writes plaintext files to public/external storage.
 * - Encrypts streams in 64 KiB AES-256-GCM chunks ("CVF1") with unique per-file base nonce & fileId AAD.
 * - Uses temp file + fsync + atomic move so interrupted imports never leave corrupt entries.
 * - Cleans up orphaned .part temp files and transient preview files automatically.
 */
class EncryptedFileStorage(
    private val context: Context,
) {
    private val blobsDir: File = File(context.noBackupFilesDir, "vault_blobs")
    private val thumbsDir: File = File(context.noBackupFilesDir, "vault_thumbs")
    private val tempDir: File = File(context.noBackupFilesDir, "vault_tmp")
    private val previewCacheDir: File = File(context.cacheDir, "preview_tmp")

    init {
        ensureDirectories()
    }

    private fun ensureDirectories() {
        blobsDir.mkdirs()
        thumbsDir.mkdirs()
        tempDir.mkdirs()
        previewCacheDir.mkdirs()
    }

    fun getAvailableBytes(): Long = runCatching {
        ensureDirectories()
        StatFs(blobsDir.absolutePath).availableBytes
    }.getOrDefault(0L)

    fun getTotalDeviceBytes(): Long = runCatching {
        ensureDirectories()
        StatFs(blobsDir.absolutePath).totalBytes
    }.getOrDefault(0L)

    fun getEncryptedDiskUsageBytes(): Long {
        val blobBytes = blobsDir.listFiles()?.sumOf { it.length() } ?: 0L
        val thumbBytes = thumbsDir.listFiles()?.sumOf { it.length() } ?: 0L
        return blobBytes + thumbBytes
    }

    fun cleanupTempFiles() {
        tempDir.listFiles()?.forEach { file -> runCatching { wipeAndDelete(file) } }
        previewCacheDir.listFiles()?.forEach { file -> runCatching { wipeAndDelete(file) } }
    }

    fun deletePreviewFile(file: File?) {
        if (file != null && file.absolutePath.startsWith(previewCacheDir.absolutePath)) {
            runCatching { wipeAndDelete(file) }
        }
    }

    fun importFromUri(
        uri: Uri,
        fileEncryptionKey: ByteArray,
        forcedCategory: VaultCategory? = null,
    ): VaultResult<StoredEncryptedFile> {
        ensureDirectories()
        val resolver = context.contentResolver
        val (rawName, reportedSize) = queryDisplayNameAndSize(uri)
        val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: guessMimeType(rawName)
        val safeName = Formatters.sanitizeDisplayName(rawName, "Imported file")
        val category = forcedCategory ?: VaultCategory.fromMimeType(mimeType, safeName)
        val ext = safeName.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() && it.length <= 10 }

        val minRequiredBytes = if (reportedSize > 0L) {
            (reportedSize.toDouble() * 1.15).toLong() + SAFETY_FREE_SPACE_BYTES
        } else {
            SAFETY_FREE_SPACE_BYTES
        }
        if (getAvailableBytes() < minRequiredBytes) {
            return VaultResult.Failure(
                VaultError.StorageError("Not enough free storage to safely import this file.")
            )
        }

        val fileId = UUID.randomUUID().toString()
        val fileIdBytes = uuidToBytes(fileId)
        val encryptedFileName = "$fileId.cvf"
        val tmpFile = File(tempDir, "$encryptedFileName.part")
        val finalFile = File(blobsDir, encryptedFileName)

        var plaintextBytes = 0L
        try {
            val inputStream = resolver.openInputStream(uri)
                ?: return VaultResult.Failure(VaultError.ImportError("Could not open the selected file."))

            inputStream.use { input ->
                FileOutputStream(tmpFile).use { fos ->
                    when (val result = CryptoEngine.encryptStream(input, fos, fileEncryptionKey, fileIdBytes)) {
                        is VaultResult.Success -> plaintextBytes = result.value
                        is VaultResult.Failure -> {
                            wipeAndDelete(tmpFile)
                            return result
                        }
                    }
                    fos.fd.sync()
                }
            }

            if (!moveAtomically(tmpFile, finalFile)) {
                wipeAndDelete(tmpFile)
                return VaultResult.Failure(VaultError.StorageError("Could not finalize encrypted file."))
            }
        } catch (e: SecurityException) {
            wipeAndDelete(tmpFile)
            return VaultResult.Failure(VaultError.PermissionError("Permission to read this file was revoked.", e))
        } catch (e: FileNotFoundException) {
            wipeAndDelete(tmpFile)
            return VaultResult.Failure(VaultError.ImportError("Selected file is no longer available.", e))
        } catch (e: IOException) {
            wipeAndDelete(tmpFile)
            return VaultResult.Failure(VaultError.StorageError("Import interrupted or storage is full.", e))
        }

        val meta = extractMetadataAndEncryptedThumb(
            uri = uri,
            category = category,
            fileId = fileId,
            fileIdBytes = fileIdBytes,
            encryptedBlob = finalFile,
            fileEncryptionKey = fileEncryptionKey,
        )

        return VaultResult.Success(
            StoredEncryptedFile(
                fileId = fileId,
                displayName = safeName,
                category = category,
                mimeType = mimeType,
                plaintextSizeBytes = plaintextBytes,
                encryptedFileName = encryptedFileName,
                encryptedThumbName = meta.encryptedThumbName,
                widthPx = meta.widthPx,
                heightPx = meta.heightPx,
                durationMs = meta.durationMs,
                pageCount = meta.pageCount,
                originalExtension = ext,
                encryptionScheme = CryptoEngine.ENCRYPTION_SCHEME_CHUNKED,
            )
        )
    }

    fun writeEncryptedNote(
        fileId: String,
        encryptedFileName: String,
        content: String,
        fileEncryptionKey: ByteArray,
    ): VaultResult<Long> {
        ensureDirectories()
        val raw = content.toByteArray(StandardCharsets.UTF_8)
        val fileIdBytes = uuidToBytes(fileId)
        val tmpFile = File(tempDir, "$encryptedFileName.${UUID.randomUUID()}.part")
        val finalFile = File(blobsDir, encryptedFileName)
        return try {
            val size = ByteArrayInputStream(raw).use { input ->
                FileOutputStream(tmpFile).use { fos ->
                    when (val res = CryptoEngine.encryptStream(input, fos, fileEncryptionKey, fileIdBytes)) {
                        is VaultResult.Success -> {
                            fos.fd.sync()
                            res.value
                        }
                        is VaultResult.Failure -> {
                            wipeAndDelete(tmpFile)
                            return res
                        }
                    }
                }
            }
            if (!moveAtomically(tmpFile, finalFile)) {
                wipeAndDelete(tmpFile)
                VaultResult.Failure(VaultError.StorageError("Could not save encrypted note."))
            } else {
                VaultResult.Success(size)
            }
        } catch (e: IOException) {
            wipeAndDelete(tmpFile)
            VaultResult.Failure(VaultError.StorageError("Could not write encrypted note.", e))
        } finally {
            SensitiveBuffer.clear(raw)
        }
    }

    fun decryptToMemory(
        fileId: String,
        encryptedFileName: String,
        fileEncryptionKey: ByteArray,
        maxBytes: Long = MAX_IN_MEMORY_BYTES,
    ): VaultResult<ByteArray> {
        val blob = File(blobsDir, encryptedFileName)
        if (!blob.exists()) {
            return VaultResult.Failure(VaultError.StorageError("Encrypted file is missing from vault storage."))
        }
        if (blob.length() > maxBytes + 1024 * 1024L) {
            return VaultResult.Failure(VaultError.StorageError("File is too large for in-memory preview."))
        }
        val out = ByteArrayOutputStream()
        return try {
            FileInputStream(blob).use { fis ->
                when (val res = CryptoEngine.decryptStream(fis, out, fileEncryptionKey, uuidToBytes(fileId))) {
                    is VaultResult.Success -> VaultResult.Success(out.toByteArray())
                    is VaultResult.Failure -> {
                        SensitiveBuffer.clear(out.toByteArray())
                        res
                    }
                }
            }
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Unable to read encrypted file.", e))
        }
    }

    /**
     * Decrypts a large video or PDF into a short-lived private cache file for PdfRenderer/VideoView.
     * Caller MUST invoke [deletePreviewFile] when leaving the viewer; also purged on lock & startup.
     */
    fun decryptToPrivatePreviewFile(
        fileId: String,
        encryptedFileName: String,
        extension: String,
        fileEncryptionKey: ByteArray,
    ): VaultResult<File> {
        ensureDirectories()
        val blob = File(blobsDir, encryptedFileName)
        if (!blob.exists()) {
            return VaultResult.Failure(VaultError.StorageError("Encrypted file is missing from vault storage."))
        }
        if (getAvailableBytes() < blob.length() + SAFETY_FREE_SPACE_BYTES) {
            return VaultResult.Failure(VaultError.StorageError("Not enough space for temporary preview."))
        }
        val safeExt = extension.filter { it.isLetterOrDigit() }.lowercase().ifEmpty { "bin" }
        val previewFile = File(previewCacheDir, "pv_${UUID.randomUUID()}.$safeExt")
        return try {
            FileInputStream(blob).use { fis ->
                FileOutputStream(previewFile).use { fos ->
                    when (val res = CryptoEngine.decryptStream(fis, fos, fileEncryptionKey, uuidToBytes(fileId))) {
                        is VaultResult.Success -> {
                            fos.fd.sync()
                            VaultResult.Success(previewFile)
                        }
                        is VaultResult.Failure -> {
                            wipeAndDelete(previewFile)
                            res
                        }
                    }
                }
            }
        } catch (e: IOException) {
            wipeAndDelete(previewFile)
            VaultResult.Failure(VaultError.StorageError("Could not prepare preview.", e))
        }
    }

    fun exportToOutputStream(
        fileId: String,
        encryptedFileName: String,
        outputStream: OutputStream,
        fileEncryptionKey: ByteArray,
    ): VaultResult<Long> {
        val blob = File(blobsDir, encryptedFileName)
        if (!blob.exists()) {
            return VaultResult.Failure(VaultError.ExportError("Encrypted source file is missing."))
        }
        return try {
            FileInputStream(blob).use { fis ->
                CryptoEngine.decryptStream(fis, outputStream, fileEncryptionKey, uuidToBytes(fileId))
            }
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.ExportError("Export failed while writing output file.", e))
        }
    }

    fun decryptThumbnail(
        fileId: String,
        encryptedThumbName: String,
        fileEncryptionKey: ByteArray,
    ): VaultResult<Bitmap> {
        val thumbFile = File(thumbsDir, encryptedThumbName)
        if (!thumbFile.exists()) {
            return VaultResult.Failure(VaultError.StorageError("Thumbnail not available."))
        }
        return try {
            val encrypted = thumbFile.readBytes()
            when (val dec = CryptoEngine.decryptBytes(encrypted, fileEncryptionKey, uuidToBytes(fileId))) {
                is VaultResult.Failure -> dec
                is VaultResult.Success -> {
                    val plain = dec.value
                    try {
                        val bmp = BitmapFactory.decodeByteArray(plain, 0, plain.size)
                            ?: return VaultResult.Failure(VaultError.FileFormatError("Corrupted thumbnail image."))
                        VaultResult.Success(bmp)
                    } finally {
                        SensitiveBuffer.clear(plain)
                    }
                }
            }
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Could not read encrypted thumbnail.", e))
        }
    }

    fun deleteBlobAndThumb(encryptedFileName: String, encryptedThumbName: String?) {
        runCatching { wipeAndDelete(File(blobsDir, encryptedFileName)) }
        if (!encryptedThumbName.isNullOrBlank()) {
            runCatching { wipeAndDelete(File(thumbsDir, encryptedThumbName)) }
        }
    }

    fun wipeAllVaultFiles(): VaultResult<Unit> {
        return try {
            blobsDir.listFiles()?.forEach { wipeAndDelete(it) }
            thumbsDir.listFiles()?.forEach { wipeAndDelete(it) }
            cleanupTempFiles()
            VaultResult.Success(Unit)
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Failed to clear all vault files.", e))
        }
    }

    private data class ExtractedMeta(
        val widthPx: Int? = null,
        val heightPx: Int? = null,
        val durationMs: Long? = null,
        val pageCount: Int? = null,
        val encryptedThumbName: String? = null,
    )

    private fun extractMetadataAndEncryptedThumb(
        uri: Uri,
        category: VaultCategory,
        fileId: String,
        fileIdBytes: ByteArray,
        encryptedBlob: File,
        fileEncryptionKey: ByteArray,
    ): ExtractedMeta {
        if (!encryptedBlob.exists()) {
            return ExtractedMeta()
        }
        return when (category) {
            VaultCategory.PHOTO -> runCatching {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
                val w = boundsOpts.outWidth.takeIf { it > 0 }
                val h = boundsOpts.outHeight.takeIf { it > 0 }

                val sample = calculateSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, 256)
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
                val thumbName = bmp?.let { bitmap ->
                    try {
                        saveEncryptedThumbnail(bitmap, fileId, fileIdBytes, fileEncryptionKey)
                    } finally {
                        bitmap.recycle()
                    }
                }
                ExtractedMeta(widthPx = w, heightPx = h, encryptedThumbName = thumbName)
            }.getOrDefault(ExtractedMeta())

            VaultCategory.VIDEO -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    val thumbName = frame?.let { bmp ->
                        try {
                            val scaled = scaleDownBitmap(bmp, 256)
                            try {
                                saveEncryptedThumbnail(scaled, fileId, fileIdBytes, fileEncryptionKey)
                            } finally {
                                if (scaled !== bmp) scaled.recycle()
                            }
                        } finally {
                            bmp.recycle()
                        }
                    }
                    ExtractedMeta(widthPx = w, heightPx = h, durationMs = duration, encryptedThumbName = thumbName)
                } catch (_: Throwable) {
                    ExtractedMeta()
                } finally {
                    runCatching { retriever.release() }
                }
            }

            VaultCategory.PDF -> {
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    if (pfd != null) {
                        renderer = PdfRenderer(pfd)
                        val count = renderer.pageCount
                        ExtractedMeta(pageCount = count)
                    } else {
                        ExtractedMeta()
                    }
                } catch (_: Throwable) {
                    ExtractedMeta()
                } finally {
                    runCatching { renderer?.close() }
                    runCatching { pfd?.close() }
                }
            }

            else -> ExtractedMeta()
        }
    }

    private fun saveEncryptedThumbnail(
        bitmap: Bitmap,
        fileId: String,
        fileIdBytes: ByteArray,
        fileEncryptionKey: ByteArray,
    ): String? {
        val baos = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)) return null
        val jpegBytes = baos.toByteArray()
        return try {
            when (val enc = CryptoEngine.encryptBytes(jpegBytes, fileEncryptionKey, fileIdBytes)) {
                is VaultResult.Success -> {
                    val thumbName = "$fileId.cvt"
                    val tmp = File(tempDir, "$thumbName.part")
                    val target = File(thumbsDir, thumbName)
                    FileOutputStream(tmp).use { fos ->
                        fos.write(enc.value)
                        fos.fd.sync()
                    }
                    if (moveAtomically(tmp, target)) thumbName else {
                        wipeAndDelete(tmp)
                        null
                    }
                }
                is VaultResult.Failure -> null
            }
        } catch (_: IOException) {
            null
        } finally {
            SensitiveBuffer.clear(jpegBytes)
        }
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Imported file"
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return name to size
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "pdf" -> "application/pdf"
            "txt", "md", "csv" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun moveAtomically(src: File, dst: File): Boolean {
        if (dst.exists()) dst.delete()
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = true)
            wipeAndDelete(src)
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun wipeAndDelete(file: File) {
        if (!file.exists()) return
        if (file.isFile && file.length() > 0L) {
            val overwriteSize = file.length().coerceAtMost(64 * 1024L).toInt()
            runCatching {
                FileOutputStream(file).use { fos ->
                    fos.write(ByteArray(overwriteSize))
                    fos.flush()
                }
            }
        }
        file.delete()
    }

    companion object {
        const val SAFETY_FREE_SPACE_BYTES = 16L * 1024L * 1024L
        const val MAX_IN_MEMORY_BYTES = 24L * 1024L * 1024L

        fun uuidToBytes(uuidString: String): ByteArray {
            val uuid = UUID.fromString(uuidString)
            return ByteBuffer.allocate(CryptoEngine.FILE_ID_SIZE_BYTES)
                .putLong(uuid.mostSignificantBits)
                .putLong(uuid.leastSignificantBits)
                .array()
        }

        fun calculateSampleSize(width: Int, height: Int, targetMaxPx: Int): Int {
            var sample = 1
            if (width <= 0 || height <= 0) return 1
            while ((width / sample) > targetMaxPx * 2 || (height / sample) > targetMaxPx * 2) {
                sample *= 2
            }
            return sample
        }

        private fun scaleDownBitmap(src: Bitmap, maxDim: Int): Bitmap {
            val maxSide = maxOf(src.width, src.height)
            if (maxSide <= maxDim || maxSide <= 0) return src
            val ratio = maxDim.toFloat() / maxSide.toFloat()
            val w = (src.width * ratio).toInt().coerceAtLeast(1)
            val h = (src.height * ratio).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(src, w, h, true)
        }
    }
}

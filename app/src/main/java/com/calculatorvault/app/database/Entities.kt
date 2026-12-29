package com.calculatorvault.app.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vault_folders",
    indices = [
        Index(value = ["parent_id"]),
        Index(value = ["name"]),
    ],
)
data class VaultFolderEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    @ColumnInfo(name = "parent_id")
    val parentId: String? = null,
    @ColumnInfo(name = "color_token")
    val colorToken: String = "slate",
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "vault_files",
    foreignKeys = [
        ForeignKey(
            entity = VaultFolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["folder_id"]),
        Index(value = ["category"]),
        Index(value = ["created_at"]),
        Index(value = ["display_name"]),
        Index(value = ["encrypted_file_name"], unique = true),
    ],
)
data class VaultFileEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "folder_id")
    val folderId: String? = null,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    val category: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "encrypted_file_name")
    val encryptedFileName: String,
    @ColumnInfo(name = "key_version")
    val keyVersion: Int,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "file_metadata",
    foreignKeys = [
        ForeignKey(
            entity = VaultFileEntity::class,
            parentColumns = ["id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class FileMetadataEntity(
    @PrimaryKey
    @ColumnInfo(name = "file_id")
    val fileId: String,
    @ColumnInfo(name = "width_px")
    val widthPx: Int? = null,
    @ColumnInfo(name = "height_px")
    val heightPx: Int? = null,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long? = null,
    @ColumnInfo(name = "page_count")
    val pageCount: Int? = null,
    @ColumnInfo(name = "original_extension")
    val originalExtension: String? = null,
    @ColumnInfo(name = "encryption_scheme")
    val encryptionScheme: String,
    @ColumnInfo(name = "chunk_size")
    val chunkSize: Int,
    @ColumnInfo(name = "encrypted_thumb_name")
    val encryptedThumbName: String? = null,
)

/**
 * Non-secret vault-internal settings stored inside the encrypted SQLCipher database.
 * NEVER store plaintext PINs or raw encryption keys here.
 */
@Entity(tableName = "vault_settings")
data class VaultSettingsEntity(
    @PrimaryKey
    val key: String,
    val value: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

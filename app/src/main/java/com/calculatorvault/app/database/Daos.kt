package com.calculatorvault.app.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class VaultFileWithMetadata(
    @Embedded val file: VaultFileEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "file_id",
    )
    val metadata: FileMetadataEntity?,
)

@Dao
interface VaultFileDao {
    @Transaction
    @Query("SELECT * FROM vault_files ORDER BY created_at DESC")
    fun observeAllFilesWithMetadata(): Flow<List<VaultFileWithMetadata>>

    @Transaction
    @Query("SELECT * FROM vault_files WHERE id = :fileId LIMIT 1")
    suspend fun getFileWithMetadata(fileId: String): VaultFileWithMetadata?

    @Query("SELECT * FROM vault_files")
    suspend fun getAllFilesSnapshot(): List<VaultFileEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFile(file: VaultFileEntity)

    @Update
    suspend fun updateFile(file: VaultFileEntity)

    @Query("UPDATE vault_files SET display_name = :newName, updated_at = :updatedAt WHERE id = :fileId")
    suspend fun renameFile(fileId: String, newName: String, updatedAt: Long)

    @Query("UPDATE vault_files SET folder_id = :folderId, updated_at = :updatedAt WHERE id = :fileId")
    suspend fun moveFile(fileId: String, folderId: String?, updatedAt: Long)

    @Query("UPDATE vault_files SET is_favorite = :favorite, updated_at = :updatedAt WHERE id = :fileId")
    suspend fun setFavorite(fileId: String, favorite: Boolean, updatedAt: Long)

    @Query("UPDATE vault_files SET size_bytes = :sizeBytes, updated_at = :updatedAt WHERE id = :fileId")
    suspend fun updateFileSize(fileId: String, sizeBytes: Long, updatedAt: Long)

    @Query("DELETE FROM vault_files WHERE id = :fileId")
    suspend fun deleteFileById(fileId: String)

    @Query("DELETE FROM vault_files")
    suspend fun deleteAllFiles()
}

@Dao
interface VaultFolderDao {
    @Query("SELECT * FROM vault_folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAllFolders(): Flow<List<VaultFolderEntity>>

    @Query("SELECT * FROM vault_folders WHERE id = :folderId LIMIT 1")
    suspend fun getFolderById(folderId: String): VaultFolderEntity?

    @Query(
        "SELECT COUNT(*) FROM vault_folders WHERE LOWER(name) = LOWER(:name) " +
            "AND ((parent_id IS NULL AND :parentId IS NULL) OR parent_id = :parentId)"
    )
    suspend fun countByNameInParent(name: String, parentId: String?): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFolder(folder: VaultFolderEntity)

    @Query("UPDATE vault_folders SET name = :newName, updated_at = :updatedAt WHERE id = :folderId")
    suspend fun renameFolder(folderId: String, newName: String, updatedAt: Long)

    @Query("DELETE FROM vault_folders WHERE id = :folderId")
    suspend fun deleteFolderById(folderId: String)

    @Query("DELETE FROM vault_folders")
    suspend fun deleteAllFolders()
}

@Dao
interface FileMetadataDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMetadata(metadata: FileMetadataEntity)

    @Query("SELECT * FROM file_metadata WHERE file_id = :fileId LIMIT 1")
    suspend fun getByFileId(fileId: String): FileMetadataEntity?

    @Query("SELECT * FROM file_metadata")
    suspend fun getAllMetadataSnapshot(): List<FileMetadataEntity>

    @Query("DELETE FROM file_metadata")
    suspend fun deleteAllMetadata()
}

@Dao
interface VaultSettingsDao {
    @Query("SELECT * FROM vault_settings WHERE key = :key LIMIT 1")
    suspend fun getSetting(key: String): VaultSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSetting(setting: VaultSettingsEntity)

    @Query("DELETE FROM vault_settings")
    suspend fun deleteAllSettings()
}

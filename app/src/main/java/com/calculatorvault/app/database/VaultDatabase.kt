package com.calculatorvault.app.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.io.FileInputStream
import java.io.IOException

@Database(
    entities = [
        VaultFolderEntity::class,
        VaultFileEntity::class,
        FileMetadataEntity::class,
        VaultSettingsEntity::class,
    ],
    version = VaultDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultFileDao(): VaultFileDao
    abstract fun vaultFolderDao(): VaultFolderDao
    abstract fun fileMetadataDao(): FileMetadataDao
    abstract fun vaultSettingsDao(): VaultSettingsDao

    companion object {
        const val SCHEMA_VERSION = 1
        const val DATABASE_NAME = "vault_metadata_v1.db"
    }
}

object VaultDatabaseMigrations {
    // Explicit migrations only — never use destructive fallback migration for vault data.
    val ALL_MIGRATIONS: Array<Migration> = emptyArray()
}

/**
 * Manages lifecycle of the SQLCipher-encrypted Room database.
 * Loads native SQLCipher library safely and verifies any pre-existing database file is not plaintext SQLite.
 */
class VaultDatabaseProvider(private val context: Context) {
    private val lock = Any()
    private var activeDatabase: VaultDatabase? = null

    fun databaseFile(): File = File(context.noBackupFilesDir, VaultDatabase.DATABASE_NAME)

    fun open(databaseKey: ByteArray): VaultResult<VaultDatabase> {
        synchronized(lock) {
            activeDatabase?.let { existing ->
                if (existing.isOpen) return VaultResult.Success(existing)
            }

            val dbFile = databaseFile()
            dbFile.parentFile?.mkdirs()

            if (dbFile.exists() && looksLikePlaintextSqlite(dbFile)) {
                return VaultResult.Failure(
                    VaultError.DatabaseError("Refusing to open an unencrypted database file.")
                )
            }

            val keyCopy = databaseKey.copyOf()
            return try {
                System.loadLibrary("sqlcipher")
                val factory = SupportOpenHelperFactory(keyCopy, null, true)
                val db = Room.databaseBuilder(
                    context.applicationContext,
                    VaultDatabase::class.java,
                    dbFile.absolutePath,
                )
                    .openHelperFactory(factory)
                    .addMigrations(*VaultDatabaseMigrations.ALL_MIGRATIONS)
                    .build()

                // Force early open and key verification before declaring unlock successful.
                db.openHelper.writableDatabase.query("SELECT count(*) FROM sqlite_master").use { cursor ->
                    cursor.moveToFirst()
                }
                activeDatabase = db
                VaultResult.Success(db)
            } catch (e: UnsatisfiedLinkError) {
                SensitiveBuffer.clear(keyCopy)
                VaultResult.Failure(VaultError.DatabaseError("Encrypted database engine failed to load.", e))
            } catch (e: Throwable) {
                SensitiveBuffer.clear(keyCopy)
                VaultResult.Failure(VaultError.DatabaseError("Could not unlock encrypted vault database.", e))
            }
        }
    }

    fun close() {
        synchronized(lock) {
            runCatching { activeDatabase?.close() }
            activeDatabase = null
        }
    }

    fun wipeDatabaseFiles(): VaultResult<Unit> {
        synchronized(lock) {
            close()
            val base = databaseFile()
            val targets = listOf(
                base,
                File("${base.absolutePath}-wal"),
                File("${base.absolutePath}-shm"),
                File("${base.absolutePath}-journal"),
            )
            var allDeleted = true
            for (target in targets) {
                if (target.exists() && !target.delete()) {
                    allDeleted = false
                }
            }
            return if (allDeleted) {
                VaultResult.Success(Unit)
            } else {
                VaultResult.Failure(VaultError.StorageError("Could not remove all encrypted database files."))
            }
        }
    }

    companion object {
        private val PLAINTEXT_SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        fun looksLikePlaintextSqlite(file: File): Boolean {
            if (!file.exists() || file.length() < PLAINTEXT_SQLITE_HEADER.size) return false
            return try {
                val buf = ByteArray(PLAINTEXT_SQLITE_HEADER.size)
                FileInputStream(file).use { fis ->
                    val read = fis.read(buf)
                    read == buf.size && buf.contentEquals(PLAINTEXT_SQLITE_HEADER)
                }
            } catch (_: IOException) {
                false
            }
        }
    }
}

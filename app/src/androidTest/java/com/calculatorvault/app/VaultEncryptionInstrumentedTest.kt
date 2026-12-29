package com.calculatorvault.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.database.FileMetadataEntity
import com.calculatorvault.app.database.VaultDatabase
import com.calculatorvault.app.database.VaultDatabaseProvider
import com.calculatorvault.app.database.VaultFileEntity
import com.calculatorvault.app.database.VaultFolderEntity
import com.calculatorvault.app.security.AndroidKeystoreKeyWrapper
import com.calculatorvault.app.security.CryptoEngine
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class VaultEncryptionInstrumentedTest {
    @Test
    fun keystoreWrapUnwrapRoundTrip() {
        val alias = "test_vault_kek_${UUID.randomUUID()}"
        val wrapper = AndroidKeystoreKeyWrapper(alias)
        try {
            val payload = CryptoEngine.generateRandomBytes(48)
            val wrapped = (wrapper.wrap(payload) as VaultResult.Success).value
            val unwrapped = (wrapper.unwrap(wrapped) as VaultResult.Success).value
            assertArrayEquals(payload, unwrapped)
        } finally {
            wrapper.deleteKey()
        }
    }

    @Test
    fun sqlCipherDatabaseIsEncryptedAtRestAndPreservesRelations() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbFile = File(context.noBackupFilesDir, "test_enc_${UUID.randomUUID()}.db")
        val key = CryptoEngine.generateRandomBytes(32)
        try {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(key.copyOf(), null, true)
            val db = Room.databaseBuilder(context, VaultDatabase::class.java, dbFile.absolutePath)
                .openHelperFactory(factory)
                .build()

            val now = System.currentTimeMillis()
            val folderId = UUID.randomUUID().toString()
            val fileId = UUID.randomUUID().toString()

            db.vaultFolderDao().insertFolder(VaultFolderEntity(id = folderId, name = "Private", createdAt = now, updatedAt = now))
            db.vaultFileDao().insertFile(
                VaultFileEntity(
                    id = fileId,
                    folderId = folderId,
                    displayName = "Passport.pdf",
                    category = "PDF",
                    mimeType = "application/pdf",
                    sizeBytes = 1024L,
                    encryptedFileName = "$fileId.cvf",
                    keyVersion = 1,
                    createdAt = now,
                    updatedAt = now,
                )
            )
            db.fileMetadataDao().upsertMetadata(
                FileMetadataEntity(
                    fileId = fileId,
                    pageCount = 2,
                    encryptionScheme = CryptoEngine.ENCRYPTION_SCHEME_CHUNKED,
                    chunkSize = CryptoEngine.DEFAULT_CHUNK_SIZE_BYTES,
                )
            )

            // Deleting folder sets folder_id = NULL without losing file record.
            db.vaultFolderDao().deleteFolderById(folderId)
            val loaded = db.vaultFileDao().getFileWithMetadata(fileId)
            assertNull(loaded?.file?.folderId)
            assertEquals(2, loaded?.metadata?.pageCount)

            db.close()

            // Verify file on disk is NOT plaintext SQLite.
            assertTrue(dbFile.exists())
            assertFalse(VaultDatabaseProvider.looksLikePlaintextSqlite(dbFile))
        } finally {
            dbFile.delete()
            File("${dbFile.absolutePath}-wal").delete()
            File("${dbFile.absolutePath}-shm").delete()
        }
    }
}

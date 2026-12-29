package com.calculatorvault.app.security

import com.calculatorvault.app.core.VaultResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class CryptoEngineTest {
    @Test
    fun aesGcmRoundTripProducesUniqueCiphertextsWithRandomIvs() {
        val key = CryptoEngine.generateRandomBytes(CryptoEngine.AES_KEY_SIZE_BYTES)
        val plain = "top secret calculator note".toByteArray(StandardCharsets.UTF_8)
        val aad = "meta-v1".toByteArray(StandardCharsets.UTF_8)

        val c1 = (CryptoEngine.encryptBytes(plain, key, aad) as VaultResult.Success).value
        val c2 = (CryptoEngine.encryptBytes(plain, key, aad) as VaultResult.Success).value
        assertFalse(c1.contentEquals(c2))

        val dec = (CryptoEngine.decryptBytes(c1, key, aad) as VaultResult.Success).value
        assertArrayEquals(plain, dec)
    }

    @Test
    fun rejectsWrongKeyTamperedCiphertextAndMismatchedAad() {
        val key1 = CryptoEngine.generateRandomBytes(CryptoEngine.AES_KEY_SIZE_BYTES)
        val key2 = CryptoEngine.generateRandomBytes(CryptoEngine.AES_KEY_SIZE_BYTES)
        val plain = "authentic data".toByteArray(StandardCharsets.UTF_8)
        val aad = "aad-1".toByteArray(StandardCharsets.UTF_8)
        val blob = (CryptoEngine.encryptBytes(plain, key1, aad) as VaultResult.Success).value

        assertTrue(CryptoEngine.decryptBytes(blob, key2, aad) is VaultResult.Failure)
        assertTrue(CryptoEngine.decryptBytes(blob, key1, "aad-2".toByteArray()) is VaultResult.Failure)

        val tampered = blob.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
        assertTrue(CryptoEngine.decryptBytes(tampered, key1, aad) is VaultResult.Failure)
    }

    @Test
    fun streamEncryptionHandlesEmptyExactBoundaryAndMultiChunkInputs() {
        val key = CryptoEngine.generateRandomBytes(CryptoEngine.AES_KEY_SIZE_BYTES)
        val fileId = CryptoEngine.generateRandomBytes(CryptoEngine.FILE_ID_SIZE_BYTES)
        val chunkSize = 1024

        val sizes = listOf(0, 17, chunkSize, chunkSize * 3 + 123)
        for (size in sizes) {
            val plain = if (size == 0) ByteArray(0) else CryptoEngine.generateRandomBytes(size)
            val encrypted = ByteArrayOutputStream()
            val encRes = CryptoEngine.encryptStream(
                input = ByteArrayInputStream(plain),
                output = encrypted,
                key = key,
                fileId = fileId,
                chunkSize = chunkSize,
            )
            assertEquals(size.toLong(), (encRes as VaultResult.Success).value)

            val decrypted = ByteArrayOutputStream()
            val decRes = CryptoEngine.decryptStream(
                input = ByteArrayInputStream(encrypted.toByteArray()),
                output = decrypted,
                key = key,
                expectedFileId = fileId,
            )
            assertEquals(size.toLong(), (decRes as VaultResult.Success).value)
            assertArrayEquals(plain, decrypted.toByteArray())
        }
    }

    @Test
    fun streamDecryptionRejectsTruncationTrailingBytesAndFileIdSwap() {
        val key = CryptoEngine.generateRandomBytes(CryptoEngine.AES_KEY_SIZE_BYTES)
        val fileIdA = CryptoEngine.generateRandomBytes(CryptoEngine.FILE_ID_SIZE_BYTES)
        val fileIdB = CryptoEngine.generateRandomBytes(CryptoEngine.FILE_ID_SIZE_BYTES)
        val plain = CryptoEngine.generateRandomBytes(4096)

        val encrypted = ByteArrayOutputStream()
        CryptoEngine.encryptStream(ByteArrayInputStream(plain), encrypted, key, fileIdA, chunkSize = 1024)
        val bytes = encrypted.toByteArray()

        // Truncated stream
        assertTrue(
            CryptoEngine.decryptStream(
                ByteArrayInputStream(bytes.copyOf(bytes.size - 10)),
                ByteArrayOutputStream(),
                key,
                fileIdA,
            ) is VaultResult.Failure
        )

        // Trailing garbage byte
        assertTrue(
            CryptoEngine.decryptStream(
                ByteArrayInputStream(bytes + byteArrayOf(0x01)),
                ByteArrayOutputStream(),
                key,
                fileIdA,
            ) is VaultResult.Failure
        )

        // Wrong fileId (cross-file swap attempt)
        assertTrue(
            CryptoEngine.decryptStream(
                ByteArrayInputStream(bytes),
                ByteArrayOutputStream(),
                key,
                fileIdB,
            ) is VaultResult.Failure
        )
    }

    @Test
    fun hkdfDerivesDistinctDomainSeparatedSubkeys() {
        val master = VaultKeyHierarchy.generateMasterKey()
        val bundle = VaultKeyHierarchy.deriveBundle(master, 1)
        try {
            assertFalse(bundle.fileEncryptionKey.contentEquals(bundle.databaseKey))
            assertFalse(bundle.fileEncryptionKey.contentEquals(bundle.masterKey))
        } finally {
            bundle.close()
        }
    }
}
